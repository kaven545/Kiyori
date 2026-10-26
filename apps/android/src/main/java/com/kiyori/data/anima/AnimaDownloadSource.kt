package com.kiyori.data.anima

import java.net.URI

/** 只持久保存公开目录地址；查询凭据和带账号的 URL 不进入偏好或可恢复页面状态。 */
internal object AnimaDownloadSource {
    const val DEFAULT = "https://www.modelscope.cn/models/ledi123456789/anima-npu-dimensity9400/resolve/master/models"

    fun normalize(address: String): String {
        val uri = try { URI(address.trim()) } catch (failure: java.net.URISyntaxException) {
            throw IllegalArgumentException("ANIMA_SOURCE_INVALID", failure)
        }
        require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.rawUserInfo == null &&
            uri.rawQuery == null && uri.rawFragment == null && uri.port in -1..65535 && uri.port != 0 &&
            !uri.rawPath.orEmpty().contains(Regex("(?i)%2f|%5c|%2e")) &&
            uri.path.orEmpty().split('/').none { it == "." || it == ".." } &&
            !uri.path.orEmpty().contains('\\')) { "ANIMA_SOURCE_INVALID" }
        return uri.toASCIIString().trimEnd('/')
    }

    fun archiveUrl(source: String, model: AnimaCatalogEntry): String =
        normalize(source) + "/" + model.archiveFileName

    /** 接受仓库根目录或用户提供的models子目录；aot与models是同级目录，不能拼成models/aot。 */
    fun directoryFileUrl(source: String, path: String): String {
        require(path.matches(Regex("[A-Za-z0-9_./-]+")) && path.split('/').none { it.isEmpty() || it == "." || it == ".." } &&
            (path.startsWith("aot/stub/") || path.startsWith("aot/mt6991/") || path.startsWith("models/miaomiao8/"))) {
            "ANIMA_SOURCE_FILE_INVALID"
        }
        val base = normalize(source).removeSuffix("/models")
        return "$base/$path"
    }

    /** 外部目录的预编译图与本工程宿主分图不同，不能用文件后缀推断执行兼容。 */
    fun isReferenceDirectory(source: String): Boolean {
        val uri = URI(normalize(source))
        return (uri.host.equals("www.modelscope.cn", true) || uri.host.equals("modelscope.cn", true)) &&
            uri.path.trimEnd('/') == "/models/ledi123456789/anima-npu-dimensity9400/resolve/master/models"
    }
}
