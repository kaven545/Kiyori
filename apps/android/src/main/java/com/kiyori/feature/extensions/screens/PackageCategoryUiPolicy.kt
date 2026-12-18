package com.kiyori.feature.extensions.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.AutoMode
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.kiyoriIconRole
import java.text.Collator
import java.text.Normalizer
import java.util.Locale

private const val PACKAGE_OTHER_CATEGORY = "Other"
private const val PACKAGE_NAME_DIGIT_SORT_INDEX = 26
private const val PACKAGE_NAME_OTHER_SORT_INDEX = 27
private const val PACKAGE_PINYIN_INITIALS = "ABCDEFGHJKLMNOPQRSTWXYZ"

private val PACKAGE_PINYIN_BOUNDARIES =
    listOf(
        "啊",
        "芭",
        "擦",
        "搭",
        "蛾",
        "发",
        "噶",
        "哈",
        "击",
        "喀",
        "垃",
        "妈",
        "拿",
        "哦",
        "啪",
        "期",
        "然",
        "撒",
        "塌",
        "挖",
        "昔",
        "压",
        "匝",
        "座",
    )

internal enum class PackageCategoryIcon {
    MENU_BOOK,
    ACCOUNT_TREE,
    APPS,
    AUTO_MODE,
    CODE,
    EXTENSION,
    FAVORITE,
    FOLDER,
    FORUM,
    LANGUAGE,
    MEMORY,
    PALETTE,
    PLAY_CIRCLE,
    SCIENCE,
    SEARCH,
    SETTINGS,
    SMART_TOY,
    TUNE,
    WIDGETS,
}

@Immutable
internal data class PackageCategoryPalette(
    val lightIcon: Color,
    val lightContainer: Color,
    val darkIcon: Color,
    val darkContainer: Color,
)

@Immutable
internal data class PackageCategoryResolvedColors(
    val icon: Color,
    val container: Color,
)

@Immutable
internal data class PackageCategoryVisual(
    val categoryLabel: String,
    val icon: PackageCategoryIcon,
    val palette: PackageCategoryPalette,
)

private data class PackageCategoryPreset(
    val canonicalLabel: String,
    @StringRes val labelRes: Int,
    val zhLabel: String,
    val enLabel: String,
    val sortOrder: Int,
    val icon: PackageCategoryIcon,
    val palette: PackageCategoryPalette,
)

/**
 * 12 个语义清晰、互斥互补的核心分类 + 1 个兜底分类（Other），按产品使用频率排序。
 * 协议键保持英文规范名以确保 Operit 1.x / 2.x 兼容；UI 展示严格按语言资源本地化。
 */
internal val PACKAGE_CATEGORY_PRESET_LABELS =
    listOf(
        "Search",
        "Life",
        "File",
        "Media",
        "Draw",
        "Academic",
        "Development",
        "Automation",
        "Chat",
        "Memory",
        "Network",
        "System",
        "Other",
    )

private fun categoryIconPalette(icon: PackageCategoryIcon): PackageCategoryPalette {
    val role = checkNotNull(kiyoriIconRole(icon.toImageVector().name))
    return PackageCategoryPalette(role.lightIcon, role.lightContainer, role.darkIcon, role.darkContainer)
}

