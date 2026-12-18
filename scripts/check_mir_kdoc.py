# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Check public production declarations using the Kotlin compiler's syntax tree, without running Gradle."""

import argparse
import os
from pathlib import Path
import subprocess
import sys
import re

SCRIPTS = Path(__file__).resolve().parent
MIR = SCRIPTS.parent / "mir"


def compiler_classpath():
    if override := os.environ.get("MIR_KDOC_CLASSPATH"):
        return override
    if home := os.environ.get("KONAN_HOME"):
        homes = [Path(home)]
    else:
        catalog = (MIR / "gradle/libs.versions.toml").read_text(encoding="utf-8")
        pinned = re.search(r'^kotlin\s*=\s*"([^"]+)"', catalog, re.MULTILINE)
        if not pinned:
            raise ValueError("Missing Kotlin version in the Mir catalog")
        version = pinned.group(1)
        cache = Path(os.environ.get("KONAN_DATA_DIR", Path.home() / ".konan"))
        homes = sorted(cache.glob(f"kotlin-native-prebuilt-*-{version}"))
    for home in homes:
        jar = home / "konan/lib/kotlin-native-compiler-embeddable.jar"
        if jar.is_file():
            return str(jar)
    raise ValueError("Set KONAN_HOME to the pinned Kotlin/Native distribution or MIR_KDOC_CLASSPATH "
                     "to the Kotlin compiler-embeddable runtime classpath.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mir", type=Path, default=MIR, nargs="?", help="standalone Mir project directory")
    parser.add_argument("--modules", nargs="+", default=["mir-core", "mir-compose"])
    args = parser.parse_args()
    files = []
    for module in args.modules:
        paths = sorted(path for path in (args.mir / module / "src").glob("*/kotlin/**/*.kt")
                       if not path.relative_to(args.mir / module / "src").parts[0].lower().endswith("test"))
        if not paths:
            parser.exit(2, f"No production Kotlin source files found in {module}\n")
        files.extend(str(path.relative_to(args.mir)) for path in paths)
    java = str(Path(os.environ["JAVA_HOME"]) / "bin/java") if os.environ.get("JAVA_HOME") else "java"
    try:
        command = [java, "-cp", compiler_classpath(), str(SCRIPTS / "CheckMirKdoc.java"), *files]
        return subprocess.run(command, cwd=args.mir).returncode
    except (ValueError, OSError) as error:
        parser.exit(2, f"{error}\n")


if __name__ == "__main__":
    sys.exit(main())
