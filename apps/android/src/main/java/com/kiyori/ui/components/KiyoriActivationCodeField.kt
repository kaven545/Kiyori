package com.kiyori.ui.components

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kiyori.capability.entitlement.KiyoriActivationCodeFormatter
import com.kiyori.design.theme.KiyoriMotion
import com.kiyori.design.theme.rememberKiyoriReducedMotion
import com.kiyori.design.theme.rememberKiyoriUiTokens

/**
 * 企业级激活码输入框。
 *
 * 复用全应用唯一 `KiyoriOutlinedTextField` 骨架，内置：
 * - 自动大写与全角/长连字符规范化；
 * - 一键从剪贴板智能提取（支持从聊天或邮件整段文本中识别标准卡密）；
 * - 实时格式合法性动态视觉反馈。
 */
@Composable
internal fun KiyoriActivationCodeField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    pasteContentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isError: Boolean = false,
    supportingText: String? = null,
    imeAction: ImeAction = ImeAction.Done,
    onDone: (() -> Unit)? = null,
    onPasteResult: ((found: Boolean) -> Unit)? = null,
) {
    val context = LocalContext.current
    val tokens = rememberKiyoriUiTokens()
    val reducedMotion = rememberKiyoriReducedMotion()
    val valid = KiyoriActivationCodeFormatter.isValidFormat(value)

    KiyoriOutlinedTextField(
        value = value,
        onValueChange = { raw ->
            onValueChange(KiyoriActivationCodeFormatter.normalize(raw))
        },
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        leadingIcon = {
            Icon(
                imageVector = Icons.Outlined.Key,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
        },
        trailingIcon = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                AnimatedContent(
                    targetState = valid,
                    transitionSpec = { KiyoriMotion.badgeContentTransform(reducedMotion) },
                    label = "activationCodeValidIcon",
                ) { isValid ->
                    if (isValid) {
                        Icon(
                            imageVector = Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = tokens.colors.success,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                IconButton(
                    enabled = enabled,
                    onClick = {
                        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val rawClip = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                        val extracted = KiyoriActivationCodeFormatter.extractFromClipboard(rawClip)
                        if (extracted != null) {
                            onValueChange(extracted)
                            onPasteResult?.invoke(true)
                        } else if (!rawClip.isNullOrBlank()) {
                            onValueChange(KiyoriActivationCodeFormatter.normalize(rawClip))
                            onPasteResult?.invoke(false)
                        } else {
                            onPasteResult?.invoke(false)
                        }
                    },
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentPaste,
                        contentDescription = pasteContentDescription,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        },
        supportingText = supportingText?.let { text -> { Text(text) } },
        isError = isError,
        enabled = enabled,
        singleLine = true,
        keyboardOptions =
            KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters,
                autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii,
                imeAction = imeAction,
            ),
        keyboardActions =
            KeyboardActions(
                onDone = { onDone?.invoke() },
            ),
        textStyle = MaterialTheme.typography.bodyLarge,
        modifier = modifier.fillMaxWidth(),
    )
}
