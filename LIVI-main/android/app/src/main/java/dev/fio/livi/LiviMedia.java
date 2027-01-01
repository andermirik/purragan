// SPDX-FileCopyrightText: 2025-2026 Lasse Heitgres
// SPDX-License-Identifier: GPL-3.0-or-later
// Additional terms: see NOTICE

package dev.fio.livi;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaMetadata;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import java.nio.ByteBuffer;
import java.util.function.BooleanSupplier;

final class LiviMedia {
    static final String[] PERMISSIONS = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            ? new String[] {Manifest.permission.READ_MEDIA_AUDIO, Manifest.permission.READ_MEDIA_VIDEO}
            : new String[] {Manifest.permission.READ_EXTERNAL_STORAGE};

    private static final int PLAY_PAUSE = 0;
    private static final int PLAY = 1;
    private static final int PAUSE = 2;
    private static final int NEXT = 3;
    private static final int PREV = 4;
    private static final long SEEK_REPEAT_MS = 750;
    private static final long SEEK_RELEASE_MS = 2000;

    private final MediaSession session;
    private final AudioManager audio;
    private final AudioFocusRequest focus;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable seek = this::seekHeld;
    private int seeking;
    private long pressedAt;
    private boolean held;
    private boolean playing;
    private boolean resume;
    private boolean voiceActive,voicePaused,audible;
    // The phone may report PLAY after the next key press. Only attribute it
    // to our own resume during the receiver's transport prediction interval.
    private long resumeUntil;
    void cancelVoice() {
        voiceActive = voicePaused = false;
        resumeUntil = 0;
    }
    private boolean musicAllowed() {
        return audio.getMode() == AudioManager.MODE_NORMAL && !audio.isBluetoothScoOn();
    }
    private void pauseVoice() {
        voicePaused = true;
        LiviActivity.media(PAUSE);
    }
    void voice(boolean begin, boolean allowResume) {
        if (released || !carPlay.getAsBoolean() || !musicAllowed()) {cancelVoice();return;}
        voiceActive = begin;
        if (begin) {
            if (!voicePaused && held && playing && audible) pauseVoice();
        } else if (!allowResume) {
            cancelVoice();
        } else if (voicePaused) {
            voicePaused = false;
            resumeUntil = SystemClock.uptimeMillis() + 4000;
            LiviActivity.media(PLAY);
        }
    }

    private final BooleanSupplier carPlay;
    private boolean released;

