# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.


"""Exercise both hosts and recorded driver failures on a fresh preview emulator."""
from collections import Counter
import re
import struct
import subprocess
import sys
import time

from check_android_preview import APP


def submitted(log, step):
    sections = log.split('Mir handoff switch ')
    if len(sections) != step + 1:
        return False
    for index, section in enumerate(sections):
        host = index % 2
        if index and not section.startswith(str(host)):
            raise AssertionError('Unexpected host switch')
        if f'Mir handoff submitted {1-host}' in section:
            raise AssertionError('Hidden host submitted a frame')
        if f'Mir handoff submitted {host}' not in section:
            return False
    return True


def colors(frame):
    return Counter(pixel for pixel, in struct.iter_unpack('3s', frame))


def visible(frame, host):
    pixels = colors(frame)
    magenta = pixels[bytes.fromhex('b82266')]
    return (pixels[bytes.fromhex('186c86')] > 50000 and
            pixels[bytes.fromhex('ffb042')] > 500 and
            (magenta > 50000 if host else magenta < 50))


def adb(*args):
    return subprocess.check_output(['adb', *args], timeout=60)


def shell(command):
    return adb('shell', command).decode().strip()


def capture():
    png = adb('exec-out', 'screencap', '-p')
    frame = subprocess.check_output(
        ['ffmpeg', '-v', 'error', '-i', 'pipe:0', '-pix_fmt', 'rgb24', '-f', 'rawvideo', '-'],
        input=png, timeout=15)
    if APP not in shell('dumpsys window | grep mCurrentFocus || true'):
        return b''
    if int.from_bytes(png[16:20], 'big') != 720 or len(frame) != 720 * 1280 * 3:
        raise AssertionError('Expected focused portrait preview')
    return frame


def wait_for(predicate, description):
    deadline = time.monotonic() + 25
    while time.monotonic() < deadline:
        if predicate():
            print(description, flush=True)
            return
        time.sleep(0.3)
    raise AssertionError(description)


def handoff():
    shell(f'am start -S -W -n {APP}/.HandoffActivity')
    pid = shell(f'pidof {APP}')
    if not pid.isdigit():
        raise AssertionError('Preview process missing')

    def current():
        if shell(f'pidof {APP}') != pid:
            raise AssertionError('Process changed')
        return submitted(shell(f'logcat -d --pid={pid} -s System.out:I'), step)

    for step in range(5):
        if step:
            shell('input keyevent KEYCODE_SPACE')
        wait_for(lambda: current() and visible(capture(), step % 2) and current(), f'Handoff {step}')


def recovery(release):
    def launch():
        shell(f'am start -S -W -n {APP}/.PreviewActivity')

    def inject(backend):
        shell(f'am force-stop {APP}')
        shell(f"run-as {APP} sh -c 'printf {backend} > {marker}'")
        launch()

    launch()
    wait_for(lambda: visible(capture(), 0), 'Initial grid')
    files = shell(f'run-as {APP} ls no_backup').splitlines()
    name, = [f for f in files if re.fullmatch(r'mir-tile-\d+-fatal', f)]
    marker = 'no_backup/' + name
    inject('vulkan')
    wait_for(lambda: visible(capture(), 0), 'GLES grid')
    if shell(f'run-as {APP} cat {marker}-vulkan') != 'vulkan':
        raise AssertionError('Missing Vulkan denial')
    inject('gles')
    wait_for(lambda: colors(capture())[bytes.fromhex('ff4820')] > 500, 'Compose controls')
    for _ in range(5):
        pixels = colors(capture())
        if pixels[bytes.fromhex('ff4820')] <= 500 or pixels[bytes.fromhex('186c86')]:
            raise AssertionError('Expected Compose controls without a native grid')
        time.sleep(0.5)
    if shell(f'run-as {APP} cat {marker}') != 'gles':
        raise AssertionError('Lost terminal evidence')
    adb('install', '-r', release)
    launch()
    wait_for(lambda: visible(capture(), 0), 'Replacement build grid')


if __name__ == '__main__':
    debug, release = sys.argv[1:]
    if shell('getprop ro.kernel.qemu') != '1' or shell(f'pm list packages {APP}'):
        raise SystemExit('Use a clean emulator without the preview installed')
    adb('install', debug)
    handoff()
    recovery(release)
