/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/samples/dense_sample.h>
#include <mir/markers/marker_images.hpp>
#include <mir/graphics/bgfx/marker_quad.hpp>

#include <array>
#include <chrono>

namespace {
using namespace mir;
using Clock = std::chrono::steady_clock;

constexpr unsigned side = 100;
constexpr unsigned symbols = side * side;
constexpr unsigned edge = 8, imageBytes = edge * edge * 4;
constexpr unsigned columns = 20, rows = 10, pageSize = columns * rows;
constexpr unsigned pages = symbols / pageSize, jobsPerFrame = 2 * pageSize;
constexpr unsigned placeholderSlot = 12, sharedSlot = 13, firstPageSlot = 14;
static_assert(symbols % pageSize == 0 && firstPageSlot + pages == 64);

uint32_t imageSlot(uint64_t image) {
    return image ? firstPageSlot + (image - 1) / pageSize : sharedSlot;
}

AtlasRegion region(uint64_t image) {
    if (!image) return {0, 0, edge, edge, edge, edge};
    const int cell = (image - 1) % pageSize;
    return {int(cell % columns * edge), int(cell / columns * edge), edge, edge, columns * edge, rows * edge};
}

std::array<uint8_t, imageBytes> artwork(uint64_t image) {
    // Multiplication by an odd number permutes the low 24 color bits.
    const uint32_t color = uint32_t(image + 1) * 0x9e3779u;
    std::array<uint8_t, imageBytes> rgba;
    for (unsigned y = 0; y < edge; ++y) {
        for (unsigned x = 0; x < edge; ++x) {
            unsigned offset = (y * edge + x) * 4;
            const uint8_t stripe = ((x + y + image) % 5 == 0) ? 96 : 0;
            rgba[offset] = uint8_t(color >> 16) ^ stripe;
            rgba[offset + 1] = uint8_t(color >> 8);
            rgba[offset + 2] = uint8_t(color);
            rgba[offset + 3] = 255;
        }
    }
    return rgba;
}

struct Page {
    std::vector<uint8_t> pixels;
    unsigned filled{};
};

// Logical residency is per 8x8 image. A draw can reference its cell only
// after every cell in the immutable GPU page has arrived.
class Atlas final : public MarkerImageBackend {
public:
    explicit Atlas(uint64_t owner) : owner_(owner) {}

    int begin(uint64_t generation) {
        generation_ = generation;
        status = MIR_BGFX_OK;
        uploads = bytes = 0;
        if (!resident[placeholderSlot]) {
            constexpr uint8_t gray[]{144,144,144,255};
            send(placeholderSlot, 1, 1, gray);
        }
        return status;
    }

    bool upload(MarkerImageSlot, MarkerImageKey key, std::span<const uint8_t> rgba) override {
        if (status) return false;
        const auto slot = imageSlot(key.id);
        if (resident[slot]) return true;
        if (slot == sharedSlot) return send(slot, edge, edge, rgba);

        auto& page = staging_[slot - firstPageSlot];
        const auto cell = region(key.id);
        page.pixels.resize(pageSize * imageBytes);
        for (int y = 0; y < cell.height; ++y) {
            const size_t offset = 4 * ((cell.y + y) * cell.atlasWidth + cell.x);
            std::copy_n(rgba.data() + y * edge * 4, edge * 4, page.pixels.data() + offset);
        }
        if (page.filled + 1 == pageSize) {
            if (!send(slot, cell.atlasWidth, cell.atlasHeight, page.pixels)) return false;
            page = {};
        } else {
            ++page.filled;
        }
        return true;
    }

    // All keys fit concurrently and keep one revision for the owner's lifetime.
    // The coordinator owns physical destruction at stop.
    void destroy(MarkerImageSlot) override {}

    int status{};
    uint32_t uploads{}, bytes{}, textures{}, textureBytes{};
    std::array<bool, 64> resident{};

private:
    bool send(unsigned slot, unsigned w, unsigned h, std::span<const uint8_t> data) {
        status = mir_bgfx_raster_upload(owner_, generation_, slot, w, h, data.data(), data.size());
        if (status) return false;
        resident[slot] = true;
        ++uploads;
        ++textures;
        bytes += data.size();
        textureBytes += data.size();
        return true;
    }

