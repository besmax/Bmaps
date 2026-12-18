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

    bool append(Feature& feature, Path path) const {
        auto coordinate = [&](double value, int offset, int32_t& result) {
            double fixed = std::round((value*scale-offset)*extent);
            if (std::abs(fixed) >= (1 << 30)) return false;
            result = int32_t(fixed);
            return true;
        };
        feature.starts.push_back(feature.points.size());
        for (size_t i = 0; i < path.size(); i += 2) {
            auto& p = feature.points.emplace_back();
            if (!coordinate(path[i], x, p.x) || !coordinate(path[i+1], y, p.y)) return false;
        }
        return true;
    }
};

struct Budget {
    size_t input = 1 << 20;
    size_t points = limit;
    size_t checks = 1 << 22;
    size_t bodies = (limit-4)/4;
};

struct Edge {
    LocalPoint a, b;
    size_t contour;
    int direction;

    double x(double y) const {
        return std::lerp(a.x, b.x, (y-a.y)/(b.y-a.y));
    }
};

std::vector<Edge> edgesFor(const Feature& feature) {
    std::vector<Edge> edges;
    auto local = [](Point p) { return LocalPoint{double(p.x)/extent, double(p.y)/extent}; };
    for (size_t i = 0; i < feature.starts.size(); ++i) {
        size_t end = i+1 == feature.starts.size() ? feature.points.size() : feature.starts[i+1];
        auto a = local(feature.points[end-1]);
        for (size_t j = feature.starts[i]; j < end; ++j) {
            auto b = local(feature.points[j]);
            if (std::min(a.y,b.y) < 1 && std::max(a.y,b.y) > 0) {
                if (a.y < b.y) edges.push_back({a,b,i,1});
                if (b.y < a.y) edges.push_back({b,a,i,-1});
            }
            a = b;
        }
    }
    std::sort(edges.begin(), edges.end(), [](const Edge& a, const Edge& b) { return a.a.y < b.a.y; });
    return edges;
}

// Between rows the ordering of directed edges and all clipping decisions are fixed.
bool splitRows(const std::vector<Edge>& edges, std::vector<double>& rows, Budget& budget) {
    for (size_t i = 0; i < edges.size(); ++i) {
        const auto& edge = edges[i];
        double top = std::max(0.,edge.a.y), bottom = std::min(1.,edge.b.y);
        rows.push_back(top);
        rows.push_back(bottom);
        for (double x : {0.,1.}) {
            if (x <= std::min(edge.a.x,edge.b.x) || x >= std::max(edge.a.x,edge.b.x)) continue;
            const auto y = std::lerp(edge.a.y,edge.b.y,(x-edge.a.x)/(edge.b.x-edge.a.x));
            if (y > top && y < bottom) rows.push_back(y);
        }
        for (size_t j = i+1; j < edges.size() && edges[j].a.y < bottom; ++j) {
            if (!budget.checks) return false;
            --budget.checks;
            const auto& other = edges[j];
            if (std::max(edge.a.x,edge.b.x) <= std::min(other.a.x,other.b.x) ||
                std::max(other.a.x,other.b.x) <= std::min(edge.a.x,edge.b.x)) continue;
            double lo = std::max(top,other.a.y), hi = std::min(bottom,other.b.y);
            double a = edge.x(lo)-other.x(lo), b = edge.x(hi)-other.x(hi);
            if (a*b >= 0) continue;
            if (edge.contour == other.contour || rows.size() >= 4*limit) return false;
            rows.push_back(std::lerp(lo,hi,a/(a-b)));
        }
    }
    std::sort(rows.begin(), rows.end());
    rows.erase(std::unique(rows.begin(), rows.end()), rows.end());
    return true;
}

struct Strip {
    size_t left, right;
    double top, bottom;
    size_t next = SIZE_MAX;
    bool linked = false;
};

bool sweep(const std::vector<Edge>& edges, const std::vector<double>& rows, Budget& budget,
           std::vector<Strip>& strips) {
    std::vector<size_t> active;
    std::vector<size_t> lastLeft(edges.size()+1, SIZE_MAX), lastRight(edges.size()+1, SIZE_MAX);
    auto boundary = [&](size_t i, double y, float side) {
        return i == edges.size() ? side : float(std::clamp(edges[i].x(y),0.,1.));
    };
    std::vector<std::pair<double,size_t>> crossings;
    size_t next = 0;
    for (size_t row = 1; row < rows.size(); ++row) {
        const auto top = rows[row-1], bottom = rows[row];
        while (next < edges.size() && edges[next].a.y <= top) active.push_back(next++);
        if (active.size() > budget.checks) return false;
        budget.checks -= active.size();
        std::erase_if(active, [&](size_t i) { return edges[i].b.y <= top; });
        crossings.clear();
        for (auto i : active) crossings.emplace_back(edges[i].x((top+bottom)/2), i);
        std::sort(crossings.begin(), crossings.end());
        int winding = 0;
        size_t left = 0;
        double start = 0;
        for (auto [x,i] : crossings) {
            if (!winding) {
                start = std::max(x,0.);
                left = x < 0 ? edges.size() : i;
            }
            winding += edges[i].direction;
            if (winding || std::min(x,1.) <= start) continue;
            size_t right = x > 1 ? edges.size() : i;
            // Events on unrelated contours must not subdivide a long straight strip.
            const auto prior = lastLeft[left];
            if (prior != SIZE_MAX && strips[prior].bottom == top && strips[prior].right == right) {
                strips[prior].bottom = bottom;
                continue;
            }
            if (strips.size() >= limit) return false;
            Strip strip{left,right,top,bottom};
            for (auto index : {prior, lastRight[right]}) {
                if (index == SIZE_MAX) continue;
                auto& prev = strips[index];
                if (prev.bottom != top || prev.next != SIZE_MAX) continue;
                auto l = boundary(left,top,0), r = boundary(right,top,1);
                if (l >= r || l != boundary(prev.left,top,0) || r != boundary(prev.right,top,1)) continue;
                prev.next = strips.size();
                strip.linked = true;
                break;
            }
            lastLeft[left] = lastRight[right] = strips.size();
            strips.push_back(strip);
        }
        if (winding) return false;
    }
    return true;
}

