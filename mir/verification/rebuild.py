# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.


"""Compare unsigned artifacts and diagnose AAR and KLIB differences from two validated candidate repositories."""
import hashlib
import sys
from pathlib import Path
from zipfile import ZipFile


def inventory(root):
    entries = {}
    for suffix in ('.aar', '.klib'):
        archives = list(root.rglob('*' + suffix))
        if not archives:
            raise ValueError(f'No {suffix} files under {root}')
        for path in archives:
            with ZipFile(path) as archive:
                for entry in archive.infolist():
                    if entry.is_dir():
                        continue
                    key = f'{path.relative_to(root)}!{entry.filename}'
                    if key in entries:
                        raise ValueError(f'Duplicate {key}')
                    entries[key] = hashlib.sha256(archive.read(entry)).digest()
    for path in root.rglob('*'):
        if path.is_file() and path.suffix not in ('.md5', '.sha1', '.sha256', '.sha512', '.asc'):
            entries[path.relative_to(root).as_posix()] = hashlib.sha256(path.read_bytes()).digest()
    return entries


def compare(first, second):
    a, b = inventory(first), inventory(second)
    changed = sorted(key for key in a.keys() | b.keys() if a.get(key) != b.get(key))
    if changed:
        raise ValueError('Different payloads:\n' + '\n'.join(changed))
    members = sum('!' in key for key in a)
    print(f'Matched {len(a) - members} artifacts and {members} AAR and KLIB entries')


if __name__ == '__main__':
    compare(*map(Path, sys.argv[1:]))
