/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/markers/clusters.h>

#include <algorithm>
#include <cassert>
#include <cmath>
#include <cstdlib>
#include <limits>
#include <map>
#include <memory>
#include <set>
#include <vector>

using Index = std::unique_ptr<mir_clusters, decltype(&mir_clusters_destroy)>;
using Result = std::unique_ptr<mir_cluster_result, decltype(&mir_cluster_result_destroy)>;

static Result query(const Index& index, double left, double top, double right, double bottom,
                    double sx, double sy, double diameter, const int64_t* selected = nullptr) {
    return Result(mir_clusters_query(index.get(), left, top, right, bottom, sx, sy, diameter, selected),
                  mir_cluster_result_destroy);
}

using Members = std::map<int64_t, std::vector<int64_t>>;
static Members membership(const Result& result) {
    assert(result);
    Members found;
    for (size_t i = 0; i < mir_cluster_result_size(result.get()); ++i) {
        const auto& item = mir_cluster_result_items(result.get())[i];
        assert(!found.contains(item.key));
        auto& ids = found[item.key];
        ids.resize(item.count);
        assert(mir_cluster_result_members(result.get(), i, nullptr, 0) == item.count);
        assert(mir_cluster_result_members(result.get(), i, ids.data(), ids.size()) == ids.size());
        assert(std::is_sorted(ids.begin(), ids.end()));
        assert(std::binary_search(ids.begin(), ids.end(), item.id));
    }
    return found;
}

static void compactAndStable() {
    Index index(mir_clusters_create(), mir_clusters_destroy);
    std::vector<mir_cluster_point> points;
    for (int id = 0; id < 33; ++id) points.push_back({id, 1, id * 1.25, 3, 0});
    assert(mir_clusters_replace(index.get(), points.data(), points.size()));
    const auto full = query(index, -1, 0, 100, 4, .75, .1, 8);
    const auto pan = query(index, 9.1, 2, 20.25, 4, .75, .1, 8);
    const auto all = membership(full);
    const auto panned = membership(pan);
    size_t visible = 0, covered = 0;
    for (size_t i = 0; i < all.size(); ++i) {
        const auto& item = mir_cluster_result_items(full.get())[i];
        const auto& ids = all.at(item.key);
        assert((ids.back() - ids.front()) * 1.25 / .75 <= 8);
        assert(item.x == (ids.front() + ids.back()) * .625 && item.y == 3);
        assert(item.radius_px >= (item.x - ids.front() * 1.25) / .75 && item.radius_px <= 8);
        covered += ids.size();
        if (item.x >= 9.1 && item.x <= 20.25) {
            assert(panned.at(item.key) == ids);
            ++visible;
        }
    }
    assert(covered == 33 && visible == panned.size() && visible > 0 && all.size() < 33);
    std::reverse(points.begin(), points.end());
    assert(mir_clusters_replace(index.get(), points.data(), points.size()));
    assert(all == membership(query(index, -1, 0, 100, 4, .75, .1, 8)));
}

static void filtersAndSnapshots() {
    Index index(mir_clusters_create(), mir_clusters_destroy);
    mir_cluster_point points[] = {{10, -5, .25, 1, 0}, {11, -5, .25, 1, 0}, {12, -5, .25, 1, 0},
        {0, 4, .25, 1, 0}, {-1, 4, .25, 1, 0}, {14, -5, .25, 1, MIR_CLUSTER_NAVIGATION},
        {15, -5, .25, 1, MIR_CLUSTER_NEVER}, {16, -5, .25, 1, MIR_CLUSTER_SELECTED},
        {17, -5, 1e15, -1e15, 0}};
    assert(mir_clusters_replace(index.get(), points, 9));
    const int64_t selected = 11;
    auto result = query(index, .25, 1, .25, 1, 1e-8, .25, 1, &selected);
    const auto before = membership(result);
    std::set<std::vector<int64_t>> groups;
    for (const auto& entry : before) groups.insert(entry.second);
    assert((groups == std::set<std::vector<int64_t>>{{10,12},{11},{-1,0},{14},{15},{16}}));
    int64_t shortBuffer = 123;
    for (size_t i = 0; i < before.size(); ++i) {
        if (mir_cluster_result_items(result.get())[i].count == 2) {
            assert(mir_cluster_result_members(result.get(), i, &shortBuffer, 1) == 2 && shortBuffer == 123);
        }
    }
    mir_cluster_point move{12, 4, 5, 9, 0};
    assert(mir_clusters_update(index.get(), &move, 1, &selected, 1));
    auto moved = membership(query(index, 5, 9, 5, 9, .1, .1, 1));
    assert(moved.size() == 1 && moved.begin()->second == std::vector<int64_t>{12});
    index.reset();
    assert(membership(result) == before);
}

static void validationAndScale() {
    Index index(mir_clusters_create(), mir_clusters_destroy);
    mir_cluster_point pair[] = {{1, 0, 0, 0, 0}, {2, 0, 3, 8, 0}};
    assert(mir_clusters_replace(index.get(), pair, 2));
    assert(membership(query(index,-1,-1,4,9,1,2,5)).size() == 1);
    assert(membership(query(index,-1,-1,4,9,1,2,4.999)).size() == 2);
    pair[1].id = 1;
    assert(!mir_clusters_replace(index.get(), pair, 2));
    pair[1].id = 2;
    pair[1].x = std::numeric_limits<double>::quiet_NaN();
    pair[0].x = 100;
    assert(!mir_clusters_update(index.get(), pair, 2, nullptr, 0));
    assert(membership(query(index,-1,-1,4,9,1,2,5)).size() == 1);
    assert(!query(index,0,0,1,1,0,1,5));
    assert(!query(index,2,0,1,1,1,1,5));
    assert(mir_clusters_replace(index.get(), nullptr, 0));
    assert(membership(query(index,0,0,1,1,1,1,5)).empty());
}

static void largeCatalog() {
    const int count = std::getenv("MIR_CLUSTER_MILLION") ? 1000000 : 100000;
    Index index(mir_clusters_create(), mir_clusters_destroy);
    std::vector<mir_cluster_point> points;
    for (int id = 0; id < count; ++id) points.push_back({id, 0, double(id % 1000), double(id / 1000), 0});
    assert(mir_clusters_replace(index.get(), points.data(), points.size()));
    auto entire = query(index, -1,-1,1000,1000,1,1,2000);
    assert(mir_cluster_result_size(entire.get()) == 1);
    auto ids = membership(entire).begin()->second;
    assert(ids.size() == size_t(count) && ids.front() == 0 && ids.back() == count - 1);
    for (int x = 0; x < 990; ++x) {
        auto slice = query(index,x,0,x+1,1,.5,.5,1);
        assert(mir_cluster_result_size(slice.get()) == 4);
    }
}

int main() {
    compactAndStable();
    filtersAndSnapshots();
    validationAndScale();
    largeCatalog();
}
