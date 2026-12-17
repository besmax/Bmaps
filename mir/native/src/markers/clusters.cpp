/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/markers/clusters.h>

#include <algorithm>
#include <bit>
#include <cmath>
#include <map>
#include <memory>
#include <set>
#include <vector>

namespace {

using Point = mir_cluster_point;
using Catalog = std::map<int64_t, Point>;

// A compressed binary trie orders points by exclusion, group, interleaved plane
// coordinates, then ID. Only differing bits allocate nodes (also for coincident points).
constexpr int groupBit = 1, coordBit = 65, idBit = 193, leafBit = 257;
constexpr uint64_t signBit = uint64_t{1} << 63;

uint64_t coordinate(double v) {
    auto bits = std::bit_cast<uint64_t>(v == 0 ? 0.0 : v);
    return bits & signBit ? ~bits : bits ^ signBit;
}

int firstDifference(const Point& a, const Point& b) {
    if ((a.flags == 0) != (b.flags == 0)) return 0;
    if (a.group != b.group) return groupBit + std::countl_zero(uint64_t(a.group) ^ uint64_t(b.group));
    const auto x = coordinate(a.x) ^ coordinate(b.x);
    const auto y = coordinate(a.y) ^ coordinate(b.y);
    if (x || y) return coordBit + std::min(2 * std::countl_zero(x), 2 * std::countl_zero(y) + 1);
    return idBit + std::countl_zero(uint64_t(a.id) ^ uint64_t(b.id));
}

bool rightSide(const Point& p, int bit) {
    if (bit == 0) return p.flags != 0;
    if (bit < coordBit) return (uint64_t(p.group) >> (63 - (bit - groupBit))) & 1;
    if (bit < idBit) {
        const int axisBit = bit - coordBit;
        return (coordinate(axisBit % 2 ? p.y : p.x) >> (63 - axisBit / 2)) & 1;
    }
    return (uint64_t(p.id) >> (63 - (bit - idBit))) & 1;
}

struct Box {
    double left, top, right, bottom;

    bool contains(double x, double y) const {
        return x >= left && x <= right && y >= top && y <= bottom;
    }

    bool intersects(const Box& b) const {
        return right >= b.left && b.right >= left && bottom >= b.top && b.bottom >= top;
    }
};

struct Node;
using Tree = std::shared_ptr<const Node>;

struct Node {
    Point first;
    int bit;
    size_t count;
    Box bounds;
    double x, y;
    Tree left, right;

    explicit Node(const Point& p)
        : first(p), bit(leafBit), count(1), bounds{p.x, p.y, p.x, p.y}, x(p.x), y(p.y) {}

    Node(int split, const Tree& a, const Tree& b)
        : first(a->first), bit(split), count(a->count + b->count),
          bounds{std::min(a->bounds.left, b->bounds.left), std::min(a->bounds.top, b->bounds.top),
                 std::max(a->bounds.right, b->bounds.right), std::max(a->bounds.bottom, b->bounds.bottom)},
          x(std::lerp(a->x, b->x, double(b->count) / count)),
          y(std::lerp(a->y, b->y, double(b->count) / count)), left(a), right(b) {}
};

using Iterator = std::vector<Point>::const_iterator;
Tree build(Iterator begin, Iterator end) {
    if (begin == end) return {};
    if (end - begin == 1) return std::make_shared<Node>(*begin);
    int bit = firstDifference(*begin, end[-1]);
    auto middle = std::partition_point(begin, end, [bit](const Point& p) { return !rightSide(p, bit); });
    return std::make_shared<Node>(bit, build(begin, middle), build(middle, end));
}

Tree insert(const Tree& tree, const Tree& leaf) {
    if (!tree) return leaf;
    int bit = firstDifference(tree->first, leaf->first);
    if (bit < tree->bit) {
        if (rightSide(leaf->first, bit)) return std::make_shared<Node>(bit, tree, leaf);
        return std::make_shared<Node>(bit, leaf, tree);
    }
    if (rightSide(leaf->first, tree->bit))
        return std::make_shared<Node>(tree->bit, tree->left, insert(tree->right, leaf));
    return std::make_shared<Node>(tree->bit, insert(tree->left, leaf), tree->right);
}

// Path copying leaves other branches (and previously returned results) intact.
Tree erase(const Tree& tree, const Point& p) {
    if (tree->bit == leafBit) return {};
    if (rightSide(p, tree->bit)) {
        auto updated = erase(tree->right, p);
        return updated ? std::make_shared<Node>(tree->bit, tree->left, updated) : tree->left;
    }
    auto updated = erase(tree->left, p);
    return updated ? std::make_shared<Node>(tree->bit, updated, tree->right) : tree->right;
}

bool valid(const Point& p) {
    return std::isfinite(p.x) && std::isfinite(p.y) &&
           !(p.flags & ~(MIR_CLUSTER_NEVER | MIR_CLUSTER_NAVIGATION | MIR_CLUSTER_SELECTED));
}

double pixels(double high, double low, double scale) {
    double difference = high - low;
    return std::isfinite(difference) ? difference / scale : high / scale - low / scale;
}

} // namespace

struct mir_clusters {
    Tree root;
    Catalog catalog;
};

struct mir_cluster_result {
    std::vector<mir_cluster_item> items;
    std::vector<Tree> nodes;
};

namespace {

struct Query {
    const Catalog& catalog;
    Box window;
    double sx, sy, diameter;
    mir_cluster_result& result;

