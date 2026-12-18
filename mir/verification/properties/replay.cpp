/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include <algorithm>
#include <array>
#include <iomanip>
#include <iostream>
#include <string>

struct Properties {
    double scale, opacity;
};

class Transition {
public:
    explicit Transition(Properties initial) : from(initial), to(initial) {}

    Properties sample(int time) const {
        if (duration == 0) return to;
        const double t = std::clamp(double(time - start) / duration, 0.0, 1.0);
        const double progress = t * t * (3 - 2 * t);
        return {from.scale + (to.scale - from.scale) * progress,
                from.opacity + (to.opacity - from.opacity) * progress};
    }

    void retarget(Properties target, int time, int length) {
        from = sample(time);
        to = target;
        start = time;
        duration = length;
    }

private:
    Properties from, to;
    int start = 0;
    int duration = 0;
};

int main() {
    std::array markers{Transition({1, 0}), Transition({2, 1})};
    int commands = 0;
    for (std::string event; std::cin >> event;) {
        if (event == "target") {
            int id, time, duration;
            Properties target;
            std::cin >> id >> time >> duration >> target.scale >> target.opacity;
            markers.at(id).retarget(target, time, duration);
            ++commands;
        } else if (event == "frame") {
            int time;
            std::cin >> time;
            for (size_t id = 0; id < markers.size(); ++id) {
                const auto p = markers[id].sample(time);
                std::cout << time << ' ' << id << ' ' << std::fixed << std::setprecision(6)
                          << p.scale << ' ' << p.opacity << '\n';
            }
        } else return 1;
    }
    std::cout << "native transition commands " << commands << '\n';
}
