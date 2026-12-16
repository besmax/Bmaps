/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <jni.h>
#include <mir/mir.h>

#include <cmath>
#include <cstdint>
#include <limits>
#include <memory>
#include <new>
#include <vector>

namespace {

struct AndroidSession {
    mir_session* session = nullptr;
    jobject surface = nullptr;
};

template<typename T>
T* fromHandle(jlong handle) noexcept {
    return reinterpret_cast<T*>(static_cast<intptr_t>(handle));
}

jlong toHandle(void* pointer) noexcept {
    return static_cast<jlong>(reinterpret_cast<intptr_t>(pointer));
}

class BorrowedBytes {
public:
    BorrowedBytes(JNIEnv* env, jbyteArray array)
        : env(env), array(array), size(env->GetArrayLength(array)),
          data(size ? env->GetByteArrayElements(array, nullptr) : nullptr) {}

    ~BorrowedBytes() {
        if (data) env->ReleaseByteArrayElements(array, data, JNI_ABORT);
    }

    BorrowedBytes(const BorrowedBytes&) = delete;
    BorrowedBytes& operator=(const BorrowedBytes&) = delete;
private:
    JNIEnv* env;
    jbyteArray array;
public:
    const jsize size;
    jbyte* const data;
};

bool splitAxis(double value, int64_t& tile, double& fraction) noexcept {
    if (!(value >= -0x1p63 && value < 0x1p63)) return false;
    const auto whole = std::floor(value);
    tile = static_cast<int64_t>(whole);
    fraction = value - whole;
    if (fraction == 1) {
        ++tile;
        fraction = 0;
    }
    return true;
}

bool decodeCommand(jint kind, const jdouble* values, mir_camera_command& command) noexcept {
    command.kind = static_cast<uint32_t>(kind);
    if (kind == MIR_CAMERA_SET) {
        command.pixels_per_unit = values[2];
        command.clockwise_degrees = values[3];
        return splitAxis(values[0], command.center.tile_x, command.center.fraction_x) &&
               splitAxis(values[1], command.center.tile_y, command.center.fraction_y);
    }
    command.x = values[0];
    command.y = values[1];
    switch (kind) {
        case MIR_CAMERA_PAN: return true;
        case MIR_CAMERA_PINCH: command.multiplier = values[2]; return true;
        case MIR_CAMERA_ROTATE: command.clockwise_degrees = values[2]; return true;
        default: return false;
    }
}

mir_status submit(JNIEnv* env, mir_session* session, jintArray kinds, jdoubleArray operands,
                  jlong time, mir_camera_snapshot& snapshot) noexcept {
    const jsize count = env->GetArrayLength(kinds);
    if (!operands || count == 0 || count > std::numeric_limits<jsize>::max() / 4 ||
        env->GetArrayLength(operands) != count * 4) return MIR_INVALID_ARGUMENT;
    try {
        std::vector<mir_camera_command> commands(count);
        auto* types = env->GetIntArrayElements(kinds, nullptr);
        if (!types) return MIR_OUT_OF_MEMORY;
        auto* values = env->GetDoubleArrayElements(operands, nullptr);
        bool valid = values != nullptr;
        for (jsize i = 0; valid && i < count; ++i)
            valid = decodeCommand(types[i], values + i * 4, commands[i]);
        if (values) env->ReleaseDoubleArrayElements(operands, values, JNI_ABORT);
        env->ReleaseIntArrayElements(kinds, types, JNI_ABORT);
        if (!valid) return MIR_INVALID_ARGUMENT;
        return mir_session_camera_submit(session, commands.data(), commands.size(), time, &snapshot);
    } catch (const std::bad_alloc&) {
        return MIR_OUT_OF_MEMORY;
    } catch (...) {
        return MIR_DRIVER_FAILURE;
    }
}

} // namespace

#define MIR_JNI(name) JNICALL Java_bes_max_mir_MirJni_##name

