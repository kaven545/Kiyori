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
    val task = mutableStateOf((body as? VisualBody.Timeline)?.spans?.maxByOrNull { it.duration }?.label.orEmpty())
    val duration = mutableDoubleStateOf((body as? VisualBody.Timeline)?.spans?.firstOrNull { it.label == task.value }?.duration ?: 0.0)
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
            is VisualBody.ReviewPrototype -> body.tabs.flatMap { it.items }.forEach { checked[it.id] = it.initialVerified }
            is VisualBody.FormulaCalculator -> body.inputs.forEach { inputs[it.id] = it.defaultValue }
            else -> Unit
        }
    }
}

internal fun VisualAnswerSession.currentBody(body: VisualBody): VisualBody = when (body) {
    is VisualBody.ChecklistCard -> body.copy(items = body.items.map { it.copy(initialChecked = checked.getValue(it.id)) })
    is VisualBody.ReviewPrototype -> body.copy(tabs = body.tabs.map { tab ->
        tab.copy(items = tab.items.map { it.copy(initialVerified = checked.getValue(it.id)) })
    })
    is VisualBody.FormulaCalculator -> body.copy(inputs = body.inputs.map { it.copy(defaultValue = inputs.getValue(it.id)) })
    is VisualBody.WeightedMixCalculator -> body.copy(coldMl = coldMl.doubleValue, hotMl = hotMl.doubleValue,
        coldC = coldC.doubleValue, hotC = hotC.doubleValue)
    is VisualBody.CubeSliceGeometry -> body.copy(normalMode = normal.value, offset = offset.doubleValue, yawDeg = yaw.doubleValue)
    is VisualBody.Timeline -> body.adjusted(task.value, duration.doubleValue)
    is VisualBody.GridPathfinder -> body.copy(walls = walls.value)
    else -> body
}

/** Without dependency metadata only shift a contiguous chain. Parallel spans and explicit gaps keep their anchors. */
internal fun VisualBody.Timeline.adjusted(label: String, duration: Double): VisualBody.Timeline {
    if (spans.none { it.label == label && it.duration != duration }) return this
    val ends = mutableMapOf<String?, Pair<Double, Double>>()
    return copy(spans = spans.map { span ->
        val previous = ends[span.lane]
        val start = if (previous != null && kotlin.math.abs(span.start - previous.first) < 1e-7) previous.second else span.start
        val length = if (span.label == label) duration else span.duration
        ends[span.lane] = (span.start + span.duration) to (start + length)
        span.copy(start = start, duration = length)
    })
}
