package com.kiyori.feature.toolbox.screens.questionbank

import androidx.compose.runtime.Immutable

enum class PracticeMode(val wire: String, val label: String, val description: String) {
    PRACTICE("practice", "练习模式", "逐题提交即时看解析，或暂存草稿整卷交卷"),
    SPEED("speed", "快刷模式", "选对即刻自动下一题，选错停留展开解析"),
    TEST("test", "测试模式", "作答自动推进，显式交卷前保密答案与成绩"),
    MEMORIZE("memorize", "背题模式", "直接展示完整答案、考点与解析，高效记忆");

    companion object {
        fun fromWire(value: String?): PracticeMode =
            entries.firstOrNull { it.wire.equals(value?.trim(), ignoreCase = true) } ?: PRACTICE
    }
}

enum class PracticeOrderMode(val wire: String, val label: String) {
    SEQUENTIAL("sequential", "题号正序"),
    POSITION_DESC("position_desc", "题号倒序"),
    TYPE("type", "题型标准顺序"),
    TYPE_DESC("type_desc", "题型逆标准顺序"),
    YEAR_DESC("year_desc", "年份新到旧"),
    YEAR_ASC("year_asc", "年份旧到新"),
    RANDOM("random", "随机顺序");

    companion object {
        fun fromWire(value: String?): PracticeOrderMode =
            entries.firstOrNull { it.wire.equals(value?.trim(), ignoreCase = true) } ?: SEQUENTIAL
    }
}

enum class SearchMode(val wire: String, val label: String) {
    KEYWORD("keyword", "关键词"),
    SEMANTIC("semantic", "语义"),
    HYBRID("hybrid", "混合");

    companion object {
        fun fromWire(value: String?): SearchMode =
            entries.firstOrNull { it.wire.equals(value?.trim(), ignoreCase = true) } ?: KEYWORD
    }
}

enum class SearchField(val wire: String, val label: String) {
    STEM("stem", "题干"),
    ANSWER("answer", "答案"),
    POINT("point", "考点还原"),
    EXPLANATION("explanation", "标准解析");

    companion object {
        val ALL: Set<SearchField> = entries.toSet()

        fun fromWire(value: String?): SearchField? =
            entries.firstOrNull { it.wire.equals(value?.trim(), ignoreCase = true) }
    }
}

enum class LibraryBrowseStyle { DIRECTORY, CATEGORY }

enum class QuestionBankTab(val label: String) {
    LIBRARY("题库"),
    SEARCH("搜题"),
    AI("AI 助手"),
    SETTINGS("设置"),
}

enum class StudySubPage {
    NONE,
    WRONG,
    FAVORITES,
    NOTES,
    HISTORY,
    BUILDER,
    IMPORT,
    MOCK_EXAM,
}

@Immutable
data class SearchIndexStatus(
    val engine: String = "empty", // empty | fts5_native | fts4_ready | fts4_building | fts4_paused | fts4_pending
    val indexedCount: Int = 0,
    val totalQuestions: Int = 0,
    val building: Boolean = false,
    val paused: Boolean = false,
    val lastError: String? = null,
) {
    val isReady: Boolean get() = engine == "fts5_native" || engine == "fts4_ready"
    val progressFraction: Float
        get() = if (totalQuestions > 0) (indexedCount.toFloat() / totalQuestions.toFloat()).coerceIn(0f, 1f) else 0f
}

@Immutable
data class ImportRunSummary(
    val runId: String,
    val sourceName: String,
    val startedAt: String,
    val collectionCount: Int,
    val questionCount: Int,
)

@Immutable
data class QuestionBankStorageStats(
    val catalogBytes: Long = 0L,
    val stateBytes: Long = 0L,
    val vectorBytes: Long = 0L,
) {
    val totalBytes: Long get() = catalogBytes + stateBytes + vectorBytes
}

@Immutable
data class PracticeComfortSettings(
    val fontScaleLevel: Int = 1, // 0=小(0.9), 1=标准(1.0), 2=大(1.12), 3=特大(1.25)
    val swipeEnabled: Boolean = true,
    val speedAdvanceDelayMs: Long = 350L, // 0L | 350L | 800L
    val wrongAutoRemoveStreak: Int = 0, // 0=关闭, 1..5=连续答对N次自动移出错题本
) {
    val fontMultiplier: Float
        get() = when (fontScaleLevel) {
            0 -> 0.90f
            2 -> 1.12f
            3 -> 1.25f
            else -> 1.0f
        }
}

