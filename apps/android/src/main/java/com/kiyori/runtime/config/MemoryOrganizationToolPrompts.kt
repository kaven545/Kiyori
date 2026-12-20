package com.kiyori.runtime.config

import com.ai.assistance.operit.data.model.MemoryDiaryPolicy
import com.ai.assistance.operit.data.model.MemoryLibraryPolicy
import com.ai.assistance.operit.data.model.ToolParameterSchema
import com.ai.assistance.operit.data.model.ToolPrompt

/**
 * The native executor and both model languages share one parameter inventory. Descriptions are
 * short on purpose: they are also included in the context of long-running tool conversations.
 * caller_card_id is host context, never a model-selected memory space.
 */
internal class MemoryToolPrompts(private val chinese: Boolean) {
    private fun text(zh: String, en: String) = if (chinese) zh else en

    private fun field(
        name: String,
        zh: String,
        en: String,
        type: String = "string",
        required: Boolean = false,
        default: String? = null,
        options: List<String>? = null,
    ) = ToolParameterSchema(name, type, text(zh, en), required, default, enumValues = options)

    private fun tool(name: String, zh: String, en: String, vararg fields: ToolParameterSchema) =
        ToolPrompt(name, text(zh, en), parametersStructured = fields.toList())

    private val kinds = listOf("memory", "diary", "knowledge")
    private val uuid = field("uuid", "稳定 UUID，优先使用", "Stable UUID, preferred over title")
    private val title = field("title", "无 UUID 时使用唯一精确标题，区分大小写", "Unique exact title if no UUID. Case sensitive")
    private val category = field("category", "主题，与 source 独立", "Topic, independent of source", options = MemoryLibraryPolicy.categories)
    private val folder = field("folder_path", "完整目录，空串表示根目录", "Full folder path, empty for root")
    private val chunkIndex = field("chunk_index", "从 1 开始的分块编号", "One-based chunk number", "integer")
    private val tags = field("tags", "逗号分隔的标签", "Comma-separated tags")
    private val source = field("source", "可核验的出处，勿写入凭据", "Verifiable origin without credentials")
    private val contentType = field("content_type", "正文 MIME 类型，默认 text/plain", "Body MIME type, default text/plain")
    private val credibility = field("credibility", "来源可信度 0–1", "Reliability of evidence, 0–1", "number")
    private val importance = field("importance", "长期价值 0–1", "Long-term usefulness, 0–1", "number")
    private val pinned = field("pinned", "置顶，仅用于反复需要的核心信息", "Pin only frequently needed core facts", "boolean")
    private val aiEnabled = field("ai_enabled", "设为 false 后仅用户可恢复 AI 访问", "Only the user can restore access after false", "boolean")
    private val validFrom = field("valid_from", "生效时间，YYYY-MM-DD 或 YYYY-MM-DD HH:mm", "Effective from, YYYY-MM-DD or YYYY-MM-DD HH:mm")
    private val validUntil = field("valid_until", "失效时间，同 valid_from", "Effective until, same format as valid_from")
    private val endpointFields = arrayOf(
        field("source_uuid", "起点 UUID", "Source UUID"),
        field("target_uuid", "终点 UUID", "Target UUID"),
        field("source_title", "无起点 UUID 时的唯一精确标题", "Unique title if source UUID is absent"),
        field("target_title", "无终点 UUID 时的唯一精确标题", "Unique title if target UUID is absent"),
    )
    private val linkId = field("link_id", "关系 ID，正整数，优先使用", "Positive integer link ID, preferred", "integer")
    private val linkType = field("link_type", "关系类型，如 related、supports、contradicts、depends_on", "Relation such as related, supports, contradicts, depends_on")
    private val linkLocator = arrayOf(linkId, *endpointFields, linkType)
    private val weight = field("weight", "关系强度 0–1", "Link strength, 0–1", "number")
    private val description = field("description", "关联理由", "Reason for linking these entries")

