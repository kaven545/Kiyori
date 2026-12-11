package com.kiyori.platform.lifecycle

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 接收 Android lifecycle facts 后执行产品集成。
 *
 * platform owner 只报告已经完成的状态迁移，避免重新持有 Operit plugin、AI、Player 或窗口
 * 副作用；否则 lifecycle facts 会再次与上层运行时实现绑定。
 */
internal interface KiyoriActivityLifecycleObserver {
    fun onActivityCreated(activity: Activity, activeActivityCount: Int)

    fun onActivityStarted(activity: Activity, enteredForeground: Boolean)

    fun onActivityResumed(activity: Activity)

    fun onActivityPaused(activity: Activity)

    fun onActivityStopped(activity: Activity, enteredBackground: Boolean)

    fun onActivityDestroyed(activity: Activity, activeActivityCount: Int)
}

/**
 * 当前进程的纯 Activity lifecycle facts。
 *
 * 该类不注册 Android callback，也不执行窗口、服务或 plugin 操作，便于独立验证状态边界。
 * 运行时只由 [KiyoriActivityLifecycle] 创建一个实例。
 */
internal class KiyoriActivityLifecycleFacts {
    private var currentActivity: WeakReference<Activity>? = null
    private val createdActivities = Collections.newSetFromMap(IdentityHashMap<Activity, Boolean>())
    private val startedActivities = Collections.newSetFromMap(IdentityHashMap<Activity, Boolean>())
    @Volatile
    private var isAppInForeground = false

    fun getCurrentActivity(): Activity? = currentActivity?.get()

    fun isAppInForeground(): Boolean = isAppInForeground

    fun onActivityCreated(activity: Activity): Int {
        createdActivities.add(activity)
        return createdActivities.size
    }

    fun onActivityStarted(activity: Activity): Boolean {
        startedActivities.add(activity)
        if (!isAppInForeground && startedActivities.isNotEmpty()) {
            isAppInForeground = true
            return true
        }
        return false
    }

    fun onActivityResumed(activity: Activity) {
        currentActivity = WeakReference(activity)
    }

    fun onActivityPaused(activity: Activity) {
        if (currentActivity?.get() == activity) {
            currentActivity?.clear()
        }
    }

    fun onActivityStopped(activity: Activity): Boolean {
        startedActivities.remove(activity)
        if (isAppInForeground && startedActivities.isEmpty()) {
            isAppInForeground = false
            return true
        }
        return false
    }

    fun onActivityDestroyed(activity: Activity): Int {
        if (currentActivity?.get() == activity) {
            currentActivity?.clear()
        }
        createdActivities.remove(activity)
        return createdActivities.size
    }
}

/**
 * 当前 Android 进程唯一的 Activity lifecycle fact owner 与 callback 注册 owner。
 *
 * 状态先更新，再把迁移结果交给 observer，保持旧实现中 plugin、服务与资源清理观察到的时序。
 */
object KiyoriActivityLifecycle : Application.ActivityLifecycleCallbacks {
    private var facts = KiyoriActivityLifecycleFacts()
    private val activityStoppedListeners = CopyOnWriteArrayList<(Activity) -> Unit>()
    private lateinit var observer: KiyoriActivityLifecycleObserver
    private var registeredApplication: Application? = null

    internal fun initialize(
        application: Application,
        observer: KiyoriActivityLifecycleObserver,
    ) {
        check(registeredApplication == null || registeredApplication === application) {
            "Activity lifecycle is already registered to another Application."
        }
        this.observer = observer
        if (registeredApplication === application) return
        application.registerActivityLifecycleCallbacks(this)
        registeredApplication = application
    }

    /** 模拟运行环境可终止 Application；注销后才能让同一 JVM 中的新应用注册唯一 owner。 */
    internal fun terminate(application: Application) {
        if (registeredApplication !== application) return
        application.unregisterActivityLifecycleCallbacks(this)
        registeredApplication = null
        activityStoppedListeners.clear()
        facts = KiyoriActivityLifecycleFacts()
    }

    fun getCurrentActivity(): Activity? = facts.getCurrentActivity()

    fun isAppInForeground(): Boolean = facts.isAppInForeground()

    /**
     * 注册只读的 Activity stopped 事实订阅者。
     *
     * Android callback 只能由这个 platform owner 注册；业务能力通过订阅事实接入，
     * 避免每个能力再次向 Application 注册第二个 lifecycle owner。
     */
    internal fun registerActivityStoppedListener(
        listener: (Activity) -> Unit,
    ): () -> Unit {
        activityStoppedListeners += listener
        return {
            activityStoppedListeners -= listener
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        observer.onActivityCreated(activity, facts.onActivityCreated(activity))
    }

    override fun onActivityStarted(activity: Activity) {
        observer.onActivityStarted(activity, facts.onActivityStarted(activity))
    }

    override fun onActivityResumed(activity: Activity) {
        facts.onActivityResumed(activity)
        observer.onActivityResumed(activity)
    }

    override fun onActivityPaused(activity: Activity) {
        facts.onActivityPaused(activity)
        observer.onActivityPaused(activity)
    }

    override fun onActivityStopped(activity: Activity) {
        observer.onActivityStopped(activity, facts.onActivityStopped(activity))
        activityStoppedListeners.forEach { listener ->
            listener(activity)
        }
    }

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {
        // 旧 owner 不使用该回调；保留接口实现和调用面。
    }

    override fun onActivityDestroyed(activity: Activity) {
        observer.onActivityDestroyed(
            activity,
            facts.onActivityDestroyed(activity),
        )
    }
}
