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

typedef struct mir_session mir_session;
typedef struct mir_buffer mir_buffer;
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

/* IDs are nonempty byte strings borrowed for the call, without a terminator.
 * SET accepts a nonnegative revision. REMOVE requires zero and permits missing IDs. */
typedef struct mir_command {
    uint32_t kind;
    uint32_t layer_id_size;
    int64_t revision;
    const char *layer_id;
} mir_command;

uint32_t mir_abi_version(void);

/* Pass MIR_ABI_VERSION and a null-initialized output handle. Only the creating
 * thread may use the session. Close is idempotent. Destroy closes and clears
 * the handle. Callers must exclude concurrent access during destruction. */
mir_status mir_session_create(uint32_t version, mir_session **out);
mir_status mir_session_close(mir_session *session);
mir_status mir_session_destroy(mir_session **session);

/* The caller keeps the nonzero token valid until detach or close. */
mir_status mir_session_attach(mir_session *session, uint64_t token, int32_t width, int32_t height);
mir_status mir_session_detach(mir_session *session);

/* Apply in order, all or none, even while detached. An empty batch is a no-op.
 * A failed lookup leaves the output unchanged. */
mir_status mir_session_submit(mir_session *session, const mir_command *commands, size_t count);
mir_status mir_session_layer_revision(mir_session *session, const char *layer_id,
                                      uint32_t layer_id_size, int64_t *out);

/* Copy into a null-initialized handle. The immutable data (NULL if empty)
 * survives session destruction. Release on any thread after the last access.
 * Release clears the handle. Never free the returned data directly. */
mir_status mir_buffer_copy(const uint8_t *data, size_t size, mir_buffer **out);
const uint8_t *mir_buffer_data(const mir_buffer *buffer);
size_t mir_buffer_size(const mir_buffer *buffer);
void mir_buffer_release(mir_buffer **buffer);

#ifdef __cplusplus
}
#endif
#endif