    val reads = listOf(
        tool(
            "query_memory",
            "搜索摘要，不增加回忆次数。先看 score、total、hasMore 和空结果原因，再按 UUID 核对正文。",
            "Search previews without reinforcement. Inspect score, total, hasMore and empty reasons before reading evidence by UUID.",
            field("query", "自然语言、空格或 | 分词。* 通配，\\* 查字面星号。单独 * 浏览，有筛选可省略", "Text or terms split by spaces or |. * wildcard, \\* literal. Use * alone to browse or omit with filters"),
            field("library_kind", "默认全部，记忆、日记或知识", "Memory, diary or knowledge. Default all", options = kinds + "all"),
            field("folder_path", "省略或留空查全库，(root) 只查未归类", "Omit or leave empty for all folders. Use (root) for unfiled entries"),
            field("start_time", "创建时间下限，本地日期或分钟", "Created since local YYYY-MM-DD or YYYY-MM-DD HH:mm"),
            field("end_time", "创建时间上限，含当日或该分钟", "Created through the given local day or minute"),
            field("snapshot_id", "同条件续查可直接只传返回的 mq1_ 游标（或保持原条件不变）。换条件请省略。自定义名称跨查询去重，最长 128 字符", "Resume an issued mq1_ cursor directly (query/filters may be omitted) or with unchanged filters. Omit to restart. Custom names up to 128 characters share history across queries"),
            field("threshold", "文本检索分数下限 ≥0，默认 0，浏览不设正阈值", "Minimum text score ≥0, default 0. No positive threshold when browsing", "number", default = "0"),
            field("limit", "每页 1–100 条，默认 20", "Page size 1–100, default 20", "integer", default = "20"),
            category,
            field("tags", "逗号分隔，匹配任一标签", "Comma-separated tags, matches any"),
            field("pinned_only", "只查置顶", "Only pinned entries", "boolean"),
            field("valid_only", "仅当前有效且未被替代的条目", "Currently effective, not superseded", "boolean"),
            field("as_of", "仅当时已记录且有效的版本，按本地日期或分钟。原地覆盖的旧正文无法回放", "Recorded and effective by local day or minute. Overwritten text is unavailable"),
            field("visibility", "默认 active，历史版本可指定 all", "Default active. Choose all for archived versions", options = listOf("active", "archived", "all")),
            field("min_importance", "最低重要度 0–1", "Minimum importance, 0–1", "number"),
            field("min_credibility", "最低可信度 0–1", "Minimum credibility, 0–1", "number"),
            field("include_links", "附带可见的一跳关联", "Include visible one-hop neighbors", "boolean"),
            field("char_budget", "正整数，摘要字符预算，未返回条目可续查", "Positive preview character budget, remaining entries can be requested later", "integer"),
            field("sort_by", "默认相关度，title 按系统语言排序", "Default relevance. Title uses system locale collation", options = listOf("relevance", "recent", "importance", "activation", "title")),
        ),
        tool(
            "get_memory_by_title",
            "按 UUID 或唯一标题读取正文、修订号及关联。知识笔记与导入文档可选一个分块条件。",
            "Read content, revision and links by UUID or unique title. For knowledge notes and documents, select at most one chunk filter.",
            uuid, title, chunkIndex,
            field("chunk_range", "含首尾，如 3-7，最多 100 块", "Inclusive, e.g. 3-7, up to 100 chunks"),
            field("query", "文档内检索，返回原块和词法命中位置，与编号、范围互斥", "Search within document for original chunks and lexical match offsets. Exclusive of index and range"),
            field("limit", "仅搭配 query，1–100，默认 20", "Only with query, 1–100, default 20", "integer"),
            field("reinforce", "成功读取默认强化，核对写入请用 false", "Successful reads reinforce by default. Use false for verification", "boolean"),
        ),
    )

