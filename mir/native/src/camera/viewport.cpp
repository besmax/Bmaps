/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/graphics/graphics.hpp>
#include <mir/camera/viewport.hpp>
#include "viewport_validation.hpp"

namespace mir {

bool applyViewport(Graphics& graphics, Viewport viewport) noexcept {
    if (!detail::hasPositiveExtent(viewport)) {
        return false;
    }

    graphics.setViewport(viewport);
    return true;
}

} // namespace mir