private val PACKAGE_CATEGORY_PRESETS: Map<String, PackageCategoryPreset> =
    listOf(
        PackageCategoryPreset(
            canonicalLabel = "Search",
            labelRes = R.string.pkg_category_search,
            zhLabel = "联网搜索",
            enLabel = "Web Search",
            sortOrder = 0,
            icon = PackageCategoryIcon.SEARCH,
            palette = categoryIconPalette(PackageCategoryIcon.SEARCH),
        ),
        PackageCategoryPreset(
            canonicalLabel = "Life",
            labelRes = R.string.pkg_category_life,
            zhLabel = "日常生活",
            enLabel = "Daily Life",
            sortOrder = 1,
            icon = PackageCategoryIcon.FAVORITE,
            palette = categoryIconPalette(PackageCategoryIcon.FAVORITE),
        ),
        PackageCategoryPreset(
            canonicalLabel = "File",
            labelRes = R.string.pkg_category_file,
            zhLabel = "文件办公",
            enLabel = "Files & Office",
            sortOrder = 2,
            icon = PackageCategoryIcon.FOLDER,
            palette = categoryIconPalette(PackageCategoryIcon.FOLDER),
        ),
        PackageCategoryPreset(
            canonicalLabel = "Media",
            labelRes = R.string.pkg_category_media,
            zhLabel = "影音媒体",
            enLabel = "Media & Audio",
            sortOrder = 3,
            icon = PackageCategoryIcon.PLAY_CIRCLE,
            palette = categoryIconPalette(PackageCategoryIcon.PLAY_CIRCLE),
        ),
        PackageCategoryPreset(
            canonicalLabel = "Draw",
            labelRes = R.string.pkg_category_draw,
            zhLabel = "AI 创作",
            enLabel = "AI Creation",
            sortOrder = 4,
            icon = PackageCategoryIcon.PALETTE,
            palette = categoryIconPalette(PackageCategoryIcon.PALETTE),
        ),
        PackageCategoryPreset(
            canonicalLabel = "Academic",
            labelRes = R.string.pkg_category_academic,
            zhLabel = "学术学习",
            enLabel = "Academic & Study",
            sortOrder = 5,
            icon = PackageCategoryIcon.MENU_BOOK,
            palette = categoryIconPalette(PackageCategoryIcon.MENU_BOOK),
        ),
        PackageCategoryPreset(
            canonicalLabel = "Development",
            labelRes = R.string.pkg_category_development,
            zhLabel = "开发工程",
            enLabel = "Development",
            sortOrder = 6,
            icon = PackageCategoryIcon.CODE,
            palette = categoryIconPalette(PackageCategoryIcon.CODE),
        ),
        PackageCategoryPreset(
            canonicalLabel = "Automation",
            labelRes = R.string.pkg_category_automation,
            zhLabel = "自动流程",
            enLabel = "Automation",
            sortOrder = 7,
            icon = PackageCategoryIcon.AUTO_MODE,
            palette = categoryIconPalette(PackageCategoryIcon.AUTO_MODE),
        ),
        PackageCategoryPreset(
            canonicalLabel = "Chat",
            labelRes = R.string.pkg_category_chat,
            zhLabel = "对话增强",
            enLabel = "Chat & Messaging",
            sortOrder = 8,
            icon = PackageCategoryIcon.FORUM,
            palette = categoryIconPalette(PackageCategoryIcon.FORUM),
        ),
        PackageCategoryPreset(
            canonicalLabel = "Memory",
            labelRes = R.string.pkg_category_memory,
            zhLabel = "记忆知识",
            enLabel = "Memory & Knowledge",
            sortOrder = 9,
            icon = PackageCategoryIcon.MEMORY,
            palette = categoryIconPalette(PackageCategoryIcon.MEMORY),
        ),
        PackageCategoryPreset(
            canonicalLabel = "Network",
            labelRes = R.string.pkg_category_network,
            zhLabel = "网络互联",
            enLabel = "Network & Remote",
            sortOrder = 10,
            icon = PackageCategoryIcon.LANGUAGE,
            palette = categoryIconPalette(PackageCategoryIcon.LANGUAGE),
        ),
        PackageCategoryPreset(
            canonicalLabel = "System",
            labelRes = R.string.pkg_category_system,
            zhLabel = "系统设备",
            enLabel = "System & Device",
            sortOrder = 11,
            icon = PackageCategoryIcon.SETTINGS,
            palette = categoryIconPalette(PackageCategoryIcon.SETTINGS),
        ),
        PackageCategoryPreset(
            canonicalLabel = "Other",
            labelRes = R.string.pkg_category_other,
            zhLabel = "其他",
            enLabel = "Other",
            sortOrder = 100,
            icon = PackageCategoryIcon.WIDGETS,
            palette = categoryIconPalette(PackageCategoryIcon.WIDGETS),
        ),
    ).associateBy { preset -> preset.canonicalLabel.lowercase(Locale.ROOT) }

