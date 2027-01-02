"""Offline gate tests. No GitHub writes and no signing credentials."""
from pathlib import Path
import os
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import ci_release as ci
from check_native_cache import check

MAIN = 'a' * 40


class ReleaseGate(unittest.TestCase):
    def setUp(self):
        self.ref = {'object': {'type': 'commit', 'sha': MAIN}}
        self.latest = {'tag_name': 'v1.15.9', 'body': 'Сборка Android 100\r\n'}
        self.rules = {'total_count': 1, 'branch_policies': [{'name': 'main', 'type': 'branch'}]}
        self.routes = {
            '/git/ref/heads/main': self.ref,
            '/releases/latest': self.latest,
            ci.ENVIRONMENT: {'deployment_branch_policy': dict(protected_branches=False, custom_branch_policies=True)},
            ci.ENVIRONMENT+'/deployment-branch-policies': self.rules,
            '/git/matching-refs/tags/v1.15.10': [],
        }
        def activate(mock):
            self.addCleanup(mock.stop)
            return mock.start()
        activate(patch.dict(os.environ, GITHUB_REPOSITORY='andermirik/purragan',
                            GITHUB_REF='refs/heads/main', GITHUB_EVENT_NAME='push'))
        self.api = activate(patch.object(ci.release, 'github', side_effect=self.routes.__getitem__))
        activate(patch.object(ci.release, 'command', return_value=MAIN))
        self.voice = activate(patch.object(ci.release, 'check_voice'))
        activate(patch.object(ci.ci_sign, 'expected', return_value=(
            dict(versionName='1.15.10', versionCode='101'), {}, 'test')))
        self.notes = activate(patch.object(ci, 'notes', return_value='Release changes'))

    def test_version_bump_and_noop(self):
        self.assertEqual(ci.plan(MAIN, 'release'), 'release')
        self.voice.assert_called_once()
        self.latest.update(tag_name='v1.15.10', body='Сборка Android 101')
        self.api.reset_mock()
        self.assertEqual(ci.plan(MAIN, 'release'), 'skip')
        self.assertEqual(self.api.call_count, 2)
        self.voice.assert_called_once()
        self.notes.assert_called_once()

    def test_reject_inconsistent_bump_or_downgrade(self):
        for name, code in [('1.15.9', 101), ('1.15.10', 100), ('1.15.8', 102), ('bad', 104)]:
            with self.assertRaises(RuntimeError):
                ci.newer(name, code, self.latest)

    def test_only_main_and_manual_dev(self):
        with self.assertRaises(RuntimeError):
            ci.plan(MAIN, 'dev')
        with patch.dict(os.environ, GITHUB_EVENT_NAME='workflow_dispatch'):
            self.assertEqual(ci.plan(MAIN, 'dev'), 'dev')
            self.rules['total_count'] = 0
            with self.assertRaises(RuntimeError):
                ci.plan(MAIN, 'dev')
        for change in (dict(GITHUB_REF='refs/tags/main'), dict(GITHUB_REPOSITORY='fork/purragan'),
                       dict(GITHUB_EVENT_NAME='pull_request')):
            with patch.dict(os.environ, **change), self.assertRaises(RuntimeError):
                ci.plan(MAIN, 'release')
        self.ref['object']['sha'] = 'moved'
        with self.assertRaises(RuntimeError):
            ci.plan(MAIN, 'release')
        self.voice.assert_not_called()

    def test_verify_signing_is_manual_and_checks_main_and_environment(self):
        with self.assertRaises(RuntimeError):
            ci.plan(MAIN, 'verify-signing')
        with patch.dict(os.environ, GITHUB_EVENT_NAME='workflow_dispatch'):
            self.latest.update(tag_name='v1.15.10', body='Сборка Android 101')
            self.assertEqual(ci.plan(MAIN, 'verify-signing'), 'verify-signing')
            with patch.dict(os.environ, GITHUB_REF='refs/heads/feature/dev'), self.assertRaises(RuntimeError):
                ci.plan(MAIN, 'verify-signing')
            self.rules['total_count'] = 0
            with self.assertRaises(RuntimeError):
                ci.plan(MAIN, 'verify-signing')
        self.voice.assert_not_called()
        self.notes.assert_not_called()

    def test_tag_named_main_is_not_a_branch(self):
        for rule in [dict(type='branch', name='*'), dict(type='tag', name='main'), dict(name='main')]:
            self.rules['branch_policies'] = [rule]
            with self.assertRaises(RuntimeError):
                ci.plan(MAIN, 'release')
        self.rules.update(total_count=2, branch_policies=[dict(type='branch', name='main')])
        with self.assertRaises(RuntimeError):
            ci.plan(MAIN, 'release')
        self.voice.assert_not_called()

    def test_existing_tag_must_match(self):
        tag = 'v1.15.10'
        self.routes['/git/matching-refs/tags/'+tag] = [{'ref': 'refs/tags/'+tag}]
        self.routes['/git/ref/tags/'+tag] = self.ref
        self.assertTrue(ci.has_tag(tag, MAIN))
        self.routes['/git/ref/tags/'+tag] = {'object': {'type': 'commit', 'sha': 'taken'}}
        with self.assertRaises(RuntimeError):
            ci.plan(MAIN, 'release')
        self.voice.assert_not_called()

    def test_signing_environment_and_permissions(self):
        workflow = (ci.release.ROOT/'.github/workflows/purragan.yml').read_text()
        self.assertNotIn('pull_request_target', workflow)
        self.assertNotIn('pull_request:', workflow)
        self.assertEqual(workflow.count('contents: write'), 1)
        self.assertIn('branches: [main]', workflow)
        before, sign = workflow.split('  sign:\n', 1)
        sign, publish = sign.split('  publish:\n', 1)
        self.assertNotIn('secrets.', before + publish)
        self.assertEqual(sign.count('secrets.'), 2)
        self.assertIn('environment: purragan-release-signing', sign)
        self.assertIn('ci_release.py before-sign "$MODE"', sign)
        self.assertIn('ci_sign.py "$MODE"', sign)
        self.assertIn("needs.plan.outputs.mode == 'verify-signing'", sign)
        self.assertIn("if: needs.plan.outputs.mode == 'release'", sign.split('uses: actions/upload-artifact')[1])
        self.assertIn("if: needs.plan.outputs.mode == 'release'", publish.split('permissions:')[0])
        self.assertIn('contents: write', publish)
        self.assertNotIn('contents: write', before + sign)


