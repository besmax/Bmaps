# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Resolve the compiler classpath in the quality job's temporary Maven project."""

import re
import subprocess
import time


TRANSIENT = re.compile(
    r"\b(?:HTTP status|status code)\s*:?\s*(?:408|429|500|502|503|504)\b"
    r"|\b(?:read timed out|connect timed out|connection (?:reset|timed out))\b",
    re.IGNORECASE,
)


def resolve():
    command = [
        "mvn", "-B", "-ntp",
        "org.apache.maven.plugins:maven-dependency-plugin:3.8.1:build-classpath",
        "-Dmdep.outputFile=classpath.txt",
    ]
    for delay in (0, 15, 30):
        if delay:
            print(f"Retrying Maven resolution in {delay} seconds", flush=True)
            time.sleep(delay)
        # Force Maven to recheck cached transfer failures on a retry.
        attempt = command + (["-U"] if delay else [])
        result = subprocess.run(attempt, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        print(result.stdout, end="", flush=True)
        if result.returncode == 0 or not TRANSIENT.search(result.stdout):
            break
    return result.returncode


if __name__ == "__main__":
    raise SystemExit(resolve())
