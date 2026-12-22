# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Pack a local Innsbruck field scene for Mir Lab."""

import gzip
import io
import math
import struct
import sys
import zipfile
from pathlib import Path

import mapbox_vector_tile
import shapely
from PIL import Image, ImageDraw
from shapely.affinity import affine_transform
from shapely.geometry import box, shape

from field_scene import buildings, clean, decode, grid, polygons, solids, trace


def packet(x, y, metres, heights, faces, route, tiles):
    if len(heights) != 37**2 or len(faces) > 7000 or not 2 <= len(route) <= 256 or len(tiles) != 9:
        raise ValueError("Invalid scene dimensions")
    result = bytearray(struct.pack('>4siifii', b'MIR1', x, y, metres, len(faces), len(route)))
    result.extend(struct.pack('>1369f', *heights))
    for a, b, c, color in faces:
        result.extend(struct.pack('>9fI', *a, *b, *c, color))
    for pt in route:
        result.extend(struct.pack('>2f', *pt))
    for tile in tiles:
        result.extend(struct.pack('>i', len(tile)))
        result.extend(tile)
    return bytes(result)


def layers(archive, dem):
    groups = {name: [] for name in ('landcover', 'landuse', 'park', 'water', 'transportation', 'building')}
    for dy in range(3):
        for dx in range(3):
            key = f'14/{8709+dx}/{5743+dy}'
            with Image.open(io.BytesIO(archive.read(f'terrarium/{key}.png'))) as tile:
                if tile.size != (256, 256) or tile.mode != 'RGB':
                    raise ValueError(key)
                dem.paste(tile, (256*dx, 256*dy))
            data = archive.read(f'openfreemap/{key}.pbf')
            if data.startswith(b'\x1f\x8b'):
                data = gzip.decompress(data)
            vector = mapbox_vector_tile.decode(data, default_options={'y_coord_down': True})
            for name, group in groups.items():
                if name not in vector:
                    continue
                scale = 1/(3*vector[name]['extent'])
                for item in vector[name]['features']:
                    geometry = affine_transform(shape(item['geometry']), [scale, 0, 0, scale, dx/3, dy/3])
                    group.append((item['properties'], geometry))
    return groups


def textures(groups):
    base = Image.new("RGB", (2304, 2304), "#ede9db")
    draw = ImageDraw.Draw(base)
    def coords(ring):
        return [(round(x*2304), round(y*2304)) for x, y in ring.coords]

    colors = dict(landcover="#adca99", landuse="#cdddb1", park="#badca4",
                  water="#72bddd", building="#cfbfae")
    for layer, color in colors.items():
        for props, geometry in groups[layer]:
            if layer == 'landuse' and props.get('class') not in ('grass', 'cemetery', 'recreation_ground'):
                continue
            for polygon in polygons(geometry):
                outline = coords(polygon.exterior)
                if not polygon.interiors:
                    draw.polygon(outline, color)
                    continue
                mask = Image.new("1", base.size)
                brush = ImageDraw.Draw(mask)
                brush.polygon(outline, 1)
                for hole in polygon.interiors:
                    brush.polygon(coords(hole), 0)
                base.paste(color, (0, 0, *base.size), mask)
    for props, road in groups['transportation']:
        main = props.get('class') in ('primary', 'secondary', 'trunk', 'motorway')
        for line in getattr(road, 'geoms', [road]):
            if line.geom_type == "LineString":
                draw.line(coords(line), "#ffca76" if main else "#ffffff", 6 if main else 2)
    base = base.resize((1152, 1152), Image.Resampling.LANCZOS)
    for y in range(0, 1152, 384):
        for x in range(0, 1152, 384):
            out = io.BytesIO()
            base.crop((x,y,x+384,y+384)).save(out, format="PNG")
            yield out.getvalue()


def prepare(source, gpx, target):
    metres = 40075016.6856*3/16384 / math.cosh(math.pi*(1-2*5744.5/16384))
    dem = Image.new('RGB', (768, 768))
    with zipfile.ZipFile(source) as archive:
        groups = layers(archive, dem)
    raw = [decode(rgb) for rgb in dem.get_flattened_data()]
    heights = grid(clean(raw, 768, 400, 3200), 768, 37)
    datum = heights[len(heights)//2]
    heights = [h-datum for h in heights]
    bounds = box(0, 0, 1, 1)
    parts = ((props, shapely.make_valid(poly).intersection(bounds)) for props, poly in groups['building'])
    faces = solids(buildings(parts), heights, 37, metres, 7000)

    def project(lon, lat):
        y = (1-math.asinh(math.tan(math.radians(lat)))/math.pi)*8192
        return ((lon+180)*16384/360-8709)/3, (y-5743)/3

    route = trace(Path(gpx).read_bytes(), project, metres)
    data = packet(8709, 5743, metres, heights, faces, route, list(textures(groups)))
    output = Path(target)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_bytes(data)
    print(len(data), 'bytes', metres, 'metres', min(raw), max(raw), 'datum', datum,
          'repaired', sum(not 400 <= v <= 3200 for v in raw), len(faces), 'triangles', len(route), 'points')


if __name__ == '__main__':
    prepare(*sys.argv[1:])
