package com.kiyori.runtime.api.chat.llmprovider

import com.kiyori.platform.util.ImagePoolManager
import com.kiyori.platform.util.MediaBase64Limiter
import com.kiyori.platform.util.MediaPoolManager

data class MediaLink(
    val type: String,
    val id: String,
    val base64Data: String,
    val mimeType: String,
    val fileName: String? = null,
)

data class ImageLink(
    val type: String,
    val id: String,
    val base64Data: String,
    val mimeType: String
)

data class MediaLinkTag(
    val type: String,
    val id: String,
    val fileName: String? = null,
)

object MediaLinkParser {
    /** 工具信封外的媒体使用同一个有序解析器，不能按类型重排或丢失音视频。 */
    fun extractAttachmentTags(message: String): List<MediaLinkTag> =
        MediaLinkScanner.spans(message).map { it.tag }
            .filter { it.id != "error" && (it.type != "file" || it.fileName != null) }
            .distinctBy { it.type to it.id }.toList()

    private inline fun replace(message: String, transform: (MediaLinkTag) -> String?): String {
        var out: StringBuilder? = null
        var copied = 0
        for (span in MediaLinkScanner.spans(message)) {
            val replacement = transform(span.tag) ?: continue
            if (out == null) out = StringBuilder()
            out.append(message, copied, span.start).append(replacement)
            copied = span.end
        }
        return out?.append(message, copied, message.length)?.toString() ?: message
    }

    fun removeAttachmentLinks(message: String): String = replace(message) { "" }

    /** 不可用的旧附件保留显式事实说明，避免一个过期媒体池 ID 永久阻塞后续纯文本轮次。 */
    fun describeUnavailableAttachments(message: String, capabilities: ModelMediaInputCapabilities): String =
        replace(message) { (type, id) ->
            val supported = capabilities.supports(type)
            val available = supported && (if (type == "image") ImagePoolManager.getImage(id) != null
                else MediaPoolManager.getMedia(id) != null)
            when {
                !supported -> "[Media not provided: $type input is disabled or unsupported by the current model/API protocol. Its contents have not been read. Choose an explicit supported reading method if needed.]"
                !available -> "[Media not provided: previous $type content is no longer available. Its contents have not been read in this request. Read or attach it again if needed.]"
                else -> null
            }
        }

    fun attachmentMarkup(tag: MediaLinkTag): String {
        fun escape(value: String) = value.replace("&", "&amp;").replace("\"", "&quot;")
            .replace("<", "&lt;").replace(">", "&gt;")
        val filename = tag.fileName?.let { " filename=\"${escape(it)}\"" }.orEmpty()
        return "<link type=\"${tag.type}\" id=\"${escape(tag.id)}\"$filename></link>"
    }

    /** 配置关闭、协议不支持和池内容失效都必须在提交请求前可见。 */
    fun requireAvailableInput(message: String, image: Boolean, audio: Boolean, video: Boolean, file: Boolean = false) {
        for (tag in extractAttachmentTags(message)) {
            val supported = when (tag.type) { "image" -> image; "audio" -> audio; "video" -> video; else -> file }
            require(supported) { "${tag.type} input is disabled or unsupported by the selected model/API protocol; change the configuration or explicitly choose another reading method" }
            val available = if (tag.type == "image") ImagePoolManager.getImage(tag.id) != null
                else MediaPoolManager.getMedia(tag.id) != null
            require(available) { "${tag.type} content is no longer available; read the file or attach it again before continuing" }
        }
    }

    fun extractImageLinks(message: String): List<ImageLink> =
        extractImageLinkIds(message).mapNotNull { id ->
            val image = ImagePoolManager.getImage(id) ?: return@mapNotNull null
            ImageLink("image", id, image.base64, image.mimeType)
        }

    fun extractImageLinkIds(message: String): List<String> =
        MediaLinkScanner.spans(message).map { it.tag }
            .filter { it.type == "image" && it.id != "error" }.map { it.id }.distinct().toList()

    fun removeImageLinks(message: String): String = replaceImageLinks(message) { "" }

    fun replaceImageLinks(message: String, replacer: (id: String) -> String): String =
        replace(message) { tag ->
            when {
                tag.type != "image" -> null
                tag.id == "error" -> ""
                else -> replacer(tag.id)
            }
        }

    fun hasImageLinks(message: String): Boolean = MediaLinkScanner.spans(message).any { it.tag.type == "image" }

    fun extractMediaLinks(message: String): List<MediaLink> =
        extractMediaLinkTags(message).mapNotNull { tag ->
            val media = MediaPoolManager.getMedia(tag.id) ?: return@mapNotNull null
            val limited = requireNotNull(MediaBase64Limiter.limitBase64ForAi(media.base64, media.mimeType)) {
                "Media content cannot be prepared within the input limit; use an explicit smaller clip"
            }
            MediaLink(tag.type, tag.id, limited.base64, limited.mimeType, tag.fileName)
        }

    fun extractMediaLinkTags(message: String): List<MediaLinkTag> =
        extractAttachmentTags(message).filterNot { it.type == "image" }

    fun replaceMediaLinks(message: String, replacer: (type: String, id: String) -> String): String =
        replace(message) { tag ->
            when {
                tag.type == "image" -> null
                tag.id == "error" -> ""
                else -> replacer(tag.type, tag.id)
            }
        }

    fun removeMediaLinks(message: String): String = replaceMediaLinks(message) { _, _ -> "" }

    fun hasMediaLinks(message: String): Boolean = MediaLinkScanner.spans(message).any { it.tag.type != "image" }
}
