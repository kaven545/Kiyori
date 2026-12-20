package com.kiyori.runtime.extensions.plugins.visualanswer

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONException
import org.json.JSONTokener

/**
 * Strict bounded v1 schema models and validator for `kiyori-viz` fenced blocks.
 *
 * Security & correctness invariants (§11.1 - §11.2):
 * - Maximum block size: 48 KiB UTF-8.
 * - Maximum JSON nesting depth: 8.
 * - Maximum series: 6; total points: 1,200; matrix: 32x32; timeline spans: 128;
 *   graph nodes: 40 / edges: 100; grid: 24x24.
 * - Rejects non-finite numbers (NaN/Infinity), mismatched dimensions, unknown versions,
 *   and malformed payloads explicitly (never silently drops or fabricates data).
 */
enum class VisualBasis(val wireName: String, val zhLabel: String) {
    USER("user", "用户数据"),
    EVIDENCE("evidence", "依据来源"),
    DERIVED("derived", "推导计算"),
    SIMULATED("simulated", "模拟数据"),
    ILLUSTRATIVE("illustrative", "示意数据");

    companion object {
        fun fromWire(raw: String?): VisualBasis =
            entries.firstOrNull { it.wireName.equals(raw?.trim(), ignoreCase = true) } ?: ILLUSTRATIVE
    }
}

sealed interface VisualAnswerParseOutcome {
    data class Ready(val spec: VisualAnswerSpec) : VisualAnswerParseOutcome
    data class UnsupportedVersion(val version: Int) : VisualAnswerParseOutcome
    data class Invalid(val reason: String) : VisualAnswerParseOutcome
}

data class VisualAnswerSpec(
    val version: Int,
    val id: String,
    val title: String,
    val summary: String,
    val basis: VisualBasis,
    val body: VisualBody,
)

sealed interface VisualBody {
    data class BarChart(
        val labels: List<String>,
        val unit: String,
        val series: List<NamedSeries>,
    ) : VisualBody

    data class LineChart(
        val xLabels: List<String>,
        val xNumeric: List<Double>?,
        val xUnit: String,
        val unit: String,
        val series: List<NullableNamedSeries>,
    ) : VisualBody

    data class PieChart(
        val unit: String,
        val slices: List<PieSlice>,
        val isDonut: Boolean = true,
    ) : VisualBody

    data class ScatterPlot(
        val xUnit: String,
        val yUnit: String,
        val points: List<ScatterPoint>,
    ) : VisualBody

    data class Heatmap(
        val rows: List<String>,
        val columns: List<String>,
        val unit: String,
        val values: List<List<Double?>>,
    ) : VisualBody

    data class Timeline(
        val unit: String,
        val spans: List<TimelineSpan>,
        val steps: List<TimelineStepItem>,
    ) : VisualBody

    data class Graph(
        val nodes: List<GraphNode>,
        val edges: List<GraphEdge>,
    ) : VisualBody

    data class WeightedMixCalculator(
        val coldMl: Double,
        val hotMl: Double,
        val coldC: Double,
        val hotC: Double,
    ) : VisualBody

    data class FormulaCalculator(
        val inputs: List<CalculatorInputSpec>,
        val outputs: List<CalculatorOutputSpec>,
    ) : VisualBody

    data class CubeSliceGeometry(
        val edgeCm: Double,
        val normalMode: VisualAnswerGeometryEngine.CubeNormalMode,
        val offset: Double,
        val yawDeg: Double,
    ) : VisualBody

    data class GridPathfinder(
        val rows: Int,
        val cols: Int,
        val start: VisualAnswerGeometryEngine.GridCell,
        val end: VisualAnswerGeometryEngine.GridCell,
        val walls: Set<VisualAnswerGeometryEngine.GridCell>,
    ) : VisualBody

    data class MetricsGrid(
        val items: List<MetricItem>,
    ) : VisualBody

    data class ComparisonMatrix(
        val columns: List<String>,
        val recommendedColumn: Int?,
        val rows: List<ComparisonRow>,
        val verdict: String?,
    ) : VisualBody

    data class TradeoffCard(
        val pros: List<String>,
        val cons: List<String>,
        val verdict: String?,
    ) : VisualBody

    data class ChecklistCard(
        val items: List<ChecklistItem>,
    ) : VisualBody

    data class CalloutCard(
        val tone: String,
        val body: String,
    ) : VisualBody

    data class ReviewPrototype(
        val breadcrumb: String,
        val statusBadge: String,
        val tabs: List<ReviewTabSpec>,
        val actionLabel: String,
    ) : VisualBody
}

data class ReviewTabSpec(
    val id: String,
    val label: String,
    val items: List<ReviewCardItem>,
)

data class ReviewCardItem(
    val id: String,
    val title: String,
    val statusLabel: String,
    val entries: List<ReviewCompareEntry>,
    val initialVerified: Boolean,
)

