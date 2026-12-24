/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <jni.h>
#include <mir/markers/clusters.h>
#include <mir/core/mir.h>
#include <mir/vector/vector.h>

#include <algorithm>
#include <bit>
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

class LongArrayElements {
public:
    LongArrayElements(JNIEnv* env, jlongArray array, jint mode)
        : env(env), array(array), mode(mode), data(env->GetLongArrayElements(array, nullptr)) {}

    ~LongArrayElements() {
        if (data) env->ReleaseLongArrayElements(array, data, mode);
    }

    LongArrayElements(const LongArrayElements&) = delete;
    LongArrayElements& operator=(const LongArrayElements&) = delete;
private:
    JNIEnv* env;
    jlongArray array;
    jint mode;
public:
    jlong* const data;
};

constexpr jsize clusterPointWords = 5;
constexpr jsize clusterNodeWords = 6;
constexpr auto maxArraySize = std::numeric_limits<jsize>::max();

bool replaceClusters(JNIEnv* env, mir_clusters* index, jlongArray points, jsize length) {
    std::vector<mir_cluster_point> decoded(length / clusterPointWords);
    {
        LongArrayElements packed(env, points, JNI_ABORT);
        if (!packed.data) return false;
        for (size_t i = 0; i < decoded.size(); ++i) {
            const auto* values = packed.data + i * clusterPointWords;
            if (values[4] != 0 && values[4] != 1) return false;
            decoded[i] = {values[0], values[1], std::bit_cast<double>(values[2]), std::bit_cast<double>(values[3]),
                          values[4] ? 0u : static_cast<uint32_t>(MIR_CLUSTER_NEVER)};
        }
    }
    return mir_clusters_replace(index, decoded.data(), decoded.size()) != 0;
}

jlongArray packClusters(JNIEnv* env, mir_cluster_result* result) {
    const auto count = mir_cluster_result_size(result);
    if (count > (maxArraySize - 1) / clusterNodeWords) return nullptr;
    auto packet = env->NewLongArray(static_cast<jsize>(1 + count * clusterNodeWords));
    if (!packet) return nullptr;
    LongArrayElements packed(env, packet, 0);
    if (!packed.data) return nullptr;
    packed.data[0] = toHandle(result);
    const auto* nodes = mir_cluster_result_items(result);
    for (size_t i = 0; i < count; ++i) {
        const auto& node = nodes[i];
        if (node.count > maxArraySize) return nullptr;
        auto* values = packed.data + 1 + i * clusterNodeWords;
        values[0] = node.key;
        values[1] = node.id;
        values[2] = std::bit_cast<jlong>(node.x);
        values[3] = std::bit_cast<jlong>(node.y);
        values[4] = static_cast<jlong>(node.count);
        values[5] = std::bit_cast<jlong>(node.radius_px);
    }
    return packet;
}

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

JNIEXPORT jint MIR_JNI(protocol)(JNIEnv*, jobject) {
    // High word identifies the JNI packet format. Low word identifies the C ABI.
    return static_cast<jint>((1u << 16) | mir_abi_version());
}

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

JNIEXPORT jlong MIR_JNI(clusterCreate)(JNIEnv*, jobject) {
    return toHandle(mir_clusters_create());
}

JNIEXPORT jboolean MIR_JNI(clusterReplace)(JNIEnv* env, jobject, jlong handle, jlongArray points) {
    auto* index = fromHandle<mir_clusters>(handle);
    if (!index || !points) return JNI_FALSE;
    const auto length = env->GetArrayLength(points);
    if (length % clusterPointWords) return JNI_FALSE;
    if (length == 0) return mir_clusters_replace(index, nullptr, 0) ? JNI_TRUE : JNI_FALSE;
    try {
        return replaceClusters(env, index, points, length) ? JNI_TRUE : JNI_FALSE;
    } catch (...) {
        return JNI_FALSE;
    }
}

