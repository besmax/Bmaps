/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "direct_raster.hpp"
#include "direct_device.hpp"
#include <android/native_window.h>
#include <vector>

namespace mir::direct {

inline void checked(VkResult result) {
    if (result != VK_SUCCESS) throw result;
}

struct Buffer {
    VkBuffer handle{};
    VkDeviceMemory memory{};
};

class VulkanScene {
public:
    VulkanScene() = default;
    VulkanScene(const VulkanScene&) = delete;
    VulkanScene& operator=(const VulkanScene&) = delete;
    ~VulkanScene();
    void start(ANativeWindow* window, bool validate, bool dynamicRaster = false);
    void start(ANativeWindow* window, VulkanDevice& shared, bool validate, bool raster);
    VkResult sampleRaster();
    void flushUploads();
    int upload(uint32_t slot, uint16_t width, uint16_t height, const uint8_t* pixels);
    int frame(const mir_raster_quad* quads, size_t count, uint64_t atlas, mir_bgfx_clip clip);
    VkResult wait();
    VkResult acquire(uint32_t& index);
    VkResult submit(uint32_t index);
    VkResult present(uint32_t index);

private:
    struct Image {
        VkImageView view{};
        VkFramebuffer framebuffer{};
        VkSemaphore finished{};
        VkCommandBuffer commands{};
    };

    VkInstance instance{};
    VulkanDevice owned;
    VkSurfaceKHR surface{};
    VkPhysicalDevice physical{};
    uint32_t family{};
    VkDevice device{};
    VkQueue queue{};
    VkSwapchainKHR chain{};
    VkExtent2D extent{}, logicalExtent{};
    SurfaceLayout presentation{};
    VkFormat format{};
    VkCommandPool pool{};
    VkRenderPass pass{};
    VkPipelineLayout layout{};
    VkPipeline pipeline{};
    VkShaderModule vert{}, frag{};
    VkDescriptorSetLayout descriptors{};
    VkDescriptorPool descriptorPool{};
    VkDescriptorSet sets[64]{};
    struct Tile {
        VkImage image{};
        VkDeviceMemory memory{};
        VkImageView view{};
        VkDeviceSize offset{};
        bool dirty{};
    };
    bool dynamicRaster{};
    RasterBatch batch;
    TileSizes sizes{};
    Tile tiles[64]{};
    uint8_t* mappedPixels{};
    void* mappedVertices{};
    size_t pendingBytes{}, updates{}, residentBytes{};
    void destroy(Tile& tile);
    void transfer(VkCommandBuffer cmd);
    void bindTexture(uint32_t i, VkImageView image);
    void createDescriptors(uint32_t count);
    void initRaster();
    Buffer vertices{}, camera{}, staging{};
    VkImage texture{};
    VkDeviceMemory textureMemory{};
    VkImageView views[3]{};
    VkSampler sampler{};
    VkFence fence{}, acquisition{};
    bool acquiredImage{};
    VkSemaphore available{};
    std::vector<Image> images;

    void bindDevice(ANativeWindow* window, VulkanDevice& shared, bool validate);
    void createChain(ANativeWindow* window);
    void createPipeline();
    void upload();
    void record(Image& image);
    void createBuffer(Buffer& buffer, VkBufferUsageFlags usage, const void* data, VkDeviceSize size);
    void allocate(VkDeviceMemory& memory, VkMemoryRequirements requirements, VkMemoryPropertyFlags flags);
    VkImageView view(VkImage image, VkFormat imageFormat, uint32_t layer);
    VkCommandBuffer commandBuffer();
};

} // namespace mir::direct
