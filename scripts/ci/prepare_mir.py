# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Install catalog-pinned SDK tools or prepare Mir's verified graphics sources."""

import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import tomllib

ROOT = Path(__file__).resolve().parents[2]
MIR = ROOT / "mir"


def sdk_packages(catalogs):
    packages = set()
    for versions in catalogs:
        sdk = versions["android-compileSdk"]
        platform = sdk + ".0" if sdk.isdigit() and int(sdk) >= 37 else sdk
        packages.update(("platforms;android-" + platform, "ndk;" + versions["android-ndk"],
                         "cmake;" + versions["native-cmake"]))
    return sorted(packages)


def install_sdk(sdk, github_path):
    catalogs = [tomllib.loads((root / "gradle/libs.versions.toml").read_text())["versions"]
                for root in (ROOT, MIR)]
    manager = sdk / "cmdline-tools/latest/bin/sdkmanager"
    subprocess.run([manager, *sdk_packages(catalogs)], check=True)
    tools = sdk / "cmake" / catalogs[1]["native-cmake"] / "bin"
    for name in ("cmake", "ninja"):
        subprocess.run([tools / name, "--version"], check=True)
    with github_path.open("a") as paths:
        print(tools, file=paths)


def download(url, output):
    subprocess.run([
        "curl", "--fail", "--silent", "--show-error", "--location", "--proto", "=https",
        "--retry", "3", "--connect-timeout", "20", "--max-time", "300", "--output", output, url,
    ], check=True)


def prepare(mir, cache):
    if not cache.is_absolute():
        raise ValueError("MIR_DEPS_DIR must be absolute")
    cache.mkdir(parents=True, exist_ok=True)
    lock = json.loads((mir / "deps/bgfx.lock.json").read_text())
    for entry in lock["archives"]:
        name = entry["filename"]
        if Path(name).name != name or not name.endswith(".tar.gz"):
            raise ValueError(f"Invalid archive filename: {name}")
        archive = cache / name
        if archive.is_file():
            continue
        url = f"https://codeload.github.com/{entry['repository']}/tar.gz/{entry['revision']}"
        with tempfile.TemporaryDirectory(dir=cache) as directory:
            temporary = Path(directory) / name
            download(url, temporary)
            with temporary.open("rb") as stream:
                if hashlib.file_digest(stream, "sha256").hexdigest() != entry["sha256"]:
                    raise ValueError(f"SHA-256 mismatch: {name}")
            temporary.replace(archive)
    # The offline verifier checks all archives, including cache hits, and the bundled notices.
    subprocess.run([sys.executable, "-B", mir / "verification/prepare_bgfx.py"],
                   env=dict(os.environ, MIR_DEPS_DIR=str(cache)), check=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--android-sdk", action="store_true", help="Install SDK tools instead of fetching bgfx")
    if parser.parse_args().android_sdk:
        install_sdk(Path(os.environ["ANDROID_HOME"]), Path(os.environ["GITHUB_PATH"]))
    else:
        prepare(MIR, Path(os.environ.get("MIR_DEPS_DIR") or MIR / "build/deps"))
