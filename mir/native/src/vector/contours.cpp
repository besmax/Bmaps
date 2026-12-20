/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/vector/vector.h>
#include <algorithm>
#include <bit>
#include <cmath>
#include <memory>
#include <vector>

namespace {
constexpr int side = 512;
constexpr int samples = 4;
constexpr int grid = side * samples;
struct Point { double x, y; };
using Crossing = int16_t;

int boundary(double value) {
    return static_cast<int>(std::ceil(std::clamp(value - .5, 0., double(grid))));
}

class Scan {
    std::vector<std::vector<Crossing>> rows{grid};
    uint16_t mask[side]{};
    int remaining = 2000000;
    int spans = 32000000;

    bool edge(Point a, Point b) {
        const int winding = a.y < b.y ? 1 : -1;
        if (winding < 0) std::swap(a, b);
        int start = boundary(a.y), end = boundary(b.y);
        if ((remaining -= end - start) < 0) return false;
        for (int i = start; i < end; ++i) {
            double x = a.x + (b.x-a.x) * ((i+.5-a.y)/(b.y-a.y));
            rows[i].push_back(winding*(boundary(x)+1));
        }
        return true;
    }

    bool disk(Point p, double radius) {
        int start = boundary(p.y-radius), end = boundary(p.y+radius);
        if ((remaining -= 2*(end-start)) < 0) return false;
        for (int i = start; i < end; ++i) {
            double dy = i+.5-p.y;
            double dx = std::sqrt(std::max(0., radius*radius-dy*dy));
            rows[i].push_back(-1-boundary(p.x-dx));
            rows[i].push_back(1+boundary(p.x+dx));
        }
        return true;
    }

    bool segment(Point a, Point b, double radius) {
        double x = b.x-a.x, y = b.y-a.y;
        double length = std::hypot(x,y);
        if (length == 0) return true;
        double dx = -y*radius/length, dy = x*radius/length;
        Point p{a.x-dx,a.y-dy}, q{b.x-dx,b.y-dy}, r{b.x+dx,b.y+dy}, s{a.x+dx,a.y+dy};
        return edge(p,q) && edge(q,r) && edge(r,s) && edge(s,p);
    }

public:
    bool add(const float* data, int count, int scale, int x, int y, double radius) {
        auto point = [&](int i) {
            return Point{(data[2*i]*double(scale)-x)*grid, (data[2*i+1]*double(scale)-y)*grid};
        };
        auto first = point(0), last = first;
        if (radius && !disk(first, radius)) return false;
        for (int i = 1; i < count; ++i) {
            auto next = point(i);
            if (radius) {
                if (!segment(last, next, radius) || !disk(next, radius)) return false;
            } else if (!edge(last, next)) return false;
            last = next;
        }
        return radius || edge(last, first);
    }

    bool paint(uint8_t* output, unsigned color) {
        // Four subrows contribute to one output row. Blend only the touched interval.
        for (int y = 0; y < side; ++y) {
            int left = side, right = 0;
            for (int i = y*samples; i < (y+1)*samples; ++i) {
                if (!accumulate(i, left, right)) return false;
            }
            for (int x = left; x < right; ++x) {
                const int i = y*side+x;
                if (!mask[x]) continue;
                int n = std::popcount(mask[x]);
                mask[x] = 0;
                for (int c = 0; c < 3; ++c) {
                    auto& dest = output[i*4+c];
                    int src = (color >> (16-8*c)) & 255;
                    dest = (src*n + dest*(16-n) + 8)/16;
                }
            }
        }
        return true;
    }

private:
    bool accumulate(int i, int& left, int& right) {
        auto& row = rows[i];
        if (row.empty()) return true;
        int start = 0, winding = 0;
        auto cross = [&](int x, int delta) {
            if (!winding) start = x;
            winding += delta;
            if (winding || start == x) return true;
            if ((spans -= x-start) < 0) return false;
            left = std::min(left, start/4);
            right = std::max(right, (x+3)/4);
            int shift = i%4*4;
            auto dest = mask;
            const int stop = std::min(x, (start|3)+1);
            dest[start/4] |= ((1u << (stop-start))-1) << (shift+start%4);
            const uint16_t full = 15u << shift;
            for (int p = stop/4; p < x/4; ++p) dest[p] |= full;
            if (stop < x && x%4) dest[x/4] |= ((1u << (x%4))-1) << shift;
            return true;
        };
        if (row.size() < 64) {
            std::sort(row.begin(), row.end(), [](int a, int b) { return std::abs(a) < std::abs(b); });
            for (int e : row) if (!cross(std::abs(e)-1, e < 0 ? -1 : 1)) return false;
        } else {
            int changes[grid+1]{};
            int low = grid, high = 0;
            for (int e : row) {
                int x = std::abs(e)-1;
                changes[x] += e < 0 ? -1 : 1;
                low = std::min(low, x);
                high = std::max(high, x);
            }
            for (int x = low; x <= high; ++x)
                if (changes[x] && !cross(x, changes[x])) return false;
        }
        row.clear();
        return true;
    }
};
}

