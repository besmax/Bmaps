/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "direct_vulkan.hpp"

#include <android/log.h>
#include <vulkan/vulkan_android.h>
#include <algorithm>
#include <cstring>

namespace mir::direct {
namespace {

template<class T, class Query>
std::vector<T> enumerate(Query query) {
    uint32_t count = 0;
    checked(query(&count, nullptr));
    if (!count) throw VK_ERROR_INITIALIZATION_FAILED;
    std::vector<T> items(count);
    checked(query(&count, items.data()));
    if (!count) throw VK_ERROR_INITIALIZATION_FAILED;
    items.resize(count);
    return items;
}

VKAPI_ATTR VkBool32 VKAPI_CALL validation(VkDebugUtilsMessageSeverityFlagBitsEXT severity,
    VkDebugUtilsMessageTypeFlagsEXT, const VkDebugUtilsMessengerCallbackDataEXT* data, void*) {
    __android_log_print(severity >= VK_DEBUG_UTILS_MESSAGE_SEVERITY_ERROR_BIT_EXT ?
        ANDROID_LOG_ERROR : ANDROID_LOG_WARN, "MirValidation", "%s", data->pMessage);
    return VK_FALSE;
}

} // namespace

void VulkanScene::createDevice(ANativeWindow* window, bool validate) {
    const char* extensions[] = {VK_KHR_SURFACE_EXTENSION_NAME, VK_KHR_ANDROID_SURFACE_EXTENSION_NAME,
                                VK_EXT_DEBUG_UTILS_EXTENSION_NAME};
    const char* layer = "VK_LAYER_KHRONOS_validation";
    VkApplicationInfo app{VK_STRUCTURE_TYPE_APPLICATION_INFO};
    app.apiVersion = VK_API_VERSION_1_1;
    VkInstanceCreateInfo info{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
    info.pApplicationInfo = &app;
    info.enabledExtensionCount = validate ? 3 : 2;
    info.ppEnabledExtensionNames = extensions;
    info.enabledLayerCount = validate ? 1 : 0;
    info.ppEnabledLayerNames = &layer;
    VkDebugUtilsMessengerCreateInfoEXT debug{VK_STRUCTURE_TYPE_DEBUG_UTILS_MESSENGER_CREATE_INFO_EXT};
    debug.messageSeverity = VK_DEBUG_UTILS_MESSAGE_SEVERITY_WARNING_BIT_EXT | VK_DEBUG_UTILS_MESSAGE_SEVERITY_ERROR_BIT_EXT;
    debug.messageType = VK_DEBUG_UTILS_MESSAGE_TYPE_GENERAL_BIT_EXT | VK_DEBUG_UTILS_MESSAGE_TYPE_VALIDATION_BIT_EXT |
                        VK_DEBUG_UTILS_MESSAGE_TYPE_PERFORMANCE_BIT_EXT;
    debug.pfnUserCallback = validation;
    if (validate) info.pNext = &debug;
    checked(vkCreateInstance(&info, nullptr, &instance));
    if (validate) {
        auto create = reinterpret_cast<PFN_vkCreateDebugUtilsMessengerEXT>(
            vkGetInstanceProcAddr(instance, "vkCreateDebugUtilsMessengerEXT"));
        if (!create) throw VK_ERROR_EXTENSION_NOT_PRESENT;
        checked(create(instance, &debug, nullptr, &messenger));
    }
    VkAndroidSurfaceCreateInfoKHR surfaceInfo{VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR};
    surfaceInfo.window = window;
    checked(vkCreateAndroidSurfaceKHR(instance, &surfaceInfo, nullptr, &surface));
    const auto devices = enumerate<VkPhysicalDevice>([&](uint32_t* n, VkPhysicalDevice* out) {
        return vkEnumeratePhysicalDevices(instance, n, out);
    });
    const char* swapchain = VK_KHR_SWAPCHAIN_EXTENSION_NAME;
    for (auto gpu : devices) {
        VkPhysicalDeviceProperties props{};
        vkGetPhysicalDeviceProperties(gpu, &props);
        if (props.apiVersion < VK_API_VERSION_1_1) continue;
        uint32_t count = 0;
        vkGetPhysicalDeviceQueueFamilyProperties(gpu, &count, nullptr);
        std::vector<VkQueueFamilyProperties> families(count);
        vkGetPhysicalDeviceQueueFamilyProperties(gpu, &count, families.data());
        for (family = 0; family < count; ++family) {
            VkBool32 supported = VK_FALSE;
            if (!(families[family].queueFlags & VK_QUEUE_GRAPHICS_BIT) ||
                vkGetPhysicalDeviceSurfaceSupportKHR(gpu, family, surface, &supported) != VK_SUCCESS || !supported)
                continue;
            const float priority = 1;
            VkDeviceQueueCreateInfo queues{VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
            queues.queueFamilyIndex = family;
            queues.queueCount = 1;
            queues.pQueuePriorities = &priority;
            VkDeviceCreateInfo logical{VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};
            logical.queueCreateInfoCount = 1;
            logical.pQueueCreateInfos = &queues;
            logical.enabledExtensionCount = 1;
            logical.ppEnabledExtensionNames = &swapchain;
            checked(vkCreateDevice(gpu, &logical, nullptr, &device));
            physical = gpu;
            vkGetDeviceQueue(device, family, 0, &queue);
            return;
        }
    }
    throw VK_ERROR_INITIALIZATION_FAILED;
}

void VulkanScene::createChain(ANativeWindow* window) {
    VkSurfaceCapabilitiesKHR caps;
    checked(vkGetPhysicalDeviceSurfaceCapabilitiesKHR(physical, surface, &caps));
    const int width = ANativeWindow_getWidth(window), height = ANativeWindow_getHeight(window);
    __android_log_print(ANDROID_LOG_INFO, "MirDirect", "surface=%dx%d current=%ux%u transform=%u supported=%u",
                        width, height, caps.currentExtent.width, caps.currentExtent.height,
                        unsigned(caps.currentTransform), caps.supportedTransforms);
    const auto target = surfaceLayout(caps, width, height);
    if (!target || !(caps.supportedUsageFlags & VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT)) throw VK_ERROR_OUT_OF_DATE_KHR;
    if (caps.currentTransform > VK_SURFACE_TRANSFORM_ROTATE_270_BIT_KHR) throw VK_ERROR_FEATURE_NOT_PRESENT;
    logicalExtent = target->extent;
    presentation = preRotate(*target, caps.currentTransform);
    extent = presentation.extent;
    if (!surfaceLayout(caps, extent.width, extent.height)) throw VK_ERROR_OUT_OF_DATE_KHR;
    auto formats = enumerate<VkSurfaceFormatKHR>([&](uint32_t* n, VkSurfaceFormatKHR* out) {
        return vkGetPhysicalDeviceSurfaceFormatsKHR(physical, surface, n, out);
    });
    if (formats.size() == 1 && formats[0].format == VK_FORMAT_UNDEFINED) formats[0].format = VK_FORMAT_R8G8B8A8_UNORM;
    auto it = std::find_if(formats.begin(), formats.end(), [](auto f) {
        return f.colorSpace == VK_COLOR_SPACE_SRGB_NONLINEAR_KHR &&
               (f.format == VK_FORMAT_R8G8B8A8_UNORM || f.format == VK_FORMAT_B8G8R8A8_UNORM);
    });
    if (it == formats.end()) throw VK_ERROR_FORMAT_NOT_SUPPORTED;
    format = it->format;
    VkSwapchainCreateInfoKHR info{VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR};
    info.surface = surface;
    info.minImageCount = caps.minImageCount + (caps.maxImageCount == 0 || caps.minImageCount < caps.maxImageCount);
    info.imageFormat = format;
    info.imageColorSpace = it->colorSpace;
    info.imageExtent = extent;
    info.imageArrayLayers = 1;
    info.imageUsage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
    info.preTransform = presentation.transform;
    info.compositeAlpha = (caps.supportedCompositeAlpha & VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR)
        ? VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR : VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR;
    if (!(caps.supportedCompositeAlpha & info.compositeAlpha)) throw VK_ERROR_INITIALIZATION_FAILED;
    info.presentMode = VK_PRESENT_MODE_FIFO_KHR;
    info.clipped = VK_TRUE;
    checked(vkCreateSwapchainKHR(device, &info, nullptr, &chain));
    auto buffers = enumerate<VkImage>([&](uint32_t* n, VkImage* out) {
        return vkGetSwapchainImagesKHR(device, chain, n, out);
    });
    images.resize(buffers.size());
    VkSemaphoreCreateInfo semaphore{VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO};
    checked(vkCreateSemaphore(device, &semaphore, nullptr, &available));
    for (size_t i = 0; i < buffers.size(); ++i) {
        images[i].view = view(buffers[i], format, 0);
        checked(vkCreateSemaphore(device, &semaphore, nullptr, &images[i].finished));
    }
    VkFenceCreateInfo sync{VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    sync.flags = VK_FENCE_CREATE_SIGNALED_BIT;
    checked(vkCreateFence(device, &sync, nullptr, &fence));
}

void VulkanScene::start(ANativeWindow* window, bool validate, bool raster) {
    dynamicRaster = raster;
    createDevice(window, validate);
    createChain(window);
    VkCommandPoolCreateInfo info{VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO};
    info.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
    info.queueFamilyIndex = family;
    checked(vkCreateCommandPool(device, &info, nullptr, &pool));
    createPipeline();
    if (dynamicRaster) initRaster();
    else upload();
    for (auto& image : images) record(image);
}

VkResult VulkanScene::wait() { return vkWaitForFences(device, 1, &fence, VK_TRUE, 50000000); }

VkResult VulkanScene::acquire(uint32_t& index) {
    return vkAcquireNextImageKHR(device, chain, 50000000, available, VK_NULL_HANDLE, &index);
}

VkResult VulkanScene::submit(uint32_t index) {
    if (dynamicRaster) record(images[index]);
    const auto result = vkResetFences(device, 1, &fence);
    if (result != VK_SUCCESS) return result;
    VkPipelineStageFlags stage = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
    VkSubmitInfo info{VK_STRUCTURE_TYPE_SUBMIT_INFO};
    info.waitSemaphoreCount = info.commandBufferCount = info.signalSemaphoreCount = 1;
    info.pWaitSemaphores = &available;
    info.pWaitDstStageMask = &stage;
    info.pCommandBuffers = &images[index].commands;
    info.pSignalSemaphores = &images[index].finished;
    return vkQueueSubmit(queue, 1, &info, fence);
}

VkResult VulkanScene::present(uint32_t index) {
    VkPresentInfoKHR info{VK_STRUCTURE_TYPE_PRESENT_INFO_KHR};
    info.waitSemaphoreCount = info.swapchainCount = 1;
    info.pWaitSemaphores = &images[index].finished;
    info.pSwapchains = &chain;
    info.pImageIndices = &index;
    return vkQueuePresentKHR(queue, &info);
}

VulkanScene::~VulkanScene() {
    if (device) {
        vkDeviceWaitIdle(device);
        vkDestroyCommandPool(device, pool, nullptr);
        vkDestroyFence(device, fence, nullptr);
        vkDestroySemaphore(device, available, nullptr);
        for (auto& image : images) {
            vkDestroySemaphore(device, image.finished, nullptr);
            vkDestroyFramebuffer(device, image.framebuffer, nullptr);
            vkDestroyImageView(device, image.view, nullptr);
        }
        vkDestroySwapchainKHR(device, chain, nullptr);
        vkDestroyDescriptorPool(device, descriptorPool, nullptr);
        vkDestroyPipeline(device, pipeline, nullptr);
        vkDestroyShaderModule(device, vert, nullptr);
        vkDestroyShaderModule(device, frag, nullptr);
        vkDestroyPipelineLayout(device, layout, nullptr);
        vkDestroyDescriptorSetLayout(device, descriptors, nullptr);
        vkDestroyRenderPass(device, pass, nullptr);
        vkDestroySampler(device, sampler, nullptr);
        if (mappedPixels) vkUnmapMemory(device, staging.memory);
        if (mappedVertices) vkUnmapMemory(device, vertices.memory);
        for (auto& tile : tiles) destroy(tile);
        for (auto v : views) vkDestroyImageView(device, v, nullptr);
        vkDestroyImage(device, texture, nullptr);
        vkFreeMemory(device, textureMemory, nullptr);
        for (auto b : {vertices, camera, staging}) {
            vkDestroyBuffer(device, b.handle, nullptr);
            vkFreeMemory(device, b.memory, nullptr);
        }
        vkDestroyDevice(device, nullptr);
    }
    if (surface) vkDestroySurfaceKHR(instance, surface, nullptr);
    if (messenger) {
        auto destroy = reinterpret_cast<PFN_vkDestroyDebugUtilsMessengerEXT>(
            vkGetInstanceProcAddr(instance, "vkDestroyDebugUtilsMessengerEXT"));
        if (destroy) destroy(instance, messenger, nullptr);
    }
    if (instance) vkDestroyInstance(instance, nullptr);
}

} // namespace mir::direct
