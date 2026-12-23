/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package org.example.mirpreview

import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import preview.Preview

/** Keeps both hosts attached while changing which parent is visible. */
class HandoffActivity : ComponentActivity() {
    private lateinit var hosts: List<FrameLayout>
    private var active = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this)
        hosts = List(2) { index ->
            val panel = ComposeView(this)
            panel.setContent { Preview { println("Mir handoff submitted $index") } }
            FrameLayout(this).apply {
                visibility = if (index == active) View.VISIBLE else View.INVISIBLE
                addView(panel)
                root.addView(this)
            }
        }
        setContentView(root)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode != KeyEvent.KEYCODE_SPACE) return super.onKeyUp(keyCode, event)
        hosts[active].visibility = View.INVISIBLE
        active = 1 - active
        println("Mir handoff switch $active")
        hosts[active].visibility = View.VISIBLE
        return true
    }
}
