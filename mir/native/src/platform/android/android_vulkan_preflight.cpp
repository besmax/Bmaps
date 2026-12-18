/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "android_vulkan_preflight.hpp"
#include "android_surface_requirements.hpp"

#include <vulkan/vulkan_android.h>
#include <algorithm>
#include <cstring>
#include <vector>

namespace mir::android {
namespace {

template<class T, class Query>
bool enumerate(std::vector<T>& values, Query query) {
    uint32_t count = 0;
    if (query(&count, nullptr) != VK_SUCCESS || count == 0) return false;
    values.resize(count);
    if (query(&count, values.data()) != VK_SUCCESS) return false;
    values.resize(count);
    return count != 0;
}

const char* checkDevice(VkPhysicalDevice device, VkSurfaceKHR surface, int width, int height) {
    VkPhysicalDeviceProperties properties;
    vkGetPhysicalDeviceProperties(device, &properties);
    if (properties.apiVersion < VK_API_VERSION_1_1) return "Vulkan 1.1 device required";

    std::vector<VkExtensionProperties> extensions;
    if (!enumerate(extensions, [&](uint32_t* n, VkExtensionProperties* out) {
            return vkEnumerateDeviceExtensionProperties(device, nullptr, n, out);
        }) || std::none_of(extensions.begin(), extensions.end(), [](const auto& extension) {
            return std::strcmp(extension.extensionName, VK_KHR_SWAPCHAIN_EXTENSION_NAME) == 0;
        })) return "missing swapchain extension";

    uint32_t count = 0;
    vkGetPhysicalDeviceQueueFamilyProperties(device, &count, nullptr);
    std::vector<VkQueueFamilyProperties> queues(count);
    vkGetPhysicalDeviceQueueFamilyProperties(device, &count, queues.data());
    bool present = false;
    for (uint32_t i = 0; i < count; ++i) {
        VkBool32 supported = VK_FALSE;
        if (queues[i].queueCount && (queues[i].queueFlags & VK_QUEUE_GRAPHICS_BIT) &&
            vkGetPhysicalDeviceSurfaceSupportKHR(device, i, surface, &supported) == VK_SUCCESS && supported) {
            present = true;
            break;
        }
    }
    if (!present) return "no graphics queue can present to this surface";

    VkSurfaceCapabilitiesKHR caps;
    if (vkGetPhysicalDeviceSurfaceCapabilitiesKHR(device, surface, &caps) != VK_SUCCESS ||
        !usableSurface(caps, width, height)) return "unusable surface extent or usage";
    std::vector<VkSurfaceFormatKHR> formats;
    if (!enumerate(formats, [&](uint32_t* n, VkSurfaceFormatKHR* out) {
            return vkGetPhysicalDeviceSurfaceFormatsKHR(device, surface, n, out);
        }) || !colorFormat(formats.data(), formats.size())) return "no compatible surface color format";

    VkFormatProperties texture;
    vkGetPhysicalDeviceFormatProperties(device, VK_FORMAT_R8G8B8A8_UNORM, &texture);
    if (!(texture.optimalTilingFeatures & VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT))
        return "RGBA8 texture sampling unsupported";
    uint32_t modes = 0;
    if (vkGetPhysicalDeviceSurfacePresentModesKHR(device, surface, &modes, nullptr) != VK_SUCCESS ||
        modes == 0) return "no presentation modes";
    return nullptr;
}

struct Probe {
    VkInstance instance = VK_NULL_HANDLE;
    VkSurfaceKHR surface = VK_NULL_HANDLE;

    ~Probe() {
        if (surface) vkDestroySurfaceKHR(instance, surface, nullptr);
        if (instance) vkDestroyInstance(instance, nullptr);
    }
};

} // namespace

const char* probeVulkan(ANativeWindow* window, int width, int height) {
    Probe probe;
    const char* extensions[] = {VK_KHR_SURFACE_EXTENSION_NAME, VK_KHR_ANDROID_SURFACE_EXTENSION_NAME};
    VkApplicationInfo app{};
    app.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    app.apiVersion = VK_API_VERSION_1_1;
    VkInstanceCreateInfo info{};
    info.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    info.pApplicationInfo = &app;
    info.enabledExtensionCount = 2;
    info.ppEnabledExtensionNames = extensions;
    if (vkCreateInstance(&info, nullptr, &probe.instance) != VK_SUCCESS)
        return "Vulkan 1.1 instance or Android surface extensions unavailable";

    VkAndroidSurfaceCreateInfoKHR surfaceInfo{};
    surfaceInfo.sType = VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR;
    surfaceInfo.window = window;
    if (vkCreateAndroidSurfaceKHR(probe.instance, &surfaceInfo, nullptr, &probe.surface) != VK_SUCCESS)
        return "Android Vulkan surface creation failed";

    std::vector<VkPhysicalDevice> devices;
    if (!enumerate(devices, [&](uint32_t* n, VkPhysicalDevice* out) {
            return vkEnumeratePhysicalDevices(probe.instance, n, out);
        })) return "no Vulkan device";
    const char* reason = nullptr;
    for (auto device : devices) {
        reason = checkDevice(device, probe.surface, width, height);
        if (!reason) break;
    }
    return reason;
}

} // namespace mir::android
