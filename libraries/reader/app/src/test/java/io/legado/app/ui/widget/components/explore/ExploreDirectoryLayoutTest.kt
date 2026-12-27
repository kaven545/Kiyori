package io.legado.app.ui.widget.components.explore

import io.legado.app.data.entities.rule.ExploreKind
import io.legado.app.data.entities.rule.FlexChildStyle
import org.junit.Assert.*
import org.junit.Test

class ExploreDirectoryLayoutTest {
    @Test fun headingsOnlyAffectInertLabels() {
        val kind = ExploreKind(title = "—— 共享服务 ——")
        assertTrue(kind.isExploreLabel())
        assertEquals("共享服务", exploreHeading(kind.title))
        assertEquals("—— 共享服务 ——", kind.title)
        assertNull(exploreHeading("分组-1"))
        assertFalse(kind.copy(url = "url").isExploreLabel())
        assertFalse(kind.copy(type = ExploreKind.Type.button).isExploreLabel())
        assertFalse(kind.copy(action = "run").isExploreLabel())
    }

    @Test fun incompleteRowsDoNotExpandOrChangeOrder() {
        val kinds = List(6) { ExploreKind(title = "$it", url = "$it") }
        val rows = calculateExploreKindRows(kinds, 12, exploreColumns(420, 1f))
        assertEquals(listOf(4, 2), rows.map { it.size })
        assertTrue(rows.flatten().all { it.second == 3 })
        assertEquals(kinds, rows.flatten().map { it.first })
        assertEquals(2, exploreColumns(360, 1.5f))
        assertEquals(3, exploreColumns(360, 1f))
    }

    @Test fun sourceWidthAndExplicitGrowthAreRespected() {
        val item = ExploreKind(title = "A", url = "url")
        val fixed = item.copy(style = FlexChildStyle(layout_flexBasisPercent = 0.25f))
        val grow = item.copy(style = FlexChildStyle(layout_flexGrow = 1f))
        val rows = calculateExploreKindRows(listOf(fixed, grow, ExploreKind("提示"), item), 12, 3)
        assertEquals(listOf(listOf(3, 9), listOf(12), listOf(4)), rows.map { row -> row.map { it.second } })
    }
}
