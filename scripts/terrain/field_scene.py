# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.


"""Offline preparation for the optional Mir Lab field scene."""

import math
from statistics import median


def decode(rgb):
    red, green, blue = rgb
    return red * 256 + green + blue / 256 - 32768


def clean(samples, side, low, high):
    """Fill small gaps from adjacent planes, then the median of the valid neighbours."""
    valid = [v if v is not None and low <= v <= high else None for v in samples]
    if len(valid) != side**2 or not any(v is not None for v in valid):
        raise ValueError("No usable elevation field")
    missing = {i for i, v in enumerate(valid) if v is None}
    for _ in range(32):
        if not missing:
            return valid
        updates = {}
        for i in missing:
            y, x = divmod(i, side)
            xs = [dx for dx in (-1, 1) if 0 <= x + dx < side]
            ys = [dy * side for dy in (-1, 1) if 0 <= y + dy < side]
            near = [valid[i+d] for d in xs + ys if valid[i+d] is not None]
            if not near:
                continue
            planes = [valid[i+a] + valid[i+b] - valid[i+a+b] for a in xs for b in ys
                      if all(valid[i+d] is not None for d in (a, b, a+b))]
            updates[i] = min(max(near), max(min(near), median(planes or near)))
        for i, v in updates.items():
            valid[i] = v
        missing.difference_update(updates)
    if missing:
        raise ValueError("Large gap in elevation coverage")
    return valid


def grid(pixels, side, size):
    """Sample the whole mosaic at grid intersections, including shared tile boundaries."""
    def axis(k):
        centre = min(side - 1, max(0, k * side / (size - 1) - .5))
        lo = min(int(centre), side - 2)
        return lo, centre - lo

    result = []
    for row in range(size):
        y, ty = axis(row)
        for column in range(size):
            x, tx = axis(column)
            i = y * side + x
            top = pixels[i] * (1-tx) + pixels[i+1] * tx
            bottom = pixels[i+side] * (1-tx) + pixels[i+side+1] * tx
            result.append(top * (1-ty) + bottom * ty)
    return result


def sample(values, size, u, v):
    x, y = [min(1, max(0, p)) * (size-1) for p in (u, v)]
    i, j = min(int(x), size-2), min(int(y), size-2)
    tx, ty = x-i, y-j
    k = j * size + i
    middle = values[k+1] if tx >= ty else values[k+size]
    return values[k]*(1-max(tx, ty)) + middle*abs(tx-ty) + values[k+size+1]*min(tx, ty)


def polygons(shape):
    if shape.is_empty:
        return
    if shape.geom_type == "Polygon":
        yield shape
    elif hasattr(shape, "geoms"):
        for part in shape.geoms:
            yield from polygons(part)


def buildings(parts):
    """Merge buffered tile fragments only when both elevations match."""
    import shapely
    groups = {}
    for properties, geometry in parts:
        base = properties.get("render_min_height", 0)
        roof = properties.get("render_height", 0)
        if properties.get("hide_3d") or not 0 <= base < roof <= 1500:
            continue
        groups.setdefault((base, roof), []).extend(polygons(shapely.make_valid(geometry)))
    for (base, roof), parts in sorted(groups.items()):
        for shape in polygons(shapely.union_all(parts)):
            yield shape, base, roof


def faces(polygon):
    import shapely
    shape = shapely.orient_polygons(polygon)
    roofs = [list(t.exterior.coords)[:3] for t in shapely.constrained_delaunay_triangles(shape).geoms]
    edges = []
    for ring in [shape.exterior, *shape.interiors]:
        points = list(ring.coords)
        edges.extend(zip(points, points[1:]))
    return roofs, edges
