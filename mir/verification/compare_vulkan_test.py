# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

import unittest

from compare_vulkan import PROTOCOL, active_driver, capture, compare, focused_layer, measure, select_layer


def poll(*times):
    return "10000000\n0 0 0\n" + "".join(f"1 {t * 1000000} 2\n" for t in times) + "1 9223372036854775807 2\n"


TRACE = poll(1) + poll(1, 10, 20, 50) + poll(50, 900, 910)
LAYER = "SurfaceView[org.example.map/Main](BLAST)#34"


def shell(command):
    if command.endswith("window"):
        return "mFocusedApp=ActivityRecord{u0 org.example.map/Main}"
    if command.endswith("--list"):
        return f"RequestedLayerState{{{LAYER} parentId=1}}"
    return TRACE


class ComparisonTest(unittest.TestCase):
    def test_driver_requires_successful_vulkan_start_in_current_process(self):
        def probe(log):
            return active_driver(lambda cmd: "457" if cmd.startswith("pidof") else log, "org.example.map")

        valid = "I MirGraphics: implementation=Bgfx backend=Vulkan status=0"
        self.assertEqual(probe(valid), "bgfx")
        self.assertEqual(probe(valid + "\n" + valid.replace("Bgfx", "Direct")), "direct")
        for log in ("", valid.replace("Vulkan", "Gles"), valid + "\n" + valid.replace("status=0", "status=5")):
            with self.assertRaises(ValueError):
                probe(log)

    def test_independent_repeat_order_and_swipe_coverage(self):
        def run(times):
            return dict(serial="honor", scene="lab", protocol=PROTOCOL, traces=[
                TRACE.replace("50000000 ", f"{t*1000000} ") for t in times])
        delta = compare(run([50, 60, 70]), run([80, 60, 100]))["left"]["median_delta"]
        self.assertEqual(delta["longest_ms"], 20)
        with self.assertRaises(ValueError):
            measure(TRACE, strict=True)
        with self.assertRaises(ValueError):
            measure(TRACE.replace("1 9223372036854775807 2", "0 0 0"), strict=True)

    def test_only_new_frames_in_each_direction(self):
        left, right = measure(TRACE)
        self.assertEqual(left["frames"], 3)
        self.assertEqual(left["longest_ms"], 30)
        self.assertEqual(left["missed_percent"], 50)
        self.assertEqual(right["frames"], 2)
        self.assertEqual(right["p95_ms"], 10)
        self.assertIsNone(right["input_ms"])

    def test_reject_incomplete_discontinuous_or_changed_refresh(self):
        for trace in (poll(1), poll(1) + poll(2, 3) + poll(3, 4, 5),
                      poll(1) + poll(1, 2, 3) + poll(2, 3),
                      TRACE.replace("10000000\n", "9000000\n", 1)):
            with self.assertRaises(ValueError):
                measure(trace)

    def test_package_is_exact_and_safe_for_shell_use(self):
        for other in ("org.example.map.lab", "orgXexampleXmap", "dev.org.example.map"):
            with self.assertRaises(ValueError):
                select_layer(LAYER.replace("org.example.map", other), "org.example.map")
            with self.assertRaises(ValueError):
                focused_layer(lambda cmd: shell(cmd).replace("org.example.map", other), "org.example.map")
        with self.assertRaises(ValueError):
            select_layer(LAYER, "org.example.map; id")
        with self.assertRaises(ValueError):
            active_driver(lambda cmd: self.fail(cmd), "org.example.map; id")

    def test_layer_must_be_unique_and_app_focused(self):
        self.assertEqual(select_layer(LAYER, "org.example.map"), LAYER)
        for layers in ("", LAYER + "\n" + LAYER + "2"):
            with self.assertRaises(ValueError):
                select_layer(layers, "org.example.map")
        with self.assertRaises(ValueError):
            capture(lambda cmd: "mFocusedApp=other", "honor", "lab", 2, "org.example.map")

    def test_repeated_commands_and_matching(self):
        commands = []

        def record(command):
            if "--latency" in command:
                commands.append(command)
            return shell(command)

        first = capture(record, "honor", "lab", 2, "org.example.map")
        self.assertEqual(compare(first, first)["pooled"]["before"]["intervals"], 6)
        self.assertEqual(compare(first, first)["pooled"]["before"]["p95_ms"], 30)
        self.assertIsNone(compare(first, first)["pooled"]["before"]["p99_ms"])
        self.assertEqual(len(commands), 2)
        self.assertEqual(commands[0], commands[1])
        self.assertEqual(commands[0].count("--latency"), 3)
        self.assertIn("input swipe 475 1410 1520 1410 540", commands[0])
        second = dict(first, layer=LAYER + "5", traces=[TRACE.replace("50000000 ", "40000000 ")] * 2)
        result = compare(first, second)
        self.assertEqual(result["left"]["median_delta"]["p95_ms"], -10)
        for changes in (dict(serial="other"), dict(scene="other"), dict(traces=[TRACE]),
                        dict(traces=[TRACE.replace("10000000\n", "9000000\n")] * 2)):
            with self.assertRaises(ValueError):
                compare(first, dict(first, **changes))


if __name__ == "__main__":
    unittest.main()
