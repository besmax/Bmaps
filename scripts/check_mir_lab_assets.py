# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Check the offline Mir Lab media in a packaged APK or iOS .app."""

import argparse
from collections import Counter
import hashlib
from pathlib import Path
import re
import struct
import sys
import zipfile


RESOURCE = "composeResources/bmaps.feature.viewer.generated.resources/files/lab/"
LAB_KEY = re.compile(rb"^[^|\r\n]+\|lab_[^|\r\n]+\|", re.MULTILINE)
LAB_VALUES = re.compile(
    r"(?:^|/)composeResources/bmaps\.feature\.viewer\.generated\.resources/"
    r"values(?:-[^/]+)?/(?:offline_renderer|lab(?:admission|art|diag|tour)?)\.commonMain\.cvr$"
)
DIGESTS = {
    "credits.txt": "b5b2ee8d54e041194c22893ab55f64e259bb57ec6938738e775870f00204f067",
    "world.bin": "ba3972a40d54a136217151ea6bd69a6357adb946ac3910264b31ab3a8ea7124a",
    "photo0.jpg": "80fff49522d2191e96199179a4ce0b97852e215666bf7b814cf429e4bff90da3",
    "photo1.jpg": "b161182025a5e9b86e303dd9cafc5f0e0278d0cd806c347fe7521cc486e6aead",
    "photo2.jpg": "f96940e27dfee48f47d086212c4ead1e0ac2d42d5752b309faa62d778d11c455",
    "photo3.jpg": "e5951f97d2d8a09faa03b7a5ce0a70038d52439f493c26af7c2619cfe42784fe",
}
TILE_COUNT = sum(4 ** level for level in range(5))


def check_jpeg(data, side, photo=False):
    if not data.startswith(b"\xff\xd8"):
        raise ValueError("missing JPEG start marker")
    offset = 2
    in_scan = saw_frame = saw_scan = False
    while offset < len(data):
        if in_scan:
            offset = data.find(b"\xff", offset)
            if offset < 0:
                break
        if data[offset] != 255:
            raise ValueError("invalid JPEG marker")
        while offset < len(data) and data[offset] == 255:
            offset += 1
        if offset == len(data):
            break
        marker = data[offset]
        offset += 1
        if in_scan and (marker == 0 or 0xD0 <= marker <= 0xD7):
            continue
        in_scan = False
        if marker == 0xD9:
            if not saw_frame or not saw_scan or offset != len(data):
                raise ValueError("incomplete JPEG or trailing data")
            return
        if offset + 2 > len(data):
            break
        length = int.from_bytes(data[offset:offset + 2], "big")
        end = offset + length
        if length < 2 or end > len(data):
            raise ValueError("invalid JPEG segment length")
        body = offset + 2
        if photo and (0xE0 <= marker <= 0xEF or marker == 0xFE):
            # Only the standard JFIF header with no embedded thumbnail is expected.
            if not (marker == 0xE0 and length == 16 and data.startswith(b"JFIF\0", body)
                    and data[end - 2:end] == b"\0\0"):
                raise ValueError(f"unexpected JPEG metadata marker FF{marker:02X}")
        if marker in (0xC0, 0xC1, 0xC2):
            if length < 8 or struct.unpack_from(">HH", data, body + 1) != (side, side):
                raise ValueError(f"expected a {side}x{side} JPEG")
            saw_frame = True
        if marker == 0xDA:
            in_scan = saw_scan = True
        offset = end
    raise ValueError("truncated JPEG")


def check_world(data):
    offset = count = 0
    while offset < len(data):
        if len(data) - offset < 4:
            raise ValueError(f"truncated tile length at record {count}")
        size = struct.unpack_from(">I", data, offset)[0]
        offset += 4
        if size > len(data) - offset:
            raise ValueError(f"truncated tile at record {count}")
        try:
            check_jpeg(data[offset:offset + size], 256)
        except ValueError as error:
            raise ValueError(f"tile {count}: {error}") from error
        offset += size
        count += 1
    if count != TILE_COUNT:
        raise ValueError(f"expected {TILE_COUNT} tiles, found {count}")


