/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "../../../src/platform/android/android_backend.hpp"

#include <cassert>
#include <string>
#include <vector>

using namespace mir::android;
using namespace std::string_literals;

struct Driver {
    const char* probeError = nullptr;
    Attempt vulkan{Outcome::ready, "ok"};
    Attempt gles{Outcome::ready, "ok"};
    std::vector<std::string> calls;

    const char* probe() {
        calls.emplace_back("probe");
        return probeError;
    }
    Attempt start(Backend backend) {
        calls.emplace_back(backend == Backend::vulkan ? "vk" : "gl");
        return backend == Backend::vulkan ? vulkan : gles;
    }
    Attempt stop() {
        calls.emplace_back("stop");
        return teardown;
    }
    Attempt teardown{Outcome::ready, "ok"};
};

void check(const Driver& driver, std::initializer_list<std::string> calls) {
    assert(driver.calls == std::vector<std::string>(calls));
}

int main() {
    Driver d;
    auto r = selectBackend(Mode::automatic, false, d);
    assert(r.selected == Backend::vulkan);
    check(d, {"probe", "vk"});

    d = {};
    r = selectBackend(Mode::gles, true, d);
    assert(r.selected == Backend::gles);
    check(d, {"gl"});

    d = {};
    d.probeError = "no present queue";
    r = selectBackend(Mode::automatic, false, d);
    assert(r.selected == Backend::gles && r.vulkanReason == "no present queue"s);
    check(d, {"probe", "gl"});

    d.calls.clear();
    r = selectBackend(Mode::vulkan, false, d);
    assert(r.selected == Backend::none && r.vulkanReason == "no present queue"s);
    check(d, {"probe"});

    d = {};
    d.vulkan = {Outcome::recoverable, "pipeline"};
    d.gles = {Outcome::recoverable, "egl format"};
    r = selectBackend(Mode::automatic, false, d);
    assert(r.selected == Backend::none && r.vulkanReason == "pipeline"s && r.glesReason == "egl format"s);
    check(d, {"probe", "vk", "gl"});

    d.calls.clear();
    r = selectBackend(Mode::vulkan, false, d);
    assert(r.selected == Backend::none);
    check(d, {"probe", "vk"});

    d = {};
    d.vulkan = {Outcome::terminal, "busy"};
    r = selectBackend(Mode::automatic, false, d);
    assert(r.selected == Backend::none && r.vulkanReason == "busy"s);
    check(d, {"probe", "vk"});

    d = {};
    r = selectBackend(Mode::automatic, true, d);
    assert(r.selected == Backend::gles && r.vulkanReason == "injected Vulkan initialization failure"s);
    check(d, {"probe", "vk", "stop", "gl"});

    d = {};
    d.teardown = {Outcome::terminal, "teardown failed"};
    r = selectBackend(Mode::automatic, true, d);
    assert(r.selected == Backend::none && r.vulkanReason == "teardown failed"s);
    check(d, {"probe", "vk", "stop"});
}
