"""Generate short offline replies separately from the installed voice-v1 archives."""
import argparse
import io
from pathlib import Path
import sys
import zlib

import numpy as np
import soundfile as sf

from pack import archive


def ogg(pcm, rate, serial):
    buffer = io.BytesIO()
    sf.write(buffer, pcm, rate, format='OGG', subtype='VORBIS', compression_level=.7)
    pages = bytearray(buffer.getvalue())
    # libsndfile randomises the stream serial. Set it consistently and recompute
    # each Ogg page checksum. Ogg processes bits MSB first, zlib LSB first.
    reverse = bytes(int(f'{n:08b}'[::-1], 2) for n in range(256))
    start = 0
    while start < len(pages):
        if pages[start:start + 4] != b'OggS':
            raise ValueError('Некорректная страница Ogg')
        body = start + 27 + pages[start + 26]
        end = body + sum(pages[start + 27:body])
        pages[start + 14:start + 18] = serial.to_bytes(4, 'little')
        pages[start + 22:start + 26] = bytes(4)
        crc = zlib.crc32(pages[start:end].translate(reverse), 0xffffffff) ^ 0xffffffff
        pages[start + 22:start + 26] = crc.to_bytes(4, 'big').translate(reverse)
        start = end
    return pages


def replies(speaker):
    yield 'Вентиляция кресла есть только у водителя', 'вентилЯция крЕсла есть тОлько у водИтеля.'
    for verb, marked in [('Включить', 'включИть'), ('Выключить', 'вЫключить')]:
        yield f'{verb} автоматический режим климата?', f'{marked} автоматИческий режИм клИмата?'
        yield f'{verb} обогрев заднего стекла или кресла?', f'{marked} обогрЕв зАднего стеклА или крЕсла?'
    for level in (1, 2, 3):
        question = f'Включить вентиляцию кресла водителя на {level}?'
        yield question, speaker.pronounce(question)
    for area in ('водИтеля', 'пассажИра', 'сзАди слЕва', 'сзАди спрАва'):
        yield (f'Поставить подогрев кресла {area.lower()} на 1?',
               f'постАвить подогрЕв крЕсла {area} на единИцу?')
    yield 'Поставить подогрев этих кресел на минимум?', 'постАвить подогрЕв Этих крЕсел на мИнимум?'

    # The last two digits determine case even after thousands and hundreds.
    # Exact multiples of 100 take range.km, only zero takes range.0.
    yield 'range.prefix', 'запАс хОда'
    yield 'range.lt1', 'мЕньше одногО киломЕтра.'
    yield 'range.1000', 'тЫсяча'
    for n in range(100, 1000, 100):
        yield f'range.{n}', speaker._HUNDREDS[n // 100]
    yield 'range.km', 'киломЕтров.'
    for n in range(100):
        number, degrees = speaker._amount(n, '').rsplit(' ', 1)
        yield f'range.{n}', f"{number} {degrees.replace('грАдус', 'киломЕтр')}."
    yield 'Какой профиль кресла нужен?', 'какОй прОфиль крЕсла нУжен?'
    yield 'Включить обогрев руля?', 'включИть обогрЕв рулЯ?'
    for verb, marked in [('Включить', 'включИть'), ('Выключить', 'вЫключить')]:
        yield f'{verb} обогрев руля и какого кресла?', f'{marked} обогрЕв рулЯ и какОго крЕсла?'


def generate(speaker, out):
    out.mkdir(parents=True, exist_ok=True)
    voice = speaker.Speaker()
    rate = speaker.RATE
    index = []
    for i, (key, phrase) in enumerate(replies(speaker), 1000):
        if any(c.isdigit() for c in phrase):
            raise ValueError(f'Число не записано словами в {key}')
        pcm = np.frombuffer(voice.render(phrase), dtype='<i2').astype('float32') / 32768
        # Keep a short natural gap when several parts of a number play back to back.
        audible = np.flatnonzero(np.abs(pcm) > .001)
        margin = rate // 30
        pcm = pcm[max(0, audible[0] - margin):audible[-1] + margin + 1]
        path = out / f'p{i}.ogg'
        path.write_bytes(ogg(pcm, rate, i))
        info = sf.info(path)
        decoded, hz = sf.read(path, dtype='float32')
        if (info.format != 'OGG' or info.subtype != 'VORBIS' or hz != rate or
                decoded.shape != pcm.shape or not np.isfinite(decoded).all() or
                np.max(np.abs(decoded)) < .005):
            raise ValueError(f'Некорректная запись {key}')
        index.append(f'{key}\t{path.name}\n')
    (out / 'prompts.tsv').write_text(''.join(index), encoding='utf-8')
    if {p.name for p in out.iterdir()} != {'prompts.tsv', *(line.rstrip().split('\t')[1] for line in index)}:
        raise ValueError('В каталоге есть посторонние файлы')
    print(archive(out.parent, out, out.name))


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--qa', type=Path, required=True)
    parser.add_argument('--out', type=Path, required=True)
    args = parser.parse_args()
    sys.path.insert(0, str(args.qa.resolve() / 'stand16'))
    import speaker
    generate(speaker, args.out)
