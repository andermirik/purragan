"""Check the cleaned Cargo target before uploading it to Actions."""
import argparse
from mmap import ACCESS_READ, mmap
from pathlib import Path
import re


def check(target, *, prune=False):
    # livi-aa embeds a generated Android Auto identity. Match actual PEM
    # payloads, not just the marker strings used by TLS libraries.
    private_key = re.compile(rb'-----BEGIN (?:[A-Z0-9]+ )*PRIVATE KEY-----\r?\n[A-Za-z0-9+/]{48}')
    removed = 0
    for path in target.rglob('*'):
        if path.is_symlink() or path.suffix in {'.apk', '.p12', '.pem', '.jks'}:
            raise ValueError('Unsafe file in Cargo cache')
        if not path.is_file() or not path.stat().st_size:
            continue
        if path.name.startswith('liblivi'):
            raise ValueError('Workspace library left in Cargo cache')
        with path.open('rb') as f, mmap(f.fileno(), 0, access=ACCESS_READ) as data:
            if not private_key.search(data):
                continue
        # Some crates embed documentation with PEM examples. Leave the
        # entire output out of the cache so Cargo can rebuild it normally.
        if not prune or path.suffix not in {'.rlib', '.rmeta'}:
            raise ValueError('Embedded private key in Cargo cache')
        path.unlink()
        removed += 1
    return removed


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('--prune', action='store_true', help='Drop Rust outputs with PEM data from the disposable CI target')
    removed = check(Path('target'), prune=parser.parse_args().prune)
    print(f'Excluded {removed} compiled Rust files with PEM data')
