/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#pragma once

#include "direct_slots.hpp"

namespace mir::direct {

/// Run after each successful link. The adapter supplies the GLES 3 calls for the current context.
template<class Driver>
bool bindGles(Driver& driver, unsigned program) {
    if (!driver.ok()) return false;
    const auto sampler = driver.uniform(program, "s_tex");
    const auto camera = driver.uniformBlock(program, "Camera");
    if (sampler < 0 || camera == ~0u) return false;
    if (!driver.ok()) return false;
    driver.use(program);
    if (!driver.ok()) return false;
    driver.setSampler(sampler, s_texSlot);
    driver.bindBlock(program, camera, CameraSlot);
    return driver.ok();
}

} // namespace mir::direct

#ifdef __ANDROID__
#include <GLES3/gl3.h>

namespace mir::direct {

inline bool bindLinkedGles(GLuint program) {
    struct Gles {
        bool ok() { return glGetError() == GL_NO_ERROR; }
        GLint uniform(GLuint p, const char* name) { return glGetUniformLocation(p, name); }
        GLuint uniformBlock(GLuint p, const char* name) { return glGetUniformBlockIndex(p, name); }
        void use(GLuint p) { glUseProgram(p); }
        void setSampler(GLint location, GLint unit) { glUniform1i(location, unit); }
        void bindBlock(GLuint p, GLuint index, GLuint slot) { glUniformBlockBinding(p, index, slot); }
    } driver;
    GLint linked = GL_FALSE;
    glGetProgramiv(program, GL_LINK_STATUS, &linked);
    return linked == GL_TRUE && bindGles(driver, program);
}

} // namespace mir::direct
#endif
