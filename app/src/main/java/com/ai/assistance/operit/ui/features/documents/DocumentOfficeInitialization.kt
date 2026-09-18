package com.ai.assistance.operit.ui.features.documents

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal enum class DocumentOfficeStartupStage(val label: String, val code: String) {
    NOT_STARTED("等待准备办公组件", "O00"),
    MANIFEST("核对办公安装包", "O01"),
    LIBRARIES("核对办公组件文件", "O02"),
    APK_ASSETS("核对页面与字体资源", "O03"),
    EXTRACT("准备办公运行目录", "O04"),
    BRIDGE("加载办公组件", "O05"),
    BOOTSTRAP("启动办公引擎", "O06"),
    BACKEND("连接办公画布", "O07"),
    READY("办公组件已就绪", "O08"),
}

internal data class DocumentOfficeStartupState(
    val stage: DocumentOfficeStartupStage = DocumentOfficeStartupStage.NOT_STARTED,
    val failure: DocumentOfficeStartupException? = null,
)

/** 只呈现已知阶段和错误类别，不把可能带私有路径、链接或正文的异常原文放进诊断。 */
internal class DocumentOfficeStartupException(val stage: DocumentOfficeStartupStage, cause: Throwable) :
    IllegalStateException("${stage.label}失败（${stage.code}-${category(cause)}）。请保留此错误码；重启应用后重新打开，若仍失败请核对安装包。", cause) {
    companion object {
        private fun category(cause: Throwable): String = when (cause) {
            is java.io.FileNotFoundException, is java.nio.file.NoSuchFileException -> "MISSING"
            is java.nio.file.AccessDeniedException, is SecurityException -> "ACCESS"
            is UnsatisfiedLinkError -> "LINK"
            is LinkageError -> "ABI"
            is java.io.IOException -> "IO"
            is IllegalArgumentException -> "INVALID"
            else -> when (cause.message) {
                "Office core load failed: dependency" -> "DEPENDENCY"
                "Office core load failed: symbol" -> "SYMBOL"
                "Office core load failed: namespace" -> "NAMESPACE"
                "Office core load failed: ELF" -> "ELF"
                "Office bootstrap symbols are missing" -> "EXPORTS"
                "Office resource bootstrap failed" -> "RESOURCES"
                "Office initialization returned no API" -> "API"
                else -> "FAILED"
            }
        }
    }
}

/** 由进程 Runtime 独占；失败保留原阶段，不重放可能已改变 native 全局状态的初始化。 */
internal class DocumentOfficeInitialization<T : Any> {
    private val lane = Mutex()
    private var value: T? = null
    private val mutableState = MutableStateFlow(DocumentOfficeStartupState())
    val state = mutableState.asStateFlow()

    suspend fun get(initialize: suspend ((DocumentOfficeStartupStage) -> Unit) -> T): T = lane.withLock {
        currentCoroutineContext().ensureActive()
        value?.let { return@withLock it }
        mutableState.value.failure?.let { throw it }
        withContext(NonCancellable) {
            try {
                initialize { stage -> mutableState.value = DocumentOfficeStartupState(stage) }.also {
                    value = it
                    mutableState.value = DocumentOfficeStartupState(DocumentOfficeStartupStage.READY)
                }
            } catch (failure: Throwable) {
                // VM 致命错误仍向上传播，但也锁定本次尝试；取消不能被解释为可以重做 bootstrap。
                val reported = DocumentOfficeStartupException(mutableState.value.stage, failure)
                mutableState.value = mutableState.value.copy(failure = reported)
                if (failure is CancellationException || failure is VirtualMachineError || failure is ThreadDeath) throw failure
                throw reported
            }
        }
    }
}
