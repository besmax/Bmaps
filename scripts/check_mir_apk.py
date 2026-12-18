# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Check Bmaps APK DEX class references and Mir renderer JNI name presence."""

import argparse
from collections import Counter
from pathlib import Path
import re
import struct
import sys
import zipfile

from check_mir_lab_assets import check_normal


ABIS = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
PACKAGES = (b"Lbes/max/bmaps/", b"Lbes/max/mir/", b"Lovh/plrapps/mapcompose/")
BRIDGE = b"Lbes/max/mir/graphics/MirBgfxAndroidNative;"
JNI_PREFIX = b"Java_bes_max_mir_graphics_MirBgfxAndroidNative_"
METHODS = (b"start", b"resize", b"upload", b"frame", b"stop")


def project_types(blob):
    """Return referenced component descriptors and class definitions from a standard DEX."""
    def uint(offset):
        return struct.unpack_from("<I", blob, offset)[0]

    def table(header_offset, stride):
        count, start = struct.unpack_from("<II", blob, header_offset)
        if start + stride * count > len(blob) or (count and start < 112):
            raise ValueError("invalid DEX table bounds")
        return range(start, start + stride * count, stride)

    if len(blob) < 112 or not re.fullmatch(rb"dex\n(?:035|037|038|039|040)\x00", blob[:8]):
        raise ValueError("invalid or unsupported DEX header")
    if uint(32) != len(blob) or uint(36) != 112 or uint(40) != 0x12345678:
        raise ValueError("invalid DEX size or byte order")
    strings = table(56, 4)
    types = []
    for offset in table(64, 4):
        index = uint(offset)
        if index >= len(strings):
            raise ValueError("invalid DEX descriptor index")
        start = uint(strings[index])
        # Skip the ULEB128 UTF-16 length. Class names can be compared as modified UTF-8 bytes.
        for pos in range(start, min(start + 5, len(blob))):
            if blob[pos] < 128:
                start = pos + 1
                break
        else:
            raise ValueError("invalid DEX string length")
        end = blob.find(b"\0", start)
        if end == -1:
            raise ValueError("unterminated DEX descriptor")
        types.append(blob[start:end])
    definitions = set()
    for offset in table(96, 32):
        index = uint(offset)
        if index >= len(types):
            raise ValueError("invalid DEX class index")
        if types[index].startswith(PACKAGES):
            definitions.add(types[index])
    references = {descriptor.lstrip(b"[") for descriptor in types}
    return {name for name in references if name.startswith(PACKAGES)}, definitions


def check_apk(archive, expect, abis=ABIS, media=None):
    entries = Counter(archive.namelist())
    if "classes.dex" not in entries:
        raise ValueError("missing classes.dex")
    references = set()
    definitions = set()
    for name in entries:
        if not re.fullmatch(r"classes(?:[1-9][0-9]*)?\.dex", name):
            continue
        if entries[name] != 1:
            raise ValueError(f"duplicate {name}")
        try:
            used, defined = project_types(archive.read(name))
        except ValueError as error:
            raise ValueError(f"{name}: {error}") from error
        references.update(used)
        definitions.update(defined)
    errors = [f"missing class definition: {name.decode('utf-8', 'backslashreplace')}"
              for name in sorted(references - definitions)]
    if not any(name.startswith(PACKAGES[0]) for name in definitions):
        errors.append("missing Bmaps class definitions")

    if media == "standard":
        errors.extend(check_normal(entries, archive.read))
        lab = b"Lbes/max/bmaps/feature/viewer/lab/"
        for name in sorted(definitions):
            if name.startswith(lab) and name != lab + b"MirLabKt;":
                errors.append(f"unexpected lab code: {name!r}")
    if media is not None:
        includes_lab = any("/files/lab/" in name for name in entries)
        if includes_lab != (media == "lab"):
            errors.append(f"unexpected lab media presence for {media} APK")
    if expect == "mir" and any(name.startswith(PACKAGES[2]) for name in references | definitions):
        errors.append("reference renderer present in Mir APK")
    if expect == "legacy":
        if BRIDGE in definitions or any(name.startswith(PACKAGES[1]) for name in definitions):
            errors.append("unexpected Mir renderer classes in legacy APK")
        errors.extend(f"unexpected {name} in legacy APK" for name in entries
                      if re.fullmatch(r"lib/[^/]+/libmir\.so", name))
    else:
        if BRIDGE not in definitions:
            errors.append(f"missing Mir renderer bridge: {BRIDGE.decode()}")
        symbols = [JNI_PREFIX + method for method in METHODS]
        if b"Lbes/max/mir/MirClusterIndex;" in definitions:
            symbols.extend(b"Java_bes_max_mir_MirJni_cluster" + action for action in
                           (b"Create", b"Replace", b"Query", b"Members", b"ReleaseResult", b"Destroy"))
        for abi in abis:
            path = f"lib/{abi}/libmir.so"
            if entries[path] != 1:
                errors.append(f"expected one {path}, found {entries[path]}")
                continue
            library = archive.read(path)
            for symbol in symbols:
                if b"\0" + symbol + b"\0" not in library:
                    errors.append(f"{path}: missing JNI name {symbol.decode()}")
    return errors


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("--expect", choices=("mir", "legacy"), default="mir",
                        help="expected packaging mode (default: mir)")
    parser.add_argument("--abi", choices=ABIS, action="append", help="required ABI, repeatable (default all)")
    parser.add_argument("--media", choices=("standard", "lab"), help="check for optional lab resources")
    args = parser.parse_args()
    try:
        with zipfile.ZipFile(args.apk) as archive:
            errors = check_apk(archive, args.expect, args.abi or ABIS, args.media)
    except (OSError, ValueError, zipfile.BadZipFile) as error:
        errors = [str(error)]
    for error in errors:
        print(f"{args.apk}: {error}", file=sys.stderr)
    if errors:
        return 1
    print(f"{args.apk}: {args.expect} APK checks passed")
    return 0


if __name__ == "__main__":
    sys.exit(main())
