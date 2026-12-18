/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/graphics/bgfx/bgfx_coordinator.h>
#include <mir/samples/probe.h>
#include <bgfx/bgfx.h>

#include <csignal>
#include <cstdio>
#include <cstdlib>
#include <fcntl.h>
#include <filesystem>
#include <fstream>
#include <spawn.h>
#include <string_view>
#include <sys/stat.h>
#include <sys/wait.h>
#include <thread>
#include <unistd.h>

#define CHECK(condition) do { if (!(condition)) { \
    std::fprintf(stderr, "%s:%d failed: %s\n", __FILE__, __LINE__, #condition); \
    std::exit(1); \
} } while (false)

namespace bgfx { extern CallbackI* g_callback; }
extern char** environ;

namespace {

namespace fs = std::filesystem;
const std::string longest = "!" + std::string(126, 'x') + "~";

std::string readBytes(const fs::path& path) {
    std::ifstream input(path, std::ios::binary);
    CHECK(input);
    return {std::istreambuf_iterator<char>(input), {}};
}

int start(uint64_t& owner, int width = 64) {
    return mir_bgfx_start(MIR_BGFX_NOOP, nullptr, width, 64, &owner);
}

void unarmed() {
    uint64_t owner = 42;
    CHECK(start(owner) != 0 && owner == 42);
    CHECK(!bgfx::g_callback);
}

void rejectUnsafe(const fs::path& path) {
    CHECK(mir_bgfx_arm(nullptr, "a") != 0);
    CHECK(mir_bgfx_arm("relative", "a") != 0);
    CHECK(mir_bgfx_arm("", "a") != 0);
    CHECK(mir_bgfx_arm(path.c_str(), nullptr) != 0);
    for (auto bad : {"", "a\n", "a b", "\r", "\x7f", "\x80"})
        CHECK(mir_bgfx_arm(path.c_str(), bad) != 0);
    CHECK(mir_bgfx_arm(path.c_str(), (longest + "x").c_str()) != 0);
    CHECK(!fs::exists(path));
    CHECK(mir_bgfx_arm(path.parent_path().c_str(), "a") != 0);
    CHECK(mir_bgfx_arm((path / "missing").c_str(), "a") != 0);
    const auto target = path.parent_path() / "empty";
    std::ofstream(target).close();
    fs::create_symlink(target, path);
    CHECK(mir_bgfx_arm(path.c_str(), "a") != 0);
    fs::remove(path);
    fs::create_hard_link(target, path);
    CHECK(mir_bgfx_arm(path.c_str(), "a") != 0);
    fs::remove(path);
    CHECK(mkfifo(path.c_str(), 0600) == 0);
    CHECK(mir_bgfx_arm(path.c_str(), "a") != 0);
    int reader = open(path.c_str(), O_RDONLY | O_NONBLOCK);
    CHECK(reader >= 0 && mir_bgfx_arm(path.c_str(), "a") != 0);
    close(reader);
    fs::remove(path);
    std::ofstream(path) << "unconsumed";
    CHECK(mir_bgfx_arm(path.c_str(), "a") != 0);
    CHECK(readBytes(path) == "unconsumed");
    fs::remove(path);
    unarmed();
}

int descriptor(const fs::path& path) {
    struct stat expected{}, actual{};
    CHECK(stat(path.c_str(), &expected) == 0 && S_ISREG(expected.st_mode));
    CHECK((expected.st_mode & 0077) == 0 && expected.st_size == 0);
    for (int fd = 0; fd < 1024; ++fd) {
        if (fstat(fd, &actual) == 0 && actual.st_dev == expected.st_dev &&
            actual.st_ino == expected.st_ino) {
            CHECK((fcntl(fd, F_GETFD) & FD_CLOEXEC) != 0);
            return fd;
        }
    }
    return -1;
}

void failedStarts(const fs::path& path) {
    for (int width : {0, 65536, 16385}) {
        CHECK(mir_bgfx_arm(path.c_str(), "failed") == 0);
        CHECK(descriptor(path) >= 0);
        uint64_t owner = 42;
        CHECK(start(owner, width) == (width == 0 ? MIR_BGFX_INVALID : MIR_BGFX_LIMIT));
        CHECK(owner == 42 && descriptor(path) == -1);
        unarmed();
    }
    uint64_t owner = 0;
    int window;
    CHECK(mir_bgfx_arm(path.c_str(), "invalid") == 0);
    CHECK(mir_bgfx_start(99, &window, 64, 64, &owner) == MIR_BGFX_INVALID);
    unarmed();
    CHECK(mir_bgfx_arm(path.c_str(), "cancelled") == 0);
    CHECK(start(owner) == 0 && mir_bgfx_stop(owner) == 0);
    CHECK(descriptor(path) == -1);
    unarmed();
    CHECK(mir_probe_start(path.parent_path().c_str(), 0, nullptr, 64, 64) == 0);
    CHECK(mir_bgfx_arm(path.c_str(), "other") == MIR_BGFX_BUSY);
    mir_probe_stop();
    unarmed();
}

void fatal(bgfx::Fatal::Enum code) {
    CHECK(bgfx::g_callback);
    bgfx::g_callback->fatal(__FILE__, __LINE__, code, "test fault");
    std::exit(2);
}

void conflicts(const fs::path& path) {
    auto other = path.parent_path() / "other";
    CHECK(mir_bgfx_arm(path.c_str(), "first") == 0);
    CHECK(mir_bgfx_arm(other.c_str(), "second") == MIR_BGFX_BUSY);
    CHECK(mir_probe_start(path.parent_path().c_str(), 0, nullptr, 64, 64) == MIR_PROBE_STATE);
    uint64_t owner = 0;
    std::thread([&] {
        CHECK(mir_bgfx_arm(other.c_str(), "second") == MIR_BGFX_BUSY);
        CHECK(start(owner) == MIR_BGFX_THREAD && !owner);
    }).join();
    CHECK(start(owner) == 0);
    CHECK(mir_bgfx_arm(other.c_str(), "second") == MIR_BGFX_BUSY);
    CHECK(!fs::exists(other));
    CHECK(start(owner) == MIR_BGFX_BUSY);
    CHECK(mir_bgfx_stop(owner + 1) == MIR_BGFX_STALE);
    std::thread([&] {
        CHECK(mir_bgfx_stop(owner) == MIR_BGFX_THREAD);
        fatal(bgfx::Fatal::DeviceLost);
    }).join();
}

void late(const fs::path& path) {
    uint64_t cancelled, owner, next, secondary;
    int window;
    CHECK(mir_bgfx_arm(path.c_str(), "cancelled") == 0);
    CHECK(start(cancelled) == 0 && mir_bgfx_stop(cancelled) == 0);
    CHECK(mir_bgfx_arm(path.c_str(), longest.c_str()) == 0);
    CHECK(start(owner) == 0 && owner != cancelled);
    CHECK(mir_bgfx_stop(cancelled) == MIR_BGFX_STALE);
    CHECK(mir_bgfx_resize(owner, owner, 96, 64, &next) == 0);
    CHECK(mir_bgfx_add(owner, &window, 64, 64, &secondary) == 0);
    CHECK(mir_bgfx_remove(owner, secondary) == 0);
    mir_bgfx_plan plan{};
    plan.camera.version = MIR_CAMERA_SNAPSHOT_VERSION;
    plan.camera.pixels_per_unit = 1;
    plan.clip = {0, 0, 64, 64};
    for (auto retired : {cancelled, owner, secondary}) {
        plan.generation = retired;
        CHECK(mir_bgfx_frame(owner, &plan, 1) == MIR_BGFX_STALE);
    }
    plan.generation = next;
    CHECK(mir_bgfx_frame(owner, &plan, 1) == 0);
    CHECK(mir_bgfx_frame(owner, &plan, 1) == 0);
    CHECK(readBytes(path).empty());
    fatal(bgfx::Fatal::DeviceLost);
}

void child(std::string_view mode, const fs::path& path) {
    if (mode == "unarmed") return unarmed();
    if (mode == "unsafe") return rejectUnsafe(path);
    if (mode == "failed") return failedStarts(path);
    if (mode == "conflicts") return conflicts(path);
    if (mode == "late") return late(path);

    auto name = path.string();
    char token[] = "X";
    CHECK(mir_bgfx_arm(name.c_str(), token) == 0);
    token[0] = 'Y';
    name.back() = '2';
    CHECK(descriptor(path) >= 0);
    if (mode == "early") {
        fs::rename(path, path.parent_path() / "original");
        std::ofstream(path) << "replacement";
    }
    uint64_t owner;
    CHECK(start(owner) == 0);
    if (mode == "early") fatal(bgfx::Fatal::UnableToInitialize);
    if (mode == "debug") fatal(bgfx::Fatal::DebugCheck);
    if (mode == "unreported") std::abort();
    CHECK(mode == "shutdown");
    // A pending upload releases its memory while shutdown drains the command queue.
    uint32_t pixel = 0;
    bool stopping = false;
    auto release = [](void*, void* context) {
        CHECK(*static_cast<bool*>(context));
        fatal(bgfx::Fatal::DeviceLost);
    };
    auto texture = bgfx::createTexture2D(1, 1, false, 1, bgfx::TextureFormat::RGBA8, 0,
                                         bgfx::makeRef(&pixel, sizeof(pixel), release, &stopping));
    CHECK(bgfx::isValid(texture));
    bgfx::destroy(texture);
    stopping = true;
    mir_bgfx_stop(owner);
    std::exit(3);
}

void run(char* executable, const fs::path& root, const char* mode, const char* expected) {
    const auto dir = root / mode;
    fs::create_directory(dir);
    const auto path = dir / "fatal";
    const auto log = dir / "stderr";
    posix_spawn_file_actions_t actions;
    CHECK(posix_spawn_file_actions_init(&actions) == 0);
    CHECK(posix_spawn_file_actions_addopen(&actions, STDERR_FILENO, log.c_str(),
                                           O_CREAT | O_WRONLY, 0600) == 0);
    char* args[] = {executable, const_cast<char*>(mode), const_cast<char*>(path.c_str()), nullptr};
    pid_t pid;
    CHECK(posix_spawnp(&pid, executable, &actions, nullptr, args, environ) == 0);
    posix_spawn_file_actions_destroy(&actions);
    int status;
    CHECK(waitpid(pid, &status, 0) == pid);
    std::fprintf(stderr, "%s: %s\n", mode, readBytes(log).c_str());
    if (!expected) {
        CHECK(WIFEXITED(status) && WEXITSTATUS(status) == 0);
        return;
    }
    CHECK(WIFSIGNALED(status) && WTERMSIG(status) == SIGABRT);
    if (std::string_view(mode) == "debug") CHECK(readBytes(log).find("debug") != std::string::npos);
    if (std::string_view(mode) == "early") {
        CHECK(readBytes(path) == "replacement");
        CHECK(readBytes(dir / "original") == expected);
    } else CHECK(readBytes(path) == expected);
}

} // namespace

int main(int argc, char** argv) {
    if (argc == 3) {
        child(argv[1], argv[2]);
        return 0;
    }
    auto root = (fs::temp_directory_path() / "mir-fatal.XXXXXX").string();
    CHECK(mkdtemp(root.data()));
    for (auto mode : {"unarmed", "unsafe", "failed"}) run(argv[0], root, mode, nullptr);
    run(argv[0], root, "early", "X");
    run(argv[0], root, "late", longest.c_str());
    run(argv[0], root, "conflicts", "first");
    run(argv[0], root, "shutdown", "X");
    run(argv[0], root, "debug", "");
    run(argv[0], root, "unreported", "");
    fs::remove_all(root);
}
