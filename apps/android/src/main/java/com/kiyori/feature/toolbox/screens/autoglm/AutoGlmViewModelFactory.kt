package com.kiyori.feature.toolbox.screens.autoglm

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

class AutoGlmViewModelFactory(context: Context) : ViewModelProvider.Factory {
    // 自动化任务由 ViewModel 持有，生命周期不能绑定创建页面的 Activity。
    private val context = context.applicationContext

    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(AutoGlmViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return AutoGlmViewModel(context) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
