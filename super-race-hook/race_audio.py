"""Prepare overlay copies of the user's captured OEM Super Race sounds."""
import hashlib
import io
import math
from pathlib import Path
import wave
import zipfile

ORIGINALS = {
    'sai_in.wav': '415f90ace77fdc33e402392c4d225b670b5784a26138ff5a6fcd2282833b2867',
    'sai_out.wav': '450a9b62a4a45f91e1db8d571ad3866fd8edefce07d433da565ae233a98beccb',
}


def transform(data, gain_db, limit=False):
    with wave.open(io.BytesIO(data)) as source:
        params = source.getparams()
        if params.sampwidth != 3 or params.nchannels != 2 or params.comptype != 'NONE':
            raise ValueError('Expected the captured stereo PCM24 sounds')
        raw = source.readframes(params.nframes)
    samples = [int.from_bytes(raw[i:i + 3], 'little', signed=True)
               for i in range(0, len(raw), 3)]
    scale = 1 << 23
    threshold = scale * 10 ** (-75 / 20)
    first = next((i // params.nchannels for i, sample in enumerate(samples)
                  if abs(sample) > threshold), 0)
    cut = max(0, first - round(params.framerate * .005))
    gain = 10 ** (gain_db / 20)
    trimmed = samples[cut * params.nchannels:]
    if limit:
        # A smooth saturator limits peaks without a hard clipping corner.
        # One gain per stereo frame preserves the L/R balance and timing.
        ceiling = scale * 10 ** (-1 / 20)
        output = []
        for i in range(0, len(trimmed), params.nchannels):
            frame = trimmed[i:i + params.nchannels]
            peak = max(map(abs, frame))
            factor = ceiling * math.tanh(peak * gain / ceiling) / peak if peak else gain
            output.extend(round(sample * factor) for sample in frame)
    else:
        output = [round(sample * gain) for sample in trimmed]
    if max(map(abs, output), default=0) >= scale:
        raise ValueError('Overlay gain would clip the source')
    result = io.BytesIO()
    with wave.open(result, 'wb') as target:
        target.setparams(params)
        target.writeframes(b''.join(sample.to_bytes(3, 'little', signed=True) for sample in output))
    return result.getvalue(), {
        'trim_ms': round(cut * 1000 / params.framerate, 3),
        'gain_db': gain_db,
        'peak_limit_dbfs': -1 if limit else None,
        'peak_dbfs': round(20 * math.log10(max(map(abs, output)) / scale), 3),
    }


def originals():
    root = Path(__file__).resolve()
    captures = root.parents[2] / 'captures'
    if not captures.is_dir() and root.parents[2].name == 'output':
        captures = root.parents[3] / 'captures'
    candidates = sorted(captures.glob('*/com.incall.apps.vehiclesetting.apk'))
    candidates += sorted(captures.glob('*/IncallVehicleSetting.apk'))
    for apk in candidates:
        with zipfile.ZipFile(apk) as archive:
            if not all('assets/' + name in archive.namelist() for name in ORIGINALS):
                continue
            data = {name: archive.read('assets/' + name) for name in ORIGINALS}
        if all(hashlib.sha256(data[name]).hexdigest() == digest for name, digest in ORIGINALS.items()):
            return data
    raise FileNotFoundError('Matching user-provided OEM APK is required to prepare race audio')


def prepare_audio(directory):
    try:
        data = originals()
    except FileNotFoundError:
        for name in ('race-in.wav', 'race-out.wav'):
            (directory / name).write_bytes((Path(__file__).parent / 'sounds' / name).read_bytes())
        return {'source': 'bundled'}
    report = {}
    for original, filename, gain in [('sai_in.wav', 'race-in.wav', 10),
                                     ('sai_out.wav', 'race-out.wav', 0)]:
        audio, report[filename] = transform(data[original], gain, limit=gain > 0)
        (directory / filename).write_bytes(audio)
    return report
