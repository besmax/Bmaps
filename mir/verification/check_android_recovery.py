# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.


"""Exercise both hosts and recorded driver failures on a fresh preview emulator."""
import re
import subprocess
import sys
import time

from check_android_preview import APP


def submitted(log, step):
    sections = log.split('Mir handoff switch ')
    if len(sections) != step + 1:
        return False
    host = step % 2
    if step and not sections[-1].startswith(str(host)):
        raise AssertionError('Unexpected host switch')
    if f'Mir handoff submitted {1-host}' in sections[-1]:
        raise AssertionError('Hidden host submitted a frame')
    return f'Mir handoff submitted {host}' in sections[-1]


def visible(frame, host):
    magenta = frame.count(bytes.fromhex('b82266'))
    return (frame.count(bytes.fromhex('186c86')) > 50000 and
            frame.count(bytes.fromhex('ffb042')) > 500 and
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
    if len(frame) != 720 * 1280 * 3 or APP not in shell('dumpsys window | grep mCurrentFocus'):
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
    time.sleep(2)
    for _ in range(3):
        frame = capture()
        if frame.count(bytes.fromhex('ff4820')) <= 500 or bytes.fromhex('186c86') in frame:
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
