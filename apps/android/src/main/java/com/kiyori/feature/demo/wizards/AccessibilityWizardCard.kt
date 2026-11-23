package com.kiyori.feature.demo.wizards

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes

/** 服务随主 APK 安装；授权事实来自系统，不维护提供者安装/版本状态。 */
@Composable
fun AccessibilityWizardCard(
    isServiceEnabled: Boolean,
    showWizard: Boolean,
    onToggleWizard: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
) {
    Surface(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp), shape = KiyoriUiShapes.control) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(stringResource(R.string.accessibility_wizard_title), style = MaterialTheme.typography.titleSmall)
            TextButton(onClick = onToggleWizard) {
                Text(stringResource(if (showWizard) R.string.wizard_collapse else R.string.wizard_expand))
            }
            if (showWizard) {
                Text(stringResource(R.string.kiyori_accessibility_setup))
                Spacer(Modifier.height(12.dp))
                Button(onClick = onOpenAccessibilitySettings) {
                    Text(stringResource(R.string.accessibility_wizard_open_settings))
                }
            }
            if (isServiceEnabled) Text(stringResource(R.string.accessibility_wizard_completed))
        }
    }
}
