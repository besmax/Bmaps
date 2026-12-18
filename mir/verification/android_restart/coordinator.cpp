/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "platform.hpp"

namespace {
std::string logLines;
int fault;
uint64_t nextOwner;

int runtimeStatus() {
    switch (fault) {
        case 20: return MIR_BGFX_RESOURCES;
        case 21: return MIR_BGFX_LIMIT;
        case 22: return MIR_BGFX_STALE;
        case 23: return MIR_BGFX_BUSY;
        case 24: return MIR_BGFX_INVALID;
        default: return MIR_BGFX_OK;
    }
}

void event(const std::string& line) { logLines += line + "\n"; }
}

extern "C" JNIEXPORT jstring JNICALL
Java_bes_max_mir_sample_Faults_events(JNIEnv* env, jobject, jint nextFault) {
    auto result = env->NewStringUTF(logLines.c_str());
    logLines.clear();
    fault = nextFault;
    return result;
}

namespace mir::android {
const char* probeVulkan(ANativeWindow*, int, int) {
    event("probe");
    return fault == 1 ? "unavailable" : nullptr;
}
}

extern "C" int mir_bgfx_arm(const char* path, const char* token) {
    event(std::string("arm ") + path + " " + token);
    return fault == 2 ? MIR_BGFX_INVALID : 0;
}

int mir_bgfx_start(int backend, void*, int, int, uint64_t* owner) {
    event(backend == MIR_BGFX_VULKAN ? "vk" : "gl");
    if (fault == 3) return MIR_BGFX_INIT;
    if (fault == 4) return MIR_BGFX_BUSY;
    *owner = ++nextOwner;
    return 0;
}

int mir_bgfx_stop(uint64_t) {
    event("stop");
    return fault == 5 ? MIR_BGFX_BUSY : 0;
}

int mir_bgfx_add(uint64_t, void*, int, int, uint64_t* generation) {
    event("add");
    if (fault == 6 || fault == 7) {
        if (fault == 6) fault = 0;
        return MIR_BGFX_RESOURCES;
    }
    *generation = ++nextOwner;
    return 0;
}

int mir_bgfx_frame(uint64_t, const mir_bgfx_plan*, size_t count) {
    event(count == 1 ? "one" : "two");
    if (const int code = runtimeStatus()) return code;
    return 0;
}

int mir_bgfx_resize(uint64_t, uint64_t, int, int, uint64_t* generation) {
    if (const int code = runtimeStatus()) return code;
    *generation = ++nextOwner;
    return 0;
}

int mir_bgfx_remove(uint64_t, uint64_t) { return 0; }
