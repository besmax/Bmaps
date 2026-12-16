/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

$input v_texcoord0, v_color0, v_localBox, v_radiusScale, v_uvBounds

#include <bgfx_shader.sh>

SAMPLER2D(s_tex, 0);

void main()
{
    vec2 uv = v_texcoord0;
    float coverage = 1.0;
    if (v_radiusScale.y > 0.0)
    {
        uv = clamp(uv, v_uvBounds.xy, v_uvBounds.zw);
        vec2 q = abs(v_localBox.xy) - v_localBox.zw + v_radiusScale.x;
        float distanceToEdge = length(max(q, vec2(0.0))) + min(max(q.x, q.y), 0.0) - v_radiusScale.x;
        coverage = clamp(0.5 - distanceToEdge * v_radiusScale.y, 0.0, 1.0);
    }
    gl_FragColor = texture2D(s_tex, uv) * v_color0 * coverage;
}
