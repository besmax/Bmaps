/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/vector/vector.h>
#include "indexed_roads.hpp"
#include <array>
#include <bit>

namespace {
using namespace mir;
using namespace mir::mvt;

// Leave space for the eight-tile MVT buffer at the maximum child scale.
constexpr int extent = 1 << 23;
constexpr int side = 512;
constexpr size_t limit = 65535;
using Path = std::span<const float>;
using Layers = std::array<std::vector<Path>, 129>;

bool readPaths(Path data, Layers& layers) {
    for (float value : data) if (!(std::abs(value) <= 1048576)) return false;
    while (!data.empty()) {
        if (data.size() < 2) return false;
        int layer = int(data[0]), count = int(data[1]);
        if (!layer || std::abs(layer) > 64 || layer != data[0] || count != data[1] ||
            count < (layer < 0 ? 3 : 2) || size_t(2*count) > data.size()-2) return false;
        layers[layer+64].push_back(data.subspan(2, 2*count));
        data = data.subspan(2+2*count);
    }
    return true;
}

reference::Pixel rgb(uint32_t color) {
    return {uint8_t(color >> 16), uint8_t(color >> 8), uint8_t(color), 255};
}

struct Child {
    int scale, x, y;

    bool visible(Path path, double margin) const {
        double left = (x-margin)/scale, right = (x+1+margin)/scale;
        double top = (y-margin)/scale, bottom = (y+1+margin)/scale;
        bool west = true, east = true, north = true, south = true;
        for (size_t i = 0; i < path.size(); i += 2) {
            west &= path[i] < left;
            east &= path[i] > right;
            north &= path[i+1] < top;
            south &= path[i+1] > bottom;
        }
        return !(west || east || north || south);
    }

    static int outside(Point p) {
        return (p.x < 0) | (p.x > extent) << 1 | (p.y < 0) << 2 | (p.y > extent) << 3;
    }

    bool append(Feature& feature, Path path) const {
        auto coordinate = [&](double value, int offset, int32_t& result) {
            double fixed = std::round((value*scale-offset)*extent);
            if (std::abs(fixed) >= (1 << 30)) return false;
            result = int32_t(fixed);
            return true;
        };
        auto& points = feature.points;
        const auto start = points.size();
        feature.starts.push_back(start);
        for (size_t i = 0; i < path.size(); i += 2) {
            Point p;
            if (!coordinate(path[i], x, p.x) || !coordinate(path[i+1], y, p.y)) return false;
            // A chord entirely outside the same child edge preserves winding
            // inside. Strokes need their original points for expansion.
            if (feature.kind == Kind::polygon && path.size() > 2*512 && points.size() >= start+2 &&
                (outside(p) & outside(points.back()) & outside(points[points.size()-2]))) {
                points.back() = p;
            } else {
                points.push_back(p);
            }
        }
        return feature.kind == Kind::line || points.size()-start >= 3;
    }
};

struct Budget {
    size_t input = 1 << 20;
    size_t points = limit;
    size_t checks = 1 << 22;
};

struct Ring {
    int32_t left = INT32_MAX, top = INT32_MAX, right = INT32_MIN, bottom = INT32_MIN;
    std::span<const Point> path;
    int direction{};

    // The coordinate bound keeps both products and their difference in int64.
    static int turn(Point a, Point b, Point c) {
        int64_t cross = int64_t(b.x-a.x)*(c.y-b.y) - int64_t(b.y-a.y)*(c.x-b.x);
        return (cross > 0) - (cross < 0);
    }

    // The turn at the leftmost extreme gives the winding of a simple ring.
    explicit Ring(std::span<const Point> points) : path(points) {
        for (auto p : points) include(p);
        if (points.front() == points.back()) points = points.first(points.size()-1);
        auto it = std::min_element(points.begin(), points.end(), [](Point a, Point b) {
            return a.x < b.x || (a.x == b.x && a.y < b.y);
        });
        auto a = it == points.begin() ? points.back() : it[-1];
        auto b = it+1 == points.end() ? points.front() : it[1];
        direction = turn(a, *it, b);
    }

    void include(Point p) {
        left = std::min(left, p.x);
        top = std::min(top, p.y);
        right = std::max(right, p.x);
        bottom = std::max(bottom, p.y);
    }

    // A separating edge also detects neighboring buildings sharing a wall.
    bool separates(const Ring& other, Budget& budget) const {
        if (!direction) return false;
        auto a = path.back();
        for (auto b : path) {
            if (a == b) continue;
            if (budget.checks < path.size()+other.path.size()) return false;
            budget.checks -= path.size()+other.path.size();
            if (std::none_of(other.path.begin(), other.path.end(), [&](Point p) { return turn(a,b,p) == direction; }) &&
                std::none_of(path.begin(), path.end(), [&](Point p) { return turn(a,b,p) == -direction; })) return true;
            a = b;
        }
        return false;
    }

