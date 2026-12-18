/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#ifndef MIR_BGFX_COORDINATOR_H
#define MIR_BGFX_COORDINATOR_H

#include <mir/core/mir.h>

#ifdef __cplusplus
extern "C" {
#endif

enum {
    MIR_BGFX_OK = 0, MIR_BGFX_INVALID = 1, MIR_BGFX_BUSY = 2, MIR_BGFX_THREAD = 3,
    MIR_BGFX_STALE = 4, MIR_BGFX_LIMIT = 5, MIR_BGFX_INIT = 6, MIR_BGFX_RESOURCES = 7,
    MIR_BGFX_UNSUPPORTED = 8, MIR_BGFX_IO = 9
};
enum { MIR_BGFX_NOOP = 0, MIR_BGFX_VULKAN = 1, MIR_BGFX_GLES = 2, MIR_BGFX_METAL = 3 };
enum { MIR_BGFX_MAX_WINDOWS = 4 };

/// Nonempty axis-aligned rectangle in physical pixels from the top left of one window.
typedef struct mir_bgfx_clip {
    int32_t x, y, width, height;
} mir_bgfx_clip;

/** Zero-initialize the whole plan before populating fields. Probe flags accept only 0 or 1. */
typedef struct mir_bgfx_plan {
    uint64_t generation;
    uint64_t scene_revision;
    uint32_t grid_rgb; /* 0xRRGGBB tint, white for the original grid */
    mir_camera_snapshot camera;
    mir_bgfx_clip clip; /* nonempty, fully inside the window, top-left physical pixels */
    float marker_x, marker_y, marker_radius; /* physical pixels, zero radius hides the disc */
#ifdef __cplusplus
    uint32_t revision_patch = 0;
    uint32_t gpu_marker = 0;
    uint32_t base_marker = 0;
#else
    uint32_t revision_patch;
    uint32_t gpu_marker;
    uint32_t base_marker;
#endif
} mir_bgfx_plan;

/** Arm immediately before every start on the same thread. Use a private absolute
 * path (missing or empty file) and 1..128 ASCII bytes in '!'..'~'. Both inputs
 * may expire on return. Success reserves the process lease through a failed
 * start or completed shutdown. The host consumes any previous evidence first.
 * A reported fatal attempts one write of the exact token before aborting.
 * Debug checks abort with a diagnostic and leave the file empty. */
int mir_bgfx_arm(const char* absolute_path, const char* token);

/** One process owner. Call on the starting thread, mutually exclusive with the probe.
 * Retain each native window until remove or stop. Only Noop permits a null primary.
 * Start selects the exact backend without fallback and creates fixture resources.
 * Failures leave outputs unchanged. INIT and RESOURCES on start permit a fresh try.
 * Fatal bgfx errors terminate the process. The owner token remains stable until stop
 * and is also the initial generation of the primary window. */
int mir_bgfx_start(int backend, void* window, int width, int height, uint64_t* owner);
/// Adds a distinct secondary native window and returns its generation. Retain the window
/// until removal or stop. Fails if swap chains are unsupported or the window limit is reached.
int mir_bgfx_add(uint64_t owner, void* window, int width, int height, uint64_t* generation);
/// Changes one live window’s pixel dimensions. On success use *next for subsequent frames
/// and operations on that window; its previous generation is stale.
int mir_bgfx_resize(uint64_t owner, uint64_t generation, int width, int height, uint64_t* next);
/// Removes a secondary swap chain and drains its destruction before returning the window
/// to the host. Use stop to release the primary.
int mir_bgfx_remove(uint64_t owner, uint64_t generation); /* secondary only */

/** One plan per active window, in any order. Scene and camera revisions and camera
 * timestamps must never decrease within a generation. Success means submission.
 * Stop releases all windows. Restart to replace the primary native handle. */
int mir_bgfx_frame(uint64_t owner, const mir_bgfx_plan* plans, size_t count);
/// Releases the active owner’s windows and renderer resources on the starting thread.
int mir_bgfx_stop(uint64_t owner);

#ifdef __cplusplus
}
#endif
#endif
