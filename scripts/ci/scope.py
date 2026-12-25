# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import os
from pathlib import PurePosixPath
import subprocess


GUIDES = {
    "AGENTS.md", "CODE_STYLE.md", "CONTRIBUTING.md", "README.md", "benchmarks/mir/README.md",
    "mir/COOKBOOK.md", "mir/DISTRIBUTION.md", "mir/GRAPHICS.md", "mir/GUIDE.md", "mir/MOBILE.md", "mir/README.md",
}


def is_documentation(name):
    path = PurePosixPath(name)
    return (name in GUIDES
            or (name.startswith("docs/") and path.suffix == ".md")
            or (path.parent == PurePosixPath("docs/media/mir") and path.suffix in {".gif", ".jpg", ".mp4"}))


def docs_only(paths):
    return bool(paths) and all(is_documentation(path) for path in paths)


def changed_paths():
    # Keep both sides of renames so a move into docs cannot hide a source deletion.
    raw = subprocess.check_output(["git", "diff", "--no-renames", "--name-only", "-z", "HEAD^1", "HEAD", "--"])
    return [os.fsdecode(name) for name in raw.split(b"\0") if name]


if __name__ == "__main__":
    reduced = os.environ["GITHUB_EVENT_NAME"] == "pull_request" and docs_only(changed_paths())
    print(f"docs_only={str(reduced).lower()}")
