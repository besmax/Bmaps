# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Exercise the iOS Metal source transformation with a configure-only host fixture."""

from pathlib import Path
import subprocess
import tempfile
import unittest

SCRIPT = Path(__file__).resolve().parents[1] / "deps/MetalPresentation.cmake"
ALLOCATE = "MTL::CommandBuffer* presentCommandBuffer = m_cmd.alloc();"
PRESENT = "presentCommandBuffer->presentDrawable( (MTL::Drawable*)frameBuffer.m_swapChain->m_drawable);"
COMMIT = "m_cmd.kick(false, false);"
SITES = (ALLOCATE, PRESENT, COMMIT)
FLIP = "\n".join(SITES) + "\n"


class MetalPresentationTest(unittest.TestCase):
    def configure(self, source=FLIP, originals=1, error=None):
        temporary = tempfile.TemporaryDirectory(prefix="mir-metal-")
        self.addCleanup(temporary.cleanup)
        root = Path(temporary.name).resolve()
        src = root / "bgfx/src"
        src.mkdir(parents=True)
        original = src / "renderer_mtl.cpp"
        original.write_bytes(source.encode())
        other = src / "other.cpp"
        other.touch()
        files = ";".join([str(other)] + [str(original)] * originals)
        (root / "bgfx/CMakeLists.txt").write_text(f'add_custom_target(bgfx SOURCES "{files}")\n')
        (root / "CMakeLists.txt").write_text(f"""
cmake_minimum_required(VERSION 3.22)
project(MetalFixture LANGUAGES NONE)
set(BGFX_DIR "{src.parent}")
add_subdirectory(bgfx)
include("{SCRIPT}")
mir_metal_presentation()
get_target_property(files bgfx SOURCES)
set(unit "${{CMAKE_CURRENT_BINARY_DIR}}/mir_renderer_mtl.cpp")
get_source_file_property(options "${{unit}}" TARGET_DIRECTORY bgfx COMPILE_OPTIONS)
get_source_file_property(includes "${{unit}}" TARGET_DIRECTORY bgfx INCLUDE_DIRECTORIES)
file(WRITE "${{CMAKE_CURRENT_BINARY_DIR}}/target.txt" "${{files}}\\n${{options}}\\n${{includes}}")
""")
        out = root / "out"
        result = subprocess.run(
            ["cmake", "-S", root, "-B", out, "-G", "Ninja"],
            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True,
        )
        self.assertEqual(original.read_bytes(), source.encode())
        if error:
            self.assertNotEqual(result.returncode, 0, result.stdout)
            self.assertIn(error, result.stdout)
            return
        self.assertEqual(result.returncode, 0, result.stdout)
        output = out / "mir_renderer_mtl.cpp"
        self.assertEqual((out / "target.txt").read_text(), f"{other};{output}\n-ObjC++\n{src}")
        return output.read_bytes()

    def test_presentation_order_and_target_replacement(self):
        unit = self.configure().decode()
        self.assertNotIn(PRESENT, unit)
        previous = -1
        for step in (
            ALLOCATE, "uint32_t transactionCount = 0;", 'sel_registerName("presentsWithTransaction")',
            "drawable->retain();", "transactionDrawables[transactionCount++] = drawable;",
            "else", "presentCommandBuffer->presentDrawable(drawable);",
            "if (transactionCount) presentCommandBuffer->retain();", COMMIT,
            "presentCommandBuffer->waitUntilScheduled();", "transactionDrawables[i]->present();",
            "transactionDrawables[i]->release();", "presentCommandBuffer->release();",
        ):
            self.assertEqual(unit.count(step), 1, step)
            self.assertGreater(unit.index(step), previous, step)
            previous = unit.index(step)

    def test_preserves_literal_source_around_replacements(self):
        prefix = '// @BGFX_DIR@ @UNDEFINED@ ${source} $<CONFIG>\n#cmakedefine FLAG\n'
        suffix = '// @CMAKE_PROJECT_NAME@'
        self.assertEqual(self.configure(prefix + FLIP + suffix),
                         prefix.encode() + self.configure() + suffix.encode())

    def test_rejects_missing_or_duplicate_sites(self):
        for site in SITES:
            for count in (0, 2):
                with self.subTest(site=site, count=count):
                    self.configure(FLIP.replace(site, site * count), error="pinned Metal flip")

    def test_rejects_reordered_sites(self):
        for sites in ((PRESENT, ALLOCATE, COMMIT), (ALLOCATE, COMMIT, PRESENT)):
            with self.subTest(sites=sites):
                self.configure("\n".join(sites), error="pinned Metal flip")

    def test_requires_exactly_one_original_in_target(self):
        for count in (0, 2):
            with self.subTest(count=count):
                self.configure(originals=count, error="bgfx SOURCES")


if __name__ == "__main__":
    unittest.main()
