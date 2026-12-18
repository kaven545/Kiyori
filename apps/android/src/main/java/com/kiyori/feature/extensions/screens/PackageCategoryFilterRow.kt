package com.kiyori.feature.extensions.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.resolveColors
import com.kiyori.ui.components.KiyoriFolderIcon

@Composable
internal fun PackageCategoryFilterRow(
    allPackageCount: Int,
    categories: List<PackageCategoryFilterOption>,
    selectedCategoryKey: String?,
    onCategorySelected: (String?) -> Unit,
    enabledOnly: Boolean = false,
    enabledCount: Int? = null,
    onToggleEnabledOnly: (() -> Unit)? = null,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (onToggleEnabledOnly != null && enabledCount != null) {
            val greenColors = KiyoriSemanticTone.GREEN.resolveColors()
            Surface(
                modifier = Modifier
                    .heightIn(min = 34.dp)
                    .selectable(selected = enabledOnly, role = Role.Tab, onClick = onToggleEnabledOnly),
                shape = KiyoriUiShapes.small,
                color = if (enabledOnly) greenColors.container else MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    width = 1.dp,
                    color = if (enabledOnly) greenColors.icon else greenColors.icon.copy(alpha = 0.34f),
                ),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    KiyoriFolderIcon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = greenColors.icon,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = stringResource(
                            R.string.pkg_env_category_count,
                            stringResource(R.string.enabled),
                            enabledCount,
                        ),
                        color = greenColors.icon,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (enabledOnly) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
        PackageCategoryFilterChip(
            label = stringResource(R.string.pkg_env_category_all),
            packageCount = allPackageCount,
            visual = null,
            selected = selectedCategoryKey == null,
            onClick = { onCategorySelected(null) },
        )
        categories.forEach { category ->
            PackageCategoryFilterChip(
                label = localizedPackageCategoryLabel(category.label),
                packageCount = category.packageCount,
                visual = resolvePackageCategoryVisual(category.label),
                selected = selectedCategoryKey == category.key,
                onClick = { onCategorySelected(category.key) },
            )
        }
    }
}

@Composable
private fun PackageCategoryFilterChip(
    label: String,
    packageCount: Int,
    visual: PackageCategoryVisual?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val allColors = KiyoriSemanticTone.CYAN.resolveColors()
    val categoryColors = visual?.resolveColors()
    val accentColor = categoryColors?.icon ?: allColors.icon
    val selectedContainer = categoryColors?.container ?: allColors.container
    Surface(
        modifier = Modifier.heightIn(min = 34.dp).selectable(selected = selected, role = Role.Tab, onClick = onClick),
        shape = KiyoriUiShapes.small,
        color = if (selected) selectedContainer else MaterialTheme.colorScheme.surface,
        border =
            BorderStroke(
                width = 1.dp,
                color =
                    if (selected) {
                        accentColor
                    } else {
                        accentColor.copy(alpha = 0.34f)
                    },
            ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            KiyoriFolderIcon(
                imageVector = visual?.icon?.toImageVector() ?: Icons.Filled.Apps,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = stringResource(R.string.pkg_env_category_count, label, packageCount),
                color = accentColor,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            )
        }
    }
}