    val writes = listOf(
        tool(
            "memory_folders",
            "列目录或统计可见条目。删除目录将内容移至根目录，重名时整次拒绝。",
            "List folders or count visible entries. Deleting a folder moves contents to root and rejects name collisions.",
            field("action", "默认 list，stats 只读", "Default list. Stats is read-only", options = listOf("list", "stats", "create", "rename", "delete")),
            field("path", "变更时必填，stats 可按目录统计", "Required for mutations, optional folder for stats"),
            field("target_path", "重命名后的完整路径", "Full new path for rename"),
            field("offset", "从 0 开始，每页最多 100 行，next_offset=-1 表示结束", "Start at 0, up to 100 rows. Stop at next_offset=-1", "integer"),
        ),
        tool(
            "move_memory",
            "按 UUID、唯一标题或来源目录移动，UUID 不变。不要混用 UUID 和标题。",
            "Move by UUIDs, unique titles or source folder, keeping UUIDs. Do not mix UUIDs and titles.",
            field("uuids", "逗号分隔 UUID", "Comma-separated UUIDs"),
            field("titles", "逗号分隔唯一标题", "Comma-separated unique titles"),
            field("source_folder_path", "来源目录及下级，空串选根目录", "Source including descendants, empty for root"),
            field("target_folder_path", "目标目录，空串为根目录", "Destination folder, empty for root", required = true),
        ),
        tool(
            "append_diary",
            "向已有日记追加时间和阶段。closed 表示完结，重新开启需明确指定 reopen=true。",
            "Append a timestamped diary entry. A closed diary requires explicit reopen=true before adding a new phase.",
            uuid, title,
            field("content", "最多 20000 字符，仅 closed 时可省略", "Up to 20000 characters, optional only for closed"),
            field("phase", "默认 note，closed 结束", "Default note. Use closed to finish", options = MemoryDiaryPolicy.phases),
            field("reopen", "明确重新开启已完结日记并追加内容", "Explicitly reopen a completed diary and append content", "boolean"),
        ),
        tool(
            "create_memory",
            "先查重，再保存一条有依据、可复用的信息。同库同目录活跃标题唯一。要保留旧事实请用 supersedes_uuid。",
            "Search first. Save one reusable, sourced fact per entry. Active titles are unique per kind and folder. Use supersedes_uuid to preserve history.",
            field("library_kind", "默认 memory，日记 diary，资料 knowledge", "Default memory, work log diary, reference knowledge", options = kinds),
            field("title", "简短且便于检索的标题", "Short searchable title", required = true),
            field("content", "事实、适用条件及依据，勿存凭据", "Fact, conditions and evidence. Never store credentials", required = true),
            category,
            field("phase", "仅日记开篇，默认 note", "Diary opening only, default note", options = MemoryDiaryPolicy.appendablePhases),
            contentType, source, folder, tags, credibility, importance, pinned, aiEnabled, validFrom, validUntil,
            field("supersedes_uuid", "被替代事实的 UUID，保留历史", "UUID of the previous fact to supersede"),
            field("archive_superseded", "仅与 supersedes_uuid 同用，默认归档旧条目", "Only with supersedes_uuid, archive the old entry by default", "boolean"),
        ),
        tool(
            "update_memory",
            "按 UUID 修订，建议传 expected_revision。只传有变化的字段。冲突时重新读取，勿盲目重试。清空有效期用 none。",
            "Patch by UUID with expected_revision. Send only changes. On conflict reread first. Clear a validity bound with none.",
            uuid, field("old_title", "无 UUID 时使用唯一原始标题", "Unique original title when no UUID"),
            field("expected_revision", "上次读取的修订号", "Revision observed on the last read", "integer"),
            field("new_title", "新标题", "Replacement title"),
            field("content", "新正文，日记用 append_diary 续写", "New body. Use append_diary to extend a diary"),
            field("chunk_index", "仅导入文档，编号从 1 开始，与 content 单独提交", "Imported document only, one-based. Send separately with content", "integer"),
            category, contentType, source, folder, tags, credibility, importance, pinned, aiEnabled, validFrom, validUntil,
            field("archived", "归档或恢复", "Archive or restore", "boolean"),
            field("reinforce", "明确记录一次回忆", "Record an explicit recall", "boolean"),
        ),
        tool(
            "delete_memory",
            "永久删除，优先归档。批量操作先 preview=true 核对 UUID，有权限且确认目标后再删除。",
            "Permanent deletion. Prefer archiving. Preview the exact UUID set first and delete only authorized, confirmed targets.",
            uuid, title,
            field("uuids", "批量删除 2–50 个不同 UUID，逗号分隔，不与 uuid 或 title 混用", "2–50 distinct comma-separated UUIDs, exclusive of uuid and title"),
            field("preview", "true 只预览，不删除", "True previews the selection without deleting", "boolean"),
        ),
        tool(
            "link_memories", "按起点和终点 UUID 创建有向关系，重复关系会拒绝。", "Create a directed link between UUIDs. Duplicate links are rejected.",
            *endpointFields, linkType, weight, description,
        ),
        tool(
            "query_memory_links", "按 ID、端点或关系查询，指定的 ID 不存在会报错。", "Find links by ID, endpoints or type. A missing explicit ID is an error.",
            *linkLocator, field("limit", "1–200，默认 20", "1–200, default 20", "integer", default = "20"),
        ),
        tool(
            "update_memory_link", "按 ID 或唯一端点关系更新，不能制造重复边。", "Edit by ID or unique endpoints and type. Cannot duplicate a link.",
            *linkLocator, field("new_link_type", "新类型", "Replacement type"), weight, description,
        ),
        tool(
            "delete_memory_link", "只解除唯一匹配的关系，保留两端条目。", "Remove exactly one relationship, preserving both entries.",
            *linkLocator,
        ),
    )

    val byName = (reads + writes).associateBy { it.name }

    companion object {
        val english by lazy { MemoryToolPrompts(chinese = false) }
        val chinese by lazy { MemoryToolPrompts(chinese = true) }
    }
}