JNIEXPORT jlongArray MIR_JNI(clusterQuery)(JNIEnv* env, jobject, jlong handle, jdouble left, jdouble top,
                                         jdouble right, jdouble bottom, jdouble sx, jdouble sy, jdouble diameter,
                                         jboolean hasSelected, jlong selectedId) {
    const int64_t selected = selectedId;
    std::unique_ptr<mir_cluster_result, decltype(&mir_cluster_result_destroy)> result(
        mir_clusters_query(fromHandle<mir_clusters>(handle), left, top, right, bottom, sx, sy, diameter,
                           hasSelected ? &selected : nullptr), mir_cluster_result_destroy);
    if (!result) return nullptr;
    auto packet = packClusters(env, result.get());
    if (packet) result.release();
    return packet;
}

JNIEXPORT jlongArray MIR_JNI(clusterMembers)(JNIEnv* env, jobject, jlong handle, jint index) {
    if (!handle || index < 0) return nullptr;
    const auto* result = fromHandle<mir_cluster_result>(handle);
    const auto count = mir_cluster_result_members(result, index, nullptr, 0);
    if (count > maxArraySize) return nullptr;
    auto array = env->NewLongArray(static_cast<jsize>(count));
    if (!array || !count) return array;
    try {
        std::vector<int64_t> ids(count);
        if (mir_cluster_result_members(result, index, ids.data(), ids.size()) != count) return nullptr;
        LongArrayElements output(env, array, 0);
        if (!output.data) return nullptr;
        std::copy(ids.begin(), ids.end(), output.data);
        return array;
    } catch (...) {
        return nullptr;
    }
}

JNIEXPORT void MIR_JNI(clusterReleaseResult)(JNIEnv*, jobject, jlong handle) {
    mir_cluster_result_destroy(fromHandle<mir_cluster_result>(handle));
}

JNIEXPORT void MIR_JNI(clusterDestroy)(JNIEnv*, jobject, jlong handle) {
    mir_clusters_destroy(fromHandle<mir_clusters>(handle));
}

JNIEXPORT jint MIR_JNI(vectorIndexed)(
    JNIEnv* env, jobject, jfloatArray paths, jint length, jintArray rules, jint scale, jint x, jint y, jbyteArray output
) try {
    if (!paths || !rules || !output || length < 0 || length > 1048576 ||
        length > env->GetArrayLength(paths) || env->GetArrayLength(output) != 512*512*4) return JNI_FALSE;
    const auto words = env->GetArrayLength(rules);
    if (words < 3 || words > 195) return JNI_FALSE;
    std::vector<jint> paints(words);
    env->GetIntArrayRegion(rules, 0, words, paints.data());
    if (env->ExceptionCheck()) return JNI_FALSE;
    std::vector<uint8_t> pixels(512*512*4);
    auto* data = env->GetFloatArrayElements(paths, nullptr);
    if (!data) return JNI_FALSE;
    int ok = mir_vector_indexed(data, length, paints.data(), words, scale, x, y, pixels.data(), pixels.size());
    env->ReleaseFloatArrayElements(paths, data, JNI_ABORT);
    if (ok > 0 && size_t(ok) <= pixels.size()) env->SetByteArrayRegion(output, 0, ok, reinterpret_cast<const jbyte*>(pixels.data()));
    return ok;
} catch (...) {
    return JNI_FALSE;
}

static jboolean renderVectorPixels(
    JNIEnv* env, jfloatArray paths, jint length, jintArray rules, jint scale, jint x, jint y, jint step, jbyteArray output
) try {
    if (step < 1 || step > 64 || (step & (step-1))) return JNI_FALSE;
    const int size = 512*512*4/(step*step);
    if (!paths || !rules || !output || length < 0 || length > 1048576 ||
        length > env->GetArrayLength(paths) || env->GetArrayLength(output) != size) return JNI_FALSE;
    const auto words = env->GetArrayLength(rules);
    if (words < 3 || words > 195) return JNI_FALSE;
    std::vector<jint> paints(words);
    env->GetIntArrayRegion(rules, 0, words, paints.data());
    if (env->ExceptionCheck()) return JNI_FALSE;
    std::vector<uint8_t> pixels(size);
    auto* data = env->GetFloatArrayElements(paths, nullptr);
    if (!data) return JNI_FALSE;
    int ok = step > 1
        ? mir_vector_overview(data, length, paints.data(), words, scale, x, y, step, pixels.data(), pixels.size())
        : mir_vector_render(data, length, paints.data(), words, scale, x, y, pixels.data(), pixels.size());
    env->ReleaseFloatArrayElements(paths, data, JNI_ABORT);
    if (ok) env->SetByteArrayRegion(output, 0, pixels.size(), reinterpret_cast<const jbyte*>(pixels.data()));
    return ok ? JNI_TRUE : JNI_FALSE;
} catch (...) {
    return JNI_FALSE;
}

