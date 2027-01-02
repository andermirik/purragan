"""Check the cleaned Cargo target before uploading it to Actions."""
from mmap import ACCESS_READ, mmap
from pathlib import Path
import re


def check(target):
    # livi-aa embeds a generated Android Auto identity. Match actual PEM
    # payloads, not just the marker strings used by TLS libraries.
    private_key = re.compile(rb'-----BEGIN (?:[A-Z0-9]+ )*PRIVATE KEY-----\r?\n[A-Za-z0-9+/]{48}')
    for path in target.rglob('*'):
        if path.is_symlink() or path.suffix in {'.apk', '.p12', '.pem', '.jks'}:
            raise ValueError('Unsafe file in Cargo cache')
        if not path.is_file() or not path.stat().st_size:
            continue
        if path.name.startswith('liblivi'):
            raise ValueError('Workspace library left in Cargo cache')
        with path.open('rb') as f, mmap(f.fileno(), 0, access=ACCESS_READ) as data:
            if private_key.search(data):
                raise ValueError('Embedded private key in Cargo cache')


if __name__ == '__main__':
    check(Path('target'))
