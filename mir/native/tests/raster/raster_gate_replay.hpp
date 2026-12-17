/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/camera/camera_motion.hpp>
#include <mir/raster/raster.hpp>
#include <mir/raster/tile_cache.hpp>
#include <mir/raster/tile_decode.hpp>
#include <mir/raster/tile_fallback.hpp>
#include <mir/raster/tile_plan.hpp>

#include <algorithm>
#include <array>
#include <chrono>
#include <cstddef>
#include <cstdint>
#include <filesystem>
#include <fstream>
#include <initializer_list>
#include <map>
#include <memory>
#include <optional>
#include <span>
#include <stdexcept>
#include <string>
#include <utility>
#include <vector>

namespace raster_gate {

using namespace mir;
using Pixel = std::array<std::uint8_t, 4>;

inline void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}

struct Pending {
    TileRead read;
    std::uint64_t id;
    std::vector<std::uint8_t> encoded;
};

class Replay {
    struct Resource : Session::Resource {
        void initialize() override {}
    };

    static constexpr std::size_t maxEncoded = 16 * 1024;
    std::filesystem::path fixtures_;
    Session session_{std::make_unique<Resource>(), 1};
    TileRequests requests_{session_, {4, 1, 0}};
    TileDecodeQueue decode_{{1, 1, 1, 1, maxEncoded, 128, 128 * 128 * 4}};
    TileCache cache_{{6 * 64 * 64 * 4, 0}};
    std::uint64_t sequence_{};
    std::optional<TileRead> next_;
    std::map<TileKey, TileDimensions> sizes_;
    struct Resident { TileUpload image; std::uint64_t generation; };
    std::map<TileKey, Resident> resident_;

    std::vector<std::uint8_t> bytes(const TileKey& key) const {
        auto path = fixtures_ / "local.png";
        if (key.layer != "local") {
            path = fixtures_ / key.layer / std::to_string(key.level) /
                   std::to_string(key.x) / (std::to_string(key.y) + ".png");
        }
        auto size = std::filesystem::file_size(path);
        require(size <= maxEncoded, "fixture exceeds encoded byte budget");
        std::vector<std::uint8_t> data(size);
        std::ifstream input(path, std::ios::binary);
        if (!input.read(reinterpret_cast<char*>(data.data()), data.size())) {
            throw std::runtime_error("could not read " + path.string());
        }
        return data;
    }

    void release(const std::vector<TileRelease>& releases) {
        for (const auto& release : releases) {
            require(std::erase_if(resident_, [&](const auto& entry) {
                return entry.second.image.id == release.id;
            }) == 1, "cache released unknown image");
        }
    }

    static std::int64_t samplePosition(std::int64_t tile, int pixel, int size, std::int64_t side) {
        return tile * side + (2 * pixel + 1) * side / (2 * size);
    }

public:
    explicit Replay(std::filesystem::path fixtures) : fixtures_(std::move(fixtures)) {
        session_.attach(std::make_unique<Resource>());
    }

    std::size_t lastWork{};
    std::vector<TileKey> plan(const std::string& layer, int level, const TileMatrix& matrix,
                              TileBounds visible, TileBounds coverage) {
        TileLevelView view{level, matrix, visible, std::span(&coverage, 1)};
        auto result = planVisibleTiles(std::span(&view, 1), level, {}, {4, 8}).value();
        require(!result.truncated, "visible plan exceeded replay budget");
        lastWork = result.work;
        std::vector<TileKey> keys;
        for (const auto& tile : result.tiles) {
            TileKey key{layer, result.level, tile.canonical.x, tile.canonical.y};
            sizes_.insert_or_assign(key, tile.dimensions);
            keys.push_back(std::move(key));
        }
        return keys;
    }

    void changeSource(std::uint64_t revision) {
        session_.setRevision(revision);
        demand({});
    }

    void demand(std::initializer_list<TileDemand> demands) {
        require(requests_.update(session_.work(), demands), "demand rejected");
    }

    bool canStart() {
        if (!next_) next_ = requests_.next();
        return next_.has_value();
    }

    Pending start() {
        require(canStart(), "no scheduled read");
        auto read = std::move(*next_);
        next_.reset();
        auto id = ++sequence_;
        require(decode_.beginRead(id) == TileStatus::ok, "read slot unavailable");
        auto encoded = bytes(read.key());
        return {std::move(read), id, std::move(encoded)};
    }

