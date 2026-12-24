# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Verify the pinned bgfx archives and prepare a shared source tree offline."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import sys
import tarfile
import tempfile

MIR = Path(__file__).resolve().parents[1]
LOCK = MIR / "deps/bgfx.lock.json"
NOTICES = MIR / "sample-assets/third-party/bgfx"


def visit_archive(cache, entry, files, destination):
    project = entry["repository"].split("/")[-1]
    root = f"{project}-{entry['revision']}"
    archive = cache / entry["filename"]
    if not archive.is_file():
        raise ValueError(f"missing archive: {archive}")
    with archive.open("rb") as stream:
        digest = hashlib.sha256()
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
        if digest.hexdigest() != entry["sha256"]:
            raise ValueError(f"SHA-256 mismatch: {archive}")
        stream.seek(0)
        with tarfile.open(fileobj=stream, mode="r|gz") as members:
            for member in members:
                parts = member.name.split("/")
                if parts[0] != root or any(part in ("", ".", "..") for part in parts):
                    raise ValueError(f"unexpected archive path: {member.name}")
                relative = "/".join([project, *parts[1:]])
                if member.isdir():
                    continue
                if not member.isfile():
                    raise ValueError(f"unsupported archive entry: {member.name}")
                if relative in files or relative.startswith("bgfx/3rdparty/khronos/"):
                    files[relative] = members.extractfile(member).read()
                    if destination:
                        target = destination / relative
                        target.parent.mkdir(parents=True, exist_ok=True)
                        target.write_bytes(files[relative])
                elif destination:
                    target = destination / relative
                    target.parent.mkdir(parents=True, exist_ok=True)
                    with target.open("xb") as output:
                        shutil.copyfileobj(members.extractfile(member), output)


SUPPLEMENTAL = {
    "bgfx/LICENSE": ("bgfx/src/renderer_mtl.h", "bgfx/src/renderer_mtl.cpp"),
    "bx/LICENSE": ("bx/src/dtoa.cpp",),
}


def notice_bytes(source, files):
    if source in SUPPLEMENTAL:
        blocks = []
        for path in SUPPLEMENTAL[source]:
            comments = re.findall(rb"/\*.*?\*/", files[path], re.DOTALL)
            author = b"Milo Yip" if source == "bx/LICENSE" else b"Attila Kocsis"
            block, = [comment for comment in comments if author in comment]
            if block not in blocks:
                blocks.append(block)
        return files[source] + b"\n" + b"\n".join(blocks) + b"\n"
    if source.endswith("/khronos"):
        notices = []
        for name, data in sorted(files.items()):
            if not name.startswith(source + "/"):
                continue
            block = re.search(rb"/\*[^*]*.*?\*/", data, re.DOTALL)
            if block is None or b"Copyright" not in block[0]:
                raise ValueError(f"missing Khronos notice: {name}")
            notices.append(name.removeprefix(source + "/").encode() + b"\n" + block[0])
        return b"\n\n".join(notices) + b"\n"
    if source.endswith("/metal-cpp/LICENSE.txt"):
        header = files["bgfx/3rdparty/metal-cpp/metal.hpp"].split(b"\n\n", 1)[0]
        return header + b"\n" + files[source]
    if source.endswith("/webgpu.h"):
        return files[source].split(b"#ifndef WEBGPU_H_", 1)[0]
    if source.endswith(".h"):
        return files[source].split(b"*/", 1)[0] + b"*/\n"
    return files[source]


def validate(cache, lock, destination):
    sources = lock["notices"].values()
    files = {path: None for path in sources if not path.endswith("/khronos")}
    for source in sources:
        files.update(dict.fromkeys(SUPPLEMENTAL.get(source, ())))
    files["bgfx.cmake/CMakeLists.txt"] = None
    files["bgfx/3rdparty/metal-cpp/metal.hpp"] = None
    for entry in lock["archives"]:
        visit_archive(cache, entry, files, destination)
    cmake = files["bgfx.cmake/CMakeLists.txt"]
    for entry in lock["archives"][1:]:
        expected = f"https://github.com/{entry['repository']}.git GIT_TAG {entry['revision']}"
        if expected.encode() not in cmake:
            raise ValueError(f"pin differs from bgfx.cmake: {entry['repository']}")
    if {path.name for path in NOTICES.iterdir()} != set(lock["notices"]):
        raise ValueError(f"notice inventory mismatch: {NOTICES}")
    for name, source in lock["notices"].items():
        if (NOTICES / name).read_bytes() != notice_bytes(source, files):
            raise ValueError(f"notice differs from pinned archive: {name}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="verify archives and packaged notices only")
    args = parser.parse_args()
    cache = Path(os.environ.get("MIR_DEPS_DIR") or MIR / "build/deps")
    if not cache.is_absolute():
        raise ValueError("MIR_DEPS_DIR must be absolute")
    lock_bytes = LOCK.read_bytes()
    lock = json.loads(lock_bytes)
    stamp = hashlib.sha256(lock_bytes).hexdigest() + "\n"
    prepared = cache / "bgfx-src"
    marker = prepared / ".lock-sha256"
    if args.check or prepared.exists():
        validate(cache, lock, None)
        if args.check:
            return
        if not marker.is_file() or marker.read_text() != stamp:
            raise ValueError(f"stale source tree: {prepared}; use a fresh cache or move the tree aside")
    else:
        for entry in lock["archives"]:
            archive = cache / entry["filename"]
            if not archive.is_file():
                raise ValueError(f"missing archive: {archive}")
        with tempfile.TemporaryDirectory(prefix=".bgfx-src-", dir=cache) as temporary:
            staging = Path(temporary) / "sources"
            validate(cache, lock, staging)
            (staging / marker.name).write_text(stamp)
            try:
                staging.rename(prepared)
            except OSError:
                if not marker.is_file() or marker.read_text() != stamp:
                    raise
    print(prepared)


if __name__ == "__main__":
    try:
        main()
    except (OSError, EOFError, ValueError, tarfile.TarError) as error:
        sys.exit(f"bgfx preparation: {error}")
