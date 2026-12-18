# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Use Clang's attached documentation nodes to check Mir's public headers."""
import json
from pathlib import Path
import subprocess
import unittest


INCLUDE = Path(__file__).resolve().parents[1] / "mir/native/include"


def declarations(language, standard, headers, name_filter):
    command = ["clang", "-x", language, "-std=" + standard, "-I", str(INCLUDE), "-fsyntax-only",
               "-Xclang", "-ast-dump=json", "-Xclang", "-ast-dump-filter=" + name_filter, "-"]
    source = "".join(f"#include <{header}>\n" for header in sorted(headers))
    output = subprocess.run(command, input=source, text=True, stdout=subprocess.PIPE, check=True).stdout
    decoder = json.JSONDecoder()
    pos = 0
    while pos < len(output):
        if output[pos].isspace():
            pos += 1
        else:
            node, pos = decoder.raw_decode(output, pos)
            yield node


def documented(node):
    return any(child["kind"] == "FullComment" for child in node.get("inner", []))


class PublicHeaderDocsTest(unittest.TestCase):
    def test_exported_c_functions_have_attached_reference_comments(self):
        headers = [file.relative_to(INCLUDE) for file in (INCLUDE / "mir").rglob("*.h")]
        functions = [node for node in declarations("c", "c11", headers, "mir_")
                     if node["kind"] == "FunctionDecl" and node["name"].startswith("mir_")]
        self.assertIn("mir_abi_version", [node["name"] for node in functions])
        self.assertEqual([], sorted(node["name"] for node in functions if not documented(node)))

    def test_principal_cpp_types_have_attached_reference_comments(self):
        # Use the consumer include paths, including when a compatibility header forwards them.
        headers = {
            "camera_motion": ["CameraMotion"], "cartography": ["TileMatrix"], "graphics": ["Graphics"],
            "frame_scheduler": ["FrameScheduler"], "session": ["Session", "ReadToken"],
            "plane": ["PlaneTransform"], "marker_clip": ["MarkerClip"], "photo_stack": ["PhotoStack"],
            "marker_images": ["MarkerImages"], "polygon": ["PolygonMesh"], "scene_motion": ["SceneMotion"],
            "symbol_frame": ["SymbolLayer", "SymbolHistory"], "symbol_motion": ["SymbolMotion"],
            "symbols": ["SymbolStore"], "tile_cache": ["TileCache"], "tile_decode": ["TileDecodeQueue"],
            "tile_requests": ["TileRequests", "TileRead", "TileCompletion"], "tile_transition": ["TileTransition"],
            "track_blocks": ["TrackBlocks", "TrackSnapshot"], "track_reveal": ["TrackReveal"],
        }
        expected = {name for names in headers.values() for name in names}
        public = [node for node in declarations("c++", "c++20", [f"mir/{name}.hpp" for name in headers], "mir::")
                  if node["kind"] == "CXXRecordDecl" and node.get("completeDefinition")]
        self.assertEqual(set(), expected - {node["name"] for node in public if documented(node)})
