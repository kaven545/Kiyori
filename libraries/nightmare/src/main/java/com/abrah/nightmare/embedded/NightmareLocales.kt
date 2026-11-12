package com.abrah.nightmare.embedded

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.LocaleList

/** 同一 APK 的 LocaleManager 属于整个宿主；原版语言控件只修改此模块的上下文。 */
class NightmareLocales(private val context: Context) {
    companion object {
        internal const val PREFS = "embedded.locale"
        internal const val TAGS = "tags"
    }
    private val preferences get() = NightmareContext.wrap(context).getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    var applicationLocales: LocaleList
        get() = LocaleList.forLanguageTags(preferences.getString(TAGS, "") ?: "")
        set(value) {
            check(preferences.edit().putString(TAGS, value.toLanguageTags()).commit()) { "Cannot save image generation language" }
            var owner = context
            while (owner is ContextWrapper && owner !is Activity) {
                val next = owner.baseContext
                if (next === owner) break
                owner = next
            }
            if (owner is Activity) owner.recreate()
        }
}
