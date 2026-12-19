/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <mir/tiles/plan.h>
#include <algorithm>
#include <cmath>
#include <vector>

namespace {
struct Rect {
    double l, t, r, b;
    bool valid() const { return l < r && t < b; }
    Rect clip(Rect a) const {
        return {std::max(l,a.l), std::max(t,a.t), std::min(r,a.r), std::min(b,a.b)};
    }
};

void subtract(Rect a, Rect other, std::vector<Rect>& result) {
    auto cut = a.clip(other);
    if (!cut.valid()) {
        result.push_back(a);
        return;
    }
    for (auto part : {Rect{a.l,a.t,a.r,cut.t}, Rect{a.l,cut.b,a.r,a.b},
                      Rect{a.l,cut.t,cut.l,cut.b}, Rect{cut.r,cut.t,a.r,cut.b}}) {
        if (part.valid()) result.push_back(part);
    }
}
}

extern "C" int mir_tile_plan_v1(const double* p, int n, double* out, int cap, int* work) try {
    if (!p || !out || !work || n < 12 || n % 4 || cap < 0 || *work < 0) return -1;
    for (int i = 0; i < n; ++i) if (!std::isfinite(p[i])) return -1;
    for (int i = 0; i < 4; ++i) {
        if (p[i] < 1 || p[i] > 0x1p52 || std::floor(p[i]) != p[i]) return -1;
    }
    if (p[4] <= 0 || p[9] <= 0 || p[10] <= 0) return -1;
    const double w = p[2]*p[4], h = p[3]*p[4], x = p[5], y = p[6];
    if (!std::isfinite(w) || !std::isfinite(h) || w <= 0 || h <= 0) return -1;
    const Rect grid{x,y,x+p[0]*p[4],y+p[1]*p[4]};
    if (!grid.valid() || !std::isfinite(grid.r) || !std::isfinite(grid.b)) return -1;
    const double c = std::cos(p[11]), s = std::sin(p[11]);
    const double dx = std::abs(c)*p[9]+std::abs(s)*p[10], dy = std::abs(s)*p[9]+std::abs(c)*p[10];
    const Rect view{p[7]-dx,p[8]-dy,p[7]+dx,p[8]+dy};
    int used = 0;
    for (int i = 12; i < n; i += 4) {
        Rect area{p[i],p[i+1],p[i+2],p[i+3]};
        if (!area.valid()) return -1;
        auto visible = area.clip(grid).clip(view);
        if (!visible.valid()) continue;
        const double endX = std::min(std::ceil(p[0]/p[2]),std::ceil((visible.r-x)/w));
        const double endY = std::min(std::ceil(p[1]/p[3]),std::ceil((visible.b-y)/h));
        for (double row = std::floor((visible.t-y)/h); row < endY; ++row) {
            for (double col = std::floor((visible.l-x)/w); col < endX; ++col) {
                if (*work == 0) return -2;
                --*work;
                Rect box = Rect{x+col*w,y+row*h,x+(col+1)*w,y+(row+1)*h}.clip(area).clip(grid);
                if (!box.valid() || !box.clip(view).valid()) continue;
                const double a = (box.r-box.l)/2, b = (box.b-box.t)/2;
                const double u = box.l+a-p[7], v = box.t+b-p[8];
                if (std::abs(c*u-s*v) >= p[9]+std::abs(c)*a+std::abs(s)*b ||
                    std::abs(s*u+c*v) >= p[10]+std::abs(s)*a+std::abs(c)*b) continue;
                std::vector<Rect> parts{box}, next;
                for (int j = 12; j < i && !parts.empty(); j += 4) {
                    next.clear();
                    for (auto part : parts) {
                        if (*work == 0) return -2;
                        --*work;
                        subtract(part, {p[j],p[j+1],p[j+2],p[j+3]}, next);
                    }
                    parts.swap(next);
                }
                for (auto part : parts) {
                    if (cap-used < 6) return -2;
                    for (double value : {col,row,part.l,part.t,part.r,part.b}) out[used++] = value;
                }
            }
        }
    }
    return used/6;
} catch (...) {
    return -2;
}
