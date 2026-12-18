/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/core/mir.h>

#include <stddef.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#define CHECK(condition) do { if (!(condition)) { \
    fprintf(stderr, "%s:%d failed: %s\n", __FILE__, __LINE__, #condition); \
    abort(); \
} } while (0)

_Static_assert(MIR_ABI_VERSION == 1, "ABI version");
_Static_assert(sizeof(mir_status) == 4 && MIR_OK == 0, "status");
_Static_assert(offsetof(mir_command, kind) == 0, "kind");
_Static_assert(offsetof(mir_command, layer_id_size) == 4, "byte count");
_Static_assert(offsetof(mir_command, revision) == 8, "revision");
_Static_assert(offsetof(mir_command, layer_id) == 16, "borrowed bytes");
_Static_assert(sizeof(mir_command) == (sizeof(void *) == 8 || _Alignof(int64_t) == 8 ? 24 : 20),
               "command stride");

static void lifecycle(void) {
    mir_session *session = NULL;
    CHECK(mir_abi_version() == MIR_ABI_VERSION);
    CHECK(mir_session_create(2, &session) == MIR_VERSION_MISMATCH && !session);
    CHECK(mir_session_create(1, NULL) == MIR_INVALID_ARGUMENT);
    CHECK(mir_session_close(NULL) == MIR_INVALID_ARGUMENT);
    CHECK(mir_session_destroy(NULL) == MIR_INVALID_ARGUMENT);
    CHECK(mir_session_create(1, &session) == MIR_OK && session);
    CHECK(mir_session_create(1, &session) == MIR_INVALID_ARGUMENT);
    CHECK(mir_session_detach(session) == MIR_DETACHED);
    CHECK(mir_session_attach(session, 0, 80, 40) == MIR_INVALID_ARGUMENT);
    CHECK(mir_session_attach(session, 7, 0, 40) == MIR_INVALID_ARGUMENT);
    CHECK(mir_session_attach(session, 7, 80, -1) == MIR_INVALID_ARGUMENT);
    CHECK(mir_session_attach(session, 7, 80, 40) == MIR_OK);
    CHECK(mir_session_attach(session, 8, 12, 24) == MIR_ALREADY_ATTACHED);
    CHECK(mir_session_detach(session) == MIR_OK);
    CHECK(mir_session_detach(session) == MIR_DETACHED);
    CHECK(mir_session_attach(session, 7, 12, 24) == MIR_OK);
    CHECK(mir_session_close(session) == MIR_OK);
    CHECK(mir_session_close(session) == MIR_OK);
    CHECK(mir_session_attach(session, 0, 0, 0) == MIR_CLOSED);
    CHECK(mir_session_detach(session) == MIR_CLOSED);
    CHECK(mir_session_submit(session, NULL, 1) == MIR_CLOSED);
    CHECK(mir_session_layer_revision(session, NULL, 0, NULL) == MIR_CLOSED);
    CHECK(mir_session_destroy(&session) == MIR_OK && !session);
    CHECK(mir_session_destroy(&session) == MIR_OK);
}

static void ordered_batches(void) {
    mir_session *session = NULL;
    int64_t revision = -1;
    char id[] = {'b', 'a', 's', 'e'};
    mir_command batch[] = {
        {MIR_SET_LAYER, 4, 1, id},
        {MIR_SET_LAYER, 3, 5, "bas"},
        {MIR_REMOVE_LAYER, 4, 0, id},
        {MIR_SET_LAYER, 4, INT64_MAX, id},
    };
    CHECK(mir_session_create(1, &session) == MIR_OK);
    CHECK(mir_session_submit(NULL, batch, 4) == MIR_INVALID_ARGUMENT);
    CHECK(mir_session_submit(session, NULL, 1) == MIR_INVALID_ARGUMENT);
    CHECK(mir_session_submit(session, NULL, 0) == MIR_OK);
    CHECK(mir_session_submit(session, batch, 4) == MIR_OK);
    id[0] = 'x';
    CHECK(mir_session_layer_revision(session, "base", 4, &revision) == MIR_OK && revision == INT64_MAX);
    CHECK(mir_session_layer_revision(session, "bas", 3, &revision) == MIR_OK && revision == 5);
    CHECK(mir_session_layer_revision(session, "bas", 3, NULL) == MIR_INVALID_ARGUMENT);
    CHECK(mir_session_attach(session, 9, 1, 1) == MIR_OK);

    const mir_command invalid[] = {
        {99, 3, 0, "bas"}, {MIR_SET_LAYER, 3, -1, "bas"}, {MIR_SET_LAYER, 0, 2, ""},
        {MIR_REMOVE_LAYER, 3, 0, NULL}, {MIR_REMOVE_LAYER, 3, 1, "bas"},
    };
    for (size_t i = 0; i < sizeof(invalid) / sizeof(*invalid); ++i) {
        const mir_command failed[] = {{MIR_REMOVE_LAYER, 3, 0, "bas"}, batch[0], invalid[i]};
        CHECK(mir_session_submit(session, failed, 3) == MIR_INVALID_ARGUMENT);
        CHECK(mir_session_layer_revision(session, "bas", 3, &revision) == MIR_OK && revision == 5);
        CHECK(mir_session_layer_revision(session, id, 4, &revision) == MIR_MISSING && revision == 5);
    }
    const mir_command remove = {MIR_REMOVE_LAYER, 3, 0, "bas"};
    CHECK(mir_session_submit(session, &remove, 1) == MIR_OK);
    CHECK(mir_session_layer_revision(session, "bas", 3, &revision) == MIR_MISSING);
    CHECK(mir_session_detach(session) == MIR_OK);
    CHECK(mir_session_layer_revision(session, "base", 4, &revision) == MIR_OK && revision == INT64_MAX);
    CHECK(mir_session_destroy(&session) == MIR_OK && !session);
}

static void owned_buffers(void) {
    mir_buffer *buffer = NULL;
    uint8_t bytes[] = {0, 255, 3};
    CHECK(mir_buffer_copy(NULL, 1, &buffer) == MIR_INVALID_ARGUMENT && !buffer);
    CHECK(mir_buffer_copy(bytes, 3, NULL) == MIR_INVALID_ARGUMENT);
    CHECK(mir_buffer_copy(bytes, 3, &buffer) == MIR_OK && buffer);
    bytes[1] = 0;
    CHECK(mir_buffer_copy(NULL, 0, &buffer) == MIR_INVALID_ARGUMENT);
    CHECK(mir_buffer_size(buffer) == 3);
    CHECK(memcmp(mir_buffer_data(buffer), "\0\xff\x03", 3) == 0);
    mir_buffer_release(&buffer);
    CHECK(!buffer);
    mir_buffer_release(&buffer);
    CHECK(mir_buffer_copy(NULL, 0, &buffer) == MIR_OK && buffer);
    CHECK(mir_buffer_size(buffer) == 0 && !mir_buffer_data(buffer));
    mir_buffer_release(&buffer);
}

int main(void) {
    lifecycle();
    ordered_batches();
    owned_buffers();
}
