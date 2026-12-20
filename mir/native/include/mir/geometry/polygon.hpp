/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include <mir/markers/placed_symbol.hpp>

#include <algorithm>
#include <cmath>
#include <cstddef>
#include <optional>
#include <set>
#include <span>
#include <vector>

namespace mir {

struct Polygon {
    SymbolId id;
    std::vector<std::vector<LocalPoint>> rings;
    double fillAlpha{1}, strokeWidth{}, strokeAlpha{1};
    /// Interpret rings as open paths with butt caps. Requires zero fill alpha.
    bool openPaths{};
    /// Use the nonzero winding rule for directed rings such as vector tile contours.
    bool nonzeroFill{};
};

enum class PolygonPart { Fill, Stroke };

struct PolygonTriangle {
    LocalPoint a, b, c;
    SymbolId id;
    PolygonPart part;
    double alpha;
};

/// Owns clipped fill and stroke triangles tagged with their source IDs. Picking tests the
/// last drawn triangle first, preserving overlap order.
class PolygonMesh {
public:
    /// Maximum input vertices per ordered mesh, across all shapes.
    static constexpr std::size_t maxPoints = 1024;

    /// Unspent edge tests for a subsequent batch in the same frame.
    [[nodiscard]] std::size_t remainingEdges() const { return remaining_; }

    /// Check a single shape before including it in a batch with unrelated features.
    [[nodiscard]] static bool supportsShape(const Polygon& polygon) {
        auto remaining = maxPoints;
        return valid(polygon, remaining);
    }

    /// Unique IDs in back-to-front order, in local pixels. Even-odd fill precedes
    /// a centered bevel stroke. Simple, disjoint boundaries may nest in either
    /// winding and repeat the first point once. Invalid or over-budget batches fail atomically.
    [[nodiscard]] static std::optional<PolygonMesh> make(std::span<const Polygon> polygons,
                                                         SymbolBox viewport, std::size_t edgeBudget = 1u << 20) {
        if (!viewport.valid() || !bounded({viewport.left, viewport.top}) ||
            !bounded({viewport.right, viewport.bottom}) || polygons.size() > maxPoints / 2) return {};

        PolygonMesh mesh;
        mesh.remaining_ = edgeBudget;
        std::set<SymbolId> ids;
        std::size_t remaining = maxPoints;
        for (const auto& polygon : polygons) {
            if (!ids.insert(polygon.id).second || !valid(polygon, remaining)) return {};
            if (polygon.fillAlpha > 0 &&
                !mesh.draw(polygon, viewport, PolygonPart::Fill, polygon.fillAlpha)) return {};
            if (polygon.strokeAlpha > 0 && polygon.strokeWidth > 0 &&
                !mesh.draw(polygon, viewport, PolygonPart::Stroke, polygon.strokeAlpha)) return {};
        }
        return mesh;
    }

    [[nodiscard]] const std::vector<PolygonTriangle>& triangles() const { return triangles_; }

    /// Keep this converted mesh for both the RGBA8 draw and its picks.
    [[nodiscard]] PolygonMesh forRaster() const {
        PolygonMesh mesh;
        const auto vertex = [](LocalPoint p) { return LocalPoint{float(p.x), float(p.y)}; };
        for (auto t : triangles_) {
            const auto opacity = std::lround(255 * t.alpha);
            if (!opacity) continue;
            t.alpha = opacity / 255.;
            t.a = vertex(t.a);
            t.b = vertex(t.b);
            t.c = vertex(t.c);
            if (cross(t.a, t.b, t.c) > 0) mesh.triangles_.push_back(t);
        }
        return mesh;
    }

    /// Test a positive-winding triangle using the same edge ownership as mesh picking.
    [[nodiscard]] static bool contains(LocalPoint a, LocalPoint b, LocalPoint c, LocalPoint p) {
        return bounded(p) && cross(a, b, c) > 0 && covers(a, b, p) && covers(b, c, p) && covers(c, a, p);
    }

    [[nodiscard]] std::optional<SymbolId> pick(LocalPoint p) const {
        if (!bounded(p)) return {};
        for (auto it = triangles_.rbegin(); it != triangles_.rend(); ++it) {
            if (covers(it->a, it->b, p) && covers(it->b, it->c, p) && covers(it->c, it->a, p))
                return it->id;
        }
        return {};
    }

private:
    static constexpr std::size_t maxPolygonPoints = 512;
    static constexpr std::size_t maxRows = 8192, maxTriangles = 32768;
    static constexpr double maxCoordinate = 16777216;
    std::vector<PolygonTriangle> triangles_;

    static bool bounded(LocalPoint p) {
        return std::abs(p.x) <= maxCoordinate && std::abs(p.y) <= maxCoordinate;
    }

    static double cross(LocalPoint a, LocalPoint b, LocalPoint p) {
        // Recover the rounded product's residual so a shared endpoint stays on the edge.
        const double dy = b.y - a.y, dx = p.x - a.x;
        const double product = dy * dx;
        return std::fma(b.x - a.x, p.y - a.y, -product) - std::fma(dy, dx, -product);
    }

