package com.kiyori.feature.files

import androidx.annotation.MainThread
import androidx.lifecycle.ViewModelStore

/** Shell 与阅读返回栈中的文件窗口租用同一会话，最后一个界面离开时才取消任务。 */
internal object FileManagerSessionStore {
    private var store: ViewModelStore? = null
    private var leases = 0

    @MainThread
    fun acquire(): ViewModelStore {
        val current = store ?: ViewModelStore().also { store = it }
        leases++
        return current
    }

    @MainThread
    fun release(current: ViewModelStore) {
        check(store === current && leases > 0)
        if (--leases == 0) {
            store = null
            current.clear()
        }
    }
}
