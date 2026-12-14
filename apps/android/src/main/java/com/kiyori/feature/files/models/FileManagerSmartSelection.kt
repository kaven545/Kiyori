package com.kiyori.feature.files.models

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale

enum class SmartSelectApplyMode(val label: String) {
    REPLACE("替换已选"),
    APPEND("追加选择"),
    SUBTRACT("排除命中"),
}

enum class SmartSelectRelativeTime(val label: String) {
    NONE("不按参照日期"),
    SAME_DAY("同一天文件"),
    SAME_WEEK("同一周文件"),
    SAME_MONTH("同一月文件"),
    SAME_YEAR("同一年文件"),
}

enum class SmartSelectTimePreset(val label: String) {
    ANY("不限"),
    TODAY("今天"),
    YESTERDAY("昨天"),
    LAST_7_DAYS("近 7 天"),
    LAST_30_DAYS("近 30 天"),
    THIS_YEAR("今年"),
    CUSTOM("自定义日期"),
}

enum class SmartSelectSizePreset(val label: String) {
    ANY("不限"),
    EMPTY("0B 空文件"),
    UNDER_1MB("< 1 MB"),
    MB_1_TO_10("1~10 MB"),
    MB_10_TO_100("10~100 MB"),
    OVER_100MB("> 100 MB"),
    CUSTOM("自定义大小"),
}

enum class SmartSelectKeywordMode(val label: String) {
    CONTAINS("包含"),
    PREFIX("开头"),
    SUFFIX("结尾"),
    REGEX("正则"),
}

enum class SmartSelectItemKind(val label: String) {
    ALL("全部"),
    FILES_ONLY("仅文件"),
    FOLDERS_ONLY("仅文件夹"),
}

data class FileManagerSmartSelectionCriteria(
    val applyMode: SmartSelectApplyMode = SmartSelectApplyMode.REPLACE,
    val itemKind: SmartSelectItemKind = SmartSelectItemKind.ALL,
    val relativeTime: SmartSelectRelativeTime = SmartSelectRelativeTime.NONE,
    val sameExtensionAsReference: Boolean = false,
    val timePreset: SmartSelectTimePreset = SmartSelectTimePreset.ANY,
    val customDateFrom: String = "",
    val customDateTo: String = "",
    val sizePreset: SmartSelectSizePreset = SmartSelectSizePreset.ANY,
    val sizeUnit: FileManagerSizeUnit = FileManagerSizeUnit.MiB,
    val customMinSize: String = "",
    val customMaxSize: String = "",
    val keyword: String = "",
    val keywordMode: SmartSelectKeywordMode = SmartSelectKeywordMode.CONTAINS,
    val caseSensitive: Boolean = false,
    val extensions: Set<String> = emptySet(),
) {
    val isEmpty: Boolean
        get() = itemKind == SmartSelectItemKind.ALL &&
            relativeTime == SmartSelectRelativeTime.NONE &&
            !sameExtensionAsReference &&
            timePreset == SmartSelectTimePreset.ANY &&
            sizePreset == SmartSelectSizePreset.ANY &&
            keyword.isBlank() &&
            extensions.isEmpty()
}

internal fun fileItemExtensionLower(item: FileItem): String {
    if (item.isDirectory) return ""
    val name = item.displayName.ifBlank { item.name }
    val dot = name.lastIndexOf('.')
    return if (dot <= 0 || dot == name.lastIndex) "" else name.substring(dot + 1).lowercase(Locale.ROOT)
}

