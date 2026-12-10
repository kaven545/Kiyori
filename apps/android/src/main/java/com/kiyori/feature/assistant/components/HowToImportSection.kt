package com.kiyori.feature.assistant.components

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.platform.util.AppLogger

@Composable
fun HowToImportSection() {
    var expanded by remember { mutableStateOf(false) }
    var openLinkError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val reducedMotion = rememberKiyoriReducedMotion()
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = KiyoriMotion.fastEffectsSpec(reducedMotion),
        label = "howToImportChevron"
    )
    val openLinkFailedMessage = stringResource(R.string.toast_download_link_failed)
    val newEditorUrl = "https://www.loongbones.com/"
    val oldEditorUrl = "https://www.egret.uk/download/"

    fun openExternalUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            context.startActivity(intent)
        }.onSuccess {
            openLinkError = null
        }.onFailure { error ->
            AppLogger.w("HowToImportSection", "Failed to open external editor URL: $url", error)
            openLinkError = openLinkFailedMessage
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .background(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                KiyoriUiShapes.control
            )
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(KiyoriUiShapes.control)
                .clickable(role = Role.Button) { expanded = !expanded }
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text =
                    if (expanded) {
                        stringResource(R.string.how_to_import_tap_to_collapse)
                    } else {
                        stringResource(R.string.how_to_import_tap_to_expand)
                    },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Default.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.rotate(chevronRotation)
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = KiyoriMotion.panelEnter(reducedMotion),
            exit = KiyoriMotion.panelExit(reducedMotion)
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                val primaryColor = MaterialTheme.colorScheme.primary
                val annotatedString = buildAnnotatedString {
                    withStyle(style = SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(stringResource(R.string.about_avatar_formats))
                        append("\n\n")
                    }

                    withStyle(style = SpanStyle(color = primaryColor, fontWeight = FontWeight.Bold)) {
                        append(stringResource(R.string.avatar_supported_formats_title))
                    }
                    append("\n")
                    append(stringResource(R.string.avatar_supported_formats_desc))
                    append("\n\n")

                    withStyle(style = SpanStyle(color = primaryColor, fontWeight = FontWeight.Bold)) {
                        append(stringResource(R.string.avatar_import_methods_title))
                    }
                    append("\n")
                    append(stringResource(R.string.avatar_import_methods_desc))
                    append("\n\n")

                    withStyle(style = SpanStyle(color = primaryColor, fontWeight = FontWeight.Bold)) {
                        append(stringResource(R.string.making_models))
                    }
                    append("\n")
                    append(stringResource(R.string.making_models_desc_general))
                    append("\n\n")

                    withStyle(style = SpanStyle(color = primaryColor, fontWeight = FontWeight.Bold)) {
                        append(stringResource(R.string.exporting_files))
                    }
                    append("\n")
                    append(stringResource(R.string.exporting_files_desc_general))
                    append("\n\n")

                    withStyle(style = SpanStyle(color = primaryColor, fontWeight = FontWeight.Bold)) {
                        append(stringResource(R.string.configuring_interaction))
                    }
                    append("\n")
                    append(stringResource(R.string.configuring_interaction_desc))
                    append("\n\n")

                    withStyle(style = SpanStyle(color = primaryColor, fontWeight = FontWeight.Bold)) {
                        append(stringResource(R.string.packaging_and_importing))
                    }
                    append("\n")
                    append(stringResource(R.string.packaging_and_importing_desc))
                }

                Text(
                    text = annotatedString,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = MaterialTheme.typography.bodyLarge.lineHeight,
                    modifier = Modifier.padding(top = 4.dp)
                )

                Spacer(modifier = Modifier.height(8.dp))

                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f),
                    shape = KiyoriUiShapes.control
                ) {
                    Text(
                        text = stringResource(R.string.dragonbones_important_tip),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(all = 8.dp)
                    )
                }

                openLinkError?.let { errorMessage ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { openExternalUrl(oldEditorUrl) },
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.download_old_editor))
                    }
                    Button(
                        onClick = { openExternalUrl(newEditorUrl) },
                        shape = KiyoriUiShapes.control,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(stringResource(R.string.visit_online_editor))
                    }
                }
            }
        }
    }
}
