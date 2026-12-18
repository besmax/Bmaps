/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/raster/tile_requests.hpp>

#include <array>
#include <cstdlib>
#include <memory>

namespace {

struct Resource : mir::Session::Resource {
    void initialize() override {}
};

} // namespace

int main() {
    using namespace mir;
    using enum TilePriority;
    Session session(std::make_unique<Resource>(), 1);
    session.attach(std::make_unique<Resource>());
    TileRequests requests(session, {.queued = 3, .concurrent = 3, .prefetch = 1});
    const TileKey east{"raster", 5, 6, 8};
    const TileKey west{"raster", 5, 4, 8};
    const TileKey center{"raster", 5, 5, 8};
    const std::array ahead{TileDemand{east, Prefetch, {1, 0}}};
    if (!requests.update(session.work(), ahead, {1, 0})) return EXIT_FAILURE;
    auto retiring = requests.next();
    if (!retiring || retiring->key() != east) return EXIT_FAILURE;

    const std::array reversed{TileDemand{west, Prefetch, {-1, 0}}, TileDemand{center, Uncovered}};
    if (!requests.update(session.work(), reversed, {-1, 0})) return EXIT_FAILURE;
    if (!retiring->cancelled()) return EXIT_FAILURE;
    auto visible = requests.next();
    if (!visible || visible->key() != center) return EXIT_FAILURE;
    if (requests.next()) return EXIT_FAILURE;
    auto retired = retiring->complete();
    if (requests.next() || requests.accept(retired)) return EXIT_FAILURE;
    auto prefetch = requests.next();
    if (!prefetch || prefetch->key() != west) return EXIT_FAILURE;
    if (!requests.accept(prefetch->complete())) return EXIT_FAILURE;
    if (!requests.accept(visible->complete())) return EXIT_FAILURE;
}
