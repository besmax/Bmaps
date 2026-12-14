/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.viewer.annotations.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

internal class AnnotationTestOwner {
    private val store = ViewModelStore()
    private var scope: Job? = null

    fun attach(model: ViewModel) {
        check(scope == null)
        scope = model.viewModelScope.coroutineContext.job
        store.put("model", model)
    }

    suspend fun clear() {
        store.clear()
        scope?.join()
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun TestScope.withAnnotationOwner(block: suspend (AnnotationTestOwner) -> Unit) {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    val owner = AnnotationTestOwner()
    try {
        block(owner)
    } finally {
        try {
            owner.clear()
        } finally {
            Dispatchers.resetMain()
        }
    }
}
