# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Install the local test application on a booted Apple Silicon iPhone simulator."""
import argparse
from pathlib import Path
import plistlib
import shutil
import subprocess
import tempfile
import tomllib
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parent
APP = 'org.example.mirpreview'


def copy_notices(repository, app):
    version = tomllib.loads((ROOT / 'gradle/libs.versions.toml').read_text())['versions']['mir']
    module = 'mir-core-iossimulatorarm64'
    folder = repository / 'io/github/besmax/mir' / module / version
    with ZipFile(folder / f'{module}-{version}-cinterop-mir.klib') as archive:
        for name in archive.namelist():
            if name.startswith('default/resources/') and not name.endswith('/'):
                relative = Path(name).relative_to('default/resources')
                if relative.parts[0] in (module, 'mir') and '..' not in relative.parts:
                    destination = app / relative
                    destination.parent.mkdir(exist_ok=True, parents=True)
                    destination.write_bytes(archive.read(name))
    for path in [app / module / 'LICENSE', app / module / 'NOTICE', app / 'mir/third-party/bgfx/bgfx.txt']:
        if not path.is_file():
            raise FileNotFoundError(path)


def launch(repository, device):
    binary, = (ROOT / 'build/bin/iosSimulatorArm64/debugExecutable').glob('*.kexe')
    with tempfile.TemporaryDirectory() as work:
        app = Path(work) / 'MirPreview.app'
        app.mkdir()
        shutil.copy2(binary, app / 'MirPreview')
        copy_notices(repository, app)
        (app / 'Info.plist').write_bytes(plistlib.dumps(dict(
            CFBundleExecutable='MirPreview', CFBundleIdentifier=APP, CFBundleName='MirPreview',
            CFBundleVersion='1', CFBundleShortVersionString='1.0', CFBundlePackageType='APPL',
            CFBundleSupportedPlatforms=['iPhoneSimulator'], MinimumOSVersion='16.0',
            CADisableMinimumFrameDurationOnPhone=True, UILaunchScreen={}, UIDeviceFamily=[1],
        )))
        subprocess.run(['xcrun', 'simctl', 'install', device, app], check=True)
        subprocess.run(['xcrun', 'simctl', 'launch', '--terminate-running-process', device, APP], check=True)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('repository', type=Path)
    parser.add_argument('device')
    args = parser.parse_args()
    launch(args.repository, args.device)
