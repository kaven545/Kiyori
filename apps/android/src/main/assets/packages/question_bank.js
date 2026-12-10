"use strict";
/* METADATA
{
    "name": "question_bank",
    "api_version": "1.0.0",
    "display_name": {
        "zh": "题库助手",
        "en": "Kiyori Question Bank"
    },
    "description": {
        "zh": "调用 Kiyori 内置「题库」工具：浏览多学科题库目录、关键词/语义/混合搜题（遵守测试保密边界）、互动抽题测验与错题归档、导入本地多格式题库（SQLite/XLSX/DOCX/JSON/CSV/ZIP）、自建题集与文件夹整理、复盘练习会话与一键归档、薄弱点诊断、智能组卷、每日目标与索引优化管理。",
        "en": "Interact with Kiyori's built-in Question Bank: browse multi-subject libraries, run keyword/semantic/hybrid search (with test secrecy), sample quiz questions, manage wrong book/favorites/notes, review & archive practice sessions, organize folders/collections, import/export files, diagnose weak points, assemble mock exams, set study goals, and control search/vector indexes."
    },
    "enabledByDefault": true,
    "category": "Productivity",
    "tools": [
        {
            "name": "help",
            "description": {
                "zh": "阅读题库工作流、数据模型（question_id / occurrence_id / collection_id）与分场景最佳实践示例。",
                "en": "Read the workflow, data model (question_id / occurrence_id / collection_id), and scenario examples."
            },
            "parameters": []
        },
        {
            "name": "get_stats",
            "description": {
                "zh": "读取当前本地题库规模（规范题数、原题数、题集数、题型/考试分布、全文与向量索引状态）以及用户今日学习统计、目标进度与连续打卡天数。",
                "en": "Read local catalog statistics, index status, and the user's today study progress and streak."
            },
            "parameters": []
        },
        {
            "name": "browse_library",
            "description": {
                "zh": "按学习顺序浏览题库目录树（自动兼容常见考试章节/年份/学科顺序及通用多学科目录）。",
                "en": "Browse the question bank directory hierarchy in curated learning order."
            },
            "parameters": [
                {
                    "name": "parent_path",
                    "description": { "zh": "父目录路径，留空查看根目录", "en": "Parent folder path; leave empty for root." },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "list_collections",
            "description": {
                "zh": "按关键词、顶层分类或学科筛选并分页列出题集及其答题进度。",
                "en": "List and filter question collections with progress counts."
            },
            "parameters": [
                { "name": "keyword", "description": { "zh": "标题或路径关键词", "en": "Keyword in title or path" }, "type": "string", "required": false },
                { "name": "exam", "description": { "zh": "顶层分类/考试筛选", "en": "Top-level exam or category filter" }, "type": "string", "required": false },
                { "name": "subject", "description": { "zh": "学科筛选", "en": "Subject filter" }, "type": "string", "required": false },
                { "name": "limit", "description": { "zh": "1..200，默认 50", "en": "Page size 1..200, default 50" }, "type": "number", "required": false },
                { "name": "offset", "description": { "zh": "分页偏移量，默认 0", "en": "Offset, default 0" }, "type": "number", "required": false }
            ]
        },
        {
            "name": "get_collection_outline",
            "description": {
                "zh": "查看指定题集的题号目录、题型、年份、答题状态与收藏/错题标记。",
                "en": "Inspect question slots, types, years, and progress inside a collection."
            },
            "parameters": [
                { "name": "collection_id", "description": { "zh": "来自 browse_library 或 list_collections 的 collection_id", "en": "Collection ID" }, "type": "string", "required": true },
                { "name": "saved_kind", "description": { "zh": "可选：favorite 仅看收藏 / wrong 仅看错题", "en": "Optional filter: favorite or wrong" }, "type": "string", "required": false },
                { "name": "limit", "description": { "zh": "1..500，默认 100", "en": "Page size" }, "type": "number", "required": false },
                { "name": "offset", "description": { "zh": "偏移量，默认 0", "en": "Offset" }, "type": "number", "required": false }
            ]
        },
        {
            "name": "search_questions",
            "description": {
                "zh": "按关键词（FTS）、语义或混合模式全库搜题，支持限定搜索范围、精确题型组合、分类与学科，返回匹配度分值并严格遵守测试模式保密边界。",
                "en": "Search questions across the catalog using keyword, semantic, or hybrid mode with full filters and test secrecy."
            },
            "parameters": [
                { "name": "query", "description": { "zh": "搜索关键词、原题编号或语义描述", "en": "Search query" }, "type": "string", "required": true },
                { "name": "mode", "description": { "zh": "keyword（默认）/ semantic / hybrid", "en": "keyword (default), semantic, or hybrid" }, "type": "string", "required": false },
                { "name": "search_fields", "description": { "zh": "搜索范围数组：stem / answer / point / explanation", "en": "Array of stem/answer/point/explanation" }, "type": "array", "required": false },
                { "name": "question_types", "description": { "zh": "题型筛选数组，如 ['A1型题','X型题','单选题']", "en": "Array of question type labels" }, "type": "array", "required": false },
                { "name": "exam", "description": { "zh": "顶层分类/考试过滤（全模式生效）", "en": "Exam filter (applies to all modes)" }, "type": "string", "required": false },
                { "name": "subject", "description": { "zh": "学科过滤（全模式生效）", "en": "Subject filter (applies to all modes)" }, "type": "string", "required": false },
                { "name": "limit", "description": { "zh": "1..50，默认 15", "en": "Result limit 1..50" }, "type": "number", "required": false },
                { "name": "include_solution", "description": { "zh": "是否包含答案、考点与解析（默认 true；给用户出题测验时设为 false；测试进行中自动保密）", "en": "Include answer/point/explanation (default true)" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "get_question",
            "description": {
                "zh": "按 occurrence_id 或 question_id 获取完整题目详情（含共用病例题干、选项、答案、考点、解析、私有笔记与全部来源）。",
                "en": "Fetch full details of a question by occurrence_id or question_id."
            },
            "parameters": [
                { "name": "occurrence_id", "description": { "zh": "原题位置 ID（优先使用）", "en": "Occurrence ID" }, "type": "number", "required": false },
                { "name": "question_id", "description": { "zh": "规范题 ID（如 q_...）", "en": "Canonical question ID" }, "type": "string", "required": false },
                { "name": "include_solution", "description": { "zh": "是否返回答案与解析，默认 true", "en": "Include solution (default true)" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "sample_questions",
            "description": {
                "zh": "按题集、分类、学科、题型或从错题本/收藏夹随机抽取若干道题目（适合对话互动抽背与随堂测验）。",
                "en": "Randomly sample questions by collection, exam, subject, type, or from wrong/favorite lists."
            },
            "parameters": [
                { "name": "count", "description": { "zh": "抽题数量 1..50，默认 5", "en": "Number of questions 1..50" }, "type": "number", "required": false },
                { "name": "collection_id", "description": { "zh": "限定题集 ID", "en": "Collection ID filter" }, "type": "string", "required": false },
                { "name": "exam", "description": { "zh": "限定分类/考试", "en": "Exam filter" }, "type": "string", "required": false },
                { "name": "subject", "description": { "zh": "限定学科", "en": "Subject filter" }, "type": "string", "required": false },
                { "name": "question_type", "description": { "zh": "限定题型（如 A1型题、多选题）", "en": "Question type filter" }, "type": "string", "required": false },
                { "name": "saved_kind", "description": { "zh": "从错题本或收藏夹抽题：wrong / favorite", "en": "Sample from wrong or favorite book" }, "type": "string", "required": false },
                { "name": "include_solution", "description": { "zh": "是否附带答案解析（默认 true）", "en": "Include solutions (default true)" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "create_collection",
            "description": {
                "zh": "创建新题集（或获取同路径已有题集），返回 collection_id 供 add_questions 写入题目。",
                "en": "Create or open a question bank collection."
            },
            "parameters": [
                { "name": "title", "description": { "zh": "题集名称（必填）", "en": "Collection title" }, "type": "string", "required": true },
                { "name": "exam", "description": { "zh": "顶层分类/考试名", "en": "Top-level category or exam" }, "type": "string", "required": false },
                { "name": "collection_kind", "description": { "zh": "二级组织类型（如 '考点顺序'、'章节练习'）", "en": "Collection kind" }, "type": "string", "required": false },
                { "name": "subject", "description": { "zh": "学科名称", "en": "Subject" }, "type": "string", "required": false },
                { "name": "relative_path", "description": { "zh": "可选完整自定义相对路径", "en": "Optional custom relative path" }, "type": "string", "required": false },
                { "name": "year", "description": { "zh": "可选年份（如 2026）", "en": "Optional year" }, "type": "number", "required": false }
            ]
        },
        {
            "name": "add_questions",
            "description": {
                "zh": "向指定题集批量写入 1..100 道结构化题目，自动去重、标准化 A–J 选项、识别共用病例题干并更新检索索引。",
                "en": "Batch-insert 1..100 structured questions into a collection with normalization, deduplication, and FTS indexing."
            },
            "parameters": [
                { "name": "collection_id", "description": { "zh": "目标题集 ID", "en": "Target collection ID" }, "type": "string", "required": true },
                {
                    "name": "questions",
                    "description": {
                        "zh": "题目对象数组，每项含 stem（必填）、raw_type、options（字符串数组，最多10项）、answer、point、explanation、source_code",
                        "en": "Array of question objects with stem, raw_type, options, answer, point, explanation, source_code"
                    },
                    "type": "array",
                    "required": true
                }
            ]
        },
        {
            "name": "update_question",
            "description": {
                "zh": "修改/勘误指定 occurrence_id 题目的题干、选项、答案、考点或解析并同步更新索引。",
                "en": "Update an existing question's content and rebuild its search index entry."
            },
            "parameters": [
                { "name": "occurrence_id", "description": { "zh": "原题 occurrence_id", "en": "Occurrence ID" }, "type": "number", "required": true },
                { "name": "raw_type", "description": { "zh": "题型", "en": "Question type" }, "type": "string", "required": false },
                { "name": "stem", "description": { "zh": "题干", "en": "Stem" }, "type": "string", "required": false },
                { "name": "options", "description": { "zh": "选项正文数组", "en": "Options array" }, "type": "array", "required": false },
                { "name": "answer", "description": { "zh": "标准答案", "en": "Answer" }, "type": "string", "required": false },
                { "name": "point", "description": { "zh": "考点", "en": "Knowledge point" }, "type": "string", "required": false },
                { "name": "explanation", "description": { "zh": "标准解析", "en": "Explanation" }, "type": "string", "required": false },
                { "name": "source_code", "description": { "zh": "原题编号", "en": "Source code" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "delete_question",
            "description": { "zh": "从题库中删除指定 occurrence_id 原题记录。", "en": "Delete a question occurrence." },
            "parameters": [
                { "name": "occurrence_id", "description": { "zh": "原题 occurrence_id", "en": "Occurrence ID" }, "type": "number", "required": true }
            ]
        },
        {
            "name": "delete_collection",
            "description": { "zh": "删除指定题集及其独有题目（不删除个人历史试卷）。", "en": "Delete a collection by ID." },
            "parameters": [
                { "name": "collection_id", "description": { "zh": "题集 ID", "en": "Collection ID" }, "type": "string", "required": true }
            ]
        },
        {
            "name": "import_file",
            "description": {
                "zh": "将本机文件导入题库，支持标准 SQLite 题库文件（catalog.sqlite3）、.xlsx、.docx、.json、.jsonl、.csv 及多级目录 .zip 压缩包。",
                "en": "Import a local catalog.sqlite3, XLSX, DOCX, JSON, JSONL, CSV, or ZIP archive into the Question Bank."
            },
            "parameters": [
                { "name": "path", "description": { "zh": "本机可读文件的绝对路径", "en": "Absolute path to local file" }, "type": "string", "required": true },
                { "name": "exam", "description": { "zh": "可选顶层分类名", "en": "Optional exam/category" }, "type": "string", "required": false },
                { "name": "subject", "description": { "zh": "可选学科名", "en": "Optional subject" }, "type": "string", "required": false },
                { "name": "title", "description": { "zh": "可选题集名", "en": "Optional collection title" }, "type": "string", "required": false },
                { "name": "replace_existing", "description": { "zh": "仅导入 sqlite3 时有效：是否替换现有题库（默认 false 增量合并）", "en": "For sqlite3: replace existing catalog (default false)" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "study_items",
            "description": {
                "zh": "读取或维护用户的收藏夹、错题本（含按原路径目录统计与主动加入错题）与私有题目笔记。",
                "en": "Read or manage the user's favorites, wrong book (including add_wrong & directory tree), and private notes."
            },
            "parameters": [
                {
                    "name": "operation",
                    "description": {
                        "zh": "list_favorites / list_wrong / list_saved_tree / toggle_favorite / add_wrong / remove_wrong / list_notes / save_note",
                        "en": "Operation name"
                    },
                    "type": "string",
                    "required": true
                },
                { "name": "occurrence_id", "description": { "zh": "toggle_favorite / add_wrong / remove_wrong / save_note 时必填", "en": "Occurrence ID" }, "type": "number", "required": false },
                { "name": "kind", "description": { "zh": "list_saved_tree 时可选：wrong（默认）或 favorite", "en": "wrong or favorite for list_saved_tree" }, "type": "string", "required": false },
                { "name": "parent_path", "description": { "zh": "list_saved_tree 时的父路径，留空查根目录", "en": "Parent path for list_saved_tree" }, "type": "string", "required": false },
                { "name": "body", "description": { "zh": "save_note 时填写笔记正文（空字符串表示删除）", "en": "Note text for save_note" }, "type": "string", "required": false },
                { "name": "limit", "description": { "zh": "列表返回条数 1..200", "en": "Limit" }, "type": "number", "required": false },
                { "name": "offset", "description": { "zh": "分页偏移量", "en": "Offset" }, "type": "number", "required": false }
            ]
        },
        {
            "name": "practice_history",
            "description": {
                "zh": "读取用户的练习会话历史与成绩概览，便于制定个性化复习计划与薄弱点分析。",
                "en": "Read the user's practice session history for personalized review analysis."
            },
            "parameters": [
                { "name": "status", "description": { "zh": "all（默认）/ active / complete / archived", "en": "Status filter" }, "type": "string", "required": false },
                { "name": "limit", "description": { "zh": "1..100，默认 20", "en": "Limit" }, "type": "number", "required": false },
                { "name": "offset", "description": { "zh": "偏移量", "en": "Offset" }, "type": "number", "required": false }
            ]
        },
        {
            "name": "get_practice_session",
            "description": {
                "zh": "读取指定练习会话（留空则自动读取最近会话）的逐题作答与错题明细，便于 AI 逐题复盘讲解（测试模式进行中严格保密答案与对错）。",
                "en": "Inspect question-by-question details of a practice session for targeted review (enforces test secrecy while active)."
            },
            "parameters": [
                { "name": "session_id", "description": { "zh": "可选会话 ID，留空则取最近进行中或最近一次会话", "en": "Optional session ID" }, "type": "string", "required": false },
                { "name": "filter", "description": { "zh": "all（默认）/ wrong / unanswered / answered", "en": "Item filter" }, "type": "string", "required": false },
                { "name": "limit", "description": { "zh": "1..100，默认 30", "en": "Page size" }, "type": "number", "required": false },
                { "name": "offset", "description": { "zh": "偏移量，默认 0", "en": "Offset" }, "type": "number", "required": false }
            ]
        },
        {
            "name": "manage_practice_sessions",
            "description": {
                "zh": "管理练习记录归档：单条归档/恢复、按状态一键全部归档、全部恢复，或清理已归档记录。",
                "en": "Archive/unarchive a session, archive all unarchived sessions, restore all archived sessions, or delete archived records."
            },
            "parameters": [
                { "name": "operation", "description": { "zh": "archive / unarchive / archive_all / restore_all / delete_archived", "en": "Operation name" }, "type": "string", "required": true },
                { "name": "session_id", "description": { "zh": "archive / unarchive 必填；delete_archived 留空则清空全部已归档", "en": "Session ID" }, "type": "string", "required": false },
                { "name": "status", "description": { "zh": "archive_all 可选：all（默认）/ active / complete", "en": "Filter for archive_all" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "export_data",
            "description": {
                "zh": "将题库（catalog）或个人学习数据（study）导出为 JSONL 或 CSV 文件到 Download/Kiyori/QuestionBank/。",
                "en": "Export catalog or personal study data to JSONL or CSV under Download/Kiyori/QuestionBank/."
            },
            "parameters": [
                { "name": "target", "description": { "zh": "catalog（默认）或 study", "en": "catalog or study" }, "type": "string", "required": false },
                { "name": "format", "description": { "zh": "jsonl（默认）或 csv", "en": "jsonl or csv" }, "type": "string", "required": false },
                { "name": "collection_id", "description": { "zh": "导出单个题集时可选传入", "en": "Optional collection ID filter" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "create_mock_exam",
            "description": {
                "zh": "智能组卷：按多题集、分类、学科、抽题范围（全部/仅未做/优先错题/仅收藏）与题型配额一键生成专属模拟考卷并创建练习会话（测试模式严格保密答案）。",
                "en": "Assemble a custom mock exam session across collections/exams/subjects with scope and per-type quotas."
            },
            "parameters": [
                { "name": "title", "description": { "zh": "模拟卷标题", "en": "Mock exam title" }, "type": "string", "required": false },
                { "name": "collection_ids", "description": { "zh": "限定题集 ID 数组（可选）", "en": "Optional array of collection IDs" }, "type": "array", "required": false },
                { "name": "exam", "description": { "zh": "按顶层分类筛选（可选）", "en": "Optional exam/category filter" }, "type": "string", "required": false },
                { "name": "subject", "description": { "zh": "按学科筛选（可选）", "en": "Optional subject filter" }, "type": "string", "required": false },
                { "name": "scope", "description": { "zh": "抽题范围：all（默认）/ unanswered / wrong_first / favorite", "en": "all, unanswered, wrong_first, or favorite" }, "type": "string", "required": false },
                { "name": "total_count", "description": { "zh": "未传 type_quotas 时的总题量 1..200，默认 20", "en": "Total count when type_quotas is omitted (1..200)" }, "type": "number", "required": false },
                { "name": "type_quotas", "description": { "zh": "按题型配额对象，如 {'A1型题': 30, 'A2型题': 20, 'X型题': 10}", "en": "Optional per-type quota object" }, "type": "object", "required": false },
                { "name": "mode", "description": { "zh": "开考模式：test（默认）/ practice / speed / memorize", "en": "test (default), practice, speed, or memorize" }, "type": "string", "required": false },
                { "name": "include_solution", "description": { "zh": "是否返回答案解析（测试模式下强制保密不返回）", "en": "Include solutions in preview (always false in test mode)" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "get_weak_points",
            "description": {
                "zh": "按学科、题型与高频错题考点聚合分析用户薄弱项与正确率，便于制定针对性复习计划。",
                "en": "Analyze the user's weak points aggregated by subject, question type, and top missed knowledge points."
            },
            "parameters": [
                { "name": "limit", "description": { "zh": "每个维度返回前 N 项（1..30，默认 10）", "en": "Top N items per dimension (1..30, default 10)" }, "type": "number", "required": false }
            ]
        },
        {
            "name": "get_question_versions",
            "description": {
                "zh": "查询某道规范题在不同来源文件中的全部内容版本与答案冲突详情（遵守测试模式保密边界）。",
                "en": "Inspect all source content versions and answer conflicts for a canonical question."
            },
            "parameters": [
                { "name": "question_id", "description": { "zh": "规范题 ID（如 q_...）", "en": "Canonical question ID" }, "type": "string", "required": false },
                { "name": "occurrence_id", "description": { "zh": "原题 occurrence_id（可替代 question_id）", "en": "Occurrence ID" }, "type": "number", "required": false }
            ]
        },
        {
            "name": "index_status",
            "description": {
                "zh": "查看本地全文检索索引（FTS5 原生复用或 FTS4 后台分批构建进度）与语义向量索引状态。",
                "en": "Check full-text search index and semantic vector index status."
            },
            "parameters": []
        },
        {
            "name": "rebuild_search_index",
            "description": {
                "zh": "在后台触发非阻塞分批重建本地全文检索索引，不阻塞对话或刷题。",
                "en": "Trigger a non-blocking background full-text search index rebuild."
            },
            "parameters": [
                { "name": "reset", "description": { "zh": "是否从头重置游标重建（默认 true；false 表示断点续建）", "en": "Reset cursor from scratch (default true) or resume (false)" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "build_vector_index",
            "description": {
                "zh": "控制后台并发语义向量索引构建（start / pause / cancel）或测试嵌入模型服务连通性与延迟（test）。",
                "en": "Start, pause, cancel concurrent semantic vector index building, or test embedding service connectivity."
            },
            "parameters": [
                { "name": "operation", "description": { "zh": "start（默认）/ pause / cancel / test", "en": "start, pause, cancel, or test" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "move_or_rename_collection",
            "description": {
                "zh": "重命名或移动题集目录路径（同步更新错题、收藏与历史记录路径引用）。",
                "en": "Rename or move a collection across folders."
            },
            "parameters": [
                { "name": "collection_id", "description": { "zh": "题集 ID", "en": "Collection ID" }, "type": "string", "required": true },
                { "name": "title", "description": { "zh": "新题集名称（可选）", "en": "New collection title" }, "type": "string", "required": false },
                { "name": "exam", "description": { "zh": "新顶层分类（可选）", "en": "New exam/category" }, "type": "string", "required": false },
                { "name": "collection_kind", "description": { "zh": "新二级组织类型（可选）", "en": "New collection kind" }, "type": "string", "required": false },
                { "name": "subject", "description": { "zh": "新学科名（可选）", "en": "New subject" }, "type": "string", "required": false }
            ]
        },
        {
            "name": "manage_folders_and_banks",
            "description": {
                "zh": "整理题库目录结构：重命名文件夹、删除整文件夹、合并多个题集，或查看历史导入批次。",
                "en": "Rename or delete a folder, merge multiple collections, or list import runs."
            },
            "parameters": [
                { "name": "operation", "description": { "zh": "rename_folder / delete_folder / merge_collections / list_import_runs", "en": "Operation name" }, "type": "string", "required": true },
                { "name": "folder_path", "description": { "zh": "rename_folder / delete_folder 必填", "en": "Folder path" }, "type": "string", "required": false },
                { "name": "new_name", "description": { "zh": "rename_folder 必填", "en": "New folder name" }, "type": "string", "required": false },
                { "name": "source_collection_ids", "description": { "zh": "merge_collections 必填：源题集 ID 数组", "en": "Source collection IDs" }, "type": "array", "required": false },
                { "name": "target_collection_id", "description": { "zh": "merge_collections 必填：目标题集 ID", "en": "Target collection ID" }, "type": "string", "required": false },
                { "name": "delete_sources", "description": { "zh": "merge_collections 可选：合并后是否删除源题集（默认 false）", "en": "Delete source collections after merge" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "update_study_goals",
            "description": {
                "zh": "根据用户备考节奏调整每日做题数量目标（5..1000）与每日学习时长目标（5..480 分钟）。",
                "en": "Update daily question count and duration targets."
            },
            "parameters": [
                { "name": "daily_question_target", "description": { "zh": "每日做题目标（5..1000）", "en": "Daily question target" }, "type": "number", "required": false },
                { "name": "daily_duration_target_minutes", "description": { "zh": "每日学习时长目标（5..480 分钟）", "en": "Daily duration target in minutes" }, "type": "number", "required": false }
            ]
        }
    ]
}
*/
Object.defineProperty(exports, "__esModule", { value: true });

