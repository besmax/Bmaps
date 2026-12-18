/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../../../src/platform/android/android_surface_requirements.hpp"

#include <cassert>

using namespace mir::android;

int main() {
    VkSurfaceFormatKHR rgba{VK_FORMAT_R8G8B8A8_UNORM, VK_COLOR_SPACE_SRGB_NONLINEAR_KHR};
    VkSurfaceFormatKHR legacyChoice{VK_FORMAT_UNDEFINED, VK_COLOR_SPACE_SRGB_NONLINEAR_KHR};
    VkSurfaceFormatKHR other{VK_FORMAT_D32_SFLOAT, VK_COLOR_SPACE_SRGB_NONLINEAR_KHR};
    assert(colorFormat(&rgba, 1));
    assert(colorFormat(&legacyChoice, 1));
    assert(!colorFormat(&other, 1));
    assert(!colorFormat(nullptr, 0));
    VkSurfaceCapabilitiesKHR caps{};
    caps.currentExtent = {UINT32_MAX, UINT32_MAX};
    caps.minImageExtent = {16, 16};
    caps.maxImageExtent = {2048, 2048};
    caps.supportedUsageFlags = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
    assert(usableSurface(caps, 320, 480));
    assert(!usableSurface(caps, 8, 480));
    assert(!usableSurface(caps, 320, 4096));
    caps.currentExtent = {320, 480};
    assert(usableSurface(caps, 320, 480));
    caps.currentExtent = {0, 0};
    assert(!usableSurface(caps, 320, 480));
    caps.currentExtent = {320, 480};
    caps.supportedUsageFlags = VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
    assert(!usableSurface(caps, 320, 480));
}
