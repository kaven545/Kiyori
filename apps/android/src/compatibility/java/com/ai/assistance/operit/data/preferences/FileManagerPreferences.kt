package com.ai.assistance.operit.data.preferences

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

@Serializable
data class FileManagerHiddenEntry(val path: String, val environment: String? = null) {
    fun contains(candidatePath: String, candidateEnvironment: String?): Boolean =
        normalizeEnvironment(environment) == normalizeEnvironment(candidateEnvironment) &&
            (candidatePath == path || candidatePath.startsWith("$path/"))

    private fun normalizeEnvironment(value: String?): String? = value?.takeUnless { it.isBlank() || it == "android" }
}

enum class FileManagerSortMode { NAME, SIZE, MODIFIED, FORMAT }

@Serializable
data class FileManagerSettings(
    val showHiddenFiles: Boolean = true,
    val sortMode: FileManagerSortMode = FileManagerSortMode.NAME,
    val sortDescending: Boolean = false,
    val itemSize: Float = 1f,
    val showManuallyHiddenFiles: Boolean = false,
    val manuallyHiddenFiles: Set<FileManagerHiddenEntry> = emptySet(),
    val leftStartPath: String = "",
    val rightStartPath: String = "",
    val filenameLines: Int = 4,
    val showSeconds: Boolean = true,
    val showDirectorySizes: Boolean = true,
    val refreshIntervalSeconds: Int = 3,
    val showBookmarks: Boolean = true,
    val showWorkspaces: Boolean = true,
    val newBookmarksOnTop: Boolean = false,
    val drawerOrder: List<String> = emptyList(),
    val drawerHidden: Set<String> = emptySet(),
    val drawerRemoved: Set<String> = emptySet(),
    val drawerNames: Map<String, String> = emptyMap(),
    val defaultWorkspacePath: String = "",
    val linuxWorkspacePath: String = "/workspace",
    /** 仅供旧首页 WORKSPACE 布局迁移；新首页分别展示两个工作区。 */
    val homeWorkspaceEnvironment: String = "android",
    val homeLayouts: Map<String, FileManagerHomeLayout> = emptyMap(),
    val homeColors: Map<String, String> = emptyMap(),
    val homeShortcuts: List<FileManagerHomeShortcut> = emptyList(),
    val folderSorts: List<FileManagerFolderSort> = emptyList(),
    val categoryViews: Map<String, FileManagerCategoryView> = emptyMap(),
    val imageGrid: Boolean = true,
    val imageFolders: Boolean = false,
    val imageSort: FileManagerSortMode = FileManagerSortMode.MODIFIED,
    val imageDescending: Boolean = true,
    val openDefaults: Map<String, String> = emptyMap(),
    val imageMinBytes: Long = 30L * 1024,
    val documentMinBytes: Long = 30L * 1024,
    /** Android .nomedia 媒体独立于点文件；默认保留升级前的可见范围。 */
    val showSystemHiddenFiles: Boolean = true,
)

/** 只重置浏览偏好；通过 copy 保留入口身份、别名及今后增加的非浏览字段。 */
internal fun FileManagerSettings.resetBrowsing(): FileManagerSettings {
    val defaults = FileManagerSettings()
    return copy(
        leftStartPath = defaults.leftStartPath, rightStartPath = defaults.rightStartPath,
        itemSize = defaults.itemSize, filenameLines = defaults.filenameLines,
        showSeconds = defaults.showSeconds, showDirectorySizes = defaults.showDirectorySizes,
        showHiddenFiles = defaults.showHiddenFiles, showManuallyHiddenFiles = defaults.showManuallyHiddenFiles,
        imageMinBytes = defaults.imageMinBytes, documentMinBytes = defaults.documentMinBytes,
        showSystemHiddenFiles = defaults.showSystemHiddenFiles,
        sortMode = defaults.sortMode, sortDescending = defaults.sortDescending,
        folderSorts = defaults.folderSorts,
        refreshIntervalSeconds = defaults.refreshIntervalSeconds,
        categoryViews = defaults.categoryViews,
        imageGrid = defaults.imageGrid, imageFolders = defaults.imageFolders,
        imageSort = defaults.imageSort, imageDescending = defaults.imageDescending,
    )
}

internal fun FileManagerSettings.resetDrawerLayout(): FileManagerSettings = copy(
    drawerOrder = emptyList(), drawerHidden = emptySet(), drawerRemoved = emptySet(),
    showBookmarks = true, showWorkspaces = true,
)

/** 设置页与双栏共用显示偏好及手动隐藏路径；不保存浏览位置、选择或权限身份。 */
class FileManagerPreferences internal constructor(private val preferences: SharedPreferences) {
    private val json = Json { ignoreUnknownKeys = true }
    private val mutableState = MutableStateFlow(read())
    val state: StateFlow<FileManagerSettings> = mutableState.asStateFlow()
    val current: FileManagerSettings get() = state.value

