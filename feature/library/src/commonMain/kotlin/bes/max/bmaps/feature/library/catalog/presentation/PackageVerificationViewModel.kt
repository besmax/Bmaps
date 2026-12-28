/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.feature.library.catalog.presentation

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import bes.max.bmaps.core.di.AppScope
import bes.max.bmaps.domain.mapbuilder.model.PackageFailure
import bes.max.bmaps.domain.mapbuilder.model.PackageId
import bes.max.bmaps.domain.mapbuilder.model.PackageResult
import bes.max.bmaps.domain.mapbuilder.repository.PackageRepository
import bmaps.feature.library.generated.resources.*
import dev.zacsweers.metro.ContributesIntoMap
import dev.zacsweers.metro.Inject
import dev.zacsweers.metrox.viewmodel.ViewModelKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource

@Inject
@ViewModelKey
@ContributesIntoMap(AppScope::class)
class PackageVerificationViewModel(private val packages: PackageRepository) : ViewModel() {
    private val mutableState = MutableStateFlow(PackageVerificationState())
    val state = mutableState.asStateFlow()
    private var verification: Job? = null
    private var observation: Job? = null

    fun load(id: PackageId) {
        observation?.cancel()
        observation = viewModelScope.launch {
            packages.observe(id).collect { result ->
                ensureActive()
                if (result is PackageResult.Success) mutableState.update { it.copy(summary = result.value.toLibraryUi()) }
            }
        }
    }

    fun start(id: PackageId) {
        if (state.value.running) return
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            ensureActive()
            verification = coroutineContext.job
            mutableState.update { PackageVerificationState(summary = it.summary, running = true) }
            val result = try {
                ensureActive()
                val outcome = packages.verifyFully(id) { progress ->
                    mutableState.update {
                        if (it.cancelling || !isActive) it else it.copy(progress = progress.toLibraryUi())
                    }
                }
                ensureActive()
                message(outcome)
            } catch (cancelled: CancellationException) {
                finish(Res.string.verification_cancelled)
                throw cancelled
            } catch (_: Exception) {
                if (coroutineContext.job.isCancelled) Res.string.verification_cancelled else Res.string.verification_failed
            }
            finish(result)
        }
    }

    fun cancel() {
        val active = verification ?: return
        mutableState.update { it.copy(cancelling = true) }
        active.cancel()
    }

    private fun finish(result: StringResource) {
        verification = null
        mutableState.update { it.copy(running = false, cancelling = false, result = result) }
    }

    private fun message(result: PackageResult<Unit>): StringResource = when (result) {
        is PackageResult.Success -> Res.string.verification_success
        is PackageResult.Failure -> when (result.reason) {
            PackageFailure.CorruptData, PackageFailure.NotFound -> Res.string.verification_damaged
            PackageFailure.NotReady -> Res.string.verification_not_ready
            else -> Res.string.verification_failed
        }
    }
}
