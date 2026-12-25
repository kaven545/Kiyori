package com.kiyori.integration.imagegeneration

import android.content.Intent
import android.os.Bundle

/**
 * 兼容既有包归属门面的跨进程外观桥：
 * 实际完整协议字段、代际防倒退与实时广播由主进程 `KiyoriCrossProcessAppearance` 持有，
 * 本对象仅保留零 `design.theme` 依赖的兼容门面与可注入的 Intent 写入委托。
 */
internal object KiyoriImageGenerationAppearance {
    @Volatile
    private var snapshot = Bundle()

    @Volatile
    private var intentApplier: ((Intent) -> Unit)? = null

    fun installIntentApplier(applier: ((Intent) -> Unit)?) {
        intentApplier = applier
    }

    fun update(
        system: Boolean,
        dark: Boolean,
        customFont: Boolean,
        fontType: String,
        systemFont: String,
        fontPath: String?,
        scale: Float,
        statusBarHidden: Boolean,
    ) {
        snapshot = Bundle().apply {
            putBoolean("kiyori.appearance.system", system)
            putBoolean("kiyori.appearance.dark", dark)
            putBoolean("kiyori.appearance.custom", customFont)
            putString("kiyori.appearance.fontType", fontType)
            putString("kiyori.appearance.systemFont", systemFont)
            putString("kiyori.appearance.fontPath", fontPath)
            putFloat("kiyori.appearance.scale", scale)
            putBoolean("kiyori.appearance.hideStatus", statusBarHidden)
        }
    }

    fun applyTo(intent: Intent) {
        val delegate = intentApplier
        if (delegate != null) {
            delegate(intent)
        } else {
            intent.putExtras(Bundle(snapshot))
        }
    }
}
