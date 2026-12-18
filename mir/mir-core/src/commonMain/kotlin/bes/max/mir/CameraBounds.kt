/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir

/** Clamps the camera center to this closed rectangle at any scale and orientation. */
fun SceneBounds.centerInside(camera: Camera): Camera = camera.copy(
    centerX = camera.centerX.coerceIn(left, right),
    centerY = camera.centerY.coerceIn(top, bottom),
)
