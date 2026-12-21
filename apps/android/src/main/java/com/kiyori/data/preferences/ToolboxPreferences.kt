package com.kiyori.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ai.assistance.operit.data.preferences.TOOLBOX_UNGROUPED
import com.ai.assistance.operit.data.preferences.ToolboxGroup
import com.ai.assistance.operit.data.preferences.ToolboxLayout
import com.ai.assistance.operit.data.preferences.normalizeToolboxGroupName
import com.ai.assistance.operit.data.preferences.toolboxGroupNameError
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.toolboxDataStore by preferencesDataStore(name = "kiyori_toolbox")

internal val defaultToolboxFavorites = listOf("kiyori.document_workbench", "kiyori.music")
internal val defaultAiDrawerShortcuts = listOf("toolbox.memory_library")

/** 名称为持久化协议，不能保存ordinal；旧数据没有此键时保留当前列表布局。 */
internal enum class ToolboxViewMode { LIST, CAPSULES, GRID }

internal data class ToolboxDisplayPreferences(
    val favorites: List<String> = defaultToolboxFavorites,
    val collapsed: Set<String> = emptySet(),
    val categoryOrders: Map<String, List<String>> = emptyMap(),
    val colors: Map<String, String> = emptyMap(),
    val layout: ToolboxLayout = ToolboxLayout(),
    val aiDrawerShortcuts: List<String> = defaultAiDrawerShortcuts,
    val viewMode: ToolboxViewMode = ToolboxViewMode.LIST,
    val hiddenToolIds: Set<String> = emptySet(),
)

