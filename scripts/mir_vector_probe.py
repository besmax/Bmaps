# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Compare CPU raster availability and indexed packing on the same saved MVT children."""

import argparse
import ctypes as c
import hashlib
import json
from pathlib import Path
from array import array


LAYERS = b"place\0transportation_name\0ocean\0land\0landcover\0landuse\0park\0water\0waterway\0building\0boundary\0transportation\0road\0"
PAINTS = (
    0xf5f3ea, 0, 0, 2, 0x98cce4, 0, 3, 0xf1eee4, 0, 4, 0xc7dfb4, 0,
    5, 0xdfdfce, 0, 6, 0xb7daa2, 0, 7, 0x98cce4, 0, 8, 0x7bb6d7, 1500,
    9, 0xd5c9bb, 0, 10, 0x766785, 1250, 11, 0xd5bc8d, 4000, 12, 0xd5bc8d, 4000,
    11, 0xfff8e6, 2500, 12, 0xfff8e6, 2500,
)


def compact(paths):
    data = array("f")
    i = 0
    while i < len(paths):
        if i + 3 > len(paths):
            raise ValueError("truncated path header")
        layer, kind, count = map(int, paths[i:i + 3])
        i += 3
        if count < 2 or kind not in (2, 3) or i + 2 * count > len(paths):
            raise ValueError("invalid path payload")
        data.extend(((layer + 1) * (-1 if kind == 3 else 1), count))
        data.extend(paths[i:i + count * 2])
        i += count * 2
    return data


def profile(request, scales=(1, 2, 4, 8)):
    children = [(s, x, y) for s in scales for y in range(s) for x in range(s)]
    cold = [request(*child) for child in children]
    if cold != [request(*child) for child in children]:
        raise ValueError("inconsistent status or size on repeat")
    indexed = sum(size > 0 for _, size in cold)
    return {
        "requests": len(children), "cpu": sum(ok for ok, _ in cold),
        "indexed": indexed, "fallback": len(children) - indexed,
        "packed_bytes": sum(size for _, size in cold),
        "indexed_by_scale": {str(s): sum(size > 0 and key[0] == s for key, (_, size)
                                         in zip(children, cold)) for s in scales},
    }


def probe(lib, data):
    if not 0 < len(data) <= 2 << 20:
        raise ValueError("expected a nonempty tile up to 2 MiB")
    ptr, size = c.c_void_p, c.c_size_t
    lib.mir_vector_paths.argtypes = [ptr, size] * 4
    for func in (lib.mir_vector_render, lib.mir_vector_indexed):
        func.argtypes = [ptr, size, ptr, size, c.c_int, c.c_int, c.c_int, ptr, size]
    paths = (c.c_float * (1 << 20))()
    output = c.create_string_buffer(1 << 20)
    labels = c.create_string_buffer(17409)
    n = lib.mir_vector_paths(data, len(data), LAYERS, len(LAYERS), paths, len(paths), labels, len(labels))
    if n < 0:
        raise ValueError(f"tile decoder rejected input ({n})")
    values = compact(paths[:n])
    payload = (c.c_float * len(values)).from_buffer(values)
    rules = (c.c_int32 * len(PAINTS))(*PAINTS)

    def request(scale, x, y):
        args = (payload, len(values), rules, len(rules), scale, x, y, output, len(output))
        return lib.mir_vector_render(*args), lib.mir_vector_indexed(*args)

    return {"sha256": hashlib.sha256(data).hexdigest(), **profile(request)}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("library", type=Path)
    parser.add_argument("tiles", type=Path, nargs="+")
    args = parser.parse_args()
    native = c.CDLL(str(args.library.resolve()))
    print(json.dumps([probe(native, tile.read_bytes()) for tile in args.tiles], indent=2))
