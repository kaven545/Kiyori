package com.kiyori.feature.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.core.player.*
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.player.*
import com.kiyori.runtime.player.PLAYER_SPEED_MENU_OPTIONS
import com.kiyori.runtime.player.formatPlayerSpeedLabel
import com.kiyori.runtime.player.parsePlayerSpeedInput
import com.kiyori.ui.components.KiyoriOutlinedTextField

@Composable
internal fun PlayerSpeedChoices(speed: Double, onSpeed: (Double) -> Unit, onCustom: () -> Unit) {
    // 固定 36dp 视觉行没有 Material 按钮额外的外部热区，父列表不再重复增加行间空隙。
    Column {
        PLAYER_SPEED_MENU_OPTIONS.forEach { candidate ->
            val active = candidate == speed
            Row(Modifier.fillMaxWidth().heightIn(min = 36.dp).clip(KiyoriUiShapes.small)
                .background(if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else Color.Transparent)
                .semantics { selected = active }
                .clickable(role = Role.RadioButton) { onSpeed(candidate) }.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(formatPlayerSpeedLabel(candidate), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                if (active) Icon(Icons.Outlined.Check, "当前速度", Modifier.size(18.dp), tint = Color.White)
            }
        }
    }
    PlayerPanelAction("自定义倍速", "0.00x–3.00x · 最多两位小数", Icons.Outlined.Edit, onClick = onCustom)
}

@Composable
internal fun PlayerCustomSpeedContent(speed: Double, onConfirm: (Double) -> Unit) {
    var input by remember { mutableStateOf(formatPlayerSpeedLabel(speed).removeSuffix("x")) }
    val parsed = parsePlayerSpeedInput(input)
    KiyoriOutlinedTextField(input, { if (it.length <= 4) input = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("播放倍速") }, suffix = { Text("x") }, isError = input.isNotBlank() && parsed == null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        supportingText = { Text(if (input.isNotBlank() && parsed == null) "请输入 0.00–3.00，最多两位小数" else "0.00x 暂停播放；恢复时沿用原倍速") })
    Button({ parsed?.let(onConfirm) }, Modifier.fillMaxWidth(), enabled = parsed != null) { Text("应用") }
}
