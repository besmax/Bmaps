/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/samples/probe.h>
#include <bgfx/bgfx.h>

#include <csignal>
#include <cstdio>
#include <cstdlib>
#include <filesystem>
#include <spawn.h>
#include <string_view>
#include <sys/wait.h>
#include <thread>
#include <unistd.h>

#define CHECK(condition) do { if (!(condition)) { \
    std::fprintf(stderr, "%s:%d failed: %s\n", __FILE__, __LINE__, #condition); \
    std::exit(1); \
} } while (false)

namespace bgfx { extern CallbackI* g_callback; }

namespace fs = std::filesystem;
extern char** environ;

static bool marked(const fs::path& path) {
    return fs::exists(path) && fs::file_size(path) > 0;
}

static int start(const fs::path& dir) {
    return mir_probe_start(dir.c_str(), 0, nullptr, 320, 240);
}

static void checkFrames(int width, int height, int secondaryCount) {
    CHECK(mir_probe_frame() == 0);
    CHECK(mir_probe_frame() == 0);
    CHECK(bgfx::getRendererType() == bgfx::RendererType::Noop);
    const auto* stats = bgfx::getStats();
    CHECK(stats->width == width && stats->height == height);
    CHECK(stats->numFrameBuffers == secondaryCount);
}

static void lifecycle(const fs::path& dir) {
    const auto init = dir / "mir-probe.init";
    const auto fatal = dir / "mir-probe.fatal";
    int window, other;
    mir_probe_stop();
    CHECK(mir_probe_frame() != 0);
    CHECK(mir_probe_add(&window, 64, 64) != 0);
    CHECK(mir_probe_replace(&window, 64, 64) != 0);
    CHECK(start(dir / "missing") != 0);
    CHECK(mir_probe_start(nullptr, 0, nullptr, 64, 64) != 0);
    CHECK(mir_probe_start(dir.c_str(), 4, &window, 64, 64) != 0);
    for (int backend = 1; backend <= 3; ++backend) {
        CHECK(mir_probe_start(dir.c_str(), backend, nullptr, 64, 64) != 0);
    }
    CHECK(mir_probe_start(dir.c_str(), 0, nullptr, 0, 64) != 0);
    CHECK(mir_probe_start(dir.c_str(), 0, nullptr, 64, 65536) != 0);
    CHECK(!marked(init) && !marked(fatal));

    CHECK(start(dir) == 0);
    CHECK(marked(init) && !marked(fatal));
    CHECK(start(dir) != 0);
    std::thread worker([&] {
        CHECK(mir_probe_frame() != 0);
        CHECK(mir_probe_add(&window, 64, 64) != 0);
        CHECK(mir_probe_replace(&other, 64, 64) != 0);
        mir_probe_stop();
    });
    worker.join();
    CHECK(marked(init));
    checkFrames(320, 240, 0);
    CHECK(!marked(init));
    CHECK(mir_probe_add(&window, -1, 64) != 0);
    CHECK(mir_probe_add(&window, 128, 96) == 0);
    CHECK(mir_probe_add(&other, 64, 64) != 0);
    CHECK(mir_probe_replace(&other, 64, 0) != 0);
    checkFrames(320, 240, 1);
    CHECK(mir_probe_replace(&other, 640, 480) == 0);
    checkFrames(640, 480, 0);
    CHECK(mir_probe_add(&other, 64, 64) != 0);
    CHECK(mir_probe_add(&window, 64, 64) == 0);
    checkFrames(640, 480, 1);
    mir_probe_stop();
    CHECK(mir_probe_frame() != 0);
    CHECK(start(dir) == 0);
    CHECK(marked(init));
    mir_probe_stop();
    CHECK(!marked(init) && !marked(fatal));
}

static int child(std::string_view mode, const fs::path& dir) {
    if (mode == "refused") {
        CHECK(start(dir) != 0);
        CHECK(mir_probe_frame() != 0);
        mir_probe_stop();
        return 0;
    }
    CHECK(start(dir) == 0);
    if (mode == "debug") {
        bgfx::g_callback->fatal(__FILE__, __LINE__, bgfx::Fatal::DebugCheck, "probe check");
        return 17;
    }
    if (mode == "unreported") std::abort();
    if (mode == "early") mir_probe_loss();
    checkFrames(320, 240, 0);
    if (mode == "late") mir_probe_loss();
    CHECK(mode == "reset");
    mir_probe_stop();
    return 0;
}

static void runChild(char* executable, const char* mode, const fs::path& dir, bool aborts) {
    char* args[] = { executable, const_cast<char*>(mode), const_cast<char*>(dir.c_str()), nullptr };
    pid_t pid;
    CHECK(posix_spawnp(&pid, executable, nullptr, nullptr, args, environ) == 0);
    int status;
    CHECK(waitpid(pid, &status, 0) == pid);
    if (aborts) {
        CHECK(WIFSIGNALED(status) && WTERMSIG(status) == SIGABRT);
    } else {
        CHECK(WIFEXITED(status) && WEXITSTATUS(status) == 0);
    }
}

int main(int argc, char** argv) {
    if (argc == 3) return child(argv[1], argv[2]);
    auto pattern = (fs::temp_directory_path() / "mir-probe.XXXXXX").string();
    CHECK(mkdtemp(pattern.data()));
    const fs::path dir(pattern);
    lifecycle(dir);
    CHECK(start(dir) == 0);
    CHECK(mir_probe_frame() == 0 && !marked(dir / "mir-probe.init"));
    int replacement;
    CHECK(mir_probe_replace(&replacement, 90, 60) == 0);
    CHECK(marked(dir / "mir-probe.init"));
    CHECK(mir_probe_frame() == 0 && !marked(dir / "mir-probe.init"));
    mir_probe_stop();
    runChild(argv[0], "debug", dir, true);
    CHECK(!marked(dir / "mir-probe.fatal"));
    runChild(argv[0], "unreported", dir, true);
    CHECK(marked(dir / "mir-probe.init"));
    CHECK(!marked(dir / "mir-probe.fatal"));
    runChild(argv[0], "reset", dir, false);
    CHECK(!marked(dir / "mir-probe.init"));
    for (auto mode : { "late", "early" }) {
        const auto init = dir / "mir-probe.init";
        const auto fatal = dir / "mir-probe.fatal";
        runChild(argv[0], mode, dir, true);
        CHECK(marked(init) == (std::string_view(mode) == "early"));
        CHECK(marked(fatal) && fs::file_size(fatal) <= 64);
        runChild(argv[0], "refused", dir, false);
        CHECK(marked(fatal));
        CHECK(marked(init) == (std::string_view(mode) == "early"));
        CHECK(fs::remove(fatal));
        runChild(argv[0], "reset", dir, false);
        CHECK(!marked(init) && !marked(fatal));
    }
    fs::remove_all(dir);
}