/** Operit 1.x/2.x 历史分类与双语别名统一映射到规范分类，保证第三方包零破坏兼容。 */
private val PACKAGE_CATEGORY_ALIASES: Map<String, String> =
    mapOf(
        "search" to "Search",
        "web_search" to "Search",
        "web search" to "Search",
        "联网搜索" to "Search",
        "搜索" to "Search",
        "life" to "Life",
        "daily" to "Life",
        "daily life" to "Life",
        "lifestyle" to "Life",
        "日常生活" to "Life",
        "生活" to "Life",
        "file" to "File",
        "files" to "File",
        "files & office" to "File",
        "document" to "File",
        "office" to "File",
        "文件办公" to "File",
        "文件" to "File",
        "办公" to "File",
        "media" to "Media",
        "media & audio" to "Media",
        "audio" to "Media",
        "video" to "Media",
        "music" to "Media",
        "影音媒体" to "Media",
        "媒体" to "Media",
        "draw" to "Draw",
        "creation" to "Draw",
        "ai creation" to "Draw",
        "image" to "Draw",
        "art" to "Draw",
        "generation" to "Draw",
        "ai 创作" to "Draw",
        "图像生成" to "Draw",
        "绘图" to "Draw",
        "academic" to "Academic",
        "academic & study" to "Academic",
        "study" to "Academic",
        "education" to "Academic",
        "science" to "Academic",
        "学术学习" to "Academic",
        "学术" to "Academic",
        "development" to "Development",
        "dev" to "Development",
        "coding" to "Development",
        "programming" to "Development",
        "reverse" to "Development",
        "开发工程" to "Development",
        "开发" to "Development",
        "automation" to "Automation",
        "automatic" to "Automation",
        "workflow" to "Automation",
        "ui_automation" to "Automation",
        "browser" to "Automation",
        "自动流程" to "Automation",
        "自动化" to "Automation",
        "工作流" to "Automation",
        "chat" to "Chat",
        "chat & messaging" to "Chat",
        "conversation" to "Chat",
        "messaging" to "Chat",
        "bot" to "Chat",
        "对话增强" to "Chat",
        "对话" to "Chat",
        "memory" to "Memory",
        "memory & knowledge" to "Memory",
        "knowledge" to "Memory",
        "worldbook" to "Memory",
        "记忆知识" to "Memory",
        "记忆" to "Memory",
        "network" to "Network",
        "network & remote" to "Network",
        "remote" to "Network",
        "ssh" to "Network",
        "http" to "Network",
        "网络互联" to "Network",
        "网络" to "Network",
        "system" to "System",
        "system & device" to "System",
        "device" to "System",
        "admin" to "System",
        "hardware" to "System",
        "系统设备" to "System",
        "系统" to "System",
        "other" to "Other",
        "utility" to "Other",
        "toolpkg" to "Other",
        "experimental" to "Other",
        "uncategorized" to "Other",
        "未分类" to "Other",
        "其他" to "Other",
    )

internal fun normalizePackageCategoryLabel(category: String): String {
    val trimmedCategory = category.trim().ifBlank { PACKAGE_OTHER_CATEGORY }
    return PACKAGE_CATEGORY_ALIASES[trimmedCategory.lowercase(Locale.ROOT)] ?: trimmedCategory
}

internal fun packageCategoryKey(categoryLabel: String): String =
    normalizePackageCategoryLabel(categoryLabel).lowercase(Locale.ROOT)

internal fun resolvePackageCategoryBilingualLabels(categoryLabel: String): Pair<String, String> {
    val normalized = normalizePackageCategoryLabel(categoryLabel)
    val preset = PACKAGE_CATEGORY_PRESETS[normalized.lowercase(Locale.ROOT)]
    return if (preset != null) {
        preset.zhLabel to preset.enLabel
    } else {
        normalized to normalized
    }
}

internal fun resolvePackageCategoryDisplayLabel(
    categoryLabel: String,
    isChinese: Boolean,
): String {
    val (zh, en) = resolvePackageCategoryBilingualLabels(categoryLabel)
    return if (isChinese) zh else en
}

@Composable
internal fun localizedPackageCategoryLabel(categoryLabel: String): String {
    val normalized = normalizePackageCategoryLabel(categoryLabel)
    val preset = PACKAGE_CATEGORY_PRESETS[normalized.lowercase(Locale.ROOT)]
    return if (preset != null) {
        stringResource(preset.labelRes)
    } else {
        normalized
    }
}

internal fun resolvePackageCategoryVisual(categoryLabel: String): PackageCategoryVisual {
    val normalizedLabel = normalizePackageCategoryLabel(categoryLabel)
    val categoryKey = packageCategoryKey(normalizedLabel)
    val preset = PACKAGE_CATEGORY_PRESETS[categoryKey]
    if (preset != null) {
        return PackageCategoryVisual(
            categoryLabel = normalizedLabel,
            icon = preset.icon,
            palette = preset.palette,
        )
    }

    return PackageCategoryVisual(
        categoryLabel = normalizedLabel,
        icon = PackageCategoryIcon.APPS,
        palette = categoryIconPalette(PackageCategoryIcon.APPS),
    )
}

internal fun PackageCategoryPalette.resolveColors(
    darkTheme: Boolean,
): PackageCategoryResolvedColors =
    if (darkTheme) {
        PackageCategoryResolvedColors(
            icon = darkIcon,
            container = darkContainer,
        )
    } else {
        PackageCategoryResolvedColors(
            icon = lightIcon,
            container = lightContainer,
        )
    }

