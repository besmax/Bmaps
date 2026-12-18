# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Check the signed iOS device archive before requesting TestFlight export."""
import argparse
import plistlib
import subprocess
from pathlib import Path

from check_mir_lab_assets import check_package


def verify(archive: Path, build: str) -> None:
    app = archive / "Products/Applications/Bmaps.app"
    info = plistlib.loads((app / "Info.plist").read_bytes())
    for key, value in {"CFBundleIdentifier": "bes.max.bmaps.Bmaps", "CFBundleVersion": build,
                       "CFBundleSupportedPlatforms": ["iPhoneOS"]}.items():
        if info.get(key) != value:
            raise ValueError(f"Unexpected {key}: {info.get(key)}")
    errors = check_package(app, "lab")
    if errors:
        raise ValueError(errors)
    if not any(app.rglob("bmaps_notice.txt")):
        raise ValueError("Missing packaged notices")
    manifest = plistlib.loads((app / "PrivacyInfo.xcprivacy").read_bytes())
    reasons = {item["NSPrivacyAccessedAPIType"]: item["NSPrivacyAccessedAPITypeReasons"]
               for item in manifest["NSPrivacyAccessedAPITypes"]}
    for category, reason in {"FileTimestamp": "C617.1", "DiskSpace": "E174.1", "SystemBootTime": "35F9.1"}.items():
        if reason not in reasons.get("NSPrivacyAccessedAPICategory" + category, []):
            raise ValueError(f"Missing API reason for {category}")
    subprocess.run(["codesign", "--verify", "--deep", "--strict", app], check=True)
    entitlements = plistlib.loads(subprocess.check_output(["codesign", "-d", "--entitlements", "-", "--xml", app]))
    if entitlements.get("application-identifier") != entitlements.get("com.apple.developer.team-identifier", "") + "." + info["CFBundleIdentifier"]:
        raise ValueError("Wrong signing identity")

    def identities(path):
        result = subprocess.check_output(["dwarfdump", "--uuid", path], text=True)
        return {line.split()[1] for line in result.splitlines() if "(arm64)" in line}

    uuids = identities(app / info["CFBundleExecutable"])
    if not uuids or uuids != identities(archive / "dSYMs/Bmaps.app.dSYM"):
        raise ValueError("Missing matching arm64 symbols")
    print(f"Bmaps {info['CFBundleShortVersionString']} ({build}) verified locally. Distribution signing requires export.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path)
    parser.add_argument("--build", required=True)
    options = parser.parse_args()
    verify(options.archive, options.build)
