/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#include "direct_bindings.hpp"
#include <cassert>
#include <cstring>

struct Driver {
    int program = 0, sampler = -1, block = -1;
    bool clean = true;
    bool ok() { return clean; }
    int location = 9;
    unsigned index = 7;

    int uniform(int p, const char* name) { assert(p == 41 && !strcmp(name, "s_tex")); return location; }
    unsigned uniformBlock(int p, const char* name) { assert(p == 41 && !strcmp(name, "Camera")); return index; }
    void use(int p) { program = p; }
    void setSampler(int loc, int slot) { assert(loc == 9); sampler = slot; }
    void bindBlock(int p, unsigned id, unsigned slot) { assert(p == program && id == 7); block = int(slot); }
};

int main() {
    Driver driver;
    assert(mir::direct::bindGles(driver, 41));
    assert(driver.program == 41 && driver.sampler == 1 && driver.block == 0);
    driver = {};
    driver.clean = false;
    assert(!mir::direct::bindGles(driver, 41) && driver.program == 0);
    driver.clean = true;
    driver.location = -1;
    assert(!mir::direct::bindGles(driver, 41) && driver.program == 0);
    driver.location = 9;
    driver.index = ~0u;
    assert(!mir::direct::bindGles(driver, 41) && driver.program == 0);
}

#ifdef __ANDROID__
bool bindLinkedProgram(unsigned program) {
    return mir::direct::bindLinkedGles(program);
}
#endif
