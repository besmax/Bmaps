# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Check changed production Kotlin files, including untracked sources, against a Git revision."""
import argparse
import os
from pathlib import Path
import subprocess
import tempfile

from check_mir_kdoc import compiler_classpath


def git(*args):
    return subprocess.check_output(["git", *args])


def production(path):
    parts = path.parts
    return path.suffix == ".kt" and any(
        name == "src" and parts[i + 2] == "kotlin" and not parts[i + 1].lower().endswith("test")
        for i, name in enumerate(parts[:-3])
    )


def changed_files(base):
    tracked = git("diff", "--no-renames", "--name-only", "--diff-filter=AMT", "-z", base, "--", "*.kt")
    new = git("ls-files", "-z", "--others", "--exclude-standard", "--", "*.kt")
    return sorted({Path(os.fsdecode(name)) for name in (tracked + new).split(b"\0") if name})


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", default="HEAD")
    args = parser.parse_args()
    if git("rev-parse", "--show-prefix").strip():
        parser.error("Run from the repository root.")
    base = git("rev-parse", "--verify", "--end-of-options", args.base + "^{commit}").decode().strip()
    paths = [path for path in changed_files(base) if production(path)]
    print(f"Kotlin style: {len(paths)} files", flush=True)
    if not paths:
        return 0
    existing = set(git("ls-tree", "-r", "--name-only", "-z", base).split(b"\0"))
    java = str(Path(os.environ["JAVA_HOME"]) / "bin/java") if os.getenv("JAVA_HOME") else "java"
    with tempfile.TemporaryDirectory() as tmp:
        for index, path in enumerate(paths):
            if path.is_symlink() or not path.is_file():
                parser.error(f"Expected a regular Kotlin source: {path}")
            if os.fsencode(path) in existing:
                (Path(tmp) / str(index)).write_bytes(git("show", f"{base}:{path.as_posix()}"))
        checker = Path(__file__).with_name("CheckKotlinStyle.java")
        return subprocess.run([java, "-cp", compiler_classpath(), str(checker), tmp, *paths]).returncode


if __name__ == "__main__":
    raise SystemExit(main())
