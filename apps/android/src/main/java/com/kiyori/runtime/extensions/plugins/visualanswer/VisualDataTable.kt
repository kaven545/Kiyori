package com.kiyori.runtime.extensions.plugins.visualanswer

import java.util.Locale

/** Full dataset. Only the display is paginated; clipboard and accessible projections never silently truncate rows. */
internal data class VisualDataTable(val columns: List<String>, val rows: List<List<String>>) {
    fun markdown(): String = buildString {
        fun row(values: List<String>) {
            appendLine(values.joinToString(" | ", "| ", " |") {
                it.replace("\\", "\\\\").replace("|", "\\|").replace("\r", "").replace("\n", "<br>")
            })
        }
        row(columns)
        row(columns.map { "---" })
        rows.forEach(::row)
    }.trimEnd()
}

internal fun VisualBody.dataTable(): VisualDataTable {
    fun Double?.number() = this?.toString()?.removeSuffix(".0") ?: "—"
    fun String.withUnit(unit: String) = if (unit.isBlank()) this else "$this ($unit)"
    fun pair(rows: List<List<String>>) = VisualDataTable(listOf("项目", "值"), rows)
    return when (this) {
        is VisualBody.LineChart -> VisualDataTable(
            listOf(xUnit.ifBlank { "X" }) + series.map { it.name.withUnit(unit) },
            xLabels.indices.map { i -> listOf(xNumeric?.get(i)?.number() ?: xLabels[i]) + series.map { it.values[i].number() } },
        )
        is VisualBody.BarChart -> VisualDataTable(
            listOf("类别") + series.map { it.name.withUnit(unit) },
            labels.indices.map { i -> listOf(labels[i]) + series.map { it.values[i].number() } },
        )
        is VisualBody.Heatmap -> VisualDataTable(listOf("行".withUnit(unit)) + columns,
            rows.indices.map { i -> listOf(rows[i]) + values[i].map { it.number() } })
        is VisualBody.PieChart -> VisualDataTable(listOf("类别", "值".withUnit(unit)), slices.map { listOf(it.label, it.value.number()) })
        is VisualBody.ScatterPlot -> VisualDataTable(listOf("名称", "X".withUnit(xUnit), "Y".withUnit(yUnit)),
            points.map { listOf(it.label, it.x.number(), it.y.number()) })
        is VisualBody.Graph -> {
            val names = nodes.associate { it.id to it.label }
            val connected = edges.flatMap { listOf(it.from, it.to) }.toSet()
            VisualDataTable(listOf("节点", "方向", "节点", "关系"),
                edges.map { listOf(names.getValue(it.from), if (it.directed) "→" else "—", names.getValue(it.to), it.label) } +
                    nodes.filterNot { it.id in connected }.map { listOf(it.label, "", "", "") })
        }
        is VisualBody.Timeline -> if (spans.isNotEmpty()) {
            VisualDataTable(listOf("轨道", "任务", "开始".withUnit(unit), "持续".withUnit(unit)),
                spans.map { listOf(it.lane.orEmpty(), it.label, it.start.number(), it.duration.number()) })
        } else VisualDataTable(listOf("步骤", "名称", "副标题", "详情", "状态"),
            steps.map { listOf(it.badge, it.title, it.subtitle, it.detail, it.status) })
        is VisualBody.MetricsGrid -> VisualDataTable(listOf("指标", "数值", "变化"), items.map { listOf(it.label, it.value, it.delta.orEmpty()) })
        is VisualBody.ComparisonMatrix -> VisualDataTable(listOf("维度") + columns, rows.map { listOf(it.metric) + it.values })
        is VisualBody.TradeoffCard -> pair(pros.map { listOf("优势", it) } + cons.map { listOf("局限", it) } +
            listOfNotNull(verdict?.let { listOf("结论", it) }))
        is VisualBody.ChecklistCard -> pair(items.map { listOf(it.label, if (it.initialChecked) "✓" else "□") })
        is VisualBody.ReviewPrototype -> VisualDataTable(listOf("分组", "项目", "已核对", "内容"),
            tabs.flatMap { tab -> tab.items.map { item -> listOf(tab.label, item.title, if (item.initialVerified) "✓" else "□",
                item.entries.joinToString("\n") { "${it.badge} ${it.source} ${it.content}".trim() }) } })
        is VisualBody.CalloutCard -> pair(listOf(listOf(tone, body)))
        is VisualBody.FormulaCalculator -> {
            val variables = inputs.associate { it.id to it.defaultValue }
            VisualDataTable(listOf("项目", "数值", "公式"),
                inputs.map { listOf(it.label.withUnit(it.unit), it.defaultValue.number(), it.id) } +
                    outputs.map { output ->
                        val result = SafeMathExpressionEvaluator.evaluate(output.expr, variables).getOrNull()
                        listOf(output.label.withUnit(output.unit),
                            result?.let { String.format(Locale.US, "%.${output.decimals}f", it) } ?: "无法计算", output.expr)
                    })
        }
        is VisualBody.WeightedMixCalculator -> {
            val mix = VisualAnswerGeometryEngine.computeWeightedMix(coldMl, hotMl, coldC, hotC)
            VisualDataTable(listOf("水", "体积 (ml)", "温度 (°C)"), listOf(
                listOf("冷水", coldMl.number(), coldC.number()), listOf("热水", hotMl.number(), hotC.number()),
                listOf("混合", mix.totalMl.number(), mix.finalTempC.number())))
        }
        is VisualBody.CubeSliceGeometry -> {
            val result = VisualAnswerGeometryEngine.computeCubeSlice(edgeCm, normalMode, offset)
            pair(listOf(listOf("边长 (cm)", edgeCm.number()), listOf("方向", normalMode.name),
                listOf("偏移", offset.number()), listOf("截面", result.shapeLabel), listOf("面积 (cm²)", result.areaCm2.number())))
        }
        is VisualBody.GridPathfinder -> {
            val path = VisualAnswerGeometryEngine.computeGridShortestPath(rows, cols, start, end, walls)
            pair(listOf(listOf("网格", "$rows × $cols"), listOf("起点", start.toString()), listOf("终点", end.toString()),
                listOf("障碍", walls.joinToString()), listOf("最短步数", if (path.reachable) path.distanceSteps.toString() else "不可达"),
                listOf("路径", path.shortestPath.joinToString())))
        }
    }
}
