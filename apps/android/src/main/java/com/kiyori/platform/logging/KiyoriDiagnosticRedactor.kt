package com.kiyori.platform.logging

/**
 * 诊断展示、复制、保存与分享出口的统一文本脱敏层（R3-17）。
 *
 * 直接委托给唯一权威密钥脱敏器 [KiyoriLogRedactor]，严禁在诊断层维护第二套较弱的密钥正则
 * （避免转义 JSON 引号、连续反斜杠或截断值在导出面泄露尾部原文）。
 */
internal object KiyoriDiagnosticRedactor {
    fun redact(text: String): String {
        if (text.isEmpty()) return text
        return KiyoriLogRedactor.redact(text)
    }
}
