/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../../../src/graphics/direct/direct_coordinator.hpp"
#include <cassert>
#include <memory>

namespace {
bool delayed;
int scenes, devices, starts, draws, samples;
VkResult startup = VK_SUCCESS, present = VK_SUCCESS;
struct Device {
    Device() { assert(++devices == 1); }
    ~Device() { assert(!scenes); --devices; }
};
struct Scene {
    Scene() { ++scenes; }
    ~Scene() { --scenes; }
    bool raster{};
    VkResult sampleRaster() {
        assert(raster);
        if (delayed) throw VK_TIMEOUT;
        ++samples;
        return VK_SUCCESS;
    }
    void start(int*, Device&, bool, bool dynamic) {
        raster = dynamic;
        ++starts;
        if (startup != VK_SUCCESS) throw startup;
    }
    VkResult wait() { return VK_SUCCESS; }
    VkResult acquire(uint32_t&) { return VK_SUCCESS; }
    VkResult submit(uint32_t) { return VK_SUCCESS; }
    VkResult present(uint32_t) { ++draws; return ::present; }
};
using Host = mir::direct::Coordinator<Device, Scene, std::unique_ptr<int>>;
}

int main() {
    Host host;
    auto attach = [&] { return host.attach(std::make_unique<int>(), true); };
    const auto a = attach(), b = attach();
    assert(a > 0 && b > a);
    assert(host.attach(std::make_unique<int>(), false) < 0);
    const auto first = host.generation();
    auto frame = [&](auto id) { return host.frame(id, host.generation(), false); };
    assert(frame(a) == VK_SUCCESS && frame(b) == VK_SUCCESS);
    assert(devices == 1 && scenes == 2);
    present = VK_SUBOPTIMAL_KHR;
    assert(frame(a) == VK_NOT_READY && scenes == 1);
    present = VK_SUCCESS;
    assert(frame(b) == VK_SUCCESS && starts == 2);
    assert(frame(a) == VK_SUCCESS && starts == 3);
    for (int i = 0; i < 3; ++i) {
        present = VK_ERROR_OUT_OF_DATE_KHR;
        assert(frame(a) == VK_NOT_READY);
        present = VK_SUCCESS;
        assert(frame(a) == VK_SUCCESS);
    }
    host.detach(a);
    const auto c = attach();
    host.detach(a);
    assert(frame(a) == VK_ERROR_SURFACE_LOST_KHR && frame(c) == VK_SUCCESS);
    assert(host.frame(b, first, true) == VK_NOT_READY);
    assert(!scenes && !devices && host.generation() > first);
    const auto count = draws;
    assert(host.frame(c, first, true) == VK_NOT_READY && draws == count);
    assert(frame(c) == VK_SUCCESS && frame(b) == VK_SUCCESS && scenes == 2);
    host.detach(c);
    host.detach(b);
    const auto raster = host.attach(std::make_unique<int>(), true, true);
    delayed = true;
    assert(frame(raster) == VK_TIMEOUT && scenes == 1);
    delayed = false;
    assert(frame(raster) == VK_SUCCESS && samples == 1);
    host.detach(raster);
    const auto d = attach();
    assert(frame(d) == VK_SUCCESS);
    startup = VK_ERROR_OUT_OF_DATE_KHR;
    const auto e = attach();
    assert(frame(e) == VK_NOT_READY && frame(e) == VK_NOT_READY);
    assert(frame(e) == VK_ERROR_OUT_OF_DATE_KHR);
    assert(frame(d) == VK_SUCCESS && scenes == 1);
    startup = VK_SUCCESS;
    present = VK_ERROR_DEVICE_LOST;
    assert(frame(d) == VK_ERROR_DEVICE_LOST && !devices);
    host.detach(d);
    host.detach(e);
    assert(attach() == VK_ERROR_DEVICE_LOST);

    Host otherProcess;
    startup = VK_ERROR_DEVICE_LOST;
    const auto id = otherProcess.attach(std::make_unique<int>(), false);
    assert(otherProcess.frame(id, otherProcess.generation(), false) == VK_NOT_READY);
    assert(otherProcess.frame(id, otherProcess.generation(), false) == VK_ERROR_DEVICE_LOST);
}