extern "C" int mir_vector_render(const float* paths, size_t length, const int32_t* rules, size_t words,
                                 int scale, int x, int y, uint8_t* output, size_t capacity) try {
    if ((!paths && length) || length > 1048576 || !rules || words < 3 || words > 195 || words%3 ||
        !output || capacity != side*side*4 || scale < 1 || scale > 8 || x < 0 || y < 0 || x >= scale || y >= scale) return 0;
    for (size_t i = 0; i < length; ++i) if (!(std::abs(paths[i]) <= 1048576)) return 0;
    for (size_t i = 0; i < length;) {
        if (length-i < 2) return 0;
        int layer = int(paths[i]), count = int(paths[i+1]);
        if (!layer || std::abs(layer)>64 || layer != paths[i] || count != paths[i+1] ||
            count < (layer < 0 ? 3 : 2) || size_t(2*count) > length-i-2) return 0;
        i += 2+2*count;
    }
    for (int i = 0; i < side*side; ++i) {
        for (int c = 0; c < 3; ++c) output[i*4+c] = unsigned(rules[0]) >> (16-8*c);
        output[i*4+3] = 255;
    }
    Scan scan;
    for (size_t r = 3; r < words; r += 3) {
        int layer = rules[r], width = rules[r+2];
        if (layer < 0 || layer >= 64 || width < 0 || width > 64000) return 0;
        int match = (layer+1)*(width ? 1 : -1);
        bool draw = false;
        for (size_t i = 0; i < length;) {
            int count = int(paths[i+1]);
            if (paths[i] == match) {
                if (!scan.add(paths+i+2, count, scale, x, y, width*samples/2000.)) return 0;
                draw = true;
            }
            i += 2+2*count;
        }
        if (draw && !scan.paint(output, rules[r+1])) return 0;
    }
    return 1;
} catch (...) { return 0; }

extern "C" int mir_vector_overview(const float* paths, size_t length, const int32_t* rules, size_t words,
                                   int scale, int x, int y, int step, uint8_t* output, size_t capacity) try {
    if (!output || step < 2 || step > 64 || (step & (step-1))) return 0;
    const int edge = side / step;
    if (capacity != size_t(edge*edge*4)) return 0;
    constexpr size_t bytes = side*side*4;
    auto pixels = std::make_unique_for_overwrite<uint8_t[]>(bytes);
    if (!mir_vector_render(paths, length, rules, words, scale, x, y, pixels.get(), bytes)) return 0;
    const unsigned area = step*step;
    for (int row = 0; row < side; row += step) {
        for (int col = 0; col < side; col += step) {
            unsigned r = area/2, g = area/2, b = area/2;
            for (int dy = 0; dy < step; ++dy) {
                const auto* src = pixels.get() + ((row+dy)*side+col)*4;
                for (int dx = 0; dx < step; ++dx, src += 4) {
                    r += src[0];
                    g += src[1];
                    b += src[2];
                }
            }
            *output++ = r/area;
            *output++ = g/area;
            *output++ = b/area;
            *output++ = 255;
        }
    }
    return 1;
} catch (...) { return 0; }
