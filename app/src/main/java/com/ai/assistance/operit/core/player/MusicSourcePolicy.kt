package com.ai.assistance.operit.core.player

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.withTimeoutOrNull

internal enum class MusicSourceFailure(val userMessage: String) {
    INPUT("音源内容为空、超过 256 KiB，或链接不是有效的 HTTPS 地址"),
    DOWNLOAD("音源脚本下载失败，请检查链接、网络或服务端状态"),
    CONNECTION("音源隔离服务未能启动或已断开，请重新打开音乐播放器后重试"),
    RUNTIME("音源运行环境初始化失败，请更新应用后重试"),
    SCRIPT("音源脚本执行失败，请检查 LX 接口兼容性"),
    RESPONSE("音源隔离服务没有返回有效结果，请重试"),
    INITIALIZATION("音源未完成初始化，请检查脚本兼容性或音源权限"),
    CAPABILITIES("音源未提供受支持平台的播放能力"),
    TIMEOUT("音源请求超时，请重试"),
    STORAGE("音源保存失败，请检查存储空间；原音源已保留"),
    LIMIT("最多保存 20 个音源，请先移除不再使用的音源"),
    DUPLICATE("此链接已属于另一个音源，请直接更新或切换该音源"),
}

/** 只允许应用定义的错误文案跨进程和进入 UI，不能透传脚本异常中的密钥。 */
internal class MusicSourceException(val reason: MusicSourceFailure) : IllegalStateException(reason.userMessage)

internal fun musicSourceImportError(failure: Exception): String =
    (failure as? MusicSourceException)?.reason?.userMessage ?: "音源导入失败，请检查文件及音乐资料状态"

/** 自身超时是可显示的业务失败；外层取消仍传播，不能让取消操作变成错误或旧结果。 */
internal suspend fun <T : Any> musicSourceCallWithin(
    timeoutMillis: Long = 35_000,
    failure: MusicSourceFailure = MusicSourceFailure.TIMEOUT,
    block: suspend CoroutineScope.() -> T,
): T = withTimeoutOrNull(timeoutMillis, block) ?: throw MusicSourceException(failure)
