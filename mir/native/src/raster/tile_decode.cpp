/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/raster/tile_decode.hpp>

#include <algorithm>
#include <array>
#include <cstdlib>
#include <limits>
#include <string_view>
#include <utility>
#include <zlib.h>

namespace mir {
namespace {

using Bytes = std::span<const std::uint8_t>;

std::uint32_t bigEndian(Bytes bytes) {
    return std::uint32_t{bytes[0]} << 24 | std::uint32_t{bytes[1]} << 16 |
           std::uint32_t{bytes[2]} << 8 | bytes[3];
}

struct Png {
    std::uint32_t width{}, height{};
    unsigned channels{};
    std::vector<std::uint8_t> compressed;
};

TileStatus header(Bytes bytes, const TileDecodeLimits& limits, Png& png) {
    if (bytes.size() != 13) return TileStatus::corrupt;
    png.width = bigEndian(bytes);
    png.height = bigEndian(bytes.subspan(4));
    if (!png.width || !png.height) return TileStatus::corrupt;
    if (png.width > limits.maxDimension || png.height > limits.maxDimension ||
        png.width > limits.maxDecodedBytes / 4 / png.height) return TileStatus::tooLarge;
    if (bytes[8] != 8 || (bytes[9] != 2 && bytes[9] != 6) ||
        bytes[10] || bytes[11] || bytes[12]) return TileStatus::unsupported;
    png.channels = bytes[9] == 6 ? 4 : 3;
    return TileStatus::ok;
}

constexpr std::size_t inflateWorkspaceBytes = 64 * 1024;

bool fitsDecodePeak(const Png& png, std::size_t encodedBytes, std::size_t budget) {
    // header() already bounded width * height * 4 by maxDecodedBytes.
    const auto stride = std::size_t{png.width} * png.channels;
    if (stride >= std::numeric_limits<uInt>::max() / png.height) return false;
    const auto rawBytes = (stride + 1) * png.height;
    const auto rgbaBytes = std::size_t{png.width} * png.height * 4;
    for (auto bytes : {encodedBytes, encodedBytes, rawBytes, rgbaBytes, inflateWorkspaceBytes}) {
        if (bytes > budget) return false;
        budget -= bytes;
    }
    return true;
}

struct InflateBudget {
    std::size_t remaining{inflateWorkspaceBytes};
    bool exceeded{};
};

voidpf allocateInflate(voidpf opaque, uInt count, uInt size) {
    auto& budget = *static_cast<InflateBudget*>(opaque);
    if (size && count > budget.remaining / size) {
        budget.exceeded = true;
        return nullptr;
    }
    budget.remaining -= std::size_t{count} * size;
    return std::calloc(count, size);
}

void freeInflate(voidpf, voidpf address) {
    std::free(address);
}

bool validTag(std::string_view tag) {
    return (tag[2] >= 'A' && tag[2] <= 'Z') &&
           std::all_of(tag.begin(), tag.end(), [](char c) {
               return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
           });
}

TileStatus parse(Bytes bytes, const TileDecodeLimits& limits, Png& png) {
    constexpr std::array<std::uint8_t, 8> signature{137, 80, 78, 71, 13, 10, 26, 10};
    if (bytes.size() < signature.size() ||
        !std::equal(signature.begin(), signature.end(), bytes.begin())) return TileStatus::corrupt;
    const auto encodedBytes = bytes.size();
    bytes = bytes.subspan(signature.size());
    bool palette = false, data = false, endOfData = false;
    while (bytes.size() >= 12) {
        const auto size = bigEndian(bytes);
        if (size > 0x7fffffff || size > bytes.size() - 12) return TileStatus::corrupt;
        const std::string_view tag(reinterpret_cast<const char*>(bytes.data() + 4), 4);
        const auto payload = bytes.subspan(8, size);
        const auto crc = crc32(0, bytes.data() + 4, size + 4);
        bytes = bytes.subspan(8 + size);
        if (!validTag(tag) || crc != bigEndian(bytes)) return TileStatus::corrupt;
        bytes = bytes.subspan(4);

        if (!png.width) {
            if (tag != "IHDR") return TileStatus::corrupt;
            auto status = header(payload, limits, png);
            if (status != TileStatus::ok) return status;
            if (!fitsDecodePeak(png, encodedBytes, limits.maxDecodePeakBytes)) return TileStatus::tooLarge;
            png.compressed.reserve(encodedBytes);
        } else if (tag == "IHDR") {
            return TileStatus::corrupt;
        } else if (tag == "PLTE") {
            if (palette || data || !size || size > 768 || size % 3) return TileStatus::corrupt;
            palette = true;
        } else if (tag == "IDAT") {
            if (endOfData) return TileStatus::corrupt;
            data = true;
            png.compressed.insert(png.compressed.end(), payload.begin(), payload.end());
        } else if (tag == "IEND") {
            return data && !size && bytes.empty() ? TileStatus::ok : TileStatus::corrupt;
        } else {
            if (tag[0] < 'a' || tag == "tRNS" || tag == "acTL") return TileStatus::unsupported;
            endOfData = data;
        }
    }
    return TileStatus::corrupt;
}

int paeth(int a, int b, int c) {
    const int p = a + b - c;
    const int da = std::abs(p - a), db = std::abs(p - b), dc = std::abs(p - c);
    if (da <= db && da <= dc) return a;
    return db <= dc ? b : c;
}

bool reconstruct(std::span<std::uint8_t> row, Bytes previous, unsigned channels, unsigned filter) {
    if (filter > 4) return false;
    for (std::size_t i = 0; i < row.size(); ++i) {
        const int a = i >= channels ? row[i - channels] : 0;
        const int b = previous.empty() ? 0 : previous[i];
        const int c = i >= channels && !previous.empty() ? previous[i - channels] : 0;
        switch (filter) {
            case 1: row[i] += a; break;
            case 2: row[i] += b; break;
            case 3: row[i] += (a + b) / 2; break;
            case 4: row[i] += paeth(a, b, c); break;
        }
    }
    return true;
}

TileStatus pixels(Png& png, TileUpload& tile) {
    const auto stride = std::size_t{png.width} * png.channels;
    constexpr auto maxStream = std::numeric_limits<uInt>::max();
    if (png.compressed.size() > maxStream) return TileStatus::tooLarge;
    std::vector<std::uint8_t> raw((stride + 1) * png.height);
    InflateBudget budget;
    z_stream stream{};
    stream.zalloc = allocateInflate;
    stream.zfree = freeInflate;
    stream.opaque = &budget;
    stream.next_in = png.compressed.data();
    stream.avail_in = static_cast<uInt>(png.compressed.size());
    stream.next_out = raw.data();
    stream.avail_out = static_cast<uInt>(raw.size());
    if (inflateInit(&stream) != Z_OK) {
        return budget.exceeded ? TileStatus::tooLarge : TileStatus::corrupt;
    }
    const int status = inflate(&stream, Z_FINISH);
    const bool complete = status == Z_STREAM_END && !stream.avail_in && !stream.avail_out;
    inflateEnd(&stream);
    if (budget.exceeded) return TileStatus::tooLarge;
    if (!complete) return TileStatus::corrupt;

    tile.width = png.width;
    tile.height = png.height;
    tile.rgba.resize(std::size_t{png.width} * png.height * 4);
    Bytes previous;
    auto output = tile.rgba.begin();
    for (std::size_t y = 0; y < png.height; ++y) {
        const auto start = y * (stride + 1);
        auto row = std::span(raw).subspan(start + 1, stride);
        if (!reconstruct(row, previous, png.channels, raw[start])) return TileStatus::corrupt;
        if (png.channels == 4) {
            output = std::copy(row.begin(), row.end(), output);
        } else {
            for (std::size_t x = 0; x < stride; x += 3) {
                output = std::copy_n(row.begin() + x, 3, output);
                *output++ = 255;
            }
        }
        previous = row;
    }
    return TileStatus::ok;
}

}

TileStatus TileDecodeQueue::beginRead(std::uint64_t id) {
    const auto matches = [id](const auto& entry) { return entry.id == id; };
    if (reads_.contains(id) || uploads_.contains(id) ||
        std::any_of(encoded_.begin(), encoded_.end(), matches) ||
        std::any_of(staged_.begin(), staged_.end(), matches)) return TileStatus::duplicate;
    if (reads_.size() >= limits_.ioSlots) return TileStatus::busy;
    reads_.insert(id);
    return TileStatus::ok;
}

bool TileDecodeQueue::cancelRead(std::uint64_t id) {
    return reads_.erase(id) != 0;
}

bool TileDecodeQueue::discard(std::uint64_t id) {
    const auto matches = [id](const auto& entry) { return entry.id == id; };
    return cancelRead(id) || std::erase_if(encoded_, matches) != 0 ||
           std::erase_if(staged_, matches) != 0;
}

TileStatus TileDecodeQueue::completeRead(std::uint64_t id, Bytes bytes) {
    if (!reads_.contains(id)) return TileStatus::unknown;
    if (bytes.size() > limits_.maxEncodedBytes) {
        reads_.erase(id);
        return TileStatus::tooLarge;
    }
    if (encoded_.size() >= limits_.decodeSlots) return TileStatus::busy;
    encoded_.push_back({id, {bytes.begin(), bytes.end()}});
    reads_.erase(id);
    return TileStatus::ok;
}

std::optional<TileDecodeResult> TileDecodeQueue::decodeOne() {
    if (encoded_.empty() || staged_.size() >= limits_.stagingSlots) return {};
    const auto& job = encoded_.front();
    Png png;
    auto status = parse(job.bytes, limits_, png);
    TileUpload tile{job.id, 0, 0, {}};
    if (status == TileStatus::ok) status = pixels(png, tile);
    if (status == TileStatus::ok) staged_.push_back(std::move(tile));
    TileDecodeResult result{job.id, status};
    encoded_.pop_front();
    return result;
}

std::optional<TileUpload> TileDecodeQueue::takeUpload() {
    if (staged_.empty() || uploads_.size() >= limits_.uploadSlots) return {};
    uploads_.insert(staged_.front().id);
    auto tile = std::move(staged_.front());
    staged_.pop_front();
    return tile;
}

bool TileDecodeQueue::finishUpload(std::uint64_t id) {
    return uploads_.erase(id) != 0;
}

}