    bool cancels(const Ring& other, Budget& budget) const {
        if (direction && direction == other.direction) return false;
        if (left >= other.right || right <= other.left || top >= other.bottom || bottom <= other.top) return false;
        return !separates(other, budget) && !other.separates(*this, budget);
    }
};

// One opaque fill can cover overlapping contours with the same winding.
// Connect opposite rings wherever their interiors could cancel each other.
std::optional<IndexedBatch> fills(const Feature& feature, reference::Pixel color, Budget& budget, size_t triangles) {
    std::vector<Ring> rings;
    for (size_t i = 0; i < feature.starts.size(); ++i) {
        const auto start = feature.starts[i];
        const auto end = i+1 == feature.starts.size() ? feature.points.size() : feature.starts[i+1];
        rings.emplace_back(std::span(feature.points).subspan(start, end-start));
    }

    std::vector<Feature> groups;
    for (size_t first = 0; first < rings.size();) {
        auto& group = groups.emplace_back();
        group.kind = Kind::polygon;
        size_t end = first+1;
        // The interval [first, end) queues the remaining rings in this group.
        while (first < end) {
            const auto& ring = rings[first++];
            group.starts.push_back(group.points.size());
            group.points.insert(group.points.end(), ring.path.begin(), ring.path.end());
            if (rings.size()-end > budget.checks) return {};
            budget.checks -= rings.size()-end;
            for (size_t j = end; j < rings.size(); ++j) {
                if (ring.cancels(rings[j], budget)) std::swap(rings[end++], rings[j]);
            }
        }
        const auto count = group.points.size();
        if (count > budget.checks/count) return {};
        budget.checks -= count*count;
    }
    std::vector<Paint> paints;
    for (const auto& group : groups) paints.push_back({&group,color});
    return indexedFills(paints, extent, {feature.points.size(), 1<<20, triangles});
}

bool paint(IndexedBatch& batch, const std::vector<Path>& paths, Child child,
           reference::Pixel color, double width, Budget& budget) {
    Feature feature;
    feature.kind = width ? Kind::line : Kind::polygon;
    for (auto path : paths) {
        const auto count = path.size()/2;
        if (count > budget.input) return false;
        budget.input -= count;
        if (!child.visible(path, width/(2*side))) continue;
        if (count > budget.points || !child.append(feature, path)) return false;
        budget.points -= count;
    }
    if (feature.points.empty()) return true;
    const auto remaining = limit - batch.indices.size()/3;
    const RoadPaint road{&feature, color, width};
    auto part = width ? indexedRoads({&road,1}, extent, side, {feature.points.size(),1<<20,remaining})
                      : fills(feature, color, budget, remaining);
    if (!part || part->vertices.size() > limit-batch.vertices.size()) return false;
    for (auto index : part->indices) batch.indices.push_back(uint16_t(batch.vertices.size()+index));
    batch.vertices.insert(batch.vertices.end(), part->vertices.begin(), part->vertices.end());
    return true;
}

int write(const IndexedBatch& batch, uint8_t* output, size_t capacity) {
    size_t size = 8 + batch.vertices.size()*12 + batch.indices.size()*2;
    if (size > capacity) return 0;
    auto half = [&](uint16_t value) {
        *output++ = uint8_t(value);
        *output++ = uint8_t(value >> 8);
    };
    auto word = [&](uint32_t value) {
        half(uint16_t(value));
        half(uint16_t(value >> 16));
    };
    word(uint32_t(batch.vertices.size()));
    word(uint32_t(batch.indices.size()));
    for (const auto& v : batch.vertices) {
        word(std::bit_cast<uint32_t>(v.x));
        word(std::bit_cast<uint32_t>(v.y));
        *output++ = v.r;
        *output++ = v.g;
        *output++ = v.b;
        *output++ = v.a;
    }
    for (auto index : batch.indices) half(index);
    return int(size);
}
}

extern "C" int mir_vector_indexed(const float* paths, size_t length, const int32_t* rules, size_t rule_count,
                                  int scale, int x, int y, uint8_t* output, size_t capacity) try {
    if ((!paths && length) || length > 1048576 || !rules || rule_count < 3 || rule_count > 195 ||
        rule_count%3 || scale < 1 || scale > 8 || x < 0 || y < 0 || x >= scale || y >= scale ||
        !output || capacity < 68) return 0;
    Layers layers;
    if (!readPaths({paths,length}, layers)) return 0;
    const auto bg = rgb(rules[0]);
    IndexedBatch batch;
    for (auto p : {Point{0,0}, Point{1,0}, Point{1,1}, Point{0,1}})
        batch.vertices.push_back({float(p.x), float(p.y), 0,0,0,bg.r,bg.g,bg.b,255});
    batch.indices = {0,1,2, 0,2,3};
    Budget budget;
    for (size_t r = 3; r < rule_count; r += 3) {
        int layer = rules[r], width = rules[r+2];
        if (layer < 0 || layer >= 64 || width < 0 || width > 64000) return 0;
        const int match = (layer+1)*(width ? 1 : -1);
        if (!paint(batch, layers[64+match], {scale,x,y}, rgb(rules[r+1]), width/1000., budget)) return 0;
    }
    return write(batch, output, capacity);
} catch (...) { return 0; }
