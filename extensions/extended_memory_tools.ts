/* METADATA
{
    "name": "extended_memory_tools",
    "version": "1.0.0",
    "api_version": "1.0.0",
    "display_name": {
        "zh": "记忆库 · 记录与整理",
        "en": "Memory library · Write & organize"
    },
    "description": {
        "zh": "在当前角色绑定的空间记录事实、续写日记、整理知识和关系。先用 query_memory 查重，用 get_memory_by_title 核对原文与修订号，再按 UUID 写入。检索策略在记忆库设置中管理。",
        "en": "Work in the current role’s space. Search with query_memory, verify the entry and revision with get_memory_by_title, then write by UUID. Manage retrieval in library settings."
    },
    "category": "Memory",
    "enabledByDefault": true,
    "tools": [
        {
            "name": "create_memory",
            "description": {"zh": "新增长期事实、日记或知识。先查重。同目录活跃标题唯一；明确替代旧事实时传 supersedes_uuid。", "en": "Save a durable fact, diary or note after checking for duplicates. Active titles are unique per folder. Use supersedes_uuid for a confirmed replacement."},
            "parameters": [
                {"name": "title", "description": {"zh": "记忆标题", "en": "Memory title"}, "type": "string", "required": true},
                {"name": "content", "description": {"zh": "记忆内容", "en": "Memory content"}, "type": "string", "required": true},
                {"name": "content_type", "description": {"zh": "可选：内容类型，默认 text/plain", "en": "Optional: content type (default: text/plain)"}, "type": "string", "required": false},
                {"name": "source", "description": {"zh": "可选：来源，默认 ai_created", "en": "Optional: source (default: ai_created)"}, "type": "string", "required": false},
                {"name": "folder_path", "description": {"zh": "可选：文件夹路径，默认空（根目录）", "en": "Optional: folder path (default: empty = root)"}, "type": "string", "required": false},
                {"name": "tags", "description": {"zh": "可选：标签（逗号分隔字符串）", "en": "Optional: tags (comma-separated string)"}, "type": "string", "required": false},
                {"name": "credibility", "description": {"zh": "可选：可信度 0-1，默认 0.8", "en": "Optional: credibility 0-1 (default: 0.8)"}, "type": "number", "required": false},
                {"name": "importance", "description": {"zh": "可选：重要性 0-1，默认 0.5", "en": "Optional: importance 0-1 (default: 0.5)"}, "type": "number", "required": false},
                {"name": "library_kind", "description": {"zh": "可选：memory 记忆 / diary 日记 / knowledge 知识，默认 memory", "en": "Optional: memory / diary / knowledge (default: memory)"}, "type": "string", "required": false},
                {"name": "phase", "description": {"zh": "可选：仅日记，开篇阶段 note/plan/progress/decision/evidence/risk/validation", "en": "Optional: diary only, opening phase note/plan/progress/decision/evidence/risk/validation"}, "type": "string", "required": false},
                {"name": "category", "description": {"zh": "分类 preference / fact / decision / experience / event / other，独立于 source", "en": "preference / fact / decision / experience / event / other, independent of source"}, "type": "string", "required": false},
                {"name": "pinned", "description": {"zh": "是否置顶，慎用", "en": "Pin this entry sparingly"}, "type": "boolean", "required": false},
                {"name": "ai_enabled", "description": {"zh": "false 后 AI 无法再访问，仅用户可重新开启", "en": "After false, only the user can restore AI access"}, "type": "boolean", "required": false},
                {"name": "valid_from", "description": {"zh": "生效时间 YYYY-MM-DD 或 YYYY-MM-DD HH:mm（本地）", "en": "Valid from YYYY-MM-DD or YYYY-MM-DD HH:mm (local)"}, "type": "string", "required": false},
                {"name": "valid_until", "description": {"zh": "有效期末，同上；更新时空字符串清除时间", "en": "Valid until, same format. Empty string clears a bound on update"}, "type": "string", "required": false},
                {"name": "supersedes_uuid", "description": {"zh": "被替代条目的 UUID，保留历史", "en": "UUID superseded by this entry, preserving history"}, "type": "string", "required": false},
                {"name": "archive_superseded", "description": {"zh": "替代时归档旧条目，默认 true；未来生效不提前归档", "en": "Archive the old entry by default, never before a future start"}, "type": "boolean", "required": false}
            ]
        },
        {
            "name": "append_diary",
            "description": {"zh": "按 UUID 追加带时间的进度。closed 结项，重新开启需明确传 reopen=true 并追加内容。", "en": "Append a timestamped step by UUID. Use closed to finish. Explicitly set reopen=true to continue a closed diary."},
            "parameters": [
                {"name": "uuid", "description": {"zh": "可选：日记 UUID（优先使用，可定位同名条目）", "en": "Optional: diary UUID (preferred; resolves duplicate titles)"}, "type": "string", "required": false},
                {"name": "title", "description": {"zh": "日记标题（未提供 uuid 时必填）", "en": "Diary title (required when uuid is omitted)"}, "type": "string", "required": false},
                {"name": "content", "description": {"zh": "记录正文，最多 20000 字符；phase=closed 时可省略", "en": "Entry text, up to 20000 characters; optional when phase=closed"}, "type": "string", "required": false},
                {"name": "phase", "description": {"zh": "可选：note/plan/progress/decision/evidence/risk/validation/closed，默认 note", "en": "Optional: note/plan/progress/decision/evidence/risk/validation/closed (default: note)"}, "type": "string", "required": false},
                {"name": "reopen", "description": {"zh": "仅在明确继续已完结日记时设为 true，不能与 closed 同用", "en": "Set true only to continue a closed diary with a non-closed phase"}, "type": "boolean", "required": false}
            ]
        },
        {
            "name": "update_memory",
            "description": {"zh": "优先按 UUID 和 expected_revision 仅提交变更字段。发生修订冲突须重新读取；归档可撤销。", "en": "Prefer UUID and expected_revision. Send only changed fields. Read again on revision conflicts. Archiving is reversible."},
            "parameters": [
                {"name": "uuid", "description": {"zh": "可选：记忆 UUID（优先使用，可定位同名条目）", "en": "Optional: memory UUID (preferred; resolves duplicate titles)"}, "type": "string", "required": false},
                {"name": "old_title", "description": {"zh": "原始标题（未提供 uuid 时必填）", "en": "Old title (required when uuid is omitted)"}, "type": "string", "required": false},
                {"name": "new_title", "description": {"zh": "可选：新标题（重命名）", "en": "Optional: new title (rename)"}, "type": "string", "required": false},
                {"name": "content", "description": {"zh": "可选：新内容", "en": "Optional: new content"}, "type": "string", "required": false},
                {"name": "content_type", "description": {"zh": "可选：内容类型", "en": "Optional: content type"}, "type": "string", "required": false},
                {"name": "source", "description": {"zh": "可选：来源", "en": "Optional: source"}, "type": "string", "required": false},
                {"name": "credibility", "description": {"zh": "可选：可信度 0-1", "en": "Optional: credibility 0-1"}, "type": "number", "required": false},
                {"name": "importance", "description": {"zh": "可选：重要性 0-1", "en": "Optional: importance 0-1"}, "type": "number", "required": false},
                {"name": "folder_path", "description": {"zh": "可选：文件夹路径", "en": "Optional: folder path"}, "type": "string", "required": false},
                {"name": "tags", "description": {"zh": "可选：标签（逗号分隔字符串）", "en": "Optional: tags (comma-separated string)"}, "type": "string", "required": false},
                {"name": "category", "description": {"zh": "分类 preference / fact / decision / experience / event / other，独立于 source", "en": "preference / fact / decision / experience / event / other, independent of source"}, "type": "string", "required": false},
                {"name": "pinned", "description": {"zh": "是否置顶，慎用", "en": "Pin this entry sparingly"}, "type": "boolean", "required": false},
                {"name": "ai_enabled", "description": {"zh": "false 后 AI 无法再访问，仅用户可重新开启", "en": "After false, only the user can restore AI access"}, "type": "boolean", "required": false},
                {"name": "valid_from", "description": {"zh": "生效时间 YYYY-MM-DD 或 YYYY-MM-DD HH:mm（本地）", "en": "Valid from YYYY-MM-DD or YYYY-MM-DD HH:mm (local)"}, "type": "string", "required": false},
                {"name": "valid_until", "description": {"zh": "有效期末，同上；更新时空字符串清除时间", "en": "Valid until, same format. Empty string clears a bound on update"}, "type": "string", "required": false},
                {"name": "archived", "description": {"zh": "true 归档，false 恢复", "en": "true archives, false restores"}, "type": "boolean", "required": false},
                {"name": "expected_revision", "description": {"zh": "读取时的修订号，防止覆盖并发更改", "en": "Revision from the last read. Protects against concurrent edits"}, "type": "number", "required": false},
                {"name": "reinforce", "description": {"zh": "显式强化一次，浏览无需强化", "en": "Reinforce once explicitly. Omit for browsing"}, "type": "boolean", "required": false},
                {"name": "chunk_index", "description": {"zh": "仅导入文档，从 1 开始；与 content 一起单独更新", "en": "Imported document only, 1-based. Edit with content separately"}, "type": "number", "required": false}
            ]
        },
        {
            "name": "delete_memory",
            "description": {"zh": "仅按用户明确要求永久删除。优先归档。单条用 uuid 或唯一标题，批量必须逐项核实 UUID。", "en": "Permanently delete only on explicit user request. Prefer archiving. Use a UUID or unique title for one entry, verified UUIDs for a batch."},
            "parameters": [
                {"name": "uuid", "description": {"zh": "可选：记忆 UUID（优先使用，可定位同名条目）", "en": "Optional: memory UUID (preferred; resolves duplicate titles)"}, "type": "string", "required": false},
                {"name": "title", "description": {"zh": "要删除的记忆标题（未提供 uuid 时必填）", "en": "Memory title to delete (required when uuid is omitted)"}, "type": "string", "required": false},
                {"name": "uuids", "description": {"zh": "批量专用，逗号分隔 2–50 个不同 UUID，不得混用其他定位", "en": "Batch only. 2–50 distinct comma-separated UUIDs. No other locator"}, "type": "string", "required": false},
                {"name": "preview", "description": {"zh": "true 只预览删除目标，不写入", "en": "true previews targets without writing"}, "type": "boolean", "required": false}
            ]
        },
        {
            "name": "move_memory",
            "description": {"zh": "按 UUID 列表批量移动；可用来源目录收窄目标。", "en": "Move entries by UUID list. Optionally narrow by source folder."},
            "parameters": [
                {"name": "target_folder_path", "description": {"zh": "目标文件夹路径（空字符串表示未分类）", "en": "Target folder path (empty string means uncategorized)"}, "type": "string", "required": true},
                {"name": "uuids", "description": {"zh": "可选：UUID 列表（逗号或换行分隔，优先使用）", "en": "Optional: UUID list (comma/newline separated, preferred)"}, "type": "string", "required": false},
                {"name": "titles", "description": {"zh": "可选：标题列表（逗号或换行分隔）", "en": "Optional: title list (comma/newline separated)"}, "type": "string", "required": false},
                {"name": "source_folder_path", "description": {"zh": "可选：来源文件夹路径（空字符串表示未分类）", "en": "Optional: source folder path (empty string means uncategorized)"}, "type": "string", "required": false}
            ]
        },
        {
            "name": "memory_folders",
            "description": {"zh": "列目录或统计 AI 可见条目。重命名影响子目录；删除目录保留内容并移至根。", "en": "List folders or count AI-visible entries. Rename includes subfolders. Deleting a folder moves contents to root."},
            "parameters": [
                {"name": "action", "description": {"zh": "list（默认）/ stats / create / rename / delete", "en": "list (default) / stats / create / rename / delete"}, "type": "string", "required": false},
                {"name": "path", "description": {"zh": "目录路径，写操作必填", "en": "Folder path, required for changes"}, "type": "string", "required": false},
                {"name": "target_path", "description": {"zh": "重命名后的路径", "en": "New path for rename"}, "type": "string", "required": false},
                {"name": "offset", "description": {"zh": "非负分页起点，每页最多 100 行", "en": "Nonnegative offset, up to 100 rows per page"}, "type": "number", "required": false}
            ]
        },
        {
            "name": "link_memories",
            "description": {"zh": "建立有向关系，两个端点各传 UUID 或唯一标题。相同起点、终点和类型只创建一次。", "en": "Create a directed relation using a UUID or unique title at each end. The same endpoints and type are unique."},
            "parameters": [
                {"name": "source_title", "description": {"zh": "源记忆标题", "en": "Source memory title"}, "type": "string", "required": false},
                {"name": "target_title", "description": {"zh": "目标记忆标题", "en": "Target memory title"}, "type": "string", "required": false},
                {"name": "link_type", "description": {"zh": "可选：关系类型，默认 related", "en": "Optional: link type (default: related)"}, "type": "string", "required": false},
                {"name": "weight", "description": {"zh": "可选：强度 0-1，默认 0.7", "en": "Optional: weight 0-1 (default: 0.7)"}, "type": "number", "required": false},
                {"name": "description", "description": {"zh": "可选：关系描述", "en": "Optional: relationship description"}, "type": "string", "required": false},
                {"name": "source_uuid", "description": {"zh": "起点 UUID，优先于源标题", "en": "Source UUID, preferred over title"}, "type": "string", "required": false},
                {"name": "target_uuid", "description": {"zh": "终点 UUID，优先于目标标题", "en": "Target UUID, preferred over title"}, "type": "string", "required": false}
            ]
        },
        {
            "name": "query_memory_links",
            "description": {"zh": "按 link_id 精确查询，或按源、目标和类型筛选关系。", "en": "Look up a link_id or filter relations by source, target and type."},
            "parameters": [
                {"name": "link_id", "description": {"zh": "可选：链接 ID，正整数", "en": "Optional: positive integer link ID"}, "type": "number", "required": false},
                {"name": "source_title", "description": {"zh": "可选：源记忆标题", "en": "Optional: source memory title"}, "type": "string", "required": false},
                {"name": "target_title", "description": {"zh": "可选：目标记忆标题", "en": "Optional: target memory title"}, "type": "string", "required": false},
                {"name": "link_type", "description": {"zh": "可选：关系类型", "en": "Optional: link type"}, "type": "string", "required": false},
                {"name": "limit", "description": {"zh": "可选：返回上限 1-200，默认20", "en": "Optional: limit 1-200, default 20"}, "type": "number", "required": false},
                {"name": "source_uuid", "description": {"zh": "起点 UUID，优先于源标题", "en": "Source UUID, preferred over title"}, "type": "string", "required": false},
                {"name": "target_uuid", "description": {"zh": "终点 UUID，优先于目标标题", "en": "Target UUID, preferred over title"}, "type": "string", "required": false}
            ]
        },
        {
            "name": "update_memory_link",
            "description": {"zh": "更新记忆链接（按 link_id 或 source/target/link_type 定位）。", "en": "Update a memory link (by link_id or source/target/link_type)."},
            "parameters": [
                {"name": "link_id", "description": {"zh": "可选：链接 ID，正整数（优先使用）", "en": "Optional: positive integer link ID (preferred)"}, "type": "number", "required": false},
                {"name": "source_title", "description": {"zh": "可选：源记忆标题（未提供 link_id 时使用）", "en": "Optional: source title (used when link_id is not provided)"}, "type": "string", "required": false},
                {"name": "target_title", "description": {"zh": "可选：目标记忆标题（未提供 link_id 时使用）", "en": "Optional: target title (used when link_id is not provided)"}, "type": "string", "required": false},
                {"name": "link_type", "description": {"zh": "可选：当前关系类型（用于唯一定位）", "en": "Optional: current relation type (for unique resolution)"}, "type": "string", "required": false},
                {"name": "new_link_type", "description": {"zh": "可选：新的关系类型", "en": "Optional: new relation type"}, "type": "string", "required": false},
                {"name": "weight", "description": {"zh": "可选：新的强度 0-1", "en": "Optional: new weight 0-1"}, "type": "number", "required": false},
                {"name": "description", "description": {"zh": "可选：新的关系描述", "en": "Optional: new relationship description"}, "type": "string", "required": false},
                {"name": "source_uuid", "description": {"zh": "起点 UUID，优先于源标题", "en": "Source UUID, preferred over title"}, "type": "string", "required": false},
                {"name": "target_uuid", "description": {"zh": "终点 UUID，优先于目标标题", "en": "Target UUID, preferred over title"}, "type": "string", "required": false}
            ]
        },
        {
            "name": "delete_memory_link",
            "description": {"zh": "删除记忆链接（按 link_id 或 source/target/link_type 定位）。", "en": "Delete a memory link (by link_id or source/target/link_type)."},
            "parameters": [
                {"name": "link_id", "description": {"zh": "可选：链接 ID，正整数（优先使用）", "en": "Optional: positive integer link ID (preferred)"}, "type": "number", "required": false},
                {"name": "source_title", "description": {"zh": "可选：源记忆标题（未提供 link_id 时使用）", "en": "Optional: source title (used when link_id is not provided)"}, "type": "string", "required": false},
                {"name": "target_title", "description": {"zh": "可选：目标记忆标题（未提供 link_id 时使用）", "en": "Optional: target title (used when link_id is not provided)"}, "type": "string", "required": false},
                {"name": "link_type", "description": {"zh": "可选：关系类型（用于唯一定位）", "en": "Optional: relation type (for unique resolution)"}, "type": "string", "required": false},
                {"name": "source_uuid", "description": {"zh": "起点 UUID，优先于源标题", "en": "Source UUID, preferred over title"}, "type": "string", "required": false},
                {"name": "target_uuid", "description": {"zh": "终点 UUID，优先于目标标题", "en": "Target UUID, preferred over title"}, "type": "string", "required": false}
            ]
        },
        {
            "name": "update_user_preferences",
            "description": {"zh": "更新用户偏好信息（至少提供一个字段）。", "en": "Update user preferences (provide at least one field)."},
            "parameters": [
                {"name": "birth_date", "description": {"zh": "可选：出生日期（Unix 毫秒时间戳）", "en": "Optional: birth date (Unix ms timestamp)"}, "type": "number", "required": false},
                {"name": "gender", "description": {"zh": "可选：性别", "en": "Optional: gender"}, "type": "string", "required": false},
                {"name": "personality", "description": {"zh": "可选：性格特征", "en": "Optional: personality"}, "type": "string", "required": false},
                {"name": "identity", "description": {"zh": "可选：身份/角色", "en": "Optional: identity/role"}, "type": "string", "required": false},
                {"name": "occupation", "description": {"zh": "可选：职业", "en": "Optional: occupation"}, "type": "string", "required": false},
                {"name": "ai_style", "description": {"zh": "可选：偏好 AI 交互风格", "en": "Optional: preferred AI interaction style"}, "type": "string", "required": false}
            ]
        }
    ]
}
*/

