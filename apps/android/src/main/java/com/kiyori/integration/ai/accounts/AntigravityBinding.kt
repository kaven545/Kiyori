package com.kiyori.integration.ai.accounts

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.kiyori.engine.ipc.antigravity.AntigravitySessionContract
import com.kiyori.engine.ipc.antigravity.BIND_ACTION
import com.kiyori.engine.ipc.antigravity.CHECK_ACTIVITY
import com.kiyori.engine.ipc.antigravity.COMPONENT
import com.kiyori.engine.ipc.antigravity.PERMISSION
import com.kiyori.engine.ipc.antigravity.SERVICE

internal data class AntigravityInstallation(
    val issue: String? = null,
    val stopped: Boolean = false,
    val supportsCheck: Boolean = false,
    val supportsSession: Boolean = false,
    val lastUpdateTime: Long = 0L,
)

/** 一次检查使用一个绑定。包名按主包和分身配对，组件类名始终使用原 namespace。 */
internal class AntigravityBinding(private val app: Context) {
    private val target = if (app.packageName == "com.kiyori.clone") "$COMPONENT.clone" else COMPONENT
    val targetPackage: String get() = target
    val component = ComponentName(target, SERVICE)
    val sessionComponent = ComponentName(target, AntigravitySessionContract.SESSION_SERVICE)
    private val check = ComponentName(target, CHECK_ACTIVITY)
    private var registered: ServiceConnection? = null
    private var registeredSession: ServiceConnection? = null

    @Suppress("DEPRECATION")
    fun inspect(): AntigravityInstallation {
        val pm = app.packageManager
        val info = try {
            pm.getPackageInfo(target, PackageManager.GET_SERVICES or PackageManager.GET_ACTIVITIES or
                PackageManager.MATCH_DISABLED_COMPONENTS)
        } catch (_: PackageManager.NameNotFoundException) {
            return AntigravityInstallation("请安装与 Kiyori 配套的 Antigravity Runtime APK")
        }
        val application = info.applicationInfo
        if (application?.enabled != true) return AntigravityInstallation("配套组件已停用，请在系统应用管理中启用")
        if (pm.checkSignatures(app.packageName, target) != PackageManager.SIGNATURE_MATCH) {
            return AntigravityInstallation("组件签名不一致，请检查安装来源。旧版「Antigravity 验证」无法直接升级。")
        }
        if (app.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            return AntigravityInstallation("系统未授予绑定权限，请保留组件并覆盖安装同签名 Kiyori 主包")
        }
        val entry = info.services.orEmpty().singleOrNull { it.name == SERVICE }
            ?: return AntigravityInstallation("找不到账号服务，请更新配套 APK")
        fun enabled(name: ComponentName, declared: Boolean) = when (pm.getComponentEnabledSetting(name)) {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> declared
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            else -> false
        }
        if (!enabled(component, entry.enabled)) return AntigravityInstallation("账号服务已停用，请检查系统应用管理")
        if (!entry.exported || entry.permission != PERMISSION) return AntigravityInstallation("服务权限不匹配，请更新配套 APK")
        val sessionEntry = info.services.orEmpty().singleOrNull { it.name == AntigravitySessionContract.SESSION_SERVICE }
        val sessionReady = sessionEntry != null &&
            sessionEntry.exported &&
            sessionEntry.permission == PERMISSION &&
            enabled(sessionComponent, sessionEntry.enabled)
        return AntigravityInstallation(
            stopped = application.flags and ApplicationInfo.FLAG_STOPPED != 0,
            supportsCheck = info.activities.orEmpty().any {
                it.name == CHECK_ACTIVITY && it.exported && it.permission == PERMISSION && enabled(check, it.enabled)
            },
            supportsSession = sessionReady,
            lastUpdateTime = info.lastUpdateTime,
        )
    }

    fun checkIntent(): Intent? = if (inspect().supportsCheck) Intent().setComponent(check) else null

    fun bind(connection: ServiceConnection): Boolean {
        check(registered == null)
        // 返回 false 也可能已登记 ServiceDispatcher。统一由 finally 解除，避免反复检查积累连接。
        registered = connection
        val intent = Intent(BIND_ACTION).setComponent(component)
        return app.bindService(intent, connection, Context.BIND_AUTO_CREATE)
    }

    fun release() {
        val connection = registered ?: return
        registered = null
        runCatching { app.unbindService(connection) }
    }

    fun bindSession(connection: ServiceConnection): Boolean {
        check(registeredSession == null)
        registeredSession = connection
        val intent = Intent(AntigravitySessionContract.SESSION_BIND_ACTION).setComponent(sessionComponent)
        return app.bindService(intent, connection, Context.BIND_AUTO_CREATE)
    }

    fun releaseSession() {
        val connection = registeredSession ?: return
        registeredSession = null
        runCatching { app.unbindService(connection) }
    }
}
