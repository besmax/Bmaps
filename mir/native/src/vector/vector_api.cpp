/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/vector/vector.h>
#include "offline_scene.hpp"
#include "geometry_tile.hpp"

#include <algorithm>
#include <bit>
#include <map>
#include <cstring>

static void writeNames(uint8_t* labels, const std::vector<mir::mvt::PointName>& names) {
    if (labels) {
        *labels++ = static_cast<uint8_t>(names.size());
        for (const auto& name : names) {
            for (unsigned i = 0; i < 4; ++i) {
                labels[i] = uint8_t(name.x >> (i * 8));
                labels[i + 4] = uint8_t(name.y >> (i * 8));
            }
            labels[8] = static_cast<uint8_t>(name.text.size());
            std::copy(name.text.begin(), name.text.end(), labels + 9);
            labels += 264;
        }
    }
}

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
    writeNames(labels, scene.names);
    return static_cast<int>(total);
} catch (...) {
    return MIR_VECTOR_LIMIT;
}

namespace {
void appendLineNames(const mir::mvt::Layer& layer, std::vector<mir::mvt::PointName>& names) {
    using namespace mir::mvt;
    for (const auto& feature : layer.features) {
        if (names.size() >= 64) break;
        if (feature.kind != Kind::line) continue;
        const std::string* name = nullptr;
        for (size_t i = 0; i + 1 < feature.tags.size(); i += 2) {
            if (layer.keys[feature.tags[i]] == "name") {
                name = std::get_if<std::string>(&layer.values[feature.tags[i+1]]);
                break;
            }
        }
        if (!name || name->empty() || name->size() > 255) continue;
        PointName best{};
        double longest = 0;
        for (size_t part = 0; part < feature.starts.size(); ++part) {
            const size_t end = part+1 < feature.starts.size() ? feature.starts[part+1] : feature.points.size();
            for (size_t j = feature.starts[part]+1; j < end; ++j) {
                auto a = feature.points[j-1], b = feature.points[j];
                double x = (double(a.x)+b.x)/(2.*layer.extent), y = (double(a.y)+b.y)/(2.*layer.extent);
                if (x < 0 || y < 0 || x >= 1 || y >= 1) continue;
                double dx = (double(b.x)-a.x)/layer.extent, dy = (double(b.y)-a.y)/layer.extent;
                double length = dx*dx+dy*dy;
                if (length <= longest) continue;
                longest = length;
                best = {uint32_t(x*4294967296.), uint32_t(y*4294967296.), {}, float(dx), float(dy)};
            }
        }
        if (longest > 0) {
            best.text = *name;
            names.push_back(std::move(best));
        }
    }
}

class FeatureWriter {
public:
    explicit FeatureWriter(std::span<uint8_t> bytes) : buffer(bytes) {
        word(0);
    }

    void layer(size_t index, const mir::mvt::Layer& source) {
        word(index);
        word(source.extent);
        word(source.keys.size());
        word(source.values.size());
        word(source.features.size());
        for (const auto& key : source.keys) text(key);
        for (const auto& item : source.values)
            std::visit([this](const auto& data) { value(data); }, item);
    }

    void feature(const mir::mvt::Feature& item, double scale) {
        byte(static_cast<uint8_t>(item.kind) | (item.id ? 0x80 : 0));
        if (item.id) wide(*item.id);
        word(item.tags.size() / 2);
        for (auto index : item.tags) word(index);
        if (item.kind != mir::mvt::Kind::point) {
            word(item.starts.size());
            return;
        }
        word(item.points.size());
        for (auto point : item.points) {
            const double x = point.x * scale, y = point.y * scale;
            if (x < -8 || x > 9 || y < -8 || y > 9) throw MIR_VECTOR_LIMIT;
            word(std::bit_cast<uint32_t>(static_cast<float>(x)));
            word(std::bit_cast<uint32_t>(static_cast<float>(y)));
        }
        pointFloats += 2 * item.points.size();
    }

    void finish(size_t pathFloats) {
        if (pathFloats + pointFloats > 1048576) throw MIR_VECTOR_LIMIT;
        const auto size = used;
        used = 0;
        word(size);
    }

private:
    std::span<uint8_t> buffer;
    size_t used = 0;
    size_t pointFloats = 0;

    void byte(uint8_t data) {
        if (used == buffer.size()) throw MIR_VECTOR_LIMIT;
        buffer[used++] = data;
    }

    void word(uint32_t data) {
        if (buffer.size() - used < 4) throw MIR_VECTOR_LIMIT;
        for (unsigned i = 0; i < 4; ++i) buffer[used++] = uint8_t(data >> (8 * i));
    }

    void wide(uint64_t data) {
        word(uint32_t(data));
        word(uint32_t(data >> 32));
    }

    void text(const std::string& data) {
        word(data.size());
        if (data.size() > buffer.size() - used) throw MIR_VECTOR_LIMIT;
        std::copy(data.begin(), data.end(), buffer.data() + used);
        used += data.size();
    }

