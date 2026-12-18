/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#version 450
layout(location = 0) in vec3 a_position;
layout(location = 1) in vec2 a_texcoord0;
layout(location = 2) in vec4 a_color0;
layout(location = 3) in vec4 a_texcoord1;
layout(location = 4) in vec2 a_texcoord2;
layout(location = 5) in vec4 a_texcoord3;
layout(location = 0) out vec2 v_texcoord0;
layout(location = 1) out vec4 v_color0;
layout(location = 2) out vec4 v_localBox;
layout(location = 3) out vec2 v_radiusScale;
layout(location = 4) out vec4 v_uvBounds;
layout(location = 5) out vec2 v_imageHalf;
layout(std140, set = 0, binding = 0) uniform Camera { mat4 transform; } camera;

void main()
{
    gl_Position = camera.transform * vec4(a_position, 1.0);
    v_texcoord0 = a_texcoord0;
    v_localBox = a_texcoord1;
    v_radiusScale = a_texcoord2;
    v_uvBounds = a_texcoord3;
    // Keep the original bounds even when one pixel dwarfs the image.
    v_imageHalf = abs(a_texcoord1.xy);
    if (a_texcoord2.y > 0.0)
        v_localBox.xy += sign(a_texcoord1.xy) / a_texcoord2.y;
    v_color0 = a_color0;
}
