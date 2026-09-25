package com.ai.assistance.operit.ui.features.documents

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal val documentNovelInfoLabels = listOf("无", "书名", "章节名", "时间", "电量", "全书进度", "章节序号", "时间与电量")

@Composable
internal fun documentNovelInfoHeight(style: DocumentNovelStyle, header: Boolean): androidx.compose.ui.unit.Dp {
    val textHeight = with(LocalDensity.current) { MaterialTheme.typography.labelSmall.lineHeight.toDp() }
    val info = style.info
    return maxOf(20.dp, textHeight) + (if (header) info.headerTop + info.headerBottom else info.footerTop + info.footerBottom).dp +
        if (if (header) info.headerLine else info.footerLine) 1.dp else 0.dp
}

internal data class DocumentNovelInfoStyle(
    val headerMode: Int = 0, val footerMode: Int = 1,
    val headerLeft: Int = 3, val headerMiddle: Int = 0, val headerRight: Int = 4,
    val footerLeft: Int = 2, val footerMiddle: Int = 5, val footerRight: Int = 6,
    val headerTop: Int = 0, val headerBottom: Int = 0, val headerStart: Int = 16, val headerEnd: Int = 16,
    val footerTop: Int = 0, val footerBottom: Int = 0, val footerStart: Int = 16, val footerEnd: Int = 16,
    val headerLine: Boolean = false, val footerLine: Boolean = false,
    val color: Long? = null, val dividerColor: Long? = null,
) {
    fun headerVisible(style: DocumentNovelStyle) = style.showInfo && (headerMode == 1 || headerMode == 0 && style.hideStatusBar)
    fun footerVisible(style: DocumentNovelStyle) = style.showInfo && footerMode != 2
    fun height(header: Boolean) = 20 + if (header) headerTop + headerBottom else footerTop + footerBottom
    fun json() = JSONObject().apply {
        put("headerMode", headerMode); put("footerMode", footerMode)
        put("headerLeft", headerLeft); put("headerMiddle", headerMiddle); put("headerRight", headerRight)
        put("footerLeft", footerLeft); put("footerMiddle", footerMiddle); put("footerRight", footerRight)
        put("headerTop", headerTop); put("headerBottom", headerBottom); put("headerStart", headerStart); put("headerEnd", headerEnd)
        put("footerTop", footerTop); put("footerBottom", footerBottom); put("footerStart", footerStart); put("footerEnd", footerEnd)
        put("headerLine", headerLine); put("footerLine", footerLine); put("color", color); put("dividerColor", dividerColor)
    }
    companion object {
        fun fromJson(json: JSONObject?): DocumentNovelInfoStyle {
            if (json == null) return DocumentNovelInfoStyle()
            fun number(key: String, default: Int, max: Int) = json.optInt(key, default).coerceIn(0, max)
            return DocumentNovelInfoStyle(number("headerMode", 0, 2), number("footerMode", 1, 2),
                number("headerLeft", 3, 7), number("headerMiddle", 0, 7), number("headerRight", 4, 7),
                number("footerLeft", 2, 7), number("footerMiddle", 5, 7), number("footerRight", 6, 7),
                number("headerTop", 0, 100), number("headerBottom", 0, 100), number("headerStart", 16, 100), number("headerEnd", 16, 100),
                number("footerTop", 0, 100), number("footerBottom", 0, 100), number("footerStart", 16, 100), number("footerEnd", 16, 100),
                json.optBoolean("headerLine"), json.optBoolean("footerLine"),
                if (json.has("color") && !json.isNull("color")) json.getLong("color") else null,
                if (json.has("dividerColor") && !json.isNull("dividerColor")) json.getLong("dividerColor") else null)
        }
    }
}