@Immutable
data class QuestionVersionRecord(
    val versionId: String,
    val questionId: String,
    val rawType: String,
    val sourceCode: String,
    val stem: String,
    val options: List<QuestionOption>,
    val answer: String,
    val normalizedAnswer: String,
    val point: String,
    val explanation: String,
    val qualityScore: Int,
    val isCanonical: Boolean,
    val sources: List<QuestionSourceRef> = emptyList(),
)

@Immutable
data class QuestionConflictDetail(
    val questionId: String,
    val canonicalVersionId: String,
    val versions: List<QuestionVersionRecord>,
    val conflictCount: Int,
    val hasAnswerConflict: Boolean,
)

@Immutable
data class WeakStatEntry(
    val name: String,
    val wrongCount: Int,
    val totalAttempts: Int,
    val accuracyPercent: Int,
)

@Immutable
data class WeakPointSummary(
    val totalWrongItems: Int,
    val totalAnsweredQuestions: Int,
    val overallAccuracyPercent: Int,
    val bySubject: List<WeakStatEntry>,
    val byType: List<WeakStatEntry>,
    val topWrongPoints: List<WeakStatEntry>,
)

@Immutable
data class MockExamConfig(
    val title: String = "智能模拟考卷",
    val collectionIds: List<String> = emptyList(),
    val examFilter: String = "",
    val subjectFilter: String = "",
    val scope: String = "all", // all | unanswered | wrong_first | favorite
    val totalCount: Int = 30,
    val typeQuotas: Map<String, Int> = emptyMap(),
    val mode: PracticeMode = PracticeMode.TEST,
)

@Immutable
data class QuestionOption(
    val position: Int,
    val label: String,
    val text: String,
)

@Immutable
data class QuestionGroupInfo(
    val groupId: String,
    val position: Int,
    val sharedStem: String,
    val subStem: String,
)

@Immutable
data class QuestionSourceRef(
    val collectionId: String,
    val relativePath: String,
    val displayPath: String,
    val exam: String,
    val collectionKind: String,
    val subject: String,
    val title: String,
    val year: Int?,
    val sheetName: String = "",
    val rowNumber: Int = 0,
    val collectionPosition: Int = 0,
    val occurrenceId: Long = 0L,
)

@Immutable
data class QuestionItem(
    val questionId: String,
    val occurrenceId: Long,
    val versionId: String,
    val canonicalType: String,
    val rawType: String,
    val typeLabel: String,
    val typeOrder: Int,
    val questionYear: Int?,
    val sourceCode: String,
    val stem: String,
    val options: List<QuestionOption>,
    val answer: String?,
    val normalizedAnswer: String?,
    val point: String?,
    val explanation: String?,
    val imageIds: List<String> = emptyList(),
    val groups: List<QuestionGroupInfo> = emptyList(),
    val sources: List<QuestionSourceRef> = emptyList(),
    val sourceCount: Int = 1,
    val versionCount: Int = 1,
    val hasConflict: Boolean = false,
    val collectionId: String = "",
    val collectionPosition: Int = 0,
    val matchScore: Double = 1.0,
    val matchKind: String = "",
)

@Immutable
data class RawQuestionInput(
    val rawType: String = "",
    val stem: String,
    val options: List<String> = emptyList(),
    val answer: String = "",
    val point: String = "",
    val explanation: String = "",
    val sourceCode: String = "",
    val imageIds: List<String> = emptyList(),
    val sheetName: String = "题目",
    val rowNumber: Int = 1,
    val position: Int = 1,
)

data class NormalizedQuestionData(
    val questionId: String,
    val fingerprint: String,
    val versionId: String,
    val canonicalType: String,
    val rawType: String,
    val sourceCode: String,
    val stem: String,
    val displayStem: String,
    val normalizedStem: String,
    val options: List<String>,
    val normalizedOptions: List<String>,
    val answer: String,
    val normalizedAnswer: String,
    val point: String,
    val explanation: String,
    val qualityScore: Int,
    val imageIds: List<String> = emptyList(),
)

data class QuestionGroupMembership(
    val groupId: String,
    val questionId: String,
    val sharedStem: String,
    val normalizedSharedStem: String,
    val subStem: String,
    val normalizedSubStem: String,
    val position: Int,
)