JNIEXPORT jboolean MIR_JNI(vectorRender)(
    JNIEnv* env, jobject, jfloatArray paths, jint length, jintArray rules, jint scale, jint x, jint y, jbyteArray output
) {
    return renderVectorPixels(env, paths, length, rules, scale, x, y, 1, output);
}

JNIEXPORT jboolean MIR_JNI(vectorOverview)(
    JNIEnv* env, jobject, jfloatArray paths, jint length, jintArray rules, jint scale, jint x, jint y, jint step, jbyteArray output
) {
    if (step < 2) return JNI_FALSE;
    return renderVectorPixels(env, paths, length, rules, scale, x, y, step, output);
}

static jint readVectorPaths(
    JNIEnv* env, jbyteArray bytes, jbyteArray names, jfloatArray output, jbyteArray labels, jbyteArray sidecar
) try {
    if (!bytes || !names || !output || !labels || (env->GetArrayLength(labels) != 16897 && env->GetArrayLength(labels) != 17409)) return MIR_VECTOR_INVALID;
    const auto size = env->GetArrayLength(bytes);
    const auto length = env->GetArrayLength(names);
    const auto capacity = env->GetArrayLength(output);
    const auto sidecarSize = sidecar ? env->GetArrayLength(sidecar) : 0;
    if (size > 2097152 || length > 16384 || capacity > 1048576 || sidecarSize > 8388608)
        return MIR_VECTOR_LIMIT;
    if (sidecar && sidecarSize < 4) return MIR_VECTOR_LIMIT;
    std::vector<jbyte> input(size), layers(length), buffer(env->GetArrayLength(labels));
    if (size) env->GetByteArrayRegion(bytes, 0, size, input.data());
    env->GetByteArrayRegion(names, 0, length, layers.data());
    jfloat* paths = env->GetFloatArrayElements(output, nullptr);
    if (!paths) return MIR_VECTOR_LIMIT;
    auto* metadata = sidecar ? env->GetByteArrayElements(sidecar, nullptr) : nullptr;
    if (sidecar && !metadata) {
        env->ReleaseFloatArrayElements(output, paths, JNI_ABORT);
        return MIR_VECTOR_LIMIT;
    }
    const auto* source = reinterpret_cast<const uint8_t*>(input.data());
    auto* labelData = reinterpret_cast<uint8_t*>(buffer.data());
    const int result = metadata
        ? mir_vector_features(source, size, layers.data(), length, paths, capacity, labelData, buffer.size(),
                              reinterpret_cast<uint8_t*>(metadata), sidecarSize)
        : mir_vector_paths(source, size, layers.data(), length, paths, capacity, labelData, buffer.size());
    if (metadata) env->ReleaseByteArrayElements(sidecar, metadata, result >= 0 ? 0 : JNI_ABORT);
    env->ReleaseFloatArrayElements(output, paths, result > 0 ? 0 : JNI_ABORT);
    if (result >= 0) env->SetByteArrayRegion(labels, 0, buffer.size(), buffer.data());
    return result;
} catch (...) {
    return MIR_VECTOR_LIMIT;
}

JNIEXPORT jint MIR_JNI(vectorPaths)(
    JNIEnv* env, jobject, jbyteArray bytes, jbyteArray names, jfloatArray output, jbyteArray labels
) {
    return readVectorPaths(env, bytes, names, output, labels, nullptr);
}

