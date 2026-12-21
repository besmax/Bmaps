/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <cstdint>
#include <span>

namespace mir::bgfx_shaders {

enum class Backend : std::uint8_t { Vulkan, Gles, Metal };

struct ProgramShaders {
    std::span<const std::uint8_t> vertex;
    std::span<const std::uint8_t> fragment;
};

// The spans reference static storage. An unsupported backend returns empty spans.
[[nodiscard]] ProgramShaders fixture(Backend backend) noexcept;

// Fragment effects share the fixture vertex layout and static lifetime.
[[nodiscard]] ProgramShaders effect(Backend backend) noexcept;

} // namespace mir::bgfx_shaders
