"""End-to-end signing check with a fresh, disposable PKCS12 and no GitHub access."""
import base64
import hashlib
import os
from pathlib import Path
import secrets
import shutil
import subprocess
import sys
import tempfile

root = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(root))
import ci_sign

source = Path(sys.argv[1]).resolve(strict=True)
with tempfile.TemporaryDirectory() as work:
    folder = Path(work)
    env = {k: os.environ[k] for k in ('JAVA_HOME', 'LANG', 'HOME', 'PATH', 'BUILD_TOOLS') if k in os.environ}
    env['PURRAGAN_KEYSTORE_PASSWORD'] = secrets.token_hex(18)
    args = ['-storetype', 'PKCS12', '-alias', 'test', '-keystore', 'test.p12',
            '-storepass:env', 'PURRAGAN_KEYSTORE_PASSWORD']
    subprocess.run(['keytool', '-genkeypair', *args, '-keyalg', 'RSA', '-keysize', '2048',
                    '-validity', '2', '-dname', 'CN=CI-test'], cwd=folder, env=env, check=True, capture_output=True)
    public = subprocess.check_output(['keytool', '-exportcert', *args], cwd=folder, env=env)
    digest = hashlib.sha256(public).hexdigest()
    env['PURRAGAN_KEYSTORE_BASE64'] = base64.b64encode((folder/'test.p12').read_bytes()).decode()
    (folder/'test.p12').unlink()
    (folder/'input').mkdir()
    shutil.copyfile(source, folder/'input/Purragan.apk')
    (folder/'nyanplay').mkdir()
    for name in ['nyanplay/AndroidManifest.xml', 'nyanplay/ReceiverInstaller.java', 'ci_sign.py']:
        shutil.copyfile(root/name, folder/name)

    def attempt(mode, expected, success):
        (folder/'release.py').write_text(f'CERT = "{expected}"\n')
        p = subprocess.run([sys.executable, '-I', '-B', 'ci_sign.py', mode], cwd=folder, env=env, capture_output=True)
        for key in ('PURRAGAN_KEYSTORE_BASE64', 'PURRAGAN_KEYSTORE_PASSWORD'):
            assert env[key].encode() not in p.stderr + p.stdout
        assert (p.returncode == 0) == success
        assert (digest.encode() in p.stdout) == success
        assert (folder/'signed/Purragan.apk').exists() == (success and mode == 'release')

    for mode in ('verify-signing', 'release'):
        attempt(mode, '0'*64, False)
        attempt(mode, digest, True)
    ci_sign.verify_pair(folder/'signed/Purragan.apk', folder, digest)
    print('OK rejected wrong certificate, re-signed and verified receiver and shell with disposable key')
