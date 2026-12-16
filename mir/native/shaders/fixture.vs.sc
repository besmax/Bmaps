/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

$input a_position, a_texcoord0, a_color0, a_texcoord1, a_texcoord2, a_texcoord3
$output v_texcoord0, v_color0, v_localBox, v_radiusScale, v_uvBounds, v_imageHalf

#include <bgfx_shader.sh>

void main()
{
    gl_Position = mul(u_modelViewProj, vec4(a_position, 1.0));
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
