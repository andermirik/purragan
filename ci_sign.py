"""Re-sign a tested dev APK and its receiver. No build scripts or secret files."""
import argparse
import base64
import hashlib
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import xml.etree.ElementTree as ET
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parent
RECEIVER = 'assets/receiver.apk'
V1_SIGNATURE = re.compile(r'META-INF/(?:MANIFEST\.MF|[^/]+\.(?:SF|RSA|DSA|EC)|SIG-[^/]+)', re.I)


def require(ok, message):
    if not ok:
        raise ValueError(message)


def expected():
    manifest = ET.parse(ROOT / 'nyanplay/AndroidManifest.xml').getroot()
    ns = '{http://schemas.android.com/apk/res/android}'
    app = dict(name='dev.univ.nyanplay', versionCode=manifest.get(ns+'versionCode'),
               versionName=manifest.get(ns+'versionName'))
    installer = (ROOT / 'nyanplay/ReceiverInstaller.java').read_text()
    receiver = dict(name=re.search(r'String PACKAGE = "([^"]+)"', installer)[1],
                    versionCode=re.search(r'int VERSION = (\d+);', installer)[1])
    cert = re.search(r'^CERT = "([a-f0-9]{64})"$', (ROOT / 'release.py').read_text(), re.M)[1]
    return app, receiver, cert


def run(*command, data=None, password=None):
    env = {k: os.environ[k] for k in ('PATH', 'JAVA_HOME', 'LANG', 'HOME') if k in os.environ}
    if password is not None:
        env['APK_PASSWORD'] = password
    result = subprocess.run(command, env=env, input=data, capture_output=True)
    require(result.returncode == 0, f'{Path(command[0]).name} failed ({result.returncode})')
    return result.stdout.decode('utf-8', errors='replace')


def apk_tools():
    return Path(os.environ['BUILD_TOOLS'])


def inspect(apk, fields):
    header = run(apk_tools()/'aapt2', 'dump', 'badging', apk).splitlines()[0]
    info = dict(re.findall(r"(\w+)='([^']*)'", header))
    require(fields.items() <= info.items(), f"Unexpected package or version for {fields['name']}")
    report = run('java', '-jar', apk_tools()/'lib/apksigner.jar', 'verify', '--print-certs', apk)
    digests = re.findall(r'certificate SHA-256 digest: ([0-9a-f]{64})', report)
    require(len(digests) == 1, 'Expected one signing certificate')
    return digests[0]


def entries(apk):
    with ZipFile(apk) as z:
        names = z.namelist()
        require(len(names) == len(set(names)), 'Duplicate APK entry')
        return {name: hashlib.sha256(z.read(name)).digest() for name in names
                if not V1_SIGNATURE.fullmatch(name)}


def verify_pair(apk, folder, cert=None):
    app, receiver, _ = expected()
    signer = inspect(apk, app)
    require(cert is None or signer == cert, 'Unexpected Purragan signing certificate')
    inner = folder / 'receiver.apk'
    with ZipFile(apk) as z, z.open(RECEIVER) as src, inner.open('wb') as dst:
        shutil.copyfileobj(src, dst)
    require(inspect(inner, receiver) == signer, 'Receiver and shell signers differ')
    return inner


def sign(source, output, key, password):
    # apksigner reads the PKCS12 keystore directly from the pipe.
    run('java', '-jar', apk_tools()/'lib/apksigner.jar', 'sign',
        '--ks', '/dev/stdin', '--ks-type', 'PKCS12', '--ks-pass', 'env:APK_PASSWORD',
        '--out', output, source, data=key, password=password)


def resign(dev, output, key, password, cert):
    require(key and password, 'Missing signing credentials')
    with tempfile.TemporaryDirectory() as work:
        folder = Path(work)
        inner = verify_pair(dev, folder)
        before = entries(dev)
        receiver = folder / 'signed-receiver.apk'
        sign(inner, receiver, key, password)
        require(inspect(receiver, expected()[1]) == cert, 'Wrong signing certificate')
        require(entries(inner) == entries(receiver), 'Receiver payload changed')
        # A fresh archive drops the previous APK signing block and v1 signatures.
        shell = folder / 'unsigned.apk'
        with ZipFile(dev) as src, ZipFile(shell, 'w') as dst:
            for item in src.infolist():
                if item.filename not in before:
                    continue
                if item.filename == RECEIVER:
                    dst.write(receiver, RECEIVER, compress_type=item.compress_type)
                else:
                    with src.open(item) as raw:
                        dst.writestr(item.filename, raw.read(), compress_type=item.compress_type)
        aligned = folder / 'aligned.apk'
        run(apk_tools()/'zipalign', '4', shell, aligned)
        signed = folder / 'Purragan.apk'
        sign(aligned, signed, key, password)
        verify_pair(signed, folder, cert)
        before[RECEIVER] = hashlib.sha256(receiver.read_bytes()).digest()
        require(entries(signed) == before, 'Shell payload or embedded receiver changed')
        if output is not None:
            output.parent.mkdir(exist_ok=True, parents=True)
            shutil.copyfile(signed, output)


if __name__ == '__main__':
    os.umask(0o077)
    parser = argparse.ArgumentParser()
    parser.add_argument('mode', choices=['release', 'verify-signing'])
    mode = parser.parse_args().mode
    output = Path('signed/Purragan.apk') if mode == 'release' else None
    store = os.environ.pop('PURRAGAN_KEYSTORE_BASE64')
    password = os.environ.pop('PURRAGAN_KEYSTORE_PASSWORD')
    key = base64.b64decode(''.join(store.split()), validate=True)
    app, receiver, cert = expected()
    resign(Path('input/Purragan.apk'), output, key, password, cert)
    print(f"Verified {app['name']} and {receiver['name']} certificate SHA-256: {cert}")
