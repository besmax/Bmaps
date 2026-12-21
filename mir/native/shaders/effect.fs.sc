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
    if (config.w == 1.0)
    {
        vec2 positionPx = vec2(uv.x, abs(uv.y - bounds.z)) * bounds.xy;
        if (config.z == 0.0)
        {
            if (positionPx.x < config.x) discard;
        }
        else
        {
            if (distance(positionPx, config.xy) > config.z) discard;
            positionPx = config.xy + (positionPx - config.xy) * bounds.w;
        }
        vec2 sampleUv = clamp(positionPx, vec2(0.5), u_mirEffect[2].xy - 0.5) / bounds.xy;
        sampleUv.y = abs(sampleUv.y - bounds.z);
        gl_FragColor = texture2DLod(s_tex, sampleUv, 0.0);
        return;
    }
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
