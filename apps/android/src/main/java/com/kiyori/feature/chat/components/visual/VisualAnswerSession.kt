package com.kiyori.feature.chat.components.visual

import androidx.compose.runtime.*
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualAnswerGeometryEngine
import com.kiyori.runtime.extensions.plugins.visualanswer.VisualBody
import com.kiyori.ui.common.markdown.XmlRenderHostContext

/** Owned by the chat surface, outside Markdown's stream/static key. Never retain a View or Context. */
internal class VisualAnswerSessions {
    private data class Key(val host: XmlRenderHostContext?, val occurrence: Int, val index: Int, val content: String)
    private val entries = object : LinkedHashMap<Key, VisualAnswerSession>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, VisualAnswerSession>) = size > 48
    }

    fun session(host: XmlRenderHostContext?, occurrence: Int, index: Int, content: String, body: VisualBody?) =
        entries.getOrPut(Key(host, occurrence, index, content)) { VisualAnswerSession(body) }
}

internal val LocalVisualInteractionStart = staticCompositionLocalOf<() -> Unit> { {} }
internal val LocalVisualSessions = staticCompositionLocalOf<VisualAnswerSessions?> { null }
internal val LocalMessageOccurrence = compositionLocalOf { 0 }
internal val LocalVisualSession = staticCompositionLocalOf<VisualAnswerSession> { error("Missing visual session") }

internal class VisualAnswerSession(body: VisualBody?) {
    var dataVisible by mutableStateOf(false)
    var fullScreen by mutableStateOf(false)
    var page by mutableIntStateOf(0)
    val selected = mutableIntStateOf(if (body is VisualBody.LineChart) body.xLabels.lastIndex else 0)
    val column = mutableIntStateOf(0)
    val hidden = mutableStateListOf<Int>()
    val checked = mutableStateMapOf<String, Boolean>()
    val expanded = mutableStateMapOf<Int, Boolean>()
    val inputs = mutableStateMapOf<String, Double>()
    val node = mutableStateOf((body as? VisualBody.Graph)?.nodes?.last()?.id.orEmpty())
    private val spans = (body as? VisualBody.Timeline)?.spans.orEmpty()
    val taskIndex = mutableIntStateOf(spans.indices.maxByOrNull { spans[it].duration } ?: 0)
    private val durations = spans.map { mutableDoubleStateOf(it.duration) }
    private val fallbackDuration = mutableDoubleStateOf(0.0)
    val duration get() = durations.getOrNull(taskIndex.intValue) ?: fallbackDuration
    fun timelineDurations() = durations.map { it.doubleValue }
    fun resetTimeline() {
        spans.forEachIndexed { index, span -> durations[index].doubleValue = span.duration }
    }
    val coldMl = mutableDoubleStateOf((body as? VisualBody.WeightedMixCalculator)?.coldMl ?: 0.0)
    val hotMl = mutableDoubleStateOf((body as? VisualBody.WeightedMixCalculator)?.hotMl ?: 0.0)
    val coldC = mutableDoubleStateOf((body as? VisualBody.WeightedMixCalculator)?.coldC ?: 0.0)
    val hotC = mutableDoubleStateOf((body as? VisualBody.WeightedMixCalculator)?.hotC ?: 0.0)
    val normal = mutableStateOf((body as? VisualBody.CubeSliceGeometry)?.normalMode ?: VisualAnswerGeometryEngine.CubeNormalMode.FACE)
    val offset = mutableDoubleStateOf((body as? VisualBody.CubeSliceGeometry)?.offset ?: 0.0)
    val yaw = mutableDoubleStateOf((body as? VisualBody.CubeSliceGeometry)?.yawDeg ?: 0.0)
    val pitch = mutableDoubleStateOf(24.0)
    val walls = mutableStateOf((body as? VisualBody.GridPathfinder)?.walls.orEmpty())
    var widgetState: String = "null"

    init {
        when (body) {
            is VisualBody.ChecklistCard -> body.items.forEach { checked[it.id] = it.initialChecked }
            is VisualBody.ReviewPrototype -> body.tabs.forEachIndexed { tabIndex, tab ->
                tab.items.forEachIndexed { itemIndex, item ->
                    checked[reviewItemKey(tabIndex, itemIndex)] = item.initialVerified
                }
            }
            is VisualBody.FormulaCalculator -> body.inputs.forEach { inputs[it.id] = it.defaultValue }
            else -> Unit
        }
    }
}

internal fun VisualAnswerSession.currentBody(body: VisualBody): VisualBody = when (body) {
    is VisualBody.ChecklistCard -> body.copy(items = body.items.map { it.copy(initialChecked = checked[it.id] ?: it.initialChecked) })
    is VisualBody.ReviewPrototype -> body.copy(tabs = body.tabs.mapIndexed { tabIndex, tab ->
        tab.copy(items = tab.items.mapIndexed { itemIndex, item ->
            item.copy(initialVerified = checked[reviewItemKey(tabIndex, itemIndex)] ?: item.initialVerified)
        })
    })
    is VisualBody.FormulaCalculator -> body.copy(inputs = body.inputs.map { it.copy(defaultValue = inputs[it.id] ?: it.defaultValue) })
    is VisualBody.WeightedMixCalculator -> body.copy(coldMl = coldMl.doubleValue, hotMl = hotMl.doubleValue,
        coldC = coldC.doubleValue, hotC = hotC.doubleValue)
    is VisualBody.CubeSliceGeometry -> body.copy(normalMode = normal.value, offset = offset.doubleValue, yawDeg = yaw.doubleValue)
    is VisualBody.Timeline -> body.adjusted(timelineDurations())
    is VisualBody.GridPathfinder -> body.copy(walls = walls.value)
    else -> body
}
