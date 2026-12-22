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


def grid(pixels, side, size, rows=None, height=None):
    """Sample the whole mosaic at grid intersections, including shared tile boundaries."""
    def axis(k, side, size):
        centre = min(side - 1, max(0, k * side / (size - 1) - .5))
        lo = min(int(centre), side - 2)
        return lo, centre - lo

    result = []
    for row in range(height or size):
        y, ty = axis(row, rows or side, height or size)
        for column in range(size):
            x, tx = axis(column, side, size)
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


def solids(shapes, heights, size, metres, budget):
    """Emit complete buildings, never partial roofs when the budget runs out."""
    result = []
    def priority(item):
        shape, base, roof = item
        centre = shape.centroid
        distance = math.hypot(centre.x-.5, centre.y-.5)
        return (-shape.area**.5 * (roof-base) / (.04+distance)**2, shape.bounds)

    for shape, base, roof in sorted(shapes, key=priority):
        if budget - len(result) < 7:
            break
        if shape.area * metres**2 < 12:
            continue
        shape = shape.simplify(1 / metres, preserve_topology=True)
        caps, walls = faces(shape)
        if not caps or len(result) + len(caps) + 2 * len(walls) > budget:
            continue
        ground = {a: sample(heights, size, *a) for a, _ in walls}
        top = max(ground.values())
        for a, b, c in caps:
            result.append(((*a, top+roof), (*b, top+roof), (*c, top+roof), 0xfff4dab9))
        for a, b in walls:
            low_a = (*a, top+base if base else ground[a])
            low_b = (*b, top+base if base else ground[b])
            high_a, high_b = (*a, top+roof), (*b, top+roof)
            dx, dy = b[0]-a[0], b[1]-a[1]
            light = .72 + .24 * (dx*.8-dy*.6)/math.hypot(dx, dy)
            color = 0xff000000 | int(light*236)<<16 | int(light*206)<<8 | int(light*175)
            result.extend(((low_a, low_b, high_b, color), (low_a, high_b, high_a, color)))
    return result


def trace(data, project, metres, aspect=1.0):
    """Select one contiguous, trimmed GPX span. Never retain metadata or timestamps."""
    import xml.etree.ElementTree as xml
    from shapely.geometry import LineString
    if len(data) > 16_000_000 or b'<!DOCTYPE' in data.upper():
        raise ValueError("Unsupported GPX")
    spans = []
    for segment in xml.fromstring(data).findall('.//{*}trkseg'):
        span = []
        for point in segment.findall('{*}trkpt'):
            xy = project(float(point.attrib['lon']), float(point.attrib['lat']))
            inside = all(0 <= v <= 1 for v in xy)
            xy = xy[0], xy[1]*aspect
            if not inside or (span and math.dist(span[-1], xy)*metres > 100):
                if len(span) > 4:
                    spans.append(LineString(span))
                span = []
            if inside and (not span or math.dist(span[-1], xy)*metres > .25):
                span.append(xy)
        if len(span) > 4:
            spans.append(LineString(span))
    line = max(spans, key=lambda span: span.length)
    count = min(256, max(2, math.ceil(line.length*metres / 8)))
    points = [line.interpolate(.05 + .9*i/(count-1), normalized=True) for i in range(count)]
    return [(point.x, point.y/aspect) for point in points]
