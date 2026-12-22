# SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
# Required Notice: Copyright (c) 2026 Maksim Bespalov.
# Required Notice: Bmaps — https://github.com/besmax/Bmaps
# License: https://polyformproject.org/licenses/noncommercial/1.0.0
# Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

"""Pack a local vector and terrain scene for Mir Lab."""

import io
import math
import struct
import argparse
import re
import zipfile
from pathlib import Path

from PIL import Image, ImageDraw

from field_scene import decode, grid, polygons, trace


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


def vector_packet(level, x, y, columns, rows, width, height, samples, route, tiles):
    if not (0 <= level <= 27 and 0 < columns <= 64 and 0 < rows <= 64 and
            0 <= x <= 2**level-columns and 0 <= y <= 2**level-rows and
            2 <= width <= 65 and 2 <= height <= 65 and len(samples) == width*height and
            len(tiles) == columns*rows <= 256 and (not route or 2 <= len(route) <= 256)):
        raise ValueError("Invalid scene bounds")
    data = bytearray(struct.pack('>4s8i', b'MIR2', level,x,y,columns,rows,width,height,len(route)))
    data.extend(struct.pack(f'>{len(samples)}f', *samples))
    for point in route:
        data.extend(struct.pack('>2f', *point))
    for tile in tiles:
        if not 0 < len(tile) <= 2*1024*1024:
            raise ValueError("Invalid vector tile size")
        data.extend(struct.pack('>i', len(tile)))
        data.extend(tile)
    return bytes(data)


def index_scene(output, title):
    if not re.fullmatch(r'[A-Za-z0-9_-]+[.]bin', output.name) or not title.strip() or any(c in title for c in '\n\r\t'):
        raise ValueError("Invalid local scene name")
    catalog = output.with_name("catalog.txt")
    entries = {}
    if catalog.exists():
        for line in catalog.read_text().splitlines():
            name, _, old = line.partition('\t')
            if re.fullmatch(r'[A-Za-z0-9_-]+[.]bin', name) and output.with_name(name).is_file():
                entries[name] = old
    entries[output.name] = title
    catalog.write_text(''.join(f'{name}\t{entries[name]}\n' for name in sorted(entries)))


def prepare(source, gpx, target, level, x, y, columns, rows, title):
    side = 2**level
    if not (0 <= level <= 27 and 1 <= columns <= 8 and 1 <= rows <= 8 and
            0 <= x <= side-columns and 0 <= y <= side-rows):
        raise ValueError("Invalid local mosaic")
    metres = 40075016.6856*columns/side / math.cosh(math.pi*(1-2*(y+rows/2)/side))
    tiles = []
    dem = Image.new("RGB", (columns*256, rows*256))
    with zipfile.ZipFile(source) as archive:
        for dy in range(rows):
            for dx in range(columns):
                key = f'{level}/{x+dx}/{y+dy}'
                tiles.append(archive.read(f'openfreemap/{key}.pbf'))
                with Image.open(io.BytesIO(archive.read(f'terrarium/{key}.png'))) as tile:
                    if tile.size != (256,256) or tile.mode != 'RGB':
                        raise ValueError(key)
                    dem.paste(tile, (dx*256,dy*256))
    step = min(16, 64//max(columns,rows))
    width, height = columns*step+1, rows*step+1
    raw = [decode(rgb) for rgb in dem.get_flattened_data()]
    heights = grid(raw, dem.width, width, dem.height, height)
    if any(not -12000 <= h <= 10000 for h in heights):
        raise ValueError("Missing or invalid DEM samples")
    datum = heights[len(heights)//2]
    heights = [h-datum for h in heights]

    def project(lon, lat):
        row = (1-math.asinh(math.tan(math.radians(lat)))/math.pi)*side/2
        return ((lon+180)*side/360-x)/columns, (row-y)/rows

    route = trace(Path(gpx).read_bytes(), project, metres, rows/columns) if gpx != '-' else []
    data = vector_packet(level,x,y,columns,rows,width,height,heights,route,tiles)
    output = Path(target)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_bytes(data)
    index_scene(output, title or output.stem)
    print(len(data), 'bytes', metres, 'metres', len(tiles), 'MVT tiles', width, height, len(route), 'points')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    for argument in ('source','gpx','target'):
        parser.add_argument(argument)
    parser.add_argument('area', type=int, nargs=5, help="zoom x y columns rows")
    parser.add_argument('--title')
    args = parser.parse_args()
    prepare(args.source,args.gpx,args.target,*args.area,args.title)
