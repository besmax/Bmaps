/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#ifndef MIR_PROBE_H
#define MIR_PROBE_H

#ifdef __cplusplus
extern "C" {
#endif

enum {
    MIR_PROBE_STATE = 1,
    MIR_PROBE_INVALID = 2,
    MIR_PROBE_IO = 3,
    MIR_PROBE_BLOCKED = 4,
    MIR_PROBE_RENDERER = 5,
    MIR_PROBE_UNSUPPORTED = 6
};

/*
 * Sample only. Serialize calls on one thread. Keep native windows alive until
 * stop. Replacement drops the secondary swapchain.
 * Backends: 0 Noop (nullable window), 1 Vulkan, 2 GLES, 3 Metal.
 * Zero means success. A nonempty mir-probe.fatal in files_dir blocks startup
 * until manually deleted while stopped. mir-probe.init marks pending startup.
 */
int mir_probe_start(const char* files_dir, int backend, void* window, int width, int height);
int mir_probe_add(void* window, int width, int height);
int mir_probe_replace(void* window, int width, int height);
int mir_probe_frame(void);
void mir_probe_stop(void);

/* Inject a fatal device loss in a disposable process only. */
void mir_probe_loss(void);

#ifdef __cplusplus
}
#endif

#endif
