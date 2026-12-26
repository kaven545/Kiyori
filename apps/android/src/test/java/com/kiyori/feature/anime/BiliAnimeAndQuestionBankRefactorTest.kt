package com.kiyori.feature.anime

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import com.kiyori.feature.toolbox.screens.questionbank.ui.QbFilterChipBox
import com.kiyori.feature.toolbox.screens.questionbank.ui.QbTopBar
import com.kiyori.ui.components.KiyoriMediaBottomBar
import com.kiyori.ui.components.KiyoriMediaBottomTab
import com.kiyori.ui.components.KiyoriMediaChoiceChip
import com.kiyori.ui.components.KiyoriMediaSearchTopBar
import com.kiyori.ui.components.KiyoriMediaTopBar
import com.kiyori.ui.components.KiyoriTopBarIconButton
import com.kiyori.ui.components.renderKiyoriLayout
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode

/**
 * 覆盖 W5 深度重构的核心行为与架构解耦回归测试：
 * 1. 题库 `QbFilterChipBox(enabled = false)` 真实禁用点击与语义，启用态正常触发；
 * 2. 题库 `QbTopBar` 暴露 `Heading` 语义、标题与返回按钮；
 * 3. 中性共享媒体栏 `KiyoriMediaTopBar`、`KiyoriMediaSearchTopBar`、`KiyoriMediaChoiceChip`、`KiyoriMediaBottomBar`
 *    在 320dp 窄屏与 2.0x 大字号下的浅/深色布局无崩溃、无裁切且保持触控热区与语义；
 * 4. 独立番剧模块彻底解耦 `com.kiyori.feature.bilibili`，且 `BiliSharedUi` 不再依赖壳层 `KiyoriFileSearchTopBar`。
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
class BiliAnimeAndQuestionBankRefactorTest {

    @Test
    fun qbFilterChipBoxBlocksClicksWhenDisabledAndInvokesWhenEnabled() {
        var disabledClicks = 0
        var enabledClicks = 0

        renderKiyoriLayout(width = 360, font = 1f, dark = false) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QbFilterChipBox(
                    label = "语义检索",
                    selected = false,
                    enabled = false,
                    modifier = Modifier.weight(1f),
                    onClick = { disabledClicks++ },
                )
                QbFilterChipBox(
                    label = "关键词检索",
                    selected = true,
                    enabled = true,
                    modifier = Modifier.weight(1f),
                    onClick = { enabledClicks++ },
                )
            }
        }.use { rendered ->
            val nodes = rendered.nodes()
            val disabledChip = nodes.first { node ->
                node.config.getOrNull(SemanticsActions.OnClick) != null && node.containsText("语义检索")
            }
            val enabledChip = nodes.first { node ->
                node.config.getOrNull(SemanticsActions.OnClick) != null && node.containsText("关键词检索")
            }

            assertNotNull("禁用芯片应暴露 Disabled 语义", disabledChip.config.getOrNull(SemanticsProperties.Disabled))
            assertTrue("禁用芯片应保持 48dp 最小高度", disabledChip.boundsInRoot.height >= 48f)
            assertTrue("启用芯片应保持 48dp 最小高度", enabledChip.boundsInRoot.height >= 48f)

            // 通过真实根坐标点击验证：禁用芯片不能触发回调，启用芯片正常触发回调
            rendered.tap(disabledChip.boundsInRoot.center.x, disabledChip.boundsInRoot.center.y)
            assertEquals("disabled QbFilterChipBox must NOT invoke onClick", 0, disabledClicks)

            rendered.tap(enabledChip.boundsInRoot.center.x, enabledChip.boundsInRoot.center.y)
            assertEquals("enabled QbFilterChipBox must invoke onClick", 1, enabledClicks)
        }
    }

    @Test
    fun qbTopBarExposesHeadingSemanticsAndBackNavigation() {
        var backClicks = 0

        renderKiyoriLayout(width = 320, font = 2f, dark = false) {
            QbTopBar(
                title = "题库构建工作台",
                subtitle = "手动录入 · 文本解析",
                onBack = { backClicks++ },
            )
        }.use { rendered ->
            val nodes = rendered.nodes()
            val headingNode = nodes.firstOrNull { node ->
                node.config.getOrNull(SemanticsProperties.Heading) != null && node.containsText("题库构建工作台")
            }
            assertNotNull("QbTopBar 标题必须声明 heading() 语义", headingNode)
            assertTrue("标题在 2.0x 字体下宽度和高度必须有效", headingNode!!.boundsInRoot.width > 0f && headingNode.boundsInRoot.height > 0f)

            val subtitleNode = nodes.firstOrNull { it.containsText("手动录入 · 文本解析") }
            assertNotNull("QbTopBar 副标题应正常渲染", subtitleNode)

            val backNode = nodes.first { node ->
                node.config.getOrNull(SemanticsActions.OnClick) != null &&
                    node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains("返回")
            }
            assertTrue("返回按钮应满足 48dp 触控热区", backNode.boundsInRoot.width >= 48f && backNode.boundsInRoot.height >= 48f)
            rendered.tap(backNode.boundsInRoot.center.x, backNode.boundsInRoot.center.y)
            assertEquals(1, backClicks)
        }
    }

    @Test
    fun sharedMediaHubChromeRendersCleanlyAt320dpAnd2xFontScale() {
        val tabs = listOf(
            KiyoriMediaBottomTab(0, "索引", Icons.Outlined.Tune),
            KiyoriMediaBottomTab(1, "时间表", Icons.Outlined.DateRange),
            KiyoriMediaBottomTab(2, "追番", Icons.Outlined.FavoriteBorder),
            KiyoriMediaBottomTab(3, "规则", Icons.Outlined.Extension),
            KiyoriMediaBottomTab(4, "我的", Icons.Outlined.AccountCircle),
        )

        for (dark in listOf(false, true)) {
            var backCount = 0
            var selectedChip by mutableStateOf("热度排序")
            var selectedTab by mutableIntStateOf(0)
            var searchText by mutableStateOf("芙莉莲")

            renderKiyoriLayout(width = 320, font = 2f, dark = dark) {
                val focus = remember { FocusRequester() }
                Column(Modifier.fillMaxWidth()) {
                    KiyoriMediaTopBar(
                        title = "番剧 · 索引",
                        subtitle = "独立番剧浏览",
                        onBack = { backCount++ },
                        backContentDescription = "返回番剧",
                        windowInsets = WindowInsets(0, 0, 0, 0),
                    ) {
                        KiyoriTopBarIconButton(onClick = {}) {
                            Icon(Icons.Outlined.Refresh, contentDescription = "刷新")
                        }
                    }
                    KiyoriMediaSearchTopBar(
                        value = searchText,
                        onValueChange = { searchText = it },
                        placeholder = "搜索番剧",
                        focusRequester = focus,
                        onBack = {},
                        onSubmit = {},
                        windowInsets = WindowInsets(0, 0, 0, 0),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        KiyoriMediaChoiceChip(
                            selected = selectedChip == "热度排序",
                            label = "热度排序",
                            onClick = { selectedChip = "热度排序" },
                        )
                        KiyoriMediaChoiceChip(
                            selected = selectedChip == "评分排序",
                            label = "评分排序",
                            onClick = { selectedChip = "评分排序" },
                        )
                    }
                    KiyoriMediaBottomBar(
                        tabs = tabs,
                        selectedId = selectedTab,
                        onSelect = { selectedTab = it },
                        windowInsets = WindowInsets(0, 0, 0, 0),
                    )
                }
            }.use { rendered ->
                val nodes = rendered.nodes()

                val titleHeading = nodes.firstOrNull { node ->
                    node.config.getOrNull(SemanticsProperties.Heading) != null && node.containsText("番剧 · 索引")
                }
                assertNotNull("KiyoriMediaTopBar 标题需暴露 Heading 语义 (dark=$dark)", titleHeading)
                assertTrue("标题不应裁切至零尺寸 (dark=$dark)", titleHeading!!.boundsInRoot.width > 0f && titleHeading.boundsInRoot.height > 0f)
                assertTrue("标题右边界不应超出 320dp 视口 (dark=$dark)", titleHeading.boundsInRoot.right <= 320.5f)

                val mediaBackNode = nodes.first { node ->
                    node.config.getOrNull(SemanticsActions.OnClick) != null &&
                        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains("返回番剧")
                }
                assertTrue("KiyoriMediaTopBar 返回键应满足 48dp 热区 (dark=$dark)", mediaBackNode.boundsInRoot.width >= 48f && mediaBackNode.boundsInRoot.height >= 48f)
                rendered.tap(mediaBackNode.boundsInRoot.center.x, mediaBackNode.boundsInRoot.center.y)
                assertEquals(1, backCount)

                val clearNode = rendered.nodes().first { node ->
                    node.config.getOrNull(SemanticsActions.OnClick) != null &&
                        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains("清空关键词")
                }
                assertTrue("搜索清空键应满足 48dp 热区 (dark=$dark)", clearNode.boundsInRoot.width >= 48f && clearNode.boundsInRoot.height >= 48f)
                rendered.tap(clearNode.boundsInRoot.center.x, clearNode.boundsInRoot.center.y)
                assertEquals("", searchText)
                // 重放靠近输入框的一次点击，避免仅语义边界足够而点击被输入框截获。
                searchText = "芙莉莲"
                rendered.settle()
                val clearCenter = rendered.nodes().single {
                    it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains("清空关键词")
                }.boundsInRoot.center
                rendered.tap(clearCenter.x - 22f, clearCenter.y)
                assertEquals("", searchText)

                val chipNodes = nodes.filter { node ->
                    node.config.getOrNull(SemanticsProperties.Role) == Role.RadioButton &&
                        (node.containsText("热度排序") || node.containsText("评分排序"))
                }
                assertEquals("应渲染两个筛选胶囊 (dark=$dark)", 2, chipNodes.size)
                chipNodes.forEach { chip ->
                    assertTrue("KiyoriMediaChoiceChip 触控高度需 >= 48dp (dark=$dark)", chip.boundsInRoot.height >= 48f)
                    assertTrue("KiyoriMediaChoiceChip 不应超出视口 (dark=$dark)", chip.boundsInRoot.right <= 320.5f)
                }

                val scoreChip = chipNodes.first { it.containsText("评分排序") }
                rendered.tap(scoreChip.boundsInRoot.center.x, scoreChip.boundsInRoot.center.y)
                assertEquals("评分排序", selectedChip)

                val tabNodes = rendered.nodes()
                    .filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
                    .sortedBy { it.boundsInRoot.left }
                assertEquals("KiyoriMediaBottomBar 应保留 5 个等分 Tab (dark=$dark)", 5, tabNodes.size)
                tabNodes.forEachIndexed { idx, tab ->
                    assertTrue("悬浮胶囊 Tab $idx 触控高度需 >= 48dp (dark=$dark)", tab.boundsInRoot.height >= 48f)
                    assertTrue("Tab $idx 不应越界 (dark=$dark)", tab.boundsInRoot.right <= 320.5f)
                    assertEquals(idx == selectedTab, tab.config.getOrNull(SemanticsProperties.Selected))
                }

                rendered.tap(tabNodes[3].boundsInRoot.center.x, tabNodes[3].boundsInRoot.center.y)
                assertEquals(3, selectedTab)
            }
        }
    }

    @Test
    fun standaloneAnimeFilesHaveZeroBilibiliImportsAndBiliSharedUiHasZeroShellSearchDependency() {
        val sourceRoot = resolveAndroidMainSourceRoot()
        val animeFiles = listOf(
            "feature/anime/AnimeScreen.kt",
            "feature/anime/AnimeIndexFilters.kt",
            "feature/anime/AnimeSourcePage.kt",
        )

        animeFiles.forEach { relPath ->
            val file = File(sourceRoot, relPath)
            assertTrue("Missing anime source file: ${file.absolutePath}", file.isFile)
            val content = file.readText()
            assertFalse(
                "$relPath must NOT reference com.kiyori.feature.bilibili",
                content.contains("com.kiyori.feature.bilibili"),
            )
            assertFalse(
                "$relPath must NOT reference BangumiCoverCard or BangumiChoiceChip",
                content.contains("BangumiCoverCard") || content.contains("BangumiChoiceChip"),
            )
        }

        val biliSharedUi = File(sourceRoot, "feature/bilibili/BiliSharedUi.kt")
        assertTrue("Missing BiliSharedUi.kt: ${biliSharedUi.absolutePath}", biliSharedUi.isFile)
        val biliContent = biliSharedUi.readText()
        assertFalse(
            "BiliSharedUi.kt must NOT import com.kiyori.app.ai.shell.*",
            biliContent.contains("com.kiyori.app.ai.shell") || biliContent.contains("KiyoriFileSearchTopBar"),
        )

        val sharedChrome = File(sourceRoot, "ui/components/KiyoriMediaHubChrome.kt")
        assertTrue("Missing KiyoriMediaHubChrome.kt: ${sharedChrome.absolutePath}", sharedChrome.isFile)
        val chromeContent = sharedChrome.readText()
        assertFalse(
            "KiyoriMediaHubChrome.kt must NOT import com.kiyori.app.*",
            chromeContent.contains("import com.kiyori.app."),
        )
        assertFalse(
            "KiyoriMediaHubChrome.kt must NOT import com.kiyori.feature.*",
            chromeContent.contains("import com.kiyori.feature."),
        )
    }

    private fun SemanticsNode.containsText(expected: String): Boolean =
        config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == expected } ||
            children.any { it.containsText(expected) }

    private fun resolveAndroidMainSourceRoot(): File {
        val candidates = listOf(
            File("src/main/java/com/kiyori"),
            File("apps/android/src/main/java/com/kiyori"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Unable to locate Android main source root from ${File(".").absolutePath}")
    }
}
