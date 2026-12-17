/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

#version 450
layout(location = 0) in vec2 v_texcoord0;
layout(location = 1) in vec4 v_color0;
layout(location = 2) in vec4 v_localBox;
layout(location = 3) in vec2 v_radiusScale;
layout(location = 4) in vec4 v_uvBounds;
layout(location = 5) in vec2 v_imageHalf;
layout(location = 0) out vec4 color;
layout(set = 0, binding = 1) uniform sampler2D s_tex;

float boxDistance(vec2 q)
{
    return length(max(q, vec2(0.0))) + min(max(q.x, q.y), 0.0);
}

void main()
{
    vec2 uv = v_texcoord0;
    float coverage = 1.0;
    if (v_radiusScale.y > 0.0)
    {
        uv = clamp(uv, v_uvBounds.xy, v_uvBounds.zw);
        vec2 p = abs(v_localBox.xy);
        float maskDistance = boxDistance(p - v_localBox.zw + v_radiusScale.x) - v_radiusScale.x;
        float imageDistance = boxDistance(p - v_imageHalf);
        float distancePixels = max(maskDistance, imageDistance) * v_radiusScale.y;
        coverage = clamp(0.5 - distancePixels, 0.0, 1.0);
    }
    else if (v_radiusScale.y < 0.0)
    {
        vec2 corner = step(vec2(0.5), uv) * 0.5;
        uv = clamp(uv, corner + v_uvBounds.xy, corner + 0.5 - v_uvBounds.xy);
    }
    color = texture(s_tex, uv) * v_color0 * coverage;
}
