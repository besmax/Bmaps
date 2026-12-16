/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/mir.h>

#undef NDEBUG
#include <cassert>
#include <cmath>
#include <filesystem>
#include <fstream>
#include <sstream>
#include <string>
#include <thread>

namespace {

void rejectConversions(const mir_camera_snapshot* frame, mir_plane_point point = {},
                       mir_screen_point pixels = {}) {
    mir_screen_point screen{17, -23};
    mir_plane_point world{-7, 11, 0.25, 0.75};
    assert(mir_camera_project(frame, point, &screen) == MIR_INVALID_ARGUMENT);
    assert(screen.x == 17 && screen.y == -23);
    assert(mir_camera_unproject(frame, pixels, &world) == MIR_INVALID_ARGUMENT);
    assert(world.tile_x == -7 && world.tile_y == 11);
    assert(world.fraction_x == 0.25 && world.fraction_y == 0.75);
}

void invalidConversionsPreserveOutputs(const mir_camera_snapshot& frame) {
    rejectConversions(nullptr);
    assert(mir_camera_project(&frame, {}, nullptr) == MIR_INVALID_ARGUMENT);
    assert(mir_camera_unproject(&frame, {}, nullptr) == MIR_INVALID_ARGUMENT);
    rejectConversions(&frame, {0, 0, 1, 0}, {NAN, 0});

    const auto reject = [&](auto change) {
        auto invalid = frame;
        change(invalid);
        rejectConversions(&invalid);
    };
    reject([](auto& s) { ++s.version; });
    reject([](auto& s) { s.reserved = 1; });
    reject([](auto& s) { s.revision = -1; });
    reject([](auto& s) { s.timestamp_nanos = -1; });
    reject([](auto& s) { s.center.fraction_x = 1; });
    reject([](auto& s) { s.center.fraction_y = -0.25; });
    reject([](auto& s) { s.center.fraction_x = NAN; });
    reject([](auto& s) { s.pixels_per_unit = 0; });
    reject([](auto& s) { s.pixels_per_unit = -1; });
    reject([](auto& s) { s.pixels_per_unit = INFINITY; });
    reject([](auto& s) { s.clockwise_degrees = NAN; });
}

} // namespace

int main() {
    auto mirRoot = std::filesystem::path(__FILE__).parent_path().parent_path().parent_path();
    std::ifstream fixture(mirRoot / "mir-test-support/src/main/resources/bes/max/mir/replay/m02-dense.tsv");
    assert(fixture);
    mir_session* session{};
    assert(mir_session_create(MIR_ABI_VERSION, &session) == MIR_OK);
    int commands = 0, checkpoints = 0;
    int64_t lastInputTime = -1;
    for (std::string line; std::getline(fixture, line);) {
        std::istringstream row(line);
        std::string tag, kind;
        int64_t time;
        int order;
        if (!(row >> tag >> time >> order >> kind) || tag != "at") continue;
        mir_camera_command input{};
        if (kind == "checkpoint") {
            std::string name;
            double x, y, scale, degrees;
            char comma;
            assert(row >> name >> x >> comma >> y >> comma >> scale >> comma >> degrees);
            mir_camera_snapshot frame;
            assert(mir_session_camera_snapshot(session, &frame) == MIR_OK);
            assert(frame.timestamp_nanos == lastInputTime && frame.revision == commands);
            if (name == "before") assert(time == 4 && lastInputTime == 4);
            else assert(name == "after" && time == 14 && lastInputTime == 8);
            mir_screen_point offset;
            assert(mir_camera_project(&frame, {}, &offset) == MIR_OK);
            assert(std::abs(offset.x - x) < 1e-10 && std::abs(offset.y - y) < 1e-10);
            assert(frame.pixels_per_unit == scale && frame.clockwise_degrees == degrees);
            ++checkpoints;
            continue;
        }
        if (kind == "set") {
            input.kind = MIR_CAMERA_SET;
            assert(row >> input.center.tile_x >> input.center.tile_y >> input.pixels_per_unit >> input.clockwise_degrees);
        } else if (kind == "pan") {
            input.kind = MIR_CAMERA_PAN;
            assert(row >> input.x >> input.y);
        } else if (kind == "pinch") {
            input.kind = MIR_CAMERA_PINCH;
            assert(row >> input.x >> input.y >> input.multiplier);
        } else if (kind == "rotate") {
            input.kind = MIR_CAMERA_ROTATE;
            assert(row >> input.x >> input.y >> input.clockwise_degrees);
        } else continue;
        mir_camera_snapshot applied;
        assert(mir_session_camera_submit(session, &input, 1, time, &applied) == MIR_OK);
        assert(applied.timestamp_nanos == time);
        lastInputTime = time;
        ++commands;
    }
    assert(commands == 4 && checkpoints == 2);
    std::thread other([&] {
        mir_camera_snapshot output{};
        mir_camera_command pan{};
        pan.kind = MIR_CAMERA_PAN;
        assert(mir_session_camera_snapshot(session, &output) == MIR_WRONG_THREAD);
        assert(mir_session_camera_submit(session, &pan, 1, 42, &output) == MIR_WRONG_THREAD);
    });
    other.join();
    mir_camera_snapshot saved;
    assert(mir_session_camera_snapshot(session, &saved) == MIR_OK);
    invalidConversionsPreserveOutputs(saved);
    assert(mir_session_destroy(&session) == MIR_OK);
    std::thread worker([saved] {
        mir_screen_point screen;
        assert(mir_camera_project(&saved, {}, &screen) == MIR_OK);
        assert(std::abs(screen.x - 6) < 1e-10 && std::abs(screen.y + 2) < 1e-10);

        const mir_plane_point marker{1, -2, 0.25, 0.75};
        assert(mir_camera_project(&saved, marker, &screen) == MIR_OK);
        mir_plane_point hit;
        assert(mir_camera_unproject(&saved, screen, &hit) == MIR_OK);
        assert(hit.tile_x == marker.tile_x && hit.tile_y == marker.tile_y);
        assert(std::abs(hit.fraction_x - marker.fraction_x) < 1e-10);
        assert(std::abs(hit.fraction_y - marker.fraction_y) < 1e-10);
    });
    worker.join();
}
