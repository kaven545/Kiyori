package com.kiyori.platform.engines

import com.kiyori.capability.engines.RuntimeInstallState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class ComponentInspection(
    val result: CompanionRuntimeProbeResult,
    val checking: Boolean = false,
)

/** A display snapshot shared by the directory, settings and plugin. Never authorizes a runtime open. */
internal class CodexComponentDiagnostics(private val connector: RuntimeConnector) {
    private val gate = Mutex()
    private val state = MutableStateFlow(ComponentInspection(
        CompanionRuntimeProbeResult(connector.companionPackageName(), RuntimeInstallState.VERIFYING),
    ))
    val inspection = state.asStateFlow()

    suspend fun onResume() = withContext(Dispatchers.IO) {
        gate.withLock {
            val installed = connector.inspectInstalledStatic()
            state.value = ComponentInspection(reconcileComponentProbe(state.value.result, installed))
        }
    }

    suspend fun checkComponent() = withContext(Dispatchers.IO) {
        gate.withLock {
            val before = state.value.result
            state.value = ComponentInspection(before, checking = true)
            try {
                val checked = connector.probeLive()
                // A package may have been replaced while Binder was performing its startup checks.
                state.value = ComponentInspection(reconcileComponentProbe(checked, connector.inspectInstalledStatic()))
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                state.value = ComponentInspection(before.copy(
                    state = RuntimeInstallState.FAULTED, diagnosticCode = "PROBE_FAILED",
                    supportedCapabilities = emptyList(), cliVersion = null,
                ))
            } finally {
                if (state.value.checking) state.value = ComponentInspection(before)
            }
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
