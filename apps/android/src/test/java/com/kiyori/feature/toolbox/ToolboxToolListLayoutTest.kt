package com.kiyori.feature.toolbox

import android.app.Application
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kiyori.design.theme.*
import java.io.File
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ToolboxToolListLayoutTest {
    @Test fun statusBarSurfaceMatchesChromeAndKeepsTheGroupedCanvasBelowIt() {
        for (top in listOf(0, 24, 40)) for (dark in listOf(false, true)) {
            render(360, dark = dark) {
                KiyoriSettingsTheme {
                    androidx.compose.foundation.layout.Column {
                        com.kiyori.ui.components.KiyoriStatusBarSurface(
                            androidx.compose.foundation.layout.WindowInsets(top = top.dp))
                        androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(60.dp)
                            .then(Modifier), contentAlignment = androidx.compose.ui.Alignment.Center) {
                            androidx.compose.material3.Surface(Modifier.matchParentSize(), color = MaterialTheme.colorScheme.surface) {}
                            androidx.compose.material3.Text("Chrome")
                        }
                        androidx.compose.material3.Surface(Modifier.fillMaxWidth().height(100.dp),
                            color = LocalKiyoriSettingsColors.current.pageBackground) {}
                    }
                }
            }.use { rendered ->
                val pixels = rendered.bitmap()
                try {
                    val chrome = (if (dark) KiyoriDarkColorScheme else KiyoriLightColorScheme).surface.toArgb()
                    for (y in 0 until top + 60) assertEquals("status/chrome at $y", chrome, pixels.getPixel(2, y))
                    if (!dark) assertNotEquals(chrome, pixels.getPixel(2, top + 70))
                } finally { pixels.recycle() }
                rendered.capture("system-bar-$top-$dark")
            }
        }
    }
    private val tools = (0..3).map { index ->
        ToolboxItem("test.$index", "Tool $index · Long descriptive title", "Inspect inputs, run a task and review the result.",
            Icons.Outlined.Build, ToolboxCategory.DEVELOPMENT)
    }

    @Test fun capsulesWrapAndExposeOriginalOpenAndManageActions() {
        for (width in listOf(320, 600, 840)) for (font in listOf(1f, 2f)) for (dark in listOf(false, true)) {
            val opened = mutableListOf<String>()
            val managed = mutableListOf<String>()
            render(width, font, dark) {
                androidx.compose.foundation.layout.Box(Modifier.padding(16.dp)) {
                    ToolboxToolCollection(tools, mapOf("test.0" to "BROWSER"),
                        com.kiyori.data.preferences.ToolboxViewMode.CAPSULES,
                        { opened += it.id }, { managed += it.id })
                }
            }.use { rendered ->
                val actions = rendered.nodes().filter { it.config.getOrNull(SemanticsActions.OnClick) != null }
                assertEquals(tools.size, actions.size)
                actions.forEach { node ->
                    val bounds = node.boundsInRoot
                    assertTrue("capsule $width/$font: $bounds", bounds.width >= 48 && bounds.height >= 48)
                    assertTrue(bounds.left >= 16 && bounds.right <= width - 16)
                    assertEquals(Role.Button, node.config[SemanticsProperties.Role])
                    assertTrue(node.config[SemanticsActions.OnClick].action!!.invoke())
                    assertTrue(node.config[SemanticsActions.OnLongClick].action!!.invoke())
                }
                actions.indices.forEach { a -> (a + 1 until actions.size).forEach { b ->
                    assertFalse("capsules overlap", actions[a].boundsInRoot.overlaps(actions[b].boundsInRoot))
                } }
                assertEquals(tools.map { it.id }, opened)
                assertEquals(tools.map { it.id }, managed)
                rendered.capture("capsules-$width-$font-$dark")
            }
        }
    }

    @Test fun listUsesCompactDefaultRowsWithoutShrinkingItsActions() {
        val compact = tools.take(1).map { it.copy(title = "文件", description = "打开文档") }
        render(360) {
            ToolboxToolList(compact, emptyMap(), {}, {})
        }.use { rendered ->
            val actions = rendered.nodes().filter { it.config.getOrNull(SemanticsActions.OnClick) != null }
            val open = actions.single { it.config.getOrNull(SemanticsActions.OnLongClick) != null }
            assertEquals(56f, open.boundsInRoot.height, 1f)
            assertTrue(actions.all { it.boundsInRoot.width >= 48 && it.boundsInRoot.height >= 48 })
        }
    }

    @Test fun sharedSearchStaysCompactWithSeparateActionsAndPreservesEditingState() {
        for (width in listOf(320, 600, 840)) for (font in listOf(1f, 1.5f, 2f)) for (dark in listOf(false, true)) {
            var cleared = false
            val value = androidx.compose.ui.text.input.TextFieldValue("Search text",
                selection = androidx.compose.ui.text.TextRange(1, 4),
                composition = androidx.compose.ui.text.TextRange(0, 6))
            var changed: androidx.compose.ui.text.input.TextFieldValue? = null
            render(width, font, dark) {
                val requester = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
                androidx.compose.runtime.LaunchedEffect(Unit) { requester.requestFocus() }
                com.kiyori.ui.components.KiyoriSearchField(value, { changed = it },
                    Modifier.fillMaxWidth().padding(16.dp).then(Modifier.focusRequester(requester)),
                    leadingIcon = { androidx.compose.material3.Icon(Icons.Outlined.Build, null) },
                    trailingIcon = { androidx.compose.material3.IconButton({ cleared = true }, Modifier.size(48.dp)) {
                        androidx.compose.material3.Icon(Icons.Outlined.Build, "清除测试搜索")
                    } },
                )
            }.use { rendered ->
                val field = rendered.nodes().single { it.config.getOrNull(SemanticsActions.SetText) != null }
                val clear = rendered.nodes().single { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }
                if (font == 1f) assertEquals("redundant icon padding", 48f, field.boundsInRoot.height, 1f)
                assertTrue(field.boundsInRoot.height >= 48)
                assertTrue("clear action $width/$font: ${clear.boundsInRoot}", clear.boundsInRoot.width >= 48 && clear.boundsInRoot.height >= 48)
                assertTrue(field.boundsInRoot.contains(clear.boundsInRoot.center))
                assertTrue(field.boundsInRoot.width - clear.boundsInRoot.width >= 80)
                assertEquals(value.selection, field.config[SemanticsProperties.TextSelectionRange])
                assertTrue(clear.config[SemanticsActions.OnClick].action!!.invoke())
                assertTrue(cleared)
                assertTrue("focus should not erase composing text", changed == null || changed!!.composition == value.composition)
                rendered.capture("compact-search-$width-$font-$dark")
            }
        }
    }

    @Test fun actualShellSettingsAndContentBoundariesKeepRootAccentAndCanvas() {
        val typography = KiyoriTypography.copy(bodyMedium = KiyoriTypography.bodyMedium.copy(fontSize = 19.sp))
        for (dark in listOf(false, true)) for (route in listOf(null,
            com.kiyori.capability.settings.navigation.KiyoriSettingsRoute.HOME,
            com.kiyori.capability.settings.navigation.KiyoriSettingsRoute.BROWSER_TEXT_SIZE)) {
            val scheme = resolveKiyoriColorScheme(dark).copy(primary = androidx.compose.ui.graphics.Color(0xFF7556A8))
            var observed = false
            render(360, dark = dark, scheme = scheme, typography = typography) {
                com.kiyori.app.shell.KiyoriShellSurfaceThemeBoundary(route) {
                    com.kiyori.ui.components.KiyoriContentTheme {
                        val actualScheme = MaterialTheme.colorScheme
                        val actualType = MaterialTheme.typography
                        SideEffect {
                            assertEquals(scheme, actualScheme)
                            assertEquals(typography, actualType)
                            observed = true
                        }
                    }
                }
            }.use { assertTrue(observed) }
        }
    }

    @Test fun settingsGroupsRenderReferenceHierarchyAndSingleToggleAction() {
        for (width in listOf(320, 600)) for (font in listOf(1f, 2f)) for (dark in listOf(false, true)) {
            var toggled = false
            render(width, font, dark) {
                com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage(
                    title = "数据和存储", onBack = {}, collapseOnScroll = false,
                    headerAction = { com.kiyori.ui.components.KiyoriTopBarIconButton({}) {
                        androidx.compose.material3.Icon(Icons.Outlined.Build, "页面操作")
                    } },
                ) {
                    item { com.kiyori.app.ai.shell.KiyoriSettingsGroupSection("自动下载媒体", "设置立即生效") {
                        com.kiyori.app.ai.shell.KiyoriSettingsRow("使用移动数据时", "图片、视频和文件",
                            com.kiyori.app.ai.shell.KiyoriSettingsRowKind.TOGGLE, checked = true,
                            icon = Icons.Outlined.Build, onClick = { toggled = true })
                        com.kiyori.app.ai.shell.KiyoriSettingsDivider()
                        com.kiyori.app.ai.shell.KiyoriSettingsRow("存储使用情况", "",
                            com.kiyori.app.ai.shell.KiyoriSettingsRowKind.NAVIGATION, value = "279 MB", onClick = {})
                    } }
                }
            }.use { rendered ->
                val toggle = rendered.nodes().single { it.config.getOrNull(SemanticsProperties.Role) == Role.Switch }
                assertTrue(toggle.boundsInRoot.height >= 48 && toggle.boundsInRoot.right <= width)
                assertEquals(androidx.compose.ui.state.ToggleableState.On, toggle.config[SemanticsProperties.ToggleableState])
                assertTrue(toggle.config[SemanticsActions.OnClick].action!!.invoke())
                assertTrue(toggled)
                val texts = rendered.nodes().filter { it.config.getOrNull(SemanticsProperties.Text) != null }
                fun textBounds(label: String) = texts.single { it.config[SemanticsProperties.Text].any { t -> t.text == label } }.boundsInRoot
                assertTrue(textBounds("自动下载媒体").bottom <= textBounds("使用移动数据时").top)
                assertTrue(textBounds("存储使用情况").bottom < textBounds("设置立即生效").top)
                val scheme = if (dark) KiyoriDarkColorScheme else KiyoriLightColorScheme
                val bitmap = rendered.bitmap()
                try {
                    assertEquals("Settings chrome", scheme.surface.toArgb(), bitmap.getPixel(1, 1))
                    assertEquals("Grouped page canvas", resolveKiyoriSurfaceColors(scheme).groupedPage.toArgb(),
                        bitmap.getPixel(1, 999))
                } finally { bitmap.recycle() }
                rendered.capture("reference-settings-$width-$font-$dark")
            }
        }
    }

    @Test fun listKeepsDistinctAccessibleActionsAcrossWindowAndTextSizes() {
        for (width in listOf(320, 600, 840)) for (font in listOf(1f, 1.5f, 2f)) for (dark in listOf(false, true)) {
            val opened = mutableListOf<String>()
            val managed = mutableListOf<String>()
            render(width, font, dark) {
                androidx.compose.foundation.layout.Box(Modifier.padding(16.dp)) {
                    ToolboxToolList(tools, emptyMap(), { opened += it.id }, { managed += it.id })
                }
            }.use { rendered ->
                val actions = rendered.nodes().filter { it.config.getOrNull(SemanticsActions.OnClick) != null }
                assertEquals(8, actions.size)
                actions.forEach { node ->
                    val bounds = node.boundsInRoot
                    assertTrue("$width/$font target $bounds", bounds.width >= 48f && bounds.height >= 48f)
                    assertTrue("$width/$font bounds $bounds", bounds.left >= 0 && bounds.right <= width)
                    assertNotNull(node.config.getOrNull(SemanticsProperties.Role))
                    node.config[SemanticsActions.OnClick].action!!.invoke()
                }
                assertEquals(tools.map { it.id }, opened)
                assertEquals(tools.map { it.id }, managed)
                val bodies = actions.filter { it.config.getOrNull(SemanticsActions.OnLongClick) != null }
                assertEquals(4, bodies.size)
                bodies.forEach { assertTrue(it.config[SemanticsActions.OnLongClick].action!!.invoke()) }
                assertEquals(tools.map { it.id } + tools.map { it.id }, managed)
                if (font == 1f || width == 320 && font == 2f) rendered.capture("tools-$width-$font-$dark")
            }
        }
    }

    @Test fun nestedSettingsAndToolThemesPreserveUserTypographyAndCustomColors() {
        val typography = KiyoriTypography.copy(bodyMedium = KiyoriTypography.bodyMedium.copy(fontSize = 23.sp, lineHeight = 31.sp))
        val scheme = KiyoriLightColorScheme.copy(primary = androidx.compose.ui.graphics.Color(0xFF4F378B))
        var observed = false
        render(360, typography = typography, scheme = scheme) {
            KiyoriSettingsTheme {
                KiyoriToolboxTheme {
                    val actualType = MaterialTheme.typography
                    val actualScheme = MaterialTheme.colorScheme
                    val actualContent = androidx.compose.material3.LocalContentColor.current
                    val settings = LocalKiyoriSettingsColors.current
                    SideEffect {
                        assertEquals(typography, actualType)
                        assertEquals(scheme, actualScheme)
                        assertEquals(scheme.onBackground, actualContent)
                        assertEquals(scheme.primary, settings.accent)
                        observed = true
                    }
                }
            }
        }.use { assertTrue(observed) }
    }

    @Test fun formWidthAndExpandedEditorRemainUsableAtLargeTextSizes() {
        for (width in listOf(320, 840, 1200)) for (font in listOf(1f, 2f)) {
            var expanded = false
            render(width, font) {
                com.kiyori.ui.components.ToolboxForm {
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(1.dp)
                        .semantics { contentDescription = "form-width" })
                    com.kiyori.feature.settings.components.CompactTextFieldWithExpand(
                        value = "Long editable content", onValueChange = {}, label = "Character name",
                        onExpandClick = { expanded = true },
                    )
                }
            }.use { rendered ->
                val widthNode = rendered.nodes().single {
                    it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf("form-width")
                }
                val bounds = widthNode.boundsInRoot
                assertEquals((minOf(width, 840) - 32).toFloat(), bounds.width, 1f)
                assertEquals(width / 2f, bounds.center.x, 1f)
                val editorAction = rendered.nodes().single {
                    it.config.getOrNull(SemanticsActions.OnClick) != null &&
                        it.config.getOrNull(SemanticsProperties.Role) == Role.Button
                }
                assertTrue(editorAction.boundsInRoot.width >= 48f && editorAction.boundsInRoot.height >= 48f)
                assertTrue(editorAction.config[SemanticsActions.OnClick].action!!.invoke())
                assertTrue(expanded)
                rendered.capture("form-$width-$font")
            }
        }
    }

    @Test fun pluginIdentityKeepsNameAndWrappingStatusLabelsVisible() {
        for (font in listOf(1f, 2f)) for (dark in listOf(false, true)) {
            render(320, font, dark) {
                androidx.compose.foundation.layout.Box(Modifier.padding(16.dp)) {
                    com.kiyori.feature.extensions.screens.McpPluginIdentity(
                        "Production plugin with a long display name", true, false, true,
                        "Configuration needs attention; check the required connection fields.",
                    )
                }
            }.use { rendered ->
                val texts = rendered.nodes().filter { it.config.getOrNull(SemanticsProperties.Text) != null }
                assertEquals(5, texts.size)
                texts.forEach { node ->
                    assertTrue(node.boundsInRoot.width > 0)
                    assertTrue(node.boundsInRoot.left >= 16f && node.boundsInRoot.right <= 304f)
                    assertTrue(node.boundsInRoot.bottom <= 1000f)
                }
                val name = texts.first().boundsInRoot
                texts.drop(1).forEach { assertTrue(it.boundsInRoot.top >= name.bottom) }
                rendered.capture("plugin-320-$font-$dark")
            }
        }
    }

    @Test fun browserChromeKeepsMediaAndNavigationTargetsDistinct() {
        for (font in listOf(1f, 2f)) for (dark in listOf(false, true)) {
            val clicks = mutableListOf<String>()
            render(320, font, dark) {
                com.kiyori.feature.browser.WebSessionBrowserTopBar(
                    currentUrl = "https://example.org", pageTitle = "A long current web page title",
                    detectedVideoCount = 8, showDetectedVideoBadge = true,
                    searchEngine = com.kiyori.runtime.browser.browser.WebSessionSearchEngine.BAIDU,
                    lastSearchQuery = "", isSearchEngineQuickSwitchBarVisible = false,
                    onBack = { clicks += "back" }, onOpenSearch = { clicks += "search" },
                    onShowDetectedVideos = { clicks += "media" }, onRefresh = { clicks += "refresh" },
                    onSelectQuickSearchEngine = {}, onDismissQuickSearchEngineBar = {},
                )
            }.use { rendered ->
                val actions = rendered.nodes().filter { it.config.getOrNull(SemanticsActions.OnClick) != null }
                assertEquals(4, actions.size)
                actions.forEach {
                    assertTrue("Action target: ${it.boundsInRoot}", it.boundsInRoot.width >= 48f && it.boundsInRoot.height >= 48f)
                    assertTrue(it.boundsInRoot.left >= 0 && it.boundsInRoot.right <= 320f)
                    it.config[SemanticsActions.OnClick].action!!.invoke()
                }
                assertEquals(listOf("back", "search", "media", "refresh"), clicks)
                rendered.capture("browser-320-$font-$dark")
            }
        }
    }

    @Test fun sharedStateAndAssistantRowsWrapWithoutLosingTheAction() {
        for (font in listOf(1f, 2f)) for (dark in listOf(false, true)) {
            var continued = false
            render(320, font, dark) {
                androidx.compose.foundation.layout.Column {
                    com.kiyori.ui.components.KiyoriStateMessage(
                        "No matching items", "Try another name or choose a different source.",
                        action = { androidx.compose.material3.TextButton(onClick = { continued = true }) {
                            androidx.compose.material3.Text("Choose a source")
                        } },
                    )
                    com.kiyori.feature.assistant.components.SettingItem(Icons.Outlined.Build,
                        "A long assistant setting", "The currently selected configuration", {})
                }
            }.use { rendered ->
                val actions = rendered.nodes().filter { it.config.getOrNull(SemanticsActions.OnClick) != null }
                assertEquals(2, actions.size)
                actions.forEach {
                    assertTrue(it.boundsInRoot.width >= 48f && it.boundsInRoot.height >= 48f)
                }
                assertTrue(actions.first().config[SemanticsActions.OnClick].action!!.invoke())
                assertTrue(continued)
                rendered.nodes().forEach { node ->
                    val results = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                    node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
                    results.forEach { layout ->
                        assertTrue("Text clipped: ${layout.layoutInput.text}",
                            layout.size.height >= layout.multiParagraph.height)
                    }
                }
                rendered.capture("state-320-$font-$dark")
            }
        }
    }

    @Test fun permissionChoicesRemainVisibleAndKeepTheirDistinctMeaning() {
        for (height in listOf(280, 640)) for (font in listOf(1f, 2f)) for (dark in listOf(false, true)) {
            val choices = mutableListOf<String>()
            render(320, font, dark, height = height) {
                com.kiyori.feature.permissions.PermissionRequestPanel(
                    toolName = "read_file", operationDescription = "Read the selected local document.",
                    onAllow = { choices += "allow" }, onDeny = { choices += "deny" },
                    onAlwaysAllow = { choices += "always" },
                )
            }.use { rendered ->
                val actions = rendered.nodes().filter { it.config.getOrNull(SemanticsActions.OnClick) != null }
                assertEquals(3, actions.size)
                actions.forEach {
                    val bounds = it.boundsInRoot
                    assertTrue("Permission target: $bounds", bounds.width >= 48f && bounds.height >= 48f)
                    assertTrue("Permission clipped: $bounds", bounds.top >= 0 && bounds.bottom <= height)
                    it.config[SemanticsActions.OnClick].action!!.invoke()
                }
                assertEquals(listOf("deny", "allow", "always"), choices)
                rendered.capture("permission-320-$height-$font-$dark")
            }
        }
    }

    @Test fun settingsRowsInheritCustomTextAndGrowWithLongDescriptions() {
        val typography = KiyoriTypography.copy(bodyMedium = KiyoriTypography.bodyMedium.copy(fontSize = 23.sp, lineHeight = 31.sp))
        for (font in listOf(1f, 2f)) for (dark in listOf(false, true)) {
            var opened = false
            render(320, font, dark, typography = typography) {
                KiyoriSettingsTheme {
                    com.kiyori.app.ai.shell.KiyoriSettingsRow(
                        "A long configuration title that must remain readable",
                        "The description explains the effect and the current permission requirements.",
                        com.kiyori.app.ai.shell.KiyoriSettingsRowKind.NAVIGATION,
                        onClick = { opened = true },
                    )
                }
            }.use { rendered ->
                val action = rendered.nodes().single { it.config.getOrNull(SemanticsActions.OnClick) != null }
                assertTrue(action.boundsInRoot.height >= 48f)
                action.config[SemanticsActions.OnClick].action!!.invoke()
                assertTrue(opened)
                rendered.nodes().forEach { node ->
                    val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                    node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
                    layouts.forEach { assertTrue(it.size.height >= it.multiParagraph.height) }
                }
                rendered.capture("settings-row-320-$font-$dark")
            }
        }
    }

    @Test fun searchHistoryActionsRemainSeparateAtLargeFontSizes() {
        for (font in listOf(1f, 2f)) for (editing in listOf(false, true)) {
            val events = mutableListOf<String>()
            render(320, font) {
                androidx.compose.foundation.layout.Column(Modifier.padding(16.dp)) {
                    com.kiyori.ui.components.KiyoriSearchHistoryPrivacyAction(false) { events += "privacy" }
                    com.kiyori.ui.components.SearchHistoryTag("A previously searched topic", editing,
                        { events += "open" }, { events += "delete" })
                    com.kiyori.ui.components.CompactHistoryAction("Done", MaterialTheme.colorScheme.primary) { events += "done" }
                }
            }.use { rendered ->
                val actions = rendered.nodes().filter {
                    it.config.getOrNull(SemanticsActions.OnClick) != null && !it.config.contains(SemanticsProperties.Disabled)
                }
                assertEquals(3, actions.size)
                actions.forEach {
                    val bounds = it.boundsInRoot
                    assertTrue("History target: $bounds", bounds.width >= 48f && bounds.height >= 48f)
                    assertTrue(bounds.left >= 0 && bounds.right <= 320f)
                    it.config[SemanticsActions.OnClick].action!!.invoke()
                }
                assertEquals(listOf("privacy", if (editing) "delete" else "open", "done"), events)
                rendered.capture("search-history-320-$font-$editing")
            }
        }
    }

    @Test fun historyCapsulesAreCompactAndCenteredInsideRealTouchTargets() {
        val queries = listOf("短", "一段较长的搜索历史 · A long previously searched topic")
        for (width in listOf(320, 600, 840)) for (font in listOf(1f, 1.5f, 2f))
            for (dark in listOf(false, true)) for (editing in listOf(false, true)) {
                val events = mutableListOf<String>()
                val scheme = if (dark) KiyoriDarkColorScheme else KiyoriLightColorScheme
                render(width, font, dark) {
                    androidx.compose.foundation.layout.Column(Modifier.padding(16.dp)) {
                        queries.forEach { query ->
                            com.kiyori.ui.components.SearchHistoryTag(query, editing,
                                { events += "open:$query" }, { events += "delete:$query" }, reserveDeleteSpace = true)
                        }
                        com.kiyori.ui.components.CompactHistoryAction("完成", scheme.primary) { events += "done" }
                    }
                }.use { rendered ->
                    val nodes = rendered.nodes()
                    val actions = nodes.filter { it.config.getOrNull(SemanticsActions.OnClick) != null }
                    actions.forEach { node ->
                        assertTrue("History target $width/$font: ${node.boundsInRoot}",
                            node.boundsInRoot.width >= 48 && node.boundsInRoot.height >= 48)
                        assertTrue(node.boundsInRoot.left >= 16 && node.boundsInRoot.right <= width - 16)
                    }
                    actions.indices.forEach { a -> (a + 1 until actions.size).forEach { b ->
                        assertFalse("History targets overlap", actions[a].boundsInRoot.overlaps(actions[b].boundsInRoot))
                    } }
                    val bitmap = rendered.bitmap()
                    try {
                        for (query in queries) {
                            val text = nodes.single { it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { t -> t.text == query } }
                            val target = actions.single { it.boundsInRoot.contains(text.boundsInRoot.center) }
                            val bounds = target.boundsInRoot
                            val paintedRows = (bounds.top.toInt() until bounds.bottom.toInt()).filter { y ->
                                (bounds.left.toInt() until bounds.right.toInt()).any { x ->
                                    bitmap.getPixel(x, y) == scheme.surfaceContainerHigh.toArgb()
                                }
                            }
                            assertTrue("Capsule has no visible surface", paintedRows.isNotEmpty())
                            val visualHeight = paintedRows.last() - paintedRows.first() + 1
                            if (font == 1f) assertEquals("Default capsule height", 32, visualHeight)
                            assertEquals("Text is not vertically centered", text.boundsInRoot.center.y,
                                (paintedRows.first() + paintedRows.last() + 1) / 2f, 1f)
                            assertEquals("Capsule is not centered in touch target", bounds.center.y,
                                (paintedRows.first() + paintedRows.last() + 1) / 2f, 1f)
                            val layouts = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                            text.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
                            assertTrue(layouts.all { it.size.height >= it.multiParagraph.height })
                        }
                        val doneText = nodes.single { it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { t -> t.text == "完成" } }
                        val done = actions.single { it.boundsInRoot.contains(doneText.boundsInRoot.center) }
                        assertEquals(done.boundsInRoot.center.y, doneText.boundsInRoot.center.y, 1f)
                    } finally { bitmap.recycle() }
                    // 点真实目标的上边缘（默认字号下在可视胶囊之外），验证没有丢失命中范围。
                    actions.filterNot { it.config.contains(SemanticsProperties.Disabled) }.forEach { node ->
                        rendered.tap(node.boundsInRoot.center.x, node.boundsInRoot.top + 1f)
                    }
                    assertEquals(queries.map { "${if (editing) "delete" else "open"}:$it" } + "done", events)
                    if (width == 320 && font != 1.5f) rendered.capture("history-compact-$font-$dark-$editing")
                }
            }
    }

    @Test fun mainNavigationUsesChromeSurfaceAndKeepsFiveIndependentTabs() {
        for (dark in listOf(false, true)) for (destination in com.kiyori.app.shell.PrimaryDestination.entries) {
            // 画布故意与chrome不同，防止背景与镂空继续误用background但白底测试恰巧通过。
            val scheme = (if (dark) KiyoriDarkColorScheme else KiyoriLightColorScheme)
                .copy(background = androidx.compose.ui.graphics.Color.Magenta)
            val events = mutableListOf<com.kiyori.app.shell.PrimaryDestination>()
            render(320, dark = dark, height = 160, scheme = scheme) {
                com.kiyori.app.shell.KiyoriBottomNavigation(destination, 1f, { events += it })
            }.use { rendered ->
                val tabs = rendered.nodes().filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
                assertEquals(5, tabs.size)
                assertEquals(1, tabs.count { it.config[SemanticsProperties.Selected] })
                val bitmap = rendered.bitmap()
                try {
                    assertEquals(scheme.surface.toArgb(), bitmap.getPixel(1, 159))
                    for (y in 110 until 160) for (x in 0 until 320) {
                        assertNotEquals("Background leaked into chrome or selected icon", scheme.background.toArgb(), bitmap.getPixel(x, y))
                    }
                } finally { bitmap.recycle() }
                tabs.forEach { rendered.tap(it.boundsInRoot.left + 1f, it.boundsInRoot.bottom - 1f) }
                assertEquals(com.kiyori.app.shell.PrimaryDestination.entries.toList(), events)
                rendered.capture("main-navigation-$dark-$destination")
            }
        }
    }

    @Test fun modelTagsKeepCopyAndDeleteUsableWithLongNamesAndLargeText() {
        for (font in listOf(1f, 2f)) for (dark in listOf(false, true)) {
            val events = mutableListOf<String>()
            render(320, font, dark) {
                com.kiyori.feature.settings.components.ModelNameTag(
                    "A long model identifier with a provider and precision suffix", true,
                    { events += "copy" }, { events += "delete" }, { events += "long" },
                    Modifier.padding(16.dp),
                )
            }.use { rendered ->
                val actions = rendered.nodes().filter { it.config.getOrNull(SemanticsActions.OnClick) != null }
                assertEquals(2, actions.size)
                actions.forEach {
                    assertTrue(it.boundsInRoot.width >= 48f && it.boundsInRoot.height >= 48f)
                    assertTrue(it.boundsInRoot.left >= 0f && it.boundsInRoot.right <= 320f)
                    it.config[SemanticsActions.OnClick].action!!.invoke()
                }
                assertEquals(listOf("copy", "delete"), events)
                val copy = actions.single { it.config.getOrNull(SemanticsActions.OnLongClick) != null }
                copy.config[SemanticsActions.OnLongClick].action!!.invoke()
                assertEquals(listOf("copy", "delete", "long"), events)
                rendered.capture("model-tag-320-$font-$dark")
            }
        }
    }

    @Test fun linkParsingActionsKeepRealSpaceInsideSharedSearchFields() {
        for (width in listOf(280, 320, 600)) for (font in listOf(1f, 2f)) for (dark in listOf(false, true)) {
            var submitted = false
            render(width, font, dark) {
                androidx.compose.foundation.layout.Column(Modifier.padding(16.dp)) {
                    com.kiyori.feature.bilibili.BiliParseField("BV1Example", {}, onSubmit = { submitted = true })
                }
            }.use { rendered ->
                val action = rendered.nodes().single {
                    it.config.getOrNull(SemanticsProperties.Role) == Role.Button &&
                        it.config.getOrNull(SemanticsActions.OnClick) != null && hasDescription(it) { label -> label == "解析链接" }
                }
                val bounds = action.boundsInRoot
                assertTrue("parse action $width/$font: $bounds", bounds.width >= 48f && bounds.height >= 48f)
                assertTrue(bounds.right <= width && bounds.left >= 0)
                val field = rendered.nodes().single { it.config.getOrNull(SemanticsActions.SetText) != null }
                assertTrue("action escaped input container", field.boundsInRoot.contains(bounds.center))
                assertTrue("no remaining input width", field.boundsInRoot.width - bounds.width >= 80f)
                action.config[SemanticsActions.OnClick].action!!.invoke()
                assertTrue(submitted)
                rendered.capture("link-parse-$width-$font-$dark")
            }
        }
    }

    @Test fun promptActionsKeepFullTargetsAndPreserveTextWhenCollapsed() {
        for (width in listOf(280, 600)) for (font in listOf(1f, 2f)) for (dark in listOf(false, true)) {
            val changes = mutableListOf<String>()
            render(width, font, dark) {
                androidx.compose.foundation.layout.Column(Modifier.padding(16.dp)) {
                    com.kiyori.feature.toolbox.screens.imagegeneration.LocalPromptEditor(
                        "A scene", {}, negative = "Keep this negative prompt", onNegative = { changes += it },
                    )
                }
            }.use { rendered ->
                val menu = rendered.nodes().single {
                    it.config.getOrNull(SemanticsProperties.Role) == Role.Button &&
                        hasDescription(it) { label -> label == "提示词操作" }
                }
                assertTrue(menu.boundsInRoot.width >= 48f && menu.boundsInRoot.height >= 48f)
                fun toggle() = rendered.nodes().single {
                    it.config.getOrNull(SemanticsActions.OnClick) != null &&
                        it.config.getOrNull(SemanticsActions.CustomActions) != null &&
                        it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == "负面提示词" }
                }
                repeat(2) {
                    val action = toggle()
                    assertTrue("negative prompt target", action.boundsInRoot.height >= 48f)
                    action.config[SemanticsActions.OnClick].action!!.invoke()
                    rendered.settle()
                }
                assertTrue("Collapsing must not edit the prompt", changes.isEmpty())
                assertTrue(rendered.nodes().any {
                    it.config.getOrNull(SemanticsProperties.EditableText)?.text == "Keep this negative prompt"
                })
                rendered.capture("prompt-actions-$width-$font-$dark")
            }
        }
    }

    @Test fun episodeActionsRemainSeparateAcrossAdaptiveColumns() {
        for (width in listOf(280, 320, 600, 840)) for (font in listOf(1f, 2f)) {
            val events = mutableListOf<String>()
            render(width, font) {
                com.kiyori.feature.anime.AnimeWatchContent(
                    subject = com.kiyori.feature.anime.AnimeSubject(1, "Test subject"),
                    library = com.kiyori.feature.anime.AnimeLibraryState(), rules = emptyList(),
                    selectedRule = "test", onRule = {}, keyword = "", onKeyword = {}, sources = null,
                    roads = listOf(com.kiyori.feature.anime.AnimeRoad("Test road", (0..2).map {
                        com.kiyori.feature.anime.AnimeEpisode("Episode $it", "https://example.org/$it")
                    })), roadIndex = 0, onRoad = {}, onSearch = {}, onSource = {},
                    onPlay = { events += "play:$it" }, onDownload = { events += "download:$it" },
                    onBatchDownload = {}, onRules = {}, onAlias = {}, onEditAliases = {},
                    sourcePage = "https://example.org", onEpisodeWeb = { events += "web:$it" },
                )
            }.use { rendered ->
                // LazyColumn只组合当前窗口；逐行滚动验证，不能把屏外项目缺席当作动作丢失。
                val columns = (width / (192f * font)).toInt().coerceIn(1, 3)
                for (row in (0..2).toList().chunked(columns).indices) {
                    val scroll = rendered.nodes().single {
                        it.config.getOrNull(SemanticsActions.ScrollToIndex) != null &&
                            it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null
                    }
                    assertTrue(scroll.config[SemanticsActions.ScrollToIndex].action!!.invoke(3 + row))
                    rendered.settle()
                    val rowEpisodes = (0..2).toList().chunked(columns)[row]
                    val actions = rendered.nodes().filter {
                        it.config.getOrNull(SemanticsProperties.Role) == Role.Button &&
                            it.config.getOrNull(SemanticsActions.OnClick) != null && hasDescription(it) { label ->
                                rowEpisodes.any { episode -> listOf("播放Episode $episode", "下载Episode $episode", "打开Episode $episode").any(label::startsWith) }
                            }
                    }
                    assertEquals("row $row at $width/$font", rowEpisodes.size * 3, actions.size)
                    actions.forEach { node ->
                        val bounds = node.boundsInRoot
                        assertTrue("episode action $width/$font: $bounds", bounds.width >= 48f && bounds.height >= 48f)
                        assertTrue(bounds.left >= 0 && bounds.right <= width && bounds.top >= 0 && bounds.bottom <= 1000)
                        node.config[SemanticsActions.OnClick].action!!.invoke()
                    }
                    actions.indices.forEach { a -> (a + 1 until actions.size).forEach { b ->
                        assertFalse("actions overlap", actions[a].boundsInRoot.overlaps(actions[b].boundsInRoot))
                    } }
                }
                assertEquals((0..2).flatMap { listOf("play:$it", "download:$it", "web:$it") }.toSet(), events.toSet())
                rendered.capture("episodes-$width-$font")
            }
        }
    }

    @Test fun messageLocatorFavoriteRemainsDistinctAtLargeTextSizes() {
        for (width in listOf(280, 320, 600)) for (font in listOf(1f, 2f)) {
            var favorite = false
            var opened = false
            render(width, font) {
                com.kiyori.feature.chat.components.ChatMessageLocatorRow(
                    index = 9999,
                    preview = com.ai.assistance.operit.data.model.ChatMessageLocatorPreview(
                        timestamp = 1L, sender = "user", previewContent = "A message to locate",
                        contentLength = 19, displayMode = "NORMAL", isFavorite = false,
                    ),
                    isFavorite = false, isCurrent = false, maxMessageLength = 30, searchQuery = "",
                    onToggleFavorite = { favorite = true }, onClick = { opened = true },
                )
            }.use { rendered ->
                val button = rendered.nodes().single { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }
                val bounds = button.boundsInRoot
                assertTrue("favorite $width/$font: $bounds", bounds.width >= 48 && bounds.height >= 48)
                assertTrue(bounds.left >= 0 && bounds.right <= width)
                button.config[SemanticsActions.OnClick].action!!.invoke()
                assertTrue(favorite)
                assertFalse(opened)
                rendered.capture("message-locator-$width-$font")
            }
        }
    }

    @Test fun extensionSearchClearKeepsInputSpaceAndCallsOriginalCallback() {
        for (width in listOf(280, 600)) for (font in listOf(1f, 2f)) {
            var result: String? = null
            render(width, font) {
                com.kiyori.feature.extensions.screens.PackageManagerSearchField(
                    "Keep search", { result = it }, com.ai.assistance.operit.R.string.clear, false,
                )
            }.use { rendered ->
                val action = rendered.nodes().single { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }
                assertTrue(action.boundsInRoot.width >= 48 && action.boundsInRoot.height >= 48)
                val field = rendered.nodes().single { it.config.getOrNull(SemanticsActions.SetText) != null }
                assertTrue(field.boundsInRoot.width >= 80)
                assertFalse(field.boundsInRoot.overlaps(action.boundsInRoot))
                action.config[SemanticsActions.OnClick].action!!.invoke()
                assertEquals("", result)
                rendered.capture("extension-search-$width-$font")
            }
        }
    }

    private fun hasDescription(node: SemanticsNode, predicate: (String) -> Boolean): Boolean =
        node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any(predicate) ||
            node.children.any { hasDescription(it, predicate) }

    private fun render(
        width: Int,
        font: Float = 1f,
        dark: Boolean = false,
        height: Int = 1000,
        typography: androidx.compose.material3.Typography = KiyoriTypography,
        scheme: androidx.compose.material3.ColorScheme = if (dark) KiyoriDarkColorScheme else KiyoriLightColorScheme,
        content: @Composable () -> Unit,
    ): Rendered {
        // 屏幕配置与测量窗口一致，否则DecorView下一帧会把宽屏测试重新约束为默认320dp。
        org.robolectric.RuntimeEnvironment.setQualifiers("w${width}dp-h${height}dp-mdpi")
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val view = ComposeView(controller.get())
        view.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, font)) {
                KiyoriTheme(colorScheme = scheme, typography = typography, content = content)
            }
        }
        controller.get().setContentView(view)
        controller.visible()
        repeat(6) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, width, height)
        }
        return Rendered(view) { view.disposeComposition(); controller.pause().stop().destroy() }
    }

    private class Rendered(val view: ComposeView, val dispose: () -> Unit) : java.io.Closeable {
        fun settle() {
            repeat(6) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
                view.measure(View.MeasureSpec.makeMeasureSpec(view.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(view.height, View.MeasureSpec.EXACTLY))
                view.layout(0, 0, view.width, view.height)
            }
        }

        fun nodes(): List<SemanticsNode> {
            fun visit(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::visit)
            return visit((view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
        }

        fun bitmap(): android.graphics.Bitmap {
            val bitmap = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
            view.draw(android.graphics.Canvas(bitmap))
            return bitmap
        }

        fun tap(x: Float, y: Float) {
            val now = android.os.SystemClock.uptimeMillis()
            listOf(android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP).forEach { action ->
                val event = android.view.MotionEvent.obtain(now, now + 16, action, x, y, 0)
                try { view.dispatchTouchEvent(event) } finally { event.recycle() }
            }
            settle()
        }

        fun capture(name: String) {
            val bitmap = bitmap()
            try {
                val file = File("build/outputs/ui-design/$name.png")
                file.parentFile!!.mkdirs()
                file.outputStream().use { assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
            } finally { bitmap.recycle() }
        }

        override fun close() = dispose()
    }
}
