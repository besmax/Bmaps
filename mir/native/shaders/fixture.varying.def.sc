// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Required Notice: Copyright (c) 2026 Maksim Bespalov.
// Required Notice: Bmaps — https://github.com/besmax/Bmaps
// License: https://polyformproject.org/licenses/noncommercial/1.0.0
// Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.

vec3 a_position : POSITION;
vec2 a_texcoord0 : TEXCOORD0;
vec4 a_color0 : COLOR0;
vec2 v_texcoord0 : TEXCOORD0 = vec2(0.0, 0.0);
vec4 v_color0 : COLOR0 = vec4(1.0, 1.0, 1.0, 1.0);
vec4 a_texcoord1 : TEXCOORD1;
vec4 v_localBox : TEXCOORD1;
vec2 a_texcoord2 : TEXCOORD2;
vec2 v_radiusScale : TEXCOORD2;
vec4 a_texcoord3 : TEXCOORD3;
vec4 v_uvBounds : TEXCOORD3;
vec2 v_imageHalf : TEXCOORD4;