    @Synchronized
    fun update(transform: (FileManagerSettings) -> FileManagerSettings) {
        val updated = transform(current)
        require(updated.itemSize.isFinite() && updated.itemSize in 0.5f..1.3f)
        require(updated.imageMinBytes >= 0 && updated.documentMinBytes >= 0)
        require(updated.filenameLines in 1..6)
        require(updated.refreshIntervalSeconds in listOf(0, 3, 10, 30))
        require(updated.homeWorkspaceEnvironment in setOf("android", "linux"))
        require(validFileManagerStartPath(updated.linuxWorkspacePath))
        listOf(updated.leftStartPath, updated.rightStartPath, updated.defaultWorkspacePath).forEach {
            require(it.isEmpty() || validFileManagerStartPath(it)) { "请输入绝对目录路径，不使用 . 或 .." }
        }
        if (updated == current) return
        preferences.edit {
            putBoolean("show_hidden", updated.showHiddenFiles)
            putString("sort_mode", updated.sortMode.name)
            putBoolean("sort_descending", updated.sortDescending)
            putFloat("item_size", updated.itemSize)
            putBoolean("show_manual_hidden", updated.showManuallyHiddenFiles)
            putString("manual_hidden_entries", Json.encodeToString(updated.manuallyHiddenFiles))
            putString("settings_v2", Json.encodeToString(updated))
        }
        mutableState.value = updated
    }

    private fun read(): FileManagerSettings {
        preferences.getString("settings_v2", null)?.let { stored ->
            try {
                // 旧开关只在新键缺失时迁移，随后仍写回同一 owner；独立设置不能互相覆盖。
                val fields = json.parseToJsonElement(stored).jsonObject
                val legacyMinimum = if (fields["filterSmallFiles"]?.jsonPrimitive?.booleanOrNull != false) 30L * 1024 else 0L
                val migrated = JsonObject(fields + buildMap {
                    if ("imageMinBytes" !in fields) put("imageMinBytes", JsonPrimitive(legacyMinimum))
                    if ("documentMinBytes" !in fields) put("documentMinBytes", JsonPrimitive(legacyMinimum))
                })
                return json.decodeFromString<FileManagerSettings>(migrated.toString())
            }
            catch (failure: IllegalArgumentException) {
                com.kiyori.platform.util.AppLogger.e("FileManagerPreferences", "无法读取文件管理设置", failure)
            }
        }
        return FileManagerSettings(
        showHiddenFiles = preferences.getBoolean("show_hidden", true),
        sortMode = FileManagerSortMode.entries.firstOrNull {
            it.name == preferences.getString("sort_mode", FileManagerSortMode.NAME.name)
        } ?: FileManagerSortMode.NAME,
        sortDescending = preferences.getBoolean("sort_descending", false),
        itemSize = preferences.getFloat("item_size", 1f).let { if (it.isFinite()) it.coerceIn(0.5f, 1.3f) else 1f },
        showManuallyHiddenFiles = preferences.getBoolean("show_manual_hidden", false),
        manuallyHiddenFiles = readHiddenEntries(),
        )
    }

    private fun readHiddenEntries(): Set<FileManagerHiddenEntry> = try {
        Json.decodeFromString<Set<FileManagerHiddenEntry>>(preferences.getString("manual_hidden_entries", "[]") ?: "[]")
    } catch (failure: IllegalArgumentException) {
        com.kiyori.platform.util.AppLogger.e("FileManagerPreferences", "无法解析手动隐藏显示偏好", failure)
        emptySet()
    }

    companion object {
        @Volatile private var instance: FileManagerPreferences? = null
        fun getInstance(context: Context): FileManagerPreferences = instance ?: synchronized(this) {
            instance ?: FileManagerPreferences(
                context.applicationContext.getSharedPreferences("kiyori_file_manager", Context.MODE_PRIVATE),
            ).also { instance = it }
        }
    }
}

fun validFileManagerStartPath(path: String): Boolean = path.startsWith('/') &&
    path.none { it.isISOControl() } && path.split('/').none { it == "." || it == ".." }

/** 保持旧记录的确定身份；编辑后显式保存，桌面快捷方式与排序继续指向同一入口。 */
internal fun fileBookmarkIdentity(bookmark: ApiPreferences.FileBookmark, workspace: Boolean): String =
    bookmark.entryId ?: "${if (workspace) "工作区" else "书签"}:${bookmark.environment.orEmpty()}:${bookmark.path}"

@Serializable
data class FileManagerCategoryView(
    val grid: Boolean = false,
    val folders: Boolean = false,
    val sort: FileManagerSortMode = FileManagerSortMode.MODIFIED,
    val descending: Boolean = true,
)

/** 图片保留原持久键；其他分类的偏好只写入同一份设置，互不覆盖。 */
fun FileManagerSettings.categoryView(category: com.kiyori.capability.files.FileManagerCategory): FileManagerCategoryView =
    if (category == com.kiyori.capability.files.FileManagerCategory.IMAGE)
        FileManagerCategoryView(imageGrid, imageFolders, imageSort, imageDescending)
    else categoryViews[category.name] ?: FileManagerCategoryView(grid = category.gridByDefault)

fun FileManagerSettings.withCategoryView(category: com.kiyori.capability.files.FileManagerCategory,
    view: FileManagerCategoryView): FileManagerSettings =
    if (category == com.kiyori.capability.files.FileManagerCategory.IMAGE)
        copy(imageGrid = view.grid, imageFolders = view.folders, imageSort = view.sort, imageDescending = view.descending)
    else copy(categoryViews = categoryViews + (category.name to view))
