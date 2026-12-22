package com.kiyori.platform.engines

import android.os.SystemClock
import com.kiyori.capability.engines.RuntimeInstallState
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class ProbeSource {
    STATIC,
    DETAIL_AUTO,
    MANUAL,
    SELF_CHECK_RETURN,
    LIVE_HANDSHAKE,
}

internal sealed interface ProbeEvent {
    val installationKey: String
    val generation: Long

    data class StaticOk(
        override val installationKey: String,
        override val generation: Long,
        val result: CompanionRuntimeProbeResult,
    ) : ProbeEvent

    data class Started(
        override val installationKey: String,
        override val generation: Long,
        val source: ProbeSource,
    ) : ProbeEvent

    data class Finished(
        override val installationKey: String,
        override val generation: Long,
        val result: CompanionRuntimeProbeResult,
        val finishedElapsedMs: Long,
        val source: ProbeSource,
    ) : ProbeEvent
}

internal data class ComponentInspection(
    val result: CompanionRuntimeProbeResult,
    val checking: Boolean = false,
    val checkedAtElapsedMs: Long? = null,
    val installationKey: String = result.installationKey,
    val generation: Long = 0L,
    val source: ProbeSource = ProbeSource.STATIC,
    val selfCheckReturnedPendingConnect: Boolean = false,
) {
    fun isFresh(nowElapsedMs: Long, ttlMs: Long = FRESHNESS_TTL_MS): Boolean {
        val checked = checkedAtElapsedMs ?: return false
        if (result.state == RuntimeInstallState.VERIFYING) return false
        return (nowElapsedMs - checked) in 0L..ttlMs
    }

    companion object {
        const val FRESHNESS_TTL_MS = 60_000L
    }
}

/** Pure generation-monotone state reducer. Static checks never refresh live handshake timestamps. */
internal fun reduceProbe(current: ComponentInspection, event: ProbeEvent): ComponentInspection = when {
    event.installationKey != current.installationKey -> current
    event.generation < current.generation -> current
    event is ProbeEvent.StaticOk -> current.copy(
        result = reconcileComponentProbe(current.result, event.result),
    )
    event is ProbeEvent.Started -> current.copy(
        checking = true,
        generation = event.generation,
        source = event.source,
    )
    event is ProbeEvent.Finished -> current.copy(
        result = event.result,
        checking = false,
        checkedAtElapsedMs = event.finishedElapsedMs,
        generation = event.generation,
        source = event.source,
        selfCheckReturnedPendingConnect = false,
    )
    else -> current
}

/** One-shot self-check round-trip tracker (Section 3.3). */
internal data class SelfCheckTrip(
    val id: Long,
    val installKey: String,
    val launched: Boolean = false,
    val leftHost: Boolean = false,
)

internal class SelfCheckTripCoordinator {
    private val lock = Any()
    private val nextId = AtomicLong(1L)
    private var pending: SelfCheckTrip? = null

    fun beginLaunch(installKey: String): Long = synchronized(lock) {
        val id = nextId.getAndIncrement()
        pending = SelfCheckTrip(id = id, installKey = installKey, launched = false, leftHost = false)
        id
    }

    fun markLaunched(id: Long, success: Boolean) = synchronized(lock) {
        val cur = pending ?: return
        if (cur.id != id) return
        if (success) {
            pending = cur.copy(launched = true)
        } else {
            pending = null
        }
    }

    fun markHostLeft() = synchronized(lock) {
        val cur = pending ?: return
        if (cur.launched) {
            pending = cur.copy(leftHost = true)
        }
    }

    fun clear() = synchronized(lock) {
        pending = null
    }

    fun takeProbeOnReturn(activeInstallKey: String): Long? = synchronized(lock) {
        val trip = pending ?: return null
        if (trip.installKey != activeInstallKey) {
            pending = null
            return null
        }
        if (!trip.launched || !trip.leftHost) return null
        pending = null
        trip.id
    }
}

/**
 * Shared component diagnostics owner across directory, settings, and plugin surfaces.
 * Never authorizes a runtime open; coalesces concurrent checks per installation key via a
 * shared Deferred outside any long-held lock, and reflects real `bindAndHello` handshakes.
 */
