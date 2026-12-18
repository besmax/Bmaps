/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "mvt.hpp"

#include <algorithm>
#include <bit>
#include <string_view>
#include <utility>

namespace mir::mvt {
namespace {
using Bytes = std::span<const std::uint8_t>;

void require(bool valid) {
    if (!valid) throw TileStatus::corrupt;
}

void validateUtf8(Bytes bytes) {
    while (!bytes.empty()) {
        const auto first = bytes.front();
        bytes = bytes.subspan(1);
        if (first < 0x80) continue;
        require(first >= 0xc2 && first <= 0xf4);
        const unsigned count = first < 0xe0 ? 1 : first < 0xf0 ? 2 : 3;
        require(bytes.size() >= count);
        if (first == 0xe0) require(bytes.front() >= 0xa0);
        if (first == 0xed) require(bytes.front() < 0xa0);
        if (first == 0xf0) require(bytes.front() >= 0x90);
        if (first == 0xf4) require(bytes.front() < 0x90);
        for (auto byte : bytes.first(count)) require((byte & 0xc0) == 0x80);
        bytes = bytes.subspan(count);
    }
}

struct Budget {
    std::size_t available;

    void charge(std::size_t bytes) {
        if (bytes > available) throw TileStatus::tooLarge;
        available -= bytes;
    }

    template<class T>
    void append(std::vector<T>& out, T item) {
        if (out.size() == out.capacity()) {
            const auto next = out.empty() ? 1 : out.size() * 2;
            if (next > available / sizeof(T)) throw TileStatus::tooLarge;
            charge(next * sizeof(T));
            out.reserve(next);
        }
        out.push_back(std::move(item));
    }

    std::string text(Bytes bytes) {
        validateUtf8(bytes);
        charge(bytes.size() + 1);
        return {bytes.begin(), bytes.end()};
    }
};

struct Reader {
    Bytes bytes;

    Bytes take(std::uint64_t size) {
        require(size <= bytes.size());
        const auto result = bytes.first(size);
        bytes = bytes.subspan(size);
        return result;
    }

    std::uint64_t number() {
        std::uint64_t value = 0;
        for (int shift = 0; shift <= 63; shift += 7) {
            const auto byte = take(1).front();
            require(shift != 63 || byte <= 1);
            value |= std::uint64_t(byte & 127) << shift;
            if (byte < 128) return value;
        }
        throw TileStatus::corrupt;
    }

    std::uint32_t word() {
        auto n = number();
        require(n <= UINT32_MAX);
        return static_cast<std::uint32_t>(n);
    }

    std::uint32_t key() {
        const auto tag = word();
        require(tag >= 8);
        return tag;
    }

    Bytes message() { return take(number()); }

    void skip(unsigned key) {
        switch (key & 7) {
            case 0: number(); break;
            case 1: take(8); break;
            case 2: message(); break;
            case 5: take(4); break;
            default: throw TileStatus::corrupt;
        }
    }

