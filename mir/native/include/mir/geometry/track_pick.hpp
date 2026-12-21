/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/core/frame_key.hpp>
#include <mir/geometry/track_gradient.hpp>
#include <mir/geometry/track_animation.hpp>

#include <utility>
#include <vector>

namespace mir {

/// Immutable path-only ID buffer. Keep it with the corresponding submitted frame.
/// The renderer owner supplies the confirmed key, discarding snapshots on surface retirement.
class TrackPicks {
public:
    /// Transfer the pixel buffer without copying it.
    TrackPicks(TrackPicks&&) = default;
    /// Replace the snapshot with another owned buffer.
    TrackPicks& operator=(TrackPicks&&) = default;

    /// Return the frontmost contributing application ID at a top-left physical pixel.
    /// A zero result means empty, outside the target or mismatched frame.
    [[nodiscard]] std::uint32_t pick(FrameKey confirmed, LocalPoint point) const {
        if (key_ != confirmed || !(point.x >= 0 && point.x < width_ &&
                point.y >= 0 && point.y < height_) || pixels_.empty()) return 0;
        return pixels_[std::size_t(point.y) * width_ + std::size_t(point.x)];
    }

private:
    friend class TrackFrame;

    TrackPicks(FrameKey key, TrackTarget target)
        : key_(key), width_(target.width), height_(target.height),
          pixels_(std::size_t(width_) * height_) {}

    FrameKey key_;
    std::uint32_t width_, height_;
    std::vector<std::uint32_t> pixels_;
};

/// One writer per frame. The target must remain alive and exclusive until finish().
/// Reuse the same nonzero ID for every run and level of detail of a logical line.
class TrackFrame {
public:
    /// Reserve four bytes per pixel separately from the stroke scratch budget. Supply
    /// the frame camera to reject stale projections, or let the first successful draw bind it.
    [[nodiscard]] static std::optional<TrackFrame> begin(FrameKey key, TrackTarget target,
                                                        std::size_t pickBytes,
                                                        std::optional<mir_camera_snapshot> camera = {}) {
        const auto count = std::uint64_t(target.width) * target.height;
        if (!key.generation || !key.revision || !count || count > pickBytes / 4 ||
            count > target.pixels.size() / 4) return {};
        return TrackFrame(key, target, camera);
    }

    /// Transfer the single writer and its ID storage.
    TrackFrame(TrackFrame&& other) noexcept
        : target_(std::exchange(other.target_, {})), picks_(std::move(other.picks_)), camera_(other.camera_) {}

    /// Replace the current writer and retire its old buffer.
    TrackFrame& operator=(TrackFrame&& other) noexcept {
        if (this != &other) {
            target_ = std::exchange(other.target_, {});
            picks_ = std::move(other.picks_);
            camera_ = other.camera_;
        }
        return *this;
    }

    /// Draw a straight ARGB8 stroke. Only nonzero quantized alpha updates the ID.
    [[nodiscard]] bool draw(std::uint32_t id, const MeasuredTrack& path, mir_camera_snapshot camera,
                            double width, std::uint32_t argb) {
        return drawBrush(id, path, camera, width, track_detail::SolidBrush{argb});
    }

    /// Draw a gradient with the same per-pixel ID rule as a solid stroke.
    [[nodiscard]] bool draw(std::uint32_t id, const MeasuredTrack& path, mir_camera_snapshot camera,
                            double width, TrackGradient gradient) {
        return track_detail::validGradient(gradient, path.snapshot()) &&
            drawBrush(id, path, camera, width, track_detail::GradientBrush{gradient});
    }

    /// Draw a cached animated stroke, including only this frame's visible dash intervals.
    [[nodiscard]] bool draw(std::uint32_t id, const TrackAnimation& path, TrackPhase phase,
                            std::uint32_t argb) {
        if (!id || !target_.width || !matches(path.camera())) return false;
        if (!path.draw(phase, argb, target_, {picks_.pixels_, id})) return false;
        camera_ = path.camera();
        return true;
    }

    /// Seal this frame. Further draws fail and subsequent snapshots are empty.
    [[nodiscard]] TrackPicks finish() {
        target_ = {};
        return std::exchange(picks_, TrackPicks({}, {}));
    }

private:
    TrackFrame(FrameKey key, TrackTarget target, std::optional<mir_camera_snapshot> camera)
        : target_(target), picks_(key, target), camera_(camera) {}

    bool matches(mir_camera_snapshot camera) const {
        if (!camera_) return true;
        const auto& a = camera_->center;
        const auto& b = camera.center;
        return a.tile_x == b.tile_x && a.tile_y == b.tile_y &&
            a.fraction_x == b.fraction_x && a.fraction_y == b.fraction_y &&
            camera_->pixels_per_unit == camera.pixels_per_unit &&
            camera_->clockwise_degrees == camera.clockwise_degrees;
    }

    template<class Brush>
    bool drawBrush(std::uint32_t id, const MeasuredTrack& path, mir_camera_snapshot camera,
                   double width, Brush brush) {
        if (!id || !target_.width || !matches(camera)) return false;
        if (!track_detail::raster(path, camera, width, brush, target_, {picks_.pixels_, id})) return false;
        camera_ = camera;
        return true;
    }

    TrackTarget target_;
    TrackPicks picks_;
    std::optional<mir_camera_snapshot> camera_;
};

} // namespace mir
