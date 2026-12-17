/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "direct_vulkan_frame.hpp"
#include <cassert>
#include <string>

using namespace mir::direct;

struct Fake {
    std::string calls;
    VkResult acquisition = VK_SUCCESS, submission = VK_SUCCESS, presentation = VK_SUCCESS;
    VkResult wait() { calls += 'w'; return VK_SUCCESS; }
    VkResult acquire(uint32_t& index) { calls += 'a'; index = 2; return acquisition; }
    VkResult submit(uint32_t index) { assert(index == 2); calls += 's'; return submission; }
    VkResult present(uint32_t index) { assert(index == 2); calls += 'p'; return presentation; }
};

int main() {
    VkSurfaceCapabilitiesKHR caps{};
    caps.currentExtent = {3000, 1920};
    caps.minImageExtent = {1, 1};
    caps.maxImageExtent = {4096, 4096};
    caps.currentTransform = VK_SURFACE_TRANSFORM_ROTATE_90_BIT_KHR;
    caps.supportedTransforms = caps.currentTransform | VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR;
    auto portrait = surfaceLayout(caps, 1920, 3000);
    assert(portrait && portrait->extent.width == 1920 && portrait->extent.height == 3000);
    assert(portrait->transform == VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR);
    assert(!surfaceLayout(caps, 0, 0));
    assert(!surfaceLayout(caps, 5000, 3000));
    const auto rotated = preRotate(*portrait, caps.currentTransform);
    assert(rotated.extent.width == 3000 && rotated.extent.height == 1920);
    assert(rotated.transform == VK_SURFACE_TRANSFORM_ROTATE_90_BIT_KHR);
    const auto topLeft = rotated.point(-1, -1);
    assert(topLeft.first == 1 && topLeft.second == -1);
    auto reverse = preRotate(*portrait, VK_SURFACE_TRANSFORM_ROTATE_270_BIT_KHR);
    assert(reverse.point(-1, -1).first == -1 && reverse.point(-1, -1).second == 1);
    auto half = preRotate(*portrait, VK_SURFACE_TRANSFORM_ROTATE_180_BIT_KHR);
    assert(half.extent.width == 1920 && half.point(-1, -1).first == 1);
    Fake gpu;
    assert(drawFrame(gpu) == VK_SUCCESS && gpu.calls == "wasp");
    gpu = {};
    gpu.acquisition = VK_ERROR_OUT_OF_DATE_KHR;
    assert(drawFrame(gpu) == VK_ERROR_OUT_OF_DATE_KHR && gpu.calls == "wa");
    gpu = {};
    gpu.acquisition = VK_SUBOPTIMAL_KHR;
    assert(drawFrame(gpu) == VK_SUBOPTIMAL_KHR && gpu.calls == "wasp");
    gpu = {};
    gpu.submission = VK_ERROR_DEVICE_LOST;
    assert(drawFrame(gpu) == VK_ERROR_DEVICE_LOST && gpu.calls == "was");
    gpu = {};
    gpu.presentation = VK_ERROR_SURFACE_LOST_KHR;
    assert(drawFrame(gpu) == VK_ERROR_SURFACE_LOST_KHR);
    const auto scene = referenceScene(1000, 600);
    assert(scene[0].x == -1 && scene[0].y == -1);
    assert(scene[2].x == 1 && scene[2].y == 1);
    assert(scene[0].u == -500.f/64 && scene[0].v == -300.f/64);
    assert(scene[6].color[3] == 128 && scene[12].color[1] == 255);
    assert(scene[12].x < 0 && scene[14].x > 0);
    assert(scene[12].y < 0 && scene[14].y > 0);
    const auto pixels = referenceTextures();
    assert(pixels[0].r == 125 && pixels[2*64+2].r == 39);
    assert(pixels[4096].a == 255 && pixels[8192].a == 0 && pixels[8192+2080].a == 255);
}
