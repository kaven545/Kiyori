package com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.ui

import android.app.Application
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.v2.createComposeRule
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.AudioClip
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.MediaProject
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.OverlayClip
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TextOverlayItem
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.TimelineMarker
import com.kiyori.feature.toolbox.screens.ffmpegtoolbox.studio.VideoClip
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TimelineSnapProjectionTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun playheadAndStaticEdgesRespectTiesExclusionAndInclusiveZoomLimits() {
        assertEquals(90L, nearestSnap(listOf(110L), 90L, 100L, null, 100f))
        assertEquals(90L, nearestSnap(listOf(90L), 110L, 100L, null, 100f))
        val dense = (95L..105L).toList()
        assertEquals(95L, nearestSnap(dense, 104L, 100L, 100L, 100f))
        assertEquals(105L, nearestSnap(dense, 96L, 101L, 100L, 100f))
        assertEquals(95L, nearestSnap(emptyList(), 95L, 100L, 100L, 100f))
        assertEquals(100L, nearestSnap(emptyList(), 96L, 100L, 100L, 100f))
        assertEquals(945L, nearestSnap(listOf(945L), 0L, 1_000L, null, 240f))
        assertEquals(1_000L, nearestSnap(listOf(944L), 0L, 1_000L, null, 240f))
        assertEquals(780L, nearestSnap(emptyList(), 780L, 1_000L, null, 12f))
        assertEquals(1_000L, nearestSnap(emptyList(), 779L, 1_000L, null, 12f))
        assertEquals(100L, nearestSnap(null, 99L, 100L, null, 12f))
        assertEquals(0L, nearestSnap(null, 99L, -1L, null, 12f))
    }

    @Test
    fun movingPlayheadReusesEachTableAndMatchesIndependentLinearSearch() {
        val sizes = listOf(10, 1_000, 10_000)
        val edges = sizes.map { size -> List(size) { it * 37L } }
        val projects = edges.map { times ->
            MediaProject(markers = times.reversed().map { TimelineMarker(id = "m$it", positionMs = it, label = "") })
        }
        val timelines = projects.map { it.resolveTimeline() }
        var frame by mutableIntStateOf(0)
        var tables = emptyList<List<Long>>()
        var snaps = emptyList<Long>()
        val samples = List(600) { i ->
            sizes.map { size ->
                val raw = (i * 619L) % (size * 37L)
                Sample(raw, (raw + i % 53 - 26).coerceAtLeast(0L), if (i % 3 == 0) raw else null, 12f + i % 229)
            }
        }
        compose.setContent {
            val frameSamples = samples[frame]
            val current = projects.mapIndexed { i, project ->
                checkNotNull(rememberTimelineSnapTargets(project, timelines[i], enabled = true))
            }
            val results = current.mapIndexed { j, targets ->
                val sample = frameSamples[j]
                nearestSnap(targets, sample.head, sample.raw, sample.exclude, sample.zoom)
            }
            SideEffect {
                tables = current
                snaps = results
            }
        }
        val initial = compose.runOnIdle { tables }
        assertEquals(edges, initial)
        samples.forEachIndexed { i, frameSamples ->
            compose.runOnIdle { frame = i }
            val (actualTables, results) = compose.runOnIdle { tables to snaps }
            edges.forEachIndexed { j, times ->
                assertSame("frame=$i, edges=${times.size}", initial[j], actualTables[j])
                assertEquals("frame=$i, edges=${times.size}", frameSamples[j].linearSnap(times), results[j])
            }
        }
    }

    private data class Sample(val raw: Long, val head: Long, val exclude: Long?, val zoom: Float) {
        fun linearSnap(times: List<Long>): Long {
            val limit = (10f / (zoom / 1000f)).toLong().coerceIn(55L, 220L)
            return (times.asSequence() + head)
                .filter { exclude == null || abs(it - exclude) >= 5L }
                .filter { abs(it - raw) <= limit }
                .minWithOrNull(compareBy<Long> { abs(it - raw) }.thenBy { it })
                ?.coerceAtLeast(0L) ?: raw
        }
    }

    @Test
    fun editsInvalidateGeometryEvenBeforeRevisionIsCommitted() {
        val clip = VideoClip(id = "v", sourcePath = "v", displayName = "v", sourceDurationMs = 40L)
        val initial = MediaProject(videoClips = listOf(clip, clip.copy(id = "v2")))
        var project by mutableStateOf(initial)
        var enabled by mutableStateOf(true)
        var targets: List<Long>? = null
        compose.setContent {
            val current = rememberTimelineSnapTargets(project, project.resolveTimeline(), enabled)
            SideEffect { targets = current }
        }
        compose.runOnIdle {
            assertEquals(listOf(0L, 40L, 80L), targets)
            project = initial.copy(fps = 15)
        }
        compose.runOnIdle {
            assertEquals(listOf(0L, 40L, 67L, 107L), targets)
            project = initial.copy(
                overlayClips = listOf(OverlayClip(sourcePath = "p", displayName = "p", timelineStartMs = 200L)),
                audioClips = listOf(AudioClip(sourcePath = "a", displayName = "a", timelineStartMs = 300L)),
                textOverlays = listOf(TextOverlayItem(text = "t", timelineStartMs = 400L, timelineEndMs = 900L)),
                markers = listOf(TimelineMarker(positionMs = 500L, label = "")),
            )
        }
        compose.runOnIdle {
            assertEquals(listOf(0L, 40L, 80L, 200L, 300L, 400L, 500L, 900L, 4_200L, 10_300L), targets)
            project = project.copy(audioClips = listOf(project.audioClips.single().copy(speed = 2f)))
        }
        compose.runOnIdle {
            assertEquals(5_300L, targets?.last())
            project = project.copy(markers = listOf(TimelineMarker(positionMs = 600L, label = "")))
        }
        compose.runOnIdle {
            assertEquals(listOf(0L, 40L, 80L, 200L, 300L, 400L, 600L, 900L, 4_200L, 5_300L), targets)
            enabled = false
        }
        compose.runOnIdle { assertNull(targets) }
    }
}