extern "C" {

JNIEXPORT jlong MIR_JNI(create)(JNIEnv*, jobject) {
    std::unique_ptr<AndroidSession> owner(new (std::nothrow) AndroidSession);
    if (!owner || mir_session_create(MIR_ABI_VERSION, &owner->session) != MIR_OK) return 0;
    return toHandle(owner.release());
}

JNIEXPORT jint MIR_JNI(attach)(JNIEnv* env, jobject, jlong handle, jobject token, jint width, jint height) {
    auto* owner = fromHandle<AndroidSession>(handle);
    if (!token || !owner) return MIR_INVALID_ARGUMENT;
    jobject reference = env->NewGlobalRef(token);
    if (!reference) return MIR_OUT_OF_MEMORY;
    const auto status = mir_session_attach(owner->session, static_cast<uint64_t>(toHandle(reference)), width, height);
    if (status == MIR_OK) owner->surface = reference;
    else env->DeleteGlobalRef(reference);
    return status;
}

JNIEXPORT jint MIR_JNI(detach)(JNIEnv* env, jobject, jlong handle) {
    auto* owner = fromHandle<AndroidSession>(handle);
    if (!owner) return MIR_INVALID_ARGUMENT;
    const auto status = mir_session_detach(owner->session);
    if (status == MIR_OK) {
        env->DeleteGlobalRef(owner->surface);
        owner->surface = nullptr;
    }
    return status;
}

JNIEXPORT jint MIR_JNI(destroy)(JNIEnv* env, jobject, jlong handle) {
    auto* owner = fromHandle<AndroidSession>(handle);
    if (!owner) return MIR_OK;
    const auto status = mir_session_destroy(&owner->session);
    if (status == MIR_OK) {
        if (owner->surface) env->DeleteGlobalRef(owner->surface);
        delete owner;
    }
    return status;
}

JNIEXPORT jint MIR_JNI(camera)(JNIEnv* env, jobject, jlong handle, jintArray kinds, jdoubleArray operands,
                              jlong time, jlongArray metadata, jdoubleArray fields) {
    auto* owner = fromHandle<AndroidSession>(handle);
    if (!owner || !metadata || !fields || env->GetArrayLength(metadata) != 3 ||
        env->GetArrayLength(fields) != 4) return MIR_INVALID_ARGUMENT;
    mir_camera_snapshot snapshot{};
    const auto status = kinds ? submit(env, owner->session, kinds, operands, time, snapshot) :
                                mir_session_camera_snapshot(owner->session, &snapshot);
    if (status != MIR_OK) return status;
    const jlong counters[] = {snapshot.version, snapshot.revision, snapshot.timestamp_nanos};
    const jdouble values[] = {snapshot.center.tile_x + snapshot.center.fraction_x,
                              snapshot.center.tile_y + snapshot.center.fraction_y,
                              snapshot.pixels_per_unit, snapshot.clockwise_degrees};
    env->SetLongArrayRegion(metadata, 0, 3, counters);
    env->SetDoubleArrayRegion(fields, 0, 4, values);
    return MIR_OK;
}

JNIEXPORT jint MIR_JNI(setLayer)(JNIEnv* env, jobject, jlong handle, jbyteArray id, jlong revision) {
    auto* owner = fromHandle<AndroidSession>(handle);
    if (!owner || !id) return MIR_INVALID_ARGUMENT;
    BorrowedBytes bytes(env, id);
    if (bytes.size && !bytes.data) return MIR_OUT_OF_MEMORY;
    const mir_command command{static_cast<uint32_t>(revision ? MIR_SET_LAYER : MIR_REMOVE_LAYER),
                              static_cast<uint32_t>(bytes.size), revision, reinterpret_cast<const char*>(bytes.data)};
    return mir_session_submit(owner->session, &command, 1);
}

JNIEXPORT jlong MIR_JNI(revision)(JNIEnv* env, jobject, jlong handle, jbyteArray id) {
    auto* owner = fromHandle<AndroidSession>(handle);
    if (!owner || !id) return -MIR_INVALID_ARGUMENT;
    BorrowedBytes bytes(env, id);
    if (bytes.size && !bytes.data) return -MIR_OUT_OF_MEMORY;
    int64_t revision;
    const auto status = mir_session_layer_revision(owner->session, reinterpret_cast<const char*>(bytes.data),
                                                   bytes.size, &revision);
    return status == MIR_OK ? revision : -status;
}

JNIEXPORT jlong MIR_JNI(copyBuffer)(JNIEnv* env, jobject, jbyteArray input) {
    if (!input) return 0;
    BorrowedBytes bytes(env, input);
    if (bytes.size && !bytes.data) return 0;
    mir_buffer* buffer = nullptr;
    const auto status = mir_buffer_copy(reinterpret_cast<const uint8_t*>(bytes.data), bytes.size, &buffer);
    return status == MIR_OK ? toHandle(buffer) : 0;
}

JNIEXPORT jbyteArray MIR_JNI(bufferBytes)(JNIEnv* env, jobject, jlong handle) {
    auto* buffer = fromHandle<mir_buffer>(handle);
    // All buffers originate from Java byte arrays and therefore fit jsize.
    const auto size = static_cast<jsize>(mir_buffer_size(buffer));
    auto result = env->NewByteArray(size);
    if (result && size)
        env->SetByteArrayRegion(result, 0, size, reinterpret_cast<const jbyte*>(mir_buffer_data(buffer)));
    return result;
}

JNIEXPORT void MIR_JNI(releaseBuffer)(JNIEnv*, jobject, jlong handle) {
    auto* buffer = fromHandle<mir_buffer>(handle);
    mir_buffer_release(&buffer);
}

} // extern "C"
