package com.kiyori.integration.ai.accounts

import com.kiyori.platform.accounts.doubao.DoubaoAccountRepository
import com.kiyori.runtime.api.voice.VoiceServiceFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** 平台只持有凭据；集成层在成功提交后使语音缓存失效，包括提交后返回时发生的取消。 */
internal suspend fun mutateDoubaoAccount(repository: DoubaoAccountRepository, action: suspend () -> Unit) {
    val previous = repository.credentialRevision
    try {
        action()
    } finally {
        if (repository.credentialRevision != previous) {
            // shutdown 会删除临时音频文件；保留提交前的 IO 线程与提交后不可取消的释放语义。
            withContext(NonCancellable + Dispatchers.IO) { VoiceServiceFactory.resetInstance() }
        }
    }
}
