package com.kiyori.runtime.extensions.plugins.visualanswer

import java.util.ArrayDeque
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Kotlin mathematical & algorithmic engines for native interactive Visual Answers:
 * 1. `weighted_mix_v1`: thermal equilibrium mixture calculation (zero premature rounding).
 * 2. `cube_slice_v1`: exact 3D cube-plane intersection, orthonormal basis angular sorting,
 *    and shoelace area computation (e.g., center body-diagonal slice of 2 cm cube = 3√3 ≈ 5.20 cm²).
 * 3. `shortest_path_v1`: deterministic 4-neighbor BFS grid pathfinder.
 */
object VisualAnswerGeometryEngine {

    // ========== 1. Weighted Thermal Mix (weighted_mix_v1) ==========

    data class WeightedMixResult(
        val totalMl: Double,
        val finalTempC: Double,
    )

    fun computeWeightedMix(
        coldMl: Double,
        hotMl: Double,
        coldC: Double,
        hotC: Double,
    ): WeightedMixResult {
        val vc = coldMl.coerceIn(10.0, 1000.0)
        val vh = hotMl.coerceIn(10.0, 1000.0)
        val tc = coldC.coerceIn(0.0, 100.0)
        val th = hotC.coerceIn(0.0, 100.0)
        val total = vc + vh
        val temp = (vc * tc + vh * th) / total
        return WeightedMixResult(totalMl = total, finalTempC = temp)
    }

    // ========== 2. 3D Cube Plane Slicing (cube_slice_v1) ==========

    data class Vec3(val x: Double, val y: Double, val z: Double) {
        operator fun plus(o: Vec3) = Vec3(x + o.x, y + o.y, z + o.z)
        operator fun minus(o: Vec3) = Vec3(x - o.x, y - o.y, z - o.z)
        operator fun times(s: Double) = Vec3(x * s, y * s, z * s)
        fun dot(o: Vec3): Double = x * o.x + y * o.y + z * o.z
        fun cross(o: Vec3): Vec3 = Vec3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
        fun length(): Double = sqrt(x * x + y * y + z * z)
        fun normalized(): Vec3 {
            val l = length()
            return if (l > 1e-12) Vec3(x / l, y / l, z / l) else Vec3(0.0, 1.0, 0.0)
        }
    }

    data class Vec2(val x: Double, val y: Double)

    data class Projected3dPoint(val x: Double, val y: Double, val depth: Double)

    enum class CubeNormalMode(val wireName: String) {
        FACE("face"),
        DIAGONAL("diagonal"),
        BODY("body");

        companion object {
            fun fromWire(raw: String): CubeNormalMode? =
                entries.firstOrNull { it.wireName.equals(raw.trim(), ignoreCase = true) }
        }
    }

    data class CubeSliceResult(
        val edgeCm: Double,
        val normalMode: CubeNormalMode,
        val offsetRatio: Double,
        val vertices3d: List<Vec3>,
        val vertices2d: List<Vec2>,
        val areaCm2: Double,
        val shapeLabel: String,
    )

    private val unitCubeVertices: List<Vec3> =
        listOf(
            Vec3(-0.5, -0.5, -0.5),
            Vec3(0.5, -0.5, -0.5),
            Vec3(0.5, 0.5, -0.5),
            Vec3(-0.5, 0.5, -0.5),
            Vec3(-0.5, -0.5, 0.5),
            Vec3(0.5, -0.5, 0.5),
            Vec3(0.5, 0.5, 0.5),
            Vec3(-0.5, 0.5, 0.5),
        )

    val cubeEdges: List<Pair<Int, Int>> =
        listOf(
            0 to 1, 1 to 2, 2 to 3, 3 to 0,
            4 to 5, 5 to 6, 6 to 7, 7 to 4,
            0 to 4, 1 to 5, 2 to 6, 3 to 7,
        )

    fun scaledCubeVertices(edgeCm: Double): List<Vec3> =
        unitCubeVertices.map { it * edgeCm }

