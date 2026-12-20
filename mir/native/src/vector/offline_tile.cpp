/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "offline_tile.hpp"

#include "core/inflate_budget.hpp"

#include <algorithm>
#include <limits>
#include <memory>

namespace mir::mvt {

Result decodeOffline(std::span<const std::uint8_t> bytes, TileDecodeLimits limits) {
    if (bytes.size() < 2 || bytes[0] != 0x1f || bytes[1] != 0x8b) return decode(bytes, limits);
    const auto tooLarge = [] { return Result{TileStatus::tooLarge, {}}; };
    if (bytes.size() > limits.maxEncodedBytes || bytes.size() > limits.maxDecodePeakBytes ||
        bytes.size() > std::numeric_limits<uInt>::max()) return tooLarge();
    const auto available = limits.maxDecodePeakBytes - bytes.size();
    if (available <= inflateWorkspaceBytes) return tooLarge();
    if (bytes.size() < 18) return {TileStatus::corrupt, {}};
    // ISIZE is an untrusted hint. Keep one byte for detecting excess output.
    std::size_t hint = 0;
    for (unsigned i = 0; i < 4; ++i) hint |= std::size_t(bytes[bytes.size() - 4 + i]) << (8 * i);
    const auto capacity = std::min({hint, limits.maxEncodedBytes, available - inflateWorkspaceBytes - 1,
                                    std::size_t(std::numeric_limits<uInt>::max() - 1)}) + 1;
    std::unique_ptr<std::uint8_t[]> buffer(new (std::nothrow) std::uint8_t[capacity]);
    if (!buffer) return tooLarge();
    InflateBudget budget;
    z_stream stream{};
    stream.zalloc = allocateInflate;
    stream.zfree = freeInflate;
    stream.opaque = &budget;
    stream.next_in = const_cast<Bytef*>(bytes.data());
    stream.avail_in = static_cast<uInt>(bytes.size());
    stream.next_out = buffer.get();
    stream.avail_out = static_cast<uInt>(capacity);
    if (inflateInit2(&stream, 16 + MAX_WBITS) != Z_OK) return tooLarge();
    const auto status = inflate(&stream, Z_FINISH);
    const auto size = capacity - stream.avail_out;
    const auto trailing = stream.avail_in;
    inflateEnd(&stream);
    if (budget.exceeded || size == capacity || status == Z_MEM_ERROR) return tooLarge();
    if (status != Z_STREAM_END || trailing) return {TileStatus::corrupt, {}};
    limits.maxDecodePeakBytes = available - capacity + size;
    return decode({buffer.get(), size}, limits);
}
}
