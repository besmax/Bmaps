/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "vector/offline_tile.hpp"
#include "vector/geometry_tile.hpp"

#include <cassert>
#include <zlib.h>

using namespace mir;
using namespace mir::mvt;

using Bytes = std::vector<std::uint8_t>;

Bytes compressTile(Bytes bytes) {
    z_stream stream{};
    assert(deflateInit2(&stream, 6, Z_DEFLATED, MAX_WBITS + 16, 8, Z_DEFAULT_STRATEGY) == Z_OK);
    Bytes output(deflateBound(&stream, bytes.size()));
    stream.next_in = bytes.data();
    stream.avail_in = bytes.size();
    stream.next_out = output.data();
    stream.avail_out = output.size();
    assert(deflate(&stream, Z_FINISH) == Z_STREAM_END);
    output.resize(stream.total_out);
    assert(deflateEnd(&stream) == Z_OK);
    return output;
}

int main() {
    const Bytes raw{26, 19, 120, 2, 10, 1, 'a', 40, 128, 32, 18, 9, 8, 42, 24, 1, 34, 3, 9, 2, 3};
    auto gzip = compressTile(raw);
    const auto retained = decodeGeometry(gzip);
    assert(retained.tile && retained.tile->feature({0,0})->id == 42);
    assert(decodeOffline(raw).layers.size() == 1);
    assert(decodeOffline(gzip).layers.at(0).features.at(0).id == 42);
    assert(decodeOffline(compressTile({})).status == TileStatus::ok);
    auto truncated = gzip;
    truncated.pop_back();
    assert(decodeOffline(truncated).status == TileStatus::corrupt);
    auto damaged = gzip;
    damaged[damaged.size()-8] ^= 1;
    assert(decodeOffline(damaged).status == TileStatus::corrupt);
    gzip.push_back(1);
    assert(decodeOffline(gzip).status == TileStatus::corrupt);
    const auto bomb = compressTile(Bytes(1024 * 1024 + 1));
    assert(decodeOffline(bomb).status == TileStatus::tooLarge);
    TileDecodeLimits limits;
    Bytes bulk;
    for (int i = 0; i < 512; ++i) {
        bulk.insert(bulk.end(), {26, 10, 120, 2, 10, 3,
                     static_cast<std::uint8_t>('A' + i / 26), static_cast<std::uint8_t>('a' + i % 26),
                     'x', 40, 128, 32});
    }
    limits.maxDecodePeakBytes = 1024 * 1024;
    assert(decodeOffline(compressTile(bulk), limits).layers.size() == 512);
    limits.maxDecodePeakBytes = 256;
    assert(decodeOffline(compressTile(raw), limits).status == TileStatus::tooLarge);
}