data class ReviewCompareEntry(
    val badge: String,
    val source: String,
    val content: String,
)

data class NamedSeries(val name: String, val values: List<Double>)
data class NullableNamedSeries(val name: String, val values: List<Double?>)
data class PieSlice(val label: String, val value: Double)
data class ScatterPoint(val x: Double, val y: Double, val label: String)
data class TimelineSpan(val id: String, val label: String, val start: Double, val duration: Double, val lane: String?)
data class TimelineStepItem(val badge: String, val title: String, val subtitle: String, val detail: String, val status: String)
data class GraphNode(val id: String, val label: String)
data class GraphEdge(
    val from: String,
    val to: String,
    val label: String,
    val directed: Boolean,
    val style: String = "",
)
data class CalculatorInputSpec(
    val id: String,
    val label: String,
    val min: Double,
    val max: Double,
    val step: Double,
    val defaultValue: Double,
    val unit: String,
)
data class CalculatorOutputSpec(
    val label: String,
    val expr: String,
    val unit: String,
    val decimals: Int = 2,
)
data class MetricItem(val label: String, val value: String, val delta: String?, val tone: String)
data class ComparisonRow(val metric: String, val values: List<String>)
data class ChecklistItem(val id: String, val label: String, val initialChecked: Boolean)

object VisualAnswerParser {
    const val MAX_BLOCK_BYTES = 48 * 1024
    const val MAX_JSON_DEPTH = 8
    const val MAX_SERIES = 6
    const val MAX_TOTAL_POINTS = 1200
    const val MAX_MATRIX_DIM = 32
    const val MAX_TIMELINE_SPANS = 128
    const val MAX_GRAPH_NODES = 40
    const val MAX_GRAPH_EDGES = 100
    const val MAX_GRID_DIM = 24

    private val idPattern = Regex("""^[A-Za-z0-9_-]{1,48}$""")

    fun parse(rawJson: String): VisualAnswerParseOutcome {
        if (rawJson.length > MAX_BLOCK_BYTES || rawJson.toByteArray(Charsets.UTF_8).size > MAX_BLOCK_BYTES) {
            return VisualAnswerParseOutcome.Invalid("图表数据超过 48 KiB 上限")
        }
        val trimmed = rawJson.trim()
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            return VisualAnswerParseOutcome.Invalid("图表声明不是完整 JSON 对象")
        }
        if (estimateNestingDepth(trimmed) > MAX_JSON_DEPTH) {
            return VisualAnswerParseOutcome.Invalid("图表数据嵌套深度超过上限")
        }

        val root =
            try {
                val reader = JSONTokener(trimmed)
                val result = reader.nextValue()
                if (result !is JSONObject || reader.nextClean() != '\u0000' || '\u0000' in trimmed) {
                    return VisualAnswerParseOutcome.Invalid("图表声明必须是单个 JSON 对象")
                }
                result
            } catch (_: JSONException) {
                return VisualAnswerParseOutcome.Invalid("图表 JSON 格式不完整")
            }

        val version = if (root.has("v")) {
            exactInt(root.opt("v")) ?: return VisualAnswerParseOutcome.Invalid("图表版本必须是整数")
        } else 1
        if (version != 1) {
            return VisualAnswerParseOutcome.UnsupportedVersion(version)
        }

        val id = root.optString("id", "viz_1").trim().ifEmpty { "viz_1" }
        val safeId = if (idPattern.matches(id)) id else "viz_${id.hashCode().ushr(1)}"
        val kind = root.optString("kind", "").trim().lowercase()
        if (kind.isEmpty()) {
            return VisualAnswerParseOutcome.Invalid("缺少图表类型 kind")
        }
        val title = root.optString("title", "").trim().take(60)
        if (title.isEmpty()) {
            return VisualAnswerParseOutcome.Invalid("缺少图表标题 title")
        }
        val summary = root.optString("summary", "").trim().take(240)
        val basis = VisualBasis.fromWire(root.optString("basis", "illustrative"))
        // 已生成的对比矩阵可能把整组字段直接写在根对象。两种结构共用行列校验，
        // 显式 data 始终独立解析，避免从外层拼接出一张内容不一致的表。
        val data = when {
            root.has("data") -> root.optJSONObject("data")
            kind == "comparison" && root.optJSONArray("columns") != null && root.optJSONArray("rows") != null -> root
            else -> null
        } ?: return VisualAnswerParseOutcome.Invalid("缺少 data 对象")

