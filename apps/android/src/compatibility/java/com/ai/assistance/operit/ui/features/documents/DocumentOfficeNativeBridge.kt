package com.ai.assistance.operit.ui.features.documents

import android.content.res.AssetManager
import com.kiyori.feature.documents.DocumentOfficeNativeBackend
import com.kiyori.feature.documents.DocumentOfficeNativePort

/**
 * 固定 LOK C API 的 JNI 原语，不拥有会话、导航或保存事务。
 *
 * 原生核心、许可证和私有资源由 DocumentOfficeRuntime 准备；Workspace 持有产品调用入口。必须先核验资源清单，
 * 再在唯一 OfficeThread 显式 loadBridge/initialize；失败后不得换引擎或重试初始化。
 * document paths 使用标准 UTF-8 字节，避免 JNI modified UTF-8 损坏非 BMP 文件名。
 */
internal object DocumentOfficeNativeBridge : DocumentOfficeNativePort {
    private var backend: DocumentOfficeNativeBackend? = null
    fun loadBridge() { System.loadLibrary("kiyori_office_bridge") }

    /** 仅在显式初始化成功的 OfficeThread 调用；生产桥复用一个适配实例。 */
    @Synchronized fun backendAfterInitialization(): DocumentOfficeNativeBackend =
        backend ?: DocumentOfficeNativeBackend(this).also { backend = it }

    external fun initializeNative(libraryDirectory: ByteArray, dataDirectory: ByteArray,
        cacheDirectory: ByteArray, apkPath: ByteArray, assets: AssetManager)
    external fun startupPhaseNative(): Int
    /** type 与固定 LOK_DOCTYPE_* 对应；数组为 type/parts/currentPart/width/height/pages，随后是 Writer 页框。 */
    override external fun openNative(path: ByteArray, type: Int): LongArray
    override external fun describeNative(): LongArray
    override external fun setPartNative(part: Int): LongArray
    override external fun partNamesNative(): Array<ByteArray>
    override external fun sheetGeometryNative(): Array<ByteArray>
    override external fun postCommandNative(command: ByteArray, arguments: ByteArray)
    override external fun commitTextNative(command: ByteArray, text: ByteArray)
    override external fun takeCommandResultsNative(): Array<ByteArray>
    override external fun interactionNative(): Array<ByteArray>
    override external fun selectTextNative(type: Int, x: Int, y: Int)
    override external fun inspectNative(path: ByteArray, type: Int): LongArray
    /** 仅写私有候选；true 不代表文件事务或用户目录交付已完成。 */
    override external fun saveNative(path: ByteArray, format: ByteArray): Boolean
    /** metadata 长度必须是 2，返回 LOK_TILEMODE 和绘制开始时的失效修订。 */
    override external fun paintNative(part: Int, left: Int, top: Int, width: Int, height: Int,
        pixelWidth: Int, pixelHeight: Int, metadata: LongArray): ByteArray
    override external fun revisionNative(): Long
    override external fun closeNative()
}
