package io.legado.app.constant

/**
 * 通知ID不能重复,统一规划通知ID
 */
@Suppress("ConstPropertyName")
object NotificationId {

    // 与同 UID 的宿主通知共存；原版服务仍只通过本表分配固定 ID。
    private const val readerBase = 0x4c0000

    const val ReadAloudService = readerBase + 101
    const val AudioPlayService = readerBase + 102
    const val CacheBookService = readerBase + 103
    const val ExportBookService = readerBase + 104
    const val WebService = readerBase + 105
    const val DownloadService = readerBase + 106
    const val BookSourceCheckService = readerBase + 107
    /** 听书音频下载：章节 + 句子两条进度都发在这条通知上 */
    const val ReadAloudAudioDownload = readerBase + 108
    const val VideoPlayService = readerBase + 109
    const val Download = readerBase + 10000
    const val ExportBook = readerBase + 201

}
