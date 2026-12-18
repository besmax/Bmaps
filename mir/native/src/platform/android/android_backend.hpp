/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

namespace mir::android {

enum class Mode { automatic, vulkan, gles };
enum class Backend { none, vulkan, gles };
enum class Outcome { ready, recoverable, terminal };

struct Attempt {
    Outcome outcome;
    const char* reason;
};

struct Selection {
    Backend selected = Backend::none;
    bool recoverable = false;
    const char* vulkanReason = "skipped";
    const char* glesReason = "skipped";
};

// Failed starts return only after rollback. A terminal result blocks all retries.
template<class Driver>
Selection selectBackend(Mode mode, bool injectFailure, Driver& driver) {
    Selection result;
    if (mode != Mode::gles) {
        result.vulkanReason = driver.probe();
        if (!result.vulkanReason) {
            Attempt attempt = driver.start(Backend::vulkan);
            if (attempt.outcome == Outcome::ready && injectFailure) {
                attempt = driver.stop();
                if (attempt.outcome == Outcome::ready) {
                    attempt = {Outcome::recoverable, "injected Vulkan initialization failure"};
                }
            }
            result.vulkanReason = attempt.reason;
            if (attempt.outcome == Outcome::ready) result.selected = Backend::vulkan;
            if (attempt.outcome != Outcome::recoverable) return result;
        }
        if (mode == Mode::vulkan) {
            result.recoverable = true;
            return result;
        }
    }
    const Attempt attempt = driver.start(Backend::gles);
    result.glesReason = attempt.reason;
    result.recoverable = attempt.outcome == Outcome::recoverable;
    if (attempt.outcome == Outcome::ready) result.selected = Backend::gles;
    return result;
}

} // namespace mir::android