    void visit(const Tree& tree) const {
        if (!tree || !window.intersects(tree->bounds)) return;
        const auto& b = tree->bounds;
        if (tree->bit != leafBit) {
            if (tree->bit < coordBit || tree->first.flags ||
                std::hypot(pixels(b.right, b.left, sx), pixels(b.bottom, b.top, sy)) > diameter) {
                visit(tree->left);
                visit(tree->right);
                return;
            }
        }
        if (!window.contains(tree->x, tree->y)) return;
        int64_t key = tree->first.id;
        if (tree->right) {
            // Every branch has a distinct dividing leaf. Reserve singleton IDs even
            // outside the window, so key collision resolution is independent of pan.
            auto pivot = tree->right->first.id;
            key = catalog.contains(~pivot) ? pivot : ~pivot;
        }
        double rx = std::max(pixels(tree->x, b.left, sx), pixels(b.right, tree->x, sx));
        double ry = std::max(pixels(tree->y, b.top, sy), pixels(b.bottom, tree->y, sy));
        result.items.push_back({key, tree->first.id, tree->first.group, tree->x, tree->y,
                                std::hypot(rx, ry), tree->count});
        result.nodes.push_back(tree);
    }
};

int64_t* writeMembers(const Node& node, int64_t* out) {
    if (!node.left) {
        *out++ = node.first.id;
        return out;
    }
    return writeMembers(*node.right, writeMembers(*node.left, out));
}

} // namespace

mir_clusters* mir_clusters_create(void) {
    return new (std::nothrow) mir_clusters;
}

void mir_clusters_destroy(mir_clusters* index) {
    delete index;
}

int mir_clusters_replace(mir_clusters* index, const Point* points, size_t count) {
    if (!index || (count && !points)) return 0;
    try {
        Catalog catalog;
        std::vector<Point> ordered;
        ordered.reserve(count);
        for (size_t i = 0; i < count; ++i) {
            if (!valid(points[i]) || !catalog.emplace(points[i].id, points[i]).second) return 0;
            ordered.push_back(points[i]);
        }
        std::sort(ordered.begin(), ordered.end(), [](const Point& a, const Point& b) {
            int bit = firstDifference(a, b);
            return bit < leafBit && rightSide(b, bit);
        });
        auto root = build(ordered.begin(), ordered.end());
        index->catalog.swap(catalog);
        index->root = std::move(root);
        return 1;
    } catch (...) {
        return 0;
    }
}

int mir_clusters_update(mir_clusters* index, const Point* upserts, size_t count,
                        const int64_t* removals, size_t removal_count) {
    if (!index || (count && !upserts) || (removal_count && !removals)) return 0;
    try {
        std::set<int64_t> touched;
        Catalog additions;
        for (size_t i = 0; i < count; ++i) {
            if (!valid(upserts[i]) || !touched.insert(upserts[i].id).second) return 0;
            additions.emplace(upserts[i].id, upserts[i]);
        }
        for (size_t i = 0; i < removal_count; ++i) {
            if (!touched.insert(removals[i]).second) return 0;
        }
        Tree root = index->root;
        for (auto id : touched) {
            auto old = index->catalog.find(id);
            if (old != index->catalog.end()) root = erase(root, old->second);
        }
        for (const auto& entry : additions) root = insert(root, std::make_shared<Node>(entry.second));
        // All allocations precede publication; merge transfers existing map nodes.
        for (auto id : touched) index->catalog.erase(id);
        index->catalog.merge(additions);
        index->root = std::move(root);
        return 1;
    } catch (...) {
        return 0;
    }
}

mir_cluster_result* mir_clusters_query(const mir_clusters* index, double left, double top,
                                      double right, double bottom, double sx, double sy,
                                      double diameter, const int64_t* selected_id) {
    if (!index || !std::isfinite(left) || !std::isfinite(right) || !std::isfinite(top) ||
        !std::isfinite(bottom) || left > right || top > bottom || !std::isfinite(sx) ||
        !std::isfinite(sy) || !std::isfinite(diameter) || sx <= 0 || sy <= 0 || diameter <= 0) return nullptr;
    try {
        auto result = std::make_unique<mir_cluster_result>();
        Query query{index->catalog, {left, top, right, bottom}, sx, sy, diameter, *result};
        Tree root = index->root;
        if (selected_id) {
            auto selected = index->catalog.find(*selected_id);
            if (selected != index->catalog.end() && !selected->second.flags) {
                root = erase(root, selected->second);
                query.visit(std::make_shared<Node>(selected->second));
            }
        }
        query.visit(root);
        return result.release();
    } catch (...) {
        return nullptr;
    }
}

size_t mir_cluster_result_size(const mir_cluster_result* result) {
    return result ? result->items.size() : 0;
}

const mir_cluster_item* mir_cluster_result_items(const mir_cluster_result* result) {
    return result ? result->items.data() : nullptr;
}

size_t mir_cluster_result_members(const mir_cluster_result* result, size_t item_index, int64_t* out,
                                  size_t capacity) {
    if (!result || item_index >= result->nodes.size()) return 0;
    const auto& node = *result->nodes[item_index];
    if (out && capacity >= node.count) {
        writeMembers(node, out);
        std::sort(out, out + node.count);
    }
    return node.count;
}

void mir_cluster_result_destroy(mir_cluster_result* result) {
    delete result;
}
