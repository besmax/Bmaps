/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

$input v_texcoord0, v_color0, v_localBox, v_radiusScale, v_uvBounds, v_imageHalf

#include <bgfx_shader.sh>

SAMPLER2D(s_tex, 0);
uniform vec4 u_mirEffect[3];

void main()
{
    vec2 uv = v_texcoord0;
    vec4 config = u_mirEffect[0];
    vec4 bounds = u_mirEffect[1];
    float sum = 0.0;
    int radius = int(config.z);
    for (int i = -radius; i <= radius; i++)
    {
        vec2 p = uv + float(i) * config.xy;
        if (all(greaterThanEqual(p, bounds.xy)) && all(lessThan(p, bounds.zw)))
            sum += texture2DLod(s_tex, p, 0.0).a;
    }
    gl_FragColor = u_mirEffect[2] * (sum / (config.z * 2.0 + 1.0));
}