@Composable
internal fun DocumentNovelInfoRow(style: DocumentNovelStyle, header: Boolean, book: String, chapter: String,
    progress: Int, chapterNumber: String) {
    val info = style.info
    val context = LocalContext.current
    var instant by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var battery by remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        fun update(intent: Intent?) {
            instant = System.currentTimeMillis()
            if (intent?.action == Intent.ACTION_BATTERY_CHANGED) battery =
                (intent.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)).coerceIn(0, 100)
        }
        val receiver = object : BroadcastReceiver() { override fun onReceive(context: Context?, intent: Intent?) = update(intent) }
        update(context.registerReceiver(receiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_BATTERY_CHANGED)
        }))
        onDispose { context.unregisterReceiver(receiver) }
    }
    val time = remember(instant) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(instant)) }
    val values = listOf("", book, chapter, time, "$battery%", "$progress%", chapterNumber, "$time $battery%")
    val fields = if (header) listOf(info.headerLeft, info.headerMiddle, info.headerRight) else listOf(info.footerLeft, info.footerMiddle, info.footerRight)
    val line = if (header) info.headerLine else info.footerLine
    val paper = style.colors()
    val color = Color(info.color ?: paper.secondary)
    Column(Modifier.fillMaxWidth().padding(start = (if (header) info.headerStart else info.footerStart).dp,
        end = (if (header) info.headerEnd else info.footerEnd).dp,
        top = (if (header) info.headerTop else info.footerTop).dp, bottom = (if (header) info.headerBottom else info.footerBottom).dp)) {
        if (line && !header) HorizontalDivider(color = Color(info.dividerColor ?: paper.secondary).copy(alpha = .35f))
        val textHeight = with(LocalDensity.current) { MaterialTheme.typography.labelSmall.lineHeight.toDp() }
        Row(Modifier.fillMaxWidth().heightIn(min = maxOf(20.dp, textHeight)), verticalAlignment = Alignment.CenterVertically) {
            fields.forEachIndexed { index, field -> Text(values[field], Modifier.weight(if (field == 2 || field == 1) 2f else 1f),
                color = color, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                textAlign = when (index) { 0 -> TextAlign.Start; 1 -> TextAlign.Center; else -> TextAlign.End }) }
        }
        if (line && header) HorizontalDivider(color = Color(info.dividerColor ?: paper.secondary).copy(alpha = .35f))
    }
}

@Composable
internal fun DocumentNovelInfoChoices(style: DocumentNovelStyle, change: (DocumentNovelStyle) -> Unit) {
    var field by remember { mutableStateOf<String?>(null) }
    val info = style.info
    listOf("页眉" to true, "页脚" to false).forEach { (label, header) ->
        Text(label, style = MaterialTheme.typography.titleSmall)
        val mode = if (header) info.headerMode else info.footerMode
        val modes = if (header) listOf("隐藏状态栏时显示", "显示", "隐藏") else listOf("显示", "显示", "隐藏")
        Row { modes.forEachIndexed { index, name -> if (header || index != 0)
            TextButton({ change(style.copy(info = if (header) info.copy(headerMode = index) else info.copy(footerMode = index))) }) {
                Text(name, color = if (mode == index) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
            }
        } }
        val fields = if (header) listOf(info.headerLeft, info.headerMiddle, info.headerRight) else listOf(info.footerLeft, info.footerMiddle, info.footerRight)
        Row(Modifier.fillMaxWidth()) { fields.forEachIndexed { index, value ->
            TextButton({ field = "$label$index" }, modifier = Modifier.weight(1f)) { Text(documentNovelInfoLabels[value], maxLines = 1) }
        } }
    }
    field?.let { selected -> AlertDialog(onDismissRequest = { field = null }, title = { Text("阅读信息") },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            documentNovelInfoLabels.forEachIndexed { value, label -> TextButton({
                val changed = when (selected) {
                    "页眉0" -> info.copy(headerLeft = value); "页眉1" -> info.copy(headerMiddle = value); "页眉2" -> info.copy(headerRight = value)
                    "页脚0" -> info.copy(footerLeft = value); "页脚1" -> info.copy(footerMiddle = value); else -> info.copy(footerRight = value)
                }
                change(style.copy(info = changed)); field = null
            }) { Text(label) } }
        } }, confirmButton = { TextButton({ field = null }) { Text("取消") } }) }
}