class BuildCache(unittest.TestCase):
    def test_prune_only_rust_outputs_with_embedded_pem(self):
        with tempfile.TemporaryDirectory() as work:
            target = Path(work)
            clean = target/'libother.rlib'
            clean.write_bytes(b'other dependency')
            example = b'-----BEGIN PRIVATE KEY-----\n' + b'A'*64
            for suffix in ('.rlib', '.rmeta'):
                (target/('libsample' + suffix)).write_bytes(example)
            self.assertEqual(check(target, prune=True), 2)
            self.assertEqual(list(target.iterdir()), [clean])
            self.assertEqual(check(target), 0)
            for name in ('libsample.so', 'liblivi_aa-123.rlib'):
                path = target/name
                path.write_bytes(example)
                with self.assertRaises(ValueError):
                    check(target, prune=True)
                path.unlink()

    def test_only_dependencies_survive(self):
        with tempfile.TemporaryDirectory() as work:
            target = Path(work)
            lib = target/'libtls.rlib'
            marker = b'-----BEGIN PRIVATE KEY-----'
            lib.write_bytes(b'library string: ' + marker)
            check(target)
            lib.write_bytes(marker + b'\n' + b'A'*64)
            with self.assertRaises(ValueError):
                check(target)
            lib.unlink()
            for name in ('liblivi.so', 'liblivi_aa-123.rlib', 'app.apk', 'test.p12', 'hu-key.pem'):
                with self.subTest(name=name):
                    path = target/name
                    path.write_bytes(b'fixture')
                    with self.assertRaises(ValueError):
                        check(target)
                    path.unlink()


class ReceiverPackaging(unittest.TestCase):
    def test_shortcut_receiver_minimum_version_and_packaging_agree(self):
        root=Path(__file__).resolve().parents[1]
        receiver=ci.ci_sign.expected()[1]
        version=int(receiver['versionCode'])
        self.assertGreaterEqual(version, 110103,
            'Old receiver versions cannot handle the new signed shortcut action')
        package=(root/'package_apk.py').read_text()
        self.assertIn(f"versionCode','{version}'", package)
        suffix=f'test{version-110000}'
        self.assertIn(f"versionName','11.0.0-univ-{suffix}'", package)
        out=f'LIVI-UNI-V-{suffix}.apk'
        self.assertIn(f"out=base/'{out}'", package)
        self.assertIn(f'cp ../{out} assets/receiver.apk', (root/'nyanplay/build.sh').read_text())


if __name__ == '__main__':
    unittest.main()
