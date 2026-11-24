package com.kiyori.feature.toolbox.screens.ffmpegtoolbox

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ui.MediaStudioScreen

@Composable
fun FFmpegToolboxScreen(
    navController: NavController,
    onBack: () -> Unit = { navController.popBackStack() },
) {
    MediaStudioScreen(onBack = onBack)
}

@Composable
internal fun TemplateItem(template: CommandTemplate, enabled: Boolean = true, onSelect: () -> Unit) {
    Surface(onClick = onSelect, enabled = enabled, shape = KiyoriUiShapes.control, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(template.name, style = MaterialTheme.typography.titleSmall)
            Text(template.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(template.command, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
        }
    }
}

internal data class CommandTemplate(val name: String, val description: String, val command: String)