    bool finish(Pending& pending) {
        auto completion = pending.read.complete();
        if (!requests_.accept(completion)) {
            require(decode_.cancelRead(pending.id), "missing cancelled read");
            return false;
        }
        auto key = completion.key();
        const auto size = sizes_.at(key);
        std::optional<std::uint64_t> old;
        if (auto found = resident_.find(key); found != resident_.end()) old = found->second.image.id;
        auto admitted = cache_.admit(pending.id, {.decoded = std::uint64_t(size.width) * size.height * 4}, old);
        require(admitted.has_value(), "resident byte budget exceeded");
        release(*admitted);
        require(decode_.completeRead(pending.id, pending.encoded) == TileStatus::ok, "completion rejected");
        auto decoded = decode_.decodeOne();
        require(decoded && decoded->id == pending.id && decoded->status == TileStatus::ok, "decode failed");
        auto image = decode_.takeUpload();
        require(image && image->id == pending.id && image->width == size.width &&
                image->height == size.height, "unexpected decoded image");
        require(resident_.emplace(key, Resident{std::move(*image), session_.work().generation}).second, "duplicate resident key");
        require(decode_.finishUpload(pending.id), "upload not finished");
        session_.requestFrame();
        return true;
    }

    void deliver(const TileKey& expected) {
        auto pending = start();
        require(pending.read.key() == expected, "read order mismatch");
        require(finish(pending), "wanted read cancelled");
    }

    std::int64_t panOneTile(std::int64_t column) {
        FrameScheduler::Time now{};
        session_.finishFrame(session_.beginFrame(now).value());
        require(!session_.nextWakeup(now), "unexpected idle wakeup");
        CameraMotion camera({MIR_CAMERA_SNAPSHOT_VERSION, 0, 0, 0, {column, 1024, .5, .5}, 64, 0});
        mir_camera_command pan{};
        pan.kind = MIR_CAMERA_PAN;
        pan.x = -64;
        require(camera.gesture(pan, 1), "pan rejected");
        session_.requestFrame();
        now += std::chrono::nanoseconds(1);
        auto frame = session_.beginFrame(now).value();
        auto center = camera.sample(1).value().center;
        session_.finishFrame(frame);
        require(!session_.nextWakeup(now), "gesture did not settle");
        return center.tile_x;
    }

    Pixel pixel(const TileKey& target, int x, int y) {
        std::vector<TileRegion> coverage;
        std::vector<ReadyTile> ready;
        for (const auto& [key, size] : sizes_) coverage.push_back({key});
        auto revision = session_.work().generation;
        for (const auto& [key, image] : resident_) ready.push_back({key, image.generation});
        auto fragments = planTileFallback({target}, revision, coverage, ready).value();
        if (fragments.empty()) return {};
        auto size = sizes_.at(target);
        auto side = std::int64_t{1} << (52 - target.level);
        auto px = samplePosition(target.x, x, size.width, side);
        auto py = samplePosition(target.y, y, size.height, side);
        for (const auto& [key, clip, transparent] : fragments) {
            if (px < clip.left || px >= clip.right || py < clip.top || py >= clip.bottom) continue;
            const auto& image = resident_.at(key).image;
            require(cache_.touch(image.id), "fragment image evicted");
            auto sourceSide = std::int64_t{1} << (52 - key.level);
            auto u = (px - key.x * sourceSide) * image.width / sourceSide;
            auto v = (py - key.y * sourceSide) * image.height / sourceSide;
            Pixel result;
            std::copy_n(image.rgba.begin() + 4 * (v * image.width + u), 4, result.begin());
            return result;
        }
        return {};
    }

    Pixel blend(std::initializer_list<std::pair<TileKey, double>> order, int x, int y) {
        std::vector<Pixel> pixels;
        pixels.reserve(order.size());
        std::vector<RasterLayer> layers;
        for (const auto& [key, opacity] : order) {
            const auto& source = pixels.emplace_back(pixel(key, x, y));
            layers.push_back({source, source, 1, opacity});
        }
        Pixel output;
        require(compositeRasterRgba8(layers, output), "composite failed");
        return output;
    }

    void trim(std::uint64_t bytes) { release(cache_.trim({bytes, 0})); }
    std::uint64_t residentBytes() const { return cache_.bytes().decoded; }
    std::uint64_t peakBytes() const { return cache_.peak().cpu; }
};

} // namespace raster_gate