    void value(const std::string& data) { byte(1); text(data); }
    void value(float data) { byte(2); word(std::bit_cast<uint32_t>(data)); }
    void value(double data) { byte(3); wide(std::bit_cast<uint64_t>(data)); }
    void value(int64_t data) { byte(4); wide(static_cast<uint64_t>(data)); }
    void value(uint64_t data) { byte(5); wide(data); }
    void value(bool data) { byte(6); byte(data); }
};

int writePaths(const mir::mvt::GeometryTile& tile, std::string_view keys, std::span<float> output,
               std::span<uint8_t> labels, FeatureWriter* features) try {
    using namespace mir::mvt;
    if (keys.size() > 16384 || output.size() > 1048576) return MIR_VECTOR_LIMIT;
    if (keys.empty() || output.empty() || labels.size() < 16897) return MIR_VECTOR_INVALID;
    const auto layersView = tile.layers();
    std::map<std::string_view, const Layer*> sources;
    for (const auto& layer : layersView) sources.emplace(layer.name, &layer);
    std::vector<PointName> names;
    size_t used = 0;
    for (size_t rule = 0; !keys.empty(); ++rule) {
        const auto end = keys.find('\0');
        if (rule >= 64 || !end || end == keys.npos) return MIR_VECTOR_INVALID;
        // Remember missing layers too, so a repeated request is always invalid.
        auto [found, missing] = sources.try_emplace(keys.substr(0, end), nullptr);
        keys.remove_prefix(end + 1);
        if (missing) continue;
        if (!found->second) return MIR_VECTOR_INVALID;
        const auto& layer = *found->second;
        found->second = nullptr;
        if (features) features->layer(rule, layer);
        appendNames(layer, names);
        const double scale = 1.0 / layer.extent;
        for (const auto& feature : layer.features) {
            if (features) features->feature(feature, scale);
            if (feature.kind == Kind::point) continue;
            for (size_t i = 0; i < feature.starts.size(); ++i) {
                const auto start = feature.starts[i];
                const auto stop = i + 1 < feature.starts.size() ? feature.starts[i+1] : feature.points.size();
                if (3 + 2 * (stop - start) > output.size() - used) return MIR_VECTOR_LIMIT;
                output[used++] = static_cast<float>(rule);
                output[used++] = static_cast<float>(feature.kind);
                output[used++] = static_cast<float>(stop - start);
                for (auto j = start; j < stop; ++j) {
                    const auto point = feature.points[j];
                    const double x = point.x * scale, y = point.y * scale;
                    if (x < -8 || x > 9 || y < -8 || y > 9) return MIR_VECTOR_LIMIT;
                    output[used++] = static_cast<float>(x);
                    output[used++] = static_cast<float>(y);
                }
            }
        }
    }
    if (labels.size() == 17409) {
        for (const auto& layer : layersView) {
            auto found = sources.find(layer.name);
            if (found != sources.end() && !found->second) appendLineNames(layer, names);
        }
        for (size_t i = 0; i < names.size(); ++i) {
            auto dest = labels.data() + 16897 + 8*i;
            std::memcpy(dest, &names[i].dx, 4);
            std::memcpy(dest+4, &names[i].dy, 4);
        }
    }
    if (features) features->finish(used);
    writeNames(labels.data(), names);
    return static_cast<int>(used);
} catch (...) {
    return MIR_VECTOR_LIMIT;
}

int decodePaths(const uint8_t* bytes, size_t size, const int8_t* layers, size_t length,
                float* output, size_t capacity, uint8_t* labels, size_t labelBytes, FeatureWriter* features) try {
    using namespace mir;
    using namespace mir::mvt;
    if (size > 2097152 || length > 16384 || capacity > 1048576) return MIR_VECTOR_LIMIT;
    if ((!bytes && size) || !layers || !length || !output || !capacity || !labels || labelBytes < 16897)
        return MIR_VECTOR_INVALID;
    const auto decoded = decodeGeometry({bytes, size});
    if (!decoded.tile)
        return decoded.status == TileStatus::tooLarge ? MIR_VECTOR_LIMIT : MIR_VECTOR_INVALID;
    return writePaths(*decoded.tile, {reinterpret_cast<const char*>(layers), length},
                      {output, capacity}, {labels, labelBytes}, features);
} catch (...) {
    return MIR_VECTOR_LIMIT;
}
}

int mir::mvt::writeGeometryPaths(const GeometryTile& tile, std::string_view keys, std::span<float> output,
                                 std::span<uint8_t> labels) {
    return writePaths(tile, keys, output, labels, nullptr);
}

extern "C" int mir_vector_paths(const uint8_t* bytes, size_t size, const int8_t* layers, size_t length,
                                float* output, size_t capacity, uint8_t* labels, size_t labelBytes) {
    return decodePaths(bytes, size, layers, length, output, capacity, labels, labelBytes, nullptr);
}

extern "C" int mir_vector_features(const uint8_t* bytes, size_t size, const int8_t* layers, size_t length,
                                   float* output, size_t capacity, uint8_t* labels, size_t labelBytes,
                                   uint8_t* sidecar, size_t sidecarBytes) try {
    if (!sidecar) return MIR_VECTOR_INVALID;
    if (sidecarBytes > 8388608) return MIR_VECTOR_LIMIT;
    FeatureWriter writer({sidecar, sidecarBytes});
    return decodePaths(bytes, size, layers, length, output, capacity, labels, labelBytes, &writer);
} catch (...) {
    return MIR_VECTOR_LIMIT;
}