    uint64_t owner_, generation_{};
    std::array<Page, pages> staging_;
};

constexpr MarkerImageLimits limits{
    jobsPerFrame * imageBytes, jobsPerFrame, (symbols + 1) * imageBytes, symbols + 1,
    jobsPerFrame, jobsPerFrame, jobsPerFrame * imageBytes
};

PlanePoint gridPoint(unsigned index) {
    if (index == 0) return {{-57, .5}, {0, 0}};
    return {{int(index % side) - int(side / 2), .5}, {int(index / side) - int(side / 2), .5}};
}

class Scene {
public:
    explicit Scene(bool shared) {
        std::vector<Symbol> batch;
        batch.reserve(symbols);
        requests.reserve(symbols);
        for (unsigned i = 0; i < symbols; ++i) {
            const uint64_t id = i + 1, image = shared ? 0 : id;
            batch.push_back({id, 0, gridPoint(i), {}, {image, 1}});
            requests.push_back({{image, 1, edge, edge}, 0});
        }
        ready = layer.apply(batch, {}, {}) == symbols;
    }

    bool animate(int64_t now) {
        if (now < nextTurn_) return true;
        const int64_t duration = std::min<int64_t>(800000000, INT64_MAX - now);
        if (!duration) return false;
        for (unsigned i = 0; i < symbols; ++i) {
            const double degrees = (i % 2 ? -1 : 1) * (forward_ ? 60. : -60.);
            const SymbolPose pose{forward_ ? .8 : 1., degrees, forward_ ? .75 : 1.};
            if (!layer.animate(i + 1, gridPoint(i), pose, now, duration)) return false;
        }
        nextTurn_ = now + duration;
        forward_ = !forward_;
        return true;
    }

    SymbolLayer layer;
    std::vector<MarkerImageRequest> requests;
    bool ready{};

private:
    int64_t nextTurn_{};
    bool forward_{true};
};

// Bound the replay camera excursion so the workload stays at 10,000 visible
// markers through the host's pan, zoom and rotation probes and any clip aspect.
mir_camera_snapshot boardCamera(const mir_bgfx_plan& plan) {
    auto camera = plan.camera;
    auto axis = [](int64_t tile, double fraction) {
        const double value = 3 * std::tanh((double(tile) + fraction) / 64.);
        const auto whole = int64_t(std::floor(value));
        const double part = value - whole;
        return part >= 1 ? std::pair{whole + 1, 0.} : std::pair{whole, part};
    };
    const auto x = axis(camera.center.tile_x, camera.center.fraction_x);
    const auto y = axis(camera.center.tile_y, camera.center.fraction_y);
    camera.center = {x.first, y.first, x.second, y.second};
    const double zoom = 1 + .12 * std::tanh(std::log2(camera.pixels_per_unit));
    camera.pixels_per_unit = std::min(plan.clip.width, plan.clip.height) * zoom / 180.;
    return camera;
}

class Replay {
public:
    explicit Replay(uint64_t token) : owner(token), atlas_(owner), images_(limits, atlas_) {
        ready_ = images_.attach(owner);
    }