@Immutable
data class LibraryEntry(
    val name: String,
    val path: String,
    val isFolder: Boolean,
    val collectionId: String = "",
    val questionCount: Int = 0,
    val answeredCount: Int = 0,
    val wrongCount: Int = 0,
    val collectionCount: Int = 0,
    val extension: String = "",
    val rawRelativePath: String = "",
    val year: Int? = null,
)

@Immutable
data class LibraryTreeNode(
    val name: String,
    val path: String,
    val isFolder: Boolean,
    val collectionId: String = "",
    val questionCount: Int = 0,
    val collectionCount: Int = 0,
    val children: List<LibraryTreeNode> = emptyList(),
)

@Immutable
data class CollectionSummary(
    val collectionId: String,
    val relativePath: String,
    val displayPath: String,
    val title: String,
    val exam: String,
    val collectionKind: String,
    val subject: String,
    val extension: String,
    val year: Int?,
    val questionCount: Int,
    val answeredCount: Int = 0,
    val correctCount: Int = 0,
    val wrongCount: Int = 0,
)

@Immutable
data class OutlineQuestionSlot(
    val occurrenceId: Long,
    val questionId: String,
    val collectionPosition: Int,
    val typeLabel: String,
    val canonicalType: String,
    val typeOrder: Int,
    val questionYear: Int?,
    val sourceCode: String,
    val attempts: Int,
    val lastResult: Int?, // null=unanswered, 1=correct, 0=wrong, -1=ungraded
    val isFavorite: Boolean = false,
    val isWrong: Boolean = false,
)

@Immutable
data class CollectionOutline(
    val collection: CollectionSummary,
    val items: List<OutlineQuestionSlot>,
    val answeredCount: Int,
    val correctCount: Int,
    val wrongCount: Int,
    val unansweredCount: Int,
    val activeSessionId: String? = null,
    val activeSessionMode: PracticeMode? = null,
    val savedKind: String = "",
)

@Immutable
data class PracticeSessionItem(
    val position: Int, // 1-based frozen session position
    val question: QuestionItem,
    val submittedAnswer: String? = null,
    val normalizedSubmittedAnswer: String? = null,
    val isCorrect: Int? = null, // 1=correct, 0=wrong, null=ungraded/unanswered/hidden
    val answeredAt: String? = null,
    val elapsedMs: Long? = null,
    val isFavorite: Boolean = false,
    val isWrong: Boolean = false,
    val note: String = "",
)

@Immutable
data class PracticeSessionState(
    val sessionId: String,
    val collectionId: String,
    val title: String,
    val displayPath: String,
    val mode: PracticeMode,
    val orderMode: PracticeOrderMode,
    val status: String, // active | complete
    val savedKind: String, // "" | "favorite" | "wrong"
    val totalQuestions: Int,
    val answeredCount: Int,
    val correctCount: Int?, // null while test mode active
    val wrongCount: Int?, // null while test mode active
    val ungradedCount: Int?,
    val createdAt: String,
    val completedAt: String?,
    val durationMs: Long,
    val archivedAt: String?,
    val lastPosition: Int,
    val items: List<PracticeSessionItem>,
)

@Immutable
data class PracticeSessionSummary(
    val sessionId: String,
    val collectionId: String,
    val title: String,
    val displayPath: String,
    val mode: PracticeMode,
    val orderMode: PracticeOrderMode,
    val status: String,
    val savedKind: String,
    val totalQuestions: Int,
    val answeredCount: Int,
    val correctCount: Int?,
    val wrongCount: Int?,
    val createdAt: String,
    val completedAt: String?,
    val durationMs: Long,
    val archivedAt: String?,
    val lastPosition: Int,
    val lastQuestionNumber: Int?,
)

@Immutable
data class DailyTrendPoint(
    val date: String,
    val label: String,
    val answeredCount: Int,
    val correctCount: Int,
    val durationMinutes: Int,
)

@Immutable
data class StudyGoals(
    val dailyQuestionTarget: Int = 20,
    val dailyDurationTargetMinutes: Int = 30,
)