    // Evaluate shared edges in a common direction so exactly one triangle owns a tie.
    static bool covers(LocalPoint a, LocalPoint b, LocalPoint p) {
        if (a.y == b.y) return a.x < b.x ? p.y >= a.y : p.y < a.y;
        return a.y < b.y ? cross(a,b,p) > 0 : cross(b,a,p) <= 0;
    }

    struct Segment {
        LocalPoint a, b;
    };

    static bool intersects(Segment s, Segment t) {
        const auto apart = [](double a, double b, double c, double d) {
            return std::max(a,b) < std::min(c,d) || std::max(c,d) < std::min(a,b);
        };
        if (apart(s.a.x,s.b.x,t.a.x,t.b.x) || apart(s.a.y,s.b.y,t.a.y,t.b.y)) return false;
        const auto separates = [](Segment line, Segment points) {
            const double a = cross(line.a, line.b, points.a), b = cross(line.a, line.b, points.b);
            return (a < 0 && b < 0) || (a > 0 && b > 0);
        };
        return !separates(s,t) && !separates(t,s);
    }

    using Ring = std::span<const LocalPoint>;

    static Ring openRing(Ring points) {
        return points.front() == points.back() ? points.first(points.size()-1) : points;
    }

    static bool simple(Ring ring, std::vector<Segment>& edges) {
        if (ring.size() < 3) return false;
        const auto start = edges.size();
        if (!std::all_of(ring.begin(), ring.end(), bounded)) return false;
        LocalPoint previous = ring.back();
        for (std::size_t i = 0; i < ring.size(); ++i) {
            const auto a = ring[i], b = ring[(i+1) % ring.size()];
            if (a == b) return false;
            if (cross(previous,a,b) == 0 &&
                (previous.x-a.x)*(b.x-a.x) + (previous.y-a.y)*(b.y-a.y) >= 0) return false;
            for (std::size_t j = 0; j < edges.size(); ++j) {
                if (j >= start && (j+1 == edges.size() || (j == start && i+1 == ring.size()))) continue;
                if (intersects(edges[j], {a,b})) return false;
            }
            edges.push_back({a,b});
            previous = a;
        }
        return true;
    }

    static bool valid(const Polygon& polygon, std::size_t& remaining) {
        const auto alpha = [](double a) { return a >= 0 && a <= 1; };
        if (!alpha(polygon.fillAlpha) || !alpha(polygon.strokeAlpha) ||
            !(polygon.strokeWidth >= 0 && polygon.strokeWidth <= maxCoordinate) ||
            polygon.rings.empty() || polygon.rings.size() > maxPolygonPoints / 2) return false;
        const auto budget = std::min(maxPolygonPoints, remaining);
        std::size_t used = 0;
        std::vector<Segment> edges;
        for (const auto& points : polygon.rings) {
            if (points.size() > budget - used) return false;
            if (polygon.openPaths) {
                if (polygon.fillAlpha != 0 || points.size() < 2 ||
                    !std::all_of(points.begin(), points.end(), bounded) ||
                    std::adjacent_find(points.begin(), points.end()) != points.end()) return false;
            } else if (points.size() < 3 || !simple(openRing(points), edges)) {
                return false;
            }
            used += points.size();
        }
        remaining -= used;
        return true;
    }

    struct Edge {
        LocalPoint top, bottom;
        int direction;

        double x(double y) const {
            return std::lerp(top.x, bottom.x, (y-top.y)/(bottom.y-top.y));
        }
    };

    static void add(std::vector<Edge>& edges, LocalPoint a, LocalPoint b) {
        if (a.y < b.y) edges.push_back({a,b,1});
        if (a.y > b.y) edges.push_back({b,a,-1});
    }

    static LocalPoint normal(LocalPoint a, LocalPoint b, double radius) {
        const double dx = b.x-a.x, dy = b.y-a.y;
        const double length = std::hypot(dx,dy);
        return {-dy/length*radius, dx/length*radius};
    }

    // Give all segment quads and outer bevels the same winding. Their union
    // blends once, including at acute turns and where thick strokes overlap.
    static void stroke(std::vector<Edge>& edges, Ring ring, double radius, bool open) {
        auto a = open ? ring.front() : ring.back();
        auto previous = open ? LocalPoint{} : normal(ring[ring.size()-2], a, radius);
        if (open) ring = ring.subspan(1);
        for (auto b : ring) {
            const auto n = normal(a,b,radius);
            const LocalPoint left{a.x+n.x, a.y+n.y}, right{a.x-n.x, a.y-n.y};
            const LocalPoint endLeft{b.x+n.x, b.y+n.y}, endRight{b.x-n.x, b.y-n.y};
            add(edges, left, right);
            add(edges, right, endRight);
            add(edges, endRight, endLeft);
            add(edges, endLeft, left);

            const bool positive = previous.x*n.y > previous.y*n.x;
            const LocalPoint from = positive ? LocalPoint{a.x-previous.x, a.y-previous.y} : left;
            const LocalPoint to = positive ? right : LocalPoint{a.x+previous.x, a.y+previous.y};
            if (cross(a, from, to) > 0) {
                add(edges, a, from);
                add(edges, from, to);
                add(edges, to, a);
            }
            previous = n;
            a = b;
        }
    }

