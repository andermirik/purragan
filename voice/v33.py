"""Export the frozen v33 additions to voice-v1. No training or inference."""
import argparse
import hashlib
import io
import json
from pathlib import Path
import tempfile

import numpy as np

from nlu import verified_copy
from pack import archive


# Pin the complete chain, including chosen policies and the order of gate
# classes in v29/gate_data.py. Do not execute code from the QA workspace.
FROZEN = '9b77ae2abacc1ee904f1af0be9e8020c50b92caa772bcfe373cc4877952caf47'
GRAPHS = {
    'shared': (29, 'features/shared/v23.onnx'),
    'context': (29, 'lazy/head.onnx'),
    'previous': (29, 'robust/gate.onnx'),
    'speech': (30, 'speech_act/gate.onnx'),
    'binding': (31, 'ordinary/03/head.onnx'),
    'compact': (32, 'compact/gate.onnx'),
    'effects': (33, 'expanded/03.onnx'),
}


def checked(path, expected):
    data = path.read_bytes()
    if hashlib.sha256(data).hexdigest() != expected:
        raise ValueError(f'Checkpoint mismatch for {path.name}')
    return data


def export(qa, out):
    manifests = {}
    digest = FROZEN
    for version in range(33, 28, -1):
        directory = qa / f'v{version}'
        rows = checked(directory / 'FROZEN', digest).decode().splitlines()
        files = manifests[version] = {path: sha for sha, path in (line.split('  ', 1) for line in rows)}
        digest = files[f'../v{version-1}/FROZEN']

    def source(version, name):
        return checked(qa / f'v{version}' / name, manifests[version][name])

    # shared.onnx refers to v23.onnx.data by name. Its bytes already ship
    # in voice-v1. Compare manifest entries instead of copying the weights.
    original = json.loads((qa / 'v27/nlu/export.json').read_bytes())['files']
    if original['v23.onnx.data'] != manifests[29]['features/shared/v23.onnx.data']:
        raise ValueError('Wrong external weights for voice-v1')
    for version in (29, 30, 31, 32, 33):
        source(version, 'chosen.json')
    source(29, 'gate_data.py')
    source(33, 'expanded/fit.json')

    with tempfile.TemporaryDirectory() as work:
        stage = Path(work)
        for name, (version, rel) in GRAPHS.items():
            path = qa / f'v{version}' / rel
            verified_copy(path, stage, manifests[version][rel])
            (stage / path.name).rename(stage / (name + '.onnx'))

        # VoiceNluModel reads only the selected joint ranker, in Java float order.
        rank = source(29, 'rich/heads.npz')
        with np.load(io.BytesIO(rank), allow_pickle=False) as heads, (stage / 'rank.bin').open('wb') as stream:
            for key in ('joint_mean', 'joint_std', 'joint_w0', 'joint_b0', 'joint_w1', 'joint_b1'):
                stream.write(heads[key].astype('>f4').tobytes(order='C'))
        out.mkdir(parents=True, exist_ok=True)
        return archive(out, stage, 'v33')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('qa', type=Path)
    parser.add_argument('out', type=Path)
    args = parser.parse_args()
    print(export(args.qa, args.out))