@Immutable
data class TodayStudySummary(
    val date: String,
    val todayAnswered: Int,
    val todayCorrect: Int,
    val todayDurationMinutes: Int,
    val streakDays: Int,
    val goals: StudyGoals,
    val favoriteCount: Int,
    val wrongCount: Int,
    val noteCount: Int,
    val activeSessionCount: Int,
    val totalSessionCount: Int,
    val trend7Days: List<DailyTrendPoint>,
    val updatedAt: String,
)

@Immutable
data class CatalogStats(
    val totalQuestions: Int = 0,
    val totalOccurrences: Int = 0,
    val totalVersions: Int = 0,
    val totalCollections: Int = 0,
    val totalGroups: Int = 0,
    val totalConflicts: Int = 0,
    val totalImages: Int = 0,
    val byQuestionType: Map<String, Int> = emptyMap(),
    val byExam: Map<String, Int> = emptyMap(),
)

@Immutable
data class StudyItemRecord(
    val kind: String, // favorite | wrong
    val itemKey: String,
    val occurrenceId: Long,
    val questionId: String,
    val collectionId: String,
    val relativePath: String,
    val displayPath: String,
    val wrongCount: Int,
    val updatedAt: String,
    val stemPreview: String = "",
    val typeLabel: String = "",
    val collectionPosition: Int = 0,
)

@Immutable
data class QuestionNoteRecord(
    val occurrenceId: Long,
    val questionId: String,
    val body: String,
    val updatedAt: String,
    val collectionId: String = "",
    val displayPath: String = "",
    val collectionPosition: Int = 0,
    val stemPreview: String = "",
    val typeLabel: String = "",
)

@Immutable
data class AiCitation(
    val questionId: String,
    val occurrenceId: Long,
    val collectionId: String,
    val typeLabel: String,
    val stemPreview: String,
    val displayPath: String,
)

@Immutable
data class AiConversationRecord(
    val conversationId: String,
    val title: String,
    val contextOccurrenceId: Long?,
    val contextCollectionId: String?,
    val updatedAt: String,
    val messageCount: Int = 0,
)

@Immutable
data class AiMessageRecord(
    val messageId: String,
    val conversationId: String,
    val role: String, // user | assistant
    val content: String,
    val citations: List<AiCitation> = emptyList(),
    val createdAt: String,
)

@Immutable
data class ImportPreviewRow(
    val location: String,
    val rawType: String,
    val stem: String,
    val options: List<String>,
    val answer: String,
    val point: String,
    val explanation: String,
    val sourceCode: String,
)

@Immutable
data class ImportPreviewReport(
    val fileName: String,
    val extension: String,
    val sizeBytes: Long,
    val detectedColumns: List<String>,
    val suggestedMapping: Map<String, String>,
    val totalRows: Int,
    val validRows: Int,
    val errorRows: Int,
    val errors: List<String>,
    val samples: List<ImportPreviewRow>,
    val isSqliteCatalog: Boolean = false,
    val isZipArchive: Boolean = false,
    val sqliteQuestionCount: Int = 0,
    val sqliteCollectionCount: Int = 0,
    val sqliteOccurrenceCount: Int = 0,
    val sqliteImageCount: Int = 0,
    val previewId: String = java.util.UUID.randomUUID().toString(),
)

@Immutable
data class ExternalSqliteInspectResult(
    val valid: Boolean,
    val questionCount: Int = 0,
    val collectionCount: Int = 0,
    val occurrenceCount: Int = 0,
    val imageCount: Int = 0,
    val conflictCount: Int = 0,
)

@Immutable
data class ImportCommitResult(
    val collectionsAdded: Int,
    val questionsAdded: Int,
    val occurrencesAdded: Int,
    val imagesAdded: Int,
    val conflictsRecorded: Int,
    val skippedRows: Int,
    val summary: String,
)

@Immutable
data class VectorIndexConfig(
    val baseUrl: String = "",
    val apiKeyMasked: String = "",
    val hasApiKey: Boolean = false,
    val model: String = "Qwen/Qwen3-Embedding-0.6B",
    val dimensions: Int = 1024,
    val batchSize: Int = 64,
    val concurrency: Int = 4,
)

@Immutable
data class VectorIndexStatus(
    val ready: Boolean = false,
    val indexedCount: Int = 0,
    val totalQuestions: Int = 0,
    val model: String = "",
    val dimensions: Int = 0,
    val building: Boolean = false,
    val paused: Boolean = false,
    val progressCount: Int = 0,
    val progressMessage: String = "",
    val lastError: String? = null,
)
