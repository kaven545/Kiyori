package com.kiyori.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch

private const val DEFAULT_MODEL_CONFIG_AUTO_SAVE_DEBOUNCE_MS = 700L

private val modelConfigSaveCoordinatorScope =
    CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

@Stable
class ModelConfigSaveCoordinator(
    private val backgroundScope: CoroutineScope = modelConfigSaveCoordinatorScope,
) {
    private data class Registration(
        val token: Long,
        val action: suspend (Boolean) -> Unit,
    )

    private val saveActions = LinkedHashMap<String, Registration>()
    private var nextToken = 0L
    private val backgroundFlushJobs = LinkedHashSet<Job>()
    private val backgroundFlushFailures = LinkedHashMap<String, Exception>()
    private val lock = Any()

    fun register(key: String, action: suspend (Boolean) -> Unit) {
        synchronized(lock) {
            saveActions[key] = Registration(++nextToken, action)
            // A fresh owner of the same key must not inherit a failure from a disposed owner.
            backgroundFlushFailures.remove(key)
        }
    }

    fun unregister(key: String) {
        synchronized(lock) {
            saveActions.remove(key)
            // Failures are only meaningful while their owner can still surface/retry them.
            // Keeping them after unregister used to make every later flushAll throw the same
            // stale exception forever.
            backgroundFlushFailures.remove(key)
        }
    }

    suspend fun flushAll(showSuccess: Boolean = false) {
        while (true) {
            val pendingJobs = synchronized(lock) { backgroundFlushJobs.toList() }
            if (pendingJobs.isEmpty()) {
                break
            }
            pendingJobs.joinAll()
        }

        val actions =
            synchronized(lock) {
                saveActions.entries.map { Triple(it.key, it.value.token, it.value.action) }
            }
        var firstFailure: Exception? = null
        actions.forEach { (key, token, action) ->
            try {
                action(showSuccess)
                synchronized(lock) {
                    if (saveActions[key]?.token == token) {
                        backgroundFlushFailures.remove(key)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val stillOwned = synchronized(lock) { saveActions[key]?.token == token }
                if (!stillOwned) {
                    // The owner disposed/replaced while the action was running; its failure must
                    // not poison a later owner or an unrelated flushAll.
                    return@forEach
                }
                synchronized(lock) {
                    backgroundFlushFailures[key] = e
                }
                if (firstFailure == null) {
                    firstFailure = e
                }
            }
        }
        val unresolvedFailure =
            firstFailure ?: synchronized(lock) { backgroundFlushFailures.values.firstOrNull() }
        unresolvedFailure?.let { throw it }
    }

    fun flushAllInBackground(showSuccess: Boolean = false) {
        backgroundScope.launch {
            runCatching {
                flushAll(showSuccess)
            }
        }
    }

    fun flushInBackground(key: String, showSuccess: Boolean = false) {
        val registration =
            synchronized(lock) {
                saveActions[key]
            } ?: return
        val token = registration.token

        val job = backgroundScope.launch(start = CoroutineStart.LAZY) {
            try {
                registration.action(showSuccess)
                synchronized(lock) {
                    if (saveActions[key]?.token == token) {
                        backgroundFlushFailures.remove(key)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                synchronized(lock) {
                    // Do not attach a completion failure to a key that has since been
                    // unregistered or re-registered by a different owner.
                    if (saveActions[key]?.token == token) {
                        backgroundFlushFailures[key] = e
                    }
                }
            }
        }
        synchronized(lock) {
            backgroundFlushJobs.add(job)
        }
        job.invokeOnCompletion {
            synchronized(lock) {
                backgroundFlushJobs.remove(job)
            }
        }
        job.start()
    }
}

@Composable
fun rememberModelConfigSaveCoordinator(): ModelConfigSaveCoordinator {
    return remember { ModelConfigSaveCoordinator() }
}

@Composable
fun RegisterModelConfigSaveAction(
    coordinator: ModelConfigSaveCoordinator,
    key: String,
    action: suspend (Boolean) -> Unit
) {
    // Keep the action state scoped to the key. When the key changes (config switch),
    // DisposableEffect disposes the OLD key after composition has already produced the new
    // action lambda; a shared rememberUpdatedState would make the old key's final flush run
    // the new config's action and lose the previous config's pending edits.
    val actionState = remember(key) { mutableStateOf(action) }
    actionState.value = action

    DisposableEffect(coordinator, key, actionState) {
        coordinator.register(key) { showSuccess ->
            actionState.value(showSuccess)
        }

        onDispose {
            coordinator.flushInBackground(key, showSuccess = false)
            coordinator.unregister(key)
        }
    }
}

@OptIn(kotlinx.coroutines.FlowPreview::class)
@Composable
fun <T> DebouncedModelConfigAutoSaveEffect(
    effectKey: Any,
    valueProvider: () -> T,
    persist: suspend (T) -> Unit,
    onError: (Exception) -> Unit,
    debounceMillis: Long = DEFAULT_MODEL_CONFIG_AUTO_SAVE_DEBOUNCE_MS
) {
    val latestPersist by rememberUpdatedState(persist)
    val latestOnError by rememberUpdatedState(onError)

    androidx.compose.runtime.LaunchedEffect(effectKey) {
        snapshotFlow { valueProvider() }
            .drop(1)
            .debounce(debounceMillis)
            .distinctUntilChanged()
            .collectLatest { value ->
                try {
                    latestPersist(value)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    latestOnError(e)
                }
            }
    }
}