        val body =
            try {
                when (kind) {
                    "bar" -> parseBar(data)
                    "line" -> parseLine(data)
                    "pie", "donut" -> parsePie(data, isDonut = kind != "pie")
                    "scatter" -> parseScatter(data)
                    "heatmap" -> parseHeatmap(data)
                    "timeline" -> parseTimeline(data)
                    "graph" -> parseGraph(data)
                    "calculator" -> parseCalculator(data)
                    "geometry" -> parseGeometry(data)
                    "grid" -> parseGrid(data)
                    "metrics" -> parseMetrics(data)
                    "comparison" -> parseComparison(data)
                    "tradeoff" -> parseTradeoff(data)
                    "checklist" -> parseChecklist(data)
                    "callout" -> parseCallout(data, fallbackSummary = summary)
                    "review", "prototype" -> parseReviewPrototype(data)
                    else -> return VisualAnswerParseOutcome.Invalid("不支持的图表类型: $kind")
                }
            } catch (e: IllegalArgumentException) {
                return VisualAnswerParseOutcome.Invalid(e.message ?: "图表字段校验失败")
            } catch (_: Throwable) {
                return VisualAnswerParseOutcome.Invalid("图表数据解析失败")
            }

        return VisualAnswerParseOutcome.Ready(
            VisualAnswerSpec(
                version = version,
                id = safeId,
                title = title,
                summary = summary,
                basis = basis,
                body = body,
            )
        )
    }

    private fun parseBar(data: JSONObject): VisualBody.BarChart {
        val labelsArr = data.optJSONArray("labels") ?: throw IllegalArgumentException("bar 缺少 labels")
        val seriesArr = data.optJSONArray("series") ?: throw IllegalArgumentException("bar 缺少 series")
        val unit = data.optString("unit", "").trim().take(24)
        require(labelsArr.length() in 1..MAX_TOTAL_POINTS) { "bar labels 数量超限" }
        require(seriesArr.length() in 1..MAX_SERIES) { "bar series 数量超限" }
        require(labelsArr.length() * seriesArr.length() <= MAX_TOTAL_POINTS) { "bar 数据点总数超限" }

        val labels = (0 until labelsArr.length()).map { labelsArr.optString(it, "").trim().take(80) }
        val series =
            (0 until seriesArr.length()).map { sIdx ->
                val obj = seriesArr.optJSONObject(sIdx) ?: throw IllegalArgumentException("series 项格式错误")
                val name = obj.optString("name", "系列 ${sIdx + 1}").trim().take(48)
                val vals = obj.optJSONArray("values") ?: throw IllegalArgumentException("series 缺少 values")
                require(vals.length() == labels.size) { "bar series 长度与 labels 不一致" }
                val nums = (0 until vals.length()).map { readFiniteDouble(vals, it) }
                NamedSeries(name, nums)
            }
        return VisualBody.BarChart(labels = labels, unit = unit, series = series)
    }

    private fun parseLine(data: JSONObject): VisualBody.LineChart {
        val xArr = data.optJSONArray("x") ?: throw IllegalArgumentException("line 缺少 x")
        val seriesArr = data.optJSONArray("series") ?: throw IllegalArgumentException("line 缺少 series")
        val xUnit = data.optString("xUnit", "").trim().take(24)
        val unit = data.optString("unit", "").trim().take(24)
        require(xArr.length() in 1..MAX_TOTAL_POINTS) { "line x 数量超限" }
        require(seriesArr.length() in 1..MAX_SERIES) { "line series 数量超限" }
        require(xArr.length() * seriesArr.length() <= MAX_TOTAL_POINTS) { "line 数据点总数超限" }

        val xLabels = ArrayList<String>(xArr.length())
        val xNums = ArrayList<Double>(xArr.length())
        var allNumeric = true
        for (i in 0 until xArr.length()) {
            val raw = xArr.opt(i)
            val d = (raw as? Number)?.toDouble() ?: raw?.toString()?.toDoubleOrNull()
            if (d != null && d.isFinite()) {
                xNums += d
                xLabels += formatCompactNumber(d)
            } else {
                allNumeric = false
                xLabels += raw?.toString()?.trim()?.take(40).orEmpty()
            }
        }
        val strictlyIncreasingNumeric =
            if (allNumeric && xNums.size == xLabels.size) {
                var ok = true
                for (i in 1 until xNums.size) {
                    if (xNums[i] <= xNums[i - 1]) {
                        ok = false
                        break
                    }
                }
                if (ok) xNums else null
            } else {
                null
            }

        val series =
            (0 until seriesArr.length()).map { sIdx ->
                val obj = seriesArr.optJSONObject(sIdx) ?: throw IllegalArgumentException("line series 格式错误")
                val name = obj.optString("name", "系列 ${sIdx + 1}").trim().take(48)
                val vals = obj.optJSONArray("values") ?: throw IllegalArgumentException("line series 缺少 values")
                require(vals.length() == xLabels.size) { "line series 长度与 x 不一致" }
                val nums =
                    (0 until vals.length()).map { idx ->
                        if (vals.isNull(idx)) null else readFiniteDouble(vals, idx)
                    }
                NullableNamedSeries(name, nums)
            }
        return VisualBody.LineChart(
            xLabels = xLabels,
            xNumeric = strictlyIncreasingNumeric,
            xUnit = xUnit,
            unit = unit,
            series = series,
        )
    }

    private fun parsePie(data: JSONObject, isDonut: Boolean): VisualBody.PieChart {
        val unit = data.optString("unit", "").trim().take(24)
        val slicesArr = data.optJSONArray("slices") ?: data.optJSONArray("items")
            ?: throw IllegalArgumentException("pie 缺少 slices")
        require(slicesArr.length() in 1..12) { "pie 分片数量应在 1..12" }
        val slices =
            (0 until slicesArr.length()).map { idx ->
                val obj = slicesArr.optJSONObject(idx) ?: throw IllegalArgumentException("pie 分片格式错误")
                val label = obj.optString("label", obj.optString("name", "")).trim().take(48)
                val value = obj.optDouble("value", Double.NaN)
                require(label.isNotEmpty() && value.isFinite() && value >= 0.0) { "pie 数值非法" }
                PieSlice(label, value)
            }
        val total = slices.sumOf { it.value }
        require(total.isFinite() && total > 0.0) { "pie 总和必须是有限正数" }
        return VisualBody.PieChart(unit = unit, slices = slices, isDonut = isDonut)
    }

    private fun parseScatter(data: JSONObject): VisualBody.ScatterPlot {
        val xUnit = data.optString("xUnit", "").trim().take(24)
        val yUnit = data.optString("yUnit", "").trim().take(24)
        val pointsArr = data.optJSONArray("points") ?: throw IllegalArgumentException("scatter 缺少 points")
        require(pointsArr.length() in 1..MAX_TOTAL_POINTS) { "scatter 点数超限" }
        val points =
            (0 until pointsArr.length()).map { idx ->
                val obj = pointsArr.optJSONObject(idx) ?: throw IllegalArgumentException("scatter 点格式错误")
                val x = obj.optDouble("x", Double.NaN)
                val y = obj.optDouble("y", Double.NaN)
                require(x.isFinite() && y.isFinite()) { "scatter 坐标非有限数" }
                val label = obj.optString("label", "#${idx + 1}").trim().take(40)
                ScatterPoint(x, y, label)
            }
        return VisualBody.ScatterPlot(xUnit, yUnit, points)
    }

    private fun parseHeatmap(data: JSONObject): VisualBody.Heatmap {
        val rowsArr = data.optJSONArray("rows") ?: throw IllegalArgumentException("heatmap 缺少 rows")
        val colsArr = data.optJSONArray("columns") ?: throw IllegalArgumentException("heatmap 缺少 columns")
        val valsArr = data.optJSONArray("values") ?: throw IllegalArgumentException("heatmap 缺少 values")
        val unit = data.optString("unit", "").trim().take(24)
        require(rowsArr.length() in 1..MAX_MATRIX_DIM) { "heatmap 行数超限" }
        require(colsArr.length() in 1..MAX_MATRIX_DIM) { "heatmap 列数超限" }
        require(valsArr.length() == rowsArr.length()) { "heatmap 矩阵行数不匹配" }

        val rows = (0 until rowsArr.length()).map { rowsArr.optString(it, "").trim().take(40) }
        val cols = (0 until colsArr.length()).map { colsArr.optString(it, "").trim().take(40) }
        val matrix =
            (0 until valsArr.length()).map { r ->
                val rowArr = valsArr.optJSONArray(r) ?: throw IllegalArgumentException("heatmap 第 $r 行格式错误")
                require(rowArr.length() == cols.size) { "heatmap 矩阵列数错位" }
                (0 until rowArr.length()).map { c ->
                    if (rowArr.isNull(c)) null else readFiniteDouble(rowArr, c)
                }
            }
        return VisualBody.Heatmap(rows, cols, unit, matrix)
    }

    private fun parseTimeline(data: JSONObject): VisualBody.Timeline {
        val spansArr = data.optJSONArray("spans")
        val stepsArr = data.optJSONArray("steps")
        val unit = data.optString("unit", "ms").trim().take(16)

        if (spansArr != null && spansArr.length() > 0) {
            require(spansArr.length() <= MAX_TIMELINE_SPANS) { "timeline spans 数量超限" }
            val spans =
                (0 until spansArr.length()).map { idx ->
                    val obj = spansArr.optJSONObject(idx) ?: throw IllegalArgumentException("span 格式错误")
                    val id = obj.optString("id", "s$idx").trim().take(32).ifBlank { "s$idx" }
                    val label = obj.optString("label", id).trim().take(60).ifBlank { id }
                    val start = obj.optDouble("start", Double.NaN)
                    val duration = obj.optDouble("duration", Double.NaN)
                    require(start.isFinite() && start >= 0.0 && duration.isFinite() && duration >= 0.0 && (start + duration * 2.5).isFinite()) {
                        "timeline 区间非负校验失败"
                    }
                    val lane = obj.optString("lane", "").trim().takeIf { it.isNotEmpty() }?.take(32)
                    TimelineSpan(id, label, start, duration, lane)
                }
            // A complete chain can grow when several sliders are edited. Validate the
            // combined bound before the model ever reaches a canvas or an export.
            for (lane in spans.groupBy { it.lane }.values) {
                val latest = lane.maxOf { it.start + it.duration }
                val growth = lane.sumOf { maxOf(it.duration * 1.5, 1.0) }
                require((latest + growth).isFinite()) { "timeline 轨道调整范围超限" }
            }
            return VisualBody.Timeline(unit = unit, spans = spans, steps = emptyList())
        }

        if (stepsArr != null && stepsArr.length() > 0) {
            require(stepsArr.length() <= 32) { "timeline steps 数量超限" }
            val steps =
                (0 until stepsArr.length()).map { idx ->
                    val obj = stepsArr.optJSONObject(idx) ?: throw IllegalArgumentException("step 格式错误")
                    TimelineStepItem(
                        badge = obj.optString("badge", "${idx + 1}").trim().take(24),
                        title = obj.optString("title", "").trim().take(60),
                        subtitle = obj.optString("subtitle", "").trim().take(60),
                        detail = obj.optString("detail", "").trim().take(240),
                        status = obj.optString("status", "upcoming").trim().lowercase(),
                    )
                }
            return VisualBody.Timeline(unit = "", spans = emptyList(), steps = steps)
        }
        throw IllegalArgumentException("timeline 缺少 spans 或 steps")
    }

    private fun parseGraph(data: JSONObject): VisualBody.Graph {
        val nodesArr = data.optJSONArray("nodes") ?: throw IllegalArgumentException("graph 缺少 nodes")
        val edgesArr = data.optJSONArray("edges") ?: throw IllegalArgumentException("graph 缺少 edges")
        require(nodesArr.length() in 1..MAX_GRAPH_NODES) { "graph 节点数超限" }
        require(edgesArr.length() <= MAX_GRAPH_EDGES) { "graph 边数超限" }

        val nodes =
            (0 until nodesArr.length()).map { idx ->
                val obj = nodesArr.optJSONObject(idx) ?: throw IllegalArgumentException("node 格式错误")
                val id = obj.optString("id", "").trim().take(32)
                val label = obj.optString("label", id).trim().take(48)
                require(id.isNotEmpty()) { "graph 节点缺少 id" }
                GraphNode(id, label)
            }
        val nodeIds = nodes.mapTo(HashSet()) { it.id }
        require(nodeIds.size == nodes.size) { "graph 节点 id 重复" }
        val edges =
            (0 until edgesArr.length()).map { idx ->
                val obj = edgesArr.optJSONObject(idx) ?: throw IllegalArgumentException("edge 格式错误")
                val from = obj.optString("from", "").trim()
                val to = obj.optString("to", "").trim()
                require(from in nodeIds && to in nodeIds) { "graph 边引用了不存在的节点" }
                GraphEdge(
                    from = from,
                    to = to,
                    label = obj.optString("label", "").trim().take(40),
                    directed = obj.optBoolean("directed", true),
                    style = obj.optString("style", obj.optString("type", "")).trim().lowercase().take(16),
                )
            }
        return VisualBody.Graph(nodes, edges)
    }

    private fun parseCalculator(data: JSONObject): VisualBody {
        val template = data.optString("template", "").trim().lowercase()
        if (template == "weighted_mix_v1") {
            val coldMl = data.optDouble("coldMl", Double.NaN)
            val hotMl = data.optDouble("hotMl", Double.NaN)
            val coldC = data.optDouble("coldC", Double.NaN)
            val hotC = data.optDouble("hotC", Double.NaN)
            require(
                coldMl.isFinite() && coldMl in 10.0..1000.0 &&
                    hotMl.isFinite() && hotMl in 10.0..1000.0 &&
                    coldC.isFinite() && coldC in 0.0..100.0 &&
                    hotC.isFinite() && hotC in 0.0..100.0,
            ) { "weighted_mix_v1 参数超界" }
            return VisualBody.WeightedMixCalculator(coldMl, hotMl, coldC, hotC)
        }

        val inputsArr = data.optJSONArray("inputs") ?: throw IllegalArgumentException("calculator 缺少 template 或 inputs")
        val outputsArr = data.optJSONArray("outputs") ?: throw IllegalArgumentException("calculator 缺少 outputs")
        require(inputsArr.length() in 1..8) { "calculator 输入参数数应在 1..8" }
        require(outputsArr.length() in 1..6) { "calculator 输出指标数应在 1..6" }

        val inputs =
            (0 until inputsArr.length()).map { idx ->
                val obj = inputsArr.optJSONObject(idx) ?: throw IllegalArgumentException("input 格式错误")
                val id = obj.optString("id", "").trim()
                val label = obj.optString("label", id).trim().take(40).ifBlank { id }
                val min = obj.optDouble("min", Double.NaN)
                val max = obj.optDouble("max", Double.NaN)
                val step = obj.optDouble("step", 1.0)
                val def = obj.optDouble("default", min)
                val unit = obj.optString("unit", "").trim().take(16)
                require(id.isNotEmpty() && def.isFinite() && (max - min).isFinite() && max > min &&
                    step.isFinite() && step > 0.0 && ((max - min) / step).isFinite()) {
                    "calculator 输入范围非法"
                }
                CalculatorInputSpec(id, label, min, max, step, def.coerceIn(min, max), unit)
            }
        val defaultVars = inputs.associate { it.id to it.defaultValue }
        require(defaultVars.size == inputs.size) { "calculator 输入 id 重复" }
        val outputs =
            (0 until outputsArr.length()).map { idx ->
                val obj = outputsArr.optJSONObject(idx) ?: throw IllegalArgumentException("output 格式错误")
                val label = obj.optString("label", "").trim().take(48)
                val expr = obj.optString("expr", "").trim()
                val unit = obj.optString("unit", "").trim().take(16)
                val decimals = obj.optInt("decimals", 2).coerceIn(0, 4)
                require(label.isNotEmpty() && expr.isNotEmpty()) { "calculator 输出缺少 label/expr" }
                // Pre-validate expression against default inputs so broken formulas fail loudly
                require(SafeMathExpressionEvaluator.evaluate(expr, defaultVars).isSuccess) {
                    "calculator 表达式校验失败: $expr"
                }
                CalculatorOutputSpec(label, expr, unit, decimals)
            }
        return VisualBody.FormulaCalculator(inputs, outputs)
    }

    private fun parseGeometry(data: JSONObject): VisualBody.CubeSliceGeometry {
        val template = data.optString("template", "").trim().lowercase()
        require(template == "cube_slice_v1") { "不支持的几何模板: $template" }
        val edgeCm = data.optDouble("edgeCm", Double.NaN)
        val normalMode = VisualAnswerGeometryEngine.CubeNormalMode.fromWire(data.optString("normal", ""))
            ?: throw IllegalArgumentException("非法法向 normal")
        val offset = data.optDouble("offset", 0.0)
        val yawDeg = data.optDouble("yawDeg", 24.0)
        require(edgeCm.isFinite() && edgeCm in 0.1..100.0) { "edgeCm 超出 0.1..100" }
        require(offset.isFinite() && offset in -1.0..1.0) { "offset 超出 -1..1" }
        require(yawDeg.isFinite()) { "yawDeg 非法" }
        return VisualBody.CubeSliceGeometry(edgeCm, normalMode, offset, yawDeg)
    }

    private fun parseGrid(data: JSONObject): VisualBody.GridPathfinder {
        val template = data.optString("template", "").trim().lowercase()
        require(template == "shortest_path_v1") { "不支持的网格模板: $template" }
        val rows = exactInt(data.opt("rows")) ?: throw IllegalArgumentException("grid 行数必须是整数")
        val cols = exactInt(data.opt("cols")) ?: throw IllegalArgumentException("grid 列数必须是整数")
        require(rows in 2..MAX_GRID_DIM && cols in 2..MAX_GRID_DIM) { "grid 尺寸超限" }
        val start = parseGridCell(data.optJSONArray("start"), rows, cols, "start")
        val end = parseGridCell(data.optJSONArray("end"), rows, cols, "end")
        val wallsArr = data.optJSONArray("walls")
        val walls = LinkedHashSet<VisualAnswerGeometryEngine.GridCell>()
        if (wallsArr != null) {
            for (i in 0 until wallsArr.length()) {
                val cell = parseGridCell(wallsArr.optJSONArray(i), rows, cols, "wall[$i]")
                require(cell != start && cell != end) { "起终点不能设为障碍" }
                walls += cell
            }
        }
        return VisualBody.GridPathfinder(rows, cols, start, end, walls)
    }

    private fun parseGridCell(
        arr: JSONArray?,
        rows: Int,
        cols: Int,
        name: String,
    ): VisualAnswerGeometryEngine.GridCell {
        require(arr != null && arr.length() == 2) { "grid 缺少合法坐标 $name" }
        val r = exactInt(arr.opt(0)) ?: throw IllegalArgumentException("grid 坐标 $name 必须是整数")
        val c = exactInt(arr.opt(1)) ?: throw IllegalArgumentException("grid 坐标 $name 必须是整数")
        require(r in 0 until rows && c in 0 until cols) { "grid 坐标 $name 越界" }
        return VisualAnswerGeometryEngine.GridCell(r, c)
    }

    private fun parseMetrics(data: JSONObject): VisualBody.MetricsGrid {
        val itemsArr = data.optJSONArray("items") ?: throw IllegalArgumentException("metrics 缺少 items")
        require(itemsArr.length() in 1..12) { "metrics 数量应在 1..12" }
        val items =
            (0 until itemsArr.length()).map { idx ->
                val obj = itemsArr.optJSONObject(idx) ?: throw IllegalArgumentException("metric 格式错误")
                val label = obj.optString("label", "").trim().take(48)
                val value = obj.optString("value", "").trim().take(48)
                val delta = obj.optString("delta", "").trim().takeIf { it.isNotEmpty() }?.take(24)
                val tone = obj.optString("tone", "neutral").trim().lowercase()
                require(label.isNotEmpty() && value.isNotEmpty()) { "metric 缺少 label/value" }
                MetricItem(label, value, delta, tone)
            }
        return VisualBody.MetricsGrid(items)
    }

    private fun parseComparison(data: JSONObject): VisualBody.ComparisonMatrix {
        val colsArr = data.optJSONArray("columns") ?: throw IllegalArgumentException("comparison 缺少 columns")
        val rowsArr = data.optJSONArray("rows") ?: throw IllegalArgumentException("comparison 缺少 rows")
        require(colsArr.length() in 2..6) { "comparison 列数应在 2..6" }
        require(rowsArr.length() in 1..16) { "comparison 行数应在 1..16" }
        val cols = (0 until colsArr.length()).map { colsArr.optString(it, "").trim().take(40) }
        val recommended = if (data.has("recommended") && !data.isNull("recommended")) {
            exactInt(data.opt("recommended"))?.takeIf { it in cols.indices }
                ?: throw IllegalArgumentException("comparison 推荐列必须是有效的从 0 开始的整数索引")
        } else {
            null
        }
        val rows =
            (0 until rowsArr.length()).map { rIdx ->
                val obj = rowsArr.optJSONObject(rIdx) ?: throw IllegalArgumentException("comparison 行格式错误")
                val metric = obj.optString("metric", "").trim().take(48)
                val valsArr = obj.optJSONArray("values") ?: throw IllegalArgumentException("comparison 行缺少 values")
                require(valsArr.length() == cols.size) { "comparison 行列数不匹配" }
                ComparisonRow(metric, (0 until valsArr.length()).map { valsArr.optString(it, "").trim().take(80) })
            }
        val verdict = data.optString("verdict", "").trim().takeIf { it.isNotEmpty() }?.take(160)
        return VisualBody.ComparisonMatrix(cols, recommended, rows, verdict)
    }

    private fun parseTradeoff(data: JSONObject): VisualBody.TradeoffCard {
        val prosArr = data.optJSONArray("pros")
        val consArr = data.optJSONArray("cons")
        val pros = if (prosArr != null) (0 until prosArr.length().coerceAtMost(10)).mapNotNull { prosArr.optString(it, "").trim().takeIf { s -> s.isNotEmpty() }?.take(120) } else emptyList()
        val cons = if (consArr != null) (0 until consArr.length().coerceAtMost(10)).mapNotNull { consArr.optString(it, "").trim().takeIf { s -> s.isNotEmpty() }?.take(120) } else emptyList()
        require(pros.isNotEmpty() || cons.isNotEmpty()) { "tradeoff 至少需要 pros 或 cons" }
        val verdict = data.optString("verdict", "").trim().takeIf { it.isNotEmpty() }?.take(160)
        return VisualBody.TradeoffCard(pros, cons, verdict)
    }

    private fun parseChecklist(data: JSONObject): VisualBody.ChecklistCard {
        val itemsArr = data.optJSONArray("items") ?: throw IllegalArgumentException("checklist 缺少 items")
        require(itemsArr.length() in 1..24) { "checklist 条目数应在 1..24" }
        val items =
            (0 until itemsArr.length()).mapNotNull { idx ->
                val obj = itemsArr.optJSONObject(idx)
                if (obj != null) {
                    val label = obj.optString("label", obj.optString("text", "")).trim().take(120)
                    if (label.isEmpty()) null else ChecklistItem("item_$idx", label, obj.optBoolean("checked", false))
                } else {
                    val text = itemsArr.optString(idx, "").trim().take(120)
                    if (text.isEmpty()) null else ChecklistItem("item_$idx", text, false)
                }
            }
        require(items.isNotEmpty()) { "checklist 无有效条目" }
        return VisualBody.ChecklistCard(items)
    }

    private fun parseCallout(data: JSONObject, fallbackSummary: String): VisualBody.CalloutCard {
        val tone = data.optString("tone", "info").trim().lowercase()
        val body = data.optString("body", fallbackSummary).trim().take(480)
        require(body.isNotEmpty()) { "callout 缺少正文" }
        return VisualBody.CalloutCard(tone, body)
    }

    private fun parseReviewPrototype(data: JSONObject): VisualBody.ReviewPrototype {
        val breadcrumb = data.optString("breadcrumb", "").trim().take(60)
        val statusBadge = data.optString("statusBadge", "").trim().take(36)
        val actionLabel = data.optString("actionLabel", "标记已核对").trim().ifEmpty { "标记已核对" }.take(24)
        val tabsArr = data.optJSONArray("tabs") ?: throw IllegalArgumentException("review 缺少 tabs")
        require(tabsArr.length() in 1..6) { "review tabs 数量应在 1..6" }

        var totalItems = 0
        val tabs =
            (0 until tabsArr.length()).map { tIdx ->
                val tabObj = tabsArr.optJSONObject(tIdx) ?: throw IllegalArgumentException("review tab 格式错误")
                val tabId = tabObj.optString("id", "tab_$tIdx").trim().take(24).ifBlank { "tab_$tIdx" }
                val tabLabel = tabObj.optString("label", "分组 ${tIdx + 1}").trim().take(24).ifBlank { "分组 ${tIdx + 1}" }
                val itemsArr = tabObj.optJSONArray("items")
                val items =
                    if (itemsArr != null) {
                        require(itemsArr.length() <= 12) { "review 每组最多 12 项" }
                        (0 until itemsArr.length()).mapNotNull { iIdx ->
                            val itemObj = itemsArr.optJSONObject(iIdx) ?: return@mapNotNull null
                            val itemTitle = itemObj.optString("title", "").trim().take(60)
                            if (itemTitle.isEmpty()) return@mapNotNull null
                            val itemId = itemObj.optString("id", "${tabId}_$iIdx").trim().take(32)
                            val statusLabel = itemObj.optString("status", "").trim().take(24)
                            val verified = itemObj.optBoolean("verified", itemObj.optBoolean("checked", false))
                            val entriesArr = itemObj.optJSONArray("entries")
                            val entries =
                                if (entriesArr != null) {
                                    require(entriesArr.length() <= 6) { "review 每项最多 6 条对照" }
                                    (0 until entriesArr.length()).mapNotNull { eIdx ->
                                        val eObj = entriesArr.optJSONObject(eIdx) ?: return@mapNotNull null
                                        val content = eObj.optString("content", eObj.optString("text", "")).trim().take(160)
                                        if (content.isEmpty()) return@mapNotNull null
                                        ReviewCompareEntry(
                                            badge = eObj.optString("badge", ('A' + eIdx).toString()).trim().take(6),
                                            source = eObj.optString("source", "").trim().take(60),
                                            content = content,
                                        )
                                    }
                                } else {
                                    emptyList()
                                }
                            totalItems++
                            ReviewCardItem(
                                id = itemId,
                                title = itemTitle,
                                statusLabel = statusLabel,
                                entries = entries,
                                initialVerified = verified,
                            )
                        }
                    } else {
                        emptyList()
                    }
                ReviewTabSpec(id = tabId, label = tabLabel, items = items)
            }
        require(totalItems > 0) { "review 至少需要 1 个核对条目" }
        return VisualBody.ReviewPrototype(
            breadcrumb = breadcrumb,
            statusBadge = statusBadge,
            tabs = tabs,
            actionLabel = actionLabel,
        )
    }

    // optInt silently truncates fractions and can wrap an oversized coordinate.
    private fun exactInt(raw: Any?): Int? = when (raw) {
        is Int -> raw
        is String -> raw.toIntOrNull()
        is Number -> raw.toString().toBigDecimalOrNull()?.let {
            try {
                it.intValueExact()
            } catch (_: ArithmeticException) {
                null
            }
        }
        else -> null
    }

    private fun readFiniteDouble(arr: JSONArray, index: Int): Double {
        val raw = arr.opt(index)
        val value = (raw as? Number)?.toDouble() ?: throw IllegalArgumentException("数据点必须为数值")
        require(value.isFinite()) { "数据点包含非法非有限数" }
        return value
    }

    private fun estimateNestingDepth(json: String): Int {
        var depth = 0
        var maxDepth = 0
        var inString = false
        var escaped = false
        for (ch in json) {
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    '{', '[' -> {
                        depth++
                        if (depth > maxDepth) maxDepth = depth
                    }
                    '}', ']' -> depth--
                }
            }
        }
        return maxDepth
    }

    internal fun formatCompactNumber(v: Double): String {
        if (!v.isFinite()) return "—"
        if (v != 0.0 && (kotlin.math.abs(v) < 0.01 || kotlin.math.abs(v) >= 1e12)) {
            return String.format(java.util.Locale.US, "%.3g", v)
        }
        val rounded = kotlin.math.round(v)
        return if (kotlin.math.abs(v - rounded) < 1e-6 && kotlin.math.abs(v) < 1e12) {
            rounded.toLong().toString()
        } else {
            String.format(java.util.Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
        }
    }
}
