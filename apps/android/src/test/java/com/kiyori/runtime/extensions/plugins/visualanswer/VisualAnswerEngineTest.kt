package com.kiyori.runtime.extensions.plugins.visualanswer

import com.kiyori.data.preferences.VisualAnswerDensity
import com.kiyori.ui.common.markdown.extractFencedCodeBlockPayload
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VisualAnswerEngineTest {

    @Test
    fun cleanMessageForCopy_preservesTeachingCodeFenceXmlWhileStrippingRealProtocolTags() {
        val message =
            """
            <think>secret chain of thought</think>
            <tool name="read_file"><param name="path">a.txt</param></tool>
            <tool_result name="read_file" status="success"><content>real tool output</content></tool_result>
            这是结论正文，内联示例 `<tool name="demo"/>` 应保留。

            ```xml
            <tool name="read_file">示例</tool>
            ```
            """.trimIndent()

        val cleaned = VisualAnswerTextExtractor.cleanMessageForCopy(message)

        assertFalse(cleaned.contains("secret chain of thought"))
        assertFalse(cleaned.contains("real tool output"))
        assertTrue(cleaned.contains("这是结论正文"))
        assertTrue(cleaned.contains("""`<tool name="demo"/>`"""))
        assertTrue(cleaned.contains("""<tool name="read_file">示例</tool>"""))
    }

    @Test
    fun cleanMessageForCopy_projectsVisualFenceToReadableMarkdownTable() {
        val message =
            """
            并行方案在审查阶段节省了 20 秒。

            ```kiyori-viz
            {"v":1,"id":"review","kind":"bar","title":"各阶段耗时","summary":"模拟审查耗时从 36 秒降到 16 秒，汇总都用 4 秒。","basis":"simulated","data":{"labels":["审查","汇总"],"unit":"秒","series":[{"name":"串行","values":[36,4]},{"name":"并行","values":[16,4]}]}}
            ```
            """.trimIndent()

        val cleaned = VisualAnswerTextExtractor.cleanMessageForCopy(message, includeVisualMarkdownTables = true)
        assertFalse(cleaned.contains("```kiyori-viz"))
        assertTrue(cleaned.contains("### 各阶段耗时（模拟数据）"))
        assertTrue(cleaned.contains("| 类别 | 串行 (秒) | 并行 (秒) |"))
        assertTrue(cleaned.contains("| 审查 | 36 | 16 |"))
    }

    @Test
    fun fencedCodeBlockPayload_tracksClosedVsStreamingOpenFence() {
        val streaming = "```kiyori-viz\n{\"v\":1,\"id\":\"a\""
        val openPayload = extractFencedCodeBlockPayload(streaming)
        assertEquals("kiyori-viz", openPayload.language)
        assertFalse(openPayload.isClosed)

        val closed = "```kiyori-viz\n{\"v\":1}\n```"
        val closedPayload = extractFencedCodeBlockPayload(closed)
        assertEquals("kiyori-viz", closedPayload.language)
        assertTrue(closedPayload.isClosed)
    }

    @Test
    fun parser_acceptsReferenceSamplesAndRejectsInvalidOrUnsupported() {
        val sampleA =
            """{"v":1,"id":"review","kind":"bar","title":"各阶段耗时","summary":"模拟审查耗时从 36 秒降到 16 秒。","basis":"simulated","data":{"labels":["审查","汇总"],"unit":"秒","series":[{"name":"串行","values":[36,4]},{"name":"并行","values":[16,4]}]}}"""
        val resA = VisualAnswerParser.parse(sampleA)
        assertTrue(resA is VisualAnswerParseOutcome.Ready)
        val bar = (resA as VisualAnswerParseOutcome.Ready).spec.body as VisualBody.BarChart
        assertEquals(2, bar.labels.size)
        assertEquals(2, bar.series.size)

        val sampleB =
            """{"v":1,"id":"mix","kind":"calculator","title":"冷热水混合","summary":"初始混合水温为 44.0 °C。","basis":"derived","data":{"template":"weighted_mix_v1","coldMl":300,"hotMl":200,"coldC":20,"hotC":80}}"""
        assertTrue(VisualAnswerParser.parse(sampleB) is VisualAnswerParseOutcome.Ready)

        val sampleC =
            """{"v":1,"id":"slice","kind":"geometry","title":"正方体的截面","summary":"正六边形","basis":"derived","data":{"template":"cube_slice_v1","edgeCm":2,"normal":"body","offset":0,"yawDeg":18}}"""
        assertTrue(VisualAnswerParser.parse(sampleC) is VisualAnswerParseOutcome.Ready)

        // Unsupported version
        val v2 = """{"v":2,"id":"x","kind":"bar","title":"T","summary":"S","basis":"user","data":{}}"""
        assertTrue(VisualAnswerParser.parse(v2) is VisualAnswerParseOutcome.UnsupportedVersion)

        // Malformed JSON
        assertTrue(VisualAnswerParser.parse("{bad json") is VisualAnswerParseOutcome.Invalid)

        // Missing graph node reference
        val badGraph =
            """{"v":1,"id":"g","kind":"graph","title":"G","summary":"S","basis":"illustrative","data":{"nodes":[{"id":"a","label":"A"}],"edges":[{"from":"a","to":"missing","label":""}]}}"""
        assertTrue(VisualAnswerParser.parse(badGraph) is VisualAnswerParseOutcome.Invalid)
    }

    @Test
    fun flatAndNestedComparisonsHaveIdenticalRowsRecommendationAndCopyText() {
        val header = """"v":1,"id":"routes","kind":"comparison","title":"路线","summary":"路线对比","basis":"derived""""
        val fields = """
            "columns":["甲","乙","丙","丁"],"recommended":1,"rows":[
                {"metric":"耗时","values":["15–45 分钟","5–10 分钟","12 分钟","20 分钟"]},
                {"metric":"换乘","values":["1","0","2","0"]},
                {"metric":"费用","values":["4","5","6","7"]},
                {"metric":"距离","values":["短","中","长","中"]},
                {"metric":"站点","values":["车站","公园","大桥","博物馆"]}
            ],"verdict":"乙耗时最短"
        """.trimIndent()
        val flat = """{$header,$fields}"""
        val nested = """{$header,"data":{$fields}}"""
        val parsed = VisualAnswerParser.parse(flat) as VisualAnswerParseOutcome.Ready
        assertEquals(VisualAnswerParser.parse(nested), parsed)
        val body = parsed.spec.body as VisualBody.ComparisonMatrix
        assertEquals(1, body.recommendedColumn)
        assertEquals("博物馆", body.rows[4].values[3])
        val copy = VisualAnswerTextExtractor.formatVisualFenceAsReadableText(flat)
        assertEquals(VisualAnswerTextExtractor.formatVisualFenceAsReadableText(nested), copy)
        assertTrue(copy.contains("博物馆") && copy.contains("乙耗时最短"))
    }

    @Test
    fun comparisonNeverMixesDataWithRootOrAcceptsMismatchedRows() {
        val header = """"kind":"comparison","title":"路线""""
        val fields = """"columns":["甲","乙"],"rows":[{"metric":"距离","values":["1","2"]}]"""
        for (data in listOf("null", "[]", "{}", """{"columns":["甲","乙"]}""")) {
            assertTrue(VisualAnswerParser.parse("""{$header,$fields,"data":$data}""") is VisualAnswerParseOutcome.Invalid)
        }
        val mismatched = fields.replace("""["1","2"]""", """["1"]""")
        assertTrue(VisualAnswerParser.parse("""{$header,$mismatched}""") is VisualAnswerParseOutcome.Invalid)
        assertTrue(VisualAnswerParser.parse("""{"kind":"bar","title":"数量",$fields}""") is VisualAnswerParseOutcome.Invalid)
    }

    @Test
    fun bothPromptLanguagesDemonstrateCanonicalComparisonData() {
        for (english in listOf(false, true)) {
            val prompt = NativeVisualAnswerPlugin.buildSystemPromptSection(useEnglish = english, density = VisualAnswerDensity.AUTO)
            val example = prompt.lineSequence().single { it.startsWith("{") && it.contains(""""kind":"comparison"""") }
            assertTrue(example.contains(""""data":{"""))
            val parsed = VisualAnswerParser.parse(example) as VisualAnswerParseOutcome.Ready
            assertEquals(1, (parsed.spec.body as VisualBody.ComparisonMatrix).recommendedColumn)
        }
    }

    @Test
    fun safeMathEvaluator_computesCompoundInterestAndRejectsUnsafeInputs() {
        val vars = mapOf("monthly" to 3000.0, "years" to 10.0, "rate" to 6.0)
        val res =
            SafeMathExpressionEvaluator.evaluate(
                "monthly * 12 * ((pow(1 + rate/100, years) - 1) / (rate/100))",
                vars,
            )
        assertTrue(res.isSuccess)
        assertEquals(474508.61, res.getOrThrow(), 0.5)

        // Division by zero rejected
        assertTrue(SafeMathExpressionEvaluator.evaluate("10 / (5 - 5)", emptyMap()).isFailure)
        // Disallowed function / injection rejected
        assertTrue(SafeMathExpressionEvaluator.evaluate("system(1)", emptyMap()).isFailure)
        assertTrue(SafeMathExpressionEvaluator.evaluate("a; b", mapOf("a" to 1.0, "b" to 2.0)).isFailure)
    }

    @Test
    fun geometryEngine_weightedMixCubeSliceAndGridBfsMatchExactMath() {
        // 1. Weighted thermal mix
        val mix1 = VisualAnswerGeometryEngine.computeWeightedMix(300.0, 200.0, 20.0, 80.0)
        assertEquals(500.0, mix1.totalMl, 1e-6)
        assertEquals(44.0, mix1.finalTempC, 1e-6)

        val mix2 = VisualAnswerGeometryEngine.computeWeightedMix(300.0, 300.0, 20.0, 80.0)
        assertEquals(600.0, mix2.totalMl, 1e-6)
        assertEquals(50.0, mix2.finalTempC, 1e-6)

        // 2. Cube slice: edge 2 cm, perpendicular to body diagonal through center => regular hexagon, area = 3*sqrt(3)
        val hexSlice =
            VisualAnswerGeometryEngine.computeCubeSlice(
                edgeCm = 2.0,
                normalMode = VisualAnswerGeometryEngine.CubeNormalMode.BODY,
                offsetRatio = 0.0,
            )
        assertEquals(6, hexSlice.vertices3d.size)
        assertEquals(3.0 * sqrt(3.0), hexSlice.areaCm2, 1e-5)

        // Face-parallel slice of 2 cm cube => square with area 4.0 cm²
        val sqSlice =
            VisualAnswerGeometryEngine.computeCubeSlice(
                edgeCm = 2.0,
                normalMode = VisualAnswerGeometryEngine.CubeNormalMode.FACE,
                offsetRatio = 0.0,
            )
        assertEquals(4, sqSlice.vertices3d.size)
        assertEquals(4.0, sqSlice.areaCm2, 1e-5)

        // Degenerate vertex slice at offset = 1.0 along body diagonal => area 0
        val ptSlice =
            VisualAnswerGeometryEngine.computeCubeSlice(
                edgeCm = 2.0,
                normalMode = VisualAnswerGeometryEngine.CubeNormalMode.BODY,
                offsetRatio = 1.0,
            )
        assertEquals(0.0, ptSlice.areaCm2, 1e-6)

        // 3. Grid BFS shortest path: 3x4 grid, start [0,0], end [2,3], walls [1,1],[1,2] => 5 steps
        val bfs =
            VisualAnswerGeometryEngine.computeGridShortestPath(
                rows = 3,
                cols = 4,
                start = VisualAnswerGeometryEngine.GridCell(0, 0),
                end = VisualAnswerGeometryEngine.GridCell(2, 3),
                walls = setOf(
                    VisualAnswerGeometryEngine.GridCell(1, 1),
                    VisualAnswerGeometryEngine.GridCell(1, 2),
                ),
            )
        assertTrue(bfs.reachable)
        assertEquals(5, bfs.distanceSteps)

        // Completely blocked grid => unreachable
        val blocked =
            VisualAnswerGeometryEngine.computeGridShortestPath(
                rows = 2,
                cols = 2,
                start = VisualAnswerGeometryEngine.GridCell(0, 0),
                end = VisualAnswerGeometryEngine.GridCell(1, 1),
                walls = setOf(
                    VisualAnswerGeometryEngine.GridCell(0, 1),
                    VisualAnswerGeometryEngine.GridCell(1, 0),
                ),
            )
        assertFalse(blocked.reachable)

        // 4. Depth projection & signed slice distance
        val distCm =
            VisualAnswerGeometryEngine.computeCubeSliceDistanceCm(
                edgeCm = 2.0,
                normalMode = VisualAnswerGeometryEngine.CubeNormalMode.FACE,
                offsetRatio = -0.5,
            )
        assertEquals(-0.5, distCm, 1e-6)
        val front = VisualAnswerGeometryEngine.project3dPointWithDepth(VisualAnswerGeometryEngine.Vec3(0.0, 0.0, 1.0), yawDeg = 0.0)
        val back = VisualAnswerGeometryEngine.project3dPointWithDepth(VisualAnswerGeometryEngine.Vec3(0.0, 0.0, -1.0), yawDeg = 0.0)
        assertTrue(front.depth > back.depth)
    }

    @Test
    fun parserAndExtractor_supportReviewPrototypeAndGraphEdgeStyles() {
        val reviewJson =
            """{"v":1,"id":"doc_diff","kind":"review","title":"资料对照","summary":"核对三处变更。","basis":"illustrative","data":{"breadcrumb":"Kiyori / 项目空间","statusBadge":"发布计划 · 草稿","actionLabel":"标记已核对","tabs":[{"label":"变化","items":[{"title":"负责人一致","status":"未核对","entries":[{"badge":"A","source":"plan-v1.md · 第2行","content":"负责人为林夏"}],"verified":false}]},{"label":"相同","items":[{"title":"版本号一致","status":"已核对","entries":[{"badge":"A","source":"plan-v1.md","content":"0.1.0"}],"verified":true}]}]}}"""
        val reviewOutcome = VisualAnswerParser.parse(reviewJson)
        assertTrue(reviewOutcome is VisualAnswerParseOutcome.Ready)
        val review = (reviewOutcome as VisualAnswerParseOutcome.Ready).spec.body as VisualBody.ReviewPrototype
        assertEquals(2, review.tabs.size)
        assertEquals("Kiyori / 项目空间", review.breadcrumb)

        val readable = VisualAnswerTextExtractor.formatVisualFenceAsReadableText(reviewJson, markdownTables = true)
        assertTrue(readable.contains("资料对照"))
        assertTrue(readable.contains("- [ ] 负责人一致"))
        assertTrue(readable.contains("- [x] 版本号一致"))

        val styledGraphJson =
            """{"v":1,"id":"factions","kind":"graph","title":"势力关系","summary":"三类外交关系","basis":"illustrative","data":{"nodes":[{"id":"a","label":"人族"},{"id":"b","label":"精灵"}],"edges":[{"from":"a","to":"b","label":"盟约","directed":false,"style":"dashed"}]}}"""
        val graphOutcome = VisualAnswerParser.parse(styledGraphJson)
        assertTrue(graphOutcome is VisualAnswerParseOutcome.Ready)
        val graph = (graphOutcome as VisualAnswerParseOutcome.Ready).spec.body as VisualBody.Graph
        assertEquals("dashed", graph.edges.first().style)
    }
}
