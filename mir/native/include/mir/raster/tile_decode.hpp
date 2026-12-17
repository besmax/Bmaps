/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <cstddef>
#include <cstdint>
#include <deque>
#include <optional>
#include <set>
#include <span>
#include <vector>

namespace mir {

struct TileDecodeLimits {
    std::size_t ioSlots{4};
    std::size_t decodeSlots{4};
    std::size_t stagingSlots{4};
    std::size_t uploadSlots{2};
    std::size_t maxEncodedBytes{1024 * 1024};
    std::uint32_t maxDimension{1024};
    std::size_t maxDecodedBytes{4 * 1024 * 1024};
    std::size_t maxDecodePeakBytes{16 * 1024 * 1024};
};

enum class TileStatus { ok, busy, duplicate, unknown, tooLarge, corrupt, unsupported };

struct TileDecodeResult {
    std::uint64_t id;
    TileStatus status;
};

struct TileUpload {
    std::uint64_t id;
    std::uint32_t width{}, height{};
    std::vector<std::uint8_t> rgba;
};

/// Serialize calls on the queue owner. Readers and uploaders may do their work
/// elsewhere. The caller validates source revisions before accepting results.
class TileDecodeQueue {
public:
    explicit TileDecodeQueue(TileDecodeLimits limits) : limits_(limits) {}
    TileDecodeQueue(const TileDecodeQueue&) = delete;
    TileDecodeQueue& operator=(const TileDecodeQueue&) = delete;

    [[nodiscard]] TileStatus beginRead(std::uint64_t id);
    [[nodiscard]] bool cancelRead(std::uint64_t id);
    [[nodiscard]] bool discard(std::uint64_t id);
    /// Busy retains the IO slot for retry. An oversized completion releases it.
    [[nodiscard]] TileStatus completeRead(std::uint64_t id, std::span<const std::uint8_t> bytes);
    [[nodiscard]] std::optional<TileDecodeResult> decodeOne();
    [[nodiscard]] std::optional<TileUpload> takeUpload();
    [[nodiscard]] bool finishUpload(std::uint64_t id);

private:
    struct Encoded {
        std::uint64_t id;
        std::vector<std::uint8_t> bytes;
    };
    TileDecodeLimits limits_;
    std::set<std::uint64_t> reads_, uploads_;
    std::deque<Encoded> encoded_;
    std::deque<TileUpload> staged_;
};

}
