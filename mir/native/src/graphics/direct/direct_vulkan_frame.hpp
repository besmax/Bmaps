/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "../reference_pixels.hpp"
#include <vulkan/vulkan.h>

namespace mir::direct {

struct SurfaceLayout {
    VkExtent2D extent;
    VkSurfaceTransformFlagBitsKHR transform;

    std::pair<float, float> point(float x, float y) const {
        switch (transform) {
            case VK_SURFACE_TRANSFORM_ROTATE_90_BIT_KHR: return {-y, x};
            case VK_SURFACE_TRANSFORM_ROTATE_180_BIT_KHR: return {-x, -y};
            case VK_SURFACE_TRANSFORM_ROTATE_270_BIT_KHR: return {y, -x};
            default: return {x, y};
        }
    }
};

inline SurfaceLayout preRotate(SurfaceLayout logical, VkSurfaceTransformFlagBitsKHR transform) {
    if (transform == VK_SURFACE_TRANSFORM_ROTATE_90_BIT_KHR || transform == VK_SURFACE_TRANSFORM_ROTATE_270_BIT_KHR)
        std::swap(logical.extent.width, logical.extent.height);
    logical.transform = transform;
    return logical;
}

inline std::optional<SurfaceLayout> surfaceLayout(const VkSurfaceCapabilitiesKHR& caps, int width, int height) {
    if (width <= 0 || height <= 0)
        return std::nullopt;
    const VkExtent2D size{uint32_t(width), uint32_t(height)};
    if (size.width < caps.minImageExtent.width || size.width > caps.maxImageExtent.width ||
        size.height < caps.minImageExtent.height || size.height > caps.maxImageExtent.height)
        return std::nullopt;
    return SurfaceLayout{size, VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR};
}

// One submission in flight. A suboptimal acquisition still owns an image and a semaphore.
template<class Driver>
VkResult drawFrame(Driver& driver) {
    if (auto result = driver.wait(); result != VK_SUCCESS) return result;
    uint32_t index = 0;
    const auto acquired = driver.acquire(index);
    if (acquired != VK_SUCCESS && acquired != VK_SUBOPTIMAL_KHR) return acquired;
    if (auto result = driver.submit(index); result != VK_SUCCESS) return result;
    const auto result = driver.present(index);
    return result == VK_SUCCESS ? acquired : result;
}

struct Vertex {
    float x, y, z, u, v;
    uint8_t color[4];
    float localBox[4]{}, radiusScale[2]{}, bounds[4]{};
};

inline auto referenceScene(int width, int height) {
    mir_bgfx_plan scene{};
    scene.camera.pixels_per_unit = 1;
    scene.grid_rgb = 0xffffff;
    scene.marker_x = width * .5f;
    scene.marker_y = height * .5f;
    scene.marker_radius = 12;
    const auto frame = reference::plan(scene, width, height);
    std::array<Vertex, 18> vertices{};
    size_t cursor = 0;
    for (const auto& draw : frame.draws) {
        for (int i : {0, 1, 2, 0, 2, 3}) {
            float x = i == 0 || i == 3 ? draw.left : draw.right;
            float y = i < 2 ? draw.top : draw.bottom;
            vertices[cursor++] = {x * 2 / width - 1, y * 2 / height - 1, 0,
                                  draw.uv[i].u, draw.uv[i].v, {draw.r, draw.g, draw.b, draw.a}};
        }
    }
    return vertices;
}

inline auto referenceTextures() {
    using namespace reference;
    constexpr int area = textureEdge * textureEdge;
    std::array<Pixel, area * 3> pixels{};
    int offset = 0;
    for (auto texture : {Texture::Grid, Texture::White, Texture::Disc}) {
        fillTexture(texture, pixels.data() + offset, textureEdge);
        offset += area;
    }
    return pixels;
}

} // namespace mir::direct
