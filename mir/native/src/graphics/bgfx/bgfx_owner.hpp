/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <atomic>

namespace mir {

// The diagnostic harness and scene coordinator share a single bgfx runtime.
class BgfxLease {
    inline static std::atomic_flag taken = ATOMIC_FLAG_INIT;
    bool held = false;
public:
    BgfxLease() = default;
    BgfxLease(const BgfxLease&) = delete;
    BgfxLease& operator=(const BgfxLease&) = delete;

    static bool busy() {
        return taken.test(std::memory_order_acquire);
    }

    bool acquire() {
        if (taken.test_and_set(std::memory_order_acquire)) return false;
        held = true;
        return true;
    }

    void release() {
        if (!held) return;
        held = false;
        taken.clear(std::memory_order_release);
    }
};

} // namespace mir
