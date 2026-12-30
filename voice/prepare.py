"""Add the ARM64 CPU runtime to the signed application. Never embed voice models."""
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
shutil.copyfile(here/'parts.txt', app/'assets/voice.txt')
