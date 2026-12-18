/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/markers/symbols.hpp>

#include <algorithm>
#include <cstdlib>
#include <iostream>
#include <limits>
#include <random>
#include <set>
#include <tuple>
#include <vector>

namespace {
using namespace mir;
#define CHECK(...) do { if (!(__VA_ARGS__)) { std::cerr << __LINE__ << " failed: " #__VA_ARGS__ << '\n'; std::abort(); } } while (false)

Symbol symbol(SymbolId id, int z = 0) {
    return {id, z, {{INT64_MAX, .125}, {INT64_MIN, .875}}, {1., 0., 1.}, {23, 1}};
}

std::vector<Symbol> ordered(const SymbolStore& store) {
    std::vector<Symbol> result;
    store.forEachOrdered([&](const Symbol& value) { result.push_back(value); });
    return result;
}

void smallDelta() {
    SymbolStore store;
    std::vector<Symbol> batch;
    for (SymbolId id = 10000; id > 0; --id) batch.push_back(symbol(id));
    CHECK(store.apply(batch, {}, {}) == 10000);
    auto pose = symbol(7);
    auto untouched = store.find(10);
    CHECK(untouched && *untouched == symbol(10));
    CHECK(store.apply({}, {}, {}) == 0);
    CHECK(store.apply({}, {&pose, 1}, {}) == 0);
    pose.pose = {.75, 35., .5};
    pose.position.x.fraction = .25;
    pose.z = -1;
    CHECK(store.apply({}, {&pose, 1}, {}) == 1);
    CHECK(ordered(store).front() == pose);
    ++pose.artwork.revision;
    CHECK(store.apply({}, {&pose, 1}, {}) == 1);
    CHECK(store.find(7) && *store.find(7) == pose);
    CHECK(store.find(10) == untouched);
}

void transactionalValidation() {
    SymbolStore store;
    const Symbol initial[]{symbol(1), symbol(2, -2)};
    CHECK(store.apply(initial, {}, {}) == 2);
    const auto before = ordered(store);
    const auto reject = [&](std::vector<Symbol> add, std::vector<Symbol> change,
                            std::vector<SymbolId> remove) {
        CHECK(!store.apply(add, change, remove).has_value());
        CHECK(ordered(store) == before);
        for (const auto& value : before) CHECK(store.find(value.id) && *store.find(value.id) == value);
        CHECK(!store.find(3));
    };
    reject({symbol(3), symbol(2)}, {}, {});
    reject({symbol(3)}, {symbol(4)}, {});
    reject({symbol(3)}, {symbol(1, 7)}, {4});
    reject({symbol(3), symbol(3)}, {}, {});
    reject({}, {symbol(1), symbol(1)}, {});
    reject({}, {}, {1, 1});
    reject({}, {symbol(1)}, {1});
    reject({symbol(3)}, {}, {3});
    reject({symbol(3)}, {symbol(3)}, {});
    const double inf = std::numeric_limits<double>::infinity();
    const double nan = std::numeric_limits<double>::quiet_NaN();
    for (double bad : {-1., 1., inf, nan}) {
        auto value = symbol(3);
        value.position.x.fraction = bad;
        reject({value}, {}, {});
        value = symbol(1);
        value.position.y.fraction = bad;
        reject({symbol(3)}, {value}, {2});
    }
    for (double bad : {-1., inf, nan}) {
        auto value = symbol(3);
        value.pose.scale = bad;
        reject({value}, {}, {});
        value = symbol(1);
        value.pose.alpha = bad;
        reject({}, {value}, {});
    }
    auto value = symbol(1);
    value.pose.alpha = 1.01;
    reject({}, {value}, {});
    value = symbol(1);
    value.pose.rotationDegrees = inf;
    reject({}, {value}, {});
}

void randomizedRebuilds() {
    std::mt19937 rng(41001);
    SymbolStore store;
    std::vector<Symbol> model;
    for (int batch = 0; batch < 400; ++batch) {
        std::vector<Symbol> add, change;
        std::vector<SymbolId> remove;
        std::set<SymbolId> touched;
        for (int i = 0; i < 15; ++i) {
            SymbolId id = rng() % 128;
            if (!touched.insert(id).second) continue;
            auto at = std::find_if(model.begin(), model.end(), [id](auto s) { return s.id == id; });
            auto next = symbol(id, static_cast<int>(rng() % 7) - 3);
            next.position.y.fraction = (rng() % 1024) / 1024.;
            next.pose.rotationDegrees = rng() % 360;
            next.artwork = {rng() % 8, static_cast<unsigned>(batch)};
            if (at == model.end()) {
                model.push_back(next);
                add.push_back(next);
            } else if (rng() % 3 == 0) {
                model.erase(at);
                remove.push_back(id);
            } else {
                *at = next;
                change.push_back(next);
            }
        }
        CHECK(store.apply(add, change, remove) == add.size() + change.size() + remove.size());
        std::sort(model.begin(), model.end(), [](const auto& a, const auto& b) {
            return std::tie(a.z, a.id) < std::tie(b.z, b.id);
        });
        CHECK(ordered(store) == model);
        for (auto id : remove) CHECK(!store.find(id));
        for (const auto& s : model) CHECK(store.find(s.id) && *store.find(s.id) == s);
    }
}
} // namespace

int main() {
    smallDelta();
    transactionalValidation();
    randomizedRebuilds();
}