    int draw(const mir_bgfx_plan& plan, int mode, mir_dense_stats& stats) {
        if (!ready_) return MIR_BGFX_RESOURCES;
        if (plan.generation < acceptedGeneration_) return MIR_BGFX_STALE;
        if (plan.generation != generation_) {
            scenes_ = {};
            generation_ = plan.generation;
        }
        auto& scene = scenes_[mode - 3];
        if (!scene) scene = std::make_unique<Scene>(mode == 3);
        if (!scene->ready || !scene->animate(plan.camera.timestamp_nanos)) return MIR_BGFX_INVALID;
        if (int status = atlas_.begin(plan.generation)) return status;

        auto residency = images_.frame(owner, ++serial_, scene->requests);
        if (!residency) return MIR_BGFX_INVALID;
        for (const auto& job : residency->jobs) {
            if (!images_.decoded(job, artwork(job.key.id))) return MIR_BGFX_RESOURCES;
        }
        if (atlas_.status) return atlas_.status;

        const auto camera = boardCamera(plan);
        const double half = camera.pixels_per_unit * .42;
        const SymbolBox box{-half, -half, half, half};
        const double radius = half * 6;
        const SymbolBox target{-radius, -radius, radius, radius};
        auto slotFor = [&](const Symbol& symbol) {
            const auto slot = imageSlot(symbol.artwork.id);
            return residency->slots[symbol.id - 1] && atlas_.resident[slot] ? slot : placeholderSlot;
        };
        const LocalPoint viewport{double(plan.clip.width), double(plan.clip.height)};
        auto frame = scene->layer.sample({plan.generation, serial_}, camera.timestamp_nanos, camera, viewport,
            [&](const Symbol& symbol) {
                const auto cell = slotFor(symbol) == placeholderSlot ? AtlasRegion{0,0,1,1,1,1} : region(symbol.artwork.id);
                if (symbol.id == 1)
                    return MarkerClip::make(target, MarkerMask::Circle, radius, MarkerAspect::Crop, cell).value();
                return MarkerClip::make(box, MarkerMask::Rounded, half * .3, MarkerAspect::Crop, cell).value();
            });
        if (!frame) return MIR_BGFX_INVALID;

        quads_.clear();
        quads_.reserve(frame->items.size());
        for (size_t i = 0; i < frame->items.size(); ++i) {
            auto placed = frame->items[i];
            placed.anchor.x += plan.clip.x;
            placed.anchor.y += plan.clip.y;
            if (placed.symbol.id == 1) {
                stats.anchor_x_px = placed.anchor.x;
                stats.anchor_y_px = placed.anchor.y;
            }
            const auto slot = slotFor(placed.symbol);
            stats.placeholders += slot == placeholderSlot;
            stats.batches += quads_.empty() || quads_.back().quad.slot != slot;
            quads_.push_back(markerQuad(placed, frame->clips[i], slot));
        }
        stats.visible = stats.animated = uint32_t(quads_.size());
        stats.uploads = atlas_.uploads;
        stats.upload_bytes = atlas_.bytes;
        stats.resident_textures = atlas_.textures;
        stats.resident_bytes = atlas_.textureBytes;
        stats.decoded_bytes = images_.usage().decodedBytes;
        const int status = mir_bgfx_marker_frame(owner, &plan, quads_.data(), quads_.size());
        if (!status) acceptedGeneration_ = plan.generation;
        return status;
    }

    const uint64_t owner;
    bool hasTextures() const { return atlas_.textures != 0; }

private:
    Atlas atlas_;
    MarkerImages images_;
    bool ready_{};
    uint64_t generation_{}, acceptedGeneration_{}, serial_{};
    std::array<std::unique_ptr<Scene>, 2> scenes_;
    std::vector<mir_marker_quad> quads_;
};
} // namespace

int mir_dense_sample(uint64_t owner, const mir_bgfx_plan* plan, int mode, mir_dense_stats* out) {
    const auto start = Clock::now();
    if (!owner || !plan || !out || !plan->generation || (mode != 3 && mode != 4) ||
        plan->clip.x < 0 || plan->clip.y < 0 || plan->clip.width <= 0 || plan->clip.height <= 0)
        return MIR_BGFX_INVALID;
    mir_screen_point zero;
    if (mir_camera_project(&plan->camera, plan->camera.center, &zero) != MIR_OK) return MIR_BGFX_INVALID;
    try {
        static thread_local std::unique_ptr<Replay> replay;
        if (replay && owner < replay->owner) return MIR_BGFX_STALE;
        mir_dense_stats stats{};
        if (!replay || owner != replay->owner) {
            auto next = std::make_unique<Replay>(owner);
            const int status = next->draw(*plan, mode, stats);
            // An accepted upload establishes ownership even if submission fails.
            if (next->hasTextures()) replay = std::move(next);
            if (status) return status;
        } else if (int status = replay->draw(*plan, mode, stats)) {
            return status;
        }
        stats.frame_ns = std::chrono::duration_cast<std::chrono::nanoseconds>(Clock::now() - start).count();
        *out = stats;
        return MIR_BGFX_OK;
    } catch (...) {
        return MIR_BGFX_RESOURCES;
    }
}
