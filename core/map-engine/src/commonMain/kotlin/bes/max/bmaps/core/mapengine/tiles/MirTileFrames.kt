/*
SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
Required Notice: Copyright (c) 2026 Maksim Bespalov.
Required Notice: Bmaps — https://github.com/besmax/Bmaps
License: https://polyformproject.org/licenses/noncommercial/1.0.0
Commercial permissions: see COMMERCIAL-LICENSE.md in the project root.
*/

package bes.max.bmaps.core.mapengine.tiles

import bes.max.bmaps.core.mapengine.metrics.TileMetrics
import bes.max.bmaps.core.mapengine.metrics.measurePreparation

import bes.max.bmaps.core.mapengine.MapPoint
import bes.max.bmaps.core.mapengine.MapWindow
import bes.max.bmaps.core.mapengine.TileLayer
import bes.max.bmaps.core.mapengine.TilePyramid
import bes.max.bmaps.core.mapengine.camera.MapCameraSnapshot
import bes.max.bmaps.core.mapengine.camera.contains
import bes.max.bmaps.core.mapengine.camera.content
import bes.max.bmaps.core.mapengine.camera.coverageWindow
import bes.max.bmaps.core.mapengine.metrics.MapPresentationCapture
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsFrame
import bes.max.bmaps.core.mapengine.graphics.MirGraphicsQuad
import bes.max.bmaps.core.mapengine.graphics.MirPixels
import bes.max.bmaps.core.mapengine.vector.InspectedTile
import bes.max.bmaps.core.mapengine.vector.MapVectorName
import bes.max.bmaps.core.mapengine.vector.VectorOptions
import bes.max.bmaps.core.mapengine.vector.MapVectorPath
import bes.max.bmaps.core.mapengine.vector.VectorInspection
import bes.max.bmaps.core.mapengine.vector.offlinePixels
import bes.max.bmaps.core.mapengine.vector.projectedName
import bes.max.bmaps.core.mapengine.vector.trimSharedInspections
import bes.max.bmaps.core.mapengine.vector.vectorBase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import bes.max.mir.tiles.TilePreparationRamp
import bes.max.mir.tiles.TileWorkBudget
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import bes.max.mir.ScenePoint
import bes.max.mir.VectorTileBatch
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

private const val INSPECTION_BYTES = 32L * 1024 * 1024
private const val FRAME_TILES = 48
private const val FRAME_BYTES = 6 * 1024 * 1024
private const val REFINEMENT_BYTES = 16 * 1024 * 1024
private const val LEVEL_HYSTERESIS = 0.125
private val retryBackoff = listOf(250.milliseconds, 500.milliseconds, 1_000.milliseconds)

internal data class MirTileFrame(val camera: MapCameraSnapshot, val frame: MirGraphicsFrame, val pending: Boolean,
    val names: List<MapVectorName> = emptyList(),
    val inspected: List<InspectedTile> = emptyList(),
    val sourceLevel: Int? = null,
    val evicted: Int = 0,
    val options: VectorOptions = VectorOptions(),
)