@Composable
internal fun PackageCategoryVisual.resolveColors(): PackageCategoryResolvedColors =
    palette.resolveColors(
        darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f,
    )

@Composable
internal fun PackageCategoryIconBadge(
    visual: PackageCategoryVisual,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    containerSize: Dp = 32.dp,
    iconSize: Dp = 18.dp,
    shape: Shape = com.kiyori.design.theme.KiyoriUiShapes.control,
) {
    val colors = visual.resolveColors()
    Surface(
        modifier = modifier.size(containerSize),
        shape = shape,
        color = colors.container,
    ) {
        Box(contentAlignment = Alignment.Center) {
            com.kiyori.ui.components.KiyoriFolderIcon(
                imageVector = visual.icon.toImageVector(),
                contentDescription = contentDescription,
                tint = colors.icon,
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

internal fun packageCategoryComparator(): Comparator<String> =
    Comparator { left, right ->
        val normalizedLeft = normalizePackageCategoryLabel(left)
        val normalizedRight = normalizePackageCategoryLabel(right)
        val leftOrder = PACKAGE_CATEGORY_PRESETS[normalizedLeft.lowercase(Locale.ROOT)]?.sortOrder ?: 50
        val rightOrder = PACKAGE_CATEGORY_PRESETS[normalizedRight.lowercase(Locale.ROOT)]?.sortOrder ?: 50
        val orderComparison = leftOrder.compareTo(rightOrder)
        if (orderComparison != 0) {
            return@Comparator orderComparison
        }
        val insensitiveComparison =
            String.CASE_INSENSITIVE_ORDER.compare(normalizedLeft, normalizedRight)
        if (insensitiveComparison != 0) {
            insensitiveComparison
        } else {
            normalizedLeft.compareTo(normalizedRight)
        }
    }

internal fun packageNameInitialLetter(name: String): Char? {
    val trimmedName = name.trim()
    if (trimmedName.isEmpty()) {
        return null
    }

    val firstCodePoint = trimmedName.codePointAt(0)
    latinInitial(firstCodePoint)?.let { initial -> return initial }
    if (!isHanCodePoint(firstCodePoint)) {
        return null
    }

    return resolveHanPinyinInitial(
        firstCharacter = String(Character.toChars(firstCodePoint)),
        collator = createSimplifiedChineseCollator(),
    )
}

internal fun <T> packageDisplayNameComparator(
    displayNameSelector: (T) -> String,
    internalNameSelector: (T) -> String,
): Comparator<T> {
    val collator = createSimplifiedChineseCollator()
    val initialSortIndexCache = mutableMapOf<String, Int>()

    return Comparator { left, right ->
        val leftDisplayName = displayNameSelector(left).trim()
        val rightDisplayName = displayNameSelector(right).trim()
        val initialComparison =
            initialSortIndexCache
                .getOrPut(leftDisplayName) {
                    packageNameInitialSortIndex(leftDisplayName, collator)
                }
                .compareTo(
                    initialSortIndexCache.getOrPut(rightDisplayName) {
                        packageNameInitialSortIndex(rightDisplayName, collator)
                    },
                )
        if (initialComparison != 0) {
            return@Comparator initialComparison
        }

        val localizedComparison = collator.compare(leftDisplayName, rightDisplayName)
        if (localizedComparison != 0) {
            return@Comparator localizedComparison
        }

        val insensitiveComparison =
            String.CASE_INSENSITIVE_ORDER.compare(leftDisplayName, rightDisplayName)
        if (insensitiveComparison != 0) {
            return@Comparator insensitiveComparison
        }

        val exactDisplayNameComparison = leftDisplayName.compareTo(rightDisplayName)
        if (exactDisplayNameComparison != 0) {
            return@Comparator exactDisplayNameComparison
        }

        val leftInternalName = internalNameSelector(left)
        val rightInternalName = internalNameSelector(right)
        val internalInsensitiveComparison =
            String.CASE_INSENSITIVE_ORDER.compare(leftInternalName, rightInternalName)
        if (internalInsensitiveComparison != 0) {
            internalInsensitiveComparison
        } else {
            leftInternalName.compareTo(rightInternalName)
        }
    }
}

internal fun <T> packageCategoryAndDisplayNameComparator(
    categorySelector: (T) -> String,
    displayNameSelector: (T) -> String,
    internalNameSelector: (T) -> String,
): Comparator<T> {
    val categoryComparator = packageCategoryComparator()
    val displayNameComparator =
        packageDisplayNameComparator(
            displayNameSelector = displayNameSelector,
            internalNameSelector = internalNameSelector,
        )

    return Comparator { left, right ->
        val categoryComparison =
            categoryComparator.compare(categorySelector(left), categorySelector(right))
        if (categoryComparison != 0) {
            categoryComparison
        } else {
            displayNameComparator.compare(left, right)
        }
    }
}

internal fun PackageCategoryIcon.toImageVector(): ImageVector =
    when (this) {
        PackageCategoryIcon.MENU_BOOK -> Icons.AutoMirrored.Filled.MenuBook
        PackageCategoryIcon.ACCOUNT_TREE -> Icons.Filled.AccountTree
        PackageCategoryIcon.APPS -> Icons.Filled.Apps
        PackageCategoryIcon.AUTO_MODE -> Icons.Filled.AutoMode
        PackageCategoryIcon.CODE -> Icons.Filled.Code
        PackageCategoryIcon.EXTENSION -> Icons.Filled.Extension
        PackageCategoryIcon.FAVORITE -> Icons.Filled.Favorite
        PackageCategoryIcon.FOLDER -> Icons.Filled.Folder
        PackageCategoryIcon.FORUM -> Icons.Filled.Forum
        PackageCategoryIcon.LANGUAGE -> Icons.Filled.Language
        PackageCategoryIcon.MEMORY -> Icons.Filled.Memory
        PackageCategoryIcon.PALETTE -> Icons.Filled.Palette
        PackageCategoryIcon.PLAY_CIRCLE -> Icons.Filled.PlayCircle
        PackageCategoryIcon.SCIENCE -> Icons.Filled.Science
        PackageCategoryIcon.SEARCH -> Icons.Outlined.Search
        PackageCategoryIcon.SETTINGS -> Icons.Outlined.Settings
        PackageCategoryIcon.SMART_TOY -> Icons.Filled.SmartToy
        PackageCategoryIcon.TUNE -> Icons.Outlined.Tune
        PackageCategoryIcon.WIDGETS -> Icons.Filled.Widgets
    }

private fun createSimplifiedChineseCollator(): Collator =
    Collator.getInstance(Locale.SIMPLIFIED_CHINESE).apply {
        strength = Collator.PRIMARY
    }

private fun packageNameInitialSortIndex(
    name: String,
    collator: Collator,
): Int {
    val trimmedName = name.trim()
    if (trimmedName.isEmpty()) {
        return PACKAGE_NAME_OTHER_SORT_INDEX
    }

    val firstCodePoint = trimmedName.codePointAt(0)
    latinInitial(firstCodePoint)?.let { initial ->
        return initial - 'A'
    }
    if (Character.isDigit(firstCodePoint)) {
        return PACKAGE_NAME_DIGIT_SORT_INDEX
    }
    if (isHanCodePoint(firstCodePoint)) {
        val initial =
            resolveHanPinyinInitial(
                firstCharacter = String(Character.toChars(firstCodePoint)),
                collator = collator,
            )
        if (initial != null) {
            return initial - 'A'
        }
    }

    return PACKAGE_NAME_OTHER_SORT_INDEX
}

private fun latinInitial(codePoint: Int): Char? {
    val normalized =
        Normalizer.normalize(
            String(Character.toChars(codePoint)),
            Normalizer.Form.NFD,
        )
    val firstBaseCharacter =
        normalized.firstOrNull { character ->
            Character.getType(character) != Character.NON_SPACING_MARK.toInt()
        } ?: return null
    val uppercaseCharacter = firstBaseCharacter.uppercaseChar()
    return uppercaseCharacter.takeIf { character -> character in 'A'..'Z' }
}

private fun isHanCodePoint(codePoint: Int): Boolean =
    codePoint in 0x3400..0x4DBF ||
        codePoint in 0x4E00..0x9FFF ||
        codePoint in 0xF900..0xFAFF ||
        codePoint in 0x20000..0x2FA1F

private fun resolveHanPinyinInitial(
    firstCharacter: String,
    collator: Collator,
): Char? {
    for (index in PACKAGE_PINYIN_INITIALS.indices) {
        val lowerBoundary = PACKAGE_PINYIN_BOUNDARIES[index]
        val upperBoundary = PACKAGE_PINYIN_BOUNDARIES[index + 1]
        if (
            collator.compare(firstCharacter, lowerBoundary) >= 0 &&
                collator.compare(firstCharacter, upperBoundary) < 0
        ) {
            return PACKAGE_PINYIN_INITIALS[index]
        }
    }

    return null
}