const ExtendedMemoryTools = (function () {

    interface ToolResponse {
        success: boolean;
        message: string;
        data?: string | import('./types/results').MemoryLinkResultData | import('./types/results').MemoryLinkQueryResultData;
    }

    function resolveCallerCardId(): string | undefined {
        if (typeof getCallerCardId !== 'function') {
            return undefined;
        }
        const callerCardId = getCallerCardId()?.trim();
        return callerCardId || undefined;
    }

    type Category = import('./types/memory').Memory.CreateOptions['category'];
    type DiaryPhase = import('./types/memory').Memory.DiaryPhase;
    interface EntryFields {
        category?: Category;
        content_type?: string;
        source?: string;
        folder_path?: string;
        tags?: string;
        credibility?: number;
        importance?: number;
        pinned?: boolean;
        ai_enabled?: boolean;
        valid_from?: string;
        valid_until?: string;
    }

    // Avoid truthiness checks here. false, zero and explicit clears carry distinct meanings.
    function entryFields(params: EntryFields) {
        return {
            category: params.category,
            contentType: params.content_type,
            source: params.source,
            folderPath: params.folder_path,
            tags: params.tags,
            credibility: params.credibility,
            importance: params.importance,
            pinned: params.pinned,
            aiEnabled: params.ai_enabled,
            validFrom: params.valid_from,
            validUntil: params.valid_until,
        };
    }

    async function create_memory(params: EntryFields & {
        title: string;
        content: string;
        library_kind?: "memory" | "diary" | "knowledge";
        phase?: Exclude<DiaryPhase, "closed">;
        supersedes_uuid?: string;
        archive_superseded?: boolean;
    }): Promise<ToolResponse> {
        const result = await Tools.Memory.create({
            ...entryFields(params),
            title: params.title,
            content: params.content,
            supersedesUuid: params.supersedes_uuid,
            archiveSuperseded: params.archive_superseded,
            libraryKind: params.library_kind,
            phase: params.phase,
            callerCardId: resolveCallerCardId(),
        });
        return { success: result.length > 0, message: '记忆创建完成', data: result };
    }

    // 只追加，不改写：要更正之前的记录就再追加一条说明，或显式调用 update_memory 改写全文。
    async function append_diary(params: { uuid?: string; title?: string; content?: string; phase?: DiaryPhase; reopen?: boolean }): Promise<ToolResponse> {
        const result = await Tools.Memory.appendDiary({
            uuid: params.uuid,
            title: params.title,
            content: params.content,
            phase: params.phase,
            reopen: params.reopen,
            callerCardId: resolveCallerCardId(),
        });
        return { success: result.length > 0, message: '日记续写完成', data: result };
    }

    async function update_memory(params: EntryFields & {
        uuid?: string;
        old_title?: string;
        new_title?: string;
        content?: string;
        archived?: boolean;
        reinforce?: boolean;
        chunk_index?: number;
        expected_revision?: number;
    }): Promise<ToolResponse> {
        const result = await Tools.Memory.update({
            ...entryFields(params),
            uuid: params.uuid,
            oldTitle: params.old_title,
            newTitle: params.new_title,
            content: params.content,
            archived: params.archived,
            reinforce: params.reinforce,
            chunkIndex: params.chunk_index,
            expectedRevision: params.expected_revision,
            callerCardId: resolveCallerCardId(),
        });
        return { success: result.length > 0, message: '记忆更新完成', data: result };
    }

    async function delete_memory(params: { uuid?: string; title?: string; uuids?: string; preview?: boolean }): Promise<ToolResponse> {
        const result = await Tools.Memory.deleteMemory({
            uuids: params.uuids,
            preview: params.preview,
            uuid: params.uuid,
            title: params.title,
            callerCardId: resolveCallerCardId(),
        });
        return { success: result.length > 0, message: params.preview ? '已预览，未删除' : '记忆删除完成', data: result };
    }

    async function move_memory(params: { target_folder_path: string; uuids?: string; titles?: string; source_folder_path?: string }): Promise<ToolResponse> {
        const splitList = (raw: string | undefined) => raw
            ? raw.split(/[,\n|]/).map(s => s.trim()).filter(Boolean)
            : undefined;
        const result = await Tools.Memory.move({
            targetFolderPath: params.target_folder_path,
            uuids: splitList(params.uuids),
            titles: splitList(params.titles),
            sourceFolderPath: params.source_folder_path,
            callerCardId: resolveCallerCardId(),
        });
        return { success: result.length > 0, message: '记忆移动完成', data: result };
    }

    async function memory_folders(params: {
        action?: "list" | "stats" | "create" | "rename" | "delete";
        path?: string;
        target_path?: string;
        offset?: number;
    }): Promise<ToolResponse> {
        const result = await Tools.Memory.folders({
            action: params.action,
            path: params.path,
            targetPath: params.target_path,
            offset: params.offset,
            callerCardId: resolveCallerCardId(),
        });
        return { success: result.length > 0, message: '已处理记忆目录请求', data: result };
    }

    interface Endpoints {
        source_uuid?: string;
        target_uuid?: string;
        source_title?: string;
        target_title?: string;
        link_type?: string;
    }

    function endpoints(params: Endpoints) {
        return {
            sourceUuid: params.source_uuid,
            targetUuid: params.target_uuid,
            sourceTitle: params.source_title,
            targetTitle: params.target_title,
            linkType: params.link_type,
            callerCardId: resolveCallerCardId(),
        };
    }

    async function link_memories(params: Endpoints & { weight?: number; description?: string }): Promise<ToolResponse> {
        const result = await Tools.Memory.link({
            ...endpoints(params),
            weight: params.weight,
            description: params.description,
        });
        return { success: !!result, message: '记忆链接创建完成', data: result };
    }

    async function query_memory_links(params: Endpoints & { link_id?: number; limit?: number }): Promise<ToolResponse> {
        const result = await Tools.Memory.queryLinks({
            linkId: params.link_id,
            ...endpoints(params),
            limit: params.limit,
        });
        return { success: !!result, message: '记忆链接查询完成', data: result };
    }

    async function update_memory_link(params: Endpoints & { link_id?: number; new_link_type?: string; weight?: number; description?: string }): Promise<ToolResponse> {
        const result = await Tools.Memory.updateLink({
            linkId: params.link_id,
            ...endpoints(params),
            newLinkType: params.new_link_type,
            weight: params.weight,
            description: params.description,
        });
        return { success: !!result, message: '记忆链接更新完成', data: result };
    }

    async function delete_memory_link(params: Endpoints & { link_id?: number }): Promise<ToolResponse> {
        const result = await Tools.Memory.deleteLink({
            linkId: params.link_id,
            ...endpoints(params),
        });
        return { success: result.length > 0, message: '记忆链接删除完成', data: result };
    }

    async function update_user_preferences(params: { birth_date?: number; gender?: string; personality?: string; identity?: string; occupation?: string; ai_style?: string }): Promise<ToolResponse> {
        const toolParams: ToolParams = {};
        if (params.birth_date !== undefined) toolParams.birth_date = params.birth_date;
        if (params.gender !== undefined) toolParams.gender = params.gender;
        if (params.personality !== undefined) toolParams.personality = params.personality;
        if (params.identity !== undefined) toolParams.identity = params.identity;
        if (params.occupation !== undefined) toolParams.occupation = params.occupation;
        if (params.ai_style !== undefined) toolParams.ai_style = params.ai_style;

        const result = await toolCall({ name: "update_user_preferences", params: toolParams });
        const success = result.length > 0;
        return { success, message: '用户偏好更新完成', data: result };
    }

    function wrapToolExecution<P>(func: (params: P) => Promise<ToolResponse>) {
        return async (params: P) => {
            try {
                complete(await func(params));
            } catch (error) {
                console.error('Memory tool failed', func.name);
                const message = error instanceof Error ? error.message :
                    typeof error === 'string' ? error : '宿主未提供错误说明';
                complete({ success: false, message });
            }
        };
    }

    async function main() {
        const results: Array<{ tool: string; result: { success: null; message: string } }> = [];

        // 这些工具都可能修改记忆/偏好，默认不做自动化演示，避免污染用户数据。
        results.push({ tool: 'create_memory', result: { success: null, message: '未测试（会写入记忆库）' } });
        results.push({ tool: 'update_memory', result: { success: null, message: '未测试（会修改记忆库）' } });
        results.push({ tool: 'append_diary', result: { success: null, message: '未测试（会写入日记）' } });
        results.push({ tool: 'delete_memory', result: { success: null, message: '未测试（会删除记忆库数据）' } });
        results.push({ tool: 'memory_folders', result: { success: null, message: '未测试（目录与统计）' } });
        results.push({ tool: 'move_memory', result: { success: null, message: '未测试（会批量修改记忆文件夹）' } });
        results.push({ tool: 'link_memories', result: { success: null, message: '未测试（会修改记忆库链接）' } });
        results.push({ tool: 'query_memory_links', result: { success: null, message: '未测试（只读查询）' } });
        results.push({ tool: 'update_memory_link', result: { success: null, message: '未测试（会修改记忆库链接）' } });
        results.push({ tool: 'delete_memory_link', result: { success: null, message: '未测试（会删除记忆库链接）' } });
        results.push({ tool: 'update_user_preferences', result: { success: null, message: '未测试（会修改用户偏好）' } });

        complete({
            success: true,
            message: "拓展记忆工具包加载完成（未执行破坏性测试）",
            data: { results }
        });
    }

    return {
        create_memory: wrapToolExecution(create_memory),
        append_diary: wrapToolExecution(append_diary),
        update_memory: wrapToolExecution(update_memory),
        delete_memory: wrapToolExecution(delete_memory),
        move_memory: wrapToolExecution(move_memory),
        memory_folders: wrapToolExecution(memory_folders),
        link_memories: wrapToolExecution(link_memories),
        query_memory_links: wrapToolExecution(query_memory_links),
        update_memory_link: wrapToolExecution(update_memory_link),
        delete_memory_link: wrapToolExecution(delete_memory_link),
        update_user_preferences: wrapToolExecution(update_user_preferences),
        main,
    };
})();

exports.create_memory = ExtendedMemoryTools.create_memory;
exports.append_diary = ExtendedMemoryTools.append_diary;
exports.update_memory = ExtendedMemoryTools.update_memory;
exports.delete_memory = ExtendedMemoryTools.delete_memory;
exports.move_memory = ExtendedMemoryTools.move_memory;
exports.memory_folders = ExtendedMemoryTools.memory_folders;
exports.link_memories = ExtendedMemoryTools.link_memories;
exports.query_memory_links = ExtendedMemoryTools.query_memory_links;
exports.update_memory_link = ExtendedMemoryTools.update_memory_link;
exports.delete_memory_link = ExtendedMemoryTools.delete_memory_link;
exports.update_user_preferences = ExtendedMemoryTools.update_user_preferences;
exports.main = ExtendedMemoryTools.main;
