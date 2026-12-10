package com.kiyori.runtime.tools.builtin.standard

import java.security.MessageDigest

/** 文件写入已由原 owner 完成；这里只控制回传信息，不参与内容合并或落盘。 */
internal object FileToolResponsePolicy {
    fun mode(value: String?): String = (value ?: "summary").also {
        require(it in setOf("none", "summary", "full")) { "diffMode must be none, summary or full" }
    }

    fun summary(content: String, path: String): String {
        val bytes = content.toByteArray(Charsets.UTF_8)
        val lines = if (content.isEmpty()) 0 else content.count { it == '\n' } + if (content.endsWith('\n')) 0 else 1
        val sha = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val hint = if (lines >= 1000 && path.substringAfterLast('.').lowercase() in setOf("html", "htm", "js"))
            "; hint=Run code_runner:webapp_smoke, then inspect browser:screenshot with read_file(direct_image=true) before delivery" else ""
        return "lines=$lines; bytes=${bytes.size}; sha256=$sha$hint"
    }

    fun diff(text: String, mode: String): String? = when (mode) {
        "none" -> null
        "full" -> text
        else -> {
            val lines = text.lines()
            val bounded = if (lines.size <= 60) text else
                (lines.take(40) + "… ${lines.size - 55} diff lines omitted; diffMode=full for complete diff" + lines.takeLast(15)).joinToString("\n")
            if (bounded.length <= 6000) bounded else bounded.take(4000) + "\n… diff characters omitted …\n" + bounded.takeLast(1500)
        }
    }
}
