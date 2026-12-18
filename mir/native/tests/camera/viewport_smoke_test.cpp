/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/graphics/graphics.hpp>
#include <mir/camera/viewport.hpp>

#include <cstdlib>
#include <iostream>

namespace {

class RecordingGraphics final : public mir::Graphics {
public:
    void setViewport(mir::Viewport viewport) noexcept override {
        lastViewport = viewport;
        ++calls;
    }

    mir::Viewport lastViewport{};
    int calls = 0;
};

} // namespace

int main() {
    RecordingGraphics graphics;
    if (!mir::applyViewport(graphics, {640, 480}) ||
        graphics.calls != 1 ||
        graphics.lastViewport.widthPixels != 640 ||
        graphics.lastViewport.heightPixels != 480) {
        std::cerr << "A positive viewport must reach graphics unchanged exactly once.\n";
        return EXIT_FAILURE;
    }

    if (mir::applyViewport(graphics, {0, 480}) ||
        mir::applyViewport(graphics, {640, 0}) ||
        graphics.calls != 1) {
        std::cerr << "A viewport with either dimension zero must be rejected before reaching graphics.\n";
        return EXIT_FAILURE;
    }

    return EXIT_SUCCESS;
}
