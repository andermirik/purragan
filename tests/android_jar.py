"""Resolve a host-test android.jar without installing a full Android toolchain."""
import hashlib
import os
from pathlib import Path
import sys
import tempfile
import urllib.request
from zipfile import ZipFile

# Official Google platform archives and the SHA-256 of android.jar inside each.
PLATFORMS = {
    "28": ("platform-28_r06.zip", "android-9/android.jar",
           "d20853d289a5161d9cf1c1268d7923076487d4fa68c970b0733e2d5a0ccfc3c5"),
    "36": ("platform-36_r02.zip", "android-36/android.jar",
           "d9eb9da824d9e247a352f570f01e1169e725b2954bca9e283a71786c59b59f9a"),
}


def resolve(api):
    override = os.environ.get("ANDROID_" + api)
    if override:
        return Path(override).resolve(strict=True)
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if sdk:
        jar = Path(sdk) / "platforms" / ("android-" + api) / "android.jar"
        if jar.is_file():
            return jar.resolve()

    archive, entry, digest = PLATFORMS[api]
    cache = Path(__file__).resolve().parents[1] / "toolchain" / "test-sdk"
    jar = cache / f"android-{api}.jar"
    if jar.is_file() and hashlib.sha256(jar.read_bytes()).hexdigest() == digest:
        return jar
    cache.mkdir(parents=True, exist_ok=True)
    print(f"Fetching {archive} for host tests", file=sys.stderr)
    with tempfile.TemporaryDirectory(dir=cache) as folder:
        source = Path(folder) / archive
        urllib.request.urlretrieve("https://dl.google.com/android/repository/" + archive, source)
        with ZipFile(source) as bundle:
            data = bundle.read(entry)
        if hashlib.sha256(data).hexdigest() != digest:
            raise ValueError(f"Unexpected android.jar in {archive}")
        tmp = Path(folder) / "android.jar"
        tmp.write_bytes(data)
        tmp.replace(jar)
    return jar


if __name__ == "__main__":
    print(resolve(sys.argv[1]))
