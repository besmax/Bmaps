# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Build and check a local Bmaps APK or iOS simulator app."""
import argparse
from pathlib import Path
import shlex
import shutil
import subprocess
import tempfile
import zipfile

from check_mir_apk import ABIS, check_apk
from check_mir_lab_assets import check_package


ROOT = Path(__file__).resolve().parents[1]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("platform", choices=("android", "ios"))
    parser.add_argument("--profile", choices=("normal", "lab"), default="normal")
    parser.add_argument("--configuration", choices=("Debug", "Release"), default="Release")
    parser.add_argument("--dry-run", action="store_true")
    args = parser.parse_args()
    lab = str(args.profile == "lab").lower()
    config = args.configuration
    directory = ROOT / "build/mir-profiles" / args.profile
    if args.platform == "android":
        command = ["./gradlew", f"-Pmir.lab={lab}", f":androidApp:assemble{config}"]
        variant = config.lower()
        artifact = ROOT / "androidApp/build/outputs/apk" / variant / f"androidApp-{variant}.apk"
        output = directory / variant / artifact.name
    else:
        derived = directory / "DerivedData"
        command = ["xcodebuild", "-project", "iosApp/iosApp.xcodeproj", "-scheme", "iosApp",
                   "-configuration", config, "-destination", "generic/platform=iOS Simulator",
                   "-derivedDataPath", str(derived), f"BMAPS_MIR_LAB={lab}",
                   "OVERRIDE_KOTLIN_BUILD_IDE_SUPPORTED=NO", "build"]
        artifact = derived / "Build/Products" / f"{config}-iphonesimulator/Bmaps.app"
        output = artifact

    print(shlex.join(command), flush=True)
    if args.dry_run:
        print(output)
        return
    subprocess.run(command, cwd=ROOT, check=True)
    verified = False
    try:
        errors = check_package(artifact, args.profile, require_ui=True)
        verified = not errors
    finally:
        if args.platform == "ios" and not verified and artifact.exists():
            rejected = Path(tempfile.mkdtemp(prefix="unverified-", dir=artifact.parent))
            artifact.rename(rejected / "Bmaps.app.rejected")
            print(f"Unverified iOS product moved to {rejected}")
    if args.platform == "android":
        with zipfile.ZipFile(artifact) as archive:
            media = "standard" if args.profile == "normal" else "lab"
            errors.extend(check_apk(archive, "mir", ABIS, media))
    if errors:
        raise SystemExit("\n".join(errors))
    if output != artifact:
        output.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(artifact, output)
    print(f"Verified {args.profile} {config} package: {output}")


if __name__ == "__main__":
    main()
