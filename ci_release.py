"""Plan a main release, re-check it before signing, or publish a verified signed pair."""
from pathlib import Path
import os
import re
import sys
import tempfile
import xml.etree.ElementTree as ET

import ci_sign
import release
from release import require

ENVIRONMENT = '/environments/purragan-release-signing'


def version(name):
    require(re.fullmatch(r'[0-9]+(?:\.[0-9]+)*', name), 'Invalid Android version')
    parts = [int(part) for part in name.split('.')]
    while parts and not parts[-1]:
        parts.pop()
    return tuple(parts)


def newer(name, code, latest):
    previous = re.search(r'^Сборка Android (\d+)\s*$', latest['body'], re.M)
    require(previous, 'Missing Latest versionCode')
    tag = latest['tag_name']
    if tag == 'v' + name and int(previous[1]) == code:
        return False
    require(version(name) > version(tag.removeprefix('v')) and code > int(previous[1]),
            'Increase both versionName and versionCode before publishing')
    return True


def notes(name):
    key = 'changes_' + name.replace('.', '_')
    values = ET.parse(release.ROOT/'nyanplay/res/values/updates.xml')
    rows = values.findall(f"./string[@name='{key}']")
    require(len(rows) == 1 and (rows[0].text or '').strip(), f'Missing or duplicate {key}')
    return rows[0].text.strip().replace('\\n', '\n')


def check_main(commit):
    require(os.environ['GITHUB_REPOSITORY'] == release.REPO and
            os.environ['GITHUB_REF'] == 'refs/heads/main' and
            os.environ['GITHUB_EVENT_NAME'] in ('push', 'workflow_dispatch'),
            'Only an official main run can build an APK')
    require(release.command('git', 'rev-parse', 'HEAD') == commit, 'Wrong checkout')
    require(release.github('/git/ref/heads/main')['object']['sha'] == commit, 'main advanced')


def check_environment():
    env = release.github(ENVIRONMENT)
    require(env['deployment_branch_policy'] == dict(protected_branches=False, custom_branch_policies=True),
            'Expected selected deployment branches')
    rules = release.github(ENVIRONMENT + '/deployment-branch-policies')
    require(rules['total_count'] == 1 and
            [(r.get('type'), r['name']) for r in rules['branch_policies']] == [('branch', 'main')],
            'Only Branch main is allowed to sign')


def has_tag(tag, commit):
    ref = 'refs/tags/' + tag
    refs = release.github('/git/matching-refs/tags/' + tag)
    if not any(r['ref'] == ref for r in refs):
        return False
    release.check_refs(commit, tag)
    return True


def plan(commit, mode):
    check_main(commit)
    if mode in ('dev', 'verify-signing'):
        require(os.environ['GITHUB_EVENT_NAME'] == 'workflow_dispatch', 'Test builds are manual')
        check_environment()
        return mode
    require(mode == 'release', 'Invalid build mode')
    app, _, _ = ci_sign.expected()
    name = app['versionName']
    if not newer(name, int(app['versionCode']), release.github('/releases/latest')):
        print(f'{name} already published, skipping build and signing')
        return 'skip'
    notes(name)
    check_environment()
    has_tag('v' + name, commit)
    release.check_voice()
    print('Release candidate', name, commit)
    return 'release'


def publish(commit, apk):
    app, _, cert = ci_sign.expected()
    with tempfile.TemporaryDirectory() as work:
        folder = Path(work)
        ci_sign.verify_pair(apk, folder, cert)
        text = folder/'notes.md'
        text.write_text(notes(app['versionName']), encoding='utf-8')
        spec, code, digest = release.inspect_apk(apk, text)
    tag = spec['tag_name']
    check_main(commit)
    if not has_tag(tag, commit):
        release.github('/git/refs', method='POST', payload=dict(ref='refs/tags/'+tag, sha=commit))
    release.publish(commit, spec, code, apk, digest, True)


if __name__ == '__main__':
    phase = sys.argv[1]
    commit = os.environ['GITHUB_SHA']
    mode = plan(commit, sys.argv[2] if phase in ('plan', 'before-sign') else 'release')
    if phase == 'plan':
        with open(os.environ['GITHUB_OUTPUT'], 'a') as output:
            print(f'mode={mode}', file=output)
    elif phase == 'before-sign':
        require(mode in ('release', 'verify-signing'), 'Signing is not allowed')
    elif phase == 'publish':
        if mode == 'release':
            publish(commit, Path('signed/Purragan.apk'))
    else:
        raise ValueError('Unknown phase')
