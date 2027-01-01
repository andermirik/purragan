"""Check timing and sample gain against the actual captured PCM24 effects."""
import io
import math
from pathlib import Path
import sys
import tempfile
import wave

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from race_audio import originals, prepare_audio, transform


def read(data):
    with wave.open(io.BytesIO(data)) as w:
        params = w.getparams()
        raw = w.readframes(w.getnframes())
    return params, [int.from_bytes(raw[i:i + 3], 'little', signed=True)
                    for i in range(0, len(raw), 3)]


with tempfile.TemporaryDirectory() as temporary:
    directory = Path(temporary)
    report = prepare_audio(directory)
    original = originals()
    for source, target, gain in [('sai_in.wav', 'race-in.wav', 10),
                                  ('sai_out.wav', 'race-out.wav', 0)]:
        assert (directory / target).read_bytes() == (Path(__file__).resolve().parents[1] / 'sounds' / target).read_bytes()
        before, samples = read(original[source])
        after, output = read((directory / target).read_bytes())
        assert before.framerate == after.framerate == 48000
        assert before.nchannels == after.nchannels == 2
        assert before.sampwidth == after.sampwidth == 3
        cut = before.nframes - after.nframes
        assert (.98 if gain else .27) < cut / 48000 < (1.01 if gain else .30)
        first = next(i // 2 for i, sample in enumerate(output) if abs(sample) > (1 << 23) * 10 ** (-60 / 20))
        assert first / 48000 < .02
        assert max(map(abs, output[:2])) < (1 << 23) * 10 ** (-75 / 20)
        peak = 20 * math.log10(max(map(abs, output)) / (1 << 23))
        trimmed = samples[cut * 2:]
        if gain:
            assert -2 < peak < -1
            old = read(transform(original[source], 4)[0])[1]
            rms_gain = 10 * math.log10(sum(v * v for v in output) / sum(v * v for v in old))
            assert 4 < rms_gain < 6
            # A common gain for each stereo frame preserves its channel balance.
            for i in range(0, len(output), 2):
                left, right = trimmed[i:i + 2]
                a, b = output[i:i + 2]
                assert abs(a * right - b * left) <= abs(left) + abs(right)
                assert a * left >= 0 and b * right >= 0
            assert len(output) == len(old)
            print('Entry RMS increase over 1.10.3:', round(rms_gain, 3), 'dB')
        else:
            assert abs(peak + 6) < .01
            assert output == trimmed
    try:
        transform(original['sai_in.wav'], 12)
        raise AssertionError('Clipping gain was accepted')
    except ValueError:
        pass
    print('OK captured effects: <20ms leading signal, louder entry below -1dBFS, stereo balance and exit unchanged')
    print(report)