    LiviMedia(Context context, BooleanSupplier carPlay) {
        this.carPlay = carPlay;
        audio = context.getSystemService(AudioManager.class);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setOnAudioFocusChangeListener(this::focusChanged)
                .build();
        session = new MediaSession(context, "Purragan");
        session.setCallback(new MediaSession.Callback() {
            @Override
            public void onPlay() {
                cancelVoice();
                if (!released) LiviActivity.media(PLAY);
            }

            @Override
            public void onPause() {
                cancelVoice();
                if (!released) LiviActivity.media(PAUSE);
            }

            @Override
            public void onStop() {
                cancelVoice();
                if (!released) LiviActivity.media(PAUSE);
            }

            @Override
            public void onSkipToNext() {
                cancelVoice();
                if (!released) LiviActivity.media(NEXT);
            }

            @Override
            public void onSkipToPrevious() {
                cancelVoice();
                if (!released) LiviActivity.media(PREV);
            }

            @Override
            public boolean onMediaButtonEvent(Intent intent) {
                KeyEvent event = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                        ? intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent.class)
                        : intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
                if (event != null && event.getKeyCode() == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) {
                    seekKey(event, 1);
                    return true;
                }
                if (event != null && event.getKeyCode() == KeyEvent.KEYCODE_MEDIA_REWIND) {
                    seekKey(event, -1);
                    return true;
                }
                if (event != null
                        && event.getAction() == KeyEvent.ACTION_DOWN
                        && event.getRepeatCount() == 0
                        && (event.getKeyCode() == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                                || event.getKeyCode() == KeyEvent.KEYCODE_HEADSETHOOK)) {
                    cancelVoice();
                    if (!released) LiviActivity.media(PLAY_PAUSE);
                    return true;
                }
                return super.onMediaButtonEvent(intent);
            }
        });
        session.setPlaybackState(state(false));
        session.setActive(true);
    }

    private void seekKey(KeyEvent event, int step) {
        if (event.getAction() != KeyEvent.ACTION_DOWN) {
            seeking = 0;
            handler.removeCallbacks(seek);
            return;
        }
        pressedAt = SystemClock.uptimeMillis();
        if (seeking != step) {
            seeking = step;
            handler.removeCallbacks(seek);
            seekHeld();
        }
    }

    private void seekHeld() {
        if (released) return;
        if (SystemClock.uptimeMillis() - pressedAt >= SEEK_RELEASE_MS) {
            seeking = 0;
            return;
        }
        LiviActivity.seekStep(seeking);
        handler.postDelayed(seek, SEEK_REPEAT_MS);
    }

    void setPlaying(boolean playing, boolean audible) {
        if (released) return;
        // Old playing=true snapshots may precede the PAUSE acknowledgement.
        // Consume a pending resume only on the next audible transition.
        boolean started = playing && audible && (!this.playing || !this.audible);
        if (started && resumeUntil != 0) {
            boolean ours = SystemClock.uptimeMillis() < resumeUntil;
            resumeUntil = 0;
            if (ours && voiceActive && carPlay.getAsBoolean() && musicAllowed()) {
                if (!voicePaused) pauseVoice();
            } else cancelVoice();
        } else if (started && voicePaused) cancelVoice();
        this.audible = audible;
        this.playing = playing;
        if (audio != null) {
            if (playing && audible && voicePaused) return;
            if (playing && audible) {
                resume = false;
                if (!held) {
                    held = audio.requestAudioFocus(focus) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
                }
            } else if (held && !resume) {
                audio.abandonAudioFocusRequest(focus);
                held = false;
            }
        }
        session.setPlaybackState(state(playing));
    }

    private void focusChanged(int change) {
        if (released || !held) return;
        if (change == AudioManager.AUDIOFOCUS_GAIN) {
            if (resume) {
                resume = false;
                if (!carPlay.getAsBoolean()) LiviActivity.media(PLAY);
            }
        } else if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            // A temporary interruption must not send transport commands to the iPhone.
            if (playing && !carPlay.getAsBoolean()) {
                resume = true;
                LiviActivity.media(PAUSE);
            }
        } else if (change == AudioManager.AUDIOFOCUS_LOSS) {
            cancelVoice();
            audio.abandonAudioFocusRequest(focus);
            held = false;
            resume = false;
            if (playing) {
                LiviActivity.media(PAUSE);
            }
        }
    }

    void setMetadata(String title, String artist, String album, long durationMs, byte[] art, int width, int height) {
        if (title.isEmpty() && artist.isEmpty() && album.isEmpty()) {
            session.setMetadata(null);
            return;
        }
        MediaMetadata.Builder meta = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                .putString(MediaMetadata.METADATA_KEY_ALBUM, album);
        if (durationMs > 0) {
            meta.putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs);
        }
        if (art != null && width > 0 && height > 0 && art.length == width * height * 4) {
            Bitmap cover = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            cover.copyPixelsFromBuffer(ByteBuffer.wrap(art));
            meta.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover);
        }
        session.setMetadata(meta.build());
    }

    void release() {
        cancelVoice();
        released = true;
        handler.removeCallbacks(seek);
        if (audio != null) {
            audio.abandonAudioFocusRequest(focus);
        }
        session.release();
    }

    private static PlaybackState state(boolean playing) {
        return new PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY
                        | PlaybackState.ACTION_PAUSE
                        | PlaybackState.ACTION_PLAY_PAUSE
                        | PlaybackState.ACTION_STOP
                        | PlaybackState.ACTION_SKIP_TO_NEXT
                        | PlaybackState.ACTION_SKIP_TO_PREVIOUS)
                .setState(playing ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED,
                        PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build();
    }
}
