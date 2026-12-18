package com.ai.assistance.showerclient

import android.os.IBinder
import com.ai.assistance.shower.IShowerService
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Global registry for the active Shower Binder service.
 *
 * Verifies liveness via both isBinderAlive and pingBinder, and links a DeathRecipient
 * so server exit clears stale proxies immediately instead of letting the next open fail.
 */
object ShowerBinderRegistry {

    private const val TAG = "ShowerBinderRegistry"
    private val lock = Any()
    private val deathListeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile
    private var service: IShowerService? = null
    private var linkedBinder: IBinder? = null
    private var linkedRecipient: IBinder.DeathRecipient? = null

    fun addDeathListener(listener: () -> Unit) {
        deathListeners.addIfAbsent(listener)
    }

    private fun isBinderResponsive(binder: IBinder?): Boolean {
        if (binder == null) return false
        return try {
            binder.isBinderAlive && binder.pingBinder()
        } catch (_: Exception) {
            false
        }
    }

    private fun notifyDeathListeners() {
        deathListeners.forEach { listener ->
            runCatching { listener() }
        }
    }

    fun setService(newService: IShowerService?) {
        var cleared = false
        synchronized(lock) {
            val prevBinder = linkedBinder
            val prevRecipient = linkedRecipient
            if (prevBinder != null && prevRecipient != null) {
                runCatching { prevBinder.unlinkToDeath(prevRecipient, 0) }
            }
            linkedBinder = null
            linkedRecipient = null
            service = newService

            val binder = newService?.asBinder()
            if (binder != null) {
                val recipient = IBinder.DeathRecipient {
                    var died = false
                    synchronized(lock) {
                        if (service === newService) {
                            service = null
                            linkedBinder = null
                            linkedRecipient = null
                            died = true
                        }
                    }
                    if (died) {
                        ShowerLog.w(TAG, "Shower Binder died; cleared cached service")
                        notifyDeathListeners()
                    }
                }
                val linked = runCatching {
                    binder.linkToDeath(recipient, 0)
                    true
                }.getOrDefault(false)
                if (linked) {
                    linkedBinder = binder
                    linkedRecipient = recipient
                } else if (!isBinderResponsive(binder)) {
                    service = null
                    cleared = true
                }
            } else {
                cleared = true
            }
        }
        val alive = newService?.asBinder()?.let(::isBinderResponsive) == true
        ShowerLog.d(TAG, "setService: service=$newService alive=$alive")
        if (cleared) {
            notifyDeathListeners()
        }
    }

    fun getService(): IShowerService? = service

    fun hasAliveService(): Boolean {
        val current = service ?: return false
        val binder = current.asBinder()
        val alive = isBinderResponsive(binder)
        if (!alive) {
            var cleared = false
            synchronized(lock) {
                if (service === current) {
                    service = null
                    linkedBinder = null
                    linkedRecipient = null
                    cleared = true
                }
            }
            if (cleared) {
                ShowerLog.w(TAG, "hasAliveService: detected unresponsive binder, cleared cache")
                notifyDeathListeners()
            }
        }
        ShowerLog.d(TAG, "hasAliveService: binder=$binder alive=$alive")
        return alive
    }
}
