/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/core/mir.h>

#undef NDEBUG
#include <assert.h>
#include <float.h>
#include <limits.h>
#include <math.h>

static void near(double actual, double expected) {
    assert(fabs(actual - expected) < 1e-10);
}

static mir_camera_snapshot read_camera(mir_session *session) {
    mir_camera_snapshot value;
    assert(mir_session_camera_snapshot(session, &value) == MIR_OK);
    return value;
}

static void same(mir_camera_snapshot a, mir_camera_snapshot b) {
    assert(a.version == b.version && a.timestamp_nanos == b.timestamp_nanos && a.revision == b.revision);
    assert(a.center.tile_x == b.center.tile_x && a.center.tile_y == b.center.tile_y);
    assert(a.center.fraction_x == b.center.fraction_x && a.center.fraction_y == b.center.fraction_y);
    assert(a.pixels_per_unit == b.pixels_per_unit && a.clockwise_degrees == b.clockwise_degrees);
}

static void projects(mir_camera_snapshot s, mir_plane_point point, double x, double y) {
    mir_screen_point screen;
    assert(mir_camera_project(&s, point, &screen) == MIR_OK);
    near(screen.x, x);
    near(screen.y, y);
}

static void tinyPan(void) {
    mir_session *session = NULL;
    assert(mir_session_create(MIR_ABI_VERSION, &session) == MIR_OK);
    mir_camera_command pan = {.kind = MIR_CAMERA_PAN, .x = 0x1p-60};
    mir_camera_snapshot frame;
    assert(mir_session_camera_submit(session, &pan, 1, 1, &frame) == MIR_OK);
    assert(frame.center.tile_x == 0 && frame.center.fraction_x == 0);
    assert(mir_session_destroy(&session) == MIR_OK);
}

int main(void) {
    tinyPan();
    const int64_t far = INT64_C(1) << 60;
    mir_session *session = NULL;
    assert(mir_session_create(MIR_ABI_VERSION, &session) == MIR_OK);
    mir_camera_snapshot s = read_camera(session);
    assert(s.version == 1 && s.timestamp_nanos == 0 && s.revision == 0);
    mir_camera_command set = {.kind = MIR_CAMERA_SET, .center = {far, -far, .875, .25},
                              .pixels_per_unit = 8, .clockwise_degrees = 90};
    assert(mir_session_camera_submit(session, &set, 1, 41, &s) == MIR_OK);
    mir_plane_point marker = {far + 1, -far - 1, .375, .75};
    projects(s, marker, 4, 4);
    mir_camera_snapshot first = s;
    mir_camera_command pan = {.kind = MIR_CAMERA_PAN, .x = -2, .y = 6};
    assert(mir_session_camera_submit(session, &pan, 1, 45, &s) == MIR_OK);
    projects(s, marker, 2, 10);
    mir_camera_command anchored[] = {
        {.kind = MIR_CAMERA_PINCH, .x = 2, .y = 10, .multiplier = 3},
        {.kind = MIR_CAMERA_ROTATE, .x = 2, .y = 10, .clockwise_degrees = -45},
    };
    assert(mir_session_camera_submit(session, anchored, 2, 45, &s) == MIR_OK);
    assert(s.revision == 3 && s.timestamp_nanos == 45);
    near(s.pixels_per_unit, 24);
    near(s.clockwise_degrees, 45);
    same(s, read_camera(session));
    projects(s, marker, 2, 10);
    mir_plane_point hit;
    assert(mir_camera_unproject(&s, (mir_screen_point){2, 10}, &hit) == MIR_OK);
    assert(hit.tile_x == marker.tile_x && hit.tile_y == marker.tile_y);
    near(hit.fraction_x, marker.fraction_x);
    near(hit.fraction_y, marker.fraction_y);
    mir_camera_command bad[] = {
        {.kind = 99}, {.kind = MIR_CAMERA_SET, .pixels_per_unit = 0},
        {.kind = MIR_CAMERA_PAN, .x = INFINITY}, {.kind = MIR_CAMERA_PAN, .y = DBL_MAX},
        {.kind = MIR_CAMERA_SET, .pixels_per_unit = 1, .center.fraction_x = 1},
        {.kind = MIR_CAMERA_PINCH, .multiplier = DBL_MAX},
        {.kind = MIR_CAMERA_ROTATE, .clockwise_degrees = NAN},
    };
    mir_camera_snapshot output = first;
    for (size_t i = 0; i < sizeof bad / sizeof *bad; ++i) {
        mir_camera_command batch[] = {pan, bad[i]};
        assert(mir_session_camera_submit(session, batch, 2, 99, &output) == MIR_INVALID_ARGUMENT);
        same(output, first);
        same(s, read_camera(session));
    }
    assert(mir_session_camera_submit(session, &pan, SIZE_MAX, 60, &output) == MIR_INVALID_ARGUMENT);
    assert(mir_session_camera_submit(session, NULL, 0, 60, &output) == MIR_INVALID_ARGUMENT);
    assert(mir_session_camera_submit(session, &pan, 1, -1, &output) == MIR_INVALID_ARGUMENT);
    assert(mir_session_camera_submit(session, &pan, 1, 60, NULL) == MIR_INVALID_ARGUMENT);
    set.center.tile_x = INT64_MAX;
    set.clockwise_degrees = 0;
    mir_camera_command overflow[] = {set, pan};
    assert(mir_session_camera_submit(session, overflow, 2, 60, &output) == MIR_INVALID_ARGUMENT);
    same(s, read_camera(session));
    assert(mir_session_close(session) == MIR_OK);
    assert(mir_session_camera_snapshot(session, &output) == MIR_CLOSED);
    assert(mir_session_camera_submit(session, &pan, 1, 60, &output) == MIR_CLOSED);
    same(output, first);
    assert(mir_session_destroy(&session) == MIR_OK);
    projects(first, marker, 4, 4);
    return 0;
}
