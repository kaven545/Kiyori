package com.ai.assistance.operit.ui.features.packages.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Search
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.text.Collator
import java.text.Normalizer
import java.util.Locale
import com.kiyori.design.theme.kiyoriIconRole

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
    val icon: PackageCategoryIcon,
    val palette: PackageCategoryPalette,
)

internal val PACKAGE_CATEGORY_PRESET_LABELS =
    listOf(
        "Academic",
        "Automatic",
        "Chat",
        "Development",
        "Draw",
        "Experimental",
        "File",
        "Life",
        "Media",
        "Memory",
        "Network",
        "Other",
        "Search",
        "System",
        "ToolPkg",
        "UI_AUTOMATION",
        "Utility",
        "Workflow",
    )

private val PACKAGE_CATEGORY_PRESET_LABELS_BY_KEY =
    PACKAGE_CATEGORY_PRESET_LABELS.associateBy { label -> label.lowercase(Locale.ROOT) }

private fun categoryIconPalette(icon: PackageCategoryIcon): PackageCategoryPalette {
    val role = checkNotNull(kiyoriIconRole(icon.toImageVector().name))
    return PackageCategoryPalette(role.lightIcon, role.lightContainer, role.darkIcon, role.darkContainer)
}

private val PACKAGE_CATEGORY_PRESETS =
    mapOf(
        "academic" to
            PackageCategoryPreset(
                icon = PackageCategoryIcon.MENU_BOOK,
                palette = categoryIconPalette(PackageCategoryIcon.MENU_BOOK),
            ),
        "automatic" to
            PackageCategoryPreset(
                icon = PackageCategoryIcon.AUTO_MODE,
                palette = categoryIconPalette(PackageCategoryIcon.AUTO_MODE),
            ),
        "chat" to
            PackageCategoryPreset(
                icon = PackageCategoryIcon.FORUM,
                palette = categoryIconPalette(PackageCategoryIcon.FORUM),
            ),
        "development" to
            PackageCategoryPreset(
                icon = PackageCategoryIcon.CODE,
                palette = categoryIconPalette(PackageCategoryIcon.CODE),
            ),
        "draw" to
            PackageCategoryPreset(
                icon = PackageCategoryIcon.PALETTE,
                palette = categoryIconPalette(PackageCategoryIcon.PALETTE),
            ),
        "experimental" to
            PackageCategoryPreset(
                icon = PackageCategoryIcon.SCIENCE,
                palette = categoryIconPalette(PackageCategoryIcon.SCIENCE),
            ),
        "file" to
            PackageCategoryPreset(
                icon = PackageCategoryIcon.FOLDER,
                palette = categoryIconPalette(PackageCategoryIcon.FOLDER),
            ),
        "life" to
            PackageCategoryPreset(
                icon = PackageCategoryIcon.FAVORITE,
                palette = categoryIconPalette(PackageCategoryIcon.FAVORITE),
            ),
        "media" to
            PackageCategoryPreset(
                icon = PackageCategoryIcon.PLAY_CIRCLE,
                palette = categoryIconPalette(PackageCategoryIcon.PLAY_CIRCLE),
            ),
        "memory" to
            PackageCategoryPreset(
                icon = PackageCategoryIcon.MEMORY,
                palette = categoryIconPalette(PackageCategoryIcon.MEMORY),
            ),
        "network" to
            PackageCategoryPreset(
                icon = PackageCategoryIcon.LANGUAGE,
                palette = categoryIconPalette(PackageCategoryIcon.LANGUAGE),
            ),
        "other" to
            PackageCategoryPreset(
                icon = PackageCategoryIcon.WIDGETS,
                palette = categoryIconPalette(PackageCategoryIcon.WIDGETS),
            ),
        "search" to
            PackageCategoryPreset(
                icon = PackageCategoryIcon.SEARCH,
                palette = categoryIconPalette(PackageCategoryIcon.SEARCH),
            ),
        "system" to
            PackageCategoryPreset(
                icon = PackageCategoryIcon.SETTINGS,
                palette = categoryIconPalette(PackageCategoryIcon.SETTINGS),
            ),
        "toolpkg" to
            PackageCategoryPreset(
                icon = PackageCategoryIcon.EXTENSION,
                palette = categoryIconPalette(PackageCategoryIcon.EXTENSION),
            ),
        "ui_automation" to
            PackageCategoryPreset(
                icon = PackageCategoryIcon.SMART_TOY,
                palette = categoryIconPalette(PackageCategoryIcon.SMART_TOY),
            ),
        "utility" to
            PackageCategoryPreset(
                icon = PackageCategoryIcon.TUNE,
                palette = categoryIconPalette(PackageCategoryIcon.TUNE),
            ),
        "workflow" to
            PackageCategoryPreset(
                icon = PackageCategoryIcon.ACCOUNT_TREE,
                palette = categoryIconPalette(PackageCategoryIcon.ACCOUNT_TREE),
            ),
    )

internal fun normalizePackageCategoryLabel(category: String): String {
    val trimmedCategory = category.trim().ifBlank { PACKAGE_OTHER_CATEGORY }
    return PACKAGE_CATEGORY_PRESET_LABELS_BY_KEY[
        trimmedCategory.lowercase(Locale.ROOT)
    ] ?: trimmedCategory
}

internal fun packageCategoryKey(categoryLabel: String): String =
    categoryLabel.lowercase(Locale.ROOT)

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
            com.ai.assistance.operit.ui.components.KiyoriFolderIcon(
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
