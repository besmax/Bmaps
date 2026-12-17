/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "direct_vulkan_frame.hpp"
#include <map>
#include <memory>

namespace mir::direct {

// All entry points run on the sample's main thread, including shared queue operations.
template<class Device, class Scene, class Window>
class Coordinator {
    struct Slot {
        Window window;
        std::unique_ptr<Scene> scene;
        bool raster;
        int rebuilds = 0;
        VkResult failure = VK_SUCCESS;
    };

    std::unique_ptr<Device> device;
    std::map<int64_t, Slot> slots;
    int64_t serial = 0, epoch = 1;
    // A forced Vulkan process gets one reconstruction, even across activity restarts.
    static constexpr int maxReconstructions = 1;
    int losses = 0;
    bool validation = false;
    static constexpr int maxSwapchainRetries = 2;

public:
    int64_t generation() const { return epoch; }

    int64_t attach(Window window, bool validate, bool raster = false) {
        if (losses > maxReconstructions) return VK_ERROR_DEVICE_LOST;
        if (!window) return VK_ERROR_SURFACE_LOST_KHR;
        if (serial == INT64_MAX || (!slots.empty() && validation != validate))
            return VK_ERROR_INITIALIZATION_FAILED;
        slots.emplace(++serial, Slot{std::move(window), nullptr, raster});
        validation = validate;
        return serial;
    }

    void detach(int64_t id) {
        if (!slots.erase(id) || !slots.empty()) return;
        device.reset();
        if (epoch < INT64_MAX) ++epoch;
    }

    VkResult frame(int64_t id, int64_t expected, bool inject) {
        auto it = slots.find(id);
        if (it == slots.end()) return VK_ERROR_SURFACE_LOST_KHR;
        if (expected != epoch) return VK_NOT_READY;
        if (losses > maxReconstructions) return VK_ERROR_DEVICE_LOST;
        auto& slot = it->second;
        if (slot.failure != VK_SUCCESS) return slot.failure;
        VkResult result;
        bool started = false;
        try {
            if (!device) device = std::make_unique<Device>();
            if (!slot.scene) {
                slot.scene = std::make_unique<Scene>();
                slot.scene->start(slot.window.get(), *device, validation, slot.raster);
            }
            started = true;
            result = inject ? VK_ERROR_DEVICE_LOST :
                slot.raster ? slot.scene->sampleRaster() : drawFrame(*slot.scene);
            if (result == VK_SUCCESS) slot.rebuilds = 0;
            if (result == VK_SUCCESS || result == VK_TIMEOUT || result == VK_NOT_READY) return result;
        } catch (VkResult error) {
            if (started && (error == VK_TIMEOUT || error == VK_NOT_READY)) return error;
            result = error;
        } catch (...) {
            result = VK_ERROR_OUT_OF_HOST_MEMORY;
        }
        if (result == VK_ERROR_DEVICE_LOST) return invalidate();
        slot.scene.reset();
        if ((result == VK_ERROR_OUT_OF_DATE_KHR || result == VK_SUBOPTIMAL_KHR) &&
            slot.rebuilds++ < maxSwapchainRetries) return VK_NOT_READY;
        slot.failure = result < 0 ? result : VK_ERROR_INITIALIZATION_FAILED;
        return slot.failure;
    }

private:
    VkResult invalidate() {
        for (auto& entry : slots) entry.second.scene.reset();
        device.reset();
        ++losses;
        if (epoch == INT64_MAX) losses = maxReconstructions + 1;
        else ++epoch;
        return losses > maxReconstructions ? VK_ERROR_DEVICE_LOST : VK_NOT_READY;
    }
};

} // namespace mir::direct