internal class MirTileFrames(
    private val session: TileSession,
    layers: List<TileLayer>,
    private val decode: (ByteArray) -> MirPixels?,
    availableLevels: Set<Int>? = null,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val trials: TileTrialControls? = null,
    private val inspectionBytes: Long = INSPECTION_BYTES,
) {
    constructor(session: TileSession, layers: List<TileLayer>, decode: (ByteArray) -> MirPixels?) :
        this(session, layers, decode, null)

    private val layers = layers.filter { it.visible && it.opacity > 0f }
    private val levels = availableLevels?.toSet()
    private val cacheLimit = if (session.denseGrid) 32 * 1024 * 1024 else 2 * FRAME_BYTES
    private val frameLock = Mutex()
    private var parallelReads = 4
    private val outer = TileWorkBudget(8, 1)
    private val reads = outer.client()
    private val cache = linkedMapOf<Address, TileImage.Available>()
    private var cachedBytes = 0
    private val refinementLock = Mutex()
    private data class Page(val address: Address, val factor: Int = 2)
    private val refined = linkedMapOf<Page, MirPixels>()
    private val incomplete = linkedMapOf<Address, TimeMark>()

    private val resources = FeedbackBudget { trials?.probe?.invoke() ?: DeviceLoad() }
    private var requestLimit = parallelReads
    private var idle = false
    private val windows = MotionWindows()
    private val clock = timeSource.markNow()
    private var lastMove = -1L
    private var direction = 0
    private var usefulCount = 0
    private var feedbackCapture: MapPresentationCapture? = null
    private var startupCeiling: Int? = null
    private var startup: TilePreparationRamp? = null
    private var initialPainters = 2

    private suspend fun applyTrial(requested: TileTrial) {
        val adaptive = requested == TileTrial.Adaptive || requested == TileTrial.Feedback
        val ceiling = when (requested) {
            TileTrial.Feedback -> activeTileProcessors().coerceIn(2, 9) - 1
            TileTrial.Adaptive -> trialCeiling(activeTileProcessors())
            else -> requested.effective
        }
        initialPainters = if (adaptive) minOf(2, ceiling) else ceiling
        val accepted = trials == null || session.selectTrial(requested, initialPainters)
        if (!accepted) session.selectTrial(TileTrial.Standard, 2)
        idle = false
        startupCeiling = ceiling.takeIf { accepted && adaptive }
        startup = null
        windows.reset()
        trials?.painters?.value = if (accepted) initialPainters else 2
        val trial = if (accepted) requested else TileTrial.Standard
        parallelReads = trial.outer
        requestLimit = parallelReads
        trials?.constraint?.value = null
        trials?.requests?.value = requestLimit
        outer.resize(parallelReads, 1)
        trials?.applied?.value = trial
        trials?.busy?.value = !accepted
    }

    fun load(cameras: Flow<MapCameraSnapshot>, options: VectorOptions = VectorOptions()): Flow<MirTileFrame> =
        loadPlans(cameras.map { TileRequest(it, options) }).map { it.coarse }

    private fun loadPlans(cameras: Flow<TileRequest>): Flow<PlannedFrame> = channelFlow {
        frameLock.withLock {
            coroutineScope {
                val updates = Channel<TileRequest>(Channel.CONFLATED)
                val completed = Channel<TileCompletion>()
                val drained = Channel<Address>(8)
                val retry = Channel<Address>()
                val plan = LoadPlan(this, completed, drained, retry)
                launch {
                    cameras.collect { updates.send(it) }
                    updates.close()
                }

                val changes = trials?.let { Channel<TileTrial>(Channel.CONFLATED) }
                val watcher = if (changes == null) null else launch {
                    requireNotNull(trials).requested.collect { changes.send(it) }
                }
                try {
                    applyTrial(trials?.requested?.value ?: TileTrial.Standard)
                    var updatesOpen = true
                    while (updatesOpen || plan.pending) {
                        val changed = select<Boolean> {
                            if (changes != null) changes.onReceive { trial ->
                                if (trial != trials.applied.value || trials.busy.value) {
                                    applyTrial(trial)
                                    plan.refill()
                                }
                                false
                            }
                            completed.onReceive { plan.complete(it) }
                            drained.onReceive { plan.release(it) }
                            retry.onReceive { plan.retry(it); false }
                            if (updatesOpen) updates.onReceiveCatching { update ->
                                val snapshot = update.getOrNull()
                                if (snapshot == null) {
                                    updatesOpen = false
                                    false
                                } else {
                                    plan.replace(snapshot)
                                    true
                                }
                            }
                        }
                        if (changed) send(plan.frame())
                    }
                } finally {
                    watcher?.cancel()
                    if (trials != null) withContext(NonCancellable) { applyTrial(TileTrial.Standard) }
                }
            }
        }
    }.conflate()

    fun loadRefined(cameras: Flow<MapCameraSnapshot>, options: VectorOptions = VectorOptions()) =
        loadRequests(cameras.map { TileRequest(it, options) })

    @OptIn(ExperimentalCoroutinesApi::class)
    fun loadRequests(cameras: Flow<TileRequest>): Flow<MirTileFrame> =
        loadPlans(cameras).transformLatest { plan ->
            val coarse = plan.coarse
            val capacity = refinementCapacity(plan)
            if (capacity == 0) {
                emit(coarse)
                return@transformLatest
            }
            val frame = coarse.frame
            refinementLock.withLock {
                if (coarse.camera.perspective != null) {
                    refineTilt(plan, capacity)
                    return@withLock
                }
                val draws = frame.draws.toMutableList()
                val missing = mutableListOf<Int>()
                val clippedHits = mutableListOf<Int>()
                var hits = 0
                for (index in draws.indices) {
                    val address = Page(plan.addresses[index])
                    val xy = draws[index].xy
                    val fullyVisible = xy[0] >= 0f && xy[1] >= 0f && xy[4] <= frame.width && xy[5] <= frame.height
                    val page = refined.remove(address)
                    if (page != null) {
                        refined[address] = page
                        draws[index] = draws[index].copy(image = page)
                        hits++
                        if (!fullyVisible) clippedHits += index
                    } else if (fullyVisible) missing += index
                }
                emit(if (hits == 0) coarse else coarse.copy(frame = frame.copy(draws = draws.toList())))
                val excess = (hits + missing.size - capacity).coerceAtLeast(0)
                if (missing.isEmpty() || excess > clippedHits.size || coarse.pending || draws.size != plan.expected) return@withLock

                delay(120)
                for (index in clippedHits.take(excess)) {
                    refined.remove(Page(plan.addresses[index]))
                    draws[index] = frame.draws[index]
                }
                reservePages(missing.size, missing.sumOf { draws[it].image.rgba.size })
                val added = assembleMissingPages(plan, missing.associateWith { Page(plan.addresses[it]) }, draws)
                if (added) emit(coarse.copy(frame = frame.copy(draws = draws)))
            }
        }.buffer(0)

    private suspend fun FlowCollector<MirTileFrame>.refineTilt(plan: PlannedFrame, capacity: Int) {
        val coarse = plan.coarse
        val frame = coarse.frame
        val camera = coarse.camera
        val pyramid = camera.pyramid
        val bytes = pyramid.tileSize * pyramid.tileSize * 4
        val grandchild = pyramid.levels.min + plan.addresses.first().level + 2
        val allowTwo = levels?.contains(grandchild - 1) != false
        val allowFour = grandchild <= pyramid.levels.max && levels?.contains(grandchild) != false &&
            16L * bytes <= FRAME_BYTES
        val settled = !coarse.pending && frame.draws.size == plan.expected
        // Elevated surfaces keep conservative coverage. Ground area only ranks optional detail.
        val targets = if (settled) TiltFootprint(camera).pages(frame.draws, capacity, allowTwo, allowFour) else emptyMap()
        val draws = frame.draws.toMutableList()
        val missing = linkedMapOf<Int, Page>()
        var hits = false
        for ((index, address) in plan.addresses.withIndex()) {
            val factor = targets[index] ?: if (settled) continue else 2
            val cooling = incomplete[address]?.elapsedNow()?.let { it < retryBackoff.last() } == true
            if (cooling && !allowTwo) continue
            val key = Page(address, if (cooling) 2 else factor)
            val page = refined.remove(key)
            if (page != null) refined[key] = page else if (settled) missing[index] = key
            // Keep the resident version during the debounce and while changing resolution.
            val cached = page ?: refined[Page(address, if (key.factor == 2) 4 else 2)] ?: continue
            draws[index] = draws[index].copy(image = cached)
            hits = true
        }
        emit(if (hits) coarse.copy(frame = frame.copy(draws = draws.toList())) else coarse)
        if (missing.isEmpty()) return
        delay(120)
        reservePages(missing.size, missing.size * bytes, missing.values.sumOf { it.factor * it.factor * bytes })
        if (assembleMissingPages(plan, missing, draws, allowTwo)) emit(coarse.copy(frame = frame.copy(draws = draws)))
    }

    private suspend fun assembleMissingPages(
        plan: PlannedFrame, missing: Map<Int, Page>, draws: MutableList<MirGraphicsQuad>,
        allowTwo: Boolean = true,
    ): Boolean = coroutineScope {
        val jobs = missing.mapValues { (index, key) ->
            val cached = draws[index].image
            val preview = plan.coarse.frame.draws[index].image
            async(Dispatchers.Default) {
                reads.read {
                    val result = assembleChildren(key, preview)
                    if (result != null || key.factor == 2 || !allowTwo) result
                    else cached.takeIf { it.width == preview.width * 2 }
                        ?: assembleChildren(Page(key.address), preview)
                }
            }
        }
        var added = false
        for ((index, job) in jobs) {
            val key = missing.getValue(index)
            val page = job.await()
            val parent = plan.coarse.frame.draws[index]
            val fallback = key.factor == 4 && page?.width != parent.image.width * 4
            if (fallback) {
                incomplete[key.address] = timeSource.markNow()
                if (incomplete.size > FRAME_TILES) incomplete.remove(incomplete.keys.first())
            }
            if (page != null) {
                refined[if (fallback) Page(key.address) else key] = page
                draws[index] = parent.copy(image = page)
                added = true
            } else draws[index] = parent
        }
        added
    }

    private fun refinementCapacity(plan: PlannedFrame): Int {
        val camera = plan.coarse.camera
        val size = camera.pyramid.tileSize
        val pageBytes = 16L * size * size
        val first = plan.addresses.firstOrNull() ?: return 0
        if (plan.vector || layers.size != 1 || first.stride > 1 || first.sampleStep > 1 || pageBytes > FRAME_BYTES) return 0
        val child = camera.pyramid.levels.min + first.level + 1
        if (child > camera.pyramid.levels.max) return 0
        if (camera.pitch == 0 && (child != plan.refinementLevel || levels?.contains(child) == false)) return 0
        return minOf(FRAME_TILES, (REFINEMENT_BYTES / pageBytes).toInt())
    }

    private fun reservePages(count: Int, previewBytes: Int, pageBytes: Int = 4 * previewBytes) {
        // Visible hits were just promoted. Reserve both the atlas and its retained parent before assembly.
        var atlasTotal = refined.values.sumOf { it.rgba.size } + pageBytes
        var previewTotal = refined.values.sumOf { requireNotNull(it.preview).rgba.size } + previewBytes
        val oldest = refined.entries.iterator()
        while (atlasTotal > REFINEMENT_BYTES || previewTotal > FRAME_BYTES || refined.size + count > FRAME_TILES) {
            val page = oldest.next().value
            atlasTotal -= page.rgba.size
            previewTotal -= requireNotNull(page.preview).rgba.size
            oldest.remove()
        }
    }

    private suspend fun assembleChildren(page: Page, preview: MirPixels): MirPixels? {
        val parent = page.address
        val factor = page.factor
        val size = preview.width
        val side = factor * size
        val rgba = ByteArray(side * side * 4)
        val rowBytes = size * 4
        for (y in 0 until factor) for (x in 0 until factor) {
            currentCoroutineContext().ensureActive()
            val address = parent.copy(level = parent.level + if (factor == 2) 1 else 2,
                row = parent.row * factor + y, column = parent.column * factor + x)
            val child = try {
                read(address, size, flatten = true) as? TileImage.Available ?: return null
            } catch (cancelled: CancellationException) {
                currentCoroutineContext().ensureActive()
                return null
            }
            if (factor == 4 && !child.image.opaque) return null
            session.prepare {
                for (row in 0 until size) {
                    val offset = ((y * size + row) * side + x * size) * 4
                    child.image.rgba.copyInto(rgba, offset, row * rowBytes, (row + 1) * rowBytes)
                }
            }
        }
        return MirPixels(side, side, rgba, preview, quadrantAtlas = factor == 2)
    }

    private inner class LoadPlan(
        private val scope: CoroutineScope,
        private val completed: Channel<TileCompletion>,
        private val drained: Channel<Address>,
        private val ready: Channel<Address>,
    ) {
        private val timers = mutableMapOf<Address, Job>()
        private val recovery = InspectionRecovery<Address>()
        private val recovering = mutableMapOf<Address, Address>()
        private val draining = mutableSetOf<Address>()
        private val requests = mutableMapOf<Address, Job>()
        private val waiting = ArrayDeque<Address>()
        private val queuedAt = mutableMapOf<Address, TimeMark>()
        private var probe: TileMetrics? = null
        private val missing = mutableSetOf<Address>()
        private val failures = mutableMapOf<Address, TileFailure>()
        private lateinit var camera: MapCameraSnapshot
        private var options = VectorOptions()
        private var placements = emptyList<Placement>()
        private var refinementLevel = -1
        val pending get() = requests.isNotEmpty() || waiting.isNotEmpty() || timers.isNotEmpty()

        private fun hasZoomCoverage(next: MapCameraSnapshot): Boolean {
            if (pending || camera.viewport.scale == next.viewport.scale || camera.layout != next.layout) return false
            val before = camera.visibleWindow
            val after = next.visibleWindow
            return before.left < after.right && before.right > after.left &&
                before.top < after.bottom && before.bottom > after.top &&
                placements.all { cache[it.address]?.retry?.isEmpty() == true }
        }

        suspend fun replace(request: TileRequest) {
            val snapshot = request.camera
            val leavingInspection = !request.options.inspection && (!::camera.isInitialized || options.inspection)
            val previousLevel = placements.firstOrNull()?.takeIf {
                camera.session == snapshot.session && camera.generation == snapshot.generation && camera.pyramid == snapshot.pyramid
            }?.let { it.address.level + camera.pyramid.levels.min }
            if (previousLevel == null) {
                startup = null
                windows.reset()
                direction = 0
            } else if (trials?.applied?.value == TileTrial.Feedback) {
                val before = camera.viewport
                val after = snapshot.viewport
                val x = after.center.x - before.center.x
                val y = after.center.y - before.center.y
                direction = when {
                    before.scale != after.scale -> 3 * after.scale.compareTo(before.scale)
                    abs(x) > abs(y) -> x.compareTo(0.0)
                    else -> 2 * y.compareTo(0.0)
                }
                lastMove = clock.elapsedNow().inWholeMilliseconds
            }
            val coveredZoom = startupCeiling != null && previousLevel != null && options == request.options && hasZoomCoverage(snapshot)
            val previousWindow = if (previousLevel != null && camera.viewport.scale == snapshot.viewport.scale &&
                camera.layout == snapshot.layout) camera.visibleWindow else null
            camera = snapshot
            options = request.options
            placements = plan(snapshot, previousLevel, options)
            val range = snapshot.pyramid.levels
            val ideal = idealLevel(snapshot)
            if (previousLevel == null || ideal < refinementLevel - 1 - LEVEL_HYSTERESIS || ideal > refinementLevel + LEVEL_HYSTERESIS) {
                refinementLevel = ceil(ideal).toInt().coerceIn(range.min, range.max)
            }
            val wanted = placements.mapTo(mutableSetOf()) { it.address }
            val active = requests.entries.iterator()
            while (active.hasNext()) {
                val request = active.next()
                if (request.key !in wanted) {
                    val address = request.key
                    recovering.remove(address)?.let(recovery::cancel)
                    draining.add(address)
                    request.value.invokeOnCompletion { check(drained.trySend(address).isSuccess) }
                    request.value.cancel()
                    active.remove()
                }
            }
            if (leavingInspection && session.denseGrid) {
                val entries = cache.entries.iterator()
                while (entries.hasNext()) {
                    val entry = entries.next()
                    if (!entry.key.inspect) continue
                    cachedBytes -= entry.value.cost
                    entries.remove()
                }
                session.clearInspection()
            }
            missing.retainAll(wanted)
            failures.keys.retainAll(wanted)
            val delayed = timers.entries.iterator()
            while (delayed.hasNext()) {
                val timer = delayed.next()
                if (timer.key !in wanted) {
                    timer.value.cancel()
                    delayed.remove()
                }
            }
            val capture = session.metrics
            if (probe !== capture) queuedAt.clear()
            probe = capture
            var hits = 0
            for (address in wanted) cache.remove(address)?.let {
                cache[address] = it
                if (it.retry.isEmpty()) hits++
            }
            if (capture != null) {
                if (hits > 0) capture.reused(hits)
                queuedAt.keys.retainAll(wanted)
            }
            // Keep active reads. Reorder only visible work that has not started yet.
            waiting.clear()
            val window = snapshot.visibleWindow
            fun focus(low: Double, high: Double, before: Double?) =
                .5 + if (before == null || high <= low) 0.0 else
                    ((low - before) / (high - low)).coerceIn(-.25, .25)
            val moving = previousWindow?.takeIf { previousLevel == placements.firstOrNull()?.address?.level?.plus(range.min) }
            val x = snapshot.layout.width * focus(window.left, window.right, moving?.left)
            val y = snapshot.layout.height * focus(window.top, window.bottom, moving?.top)
            val queued = placements.filter { tile ->
                val key = tile.address
                key !in requests && key !in timers && key !in missing && cache[key]?.retry?.isEmpty() != true
            }.sortedBy {
                val dx = (it.xy[0] + it.xy[4]) * .5 - x
                val dy = (it.xy[1] + it.xy[5]) * .5 - y
                dx * dx + dy * dy
            }
            for (tile in queued) if (tile.address !in failures) enqueue(tile.address)
            for (tile in queued) {
                val address = tile.address
                val failure = failures[address] ?: continue
                val backoff = retryBackoff.getOrNull(failure.count - 1) ?: continue
                val wait = backoff - failure.completedAt.elapsedNow()
                if (wait <= Duration.ZERO) enqueue(address)
                else timers[address] = scope.launch {
                    delay(wait)
                    ready.send(address)
                }
            }
            if (options.inspection) {
                val parents = wanted.mapNotNullTo(mutableSetOf()) { cache[it]?.parent }
                parents.addAll(recovering.values)
                recovery.retain(parents)
                val offered = mutableSetOf<Address>()
                for (key in wanted) {
                    val entry = cache[key] ?: continue
                    val parent = entry.parent ?: continue
                    if (entry.recoverable && key !in requests && recovery.offer(parent, offered)) enqueue(key)
                }
            } else recovery.retain(emptySet())
            dispatch(covered = coveredZoom)
        }

        private fun enqueue(address: Address) {
            if (probe != null) queuedAt.getOrPut(address) { timeSource.markNow() }
            waiting.addLast(address)
        }

        suspend fun retry(address: Address) {
            timers.remove(address)
            enqueue(address)
            dispatch()
        }

        suspend fun release(address: Address): Boolean {
            val wasPending = pending
            draining.remove(address)
            dispatch()
            return wasPending && !pending
        }

        suspend fun refill() { if (waiting.isNotEmpty()) dispatch() }

        private fun feedbackTarget(ceiling: Int, demand: Int, useful: Boolean, covered: Boolean, limit: Int): Int {
            val ramp = startup ?: TilePreparationRamp(ceiling).also { startup = it }
            val target = minOf(limit, ramp.update(demand, useful || covered))
            if (demand == 0) {
                windows.reset()
                return initialPainters
            }
            if (useful) usefulCount++
            val capture = session.presentation
            if (feedbackCapture !== capture) {
                windows.reset()
                feedbackCapture = capture
            }
            val ms = clock.elapsedNow().inWholeMilliseconds
            val mode = if (ms - lastMove <= 120) direction else 0
            val sample = capture?.pacing?.let {
                windows.sample(ms, mode, usefulCount, it.count, it.slow, demand > target)
            }
            return ramp.feedback(demand, limit, sample != null, sample?.saturated == true,
                sample?.benefit == true, sample?.pressure == true)
        }

        private fun resourceLimit(): Int {
            val ms = clock.elapsedNow().inWholeMilliseconds
            // Reserve one full output per active request, including cancelled work until drain.
            val edge = camera.pyramid.tileSize.toLong()
            val output = edge * edge * (if (session.denseGrid) 5 else 4)
            val bytes = minOf(output, FRAME_BYTES.toLong())
            val headroom = minOf(8L * 1024 * 1024, (cacheLimit - FRAME_BYTES).toLong())
            return resources.limit(ms, parallelReads, bytes, headroom, session.presentation?.pacing?.pending == true)
        }

        private suspend fun dispatch(useful: Boolean = false, covered: Boolean = false) {
            waiting.removeAll { key ->
                val entry = cache[key]
                val skip = entry != null && entry.retry.isEmpty() && !entry.recoverable
                if (skip) queuedAt.remove(key)
                skip
            }
            startupCeiling?.let { ceiling ->
                val demand = requests.size + waiting.size
                val controls = requireNotNull(trials)
                val trial = controls.applied.value
                val nextIdle = demand == 0 && draining.isEmpty()
                if (demand > 0) {
                    val available = resourceLimit()
                    controls.constraint.value = resources.reason
                    if (available != requestLimit) {
                        requestLimit = available
                        controls.requests.value = available
                        outer.resize(available, 1)
                    }
                }
                val limit = minOf(ceiling, requestLimit)
                val target = if (trial == TileTrial.Feedback) {
                    feedbackTarget(ceiling, demand, useful, covered, limit)
                } else {
                    if (demand == 0) startup = null
                    else if ((useful || covered) && startup == null) startup = TilePreparationRamp(ceiling)
                    startup?.update(demand, useful || covered) ?: initialPainters
                }
                val painters = minOf(limit, target)
                if (painters != controls.painters.value || idle != nextIdle) {
                    check(session.selectTrial(trial, painters, nextIdle))
                    controls.painters.value = painters
                    idle = nextIdle
                }
            }
            val size = camera.pyramid.tileSize
            // The owner retires each cancelled reservation only after the worker has exited.
            while (requests.size + draining.size < requestLimit) {
                val next = waiting.indexOfFirst { it !in draining }
                if (next < 0) return
                val address = waiting.removeAt(next)
                val cached = cache[address]
                if (cached != null && cached.retry.isEmpty()) {
                    val parent = cached.parent
                    if (!cached.recoverable || parent == null || !recovery.start(parent)) {
                        queuedAt.remove(address)
                        continue
                    }
                    recovering[address] = parent
                }
                val queued = queuedAt.remove(address)
                if (queued != null) probe?.dispatched(queued.elapsedNow().inWholeNanoseconds, address in failures)
                requests[address] = scope.launch {
                    val job = coroutineContext.job
                    val result = try {
                        reads.read {
                            withContext(Dispatchers.Default) {
                                if (address.stride > 1) overview(address, size, cached)
                                else read(address, size)
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        if (isActive) completed.send(TileCompletion(address, job, TileImage.Failed, cancelled = true))
                        throw cancelled
                    }
                    completed.send(TileCompletion(address, job, result))
                }
            }
        }

        suspend fun complete(result: TileCompletion): Boolean {
            if (requests[result.address] !== result.job) return false
            requests.remove(result.address)
            val outcome = result.outcome
            val parent = recovering.remove(result.address)
            if (parent != null && recovery.keepCached(parent, result.cancelled, result.address in cache,
                    (outcome as? TileImage.Available)?.inspection != null)) {
                dispatch()
                return true
            }
            if (outcome is TileImage.Available) retain(result.address, outcome)
            when {
                outcome is TileImage.Available && outcome.retry.isEmpty() -> failures.remove(result.address)
                outcome == TileImage.Missing -> {
                    failures.remove(result.address)
                    missing.add(result.address)
                }
                else -> {
                    val count = failures[result.address]?.count ?: 0
                    failures[result.address] = TileFailure(count + 1, timeSource.markNow())
                }
            }
            dispatch(useful = outcome is TileImage.Available)
            return true
        }

        fun frame(): PlannedFrame {
            val addresses = mutableListOf<Address>()
            val draws = mutableListOf<MirGraphicsQuad>()
            var vector = false
            var evicted = 0
            val names = mutableListOf<MapVectorName>()
            val inspected = mutableListOf<InspectedTile>()
            for (tile in placements) {
                val cached = cache[tile.address] ?: continue
                addresses += tile.address
                val xy = tile.xy
                draws += MirGraphicsQuad(cached.image, xy, tile.opacity)
                if (cached.vector) vector = true
                if (cached.evicted) evicted++
                val side = 2.0.pow(tile.address.level)
                cached.inspection?.let { inspection ->
                    inspected.add(InspectedTile(cached.image, inspection, tile.address.column, tile.address.row,
                        camera.pyramid.columns * side, camera.pyramid.rows * side, tile.opacity, tile.address.layer))
                }
                for (name in cached.names) {
                    val point = MapPoint(
                        (tile.address.column + name.x) / (camera.pyramid.columns * side),
                        (tile.address.row + name.y) / (camera.pyramid.rows * side),
                    )
                    if (point !in camera.pyramid.content) continue
                    names.add(name.projectedName(point, tile.opacity,
                        camera.pyramid.columns * side, camera.pyramid.rows * side, tile.address.layer))
                }
                val batch = cached.batch ?: continue
                fun corner(i: Int) = ScenePoint(xy[i].toDouble(), xy[i + 1].toDouble())
                draws.addAll(batch.project(corner(0), corner(2), corner(6)))
            }
            val coarse = MirTileFrame(camera, MirGraphicsFrame(camera.layout.width, camera.layout.height, draws, rasterEnd = draws.size), pending, names, inspected,
                placements.firstOrNull()?.address?.level, evicted, options)
            return PlannedFrame(coarse, addresses, placements.size, refinementLevel, vector)
        }
    }

    private suspend fun read(address: Address, size: Int, flatten: Boolean = false, overviewStep: Int = 1): TileImage {
        val bytes = when (val result = session.readBytes(address.layer, address.row, address.column, address.level, address.night, address.indexed, address.inspect, overviewStep)) {
            is TilePayload.Dense -> return TileImage.Available(result.image, vector = true, names = result.names, inspection = result.inspection)
            is TilePayload.Vector -> {
                val mesh = result.mesh
                // At 512 px the planner admits at most six tiles per frame.
                if (!flatten && layers.size == 1 && layers.first().opacity == 1f && mesh.size <= 1024) {
                    return TileImage.Available(vectorBase, vector = true, batch = VectorTileBatch(mesh), names = mesh.names)
                }
                val image = session.prepare { session.metrics.measurePreparation { mesh.offlinePixels() } } ?: return TileImage.Failed
                return TileImage.Available(image, vector = true, names = mesh.names)
            }
            is TilePayload.Available -> result.bytes
            TilePayload.Missing -> return TileImage.Missing
            is TilePayload.Failed -> return TileImage.Failed
        }
        currentCoroutineContext().ensureActive()
        val image = try {
            session.prepare { session.metrics.measurePreparation { decode(bytes) } }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return TileImage.Failed
        }
        return if (image != null && image.width == size && image.height == size && image.rgba.size == size * size * 4) {
            TileImage.Available(image)
        } else {
            TileImage.Failed
        }
    }

    private suspend fun overview(page: Address, size: Int, previous: TileImage.Available?): TileImage {
        val step = page.sampleStep
        val edge = size / step
        val width = page.columns * edge
        val height = page.rows * edge
        val pixels = previous?.image?.rgba?.copyOf() ?: ByteArray(width * height * 4)
        val retry = mutableSetOf<Address>()
        var present = previous != null
        for (row in 0 until page.rows) for (column in 0 until page.columns) {
            currentCoroutineContext().ensureActive()
            val tile = Address(page.layer, 0, page.row + row, page.column + column, night = page.night)
            if (previous != null && tile !in previous.retry) continue
            when (val result = read(tile, size, flatten = true, overviewStep = step)) {
                TileImage.Failed -> retry.add(tile)
                TileImage.Missing -> continue
                is TileImage.Available -> {
                    present = true
                    session.prepare {
                        val input = result.image.rgba
                        currentCoroutineContext().ensureActive()
                        if (result.image.width == edge && result.image.height == edge) {
                            for (y in 0 until edge) {
                                val target = ((row * edge + y) * width + column * edge) * 4
                                input.copyInto(pixels, target, y * edge * 4, (y + 1) * edge * 4)
                            }
                            return@prepare
                        }
                        for (y in 0 until edge) for (x in 0 until edge) {
                            val target = ((row * edge + y) * width + column * edge + x) * 4
                            val origin = (y * size + x) * step * 4
                            for (channel in 0..3) {
                                var sum = 0
                                for (dy in 0 until step) for (dx in 0 until step) {
                                    sum += input[origin + (dy * size + dx) * 4 + channel].toInt() and 255
                                }
                                pixels[target + channel] = ((sum + step * step / 2) / (step * step)).toByte()
                            }
                        }
                    }
                }
            }
        }
        return when {
            present -> TileImage.Available(MirPixels(width, height, pixels), retry)
            retry.isNotEmpty() -> TileImage.Failed
            else -> TileImage.Missing
        }
    }

    private fun retain(address: Address, image: TileImage.Available) {
        cachedBytes -= cache.remove(address)?.cost ?: 0
        cachedBytes += image.cost
        cache[address] = image
        val limit = if (address.indexed) cacheLimit + 24 * 1024 * 1024 else cacheLimit
        while (cachedBytes > limit || cache.size > 2 * FRAME_TILES) {
            val oldest = cache.entries.iterator()
            cachedBytes -= oldest.next().value.cost
            oldest.remove()
        }
        image.inspection?.let { fresh ->
            val detail = fresh.detail
            val parent = address.copy(column = address.column - detail.x, row = address.row - detail.y)
            image.parent = parent
            for (sibling in cache.values) {
                if (sibling.parent == parent && sibling.recoverable) {
                    sibling.inspection = VectorInspection(fresh.source, fresh.drawing, checkNotNull(sibling.detail))
                    sibling.evicted = false
                }
            }
            trimSharedInspections(cache.values, inspectionBytes, { it.inspection?.source }, { it.estimatedBytes }) {
                it.oversized = checkNotNull(it.inspection).source.estimatedBytes > inspectionBytes
                it.evicted = true
                it.inspection = null
            }
        }
    }

    private fun plan(camera: MapCameraSnapshot, previous: Int?, options: VectorOptions): List<Placement> {
        if (layers.isEmpty() || camera.layout.width <= 0 || camera.layout.height <= 0) return emptyList()
        val pyramid = camera.pyramid
        // Dense tiles can fall back to quarter-size previews during GPU uploads.
        val budgetEdge = if (session.denseGrid && !options.economy) pyramid.tileSize / 2 else pyramid.tileSize
        val limit = minOf(FRAME_TILES, FRAME_BYTES / (budgetEdge * budgetEdge * 4)) / layers.size
        if (layers.size > FRAME_TILES) return emptyList()
        val candidates = (pyramid.levels.max downTo pyramid.levels.min).filter { levels == null || it in levels }
        val ideal = idealLevel(camera)
        if (!ideal.isFinite()) return emptyList()
        val nearest = candidates.minByOrNull { abs(it - ideal) } ?: return emptyList()
        val preferred = previous?.takeIf {
            it in candidates && abs(it - ideal) <= abs(nearest - ideal) + 2 * LEVEL_HYSTERESIS
        } ?: nearest
        val window = camera.visibleWindow
        val visible = camera.coverageWindow
        val coverage = camera.pyramid.contentBounds?.let {
            MapWindow(maxOf(it.left, visible.left), maxOf(it.top, visible.top),
                minOf(it.right, visible.right), minOf(it.bottom, visible.bottom))
        } ?: visible
        if (coverage.left >= coverage.right || coverage.top >= coverage.bottom) return emptyList()
        val footprint = if (camera.perspective != null && !camera.elevatedSurface) TiltFootprint(camera) else null
        val scanLimit = if (footprint == null) limit else limit * 16
        for (absolute in candidates) {
            if (absolute > preferred) continue
            val level = absolute - pyramid.levels.min
            val factor = 2.0.pow(level)
            val x = axis(window.left, window.right, coverage.left, coverage.right, pyramid.columns * factor, camera.layout.width) ?: continue
            val y = axis(window.top, window.bottom, coverage.top, coverage.bottom, pyramid.rows * factor, camera.layout.height) ?: continue
            if (x.last - x.first >= scanLimit || y.last - y.first >= scanLimit) continue
            // A pan can add a boundary tile. Leave headroom when promoting to a finer level.
            val admissionLimit = if (previous != null && absolute > previous) limit - limit / 8 else limit
            val count = (x.last - x.first + 1) * (y.last - y.first + 1)
            if (count > scanLimit || footprint == null && count > admissionLimit) continue
            val result = buildList {
                for (layer in layers) for (row in y.first..y.last) for (column in x.first..x.last) {
                    val left = x.pixel(column, 0)
                    val right = x.pixel(column, 1)
                    val top = y.pixel(row, 0)
                    val bottom = y.pixel(row, 1)
                    if (footprint != null && !footprint.intersects(left, top, right, bottom)) continue
                    if (size >= admissionLimit * layers.size) {
                        clear()
                        return@buildList
                    }
                    val xy = floatArrayOf(left, top, right, top, right, bottom, left, bottom)
                    if (xy.all { (it * 2f).isFinite() }) {
                        add(Placement(Address(layer.id, level, row, column, night = options.night,
                            indexed = options.path != MapVectorPath.Cpu, inspect = options.inspection), layer.opacity, xy))
                    }
                }
            }
            if (result.isNotEmpty()) return result
        }
        if (pyramid.levels.min !in candidates) return emptyList()
        val x = axis(window.left, window.right, coverage.left, coverage.right, pyramid.columns.toDouble(), camera.layout.width) ?: return emptyList()
        val y = axis(window.top, window.bottom, coverage.top, coverage.bottom, pyramid.rows.toDouble(), camera.layout.height) ?: return emptyList()
        // Align pages to the source grid so small pans reuse decoded overviews.
        for (step in listOf(2, 4, 8, 16, 32, 64)) {
            if (pyramid.tileSize % step != 0) continue
            // Keep pages small enough to publish progressively while reducing texels per tile.
            val stride = overviewStride(pyramid, step)
            val columns = x.first / stride..x.last / stride
            val rows = y.first / stride..y.last / stride
            val pages = (columns.last - columns.first + 1) * (rows.last - rows.first + 1)
            if (pages > FRAME_TILES / layers.size) continue
            // Edge pages allocate only their covered texels, even when a full tile per layer would exceed the budget.
            val edge = pyramid.tileSize / step
            val width = overviewPixels(columns, pyramid.columns, stride, edge)
            val height = overviewPixels(rows, pyramid.rows, stride, edge)
            if (width * height * 4 * layers.size > FRAME_BYTES) continue
            return buildList {
                for (layer in layers) for (r in rows) for (c in columns) {
                    val column = c * stride
                    val row = r * stride
                    val w = minOf(stride, pyramid.columns - column.toInt())
                    val h = minOf(stride, pyramid.rows - row.toInt())
                    val left = x.pixel(column, 0)
                    val right = x.pixel(column, w)
                    val top = y.pixel(row, 0)
                    val bottom = y.pixel(row, h)
                    val address = Address(layer.id, 0, row, column, stride, w, h, options.night, sampleStep = step)
                    add(Placement(address, layer.opacity, floatArrayOf(left, top, right, top, right, bottom, left, bottom)))
                }
            }
        }
        return emptyList()
    }

    private fun overviewStride(pyramid: TilePyramid, step: Int): Int {
        if (step <= 8) return step
        // Size against the entire matrix so a pan cannot change the cache grid.
        val compact = step * 3 / 8
        val across = (pyramid.columns - 1L) / compact + 1
        val down = (pyramid.rows - 1L) / compact + 1
        return if (across * down <= FRAME_TILES / layers.size) compact else step / 2
    }

    private fun overviewPixels(pages: LongRange, tiles: Int, stride: Int, edge: Int): Long {
        val end = minOf((pages.last + 1) * stride, tiles.toLong())
        return (end - pages.first * stride) * edge
    }

    private fun idealLevel(camera: MapCameraSnapshot) =
        camera.pyramid.levels.max + log2(camera.fitScale) + log2(camera.viewport.scale)

    private data class Address(
        val layer: String, val level: Int, val row: Long, val column: Long,
        val stride: Int = 1, val columns: Int = 1, val rows: Int = 1, val night: Boolean = false,
        val indexed: Boolean = false, val inspect: Boolean = false, val sampleStep: Int = 1,
    )
    private class PlannedFrame(val coarse: MirTileFrame, val addresses: List<Address>, val expected: Int, val refinementLevel: Int, val vector: Boolean)
    private class Placement(val address: Address, val opacity: Float, val xy: FloatArray)
    private class TileCompletion(val address: Address, val job: Job, val outcome: TileImage, val cancelled: Boolean = false)
    private class TileFailure(val count: Int, val completedAt: TimeMark)

    private sealed interface TileImage {
        class Available(
            val image: MirPixels,
            val retry: Set<Address> = emptySet(),
            val vector: Boolean = false,
            val batch: VectorTileBatch? = null,
            val names: List<bes.max.mir.VectorName> = emptyList(),
            var inspection: VectorInspection? = null,
        ) : TileImage {
            val detail = inspection?.detail
            var parent: Address? = null
            var oversized = false
            var evicted = false
            val recoverable get() = evicted && !oversized
            val cost = image.rgba.size + (image.indexed?.size ?: 0) + (image.preview?.rgba?.size ?: 0) + names.sumOf { 128 + it.text.length * 2 + it.path.size * 32 } + (batch?.let { 4096 + 80 * it.mesh.size } ?: 0)
        }
        data object Missing : TileImage
        data object Failed : TileImage
    }

    private class Axis(val first: Long, val last: Long, val offset: Double, val pixelsPerTile: Double) {
        fun pixel(tile: Long, edge: Int) = ((offset + (tile - first) + edge) * pixelsPerTile).toFloat()
    }

    private fun axis(start: Double, end: Double, low: Double, high: Double, count: Double, pixels: Int): Axis? {
        if (!start.isFinite() || !end.isFinite() || end <= start || high <= 0.0 || low >= 1.0) return null
        val origin = start * count
        val first = floor(low.coerceAtLeast(0.0) * count).toLong()
        val exclusive = ceil(high.coerceAtMost(1.0) * count)
        // 2^63 is a valid exclusive edge but cannot be represented as a Long.
        val last = if (exclusive >= Long.MAX_VALUE.toDouble()) Long.MAX_VALUE else exclusive.toLong() - 1
        if (last < first) return null
        return Axis(first, last, first.toDouble() - origin, pixels / ((end - start) * count))
    }
}
