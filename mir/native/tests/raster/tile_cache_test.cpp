/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/raster/tile_cache.hpp>

#include <cstdlib>
#include <iostream>
#include <limits>
#include <vector>

namespace {

using mir::TileBytes;
using mir::TileCache;
using mir::TileLimits;
using mir::TileRelease;
using mir::TileUnpin;
using Releases = std::vector<TileRelease>;

#define CHECK(...) do { if (!(__VA_ARGS__)) { \
    std::cerr << __FILE__ << ':' << __LINE__ << " failed: " #__VA_ARGS__ "\n"; \
    std::abort(); \
} } while (false)

constexpr auto maximum = std::numeric_limits<std::uint64_t>::max();

void accountsForEachCopyAndRejectsInvalidAdmissions() {
    TileCache cache({10, 8});
    CHECK(!cache.admit(0, {}));
    CHECK(!cache.admit(0, {3, 5, 3, 1}));
    CHECK(!cache.admit(0, {0, 0, 0, 9}));
    CHECK(cache.admit(0, {2, 4, 1, 3}) == Releases{});
    CHECK(cache.admit(maximum, {0, 1, 2, 5}) == Releases{});
    CHECK(!cache.admit(0, {1}));
    CHECK(!cache.admit(1, {1}, 42));
    CHECK(cache.bytes() == TileBytes{2, 5, 3, 8});
    CHECK(cache.peak() == TileLimits{10, 8});
    CHECK(cache.trim({0, 8}) == Releases{{0, {2, 4, 1}}, {maximum, {0, 1, 2}}});
    CHECK(cache.bytes() == TileBytes{0, 0, 0, 8});
    CHECK(cache.trim({0, 0}) == Releases{{0, {0, 0, 0, 3}}, {maximum, {0, 0, 0, 5}}});
    CHECK(cache.bytes() == TileBytes{});
    CHECK(cache.peak() == TileLimits{10, 8});
}

void neverWrapsCpuSumsOrOverlap() {
    TileCache cache({maximum, maximum});
    CHECK(!cache.admit(1, {maximum, 1}));
    CHECK(!cache.admit(1, {1, maximum - 1, 1}));
    CHECK(cache.admit(1, {maximum - 2, 1, 1, maximum}));
    CHECK(!cache.admit(2, {1}, 1));
    CHECK(!cache.admit(2, {0, 0, 0, 1}, 1));
    CHECK(cache.bytes() == TileBytes{maximum - 2, 1, 1, maximum});
    CHECK(cache.peak() == TileLimits{maximum, maximum});
    CHECK(cache.admit(2, {maximum}) == Releases{{1, {maximum - 2, 1, 1}}});
    CHECK(cache.bytes() == TileBytes{maximum, 0, 0, maximum});
}

void pressureReclaimsCopiesBeforeDroppingUsefulResidents() {
    TileCache cache({12, 10});
    CHECK(cache.admit(1, {4}));
    CHECK(cache.admit(2, {1, 2, 1, 5}));
    CHECK(cache.admit(3, {4}));
    CHECK(cache.admit(4, {4}) == Releases{{2, {1, 2, 1}}});
    CHECK(cache.bytes() == TileBytes{12, 0, 0, 5});
    CHECK(cache.touch(1));
    CHECK(cache.admit(5, {8}) == Releases{{3, {4}}, {4, {4}}});
    CHECK(!cache.touch(3));
    CHECK(cache.admit(6, {0, 0, 0, 6}) == Releases{{2, {0, 0, 0, 5}}});
    CHECK(cache.bytes() == TileBytes{12, 0, 0, 6});
    CHECK(cache.peak() == TileLimits{12, 6});
}

void blockedAdmissionDoesNotEvictOrReorder() {
    TileCache cache({10, 10});
    CHECK(cache.admit(1, {2, 0, 0, 3}));
    CHECK(cache.admit(2, {4}));
    CHECK(cache.admit(3, {4, 0, 0, 7}));
    CHECK(cache.pin(3));
    CHECK(!cache.admit(4, {7, 0, 0, 4}));
    CHECK(cache.bytes() == TileBytes{10, 0, 0, 10});
    CHECK(cache.trim({0, 10}) == Releases{{1, {2}}, {2, {4}}});
    CHECK(cache.trim({0, 0}) == Releases{{1, {0, 0, 0, 3}}});
    CHECK(cache.bytes() == TileBytes{4, 0, 0, 7});
    CHECK(cache.unpin(3) == TileUnpin::kept);
    CHECK(cache.unpin(3) == TileUnpin::invalid);
    CHECK(cache.trim({0, 7}) == Releases{{3, {4}}});
}

void replacementChargesBothVersionsUntilRetirement() {
    TileCache cache({10, 12});
    CHECK(cache.admit(1, {4, 0, 1, 7}));
    CHECK(!cache.admit(2, {6, 0, 0, 5}, 1));
    CHECK(!cache.admit(2, {5, 0, 0, 6}, 1));
    CHECK(cache.peak() == TileLimits{5, 7});
    CHECK(cache.admit(2, {0, 3, 2, 5}, 1) == Releases{{1, {4, 0, 1, 7}}});
    CHECK(cache.peak() == TileLimits{10, 12});
    CHECK(cache.bytes() == TileBytes{0, 3, 2, 5});
    CHECK(!cache.pin(1));
    CHECK(cache.pin(2));
    CHECK(cache.pin(2));
    CHECK(cache.admit(3, {0, 0, 0, 6}, 2) == Releases{});
    CHECK(!cache.pin(2));
    CHECK(!cache.touch(2));
    CHECK(!cache.admit(2, {1}));
    CHECK(!cache.admit(4, {1}, 2));
    CHECK(cache.unpin(2) == TileUnpin::kept);
    CHECK(!cache.admit(4, {6}));
    CHECK(cache.trim({0, 0}) == Releases{{3, {0, 0, 0, 6}}});
    CHECK(cache.bytes() == TileBytes{0, 3, 2, 5});
    CHECK(cache.unpin(2) == TileUnpin::released);
    CHECK(cache.unpin(2) == TileUnpin::invalid);
    CHECK(cache.bytes() == TileBytes{});
    CHECK(cache.admit(2, {10, 0, 0, 12}));
}

} // namespace

int main() {
    accountsForEachCopyAndRejectsInvalidAdmissions();
    neverWrapsCpuSumsOrOverlap();
    pressureReclaimsCopiesBeforeDroppingUsefulResidents();
    blockedAdmissionDoesNotEvictOrReorder();
    replacementChargesBothVersionsUntilRetirement();
}
