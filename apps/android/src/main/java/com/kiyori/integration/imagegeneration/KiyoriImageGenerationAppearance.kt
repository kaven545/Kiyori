package com.kiyori.integration.imagegeneration

import android.content.Intent
import android.os.Bundle

/** 主进程将已解析的外观输入交给隔离 Activity，不在子进程再打开同一个 DataStore。 */
internal object KiyoriImageGenerationAppearance {
    private var snapshot = Bundle()
    fun update(system: Boolean, dark: Boolean, customFont: Boolean, fontType: String,
        systemFont: String, fontPath: String?, scale: Float, statusBarHidden: Boolean) {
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
    fun applyTo(intent: Intent) { intent.putExtras(Bundle(snapshot)) }
}
