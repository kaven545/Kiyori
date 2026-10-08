package com.ai.assistance.operit.core.player

import android.app.Service
import android.content.Intent
import android.os.*
import com.ai.assistance.operit.core.tools.javascript.QuickJsNativeRuntime
import com.kiyori.runtime.player.MusicSourceFailure
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.json.JSONArray
import org.json.JSONObject

/** isolatedProcess：脚本崩溃与应用隔离。网络只由宿主校验并代理，不加载通用 JsEngine。 */
class MusicSourceService : Service() {
    private val worker = HandlerThread("MusicSource").apply { start() }
    private val watchdog = Executors.newSingleThreadScheduledExecutor()
    private var runtime: QuickJsNativeRuntime? = null
    private val messenger = Messenger(Handler(worker.looper) { message ->
        val reply = message.replyTo ?: return@Handler true
        // native 死循环也受期限约束；隔离进程退出令主进程收到连接断开，不能无限占线程。
        val deadline = watchdog.schedule({ Process.killProcess(Process.myPid()) }, 3, TimeUnit.SECONDS)
        var failure = MusicSourceFailure.RUNTIME
        fun fail() = reply.send(Message.obtain(null, 11).apply {
            data = Bundle().apply { putString("failure", failure.name) }
        })
        try {
            val data = message.data
            if (message.what == 1) {
                runtime?.close()
                runtime = QuickJsNativeRuntime.create(object : QuickJsNativeRuntime.HostBridge {
                    override fun onCall(method: String, argsJson: String?): String? = error("Host access denied")
                }, 32L * 1024 * 1024, 512L * 1024)
                eval(assets.open("music/lx_bridge.js").bufferedReader().use { it.readText() })
                failure = MusicSourceFailure.SCRIPT
                val script = data.getString("script") ?: error("Missing source")
                require(script.toByteArray().size <= 256 * 1024)
                eval(script)
            } else if (message.what == 2) {
                failure = MusicSourceFailure.SCRIPT
                eval("__musicReply(${data.getInt("id")},${data.getString("response") ?: "null"},${JSONObject.quote(data.getString("error").orEmpty())})")
            } else if (message.what == 3) {
                failure = MusicSourceFailure.SCRIPT
                val action = data.getString("action") ?: error("Missing action")
                JSONObject(action)
                eval("__musicAction($action)")
            }
            runtime!!.executePendingJobs(128)
            failure = MusicSourceFailure.RESPONSE
            val state = eval("__musicPoll()")
            require(state.length <= 256 * 1024)
            reply.send(Message.obtain(null, 10).apply { this.data = Bundle().apply { putString("state", state) } })
        } catch (_: Exception) {
            // 隔离脚本可能包含私有地址、Key 或服务端错误；只回传固定阶段文案。
            fail()
        } catch (_: LinkageError) {
            // 缺失或 ABI 不匹配的 native 库属于环境失败，不能让绑定一直等到总超时。
            failure = MusicSourceFailure.RUNTIME
            fail()
        } finally { deadline.cancel(false) }
        true
    })
    private fun eval(script: String): String {
        val result = runtime!!.eval(script, "<music-source>")
        check(result.success) { "音乐脚本执行失败" }
        return if (result.valueJson == null) "" else JSONArray("[${result.valueJson}]").optString(0)
    }
    override fun onBind(intent: Intent): IBinder = messenger.binder
    override fun onDestroy() {
        // 仅在此服务实例销毁时释放，避免旧 onUnbind 清理新绑定初始化的 runtime。
        Handler(worker.looper).post { runtime?.close(); runtime = null }
        worker.quitSafely(); watchdog.shutdown(); super.onDestroy()
    }
}
