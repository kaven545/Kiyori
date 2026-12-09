package com.kiyori.app.startup

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.DEFAULT_ARGS_KEY
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.MutableCreationExtras

/** 外部参数由各入口显式解析，ViewModel 只保存它自己写入的轻量恢复状态。 */
abstract class KiyoriExternalIntentActivity : ComponentActivity() {
    final override val defaultViewModelCreationExtras: CreationExtras
        get() =
            MutableCreationExtras(super.defaultViewModelCreationExtras).apply {
                // ComponentActivity 默认将整个 Intent extras 交给 SavedStateHandle。外部 Bundle
                // 可以含稀疏 Parcelable 数组等合法 Intent 参数，保存状态时却可能无法重打包。
                this[DEFAULT_ARGS_KEY] = Bundle.EMPTY
            }
}
