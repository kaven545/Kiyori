package com.kiyori.runtime.tools.builtin.standard

import com.kiyori.platform.util.prefixWithin
import com.kiyori.platform.util.suffixWithin
import java.security.MessageDigest

/** 文件写入已由原 owner 完成；这里只控制回传信息，不参与内容合并或落盘。 */
internal object FileToolResponsePolicy {
    fun mode(value: String?): String = (value ?: "summary").also {
        require(it in setOf("none", "summary", "full")) { "diffMode must be none, summary or full" }
    }

    fun summary(content: String, path: String): String {
        val bytes = content.toByteArray(Charsets.UTF_8)
        val lines = content.lineSequence().count() - if (content.isEmpty() || content.last() in "\r\n") 1 else 0
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val hint = if (lines >= 1000 && path.substringAfterLast('.').lowercase() in setOf("html", "htm", "js"))
            "; hint=Run code_runner:webapp_smoke, then inspect browser:screenshot with read_file(direct_image=true) before delivery" else ""
        return "lines=$lines; bytes=${bytes.size}; sha256=$sha$hint"
    }

    fun diff(text: String, mode: String): String? = when (mode) {
        "none" -> null
        "full" -> text
        else -> {
            // 仅保留首尾行，避免大 diff 产生完整的行列表和第二份大字符串。
            val head = ArrayList<String>(40)
            val tail = ArrayDeque<String>(15)
            var count = 0
            for (line in text.lineSequence()) {
                count++
                if (count <= 40) head.add(line) else {
                    if (tail.size == 15) tail.removeFirst()
                    tail.addLast(line)
                }
            }
            val bounded = if (count <= 60) text else
                (head + "… ${count - 55} diff lines omitted; diffMode=full for complete diff" + tail).joinToString("\n")
            if (bounded.length <= 6000) bounded else
                bounded.prefixWithin(4000) + "\n… diff characters omitted …\n" + bounded.suffixWithin(1500)
        }
    }
}
