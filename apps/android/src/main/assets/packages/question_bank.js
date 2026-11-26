"use strict";
/* METADATA
{
    "name": "question_bank",
    "display_name": {
        "zh": "题库助手",
        "en": "Kiyori Question Bank"
    },
    "description": {
        "zh": "调用 Kiyori 内置「题库」工具：浏览医学与通用多学科题库目录、关键词/语义/混合搜题、随机抽题测验、导入本地题库文件（catalog.sqlite3/XLSX/DOCX/JSON/CSV/ZIP）、自建题集与批量写入/修改题目、管理错题本/收藏夹/笔记、分析刷题记录并导出数据。",
        "en": "Interact with Kiyori's built-in Question Bank: browse medical and general subject libraries, run keyword/semantic/hybrid search, sample quiz questions, import local files (catalog.sqlite3/XLSX/DOCX/JSON/CSV/ZIP), create collections and author questions, manage wrong book/favorites/notes, analyze practice history, and export data."
    },
    "enabledByDefault": true,
    "category": "Productivity",
    "tools": [
        {
            "name": "help",
            "description": {
                "zh": "阅读题库工作流、数据模型（question_id / occurrence_id / collection_id）与常用调用示例。",
                "en": "Read the workflow, data model (question_id / occurrence_id / collection_id), and examples."
            },
            "parameters": []
        },
        {
            "name": "get_stats",
            "description": {
                "zh": "读取当前本地题库规模（规范题数、原题数、题集数、题型/考试分布、向量索引状态）以及用户今日学习统计、目标进度与连续打卡天数。",
                "en": "Read local catalog statistics, vector index status, and the user's today study progress and streak."
            },
            "parameters": []
        },
        {
            "name": "browse_library",
            "description": {
                "zh": "按学习顺序浏览题库目录树（完整兼容 306/699/执业医师/主治/三基医学排序及通用多学科目录）。",
                "en": "Browse the question bank directory hierarchy in curated learning order."
            },
            "parameters": [
                {
                    "name": "parent_path",
                    "description": { "zh": "父目录路径，留空查看根目录（如 '考研/专硕考研（306临床医学综合能力）'）", "en": "Parent folder path; leave empty for root." },
                    "type": "string",
                    "required": false
                }
            ]
        },
        {
            "name": "list_collections",
            "description": {
                "zh": "按关键词、考试或学科筛选并分页列出题集及其答题进度。",
                "en": "List and filter question collections with progress counts."
            },
            "parameters": [
                { "name": "keyword", "description": { "zh": "标题或路径关键词", "en": "Keyword in title or path" }, "type": "string", "required": false },
                { "name": "exam", "description": { "zh": "考试或顶层分类筛选", "en": "Top-level exam or category filter" }, "type": "string", "required": false },
                { "name": "subject", "description": { "zh": "学科筛选（如 生理学、数据结构）", "en": "Subject filter" }, "type": "string", "required": false },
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
                "zh": "按关键词（FTS4）、语义或混合模式全库搜题，支持限定搜索范围、精确题型组合、考试与学科。",
                "en": "Search questions across the catalog using keyword, semantic, or hybrid mode with field and type filters."
            },
            "parameters": [
                { "name": "query", "description": { "zh": "搜索关键词、原题编号或语义描述", "en": "Search query" }, "type": "string", "required": true },
                { "name": "mode", "description": { "zh": "keyword（默认）/ semantic / hybrid", "en": "keyword (default), semantic, or hybrid" }, "type": "string", "required": false },
                { "name": "search_fields", "description": { "zh": "搜索范围数组：stem / answer / point / explanation", "en": "Array of stem/answer/point/explanation" }, "type": "array", "required": false },
                { "name": "question_types", "description": { "zh": "题型筛选数组，如 ['A1型题','X型题','单选题']", "en": "Array of question type labels" }, "type": "array", "required": false },
                { "name": "exam", "description": { "zh": "考试分类过滤", "en": "Exam filter" }, "type": "string", "required": false },
                { "name": "subject", "description": { "zh": "学科过滤", "en": "Subject filter" }, "type": "string", "required": false },
                { "name": "limit", "description": { "zh": "1..50，默认 15", "en": "Result limit 1..50" }, "type": "number", "required": false },
                { "name": "include_solution", "description": { "zh": "是否包含答案、考点与解析（默认 true；给用户出题测验时可设为 false）", "en": "Include answer/point/explanation (default true)" }, "type": "boolean", "required": false }
            ]
        },
        {
            "name": "get_question",
            "description": {
                "zh": "按 occurrence_id 或 question_id 获取完整题目详情（含 A3/A4 共用题干、选项、答案、考点、解析、私有笔记与全部来源）。",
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
                "zh": "按题集、考试、学科、题型或从错题本/收藏夹随机抽取若干道题目（适合在对话中对用户进行互动抽背与模拟测验）。",
                "en": "Randomly sample questions by collection, exam, subject, type, or from wrong/favorite lists."
            },
            "parameters": [
                { "name": "count", "description": { "zh": "抽题数量 1..50，默认 5", "en": "Number of questions 1..50" }, "type": "number", "required": false },
                { "name": "collection_id", "description": { "zh": "限定题集 ID", "en": "Collection ID filter" }, "type": "string", "required": false },
                { "name": "exam", "description": { "zh": "限定考试/分类", "en": "Exam filter" }, "type": "string", "required": false },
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
                { "name": "exam", "description": { "zh": "顶层分类/考试名（如 '考研'、'计算机'、'自建题库'）", "en": "Top-level category or exam" }, "type": "string", "required": false },
                { "name": "collection_kind", "description": { "zh": "二级组织类型（如 '考点顺序'、'章节练习'）", "en": "Collection kind" }, "type": "string", "required": false },
                { "name": "subject", "description": { "zh": "学科名称（如 '生理学'、'操作系统'）", "en": "Subject" }, "type": "string", "required": false },
                { "name": "relative_path", "description": { "zh": "可选完整自定义相对路径", "en": "Optional custom relative path" }, "type": "string", "required": false },
                { "name": "year", "description": { "zh": "可选年份（如 2026）", "en": "Optional year" }, "type": "number", "required": false }
            ]
        },
        {
            "name": "add_questions",
            "description": {
                "zh": "向指定题集批量写入 1..100 道结构化题目，自动去重、标准化 A–J 选项、识别 A3/A4 病例共享题干并更新 FTS4 检索索引。",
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
                "zh": "修改指定 occurrence_id 题目的题干、选项、答案、考点或解析并同步更新索引。",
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
                "zh": "将本机文件导入题库，支持 medical-web-server 的 catalog.sqlite3、.xlsx、.docx、.json、.jsonl、.csv 及多级目录 .zip 压缩包。",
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
                "zh": "读取或维护用户的收藏夹、错题本与私有题目笔记。",
                "en": "Read or manage the user's favorites, wrong book, and private question notes."
            },
            "parameters": [
                {
                    "name": "operation",
                    "description": {
                        "zh": "list_favorites / list_wrong / toggle_favorite / remove_wrong / list_notes / save_note",
                        "en": "Operation name"
                    },
                    "type": "string",
                    "required": true
                },
                { "name": "occurrence_id", "description": { "zh": "toggle_favorite / remove_wrong / save_note 时必填", "en": "Occurrence ID" }, "type": "number", "required": false },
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
                "zh": "智能组卷：按多题集、考试分类、学科、抽题范围（全部/仅未做/优先错题/仅收藏）与题型配额一键生成专属模拟考卷并创建练习会话（测试模式严格保密答案）。",
                "en": "Assemble a custom mock exam session across collections/exams/subjects with scope (all/unanswered/wrong_first/favorite) and per-type quotas."
            },
            "parameters": [
                { "name": "title", "description": { "zh": "模拟卷标题", "en": "Mock exam title" }, "type": "string", "required": false },
                { "name": "collection_ids", "description": { "zh": "限定题集 ID 数组（可选）", "en": "Optional array of collection IDs" }, "type": "array", "required": false },
                { "name": "exam", "description": { "zh": "按考试/顶层分类筛选（可选）", "en": "Optional exam/category filter" }, "type": "string", "required": false },
                { "name": "subject", "description": { "zh": "按学科筛选（可选）", "en": "Optional subject filter" }, "type": "string", "required": false },
                { "name": "scope", "description": { "zh": "抽题范围：all（默认）/ unanswered / wrong_first / favorite", "en": "all, unanswered, wrong_first, or favorite" }, "type": "string", "required": false },
                { "name": "total_count", "description": { "zh": "未传 type_quotas 时的总题量 1..200，默认 20", "en": "Total count when type_quotas is omitted (1..200)" }, "type": "number", "required": false },
                { "name": "type_quotas", "description": { "zh": "按题型配额对象，如 {'A1型题': 30, 'A2型题': 20, 'X型题': 10}", "en": "Optional per-type quota object, e.g. {'A1型题': 30}" }, "type": "object", "required": false },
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
                "zh": "查询某道规范题在不同来源文件中的全部内容版本与答案冲突详情（如该题正处于进行中的测试会话，将遵守答案保密边界）。",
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
                "en": "Check full-text search index (native FTS5 or background FTS4) and semantic vector index status."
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
            "name": "move_or_rename_collection",
            "description": {
                "zh": "重命名或移动题集目录路径（同步更新错题、收藏与历史记录路径引用）。",
                "en": "Rename or move a collection across exam/kind/subject folders."
            },
            "parameters": [
                { "name": "collection_id", "description": { "zh": "题集 ID", "en": "Collection ID" }, "type": "string", "required": true },
                { "name": "title", "description": { "zh": "新题集名称（可选）", "en": "New collection title" }, "type": "string", "required": false },
                { "name": "exam", "description": { "zh": "新顶层分类/考试（可选）", "en": "New exam/category" }, "type": "string", "required": false },
                { "name": "collection_kind", "description": { "zh": "新二级组织类型（可选）", "en": "New collection kind" }, "type": "string", "required": false },
                { "name": "subject", "description": { "zh": "新学科名（可选）", "en": "New subject" }, "type": "string", "required": false }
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
        question_id: "规范题 ID（去重、搜题与向量索引单位）",
        collection_id: "单个题集/源文件 ID",
        occurrence_id: "某道题在具体题集中的原题位置 ID（收藏、错题、笔记与单题更新以此为准）",
    },
    workflow: [
        "1. 先调用 get_stats、index_status 或 browse_library 了解当前本地题库规模、索引状态与今日学习进度。",
        "2. 搜题查解析使用 search_questions（支持 keyword/semantic/hybrid 及题型、字段过滤），详情用 get_question，多来源答案冲突用 get_question_versions。",
        "3. 帮用户建库或整理目录时，用 create_collection + add_questions 或 move_or_rename_collection，改动会立即同步到「工具箱 → 题库」。",
        "4. 导入外部文件（含 medical-web-server 的 catalog.sqlite3、XLSX、DOCX、JSON/JSONL、CSV、ZIP）直接调用 import_file；大题库原子替换秒级完成，索引后台续建。",
        "5. 薄弱点分析与智能组卷：用 get_weak_points 分析薄弱学科/题型/高频错题考点，再用 create_mock_exam 按题型配额或错题优先一键组卷开考。",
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
exports.export_data = async (params) => qbCall("export_data", params);
exports.create_mock_exam = async (params) => qbCall("create_mock_exam", params);
exports.get_weak_points = async (params) => qbCall("get_weak_points", params);
exports.get_question_versions = async (params) => qbCall("get_question_versions", params);
exports.index_status = async (params) => qbCall("index_status", params);
exports.rebuild_search_index = async (params) => qbCall("rebuild_search_index", params);
exports.move_or_rename_collection = async (params) => qbCall("move_or_rename_collection", params);
exports.main = exports.help;
