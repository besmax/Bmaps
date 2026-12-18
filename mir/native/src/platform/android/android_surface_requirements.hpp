/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <vulkan/vulkan.h>

namespace mir::android {

inline bool colorFormat(const VkSurfaceFormatKHR* formats, uint32_t count) {
    if (count == 1 && formats[0].format == VK_FORMAT_UNDEFINED) return true;
    for (uint32_t i = 0; i < count; ++i) {
        switch (formats[i].format) {
            case VK_FORMAT_R8G8B8A8_UNORM:
            case VK_FORMAT_B8G8R8A8_UNORM:
            case VK_FORMAT_R8G8B8A8_SRGB:
            case VK_FORMAT_B8G8R8A8_SRGB:
                return true;
            default:
                break;
        }
    }
    return false;
}

inline bool usableSurface(const VkSurfaceCapabilitiesKHR& caps, uint32_t width, uint32_t height) {
    if (!(caps.supportedUsageFlags & VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT)) return false;
    if (caps.currentExtent.width != UINT32_MAX) {
        return caps.currentExtent.width == width && caps.currentExtent.height == height;
    }
    return width >= caps.minImageExtent.width && width <= caps.maxImageExtent.width &&
           height >= caps.minImageExtent.height && height <= caps.maxImageExtent.height;
}

} // namespace mir::android
