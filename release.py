"""Publish a signed Purragan APK from an already pushed main and tag."""
import argparse
from functools import cache
import hashlib
import http.client
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import sys
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parent
REPO = "andermirik/purragan"
CERT = "9b5e6f1eb2839429122d6468c60c439caa1ec8fd32d9f876690936d43266d495"
APK = "Purragan.apk"


def require(ok, message):
    if not ok:
        raise RuntimeError(message)


def command(*args):
    return subprocess.check_output(args, cwd=ROOT, text=True).strip()


@cache
def github_token():
    token = os.environ.get("GITHUB_TOKEN")
    if not token:
        for line in (Path.home() / ".env").read_text().splitlines():
            if line.startswith("GITHUB_TOKEN="):
                token = shlex.split(line, comments=True)[0].partition("=")[2]
                break
    require(token, "Нужен GITHUB_TOKEN")
    return token


def github(path, *, method="GET", payload=None, apk=None):
    host = "uploads.github.com" if apk else "api.github.com"
    headers = {"User-Agent": "Purragan-release", "Accept": "application/vnd.github+json"}
    headers["Authorization"] = "Bearer " + github_token()
    data = None
    if payload is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(payload)
    conn = http.client.HTTPSConnection(host, timeout=300, blocksize=262144)
    try:
        if apk:
            headers["Content-Type"] = "application/vnd.android.package-archive"
            headers["Content-Length"] = str(apk.stat().st_size)
            data = apk.open("rb")
        conn.request(method, "/repos/" + REPO + path, body=data, headers=headers)
        response = conn.getresponse()
        require(response.status in (200, 201), f"{method} {path} HTTP {response.status}")
        return json.load(response)
    finally:
        if apk and data is not None:
            data.close()
        conn.close()


def inspect_apk(apk, notes):
    tools = Path(os.environ["BUILD_TOOLS"]).resolve()
    manifest = ET.parse(ROOT / "nyanplay/AndroidManifest.xml").getroot()
    android = "{http://schemas.android.com/apk/res/android}"
    version = manifest.attrib[android + "versionName"]
    code = int(manifest.attrib[android + "versionCode"])
    package = command(tools / "aapt2", "dump", "badging", apk).splitlines()[0]
    fields = dict(re.findall(r"(\w+)='([^']*)'", package))
    require((fields["name"], fields["versionName"], fields["versionCode"]) ==
            (manifest.attrib["package"], version, str(code)), "APK не соответствует манифесту")
    certs = command("java", "-jar", tools / "lib/apksigner.jar", "verify", "--print-certs", apk)
    require(re.findall(r"certificate SHA-256 digest: (\w+)", certs) == [CERT], "Чужая подпись APK")
    header = f"Сборка Android {code}"
    body = notes.read_text(encoding="utf-8").strip()
    require(body, "Пустое описание")
    if not body.startswith(header + "\n"):
        body = header + "\n\n" + body
    require(re.findall(r"^Сборка Android .*", body, re.M) == [header], "Проверьте код в описании")
    with apk.open("rb") as stream:
        digest = "sha256:" + hashlib.file_digest(stream, "sha256").hexdigest()
    print(version, code, digest, flush=True)
    return dict(tag_name="v" + version, name="Purragan " + version, body=body), code, digest


def check_refs(commit, tag):
    for ref in ("heads/main", "tags/" + tag):
        obj = github("/git/ref/" + ref)["object"]
        if obj["type"] == "tag":
            obj = github("/git/tags/" + obj["sha"])["object"]
        require(obj["type"] == "commit" and obj["sha"] == commit, ref + " не совпадает с HEAD")


def check_voice():
    releases = {}
    for line in (ROOT / "voice/parts.txt").read_text().splitlines():
        name, size, _, digest, tag = line.split()
        if tag not in releases:
            release = github("/releases/tags/" + tag)
            require(not release["draft"] and not release["prerelease"], tag)
            releases[tag] = {a["name"]: a for a in release["assets"]}
        asset = releases[tag][name + ".zip"]
        require(asset["state"] == "uploaded" and asset["size"] == int(size)
                and asset["digest"] == "sha256:" + digest, tag + "/" + name)


