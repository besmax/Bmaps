/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "direct_device.hpp"
#include "direct_vulkan.hpp"

#include <android/log.h>
#include <vulkan/vulkan_android.h>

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

void VulkanDevice::initialize(bool validate) {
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
}

void VulkanDevice::select(VkSurfaceKHR surface) {
    if (device) {
        VkBool32 supported = VK_FALSE;
        checked(vkGetPhysicalDeviceSurfaceSupportKHR(physical, family, surface, &supported));
        if (!supported) throw VK_ERROR_INITIALIZATION_FAILED;
        return;
    }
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

void VulkanScene::bindDevice(ANativeWindow* window, VulkanDevice& shared, bool validate) {
    if (!shared.instance) shared.initialize(validate);
    if (validate != (shared.messenger != VK_NULL_HANDLE)) throw VK_ERROR_INITIALIZATION_FAILED;
    instance = shared.instance;
    VkAndroidSurfaceCreateInfoKHR surfaceInfo{VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR};
    surfaceInfo.window = window;
    checked(vkCreateAndroidSurfaceKHR(instance, &surfaceInfo, nullptr, &surface));
    shared.select(surface);
    physical = shared.physical;
    family = shared.family;
    device = shared.device;
    queue = shared.queue;
}

VulkanDevice::~VulkanDevice() {
    if (device) vkDestroyDevice(device, nullptr);
    if (messenger) {
        auto destroy = reinterpret_cast<PFN_vkDestroyDebugUtilsMessengerEXT>(
            vkGetInstanceProcAddr(instance, "vkDestroyDebugUtilsMessengerEXT"));
        if (destroy) destroy(instance, messenger, nullptr);
    }
    if (instance) vkDestroyInstance(instance, nullptr);
}

} // namespace mir::direct
