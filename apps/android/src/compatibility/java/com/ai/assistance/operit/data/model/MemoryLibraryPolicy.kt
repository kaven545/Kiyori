package com.ai.assistance.operit.data.model

import java.security.MessageDigest

/** 人工整理和 Agent 检索共享语义，不能由 UI 各自解释类型或归档。 */
object MemoryLibraryPolicy {
    /** 界面统一浏览视图键；绝不作为持久化 libraryKind 写入数据库。 */
    const val ALL = "all"
    const val MEMORY = "memory"
    /** 工作过程记录；与长期记忆和参考知识共用同一事实库。 */
    const val DIARY = "diary"
    const val KNOWLEDGE = "knowledge"

    /** 可写的内容类型表（与持久化实体一一对应）。 */
    val kinds = listOf(MEMORY, DIARY, KNOWLEDGE)
    /** 首页浏览页签顺序：全部视图 + 三类内容。 */
    val browseTabs = listOf(ALL, MEMORY, DIARY, KNOWLEDGE)
    val categories = listOf("other", "preference", "fact", "decision", "experience", "event")
    const val MAX_DOCUMENT_CHARS = 2_000_000
    const val CHUNK_CHARS = 1800
    const val CHUNK_OVERLAP = 160

    enum class ArchiveVisibility {
        ACTIVE_ONLY,
        ARCHIVED_ONLY,
        ALL;

        companion object {
            fun parse(raw: String?): ArchiveVisibility? = when (raw?.trim()?.lowercase()) {
                "active" -> ACTIVE_ONLY
                "archived" -> ARCHIVED_ONLY
                "all" -> ALL
                else -> null
            }
        }
    }

    fun kind(memory: Memory): String =
        if (memory.isDocumentNode || memory.libraryKind == KNOWLEDGE) KNOWLEDGE
        else if (memory.libraryKind == DIARY) DIARY else MEMORY

    fun category(memory: Memory): String = memory.category?.takeIf { it.isNotBlank() } ?: "other"

    /**
     * 写入前的类型校验。导入的文档由 `isDocumentNode` 自己决定类型，
     * 这里只约束调用方能显式声明的三种内容类型，未知值必须失败而不是落成默认记忆。
     */
    fun requireWritableKind(kind: String): String {
        require(kind in kinds) { "library_kind 只能是 ${kinds.joinToString(", ")}" }
        return kind
    }

    fun matches(memory: Memory, kind: String?, archived: Boolean = false): Boolean =
        matches(
            memory = memory,
            kind = kind,
            visibility = if (archived) ArchiveVisibility.ARCHIVED_ONLY else ArchiveVisibility.ACTIVE_ONLY,
        )

    fun matches(memory: Memory, kind: String?, visibility: ArchiveVisibility): Boolean {
        val archiveOk = when (visibility) {
            ArchiveVisibility.ACTIVE_ONLY -> !memory.archived
            ArchiveVisibility.ARCHIVED_ONLY -> memory.archived
            ArchiveVisibility.ALL -> true
        }
        val normalizedKind = kind?.takeIf { it.isNotBlank() && it != ALL }
        return archiveOk &&
            (normalizedKind == null || kind(memory) == normalizedKind) &&
            memory.title != ".folder_placeholder" &&
            !memory.title.startsWith("__folder_placeholder__")
    }

    fun digest(text: String): String = MessageDigest.getInstance("SHA-256")
        .digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    /** 不含凭据；更换模型或端点后，来源未知及旧模型的向量均不参与比较。 */
    fun modelKey(config: CloudEmbeddingConfig): String =
        digest("memory-v2\n${config.normalized().endpoint.trimEnd('/')}\n${config.model.trim()}")

    fun validVector(vector: FloatArray): Boolean =
        vector.isNotEmpty() && vector.all { it.isFinite() } && vector.any { it != 0f }

    fun compatible(embedding: Embedding?, key: String?, hash: String?, config: CloudEmbeddingConfig, text: String): Boolean =
        embedding != null && validVector(embedding.vector) && key == modelKey(config) && hash == digest(text)

    /** 有界重叠避免超长单段，也保证正文字符不被静默截断。 */
    fun chunks(text: String): List<String> {
        require(text.isNotBlank()) { "文档没有可读取的文字" }
        require(text.length <= MAX_DOCUMENT_CHARS) { "文档超过 200 万字符，请拆分后导入" }
        return com.kiyori.platform.memory.KiyoriMemoryCore.documentChunks(text)
    }
}