internal class CodexComponentDiagnostics(
    private val connector: RuntimeConnector,
    private val elapsedClockMillis: () -> Long = {
        runCatching { SystemClock.elapsedRealtime() }.getOrElse { System.currentTimeMillis() }
    },
    private val probeLiveFn: suspend () -> CompanionRuntimeProbeResult = { connector.probeLive() },
    private val inspectStaticFn: () -> CompanionRuntimeProbeResult = { connector.inspectInstalledStatic() },
) {
    private val lock = Any()
    private val generationSeq = AtomicLong(1L)
    private val selfCheckTrips = SelfCheckTripCoordinator()
    private val probeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private data class InFlightProbe(
        val installationKey: String,
        val generation: Long,
        val deferred: CompletableDeferred<CompanionRuntimeProbeResult>,
    )

    private var inFlight: InFlightProbe? = null
    private val state = MutableStateFlow(
        ComponentInspection(
            result = CompanionRuntimeProbeResult(connector.companionPackageName(), RuntimeInstallState.VERIFYING),
        ),
    )
    val inspection = state.asStateFlow()

    init {
        connector.setLiveHandshakeObserver { liveResult ->
            recordLiveHandshake(liveResult)
        }
    }

    fun beginSelfCheckLaunch(): Boolean {
        val staticProbe = inspectStaticFn()
        if (!staticProbe.supportsSelfCheck) return false
        val tripId = selfCheckTrips.beginLaunch(staticProbe.installationKey)
        val ok = connector.openSelfCheck()
        selfCheckTrips.markLaunched(tripId, ok)
        return ok
    }

    fun onHostPaused() {
        selfCheckTrips.markHostLeft()
    }

    fun onLeaveCodexDetails() {
        selfCheckTrips.clear()
    }

    suspend fun onResume() = withContext(Dispatchers.IO) {
        val installed = inspectStaticFn()
        val shouldAutoProbeReturn = synchronized(lock) {
            applyStaticLocked(installed)
            selfCheckTrips.takeProbeOnReturn(installed.installationKey) != null
        }
        if (shouldAutoProbeReturn && installed.state == RuntimeInstallState.VERIFYING) {
            synchronized(lock) {
                state.value = state.value.copy(selfCheckReturnedPendingConnect = true)
            }
            checkComponent(source = ProbeSource.SELF_CHECK_RETURN, force = true)
        }
    }

    /**
     * Foreground check when entering Codex details: if statically verified and no fresh live
     * result exists, performs a single coalesced local handshake without blocking first frame.
     */
    suspend fun onDetailEntered() = withContext(Dispatchers.IO) {
        val installed = inspectStaticFn()
        val needsCheck = synchronized(lock) {
            applyStaticLocked(installed)
            val cur = state.value
            installed.state == RuntimeInstallState.VERIFYING &&
                !cur.isFresh(elapsedClockMillis()) &&
                !cur.checking
        }
        if (needsCheck) {
            checkComponent(source = ProbeSource.DETAIL_AUTO, force = false)
        }
    }

    suspend fun checkComponent(
        source: ProbeSource = ProbeSource.MANUAL,
        force: Boolean = true,
    ) = withContext(Dispatchers.IO) {
        val installed = inspectStaticFn()
        if (installed.state != RuntimeInstallState.VERIFYING) {
            synchronized(lock) {
                applyStaticLocked(installed)
            }
            return@withContext
        }
        val installKey = installed.installationKey
        val (shared, isLeader, gen) = synchronized(lock) {
            applyStaticLocked(installed)
            val existing = inFlight
            if (existing != null && existing.installationKey == installKey && !existing.deferred.isCompleted) {
                Triple(existing.deferred, false, existing.generation)
            } else if (!force && state.value.isFresh(elapsedClockMillis())) {
                Triple(null, false, state.value.generation)
            } else {
                val nextGen = generationSeq.incrementAndGet()
                val deferred = CompletableDeferred<CompanionRuntimeProbeResult>()
                inFlight = InFlightProbe(installKey, nextGen, deferred)
                state.value = reduceProbe(state.value, ProbeEvent.Started(installKey, nextGen, source))
                Triple(deferred, true, nextGen)
            }
        }
        if (shared == null) return@withContext
        if (isLeader) {
            // Execute live Binder/CLI probe on a supervisor worker outside the short state lock.
            probeScope.launch {
                val outcome = try {
                    val checked = probeLiveFn()
                    val postStatic = inspectStaticFn()
                    reconcileComponentProbe(checked, postStatic)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Exception) {
                    installed.copy(
                        state = RuntimeInstallState.FAULTED,
                        diagnosticCode = "PROBE_FAILED",
                        supportedCapabilities = emptyList(),
                        cliVersion = null,
                    )
                }
                val finishedAt = elapsedClockMillis()
                synchronized(lock) {
                    if (inFlight?.generation == gen) {
                        inFlight = null
                    }
                    state.value = reduceProbe(
                        state.value,
                        ProbeEvent.Finished(
                            installationKey = outcome.installationKey,
                            generation = gen,
                            result = outcome,
                            finishedElapsedMs = finishedAt,
                            source = source,
                        ),
                    )
                }
                shared.complete(outcome)
            }
        }
        try {
            shared.await()
        } catch (cancel: CancellationException) {
            throw cancel
        }
    }

    /**
     * Records a real handshake observed during send, login, or model/list so stale stage-3
     * errors are cleared immediately without polluting local state with network/auth errors.
     */
    fun recordLiveHandshake(liveResult: CompanionRuntimeProbeResult) {
        val nowElapsed = elapsedClockMillis()
        synchronized(lock) {
            val cur = state.value
            if (cur.installationKey != liveResult.installationKey) {
                val gen = generationSeq.incrementAndGet()
                state.value = ComponentInspection(
                    result = liveResult,
                    checking = false,
                    checkedAtElapsedMs = nowElapsed,
                    installationKey = liveResult.installationKey,
                    generation = gen,
                    source = ProbeSource.LIVE_HANDSHAKE,
                )
                return
            }
            val gen = generationSeq.incrementAndGet()
            state.value = reduceProbe(
                cur,
                ProbeEvent.Finished(
                    installationKey = liveResult.installationKey,
                    generation = gen,
                    result = liveResult,
                    finishedElapsedMs = nowElapsed,
                    source = ProbeSource.LIVE_HANDSHAKE,
                ),
            )
        }
    }

    private fun applyStaticLocked(installed: CompanionRuntimeProbeResult) {
        val cur = state.value
        val nextKey = installed.installationKey
        if (installed.state != RuntimeInstallState.VERIFYING) {
            // Static install/signature/permission failure overrides everything immediately.
            val gen = generationSeq.incrementAndGet()
            if (inFlight?.installationKey != nextKey) inFlight = null
            state.value = ComponentInspection(
                result = installed,
                checking = false,
                checkedAtElapsedMs = null,
                installationKey = nextKey,
                generation = gen,
                source = ProbeSource.STATIC,
            )
            return
        }
        if (cur.installationKey != nextKey) {
            val gen = generationSeq.incrementAndGet()
            inFlight = null
            state.value = ComponentInspection(
                result = installed,
                checking = false,
                checkedAtElapsedMs = null,
                installationKey = nextKey,
                generation = gen,
                source = ProbeSource.STATIC,
            )
        } else {
            state.value = reduceProbe(cur, ProbeEvent.StaticOk(nextKey, cur.generation, installed))
        }
    }
}

internal fun reconcileComponentProbe(
    previous: CompanionRuntimeProbeResult,
    installed: CompanionRuntimeProbeResult,
): CompanionRuntimeProbeResult {
    if (installed.state != RuntimeInstallState.VERIFYING || installed.installedAt == null ||
        previous.packageName != installed.packageName || previous.installedAt != installed.installedAt ||
        previous.state == RuntimeInstallState.VERIFYING || previous.issue?.stage?.let { it <= 2 } == true
    ) return installed
    return previous
}