/** 常用、分类顺序与折叠共用一个持久来源；新增键缺省为空，兼容原有设置。 */
internal class ToolboxPreferences(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.applicationContext.toolboxDataStore)
    private val favoritesKey = stringPreferencesKey("favorites")
    private val collapsedKey = stringSetPreferencesKey("collapsed")
    private val categoryOrdersKey = stringPreferencesKey("category_orders")
    private val colorsKey = stringPreferencesKey("tool_colors")
    private val layoutKey = stringPreferencesKey("layout_v1")
    private val aiDrawerShortcutsKey = stringPreferencesKey("ai_drawer_shortcuts_v1")
    private val imageGroupMigrationKey = booleanPreferencesKey("image_group_v1")
    private val viewModeKey = stringPreferencesKey("view_mode_v1")
    // 旧版按 enum.valueOf 严格读取 view_mode_v1，写入新值会阻断整个目录加载。
    // 网格使用附加标记，旧版仍可恢复最近选择的列表或胶囊。
    private val gridKey = booleanPreferencesKey("grid_view_v1")
    private val hiddenKey = stringSetPreferencesKey("hidden_tools_v1")
    private fun readLayout(values: Preferences): ToolboxLayout =
        values[layoutKey]?.let { Json.decodeFromString<ToolboxLayout>(it).validated() } ?: ToolboxLayout()
    private fun readDisplay(values: Preferences): ToolboxDisplayPreferences =
        ToolboxDisplayPreferences(
            favorites = values[favoritesKey]?.let { Json.decodeFromString<List<String>>(it).distinct() } ?: defaultToolboxFavorites,
            collapsed = values[collapsedKey].orEmpty(),
            hiddenToolIds = values[hiddenKey].orEmpty(),
            categoryOrders = values[categoryOrdersKey]?.let {
                Json.decodeFromString<Map<String, List<String>>>(it).mapValues { (_, ids) -> ids.distinct() }
            }.orEmpty(),
            colors = values[colorsKey]?.let { Json.decodeFromString<Map<String, String>>(it) }.orEmpty(),
            layout = readLayout(values),
            aiDrawerShortcuts = values[aiDrawerShortcutsKey]?.let {
                Json.decodeFromString<List<String>>(it).filter(String::isNotBlank).distinct()
            } ?: defaultAiDrawerShortcuts,
            viewMode = if (values[gridKey] == true) ToolboxViewMode.GRID
                else values[viewModeKey]?.let(ToolboxViewMode::valueOf) ?: ToolboxViewMode.LIST,
        )
    // 保存后重读确认时不再订阅一次带迁移的完整数据流，避免每次点击重复解码布局。
    internal suspend fun currentDisplay(): ToolboxDisplayPreferences =
        mergeToolboxEntryPreferences(readDisplay(store.data.first()))

    val data = store.data.onStart {
        val beforeMigration = store.data.first()
        val beforeDisplay = readDisplay(beforeMigration)
        if (beforeMigration[imageGroupMigrationKey] != true && migrateToolboxImageGroup(beforeDisplay) != beforeDisplay) store.edit { values ->
            if (values[imageGroupMigrationKey] != true) {
                val current = readDisplay(values)
                val migrated = migrateToolboxImageGroup(current)
                values[layoutKey] = Json.encodeToString(migrated.layout)
                values[categoryOrdersKey] = Json.encodeToString(migrated.categoryOrders)
                values[imageGroupMigrationKey] = true
            }
        }
        // 在首次发出偏好前原子迁移；纯函数幂等，导入旧备份后再次订阅也能正确合并。
        val initial = readDisplay(store.data.first())
        if (mergeToolboxEntryPreferences(initial) != initial) store.edit { values ->
            val current = readDisplay(values)
            val merged = mergeToolboxEntryPreferences(current)
            if (merged != current) {
                values[favoritesKey] = Json.encodeToString(merged.favorites)
                values[categoryOrdersKey] = Json.encodeToString(merged.categoryOrders)
                values[colorsKey] = Json.encodeToString(merged.colors)
                values[layoutKey] = Json.encodeToString(merged.layout)
                values[aiDrawerShortcutsKey] = Json.encodeToString(merged.aiDrawerShortcuts)
            }
        }
    }.map { values ->
        mergeToolboxEntryPreferences(readDisplay(values))
    }

    /** 隐藏只限定工作台投影，不清除常用、归属、配色和其他入口。 */
    suspend fun setToolsVisible(ids: Set<String>, visible: Boolean): ToolboxVisibilityChange {
        lateinit var change: ToolboxVisibilityChange
        store.edit { values ->
            val before = values[hiddenKey].orEmpty()
            val after = updatedHiddenTools(before, ids, visible)
            change = ToolboxVisibilityChange.between(before, after, visible)
            values[hiddenKey] = after
        }
        return change
    }

    suspend fun undoVisibility(change: ToolboxVisibilityChange) {
        store.edit { values ->
            values[hiddenKey] = change.undo(values[hiddenKey].orEmpty())
        }
    }

    suspend fun setViewMode(mode: ToolboxViewMode) {
        store.edit { values ->
            if (mode == ToolboxViewMode.GRID) values[gridKey] = true
            else {
                values.remove(gridKey)
                values[viewModeKey] = mode.name
            }
        }
    }

    /** 颜色以稳定名称保存，不能保存会随色板排序变化的 ordinal。null 表示恢复默认。 */
    suspend fun setToolColor(id: String, color: String?) {
        require(id.isNotBlank())
        require(color == null || color.isNotBlank())
        store.edit { values ->
            val colors = values[colorsKey]?.let { Json.decodeFromString<Map<String, String>>(it) }.orEmpty()
            values[colorsKey] = Json.encodeToString(if (color == null) colors - id else colors + (id to color))
        }
    }

    suspend fun clearToolColors() {
        store.edit { it.remove(colorsKey) }
    }

    /** 恢复工具箱默认分组、组内排序、折叠状态与列表视图；保留常用工具、自定义配色与 AI 抽屉快捷入口。 */
    suspend fun resetLayout() {
        store.edit { values ->
            values.remove(layoutKey)
            values.remove(categoryOrdersKey)
            values.remove(collapsedKey)
            values.remove(viewModeKey)
            values.remove(gridKey)
        }
    }

    /** 空列表是用户明确移除全部快捷项；不能按“缺省”重新插入记忆库。 */
    suspend fun updateAiDrawerShortcuts(transform: (List<String>) -> List<String>) {
        store.edit { values ->
            val current = readDisplay(values).aiDrawerShortcuts
            val updated = transform(current)
            require(updated.all(String::isNotBlank))
            values[aiDrawerShortcutsKey] = Json.encodeToString(updated.distinct())
        }
    }

    suspend fun createGroup(title: String) {
        store.edit { values ->
            val current = readLayout(values)
            val name = normalizeToolboxGroupName(title)
            require(toolboxGroupNameError(name, current.groups) == null)
            val group = ToolboxGroup("custom:${UUID.randomUUID()}", name)
            values[layoutKey] = Json.encodeToString(current.copy(groups = current.groups + group))
        }
    }

    suspend fun renameGroup(id: String, title: String) {
        store.edit { values ->
            val current = readLayout(values)
            require(current.groups.any { it.id == id })
            val name = normalizeToolboxGroupName(title)
            require(toolboxGroupNameError(name, current.groups.filter { it.id != id }) == null)
            values[layoutKey] = Json.encodeToString(current.copy(groups = current.groups.map {
                if (it.id == id) it.copy(title = name) else it
            }))
        }
    }

    suspend fun updateGroupOrder(transform: (List<String>) -> List<String>) {
        store.edit { values ->
            val current = readLayout(values)
            val ids = current.orderedGroups().map { it.id }
            val moved = transform(ids)
            require(moved.size == ids.size && moved.toSet() == ids.toSet())
            values[layoutKey] = Json.encodeToString(current.copy(order = moved))
        }
    }

    /** 归属与顺序一起提交，避免移动成功后仍残留在旧组或目标组出现两次。 */
    suspend fun moveToolsToGroup(
        ids: Set<String>,
        group: String,
        visibleTargetIds: List<String>,
        expectedLayout: ToolboxLayout? = null,
    ) {
        require(ids.isNotEmpty() && ids.all { it.isNotBlank() })
        store.edit { values ->
            val current = readLayout(values)
            if (expectedLayout != null) require(current == expectedLayout)
            require(current.orderedGroups().any { it.id == group })
            val orders = values[categoryOrdersKey]?.let { Json.decodeFromString<Map<String, List<String>>>(it) }.orEmpty()
                .mapValues { (_, stored) -> stored.filter { it !in ids }.distinct() }.toMutableMap()
            orders[group] = (orders[group].orEmpty() + visibleTargetIds.filter { it !in ids } + ids).distinct()
            values[layoutKey] = Json.encodeToString(current.copy(assignments = current.assignments + ids.associateWith { group }))
            values[categoryOrdersKey] = Json.encodeToString(orders)
            if ("toolbox.anima_local_generation" in ids) values[imageGroupMigrationKey] = true
        }
    }

    suspend fun deleteGroup(id: String, expectedLayout: ToolboxLayout? = null) {
        store.edit { values ->
            val current = readLayout(values)
            if (expectedLayout != null) require(current == expectedLayout)
            require(current.groups.any { it.id == id }) { "只能删除自定义分组" }
            val orders = values[categoryOrdersKey]?.let { Json.decodeFromString<Map<String, List<String>>>(it) }.orEmpty()
            val members = current.assignments.filterValues { it == id }.keys
            val remaining = orders - id
            values[categoryOrdersKey] = Json.encodeToString(remaining + (TOOLBOX_UNGROUPED to
                (remaining[TOOLBOX_UNGROUPED].orEmpty() + orders[id].orEmpty().filter { it in members } + members).distinct()))
            values[layoutKey] = Json.encodeToString(current.copy(
                groups = current.groups.filter { it.id != id }, order = current.order - id,
                assignments = current.assignments.mapValues { (_, group) -> if (group == id) TOOLBOX_UNGROUPED else group },
            ))
            values[collapsedKey] = values[collapsedKey].orEmpty() - id
        }
    }

    suspend fun updateFavorites(transform: (List<String>) -> List<String>) {
        store.edit { values ->
            val current = values[favoritesKey]?.let { Json.decodeFromString<List<String>>(it) } ?: defaultToolboxFavorites
            values[favoritesKey] = Json.encodeToString(transform(current).distinct())
        }
    }

    suspend fun toggleCategory(id: String) {
        store.edit { values ->
            val current = values[collapsedKey].orEmpty()
            values[collapsedKey] = if (id in current) current - id else current + id
        }
    }

    suspend fun updateCategoryOrder(
        id: String,
        expectedLayout: ToolboxLayout? = null,
        transform: (List<String>) -> List<String>,
    ) {
        store.edit { values ->
            // 组内拖拽不能在其他窗口已删除或移动分组后恢复过期的顺序。
            if (expectedLayout != null) require(readLayout(values) == expectedLayout)
            val orders = values[categoryOrdersKey]?.let {
                Json.decodeFromString<Map<String, List<String>>>(it)
            }.orEmpty()
            values[categoryOrdersKey] = Json.encodeToString(orders + (id to transform(orders[id].orEmpty()).distinct()))
        }
    }
}