def check_release(row, spec, apk, digest, draft):
    require(row["draft"] == draft and not row["prerelease"]
            and row["tag_name"] == spec["tag_name"] and row["name"] == spec["name"]
            and (row["body"] or "").replace("\r\n", "\n").strip() == spec["body"],
            "Релиз с этим тегом отличается от ожидаемого")
    if row["assets"] or not draft:
        require(len(row["assets"]) == 1, "Ожидается только Purragan.apk")
        asset = row["assets"][0]
        require(asset["name"] == APK and asset["state"] == "uploaded"
                and asset["size"] == apk.stat().st_size and asset["digest"] == digest,
                "Размер, имя, статус или SHA-256 APK не совпадают")


def publish(commit, spec, code, apk, digest, write):
    tag = spec["tag_name"]
    check_refs(commit, tag)
    check_voice()
    latest = github("/releases/latest")
    rows = [r for r in github("/releases?per_page=30") if r["tag_name"] == tag]
    require(len(rows) <= 1, "Несколько релизов с одним тегом")
    row = rows[0] if rows else None
    if row:
        check_release(row, spec, apk, digest, row["draft"])
        if not row["draft"]:
            require(latest["id"] == row["id"], "Релиз опубликован, но не Latest")
            print("Latest", row["html_url"])
            return
    previous = re.search(r"^Сборка Android (\d+)\s*$", latest["body"], re.M)
    require(previous and code > int(previous[1]), "Проверьте versionCode относительно Latest")
    if not write:
        print("Проверка пройдена. Для публикации добавьте --publish")
        return
    if not row:
        row = github("/releases", method="POST", payload=dict(
            spec, target_commitish=commit, draft=True, prerelease=False, make_latest="false"))
        check_release(row, spec, apk, digest, True)
    path = "/releases/" + str(row["id"])
    if not row["assets"]:
        print("Загрузка", APK, flush=True)
        github(path + "/assets?name=" + APK, method="POST", apk=apk)
    draft = github(path)
    check_release(draft, spec, apk, digest, True)
    require(draft["assets"], "В черновике нет APK")
    check_refs(commit, tag)
    require(github("/releases/latest")["id"] == latest["id"], "Latest изменился")
    result = github(path, method="PATCH", payload=dict(draft=False, make_latest="true"))
    check_release(result, spec, apk, digest, False)
    require(github("/releases/latest")["id"] == result["id"], "Перепроверьте Latest")
    print("Latest", result["html_url"])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("notes", type=Path, help="Описание релиза в Markdown")
    parser.add_argument("--apk", type=Path, default=ROOT / "nyanplay" / APK)
    parser.add_argument("--publish", action="store_true", help="Опубликовать как Latest")
    args = parser.parse_args()
    remote = command("git", "remote", "get-url", "--push", "origin")
    require(remote.removesuffix(".git") in ("git@github.com:" + REPO, "https://github.com/" + REPO),
            "Проверьте origin")
    if args.publish:
        require(not command("git", "status", "--porcelain", "--untracked-files=no"),
                "Есть изменения отслеживаемых файлов")
    commit = command("git", "rev-parse", "HEAD")
    apk = args.apk.resolve()
    spec, code, digest = inspect_apk(apk, args.notes)
    publish(commit, spec, code, apk, digest, args.publish)


if __name__ == "__main__":
    try:
        main()
    except RuntimeError as exc:
        sys.exit(str(exc))
    except (OSError, ValueError, KeyError, subprocess.CalledProcessError, http.client.HTTPException) as exc:
        sys.exit("Ошибка проверки или публикации: " + type(exc).__name__ + " " + str(getattr(exc, "filename", "") or ""))
