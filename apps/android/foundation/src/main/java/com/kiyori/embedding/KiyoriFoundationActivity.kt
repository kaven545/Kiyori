package com.kiyori.embedding

import android.content.Intent
import android.os.Bundle
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine

/** 内部接入入口：页面销毁只解除桥接，不销毁原生领域 owner。 */
class KiyoriFoundationActivity : FlutterActivity() {
    companion object { private const val PICKER_SEQUENCE = "kiyori.file_access.next_picker_request" }
    private var platformChannel: KiyoriPlatformProbeChannel? = null
    private var fileAccessChannel: KiyoriFileAccessChannel? = null
    private var terminalChannel: KiyoriTerminalChannel? = null
    private var browserChannel: KiyoriBrowserChannel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        savedInstanceState?.takeIf { it.containsKey(PICKER_SEQUENCE) }?.let {
            KiyoriFileAccessChannel.pickerRequests.restore(it.getInt(PICKER_SEQUENCE))
        }
        super.onCreate(savedInstanceState)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putInt(PICKER_SEQUENCE, KiyoriFileAccessChannel.pickerRequests.snapshot())
        super.onSaveInstanceState(outState)
    }

    override fun getInitialRoute(): String = "/platform-probe"

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        platformChannel?.close()
        platformChannel = KiyoriPlatformProbeChannel(this, flutterEngine.dartExecutor.binaryMessenger)
        fileAccessChannel?.close()
        fileAccessChannel = KiyoriFileAccessChannel(this, flutterEngine.dartExecutor.binaryMessenger)
        terminalChannel?.close()
        terminalChannel = KiyoriTerminalChannel(this, flutterEngine.dartExecutor.binaryMessenger)
        browserChannel?.close()
        browserChannel = KiyoriBrowserChannel(this, flutterEngine.dartExecutor.binaryMessenger)
    }

    override fun cleanUpFlutterEngine(flutterEngine: FlutterEngine) {
        platformChannel?.close()
        platformChannel = null
        fileAccessChannel?.close()
        fileAccessChannel = null
        terminalChannel?.close()
        terminalChannel = null
        browserChannel?.close()
        browserChannel = null
        super.cleanUpFlutterEngine(flutterEngine)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (fileAccessChannel?.onActivityResult(requestCode, resultCode, data) == true) return
        super.onActivityResult(requestCode, resultCode, data)
    }
}
