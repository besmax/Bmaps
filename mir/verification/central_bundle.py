# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Pin unsigned release inputs or create a verified Central ZIP locally."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
from zipfile import ZIP_DEFLATED, ZipFile

from candidate import GROUP, VERSION, require, validate
from rehearsal import activate, digest, gpg, inventory, packages, temporary_keys, verify


def check_native_paths(repo):
    for path in packages(repo):
        if path.suffix not in ('.aar', '.klib'):
            continue
        with ZipFile(path) as archive:
            for name in archive.namelist():
                if name.endswith(('.so', '.a')):
                    data = archive.read(name)
                    for root in (b'/Users/', b'/tmp/', b'/var/folders/'):
                        require(root not in data, f'local build path in {path.name}!{name}')


def pin(repo, revision):
    check_native_paths(repo)
    require(re.fullmatch('[a-f0-9]{40}', revision), 'revision')
    data = dict(group=GROUP, version=VERSION, revision=revision, files=inventory(repo))
    return hashlib.sha256(json.dumps(data, sort_keys=True).encode()).hexdigest()


def check_key(key, listing):
    require(re.fullmatch('[A-F0-9]{40}', key), 'full signing fingerprint')
    require('test@invalid.example' not in listing, 'rehearsal key')
    rows = [line.split(':') for line in listing.splitlines()]
    primary, = [row for row in rows if row[0] == 'sec']
    require(primary[1] not in ('e', 'r', 'd', 'i') and 's' in primary[11]
            and primary[14] == '+', 'usable signing primary key')
    require(next(row[9] for row in rows if row[0] == 'fpr') == key, 'primary fingerprint')


def pack(repo, output, files):
    with tempfile.TemporaryDirectory(dir=output.parent) as work:
        path = Path(work) / 'bundle.zip'
        with ZipFile(path, 'x', compression=ZIP_DEFLATED) as archive:
            for name in sorted(files):
                archive.write(repo / name, name)
        with ZipFile(path) as archive:
            require(archive.namelist() == sorted(files), 'ZIP entries')
            for name, expected in files.items():
                require(hashlib.sha256(archive.read(name)).hexdigest() == expected, name)
        os.link(path, output)


def release(repo, revision, expected, home, key, output):
    require(home.is_absolute() and home.is_dir(), 'dedicated signing home')
    require(output.parent.is_dir() and not output.is_symlink() and not output.exists(), 'new ZIP path')
    with tempfile.TemporaryDirectory() as work, temporary_keys() as verifier:
        staged = Path(work) / 'maven'
        activate(repo, staged)
        validate(staged)
        unsigned = inventory(staged)
        require(pin(staged, revision) == expected, 'unsigned release pin')
        check_key(key, gpg(home, '--with-colons', '--list-secret-keys', key))
        public = Path(work) / 'public.asc'
        gpg(home, '--armor', '--output', public, '--export', key)
        gpg(verifier, '--import', public)
        for file in sorted(packages(staged)):
            subprocess.run(['gpg', '--no-options', '--homedir', home, '--armor', '--digest-algo',
                            'SHA256', '--local-user', key + '!', '--detach-sign', file], check=True)
        files = inventory(staged)
        validate(staged, signed=True)
        for file in packages(staged):
            verify(verifier, key, file)
        require({name: files[name] for name in unsigned} == unsigned, 'changed inputs')
        pack(staged, output, files)
        print(f'{len(files)} files, {sum((staged / name).stat().st_size for name in files)} bytes')
        print(f'{GROUP}:{VERSION} {revision} {key} ZIP SHA-256 {digest(output)}')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('repository', type=Path)
    parser.add_argument('revision')
    actions = parser.add_subparsers(dest='action', required=True)
    actions.add_parser('pin')
    signer = actions.add_parser('sign')
    signer.add_argument('expected')
    signer.add_argument('home', type=Path)
    signer.add_argument('fingerprint')
    signer.add_argument('output', type=Path)
    args = parser.parse_args()
    if args.action == 'pin':
        validate(args.repository)
        print(pin(args.repository, args.revision))
    else:
        release(args.repository, args.revision, args.expected, args.home, args.fingerprint, args.output)