def check_normal(paths, read):
    markers = tuple(value.encode(encoding)
                    for value in ("files/lab/world.bin", "lab_entry_hint", "MirLabAtlas")
                    for encoding in ("ascii", "utf-16le"))
    errors = []
    for path in sorted(paths):
        if "/files/lab/" in "/" + path or path.endswith("/files/terrain/innsbruck.bin") or LAB_VALUES.search(path):
            errors.append(f"unexpected lab asset: {path}")
        elif path.endswith(".cvr") and LAB_KEY.search(read(path)):
            errors.append(f"unexpected lab strings: {path}")
        elif (re.fullmatch(r"classes[0-9]*\.dex", path) or path == "Bmaps"
              or path.endswith(".dylib") or ".framework/" in path and Path(path).stem == Path(path).parent.stem):
            data = read(path)
            if any(marker in data for marker in markers):
                errors.append(f"unexpected lab code in {path}")
    return errors


def check_entries(paths, read, root, expect, require_ui):
    if expect == "normal":
        return check_normal(paths, read)
    paths = list(paths)
    entries = Counter(path for path in paths if "/files/lab/" in "/" + path)
    expected = {root + RESOURCE + name: name for name in DIGESTS}
    errors = [f"unexpected lab asset: {path}" for path in sorted(entries.keys() - expected.keys())]
    if require_ui:
        values = root + RESOURCE.split("files/")[0] + "values/"
        for table in ("lab", "labdiag", "labart", "labtour", "labadmission"):
            path = f"{values}{table}.commonMain.cvr"
            if paths.count(path) != 1 or not LAB_KEY.search(read(path)):
                errors.append(f"missing or invalid lab table: {path}")
    for path, name in expected.items():
        if entries[path] != 1:
            errors.append(f"{path}: expected one entry, found {entries[path]}")
            continue
        data = read(path)
        if hashlib.sha256(data).hexdigest() != DIGESTS[name]:
            errors.append(f"{path}: SHA-256 mismatch")
        try:
            if name == "world.bin":
                check_world(data)
            elif name.endswith(".jpg"):
                check_jpeg(data, 480, photo=True)
        except ValueError as error:
            errors.append(f"{path}: {error}")
    return errors


def check_package(path, expect, *, require_ui=False):
    if path.suffix.lower() == ".apk":
        with zipfile.ZipFile(path) as archive:
            if "AndroidManifest.xml" not in archive.namelist():
                raise ValueError("missing AndroidManifest.xml")
            files = (entry.filename for entry in archive.infolist() if not entry.is_dir())
            return check_entries(files, archive.read, "assets/", expect, require_ui)
    if path.suffix.lower() == ".app" and path.is_dir():
        if not (path / "Info.plist").is_file():
            raise ValueError("missing Info.plist")
        def read(name):
            asset = path / name
            if not asset.resolve().is_relative_to(path.resolve()):
                raise ValueError(f"asset outside app bundle: {name}")
            return asset.read_bytes()

        files = (entry.relative_to(path).as_posix() for entry in path.rglob("*") if entry.is_file())
        return check_entries(files, read, "compose-resources/", expect, require_ui)
    raise ValueError("expected an APK file or iOS .app directory")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--expect", choices=("lab", "normal"), required=True)
    parser.add_argument("--require-ui", action="store_true", help="also require Lab string tables in lab mode")
    parser.add_argument("packages", nargs="+", type=Path)
    args = parser.parse_args()
    failed = False
    for path in args.packages:
        try:
            errors = check_package(path, args.expect, require_ui=args.require_ui)
        except (OSError, ValueError, zipfile.BadZipFile) as error:
            errors = [str(error)]
        if errors:
            failed = True
            for error in errors:
                print(f"{path}: {error}", file=sys.stderr)
        else:
            result = "lab media absent" if args.expect == "normal" else f"{TILE_COUNT} tiles, 4 photos and credits verified"
            print(f"{path}: {result}")
    return int(failed)


if __name__ == "__main__":
    sys.exit(main())
