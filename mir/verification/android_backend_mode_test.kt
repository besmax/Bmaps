/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.mir.sample

fun main() {
    check(BackendOptions.parse(null, true, true) == null)
    check(BackendOptions.parse("unknown", true, false) == null)
    check(BackendOptions.parse("vulkan", true, true) == BackendOptions(1, true))
    check(BackendOptions.parse("gles", true, false) == BackendOptions(2, false))
    check(BackendOptions.parse("gles", false, true) == BackendOptions(0, false))
    check(BackendOptions.parse("auto", true, false) == BackendOptions(0, false))

    val calls = mutableListOf<String>()
    var acquired = 17L
    var status = 0
    val controller = BackendSurfaceController<String>(
        start = { surface, width, height ->
            calls += "start $surface $width $height"
            acquired
        },
        resize = { owner, width, height ->
            calls += "resize $owner $width $height"
            status
        },
        frame = { owner -> calls += "frame $owner"; status },
        stop = { owner -> calls += "stop $owner" },
        failure = { stage, code -> calls += "$stage failed $code" },
    )
    controller.changed("one", 0, 10)
    check(!controller.draw() && calls.isEmpty())
    controller.changed("one", 20, 10)
    controller.changed("one", 20, 10)
    check(controller.draw())
    controller.changed("one", 22, 10)
    status = 8
    check(!controller.draw())
    controller.changed("one", 22, 10)
    check(!controller.draw())
    controller.destroyed()
    controller.destroyed()
    check(calls == listOf("start one 20 10", "frame 17", "resize 17 22 10",
        "frame 17", "frame failed 8", "stop 17"))

    calls.clear()
    acquired = 0
    controller.changed("two", 12, 12)
    controller.changed("two", 24, 24)
    check(!controller.draw())
    controller.destroyed()
    acquired = 18
    controller.changed("three", 10, 10)
    controller.changed("three", 30, 30)
    controller.destroyed()
    check(calls == listOf("start two 12 12", "start three 10 10", "resize 18 30 30",
        "resize failed 8", "stop 18"))
}