internal fun validateSmartSelectionCriteria(criteria: FileManagerSmartSelectionCriteria): String? {
    if (criteria.timePreset == SmartSelectTimePreset.CUSTOM) {
        val from = criteria.customDateFrom.trim()
        val to = criteria.customDateTo.trim()
        val parsedFrom = if (from.isNotEmpty()) runCatching { LocalDate.parse(from) }.getOrNull() ?: return "起始日期格式应为 yyyy-MM-dd" else null
        val parsedTo = if (to.isNotEmpty()) runCatching { LocalDate.parse(to) }.getOrNull() ?: return "结束日期格式应为 yyyy-MM-dd" else null
        if (parsedFrom != null && parsedTo != null && parsedFrom.isAfter(parsedTo)) {
            return "起始日期不能晚于结束日期"
        }
    }
    if (criteria.sizePreset == SmartSelectSizePreset.CUSTOM) {
        val minText = criteria.customMinSize.trim()
        val maxText = criteria.customMaxSize.trim()
        val minVal = if (minText.isNotEmpty()) minText.toDoubleOrNull()?.takeIf { it >= 0.0 } ?: return "最小大小需为非负数字" else null
        val maxVal = if (maxText.isNotEmpty()) maxText.toDoubleOrNull()?.takeIf { it >= 0.0 } ?: return "最大大小需为非负数字" else null
        if (minVal != null && maxVal != null && minVal > maxVal) {
            return "最小大小不能大于最大大小"
        }
    }
    if (criteria.keyword.isNotBlank() && criteria.keywordMode == SmartSelectKeywordMode.REGEX) {
        val options = if (criteria.caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
        runCatching { Regex(criteria.keyword, options) }.exceptionOrNull()?.let {
            return "正则表达式无效：${it.message?.substringBefore('\n') ?: "语法错误"}"
        }
    }
    return null
}

internal fun evaluateSmartSelection(
    files: List<FileItem>,
    referenceItem: FileItem?,
    criteria: FileManagerSmartSelectionCriteria,
    nowMillis: Long = System.currentTimeMillis(),
    zoneId: ZoneId = ZoneId.systemDefault(),
): List<FileItem> {
    if (criteria.isEmpty || validateSmartSelectionCriteria(criteria) != null) return emptyList()
    val candidates = files.filter { it.name != ".." }
    if (candidates.isEmpty()) return emptyList()

    val refDate = referenceItem?.lastModified?.takeIf { it > 0L }?.let {
        Instant.ofEpochMilli(it).atZone(zoneId).toLocalDate()
    }
    val refExt = referenceItem?.let(::fileItemExtensionLower).orEmpty()
    val weekFields = WeekFields.ISO
    val today = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()

    val customFromMillis = if (criteria.timePreset == SmartSelectTimePreset.CUSTOM && criteria.customDateFrom.isNotBlank()) {
        LocalDate.parse(criteria.customDateFrom.trim()).atStartOfDay(zoneId).toInstant().toEpochMilli()
    } else null
    val customToMillis = if (criteria.timePreset == SmartSelectTimePreset.CUSTOM && criteria.customDateTo.isNotBlank()) {
        LocalDate.parse(criteria.customDateTo.trim()).plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1L
    } else null

    val unitMultiplier = when (criteria.sizeUnit) {
        FileManagerSizeUnit.B -> 1.0
        FileManagerSizeUnit.KiB -> 1024.0
        FileManagerSizeUnit.MiB -> 1024.0 * 1024.0
        FileManagerSizeUnit.GiB -> 1024.0 * 1024.0 * 1024.0
    }
    val customMinBytes = if (criteria.sizePreset == SmartSelectSizePreset.CUSTOM && criteria.customMinSize.isNotBlank()) {
        (criteria.customMinSize.trim().toDouble() * unitMultiplier).toLong()
    } else null
    val customMaxBytes = if (criteria.sizePreset == SmartSelectSizePreset.CUSTOM && criteria.customMaxSize.isNotBlank()) {
        (criteria.customMaxSize.trim().toDouble() * unitMultiplier).toLong()
    } else null

    val compiledRegex = if (criteria.keyword.isNotBlank() && criteria.keywordMode == SmartSelectKeywordMode.REGEX) {
        val options = if (criteria.caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
        Regex(criteria.keyword, options)
    } else null

    val normalizedExtensions = criteria.extensions.map { it.trim().trimStart('.').lowercase(Locale.ROOT) }.filter { it.isNotEmpty() }.toSet()

    return candidates.filter { item ->
        // 1. 类型过滤
        when (criteria.itemKind) {
            SmartSelectItemKind.ALL -> Unit
            SmartSelectItemKind.FILES_ONLY -> if (item.isDirectory) return@filter false
            SmartSelectItemKind.FOLDERS_ONLY -> if (!item.isDirectory) return@filter false
        }

        // 2. 参照文件同日/同周/同月/同年
        if (criteria.relativeTime != SmartSelectRelativeTime.NONE) {
            if (refDate == null || item.lastModified <= 0L) return@filter false
            val itemDate = Instant.ofEpochMilli(item.lastModified).atZone(zoneId).toLocalDate()
            val matchedRelative = when (criteria.relativeTime) {
                SmartSelectRelativeTime.NONE -> true
                SmartSelectRelativeTime.SAME_DAY -> itemDate == refDate
                SmartSelectRelativeTime.SAME_WEEK ->
                    itemDate.get(weekFields.weekBasedYear()) == refDate.get(weekFields.weekBasedYear()) &&
                        itemDate.get(weekFields.weekOfWeekBasedYear()) == refDate.get(weekFields.weekOfWeekBasedYear())
                SmartSelectRelativeTime.SAME_MONTH -> itemDate.year == refDate.year && itemDate.month == refDate.month
                SmartSelectRelativeTime.SAME_YEAR -> itemDate.year == refDate.year
            }
            if (!matchedRelative) return@filter false
        }

        // 3. 与参照文件同扩展名
        if (criteria.sameExtensionAsReference) {
            if (referenceItem == null) return@filter false
            if (referenceItem.isDirectory) {
                if (!item.isDirectory) return@filter false
            } else {
                if (item.isDirectory || fileItemExtensionLower(item) != refExt) return@filter false
            }
        }

        // 4. 按文件修改时间选择
        if (criteria.timePreset != SmartSelectTimePreset.ANY) {
            if (item.lastModified <= 0L) return@filter false
            val itemDate = Instant.ofEpochMilli(item.lastModified).atZone(zoneId).toLocalDate()
            val matchedTime = when (criteria.timePreset) {
                SmartSelectTimePreset.ANY -> true
                SmartSelectTimePreset.TODAY -> itemDate == today
                SmartSelectTimePreset.YESTERDAY -> itemDate == today.minusDays(1)
                SmartSelectTimePreset.LAST_7_DAYS -> item.lastModified >= nowMillis - 7L * 24 * 60 * 60 * 1000
                SmartSelectTimePreset.LAST_30_DAYS -> item.lastModified >= nowMillis - 30L * 24 * 60 * 60 * 1000
                SmartSelectTimePreset.THIS_YEAR -> itemDate.year == today.year
                SmartSelectTimePreset.CUSTOM -> {
                    val afterFrom = customFromMillis == null || item.lastModified >= customFromMillis
                    val beforeTo = customToMillis == null || item.lastModified <= customToMillis
                    afterFrom && beforeTo
                }
            }
            if (!matchedTime) return@filter false
        }

        // 5. 按文件大小选择
        if (criteria.sizePreset != SmartSelectSizePreset.ANY) {
            val effectiveSize = if (item.isDirectory) item.directoryContentSize ?: return@filter false else item.size
            val oneMb = 1024L * 1024L
            val matchedSize = when (criteria.sizePreset) {
                SmartSelectSizePreset.ANY -> true
                SmartSelectSizePreset.EMPTY -> effectiveSize == 0L
                SmartSelectSizePreset.UNDER_1MB -> effectiveSize in 0L until oneMb
                SmartSelectSizePreset.MB_1_TO_10 -> effectiveSize in oneMb..(10L * oneMb)
                SmartSelectSizePreset.MB_10_TO_100 -> effectiveSize in (10L * oneMb + 1L)..(100L * oneMb)
                SmartSelectSizePreset.OVER_100MB -> effectiveSize > 100L * oneMb
                SmartSelectSizePreset.CUSTOM -> {
                    val aboveMin = customMinBytes == null || effectiveSize >= customMinBytes
                    val belowMax = customMaxBytes == null || effectiveSize <= customMaxBytes
                    aboveMin && belowMax
                }
            }
            if (!matchedSize) return@filter false
        }

        // 6. 按关键词选择
        if (criteria.keyword.isNotBlank()) {
            val targetName = item.displayName.ifBlank { item.name }
            val query = criteria.keyword
            val ignoreCase = !criteria.caseSensitive
            val matchedKeyword = when (criteria.keywordMode) {
                SmartSelectKeywordMode.CONTAINS -> targetName.contains(query, ignoreCase = ignoreCase)
                SmartSelectKeywordMode.PREFIX -> targetName.startsWith(query, ignoreCase = ignoreCase)
                SmartSelectKeywordMode.SUFFIX -> targetName.endsWith(query, ignoreCase = ignoreCase)
                SmartSelectKeywordMode.REGEX -> compiledRegex?.containsMatchIn(targetName) == true
            }
            if (!matchedKeyword) return@filter false
        }

        // 7. 按扩展名集合选择
        if (normalizedExtensions.isNotEmpty()) {
            val ext = fileItemExtensionLower(item)
            if (ext !in normalizedExtensions) return@filter false
        }

        true
    }
}

internal fun applySmartSelection(
    currentSelection: List<FileItem>,
    matched: List<FileItem>,
    mode: SmartSelectApplyMode,
): List<FileItem> {
    return when (mode) {
        SmartSelectApplyMode.REPLACE -> matched
        SmartSelectApplyMode.APPEND -> mergeFileManagerSelection(currentSelection, matched)
        SmartSelectApplyMode.SUBTRACT -> {
            val removeNames = matched.map { it.name }.toSet()
            currentSelection.filterNot { it.name in removeNames }
        }
    }
}

internal fun topDirectoryExtensions(files: List<FileItem>, limit: Int = 8): List<Pair<String, Int>> {
    val counts = linkedMapOf<String, Int>()
    files.forEach { item ->
        if (item.name == ".." || item.isDirectory) return@forEach
        val ext = fileItemExtensionLower(item)
        if (ext.isNotEmpty()) {
            counts[ext] = (counts[ext] ?: 0) + 1
        }
    }
    return counts.entries
        .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
        .take(limit)
        .map { it.key to it.value }
}
