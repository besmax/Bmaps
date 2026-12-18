/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "android_backend.hpp"
#include <mir/graphics/bgfx/bgfx_coordinator.h>

namespace mir::android {

struct MapScene {
    int64_t revision, centerX, centerY, markerX, markerY, inset, rgb;

    mir_bgfx_plan plan(uint64_t generation, int width, int height) const {
        mir_bgfx_plan result{};
        result.generation = generation;
        result.scene_revision = revision;
        result.camera.version = MIR_CAMERA_SNAPSHOT_VERSION;
        result.camera.revision = revision;
        result.camera.center = {centerX, centerY, 0, 0};
        result.camera.pixels_per_unit = 1.0;
        const auto margin = static_cast<int>(inset);
        result.clip = {margin, margin, width - 2 * margin, height - 2 * margin};
        result.grid_rgb = static_cast<uint32_t>(rgb);
        result.marker_x = static_cast<float>(markerX);
        result.marker_y = static_cast<float>(markerY);
        result.marker_radius = 12.0f;
        return result;
    }
};

class AndroidCoordinator {
public:
    AndroidCoordinator(void* window, int width, int height)
        : window_(window), width_(width), height_(height) {}

    uint64_t owner() const { return owner_; }

    Attempt start(Backend backend, const MapScene* initial = nullptr) {
        const int renderer = backend == Backend::vulkan ? MIR_BGFX_VULKAN : MIR_BGFX_GLES;
        const int code = mir_bgfx_start(renderer, window_, width_, height_, &owner_);
        if (code == MIR_BGFX_INIT) return {Outcome::recoverable, "coordinator initialization failed"};
        if (code == MIR_BGFX_RESOURCES) return {Outcome::recoverable, "reference resources unavailable"};
        if (code) return status(code);
        generation_ = owner_;
        const int firstFrame = frame(initial);
        if (firstFrame) {
            const Attempt teardown = stop();
            return teardown.outcome == Outcome::ready ? status(firstFrame) : teardown;
        }
        return {Outcome::ready, "reference frame submitted"};
    }

    Attempt stop() {
        const int code = mir_bgfx_stop(owner_);
        if (code) return {Outcome::terminal, "coordinator teardown failed"};
        owner_ = 0;
        generation_ = 0;
        return {Outcome::ready, "stopped"};
    }

    int resize(int width, int height) {
        uint64_t next = 0;
        const int code = mir_bgfx_resize(owner_, generation_, width, height, &next);
        if (!code) {
            generation_ = next;
            width_ = width;
            height_ = height;
        }
        return code;
    }

    mir_bgfx_plan primaryPlan(const MapScene& scene) const {
        return scene.plan(generation_, width_, height_);
    }

    int frame(const MapScene* scene = nullptr) const {
        const MapScene reference{1, 0, 0, 0, 0, 0, 0xffffff};
        auto plan = primaryPlan(scene ? *scene : reference);
        if (!scene) {
            plan.camera.revision = 0;
            plan.marker_x = width_ * 0.5f;
            plan.marker_y = height_ * 0.5f;
        }
        return mir_bgfx_frame(owner_, &plan, 1);
    }

private:
    static Attempt status(int code) {
        switch (code) {
            case MIR_BGFX_RESOURCES: return {Outcome::terminal, "reference frame resources unavailable"};
            case MIR_BGFX_UNSUPPORTED: return {Outcome::terminal, "unsupported coordinator operation"};
            case MIR_BGFX_BUSY: return {Outcome::terminal, "coordinator busy"};
            case MIR_BGFX_THREAD: return {Outcome::terminal, "wrong coordinator thread"};
            case MIR_BGFX_INVALID: return {Outcome::terminal, "invalid coordinator arguments"};
            case MIR_BGFX_LIMIT: return {Outcome::terminal, "coordinator limit"};
            case MIR_BGFX_STALE: return {Outcome::terminal, "stale coordinator generation"};
            default: return {Outcome::terminal, "unexpected coordinator error"};
        }
    }

    void* window_;
    int width_, height_;
    uint64_t owner_ = 0;
    uint64_t generation_ = 0;
};

} // namespace mir::android