    template<class T>
    T fixed() {
        using Bits = std::conditional_t<sizeof(T) == 4, std::uint32_t, std::uint64_t>;
        const auto data = take(sizeof(T));
        Bits bits{};
        for (std::size_t i = 0; i < sizeof(T); ++i) bits |= Bits(data[i]) << (8 * i);
        return std::bit_cast<T>(bits);
    }
};

std::int64_t zigzag(std::uint64_t n) {
    const auto magnitude = static_cast<std::int64_t>(n >> 1);
    return n & 1 ? -1 - magnitude : magnitude;
}

Value value(Reader reader, Budget& budget) {
    std::optional<Value> result;
    while (!reader.bytes.empty()) {
        const auto key = reader.key();
        if ((key >> 3) > 7) {
            reader.skip(key);
            continue;
        }
        require(!result);
        switch (key) {
            case 10: result = budget.text(reader.message()); break;
            case 21: result = reader.fixed<float>(); break;
            case 25: result = reader.fixed<double>(); break;
            case 32: result = std::bit_cast<std::int64_t>(reader.number()); break;
            case 40: result = reader.number(); break;
            case 48: result = zigzag(reader.number()); break;
            case 56: result = reader.number() != 0; break;
            default: throw TileStatus::corrupt;
        }
    }
    require(result.has_value());
    return std::move(*result);
}

std::int32_t advance(std::int32_t coordinate, std::uint32_t delta) {
    auto next = coordinate + zigzag(delta);
    require(delta != UINT32_MAX && std::in_range<std::int32_t>(next));
    return static_cast<std::int32_t>(next);
}

void geometry(Feature& feature, std::span<const std::uint32_t> words, Budget& budget) {
    Point cursor{};
    bool exterior = false;
    auto read = [&] {
        require(!words.empty());
        auto word = words.front();
        words = words.subspan(1);
        return word;
    };
    auto points = [&](unsigned count, bool line) {
        require(count > 0 && count <= words.size() / 2);
        while (count--) {
            const Point next{advance(cursor.x, read()), advance(cursor.y, read())};
            require(!line || cursor != next);
            budget.append(feature.points, next);
            cursor = next;
        }
    };
    require(!words.empty());
    while (!words.empty()) {
        const auto move = read();
        require((move & 7) == 1);
        budget.append(feature.starts, feature.points.size());
        if (feature.kind == Kind::point) {
            points(move >> 3, false);
            require(words.empty());
            return;
        }
        require(move == 9);
        points(1, false);
        const auto line = read();
        require((line & 7) == 2);
        points(line >> 3, true);
        if (feature.kind == Kind::line) continue;
        require((line >> 3) >= 2 && read() == 15);
        const auto ring = std::span(feature.points).subspan(feature.starts.back());
        require(ring.front() != ring.back());
        std::int64_t area = 0;
        auto previous = ring.back();
        for (const auto p : ring) {
            const auto term = std::int64_t(previous.x) * p.y - std::int64_t(p.x) * previous.y;
            require(!__builtin_add_overflow(area, term, &area));
            previous = p;
        }
        require(area != 0 && (exterior || area > 0));
        exterior = true;
    }
}

Feature feature(Reader reader, const Layer& layer, Budget& budget) {
    Feature result;
    std::vector<std::uint32_t> words;
    while (!reader.bytes.empty()) {
        const auto key = reader.key();
        switch (key) {
            case 8: result.id = reader.number(); break;
            case 16: budget.append(result.tags, reader.word()); break;
            case 24: {
                const auto kind = reader.word();
                if (kind > 3 || !kind) throw TileStatus::unsupported;
                result.kind = static_cast<Kind>(kind);
                break;
            }
            case 32: budget.append(words, reader.word()); break;
            case 18:
            case 34: {
                Reader packed{reader.message()};
                while (!packed.bytes.empty()) {
                    budget.append(key == 18 ? result.tags : words, packed.word());
                }
                break;
            }
            default: reader.skip(key);
        }
    }
    require(result.kind != Kind{} && result.tags.size() % 2 == 0);
    for (std::size_t i = 0; i < result.tags.size(); i += 2) {
        require(result.tags[i] < layer.keys.size() && result.tags[i + 1] < layer.values.size());
    }
    geometry(result, words, budget);
    return result;
}

Layer layer(Reader reader, Budget& budget) {
    Layer result;
    unsigned version = 0;
    const auto original = reader.bytes;
    while (!reader.bytes.empty()) {
        const auto key = reader.key();
        switch (key) {
            case 120: version = reader.word(); break;
            case 10: result.name = budget.text(reader.message()); break;
            case 26: budget.append(result.keys, budget.text(reader.message())); break;
            case 34: budget.append(result.values, value({reader.message()}, budget)); break;
            case 40: result.extent = reader.word(); break;
            default: reader.skip(key);
        }
    }
    require(version && !result.name.empty() && result.extent);
    if (version != 2) throw TileStatus::unsupported;
    // Dictionaries can follow the features that reference them.
    reader.bytes = original;
    while (!reader.bytes.empty()) {
        const auto key = reader.key();
        if (key == 18) budget.append(result.features, feature({reader.message()}, result, budget));
        else reader.skip(key);
    }
    return result;
}

std::size_t residentBytes(const std::vector<Layer>& layers) {
    std::size_t total = layers.capacity() * sizeof(Layer);
    for (const auto& layer : layers) {
        total += layer.name.capacity() + 1 + layer.keys.capacity() * sizeof(std::string) +
                 layer.values.capacity() * sizeof(Value) + layer.features.capacity() * sizeof(Feature);
        for (const auto& key : layer.keys) total += key.capacity() + 1;
        for (const auto& item : layer.values) {
            if (const auto* text = std::get_if<std::string>(&item)) total += text->capacity() + 1;
        }
        for (const auto& feature : layer.features) {
            total += feature.points.capacity() * sizeof(Point) +
                     feature.starts.capacity() * sizeof(std::size_t) +
                     feature.tags.capacity() * sizeof(std::uint32_t);
        }
    }
    return total;
}
}

Result decode(Bytes bytes, TileDecodeLimits limits) {
    if (bytes.size() > limits.maxEncodedBytes || bytes.size() > limits.maxDecodePeakBytes) {
        return {TileStatus::tooLarge, {}};
    }
    Budget budget{std::min(limits.maxDecodedBytes, limits.maxDecodePeakBytes - bytes.size())};
    Reader reader{bytes};
    Result result;
    try {
        while (!reader.bytes.empty()) {
            const auto key = reader.key();
            if (key == 26) budget.append(result.layers, layer({reader.message()}, budget));
            else reader.skip(key);
        }
        if (result.layers.size() > 1) {
            std::vector<std::string_view> names;
            for (const auto& entry : result.layers) budget.append(names, std::string_view(entry.name));
            std::sort(names.begin(), names.end());
            require(std::adjacent_find(names.begin(), names.end()) == names.end());
        }
        result.chargedBytes = residentBytes(result.layers);
        if (result.chargedBytes > limits.maxDecodedBytes ||
            result.chargedBytes > limits.maxDecodePeakBytes - bytes.size()) return {TileStatus::tooLarge, {}};
        return result;
    } catch (TileStatus error) {
        return {error, {}};
    } catch (const std::bad_alloc&) {
        return {TileStatus::tooLarge, {}};
    }
}
}
