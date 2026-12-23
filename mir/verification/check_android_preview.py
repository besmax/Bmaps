# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Exercise both panels in the installed preview on a 720x1280 ARM64 emulator."""
import argparse
import re
import xml.etree.ElementTree as ET
import subprocess
import time

APP = "org.example.mirpreview"


def check(adb):
    def shell(*args):
        return subprocess.check_output([adb, "shell", *args], text=True, timeout=30)

    def verify(selected):
        deadline = time.monotonic() + 15
        while True:
            if APP not in shell("dumpsys window | grep mCurrentFocus"):
                raise RuntimeError("Preview is not focused")
            png = subprocess.check_output([adb, "exec-out", "screencap", "-p"], timeout=15)
            if (int.from_bytes(png[16:20], "big"), int.from_bytes(png[20:24], "big")) != (720, 1280):
                raise ValueError("Use a portrait 720x1280 emulator at 320 dpi")
            frame = subprocess.check_output(
                ["ffmpeg", "-v", "error", "-i", "pipe:0", "-pix_fmt", "rgb24", "-f", "rawvideo", "-"],
                input=png, timeout=15,
            )
            top = frame[:720 * 640 * 3]
            bottom = frame[720 * 640 * 3:]
            gate = top.count(bytes.fromhex("0560ff" if selected else "ff4820"))
            grid = bottom.count(bytes.fromhex("186c86"))
            equator = bottom.count(bytes.fromhex("ffb042"))
            if gate > 500 and grid > 50000 and equator > 500:
                print(f"{selected=}, {gate=}, {grid=}, {equator=}")
                return
            if time.monotonic() >= deadline:
                raise AssertionError(f"{selected=}, {gate=}, {grid=}, {equator=}")
            time.sleep(0.5)

    def launch():
        shell("am", "start", "-W", "-n", APP + "/.PreviewActivity")
        time.sleep(2)

    shell("am", "force-stop", APP)
    launch()
    verify(False)
    shell("input tap 360 390")
    verify(True)
    xml = shell("uiautomator dump /data/local/tmp/mir-preview.xml >/dev/null && cat /data/local/tmp/mir-preview.xml")
    caption = next(node for node in ET.fromstring(xml).iter("node") if "Mercator" in node.get("text", ""))
    left, top, right, bottom = map(int, re.findall(r"\d+", caption.attrib["bounds"]))

    def submissions():
        return shell("logcat -d --pid=$(pidof " + APP + ") -s System.out:I").count("Mir submitted ")

    before = submissions()
    shell(f"input tap {(left + right) // 2} {(top + bottom) // 2}")
    deadline = time.monotonic() + 15
    while submissions() <= before:
        if time.monotonic() >= deadline:
            raise AssertionError("No submission after restart")
        time.sleep(0.5)
    time.sleep(1)
    verify(True)
    shell("input keyevent KEYCODE_HOME")
    time.sleep(1)
    launch()
    verify(True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", default="adb")
    check(parser.parse_args().adb)
