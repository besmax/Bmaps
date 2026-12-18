/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "direct_vulkan.hpp"
#include <cstring>

namespace mir::direct {
namespace {
constexpr size_t uploadBudget = 8 << 20;
constexpr size_t textureBudget = 128 << 20;
constexpr size_t vertexBytes = RasterBatch::capacity * 6 * sizeof(Vertex);
}

void VulkanScene::initRaster() {
    const float identity[] = {1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1};
    createBuffer(camera, VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT, identity, sizeof(identity));
    createBuffer(vertices, VK_BUFFER_USAGE_VERTEX_BUFFER_BIT, nullptr, vertexBytes);
    createBuffer(staging, VK_BUFFER_USAGE_TRANSFER_SRC_BIT, nullptr, uploadBudget);
    void* data{};
    checked(vkMapMemory(device, staging.memory, 0, uploadBudget, 0, &data));
    mappedPixels = static_cast<uint8_t*>(data);
    checked(vkMapMemory(device, vertices.memory, 0, vertexBytes, 0, &mappedVertices));
    createDescriptors(std::size(sets));
}

void VulkanScene::destroy(Tile& tile) {
    vkDestroyImageView(device, tile.view, nullptr);
    vkDestroyImage(device, tile.image, nullptr);
    vkFreeMemory(device, tile.memory, nullptr);
    tile = {};
}

int VulkanScene::upload(uint32_t slot, uint16_t width, uint16_t height, const uint8_t* pixels) {
    if (!dynamicRaster || slot >= sizes.size() || !width || !height || !pixels) return MIR_BGFX_INVALID;
    const uint64_t bytes = uint64_t(width) * height * 4;
    if (bytes > uploadBudget) return MIR_BGFX_LIMIT;
    if (updates >= 256 || bytes > uploadBudget - pendingBytes) flushUploads();
    if (!updates) checked(wait());
    auto& tile = tiles[slot];
    auto& size = sizes[slot];
    if (size.width != width || size.height != height) {
        if (bytes > textureBudget - residentBytes) return MIR_BGFX_LIMIT;
        VkImageCreateInfo image{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
        image.imageType = VK_IMAGE_TYPE_2D;
        image.format = VK_FORMAT_R8G8B8A8_UNORM;
        image.extent = {width, height, 1};
        image.mipLevels = image.arrayLayers = 1;
        image.samples = VK_SAMPLE_COUNT_1_BIT;
        image.usage = VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
        VkPhysicalDeviceProperties props;
        vkGetPhysicalDeviceProperties(physical, &props);
        if (std::max(width, height) > props.limits.maxImageDimension2D) return MIR_BGFX_LIMIT;
        residentBytes -= size.width * size.height * 4;
        destroy(tile);
        size = {};
        checked(vkCreateImage(device, &image, nullptr, &tile.image));
        VkMemoryRequirements requirements;
        vkGetImageMemoryRequirements(device, tile.image, &requirements);
        allocate(tile.memory, requirements, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        checked(vkBindImageMemory(device, tile.image, tile.memory, 0));
        tile.view = view(tile.image, image.format, 0);
        bindTexture(slot, tile.view);
        size = {width, height};
        residentBytes += bytes;
    }
    std::memcpy(mappedPixels + pendingBytes, pixels, bytes);
    tile.offset = pendingBytes;
    tile.dirty = true;
    pendingBytes += bytes;
    ++updates;
    return MIR_BGFX_OK;
}

void VulkanScene::transfer(VkCommandBuffer cmd) {
    for (size_t i = 0; i < sizes.size(); ++i) {
        const auto& tile = tiles[i];
        if (!tile.dirty) continue;
        // The previous fence has completed and each update replaces the full image.
        VkImageMemoryBarrier barrier{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
        barrier.srcQueueFamilyIndex = barrier.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
        barrier.image = tile.image;
        barrier.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        barrier.newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
        barrier.dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
        vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                             0, 0, nullptr, 0, nullptr, 1, &barrier);
        VkBufferImageCopy copy{};
        copy.bufferOffset = tile.offset;
        copy.imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, 1};
        copy.imageExtent = {sizes[i].width, sizes[i].height, 1};
        vkCmdCopyBufferToImage(cmd, staging.handle, tile.image, barrier.newLayout, 1, &copy);
        barrier.oldLayout = barrier.newLayout;
        barrier.newLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
        barrier.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
        barrier.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
        vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
                             0, 0, nullptr, 0, nullptr, 1, &barrier);
    }
}

// Resize replay can span several staging buffers. Never present an incomplete scene.
void VulkanScene::flushUploads() {
    if (!updates) return;
    auto cmd = commandBuffer();
    VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    checked(vkBeginCommandBuffer(cmd, &begin));
    transfer(cmd);
    checked(vkEndCommandBuffer(cmd));
    VkSubmitInfo info{VK_STRUCTURE_TYPE_SUBMIT_INFO};
    info.commandBufferCount = 1;
    info.pCommandBuffers = &cmd;
    checked(vkResetFences(device, 1, &fence));
    checked(vkQueueSubmit(queue, 1, &info, fence));
    // A transfer is now in flight. Its staging bytes cannot be reused on timeout.
    if (auto result = wait(); result != VK_SUCCESS)
        throw result == VK_TIMEOUT ? VK_ERROR_INITIALIZATION_FAILED : result;
    vkFreeCommandBuffers(device, pool, 1, &cmd);
    for (auto& tile : tiles) tile.dirty = false;
    pendingBytes = updates = 0;
}

int VulkanScene::frame(const mir_raster_quad* quads, size_t count, uint64_t atlas, mir_bgfx_clip clip) {
    if (!dynamicRaster) return MIR_BGFX_INVALID;
    if (int status = batch.prepare(quads, count, atlas, clip, logicalExtent, presentation, sizes)) return status;
    if (!updates) checked(wait());
    if (count) std::memcpy(mappedVertices, batch.mesh.data(), batch.mesh.size() * sizeof(Vertex));
    uint32_t index{};
    const auto acquired = acquire(index);
    if (acquired != VK_SUBOPTIMAL_KHR) checked(acquired);
    checked(submit(index));
    const auto shown = present(index);
    checked(shown);
    checked(acquired);
    for (auto& tile : tiles) tile.dirty = false;
    pendingBytes = updates = 0;
    return MIR_BGFX_OK;
}

} // namespace mir::direct
