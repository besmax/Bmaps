/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "direct_vulkan.hpp"
#include "direct_slots.hpp"

#include <cstring>

namespace mir::direct {

void VulkanScene::allocate(VkDeviceMemory& memory, VkMemoryRequirements requirements, VkMemoryPropertyFlags flags) {
    VkPhysicalDeviceMemoryProperties types;
    vkGetPhysicalDeviceMemoryProperties(physical, &types);
    for (uint32_t i = 0; i < types.memoryTypeCount; ++i) {
        if (!(requirements.memoryTypeBits & (1u << i)) || (types.memoryTypes[i].propertyFlags & flags) != flags)
            continue;
        VkMemoryAllocateInfo info{VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO};
        info.allocationSize = requirements.size;
        info.memoryTypeIndex = i;
        checked(vkAllocateMemory(device, &info, nullptr, &memory));
        return;
    }
    throw VK_ERROR_FEATURE_NOT_PRESENT;
}

void VulkanScene::createBuffer(Buffer& buffer, VkBufferUsageFlags usage, const void* data, VkDeviceSize size) {
    VkBufferCreateInfo info{VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO};
    info.size = size;
    info.usage = usage;
    checked(vkCreateBuffer(device, &info, nullptr, &buffer.handle));
    VkMemoryRequirements requirements;
    vkGetBufferMemoryRequirements(device, buffer.handle, &requirements);
    allocate(buffer.memory, requirements, VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
    checked(vkBindBufferMemory(device, buffer.handle, buffer.memory, 0));
    if (!data) return;
    void* mapped;
    checked(vkMapMemory(device, buffer.memory, 0, size, 0, &mapped));
    std::memcpy(mapped, data, size);
    vkUnmapMemory(device, buffer.memory);
}

VkImageView VulkanScene::view(VkImage image, VkFormat imageFormat, uint32_t layer) {
    VkImageViewCreateInfo info{VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO};
    info.image = image;
    info.viewType = VK_IMAGE_VIEW_TYPE_2D;
    info.format = imageFormat;
    info.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, layer, 1};
    VkImageView result;
    checked(vkCreateImageView(device, &info, nullptr, &result));
    return result;
}

void VulkanScene::upload() {
    const float identity[] = {1,0,0,0, 0,1,0,0, 0,0,1,0, 0,0,0,1};
    auto mesh = referenceScene(logicalExtent.width, logicalExtent.height);
    for (auto& vertex : mesh) {
        const auto [x, y] = presentation.point(vertex.x, vertex.y);
        vertex.x = x;
        vertex.y = y;
    }
    const auto pixels = referenceTextures();
    createBuffer(vertices, VK_BUFFER_USAGE_VERTEX_BUFFER_BIT, mesh.data(), sizeof(mesh));
    createBuffer(camera, VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT, identity, sizeof(identity));
    createBuffer(staging, VK_BUFFER_USAGE_TRANSFER_SRC_BIT, pixels.data(), sizeof(pixels));

    VkImageCreateInfo image{VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO};
    image.imageType = VK_IMAGE_TYPE_2D;
    image.format = VK_FORMAT_R8G8B8A8_UNORM;
    image.extent = {reference::textureEdge, reference::textureEdge, 1};
    image.mipLevels = 1;
    image.arrayLayers = std::size(views);
    image.samples = VK_SAMPLE_COUNT_1_BIT;
    image.usage = VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT;
    checked(vkCreateImage(device, &image, nullptr, &texture));
    VkMemoryRequirements requirements;
    vkGetImageMemoryRequirements(device, texture, &requirements);
    allocate(textureMemory, requirements, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
    checked(vkBindImageMemory(device, texture, textureMemory, 0));

    auto cmd = commandBuffer();
    VkCommandBufferBeginInfo begin{VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
    begin.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    checked(vkBeginCommandBuffer(cmd, &begin));
    VkImageMemoryBarrier barrier{VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER};
    barrier.srcQueueFamilyIndex = barrier.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    barrier.image = texture;
    barrier.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, image.arrayLayers};
    barrier.newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
    barrier.dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                         0, 0, nullptr, 0, nullptr, 1, &barrier);
    VkBufferImageCopy copy{};
    copy.imageSubresource = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 0, image.arrayLayers};
    copy.imageExtent = image.extent;
    vkCmdCopyBufferToImage(cmd, staging.handle, texture, barrier.newLayout, 1, &copy);
    barrier.oldLayout = barrier.newLayout;
    barrier.newLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
    barrier.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
    barrier.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
    vkCmdPipelineBarrier(cmd, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
                         0, 0, nullptr, 0, nullptr, 1, &barrier);
    checked(vkEndCommandBuffer(cmd));
    VkSubmitInfo submit{VK_STRUCTURE_TYPE_SUBMIT_INFO};
    submit.commandBufferCount = 1;
    submit.pCommandBuffers = &cmd;
    checked(vkQueueSubmit(queue, 1, &submit, VK_NULL_HANDLE));
    checked(vkQueueWaitIdle(queue));

    createDescriptors(std::size(views));
    for (uint32_t i = 0; i < std::size(views); ++i) {
        views[i] = view(texture, image.format, i);
        bindTexture(i, views[i]);
    }
}

void VulkanScene::createDescriptors(uint32_t count) {
    VkSamplerCreateInfo filtering{VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO};
    if (dynamicRaster) {
        filtering.minFilter = filtering.magFilter = VK_FILTER_LINEAR;
        filtering.addressModeU = filtering.addressModeV = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    }
    checked(vkCreateSampler(device, &filtering, nullptr, &sampler));
    VkDescriptorPoolSize sizes[] = {{VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, count},
                                    {VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, count}};
    VkDescriptorPoolCreateInfo poolInfo{VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO};
    poolInfo.maxSets = count;
    poolInfo.poolSizeCount = 2;
    poolInfo.pPoolSizes = sizes;
    checked(vkCreateDescriptorPool(device, &poolInfo, nullptr, &descriptorPool));
    std::vector<VkDescriptorSetLayout> layouts(count, descriptors);
    VkDescriptorSetAllocateInfo alloc{VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO};
    alloc.descriptorPool = descriptorPool;
    alloc.descriptorSetCount = count;
    alloc.pSetLayouts = layouts.data();
    checked(vkAllocateDescriptorSets(device, &alloc, sets));
}

void VulkanScene::bindTexture(uint32_t i, VkImageView image) {
    VkDescriptorBufferInfo uniform{camera.handle, 0, 16 * sizeof(float)};
    VkDescriptorImageInfo sampled{sampler, image, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL};
    VkWriteDescriptorSet writes[2]{};
    for (auto& write : writes) {
        write.sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
        write.dstSet = sets[i];
        write.descriptorCount = 1;
    }
    writes[0].dstBinding = CameraSlot;
    writes[0].descriptorType = VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER;
    writes[0].pBufferInfo = &uniform;
    writes[1].dstBinding = s_texSlot;
    writes[1].descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    writes[1].pImageInfo = &sampled;
    vkUpdateDescriptorSets(device, 2, writes, 0, nullptr);
}

} // namespace mir::direct
