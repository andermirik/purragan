#!/usr/bin/env python3
"""Export the frozen v28 CPU models and decoder data, never training data or executable code."""
import argparse
import hashlib
import json
from pathlib import Path
import sys


def verified_copy(source, out, expected):
    digest = hashlib.sha256()
    with source.open('rb') as src, (out/source.name).open('wb') as dest:
        for chunk in iter(lambda: src.read(1 << 20), b''):
            digest.update(chunk)
            dest.write(chunk)
    if digest.hexdigest() != expected:
        raise ValueError(f'Checkpoint mismatch for {source.name}')


def export(qa, out):
    sys.path.insert(0, str(qa/'v28'))
    import runtime28
    import base16, commands18, direction, fragment28, places19, quantities, requests18, seats
    import clarify, runtime24, schema

    def load(name):
        return json.loads((qa/name).read_text(encoding='utf-8'))

    graph = load('v27/nlu/export.json')
    signs = load('v22/direction.json')
    prior = load('v22/chosen.json')
    parent = load('v16/chosen.json')
    tokenizer = load('v14/checkpoint/tokenizer.json')['model']
    labels = load('v14/checkpoint/domains.json')
    if list(labels['domains'].items()) != list(schema.DOMAINS.items()) or signs['keys'] != list(direction.KEYS):
        raise ValueError('Decoder label mismatch')
    if tokenizer['type'] != 'WordPiece' or tokenizer['continuing_subword_prefix'] != '##':
        raise ValueError('Expected WordPiece')
    if set(graph['files']) != {'v23.onnx', 'v23.onnx.data'}:
        raise ValueError('Unexpected NLU assets')
    fragment = fragment28.Fragment(None)  # checks the parent, original and residual digests
    ending = load('v23/final/ending.json')
    policy = runtime28.Policy()
    out.mkdir(parents=True, exist_ok=True)
    for name, sha in graph['files'].items():
        verified_copy(qa/'v27/nlu'/name, out, sha)
    verified_copy(qa/'v22/nlu/direction.onnx', out, signs['sha'])
    with (out/'nlu.tsv').open('w', encoding='utf-8', newline='\n') as target:
        def row(*values):
            fields = list(map(str, values))
            if any(set(v).intersection('\t\n\r') for v in fields):
                raise ValueError('Invalid data field')
            target.write('\t'.join(fields)+'\n')

        def mapping(name, entries):
            for key, value in sorted(entries.items()):
                row(name, key, value)

        features = ending['weights'].keys() | fragment.delta.keys()
        row('v28', len(features))
        for word, idx in sorted(tokenizer['vocab'].items(), key=lambda item: item[1]):
            row('word', word, idx)
        for key, values in labels['domains'].items():
            row('domain', key, *values)
        row('labels', 'intent', *labels['acts'])
        row('labels', 'signs', *signs['keys'])
        row('labels', 'window_route', *graph['routes'])
        row('labels', 'window_percent', *graph['positions'])
        row('labels', 'explicit', *base16.TYPES)
        for name, values in zip(('route', 'value', 'answer', 'operation'), parent['labels'], strict=True):
            row('labels', name, *values)
        cfg = dict(parent['thresholds'], single=prior['single'])
        cfg.update({'movement.'+k: v for k, v in cfg.pop('movement').items()})
        cfg.update({k: base16.PARENT['main'][k] for k in ('offset','strength','act_threshold')})
        cfg.update(temperature=base16.PARENT['temperature'], direction=prior['threshold'],
                   limit=graph['max_tokens'], chars=tokenizer['max_input_chars_per_word'],
                   fragment=fragment.cut, buckets=direction.BUCKETS, width=direction.WIDTH, **vars(policy))
        mapping('threshold', cfg)
        mapping('tag', seats._LEXICON)
        mapping('pair', seats._PAIRS)
        mapping('axis', {word: axis for axis, words in places19.AXIS.items() for word in words})
        mapping('object', commands18._BY_WORD)
        mapping('amount', quantities._NUM)
        mapping('profile', clarify._PROFILE_NUM)
        mapping('ordinal', quantities._LEVELS)
        mapping('form', ending['lexicon'])
        mapping('weight', {k: ending['weights'].get(k, 0.) + fragment.delta.get(k, 0.)
                           for k in features})
        mapping('trend', {key: ('cooler' if sign else 'warmer')
                          for key, sign in runtime24.COMPARATIVES.items()})
        for name, terms in {
            'abort': requests18._ABORT, 'write': requests18._WRITE,
            'start': requests18.OPEN, 'stop': requests18.CLOSE, 'request': requests18._REQUEST,
            'open': places19.OPEN, 'close': places19.CLOSE, 'polite': requests18.POLITE,
            'state': requests18._STATE, 'infinitive': requests18._INFINITIVE,
            'camera': requests18.CAMERA, 'cameraOther': requests18.OTHER_CAMERA,
            'carplay': requests18.CARPLAY, 'plural': places19.PLURAL | places19.WINDOWS,
            'action': fragment28.COMMANDS, 'fan': quantities._FAN,
            'warmer': clarify._WARMER, 'cooler': clarify._COOLER,
            'window': places19.OBJECT, 'climate': quantities._CLIMATE, 'profileWords': clarify._PROFILE_WORDS,
            'unit': quantities._UNIT, 'shade': commands18._SHADE_MOTION,
        }.items():
            row('set', name, *sorted(terms))


if __name__ == '__main__':
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument('--qa', type=Path, required=True)
    args.add_argument('--out', type=Path, required=True)
    options = args.parse_args()
    export(options.qa.resolve(), options.out.resolve())