    static void splitIntersection(const Edge& edge, const Edge& other, double top,
                                  double bottom, std::vector<double>& rows) {
        const double lo = std::max(top, other.top.y), hi = std::min(bottom, other.bottom.y);
        if (lo >= hi) return;
        const double d0 = edge.x(lo) - other.x(lo), d1 = edge.x(hi) - other.x(hi);
        if ((d0 < 0 && d1 > 0) || (d0 > 0 && d1 < 0))
            rows.push_back(std::lerp(lo, hi, d0 / (d0 - d1)));
    }

    // Between consecutive rows the edge order and all clipping decisions are fixed.
    std::size_t remaining_{};

    bool splitRows(const std::vector<Edge>& edges, SymbolBox box, bool unionStroke,
                          std::vector<double>& rows) {
        rows = {box.top, box.bottom};
        for (std::size_t i = 0; i < edges.size(); ++i) {
            const auto& edge = edges[i];
            const double top = std::max(edge.top.y, box.top);
            const double bottom = std::min(edge.bottom.y, box.bottom);
            if (top >= bottom) continue;
            rows.push_back(top);
            rows.push_back(bottom);
            for (double x : {box.left, box.right}) {
                if (x > std::min(edge.top.x,edge.bottom.x) && x < std::max(edge.top.x,edge.bottom.x)) {
                    const double y = std::lerp(edge.top.y, edge.bottom.y,
                                               (x-edge.top.x)/(edge.bottom.x-edge.top.x));
                    if (y > top && y < bottom) rows.push_back(y);
                }
            }
            if (!unionStroke) continue;
            for (std::size_t j = 0; j < i; ++j) {
                if (!remaining_) return false;
                --remaining_;
                if (edges[j].bottom.y <= top || edges[j].top.y >= bottom) continue;
                splitIntersection(edge, edges[j], top, bottom, rows);
                if (rows.size() > 4*maxRows) return false;
            }
        }
        std::sort(rows.begin(), rows.end());
        rows.erase(std::unique(rows.begin(), rows.end()), rows.end());
        return rows.size() <= maxRows;
    }

    struct Crossing {
        double top, bottom;
        int direction;
    };

    struct Paint {
        SymbolId id;
        PolygonPart part;
        double alpha;
        bool nonzero;
    };

    bool band(const std::vector<Edge>& edges, SymbolBox box, double top, double bottom,
              std::vector<Crossing>& crossings, Paint paint) {
        crossings.clear();
        for (const auto& edge : edges) {
            if (edge.top.y <= top && edge.bottom.y >= bottom)
                crossings.push_back({edge.x(top), edge.x(bottom), edge.direction});
        }
        std::sort(crossings.begin(), crossings.end(), [](Crossing a, Crossing b) {
            return a.top + a.bottom < b.top + b.bottom;
        });
        int winding = 0;
        Crossing start{};
        const auto clip = [&](double x) { return std::clamp(x, box.left, box.right); };
        for (const auto& end : crossings) {
            if (winding == 0) start = end;
            if (paint.part == PolygonPart::Fill && !paint.nonzero) winding ^= 1;
            else winding += end.direction;
            if (winding != 0) continue;
            const LocalPoint a{clip(start.top),top}, b{clip(end.top),top};
            const LocalPoint c{clip(end.bottom),bottom}, d{clip(start.bottom),bottom};
            const std::size_t count = (a.x < b.x) + (d.x < c.x);
            if (triangles_.size() + count > maxTriangles) return false;
            if (a.x < b.x) triangles_.push_back({a, b, c, paint.id, paint.part, paint.alpha});
            if (d.x < c.x) triangles_.push_back({a, c, d, paint.id, paint.part, paint.alpha});
        }
        return winding == 0;
    }

    bool draw(const Polygon& polygon, SymbolBox box, PolygonPart part, double alpha) {
        std::vector<Edge> edges;
        for (const auto& points : polygon.rings) {
            const auto ring = polygon.openPaths ? Ring(points) : openRing(points);
            if (part == PolygonPart::Stroke) {
                stroke(edges, ring, polygon.strokeWidth / 2, polygon.openPaths);
            } else {
                auto a = ring.back();
                for (auto b : ring) {
                    add(edges,a,b);
                    a = b;
                }
            }
        }
        std::vector<double> rows;
        if (!splitRows(edges, box, part == PolygonPart::Stroke, rows)) return false;
        std::vector<Crossing> crossings;
        for (std::size_t i = 1; i < rows.size(); ++i) {
            if (edges.size() > remaining_) return false;
            remaining_ -= edges.size();
            if (!band(edges, box, rows[i-1], rows[i], crossings, {polygon.id, part, alpha, polygon.nonzeroFill}))
                return false;
        }
        return true;
    }
};

} // namespace mir
