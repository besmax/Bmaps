# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Run against the debug preview on the selected portrait 720x1280 emulator."""
import argparse
import subprocess
import time

from check_android_preview import APP


def check(adb):
    def shell(command):
        return subprocess.check_output([adb, "shell", command], text=True, timeout=30).strip()

    print(shell("getprop ro.build.version.sdk"))
    shell(f"am start -S -W -n {APP}/.HandoffActivity")
    pid = shell(f"pidof {APP}")
    if not pid.isdigit():
        raise RuntimeError("Missing preview process")
    for step, host in enumerate((0, 1, 0, 1, 0)):
        if step:
            shell("input keyevent KEYCODE_SPACE")
        deadline = time.monotonic() + 15
        while True:
            log = shell(f"logcat -d --pid={pid} -s System.out:I")
            recent = log.rsplit("Mir handoff switch ", 1)[-1]
            if log.count("Mir handoff switch ") == step and f"Mir handoff submitted {host}" in recent:
                png = subprocess.check_output([adb, "exec-out", "screencap", "-p"], timeout=15)
                frame = subprocess.check_output(
                    ["ffmpeg", "-v", "error", "-i", "pipe:0", "-pix_fmt", "rgb24", "-f", "rawvideo", "-"],
                    input=png, timeout=15,
                )
                grid = frame.count(bytes.fromhex("186c86"))
                if grid > 50000 and frame.count(bytes.fromhex("ffb042")) > 500:
                    print(f"{step=} {host=} {grid=}", flush=True)
                    break
            if time.monotonic() >= deadline:
                raise AssertionError(f"No visible frame from host {host} at step {step}: {log[-500:]}")
            time.sleep(0.3)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    check(parser.parse_args().adb)