JNIEXPORT jint MIR_JNI(vectorFeatures)(
    JNIEnv* env, jobject, jbyteArray bytes, jbyteArray names, jfloatArray output, jbyteArray labels, jbyteArray sidecar
) {
    if (!sidecar) return MIR_VECTOR_INVALID;
    return readVectorPaths(env, bytes, names, output, labels, sidecar);
}

JNIEXPORT jint MIR_JNI(vectorMeshNames)(
    JNIEnv* env, jobject, jbyteArray bytes, jbyteArray names, jdoubleArray widths, jint pixels, jfloatArray output,
    jbyteArray labels
) try {
    if (!labels || env->GetArrayLength(labels) != 16897) return MIR_VECTOR_INVALID;
    std::vector<jbyte> buffer(16897);
    if (!bytes || !names || !widths || !output) return MIR_VECTOR_INVALID;
    const auto size = env->GetArrayLength(bytes);
    const auto length = env->GetArrayLength(names);
    const auto count = env->GetArrayLength(widths);
    const auto capacity = env->GetArrayLength(output) / 9;
    if (size > 1048576 || length > 16384 || count > 64 || capacity > 131072) return MIR_VECTOR_LIMIT;
    if (!length || !count || !capacity || pixels < 1 || pixels > 16384) return MIR_VECTOR_INVALID;
    std::vector<jbyte> input(size), layers(length);
    std::vector<double> lines(count);
    if (size) env->GetByteArrayRegion(bytes, 0, size, input.data());
    env->GetByteArrayRegion(names, 0, length, layers.data());
    env->GetDoubleArrayRegion(widths, 0, count, lines.data());
    jfloat* triangles = env->GetFloatArrayElements(output, nullptr);
    if (!triangles) return MIR_VECTOR_LIMIT;
    const int result = mir_vector_mesh_names(reinterpret_cast<const uint8_t*>(input.data()), size, layers.data(),
                                       length, lines.data(), count, pixels, triangles, capacity,
                                       reinterpret_cast<uint8_t*>(buffer.data()), buffer.size());
    env->ReleaseFloatArrayElements(output, triangles, result > 0 ? 0 : JNI_ABORT);
    if (result >= 0) env->SetByteArrayRegion(labels, 0, 1 + 264 * buffer[0], buffer.data());
    return result;
} catch (...) {
    return MIR_VECTOR_LIMIT;
}

} // extern "C"

#include <mir/tiles/plan.h>

extern "C" JNIEXPORT jint MIR_JNI(tilePlan)(JNIEnv* env, jobject, jdoubleArray input,
                                            jdoubleArray output, jintArray budget) {
    if (!input || !output || !budget || env->GetArrayLength(budget) != 1) return -1;
    jint work;
    env->GetIntArrayRegion(budget, 0, 1, &work);
    auto in = env->GetDoubleArrayElements(input, nullptr);
    if (!in) return -2;
    auto out = env->GetDoubleArrayElements(output, nullptr);
    int status = -2;
    if (out) {
        status = mir_tile_plan_v1(in, env->GetArrayLength(input), out, env->GetArrayLength(output), &work);
        env->ReleaseDoubleArrayElements(output, out, status < 0 ? JNI_ABORT : 0);
    }
    env->ReleaseDoubleArrayElements(input, in, JNI_ABORT);
    env->SetIntArrayRegion(budget, 0, 1, &work);
    return status;
}

#include <mir/tiles/capacity.h>

extern "C" JNIEXPORT jint MIR_JNI(tileCapacity)(JNIEnv* env, jobject, jintArray state,
                                               jint limit, jint demand, jint event, jint flags) {
    if (!state || env->GetArrayLength(state) != 5) return -1;
    jint values[5];
    env->GetIntArrayRegion(state, 0, 5, values);
    if (env->ExceptionCheck()) return -1;
    const auto target = mir_tile_capacity_v1(values, 5, limit, demand, event, flags);
    if (target >= 0) env->SetIntArrayRegion(state, 0, 5, values);
    return target;
}
