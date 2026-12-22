package com.kiyori.codexruntime

import android.app.Activity
import android.os.Bundle
import android.view.ViewGroup.LayoutParams
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.kiyori.engine.ipc.CodexIssue
import com.kiyori.engine.ipc.R as ContractR
import com.kiyori.engine.ipc.explanation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Explicit signature-protected entry. Consumes no Intent payload and returns no data. */
class RuntimeCheckActivity : Activity() {
    private val scope = CoroutineScope(Dispatchers.Main)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setTitle(ContractR.string.codex_self)
        val inset = (20 * resources.displayMetrics.density).toInt()
        val result = TextView(this).apply {
            textSize = 16f
            accessibilityLiveRegion = android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val code = TextView(this).apply {
            setTextIsSelectable(true)
            setPadding(0, inset / 2, 0, inset)
        }
        val check = Button(this).apply { setText(ContractR.string.codex_retry) }
        val back = Button(this).apply {
            setText(ContractR.string.codex_back)
            setOnClickListener { finish() }
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(inset, inset, inset, inset)
            listOf(result, code, check, back).forEach { addView(it, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT) }
        }
        setContentView(android.widget.ScrollView(this).apply { addView(column) })
        val supervisor = ProcessSupervisor(applicationContext)
        fun runCheck() {
            check.isEnabled = false
            code.text = ""
            result.setText(ContractR.string.codex_testing)
            scope.launch {
                try {
                    val status = withContext(Dispatchers.IO) { supervisor.checkStartup() }
                    result.setText(if (status == "READY") ContractR.string.codex_local_ok else CodexIssue.parse(status).explanation)
                    code.text = "Codex ${BuildConfig.CODEX_LOCK_CLI_VERSION} · $status"
                } catch (_: Throwable) {
                    result.setText(ContractR.string.codex_start)
                    code.text = "Codex ${BuildConfig.CODEX_LOCK_CLI_VERSION} · BINARY_START_FAILED"
                } finally {
                    check.isEnabled = true
                }
            }
        }
        check.setOnClickListener { runCheck() }
        runCheck()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
