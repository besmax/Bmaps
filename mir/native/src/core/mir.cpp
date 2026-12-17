/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../camera/camera.hpp"
#include <mir/core/session.hpp>

#include <cstring>
#include <limits>
#include <map>
#include <memory>
#include <new>
#include <string>
#include <string_view>
#include <thread>
#include <utility>
#include <vector>

namespace {

struct Layers final : mir::Session::Resource {
    std::map<std::string, int64_t, std::less<>> revisions;
    void initialize() override {}
};

struct Surface final : mir::Session::Resource {
    Surface(uint64_t token, int32_t width, int32_t height)
        : token(token), width(width), height(height) {}

    uint64_t token;
    int32_t width, height;
    void initialize() override {}
};

template<class Action>
mir_status boundary(Action action) noexcept {
    try {
        return action();
    } catch (const std::bad_alloc&) {
        return MIR_OUT_OF_MEMORY;
    } catch (...) {
        return MIR_DRIVER_FAILURE;
    }
}

bool valid(const mir_command& command) {
    if (!command.layer_id || !command.layer_id_size) return false;
    switch (command.kind) {
        case MIR_SET_LAYER: return command.revision >= 0;
        case MIR_REMOVE_LAYER: return command.revision == 0;
        default: return false;
    }
}

} // namespace

struct mir_session {
    explicit mir_session(std::unique_ptr<Layers> source)
        : layers(source.get()), native(std::move(source), 0) {}

    const std::thread::id owner = std::this_thread::get_id();
    Layers* layers; // Owned by native until close drains the readers.
    mir::Session native;
    mir_camera_snapshot camera{MIR_CAMERA_SNAPSHOT_VERSION, 0, 0, 0, {}, 1, 0};
};

struct mir_buffer {
    std::vector<uint8_t> bytes;
};

template<class Action>
static mir_status withSession(mir_session* session, Action action) noexcept {
    if (!session) return MIR_INVALID_ARGUMENT;
    if (session->owner != std::this_thread::get_id()) return MIR_WRONG_THREAD;
    if (!session->layers) return MIR_CLOSED;
    return boundary(action);
}

uint32_t mir_abi_version() {
    return MIR_ABI_VERSION;
}

mir_status mir_session_create(uint32_t version, mir_session** out) {
    if (version != MIR_ABI_VERSION) return MIR_VERSION_MISMATCH;
    if (!out || *out) return MIR_INVALID_ARGUMENT;
    return boundary([&] {
        *out = new mir_session(std::make_unique<Layers>());
        return MIR_OK;
    });
}

mir_status mir_session_close(mir_session* session) {
    const auto status = withSession(session, [&] {
        session->native.close();
        session->layers = nullptr;
        return MIR_OK;
    });
    return status == MIR_CLOSED ? MIR_OK : status;
}

mir_status mir_session_destroy(mir_session** session) {
    if (!session) return MIR_INVALID_ARGUMENT;
    if (!*session) return MIR_OK;
    const auto status = mir_session_close(*session);
    if (status == MIR_OK) delete std::exchange(*session, nullptr);
    return status;
}

mir_status mir_session_attach(mir_session* session, uint64_t token, int32_t width, int32_t height) {
    return withSession(session, [&] {
        if (!token || width <= 0 || height <= 0) return MIR_INVALID_ARGUMENT;
        auto& native = session->native;
        if (native.accepts(native.work())) return MIR_ALREADY_ATTACHED;
        native.attach(std::make_unique<Surface>(token, width, height));
        return MIR_OK;
    });
}

mir_status mir_session_detach(mir_session* session) {
    return withSession(session, [&] {
        auto& native = session->native;
        return native.detach(native.work()) ? MIR_OK : MIR_DETACHED;
    });
}

mir_status mir_session_submit(mir_session* session, const mir_command* commands, size_t count) {
    return withSession(session, [&] {
        if (!count) return MIR_OK;
        if (!commands || count > SIZE_MAX / sizeof(mir_command)) return MIR_INVALID_ARGUMENT;
        for (size_t i = 0; i < count; ++i) {
            if (!valid(commands[i])) return MIR_INVALID_ARGUMENT;
        }

        auto& current = session->layers->revisions;
        auto next = current;
        for (size_t i = 0; i < count; ++i) {
            const auto& command = commands[i];
            std::string id(command.layer_id, command.layer_id_size);
            if (command.kind == MIR_REMOVE_LAYER) next.erase(id);
            else next.insert_or_assign(std::move(id), command.revision);
        }

        // Retire one generation per batch only after all allocations succeed.
        session->native.setRevision(session->native.work().revision + 1);
        current.swap(next);
        return MIR_OK;
    });
}

mir_status mir_session_layer_revision(mir_session* session, const char* id, uint32_t size, int64_t* out) {
    return withSession(session, [&] {
        if (!id || !size || !out) return MIR_INVALID_ARGUMENT;
        const auto& revisions = session->layers->revisions;
        const auto found = revisions.find(std::string_view(id, size));
        if (found == revisions.end()) return MIR_MISSING;
        *out = found->second;
        return MIR_OK;
    });
}

mir_status mir_session_camera_snapshot(mir_session* session, mir_camera_snapshot* out) {
    return withSession(session, [&] {
        if (!out) return MIR_INVALID_ARGUMENT;
        *out = session->camera;
        return MIR_OK;
    });
}

mir_status mir_session_camera_submit(mir_session* session, const mir_camera_command* commands, size_t count,
                                     int64_t timestamp_nanos, mir_camera_snapshot* out) {
    return withSession(session, [&] {
        if (!commands || !out || !count || count > PTRDIFF_MAX / sizeof(*commands) || timestamp_nanos < 0)
            return MIR_INVALID_ARGUMENT;
        auto next = session->camera;
        if (next.revision == std::numeric_limits<int64_t>::max()) return MIR_INVALID_ARGUMENT;
        for (size_t i = 0; i < count; ++i) {
            if (!mir::applyCameraCommand(next, commands[i])) return MIR_INVALID_ARGUMENT;
        }
        ++next.revision;
        next.timestamp_nanos = timestamp_nanos;
        session->camera = next;
        session->native.requestFrame();
        *out = next;
        return MIR_OK;
    });
}

mir_status mir_buffer_copy(const uint8_t* data, size_t size, mir_buffer** out) {
    if (!out || *out || (!data && size) || size > PTRDIFF_MAX) return MIR_INVALID_ARGUMENT;
    return boundary([&] {
        auto buffer = std::make_unique<mir_buffer>();
        buffer->bytes.resize(size);
        if (size) std::memcpy(buffer->bytes.data(), data, size);
        *out = buffer.release();
        return MIR_OK;
    });
}

const uint8_t* mir_buffer_data(const mir_buffer* buffer) {
    return buffer && !buffer->bytes.empty() ? buffer->bytes.data() : nullptr;
}

size_t mir_buffer_size(const mir_buffer* buffer) {
    return buffer ? buffer->bytes.size() : 0;
}

void mir_buffer_release(mir_buffer** buffer) {
    if (buffer) delete std::exchange(*buffer, nullptr);
}
