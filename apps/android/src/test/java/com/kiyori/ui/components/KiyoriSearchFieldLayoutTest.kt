package com.kiyori.ui.components

import android.app.Application
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import com.kiyori.feature.documents.DocumentContent
import com.kiyori.feature.documents.DocumentFindPage
import com.kiyori.feature.documents.DocumentFindState
import com.kiyori.feature.documents.DocumentKind
import com.kiyori.feature.documents.DocumentSearch
import com.kiyori.feature.documents.DocumentSection
import com.kiyori.feature.documents.DocumentViewerFindBar
import com.kiyori.feature.documents.DocumentViewerMode
import com.kiyori.feature.documents.WorkspaceDocument
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KiyoriSearchFieldLayoutTest {
    @Test fun textFindDoesNotSkipFirstResultAndImmediatelyRetiresLoadingTargets() {
        val content = DocumentContent(listOf(DocumentSection("章", "abc abc")), "abc abc")
        val doc = WorkspaceDocument("doc", "示例.txt", "/demo", null, DocumentKind.TEXT, File("unused"), content)
        val query = DocumentSearch("abc")
        val ready = DocumentFindState(page = DocumentFindPage.scan(doc, content.sections, query))
        var result by mutableStateOf(ready)
        var index by mutableIntStateOf(-1)
        renderKiyoriLayout(280, font = 2f, height = 400) {
            DocumentViewerFindBar(
                DocumentViewerMode.READ, query, {}, result, index, "", {}, false, {}, enabled = true,
                onSelect = { index = it }, onClose = {}, onReplace = { fail() },
            )
        }.use { rendered ->
            fun tap(label: String) {
                val icon = rendered.nodes().single { it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf(label) }
                val bounds = icon.boundsInRoot
                rendered.tap(bounds.center.x, bounds.center.y)
                rendered.settle()
            }
            tap("下一个匹配")
            assertEquals(0, index)
            tap("上一个匹配")
            assertEquals(1, index)
            result = DocumentFindState(loading = true)
            rendered.settle()
            tap("下一个匹配")
            assertEquals(1, index)
        }
    }

    @Test fun officeFindKeepsClearCloseAndMatchNavigationSeparate() {
        val events = mutableListOf<String>()
        renderKiyoriLayout(280, font = 2f, height = 320) {
            com.kiyori.feature.documents.DocumentOfficeFindBar(
                search = com.kiyori.feature.documents.DocumentSearch(query = "abc"),
                onSearch = { events += it.query }, loading = true, error = null, truncated = false,
                matches = emptyList(), matchIndex = 0, onSelect = { fail() }, onClose = { events += "close" },
            )
        }.use { rendered ->
            val buttons = listOf("清空查找词", "关闭查找", "上一个匹配", "下一个匹配").map { label ->
                val icon = rendered.nodes().single { it.config.getOrNull(SemanticsProperties.ContentDescription) == listOf(label) }
                rendered.nodes().single { it.config.getOrNull(SemanticsProperties.Role) == Role.Button &&
                    it.boundsInRoot.contains(icon.boundsInRoot.center) }.boundsInRoot
            }
            assertTrue("Document actions: $buttons", buttons.all { it.width >= 48 && it.height >= 48 })
            buttons.take(2).forEach { rendered.tap(it.center.x, it.center.y) }
            assertEquals(listOf("", "close"), events)
            rendered.capture("document-find-large")
        }
    }

    @Test fun longHintsKeepTheFieldHeightAndAccessibleNameWhileTyping() {
        val hint = "Search titles, performers, albums or the name of a local file"
        for (font in listOf(1f, 2f)) for (dark in listOf(false, true)) {
            var value by mutableStateOf("")
            renderKiyoriLayout(280, font, dark, height = 120) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.padding(16.dp)) {
                        KiyoriSearchField(value, { value = it }, Modifier.fillMaxWidth(), placeholder = hint,
                            leadingIcon = { Icon(Icons.Outlined.Search, null) },
                            trailingIcon = if (value.isEmpty()) null else {
                                { IconButton(onClick = { value = "" }) { Icon(Icons.Outlined.Clear, "Clear") } }
                            })
                    }
                }
            }.use { rendered ->
                fun field() = rendered.nodes().single { it.config.getOrNull(SemanticsActions.SetText) != null }
                val before = field().boundsInRoot
                assertEquals(listOf(hint), field().config[SemanticsProperties.ContentDescription])
                if (font == 1f) assertEquals(48f, before.height, 1f)
                rendered.capture("search-hint-$font-$dark")
                assertTrue(field().config[SemanticsActions.SetText].action!!.invoke(androidx.compose.ui.text.AnnotatedString("query")))
                rendered.settle()
                assertEquals("query", value)
                assertEquals("query", field().config[SemanticsProperties.EditableText].text)
                assertEquals(listOf(hint), field().config[SemanticsProperties.ContentDescription])
                assertEquals(before.height, field().boundsInRoot.height, 1f)
                rendered.capture("search-content-$font-$dark")
                val clear = rendered.nodes().single { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }
                assertTrue("Clear target: ${clear.boundsInRoot}", clear.boundsInRoot.width >= 48 && clear.boundsInRoot.height >= 48)
                rendered.tap(clear.boundsInRoot.left + 2, clear.boundsInRoot.center.y)
                assertEquals("", value)
            }
        }
    }

    @Test fun selectorCannotConsumeTheEditorOrTrailingActionsEvenInRtl() {
        for (direction in LayoutDirection.entries) {
            val clicks = mutableListOf<Int>()
            renderKiyoriLayout(280, font = 2f, height = 120) {
                CompositionLocalProvider(LocalLayoutDirection provides direction) {
                    Column(Modifier.padding(16.dp)) {
                        KiyoriSearchField("song", {}, Modifier.fillMaxWidth(),
                            placeholder = "Search", flexibleLeading = true,
                            leadingIcon = {
                                TextButton(onClick = { clicks += 0 }, contentPadding = PaddingValues(0.dp)) {
                                    Text("A very long source", style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            },
                            trailingWidth = 96.dp,
                            trailingIcon = {
                                Row {
                                    for (i in 1..2) IconButton(onClick = { clicks += i }, Modifier.size(48.dp)) {
                                        Icon(if (i == 1) Icons.Outlined.Clear else Icons.Outlined.Search, "Button $i")
                                    }
                                }
                            })
                    }
                }
            }.use { rendered ->
                val buttons = rendered.nodes().filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Button }
                assertEquals(3, buttons.size)
                val bounds = buttons.map { it.boundsInRoot }
                assertTrue("Actions: $bounds", bounds.all { it.width >= 48 && it.height >= 48 })
                assertTrue("No room for editing $bounds", 248f - 16f - bounds.sumOf { it.width.toDouble() } >= 80)
                bounds.forEach { rendered.tap(it.center.x, it.center.y) }
                assertEquals(listOf(0, 1, 2), clicks)
                rendered.capture("search-actions-$direction")
            }
        }
    }

    @Test fun explicitNamesAndFormatGuidanceSurviveSharedDecoration() {
        renderKiyoriLayout(320, font = 1.5f, height = 340) {
            Column(Modifier.padding(16.dp)) {
                KiyoriSearchField("", {}, Modifier.semantics { contentDescription = "Tools" },
                    placeholder = "Name or purpose")
                Spacer(Modifier.height(12.dp))
                KiyoriSearchField("", {}, label = "File name", placeholder = "Example: report.*")
            }
        }.use { rendered ->
            val fields = rendered.nodes().filter { it.config.getOrNull(SemanticsActions.SetText) != null }
            assertEquals(listOf("Tools", "File name"), fields.flatMap { it.config[SemanticsProperties.ContentDescription] })
            assertTrue(rendered.nodes().any {
                it.config.getOrNull(SemanticsProperties.Text)?.any { text -> text.text == "Example: report.*" } == true
            })
            rendered.capture("search-format")
        }
    }
}
