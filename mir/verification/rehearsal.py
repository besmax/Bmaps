# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Exercise a signed deployment locally. No credentials or remote transport."""
import argparse
from contextlib import contextmanager
import hashlib
import re
import json
from pathlib import Path
import shutil
import subprocess
import tempfile

from candidate import GROUP, VERSION, HASHES, require, validate


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def inventory(directory):
    result = {}
    for path in sorted(directory.rglob('*')):
        require(not path.is_symlink(), path)
        if path.is_file():
            result[path.relative_to(directory).as_posix()] = digest(path)
    return result


def activate(source, destination, check=None):
    if destination.exists():
        raise FileExistsError(destination)
    destination.parent.mkdir(exist_ok=True, parents=True)
    with tempfile.TemporaryDirectory(dir=destination.parent) as work:
        staged = Path(work) / 'repository'
        original = inventory(source)
        shutil.copytree(source, staged)
        require(inventory(staged) == original, 'copy')
        if check:
            check(staged)
        staged.rename(destination)


def gpg(home, *args):
    return subprocess.check_output(['gpg', '--no-options', '--homedir', home, '--batch',
                                    '--no-auto-key-retrieve', *args], stderr=subprocess.PIPE).decode()


def packages(root):
    return [p for p in root.rglob('*') if p.is_file() and p.suffix[1:] not in (*HASHES, 'asc')]


def sign(home, fingerprint, path):
    gpg(home, '--armor', '--local-user', fingerprint, '--detach-sign', path)


@contextmanager
def temporary_keys():
    with tempfile.TemporaryDirectory(prefix='mir-keys-', dir='/private/tmp') as home:
        try:
            yield home
        finally:
            subprocess.run(['gpgconf', '--homedir', home, '--kill', 'all'], check=True)


def verify(home, fingerprint, path):
    status = gpg(home, '--status-fd', '1', '--verify', str(path) + '.asc', path)
    statuses = [line.split() for line in status.splitlines() if line.startswith('[GNUPG:] ')]
    require(any(line[1] == 'GOODSIG' for line in statuses), path)
    require([line[2] for line in statuses if line[1] == 'VALIDSIG'] == [fingerprint], path)


def prepare(repository, run, revision):
    require(re.fullmatch('[a-f0-9]{40}', revision), 'revision')
    validate(repository)
    run.mkdir(parents=True, exist_ok=False)
    bundle = run / 'upload'
    payload = bundle / 'maven'
    activate(repository, payload)
    with temporary_keys() as home:
        gpg(home, '--pinentry-mode', 'loopback', '--passphrase', '', '--quick-generate-key',
            'Mir local rehearsal <test@invalid.example>', 'rsa3072', 'sign', '1d')
        listing = gpg(home, '--with-colons', '--list-keys')
        key = next(line.split(':')[9] for line in listing.splitlines() if line.startswith('fpr:'))
        gpg(home, '--armor', '--output', bundle / 'test-key.asc', '--export', key)
        for file in packages(payload):
            sign(home, key, file)
        manifest = bundle / 'manifest.json'
        manifest.write_text(json.dumps(dict(group=GROUP, version=VERSION, revision=revision,
                                            testOnly=True, files=inventory(payload)), sort_keys=True))
        sign(home, key, manifest)
    print(f'Local test fingerprint {key}\nManifest SHA-256 {digest(manifest)}')


def check_revision(actual, expected):
    require(actual == expected and re.fullmatch('[a-f0-9]{40}', actual), 'reviewed revision')


def inspect(bundle, key, expected, revision):
    require({p.name for p in bundle.iterdir()} ==
            {'maven', 'test-key.asc', 'manifest.json', 'manifest.json.asc'}, 'bundle')
    require(not any(p.is_symlink() for p in bundle.iterdir()), 'bundle links')
    manifest = bundle / 'manifest.json'
    require(digest(manifest) == expected, 'manifest digest')
    payload = bundle / 'maven'
    with temporary_keys() as home:
        gpg(home, '--import', bundle / 'test-key.asc')
        verify(home, key, manifest)
        data = json.loads(manifest.read_text())
        check_revision(data['revision'], revision)
        require(data['testOnly'] and data['group'] == GROUP and data['version'] == VERSION, 'identity')
        require(inventory(payload) == data['files'], 'changed deployment')
        validate(payload, signed=True)
        for file in packages(payload):
            verify(home, key, file)


def deploy(run, key, expected, revision, promote):
    source = run / ('validated' if promote else 'upload')
    target = run / ('published' if promote else 'validated')
    inspect(source, key, expected, revision)
    activate(source, target, lambda copy: inspect(copy, key, expected, revision))
    print(target / 'maven')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('run', type=Path)
    actions = parser.add_subparsers(dest='operation', required=True)
    build = actions.add_parser('prepare')
    build.add_argument('repository', type=Path)
    build.add_argument('revision')
    for operation in ('validate', 'promote'):
        command = actions.add_parser(operation)
        command.add_argument('fingerprint')
        command.add_argument('digest')
        command.add_argument('revision')
    args = parser.parse_args()
    if args.operation == 'prepare':
        prepare(args.repository, args.run, args.revision)
    else:
        deploy(args.run, args.fingerprint, args.digest, args.revision, args.operation == 'promote')