function cleanOptions(params) {
    if (!params || typeof params !== "object" || Array.isArray(params)) return {};
    const copy = { ...params };
    for (const key in copy) {
        if (key.startsWith("__operit_")) delete copy[key];
    }
    return copy;
}

async function qbCall(action, params) {
    return Tools.System.questionBank.request(action, cleanOptions(params));
}

exports.help = async () => ({
    schema_version: 1,
    data_model: {
        question_id: "规范题 ID（去重、搜题与语义向量索引单位）",
        collection_id: "单个题集/源文件 ID",
        occurrence_id: "某道题在具体题集中的原题位置 ID（收藏、错题、笔记与单题勘误以此为准）",
    },
    workflow: [
        "1. 了解现状：先调用 get_stats、index_status 或 browse_library 获取题库规模、索引状态与今日学习进度。",
        "2. 精准搜题讲题：使用 search_questions（支持 keyword / semantic / hybrid，全模式支持 exam/subject/question_types 过滤，并自动执行测试保密边界）；查完整题干/笔记用 get_question；查多来源答案冲突用 get_question_versions。",
        "3. 互动抽背闭环：用 sample_questions(include_solution=false) 给用户出题；用户答错后调用 study_items(operation='add_wrong') 自动记错题，调用 study_items(operation='save_note') 记录口诀笔记。",
        "4. 试卷复盘与归档：用 practice_history + get_practice_session(filter='wrong') 逐题复盘用户试卷错题；用 manage_practice_sessions(operation='archive_all') 一键归档练习记录。",
        "5. 建库整理与索引加速：用 create_collection + add_questions 建库，用 manage_folders_and_banks 整理目录/合并题集，用 import_file 导入标准 SQLite（catalog.sqlite3）/XLSX/DOCX/JSON/CSV/ZIP，用 build_vector_index 触发或测试后台并发语义索引。",
        "6. 薄弱点与智能组卷：先用 get_weak_points 诊断薄弱学科与高频错点，再用 create_mock_exam 按题型配额或错题优先一键组卷，并用 update_study_goals 调整每日目标。",
    ],
});

