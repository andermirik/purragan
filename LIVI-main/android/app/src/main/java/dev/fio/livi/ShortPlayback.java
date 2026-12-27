package dev.fio.livi;

// An indication only. A pause could be deliberate, so never issue Play here.
final class ShortPlayback {
    private long started = -1, previous = -1;
    void reset() { started = previous = -1; }
    boolean update(boolean playing, long now) {
        if (playing) {
            if (started < 0) started = now;
            return false;
        }
        if (started < 0) return false;
        long duration = now - started;
        started = -1;
        if (duration > 1800) { previous = -1; return false; }
        if (previous >= 0 && now - previous <= 12000) {
            previous = -1;
            return true;
        }
        previous = now;
        return false;
    }
}
