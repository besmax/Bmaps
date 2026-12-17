/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/core/mir.h>

#include <cstdio>
#include <cstdlib>
#include <new>
#include <thread>
#include <utility>

#define CHECK(condition) do { if (!(condition)) { \
    std::fprintf(stderr, "%s:%d failed: %s\n", __FILE__, __LINE__, #condition); \
    std::abort(); \
} } while (false)

// Inject failures at the allocation boundary without test hooks in the ABI.
enum class Failure { none, allocation, unexpected };
static thread_local Failure nextFailure = Failure::none;

void* operator new(std::size_t size) {
    switch (std::exchange(nextFailure, Failure::none)) {
        case Failure::unexpected: throw 42;
        case Failure::allocation: throw std::bad_alloc();
        case Failure::none: break;
    }
    if (void* data = std::malloc(size ? size : 1)) return data;
    throw std::bad_alloc();
}

void operator delete(void* data) noexcept { std::free(data); }
void operator delete(void* data, std::size_t) noexcept { std::free(data); }

static void ownerOnly(mir_session* session) {
    std::thread worker([&] {
        CHECK(mir_session_attach(session, 0, 0, 0) == MIR_WRONG_THREAD);
        CHECK(mir_session_detach(session) == MIR_WRONG_THREAD);
        CHECK(mir_session_submit(session, nullptr, 1) == MIR_WRONG_THREAD);
        CHECK(mir_session_layer_revision(session, nullptr, 0, nullptr) == MIR_WRONG_THREAD);
        CHECK(mir_session_close(session) == MIR_WRONG_THREAD);
        CHECK(mir_session_destroy(&session) == MIR_WRONG_THREAD && session);
    });
    worker.join();
}

int main() {
    mir_session* session = nullptr;
    nextFailure = Failure::allocation;
    CHECK(mir_session_create(1, &session) == MIR_OUT_OF_MEMORY && !session);
    CHECK(mir_session_create(1, &session) == MIR_OK);
    nextFailure = Failure::unexpected;
    CHECK(mir_session_attach(session, 1, 10, 10) == MIR_DRIVER_FAILURE);
    CHECK(mir_session_attach(session, 1, 10, 10) == MIR_OK);
    ownerOnly(session);
    CHECK(mir_session_detach(session) == MIR_OK);

    const mir_command commands[] = {{MIR_SET_LAYER, 1, 7, "a"}, {MIR_SET_LAYER, 1, 8, "b"}};
    nextFailure = Failure::allocation;
    CHECK(mir_session_submit(session, commands, 2) == MIR_OUT_OF_MEMORY);
    int64_t revision = 0;
    CHECK(mir_session_layer_revision(session, "a", 1, &revision) == MIR_MISSING);
    CHECK(mir_session_submit(session, commands, 2) == MIR_OK);
    CHECK(mir_session_close(session) == MIR_OK);
    ownerOnly(session);
    CHECK(mir_session_destroy(&session) == MIR_OK);

    mir_buffer* buffer = nullptr;
    const uint8_t bytes[] = {7, 9};
    nextFailure = Failure::allocation;
    CHECK(mir_buffer_copy(bytes, 2, &buffer) == MIR_OUT_OF_MEMORY && !buffer);
    CHECK(mir_buffer_copy(bytes, 2, &buffer) == MIR_OK);
    std::thread worker([&] {
        CHECK(mir_buffer_data(buffer)[1] == 9);
        mir_buffer_release(&buffer);
    });
    worker.join();
    CHECK(!buffer);
}
