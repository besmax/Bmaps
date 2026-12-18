/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../../../src/graphics/direct/direct_raster.hpp"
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

    RasterBatch batch;
    TileSizes sizes{};
    sizes[4] = {512, 256};
    sizes[5] = {7, 9};
    mir_raster_quad tile{4,{0,0,960,0,960,1500,0,1500},{0,0,1,0,1,1,0,1},128};
    mir_raster_quad layers[]{tile,tile,tile,tile};
    layers[2].slot = 5;
    const mir_bgfx_clip clip{10,20,400,300};
    assert(batch.prepare(layers,4,16,clip,portrait->extent,reverse,sizes)==MIR_BGFX_OK);
    assert(batch.draws.size()==3 && batch.draws[0].count==12 && batch.draws[1].slot==5);
    assert(batch.draws[2].first==18 && batch.mesh.size()==24);
    assert(batch.mesh[0].x==-1 && batch.mesh[0].y==1 && batch.mesh[0].color[0]==128);
    assert(batch.mesh[2].x==0 && batch.mesh[2].y==0 && batch.mesh[2].u==1);
    assert(batch.mesh[0].radiusScale[1]==-1 && batch.mesh[0].bounds[0]==.5f/512);
    assert(batch.mesh[12].radiusScale[1]==0);
    assert(batch.clip.offset.x==20 && batch.clip.offset.y==1510 && batch.clip.extent.width==300);
    assert(batch.prepare(layers,4,32,clip,portrait->extent,reverse,sizes)==MIR_BGFX_INVALID);
    assert(batch.prepare(nullptr,0,0,clip,portrait->extent,rotated,sizes)==MIR_BGFX_OK);
    assert(batch.draws.empty() && batch.clip.offset.x==2680 && batch.clip.offset.y==10);
    assert(batch.prepare(nullptr,0,0,{0,0,1921,1},portrait->extent,half,sizes)==MIR_BGFX_INVALID);
    tile.slot = 3;
    assert(batch.prepare(&tile,1,0,clip,portrait->extent,half,sizes)==MIR_BGFX_RESOURCES);
    tile.slot = 64;
    assert(batch.prepare(&tile,1,0,clip,portrait->extent,half,sizes)==MIR_BGFX_INVALID);
    tile.slot = 4;
    tile.xy[2] = NAN;
    assert(batch.prepare(&tile,1,0,clip,portrait->extent,half,sizes)==MIR_BGFX_INVALID);
}
