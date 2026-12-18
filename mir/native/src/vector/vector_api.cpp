/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/vector/vector.h>
#include "offline_scene.hpp"

extern "C" int mir_vector_mesh(const uint8_t* bytes, size_t size, const int8_t* layers, size_t length,
                               const double* widths, size_t count, double pixels, float* output, size_t capacity) {
    return mir_vector_mesh_names(bytes, size, layers, length, widths, count, pixels, output, capacity, nullptr, 0);
}

extern "C" int mir_vector_mesh_names(const uint8_t* bytes, size_t size, const int8_t* layers, size_t length,
                                     const double* widths, size_t count, double pixels, float* output, size_t capacity,
                                     uint8_t* labels, size_t labelBytes) try {
    if (labels ? labelBytes < 16897 : labelBytes != 0) return MIR_VECTOR_INVALID;
    using namespace mir;
    using namespace mir::mvt;
    OfflineLimits limits;
    if (size > limits.tile.maxEncodedBytes || count > 64 || length > 16384 || capacity > limits.mesh.triangles)
        return MIR_VECTOR_LIMIT;
    if ((!bytes && size) || !layers || !widths || !count || !output || !capacity || !(pixels > 0 && pixels <= 16384))
        return MIR_VECTOR_INVALID;
    std::string_view names(reinterpret_cast<const char*>(layers), length);
    std::vector<StyleRule> rules(count);
    for (size_t i = 0; i < count; ++i) {
        const auto end = names.find('\0');
        const auto width = widths[i];
        if (!end || end == names.npos || !(width == -1 || (width >= 0 && width <= 4096)))
            return MIR_VECTOR_INVALID;
        auto& rule = rules[i];
        rule.id = std::to_string(i);
        rule.type = width == -1 ? "fill" : "line";
        rule.width = width == -1 ? 0 : width;
        rule.sourceLayer = names.substr(0, end);
        names.remove_prefix(end + 1);
    }
    if (!names.empty()) return MIR_VECTOR_INVALID;
    limits.mesh.triangles = capacity;
    const auto scene = decodeScene({bytes, size}, rules, 0, pixels, limits);
    if (scene.status == TileStatus::tooLarge) return MIR_VECTOR_LIMIT;
    if (scene.status != TileStatus::ok || !scene.skipped.empty()) return MIR_VECTOR_INVALID;
    size_t total = 0;
    for (const auto& batch : scene.batches) total += batch.mesh.triangles().size();
    if (total > capacity) return MIR_VECTOR_LIMIT;
    for (const auto& batch : scene.batches) {
        for (const auto& t : batch.mesh.triangles()) {
            *output++ = static_cast<float>(batch.rule);
            *output++ = static_cast<float>(t.id);
            *output++ = static_cast<float>(t.alpha);
            for (const auto& p : {t.a, t.b, t.c}) {
                *output++ = static_cast<float>(p.x);
                *output++ = static_cast<float>(p.y);
            }
        }
    }
    if (labels) {
        *labels++ = static_cast<uint8_t>(scene.names.size());
        for (const auto& name : scene.names) {
            for (unsigned i = 0; i < 4; ++i) {
                labels[i] = uint8_t(name.x >> (i * 8));
                labels[i + 4] = uint8_t(name.y >> (i * 8));
            }
            labels[8] = static_cast<uint8_t>(name.text.size());
            std::copy(name.text.begin(), name.text.end(), labels + 9);
            labels += 264;
        }
    }
    return static_cast<int>(total);
} catch (...) {
    return MIR_VECTOR_LIMIT;
}