    /**
     * Computes the exact intersection polygon between an origin-centered cube of edge length [edgeCm]
     * and the plane `dot(p, n) = d`, where `n` is the unit normal for [normalMode] and `d` is
     * `offsetRatio * maxSupportDistance` (`offsetRatio in [-1, 1]`).
     */
    fun computeCubeSlice(
        edgeCm: Double,
        normalMode: CubeNormalMode,
        offsetRatio: Double,
    ): CubeSliceResult {
        val edge = edgeCm.coerceIn(0.1, 100.0)
        val clampedOffset = offsetRatio.coerceIn(-1.0, 1.0)
        val rawNormal =
            when (normalMode) {
                CubeNormalMode.FACE -> Vec3(0.0, 1.0, 0.0)
                CubeNormalMode.DIAGONAL -> Vec3(1.0, 0.0, 1.0)
                CubeNormalMode.BODY -> Vec3(1.0, 1.0, 1.0)
            }
        val n = rawNormal.normalized()
        val half = edge * 0.5
        // Support distance of origin-centered cube along unit normal n: half * (|nx| + |ny| + |nz|)
        val maxDist = half * (abs(n.x) + abs(n.y) + abs(n.z))
        val d = clampedOffset * maxDist

        val verts = scaledCubeVertices(edge)
        val eps = 1e-7 * edge.coerceAtLeast(1.0)
        val rawPoints = ArrayList<Vec3>(12)

        for ((i0, i1) in cubeEdges) {
            val a = verts[i0]
            val b = verts[i1]
            val da = a.dot(n) - d
            val db = b.dot(n) - d

            if (abs(da) <= eps) rawPoints += a
            if (abs(db) <= eps) rawPoints += b
            if ((da < -eps && db > eps) || (da > eps && db < -eps)) {
                val t = da / (da - db)
                rawPoints += a + (b - a) * t
            }
        }

        // Deduplicate vertices within tolerance
        val unique = ArrayList<Vec3>(8)
        for (p in rawPoints) {
            if (unique.none { (it - p).length() <= eps * 10.0 }) {
                unique += p
            }
        }

        if (unique.size < 3) {
            val label =
                when (unique.size) {
                    0 -> "空截面"
                    1 -> "点（退化截面）"
                    else -> "线段（退化截面）"
                }
            return CubeSliceResult(
                edgeCm = edge,
                normalMode = normalMode,
                offsetRatio = clampedOffset,
                vertices3d = unique,
                vertices2d = emptyList(),
                areaCm2 = 0.0,
                shapeLabel = label,
            )
        }

        // Construct right-handed orthonormal basis (u, v) on the slicing plane
        val ref = if (abs(n.y) < 0.9) Vec3(0.0, 1.0, 0.0) else Vec3(1.0, 0.0, 0.0)
        val u = n.cross(ref).normalized()
        val v = n.cross(u).normalized()

        val centroid =
            unique.fold(Vec3(0.0, 0.0, 0.0)) { acc, p -> acc + p } * (1.0 / unique.size)

        val orderedPairs =
            unique.map { p ->
                val rel = p - centroid
                val px = rel.dot(u)
                val py = rel.dot(v)
                Triple(p, Vec2(px, py), atan2(py, px))
            }.sortedBy { it.third }

        val sorted3d = orderedPairs.map { it.first }
        val sorted2d = orderedPairs.map { it.second }

        // Shoelace formula for exact polygon area
        var sum = 0.0
        for (i in sorted2d.indices) {
            val cur = sorted2d[i]
            val nxt = sorted2d[(i + 1) % sorted2d.size]
            sum += cur.x * nxt.y - nxt.x * cur.y
        }
        val area = abs(sum) * 0.5

        val shapeLabel =
            when (sorted3d.size) {
                3 -> "三角形"
                4 -> if (normalMode == CubeNormalMode.FACE) "正方形" else "四边形"
                5 -> "五边形"
                6 -> "六边形"
                else -> "${sorted3d.size}边形"
            }

        return CubeSliceResult(
            edgeCm = edge,
            normalMode = normalMode,
            offsetRatio = clampedOffset,
            vertices3d = sorted3d,
            vertices2d = sorted2d,
            areaCm2 = area,
            shapeLabel = shapeLabel,
        )
    }