std::optional<IndexedBatch> fills(const Feature& feature, reference::Pixel color, Budget& budget, size_t triangles) {
    if (feature.starts.size() == 1 && feature.points.size() <= 512) {
        const Paint paint{&feature,color};
        return indexedFills({&paint,1}, extent, {feature.points.size(), 1<<20, triangles});
    }
    const auto edges = edgesFor(feature);
    std::vector<double> rows;
    std::vector<Strip> strips;
    if (!splitRows(edges, rows, budget) || !sweep(edges, rows, budget, strips)) return {};
    IndexedBatch batch;
    std::map<std::pair<float,float>,uint16_t> indices;
    auto vertex = [&](float x, float y) {
        auto [it, added] = indices.try_emplace({x,y}, batch.vertices.size());
        if (added) batch.vertices.push_back({x,y,0,0,0,color.r,color.g,color.b,255});
        return it->second;
    };
    auto clipped = [&](size_t i, double y, float boundary) {
        return i == edges.size() ? boundary : float(std::clamp(edges[i].x(y),0.,1.));
    };
    // Each connected strip chain is y-monotone. Keep its untriangulated
    // corners on a stack. Continuing edges need no intermediate vertices.
    std::vector<uint16_t> stack;
    bool right = false;
    auto corner = [&](uint16_t index, bool onRight) {
        if (!stack.empty() && stack.back() == index) return;
        auto last = stack.empty() ? index : stack.back();
        while (stack.size() >= 2) {
            auto a = stack[stack.size()-2], b = stack.back();
            if (!right) std::swap(a,b);
            const auto& p = batch.vertices[a];
            const auto& q = batch.vertices[b];
            const auto& r = batch.vertices[index];
            double area = (double(q.x)-p.x)*(double(r.y)-p.y) - (double(q.y)-p.y)*(double(r.x)-p.x);
            if (area <= 0 && right == onRight) break;
            if (area > 0) batch.indices.insert(batch.indices.end(), {a,b,index});
            stack.pop_back();
        }
        if (right != onRight && !stack.empty()) stack.back() = last;
        stack.push_back(index);
        right = onRight;
    };
    for (size_t i = 0; i < strips.size(); ++i) {
        if (strips[i].linked) continue;
        stack.clear();
        const auto top = strips[i].top;
        corner(vertex(clipped(strips[i].left,top,0), top),false);
        corner(vertex(clipped(strips[i].right,top,1), top),true);
        for (auto j = i; j != SIZE_MAX; j = strips[j].next) {
            const auto& strip = strips[j];
            const auto y = strip.bottom;
            if (strip.next == SIZE_MAX || strips[strip.next].left != strip.left)
                corner(vertex(clipped(strip.left,y,0), y),false);
            if (strip.next == SIZE_MAX || strips[strip.next].right != strip.right)
                corner(vertex(clipped(strip.right,y,1), y),true);
            if (batch.vertices.size() > limit || batch.indices.size()/3 > triangles) return {};
        }
    }
    return batch;
}

bool prepare(Feature& feature, const std::vector<Path>& paths, Child child, double width, Budget& budget) {
    feature.kind = width ? Kind::line : Kind::polygon;
    const double radius = width/(2*side);
    auto interior = [margin = radius*extent](Point p) {
        return p.x >= margin && p.x <= extent-margin && p.y >= margin && p.y <= extent-margin;
    };
    for (auto path : paths) {
        const auto count = path.size()/2;
        if (count > budget.input) return false;
        budget.input -= count;
        if (!child.visible(path, radius)) continue;
        if (count > budget.points || !child.append(feature, path)) return false;
        budget.points -= count;
        // Every unclipped segment body needs four vertices before caps and joins.
        // Reject impossible tiles before tessellating any of their fill layers.
        if (!width) continue;
        for (size_t j = feature.starts.back()+1; j < feature.points.size(); ++j) {
            auto a = feature.points[j-1], b = feature.points[j];
            if (a == b || !interior(a) || !interior(b)) continue;
            if (!budget.bodies) return false;
            --budget.bodies;
        }
    }
    return true;
}

bool paint(IndexedBatch& batch, const Feature& feature, reference::Pixel color, double width, Budget& budget) {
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
    std::vector<Feature> features(rule_count/3-1);
    for (size_t r = 3; r < rule_count; r += 3) {
        int layer = rules[r], width = rules[r+2];
        if (layer < 0 || layer >= 64 || width < 0 || width > 64000) return 0;
        const int match = (layer+1)*(width ? 1 : -1);
        if (!prepare(features[r/3-1], layers[64+match], {scale,x,y}, width/1000., budget)) return 0;
    }
    for (size_t r = 3; r < rule_count; r += 3) {
        if (!paint(batch, features[r/3-1], rgb(rules[r+1]), rules[r+2]/1000., budget)) return 0;
    }
    return write(batch, output, capacity);
} catch (...) { return 0; }
