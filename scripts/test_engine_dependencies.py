# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

from pathlib import Path
import tempfile
import unittest

from scripts.engine_dependencies import dependencies, cycles


class EngineDependenciesTest(unittest.TestCase):
    def test_detects_indirect_cycles_across_hosts_and_qualified_references(self):
        with tempfile.TemporaryDirectory() as root:
            for host, group, code in [
                ("commonMain", "", "import engine.camera.*"),
                ("commonMain", ".camera", "import engine.tiles.Source as Adapter"),
                ("mirIos", ".tiles", "val config = engine.Config()"),
                ("commonTest", ".camera", "import engine.diagnostics.Debug"),
            ]:
                path = Path(root) / host / "kotlin" / f"Test{group}.kt"
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text(f"package engine{group}\n{code}\n")
            graph = dependencies(Path(root), "engine")
            self.assertEqual(graph, {"root": {"camera"}, "camera": {"tiles"}, "tiles": {"root"}})
            self.assertEqual(cycles(graph), [{"camera", "root", "tiles"}])

    def test_diamond_and_self_imports_are_acyclic(self):
        self.assertEqual(cycles({"view": {"tiles", "camera"}, "tiles": {"model"}, "camera": {"model"}}), [])

    def test_map_contracts_are_leaves(self):
        self.assertEqual(dependencies()["root"], set())

    def test_camera_uses_only_map_contracts(self):
        self.assertEqual(dependencies()["camera"], {"root"})
        snapshot = next((Path("core/map-engine/src/commonMain")).rglob("MapCameraSnapshot.kt"))
        self.assertNotRegex(snapshot.read_text(), "vector(Night|Economy|Path|Inspection)")

    def test_tile_preparation_depends_on_metrics_and_vector_results_in_one_direction(self):
        graph = dependencies()
        self.assertNotIn("tiles", graph["vector"])
        self.assertNotIn("vector", graph["terrain"])
        self.assertNotIn("diagnostics", graph["tiles"])
        self.assertFalse(graph["metrics"] - {"root"})

    def test_graphics_primitives_precede_overlay_assembly_on_both_hosts(self):
        graph = dependencies()
        self.assertNotIn("render", graph["overlay"])
        self.assertEqual(graph["graphics"], set())
        self.assertEqual(cycles(graph), [])

    def test_platform_submission_and_vector_selection_do_not_require_lab(self):
        for name in ("render", "vector", "tiles", "graphics"):
            self.assertNotIn("diagnostics", dependencies()[name])

    def test_comments_and_strings_do_not_create_edges_but_string_templates_do(self):
        with tempfile.TemporaryDirectory() as root:
            folder = Path(root) / "commonMain/java"
            folder.mkdir(parents=True)
            (folder / "View.kt").write_text('''package engine.view
                // engine.Config
                /* engine.Config */
                val message = "engine.Config ${engine.model.Caption()}"
            ''')
            (folder / "Model.kt").write_text("package engine.model\nclass Caption")
            (folder / "Root.kt").write_text("package engine\nclass Config")
            self.assertEqual(dependencies(Path(root), "engine")["view"], {"model"})

    def test_import_separated_by_a_comment_is_a_dependency(self):
        with tempfile.TemporaryDirectory() as root:
            folder = Path(root) / "commonMain/kotlin"
            folder.mkdir(parents=True)
            (folder / "View.kt").write_text("package engine.view\nimport/* client */engine.Config")
            (folder / "Model.kt").write_text("package engine\nclass Config")
            self.assertEqual(dependencies(Path(root), "engine")["view"], {"root"})