    /**
     * Exact perpendicular distance from the cube center along the active normal for UI readouts.
     */
    fun computeCubeSliceDistanceCm(
        edgeCm: Double,
        normalMode: CubeNormalMode,
        offsetRatio: Double,
    ): Double {
        val edge = edgeCm.coerceIn(0.1, 100.0)
        val clampedOffset = offsetRatio.coerceIn(-1.0, 1.0)
        val rawNormal =
            when (normalMode) {
                CubeNormalMode.FACE -> Vec3(0.0, 1.0, 0.0)
                CubeNormalMode.DIAGONAL -> Vec3(1.0, 0.0, 1.0)
                CubeNormalMode.BODY -> Vec3(1.0, 1.0, 1.0)
            }
        val n = rawNormal.normalized()
        val maxDist = (edge * 0.5) * (abs(n.x) + abs(n.y) + abs(n.z))
        return clampedOffset * maxDist
    }

    /**
     * Orthographic projection returning 2D screen coordinates plus view-space depth
     * (higher depth = closer to viewer) so hidden back edges can be drawn dashed.
     */
    fun project3dPointWithDepth(p: Vec3, yawDeg: Double, pitchDeg: Double = 24.0): Projected3dPoint {
        val yaw = Math.toRadians(yawDeg)
        val pitch = Math.toRadians(pitchDeg)
        val cosY = cos(yaw)
        val sinY = sin(yaw)
        val x1 = p.x * cosY - p.z * sinY
        val z1 = p.x * sinY + p.z * cosY
        val cosP = cos(pitch)
        val sinP = sin(pitch)
        val y2 = p.y * cosP - z1 * sinP
        val depth = p.y * sinP + z1 * cosP
        return Projected3dPoint(x = x1, y = -y2, depth = depth)
    }

    /**
     * Simple orthographic projection with horizontal yaw and mild pitch for 3D wireframe preview.
     * Note: yaw affects projection only, never the computed area.
     */
    fun project3dPoint(p: Vec3, yawDeg: Double, pitchDeg: Double = 24.0): Vec2 {
        val projected = project3dPointWithDepth(p, yawDeg, pitchDeg)
        return Vec2(projected.x, projected.y)
    }

    // ========== 3. Grid Shortest Path (shortest_path_v1) ==========

    data class GridCell(val row: Int, val col: Int)

    data class GridBfsResult(
        val visitedOrder: List<GridCell>,
        val shortestPath: List<GridCell>,
        val reachable: Boolean,
        val distanceSteps: Int,
    )

    private val fourDirections = listOf(-1 to 0, 0 to 1, 1 to 0, 0 to -1)

    fun computeGridShortestPath(
        rows: Int,
        cols: Int,
        start: GridCell,
        end: GridCell,
        walls: Set<GridCell>,
    ): GridBfsResult {
        if (rows <= 0 || cols <= 0 ||
            start.row !in 0 until rows || start.col !in 0 until cols ||
            end.row !in 0 until rows || end.col !in 0 until cols
        ) {
            return GridBfsResult(emptyList(), emptyList(), reachable = false, distanceSteps = -1)
        }
        if (start == end) {
            return GridBfsResult(listOf(start), listOf(start), reachable = true, distanceSteps = 0)
        }

        val queue = ArrayDeque<GridCell>()
        val parent = HashMap<GridCell, GridCell>()
        val visited = LinkedHashSet<GridCell>()

        queue.addLast(start)
        visited += start

        var found = false
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (cur == end) {
                found = true
                break
            }
            for ((dr, dc) in fourDirections) {
                val nr = cur.row + dr
                val nc = cur.col + dc
                if (nr !in 0 until rows || nc !in 0 until cols) continue
                val next = GridCell(nr, nc)
                if (next in visited) continue
                if (next in walls && next != start && next != end) continue
                visited += next
                parent[next] = cur
                queue.addLast(next)
            }
        }

        if (!found) {
            return GridBfsResult(
                visitedOrder = visited.toList(),
                shortestPath = emptyList(),
                reachable = false,
                distanceSteps = -1,
            )
        }

        val path = ArrayList<GridCell>()
        var node: GridCell? = end
        while (node != null) {
            path += node
            node = parent[node]
        }
        path.reverse()

        return GridBfsResult(
            visitedOrder = visited.toList(),
            shortestPath = path,
            reachable = true,
            distanceSteps = (path.size - 1).coerceAtLeast(0),
        )
    }
}
