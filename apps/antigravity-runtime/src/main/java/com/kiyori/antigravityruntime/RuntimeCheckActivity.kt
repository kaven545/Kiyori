package com.kiyori.antigravityruntime

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.IBinder
import com.kiyori.engine.ipc.antigravity.BIND_ACTION
import com.kiyori.engine.ipc.antigravity.COMPONENT

/** 仅响应同签名宿主的显式检查，不接收账号参数，也不启动 CLI 或执行登录。 */
class RuntimeCheckActivity : Activity() {
    private var registered = false
    private val timeout = Runnable { complete(false) }
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            complete(name == ComponentName(this@RuntimeCheckActivity, AntigravityService::class.java) && service.isBinderAlive)
        }
        override fun onServiceDisconnected(name: ComponentName) = complete(false)
        override fun onBindingDied(name: ComponentName) = complete(false)
        override fun onNullBinding(name: ComponentName) = complete(false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val host = if (packageName == "$COMPONENT.clone") "com.kiyori.clone" else "com.kiyori"
        if (callingPackage != host || packageManager.checkSignatures(packageName, host) != PackageManager.SIGNATURE_MATCH) {
            finish()
            return
        }
        title = "正在检查 Antigravity 服务…"
        window.decorView.postDelayed(timeout, 10_000L)
        val service = Intent(this, AntigravityService::class.java).setAction(BIND_ACTION)
        registered = true
        try {
            if (!bindService(service, connection, Context.BIND_AUTO_CREATE)) complete(false)
        } catch (_: RuntimeException) {
            complete(false)
        }
    }

    private fun complete(ready: Boolean) {
        if (isFinishing || isDestroyed) return
        release()
        // 只报告组件内部绑定是否成功。宿主仍须重新验证身份并独立建立跨进程连接。
        setResult(if (ready) RESULT_OK else RESULT_FIRST_USER)
        finish()
    }

    private fun release() {
        window.decorView.removeCallbacks(timeout)
        if (registered) {
            registered = false
            runCatching { unbindService(connection) }
        }
    }

    override fun onDestroy() {
        release()
        super.onDestroy()
    }
}
