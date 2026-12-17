# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import pathlib
import tempfile
import subprocess
import unittest

SHADERS = pathlib.Path(__file__).resolve().parents[1] / 'native/shaders'


class EmbeddedShaders(unittest.TestCase):
    def test_mobile_renderer_can_link_without_host_shader_compiler(self):
        with tempfile.TemporaryDirectory() as output:
            subprocess.run(['cmake', '-S', str(SHADERS), '-B', output,
                            '-DMIR_RENDERER=ON', '-DMIR_SHADERC='], check=True)
            subprocess.run(['cmake', '--build', output, '--target', 'mir_bgfx_shaders'], check=True)
            self.assertTrue((pathlib.Path(output) / 'libmir_bgfx_shaders.a').is_file())

    def test_explicit_missing_compiler_is_rejected(self):
        with tempfile.TemporaryDirectory() as output:
            result = subprocess.run(['cmake', '-S', str(SHADERS), '-B', output,
                                     '-DMIR_RENDERER=ON', f'-DMIR_SHADERC={output}/missing'],
                                    capture_output=True, text=True)
            self.assertNotEqual(0, result.returncode)
            self.assertIn('Set MIR_SHADERC', result.stderr)