exports.get_stats = async () => qbCall("get_stats", {});
exports.browse_library = async (params) => qbCall("browse_library", params);
exports.list_collections = async (params) => qbCall("list_collections", params);
exports.get_collection_outline = async (params) => qbCall("get_collection_outline", params);
exports.search_questions = async (params) => qbCall("search_questions", params);
exports.get_question = async (params) => qbCall("get_question", params);
exports.sample_questions = async (params) => qbCall("sample_questions", params);
exports.create_collection = async (params) => qbCall("create_collection", params);
exports.add_questions = async (params) => qbCall("add_questions", params);
exports.update_question = async (params) => qbCall("update_question", params);
exports.delete_question = async (params) => qbCall("delete_question", params);
exports.delete_collection = async (params) => qbCall("delete_collection", params);
exports.import_file = async (params) => qbCall("import_file", params);
exports.study_items = async (params) => qbCall("study_items", params);
exports.practice_history = async (params) => qbCall("practice_history", params);
exports.get_practice_session = async (params) => qbCall("get_practice_session", params);
exports.manage_practice_sessions = async (params) => qbCall("manage_practice_sessions", params);
exports.export_data = async (params) => qbCall("export_data", params);
exports.create_mock_exam = async (params) => qbCall("create_mock_exam", params);
exports.get_weak_points = async (params) => qbCall("get_weak_points", params);
exports.get_question_versions = async (params) => qbCall("get_question_versions", params);
exports.index_status = async (params) => qbCall("index_status", params);
exports.rebuild_search_index = async (params) => qbCall("rebuild_search_index", params);
exports.build_vector_index = async (params) => qbCall("build_vector_index", params);
exports.move_or_rename_collection = async (params) => qbCall("move_or_rename_collection", params);
exports.manage_folders_and_banks = async (params) => qbCall("manage_folders_and_banks", params);
exports.update_study_goals = async (params) => qbCall("update_study_goals", params);
exports.main = exports.help;
