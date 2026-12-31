"""Add the ARM64 CPU runtime to the signed application. Only the voice catalog ships in the APK."""
import hashlib
from pathlib import Path
import shutil
import urllib.request
from zipfile import ZipFile

here = Path(__file__).resolve().parent
app = here.parent/'nyanplay'
runtime = app/'build/ort'
libs = runtime/'lib/arm64-v8a'
libs.mkdir(parents=True, exist_ok=True)
version = '1.23.2'
digest = '82048d1f462218adae4ba76477089ab0ba76093d84f733540066db1a8ba6b827'
aar = here.parent/f'toolchain/onnxruntime-android-{version}.aar'
if not aar.exists():
    aar.parent.mkdir(exist_ok=True)
    url = f'https://repo.maven.apache.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/{version}/{aar.name}'
    with urllib.request.urlopen(url, timeout=60) as response:
        blob = response.read()
    if hashlib.sha256(blob).hexdigest() != digest:
        raise ValueError('Unexpected ONNX Runtime archive')
    aar.write_bytes(blob)
if hashlib.sha256(aar.read_bytes()).hexdigest() != digest:
    raise ValueError('Unexpected ONNX Runtime archive')
with ZipFile(aar) as bundle:
    bundle.extract('classes.jar', runtime)
    for name in ('libonnxruntime.so', 'libonnxruntime4j_jni.so'):
        (libs/name).write_bytes(bundle.read('jni/arm64-v8a/'+name))
for name in ('OnnxRuntime.txt', 'ThirdPartyNotices.txt'):
    shutil.copyfile(here/'licenses'/name, app/'assets'/name)
# Released archives can live outside the checkout. Verify local exports against
# the same catalog used by the downloader, never embed them in the application.
catalog = here/'parts.txt'
for line in catalog.read_text('ascii').splitlines():
    name, size, expanded, sha, tag = line.split()
    archive = here/(name+'.zip')
    if archive.is_file():
        with ZipFile(archive) as bundle:
            unpacked = sum(item.file_size for item in bundle.infolist())
        if (archive.stat().st_size != int(size) or unpacked != int(expanded)
                or hashlib.sha256(archive.read_bytes()).hexdigest() != sha):
            raise ValueError(f'Unexpected voice archive: {name}')
shutil.copyfile(catalog, app/'assets/voice.txt')
