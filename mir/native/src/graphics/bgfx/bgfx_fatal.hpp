/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/graphics/bgfx/bgfx_coordinator.h>
#include <bgfx/bgfx.h>

#include <array>
#include <cstdlib>
#include <cstring>
#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>

namespace mir {

class BgfxFatal final : public bgfx::CallbackI {
    int file = -1;
    std::array<char, 128> token{};
    size_t length = 0;

    static int openEmpty(const char* path) {
        constexpr int flags = O_WRONLY | O_CREAT | O_NOFOLLOW | O_CLOEXEC | O_NONBLOCK | O_NOCTTY;
        int fd = open(path, flags, 0600);
        if (fd < 0) return -1;
        struct stat info{};
        if (fstat(fd, &info) != 0 || !S_ISREG(info.st_mode) ||
            info.st_nlink != 1 || info.st_size != 0) {
            close(fd);
            return -1;
        }
        // Never allow diagnostics to write into the marker if a standard stream was closed.
        if (fd > STDERR_FILENO) return fd;
        int copy = fcntl(fd, F_DUPFD_CLOEXEC, STDERR_FILENO + 1);
        close(fd);
        return copy;
    }

public:
    int arm(const char* path, const char* value) {
        if (!path || path[0] != '/' || !value) return MIR_BGFX_INVALID;
        size_t count = strnlen(value, token.size() + 1);
        if (!count || count > token.size()) return MIR_BGFX_INVALID;
        for (size_t i = 0; i < count; ++i) {
            if (value[i] < '!' || value[i] > '~') return MIR_BGFX_INVALID;
        }
        file = openEmpty(path);
        if (file < 0) return MIR_BGFX_IO;
        std::memcpy(token.data(), value, count);
        length = count;
        return MIR_BGFX_OK;
    }

    void disarm() {
        close(file);
        file = -1;
        length = 0;
    }

    void fatal(const char*, uint16_t, bgfx::Fatal::Enum code, const char*) override {
        if (code == bgfx::Fatal::DebugCheck) {
            constexpr char diagnostic[] = "Mir coordinator failed a bgfx debug check\n";
            (void)write(STDERR_FILENO, diagnostic, sizeof(diagnostic) - 1);
        } else {
            // Any callback thread can enter while the owner holds its mutex. All fields
            // stay immutable through shutdown. Leave short writes for the host to reject.
            (void)pwrite(file, token.data(), length, 0);
        }
        std::abort();
    }

    void traceVargs(const char*, uint16_t, const char*, va_list) override {}
    void screenShot(const char*, uint32_t, uint32_t, uint32_t, bgfx::TextureFormat::Enum,
                    const void*, uint32_t, bool) override {}
};

} // namespace mir
