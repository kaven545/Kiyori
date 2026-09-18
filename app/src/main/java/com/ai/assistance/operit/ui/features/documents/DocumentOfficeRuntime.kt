package com.ai.assistance.operit.ui.features.documents

import android.content.Context
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * 进程级办公初始化 owner。线程与 LOK 全局状态同寿命，不随画布重组、Activity 或文档关闭重建。
 * 文档/代际/编辑/保存仍由唯一 [DocumentOfficeEngine] 持有；资源初始化不自动打开任何文件。
 */
internal object DocumentOfficeRuntime {
    private val officeDispatcher = Executors.newSingleThreadExecutor { task ->
        Thread(task, "KiyoriOfficeThread")
    }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + officeDispatcher)
    private val initializationLane = Mutex()
    private var engine: DocumentOfficeEngine? = null
    private var attempted = false

    suspend fun engine(context: Context): DocumentOfficeEngine = initializationLane.withLock {
        currentCoroutineContext().ensureActive()
        engine?.let { return@withLock it }
        check(!attempted) { "办公引擎初始化未完成，请重启应用后再打开文档" }
        val application = context.applicationContext
        // 调用方取消不能中断已进入的 native 初始化，也不能释放它仍在使用的资源或再试一次。
        withContext(NonCancellable + officeDispatcher) {
            attempted = true
            val prepared = DocumentOfficeRuntimeResources(
                File(application.noBackupFilesDir, "document_workbench/office-runtime"),
                application.assets::open,
            ).prepare(File(application.applicationInfo.sourceDir), File(application.applicationInfo.nativeLibraryDir))
            try { DocumentOfficeNativeBridge.loadBridge() }
            catch (failure: LinkageError) { throw IllegalStateException("办公组件无法加载，请重启应用并检查安装包", failure) }
            DocumentOfficeNativeBridge.initializeNative(
                documentOfficeUtf8Path(prepared.libraries.canonicalPath),
                documentOfficeUtf8Path(prepared.data.canonicalPath),
                documentOfficeUtf8Path(prepared.cache.canonicalPath),
                documentOfficeUtf8Path(application.applicationInfo.sourceDir),
                application.assets,
            )
            DocumentOfficeEngine(DocumentOfficeNativeBridge.backendAfterInitialization(), scope, officeDispatcher,
                DocumentOfficeFiles(File(application.noBackupFilesDir, "document_workbench/office-documents")))
                .also { engine = it }
        }
    }
}
