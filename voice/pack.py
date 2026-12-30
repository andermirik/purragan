"""Make the three independent, data-only archives from the trained voice workspace."""
import argparse
import gzip
import hashlib
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

HERE = Path(__file__).resolve().parent
QUESTIONS = """Какое окно открыть?
Какое окно закрыть?
Левое или правое?
Переднее или заднее?
У какого кресла включить подогрев?
У какого кресла выключить подогрев?
У какого заднего кресла включить подогрев?
У какого заднего кресла выключить подогрев?
У какого переднего кресла включить подогрев?
У какого переднего кресла выключить подогрев?
Включить обогрев какого стекла?
Выключить обогрев какого стекла?
Какой профиль кресла вызвать?
Теплее или прохладнее?
Открыть багажник?
Закрыть багажник?
Открыть кар плей?
Включить круговой обзор?
Включить вентиляцию кресла водителя?
Выключить вентиляцию кресла водителя?
Повторите, пожалуйста?""".splitlines()


def speech(qa, directory):
    import numpy as np
    import soundfile as sf
    sys.path.insert(0, str(qa/'stand16'))
    import speaker
    voice = speaker.Speaker()
    prompts = {q: speaker.pronounce(q).replace('левое', 'лЕвое').replace('правое', 'прАвое')
               .replace('повторите, пожалуйста?', 'повторИте, пожАлуйста.') for q in QUESTIONS}
    # SprintTelemetry reports round(code*.75 - 48) for codes 0..254.
    prompts.update({f'Температура двигателя {t} °C': speaker.engine_phrase(t) for t in range(-48, 144)})
    with (directory/'prompts.tsv').open('w') as index:
        for i, (text, marked) in enumerate(prompts.items()):
            pcm = np.frombuffer(voice.render(marked), dtype='<i2').astype('float32') / 32768
            name = f'p{i}.ogg'
            sf.write(directory/name, pcm, speaker.RATE, subtype='VORBIS')
            if sf.info(directory/name).frames != len(pcm):
                raise ValueError(name)
            print(text, name, sep='\t', file=index)
    shutil.copyfile(qa/'stand16/confirmation.wav', directory/'success.wav')


def archive(destination, source, name):
    path = destination/(name+'.zip')
    size = 0
    with ZipFile(path, 'w') as out:
        for item in sorted(source.iterdir()):
            size += item.stat().st_size
            info = ZipInfo(item.name)
            info.compress_type = ZIP_DEFLATED
            with item.open('rb') as src, out.open(info, 'w') as dst:
                shutil.copyfileobj(src, dst, 1 << 20)
    digest = hashlib.sha256()
    with path.open('rb') as stream:
        for part in iter(lambda: stream.read(1 << 20), b''):
            digest.update(part)
    return f'{name} {path.stat().st_size} {size} {digest.hexdigest()}'


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--qa', type=Path, required=True)
    parser.add_argument('--vad', type=Path, required=True)
    parser.add_argument('--out', type=Path, required=True)
    parser.add_argument('--parts', nargs='+', choices=('asr', 'nlu', 'voice'), default=['asr', 'nlu', 'voice'])
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    qa = args.qa.resolve()
    for name in args.parts:
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            if name == 'asr':
                for f in ('model.onnx', 'tokens.txt', 'weights.bin'):
                    shutil.copyfile(qa/'speech/am/ort/model'/f, folder/f)
                with gzip.open(args.vad, 'rb') as vad, (folder/'silero_vad.onnx').open('wb') as out:
                    shutil.copyfileobj(vad, out)
                for f in ['GigaAM.txt', 'Silero.txt']:
                    shutil.copyfile(HERE/'licenses'/f, folder/f)
            elif name == 'nlu':
                subprocess.run([sys.executable, '-B', str(HERE/'nlu.py'), '--qa', str(qa), '--out', work], check=True)
                shutil.copyfile(HERE/'licenses/ruBERT.txt', folder/'ruBERT.txt')
            else:
                speech(qa, folder)
                with ZipFile(qa/'speech/tts/int8/weights/external-flow.zip') as tts:
                    for f in tts.namelist():
                        if f in ('NOTICE', 'LICENSE.txt') or f.startswith('licenses/'):
                            (folder/Path(f).name).write_bytes(tts.read(f))
            print(archive(args.out, folder, name), flush=True)


if __name__ == '__main__':
    main()
