/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#ifndef MIR_MIR_H
#define MIR_MIR_H

#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

#define MIR_ABI_VERSION 1u

/// Opaque session. All operations on a live session belong to its creating thread.
typedef struct mir_session mir_session;
/// Opaque immutable byte buffer, owned independently of any session.
typedef struct mir_buffer mir_buffer;
/// Status returned by the session, camera and buffer APIs. MIR_OK indicates success.
typedef int32_t mir_status;

enum {
    MIR_OK = 0,
    MIR_VERSION_MISMATCH = 1,
    MIR_INVALID_ARGUMENT = 2,
    MIR_WRONG_THREAD = 3,
    MIR_CLOSED = 4,
    MIR_ALREADY_ATTACHED = 5,
    MIR_DETACHED = 6,
    MIR_MISSING = 7,
    MIR_OUT_OF_MEMORY = 8,
    MIR_DRIVER_FAILURE = 9
};

enum { MIR_SET_LAYER = 1, MIR_REMOVE_LAYER = 2 };

/** IDs are nonempty byte strings borrowed for the call, without a terminator.
 * SET accepts a nonnegative revision. REMOVE requires zero and permits missing IDs. */
typedef struct mir_command {
    uint32_t kind;
    uint32_t layer_id_size;
    int64_t revision;
    const char *layer_id;
} mir_command;

/// Returns the runtime ABI revision to compare with MIR_ABI_VERSION before creating a session.
uint32_t mir_abi_version(void);

/** Pass MIR_ABI_VERSION and a null-initialized output handle. Only the creating
 * thread may use the session. On success the caller owns the session handle. */
mir_status mir_session_create(uint32_t version, mir_session **out);
/// Drains source reads and releases resources on the owner thread. Repeated close succeeds;
/// the handle remains allocated until mir_session_destroy.
mir_status mir_session_close(mir_session *session);
/// Closes and frees *session, clearing the handle on success. A null handle is already destroyed.
/// Exclude concurrent access during destruction.
mir_status mir_session_destroy(mir_session **session);

/** Attach a nonzero borrowed surface token with positive pixel dimensions. Keep it valid until
 * detach or close. A second attachment returns MIR_ALREADY_ATTACHED. */
mir_status mir_session_attach(mir_session *session, uint64_t token, int32_t width, int32_t height);
/// Detaches the current surface on the owner thread. Returns MIR_DETACHED if none is attached.
mir_status mir_session_detach(mir_session *session);

/** Apply in order, all or none, even while detached. An empty batch is a no-op. */
mir_status mir_session_submit(mir_session *session, const mir_command *commands, size_t count);
/// Looks up the exact ID bytes and writes its committed revision to out. On a miss, returns
/// MIR_MISSING and leaves out untouched.
mir_status mir_session_layer_revision(mir_session *session, const char *layer_id,
                                      uint32_t layer_id_size, int64_t *out);

/** World axes increase right and down. One unit spans one tile on the caller's
 * grid. Each axis is a signed floor tile plus a fraction in [0, 1). */
typedef struct mir_plane_point {
    int64_t tile_x, tile_y;
    double fraction_x, fraction_y;
} mir_plane_point;

/** Pixel offsets from the viewport center, right and down positive. */
typedef struct mir_screen_point {
    double x, y;
} mir_screen_point;

enum { MIR_CAMERA_SET = 1, MIR_CAMERA_PAN = 2, MIR_CAMERA_PINCH = 3, MIR_CAMERA_ROTATE = 4 };
#define MIR_CAMERA_SNAPSHOT_VERSION 1u

/** Zero-initialize. SET uses center, pixels_per_unit, clockwise_degrees.
 * PAN uses x,y as content displacement. PINCH and ROTATE use x,y as the
 * stationary screen anchor, with multiplier or clockwise_degrees as delta. */
typedef struct mir_camera_command {
    uint32_t kind, reserved;
    mir_plane_point center;
    double pixels_per_unit, clockwise_degrees, x, y, multiplier;
} mir_camera_command;

/// Copyable camera pose on a split tile grid. Scale is pixels per tile, rotation is clockwise
/// in degrees, and timestamp_nanos is the caller’s input time. Use MIR_CAMERA_SNAPSHOT_VERSION.
typedef struct mir_camera_snapshot {
    uint32_t version, reserved;
    int64_t revision, timestamp_nanos;
    mir_plane_point center;
    double pixels_per_unit, clockwise_degrees;
} mir_camera_snapshot;

/** Owner thread, attached or detached. A successful nonempty batch publishes
 * one revision at the supplied nonnegative input timestamp. The initial
 * snapshot has origin center, unit scale, zero rotation, revision and time.
 * Copy the returned snapshot for a frame. All failures preserve outputs. */
mir_status mir_session_camera_submit(mir_session *session, const mir_camera_command *commands,
                                     size_t count, int64_t timestamp_nanos, mir_camera_snapshot *out);
/// Copies the current pose and revision without advancing the camera or requesting a frame.
mir_status mir_session_camera_snapshot(mir_session *session, mir_camera_snapshot *out);

/** Pure conversions on a saved snapshot, usable on any thread after session destruction. */
mir_status mir_camera_project(const mir_camera_snapshot *snapshot, mir_plane_point point, mir_screen_point *out);
/// Converts physical pixel offsets from the viewport center to a split plane point. Returns
/// MIR_INVALID_ARGUMENT for an invalid snapshot or unrepresentable result; out is unchanged.
mir_status mir_camera_unproject(const mir_camera_snapshot *snapshot, mir_screen_point pixels, mir_plane_point *out);

/** Copy into a null-initialized handle. The immutable data (NULL if empty)
 * survives session destruction. Release on any thread after the last access.
 * Release clears the handle. Never free the returned data directly. */
mir_status mir_buffer_copy(const uint8_t *data, size_t size, mir_buffer **out);
/// Borrows the immutable byte range until release. An empty or null buffer yields NULL.
const uint8_t *mir_buffer_data(const mir_buffer *buffer);
/// Returns the length of the borrowed range in bytes, or zero for a null buffer.
size_t mir_buffer_size(const mir_buffer *buffer);
/// Frees the buffer after its final reader finishes and clears *buffer. Accepts NULL.
void mir_buffer_release(mir_buffer **buffer);

#ifdef __cplusplus
}
#endif
#endif
