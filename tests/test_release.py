"""Simulate the GitHub release lifecycle without network or credentials."""
from contextlib import redirect_stdout
from copy import deepcopy
import io
from pathlib import Path
import sys
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import release


class Publication(unittest.TestCase):
    def setUp(self):
        self.spec = dict(tag_name="v2.0.0", name="Purragan 2.0.0", body="Сборка Android 110")
        self.latest = dict(id=1, body="Сборка Android 109")
        self.row = None
        self.writes = []
        self.apk = Path(__file__)
        self.asset = dict(name="Purragan.apk", state="uploaded", size=self.apk.stat().st_size,
                          digest="sha256:expected")
        self.main = "head"

    def api(self, path, *, method="GET", payload=None, apk=None):
        if method != "GET":
            self.writes.append((method, path))
        if path.startswith("/git/ref/"):
            return {"object": dict(type="commit", sha=self.main)}
        if path == "/releases/latest":
            return self.latest
        if path == "/releases?per_page=30":
            return [self.row] if self.row else []
        if path == "/releases" and method == "POST":
            self.row = dict(payload, id=2, assets=[], html_url="release")
        elif path == "/releases/2/assets?name=Purragan.apk" and method == "POST":
            self.assertEqual(apk, self.apk)
            self.row["assets"].append(self.asset)
            return self.asset
        elif path == "/releases/2" and method == "PATCH":
            self.assertEqual(payload, dict(draft=False, make_latest="true"))
            self.row.update(payload)
            self.latest = self.row
        elif path != "/releases/2" or method != "GET":
            self.fail(path)
        return deepcopy(self.row)

    def invoke(self, write=True):
        with patch.object(release, "github", self.api), patch.object(release, "check_voice"), redirect_stdout(io.StringIO()):
            release.publish("head", self.spec, 110, self.apk, "sha256:expected", write)

    def test_check_publish_repeat(self):
        self.invoke(False)
        self.assertEqual(self.writes, [])
        self.invoke()
        self.assertEqual(len(self.writes), 3)
        self.assertFalse(self.latest["draft"])
        self.invoke()
        self.assertEqual(len(self.writes), 3)

    def test_bad_upload_then_resume_without_upload(self):
        self.asset["digest"] = "sha256:wrong"
        with self.assertRaisesRegex(RuntimeError, "SHA-256"):
            self.invoke()
        self.assertTrue(self.row["draft"])
        self.assertEqual(len(self.writes), 2)
        self.asset["digest"] = "sha256:expected"
        self.invoke()
        self.assertEqual(self.writes[2:], [("PATCH", "/releases/2")])

    def test_moved_main_or_old_code(self):
        self.main = "other"
        with self.assertRaisesRegex(RuntimeError, "HEAD"):
            self.invoke()
        self.main = "head"
        self.latest["body"] = "Сборка Android 110"
        with self.assertRaisesRegex(RuntimeError, "versionCode"):
            self.invoke()
        self.assertEqual(self.writes, [])


if __name__ == "__main__":
    unittest.main()
