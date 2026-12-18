/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "android_coordinator.hpp"

namespace mir::android {

class AndroidDual {
public:
    explicit AndroidDual(AndroidCoordinator& primary) : primary_(primary) {}

    int add(void* window, int width, int height) {
        if (generation_) return MIR_BGFX_BUSY;
        uint64_t next = 0;
        const int code = mir_bgfx_add(primary_.owner(), window, width, height, &next);
        if (!code) setSecondary(next, width, height);
        return code;
    }

    int resizeSecondary(int width, int height) {
        if (!generation_) return MIR_BGFX_STALE;
        uint64_t next = 0;
        const int code = mir_bgfx_resize(primary_.owner(), generation_, width, height, &next);
        if (!code) setSecondary(next, width, height);
        return code;
    }

    int remove() {
        if (!generation_) return MIR_BGFX_STALE;
        const int code = mir_bgfx_remove(primary_.owner(), generation_);
        if (!code) setSecondary(0, 0, 0);
        return code;
    }

    int frame(const MapScene& primary, const MapScene* secondary) const {
        if ((generation_ != 0) != (secondary != nullptr)) return MIR_BGFX_STALE;
        if (!secondary) return primary_.frame(&primary);
        const mir_bgfx_plan plans[] = {
            primary_.primaryPlan(primary),
            secondary->plan(generation_, width_, height_),
        };
        return mir_bgfx_frame(primary_.owner(), plans, 2);
    }

private:
    void setSecondary(uint64_t generation, int width, int height) {
        generation_ = generation;
        width_ = width;
        height_ = height;
    }

    AndroidCoordinator& primary_;
    uint64_t generation_ = 0;
    int width_ = 0, height_ = 0;
};

} // namespace mir::android
