package com.kiyori.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.data.agent.AgentProjectFolder
import com.kiyori.feature.chat.details.WorkbenchDraftFolderRemoval
import com.kiyori.feature.chat.details.WorkbenchProjectFolderRow
import com.kiyori.feature.chat.details.workbenchProjectChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class InteractionAccessibilityTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun KiyoriRenderedLayout.action(label: Int, number: Int) = nodes().single {
        it.config.getOrNull(SemanticsProperties.ContentDescription) ==
            listOf(view.context.getString(label, number))
    }.let { icon ->
        val center = icon.boundsInRoot.center
        nodes().filter {
            SemanticsActions.OnClick in it.config && it.boundsInRoot.contains(center)
        }.minBy { it.boundsInRoot.width }.also {
            assertTrue(it.boundsInRoot.width >= 48f && it.boundsInRoot.height >= 48f)
        }
    }

    @Test fun projectFolderActionTracksHostAndRechecksDirectoryAtClick() {
        val directory = temporary.newFolder()
        val folder = AgentProjectFolder("project", directory.absolutePath)
        var canOpen by mutableStateOf(false)
        var busy by mutableStateOf(false)
        val opened = mutableListOf<String>()
        val copied = mutableListOf<String>()
        var focused = 0
        renderKiyoriLayout(280, font = 2f) {
            WorkbenchProjectFolderRow(
                folder, "title", isSingleFolder = false, isPrimary = false, isActive = false,
                enabled = !busy, onSelectFocus = { focused++ }, folderNumber = 2,
                openDirectory = if (canOpen) ({ path -> opened.add(path) }) else null,
                onCopyPath = { copied.add(it) },
            )
        }.use { ui ->
            fun press(label: Int) {
                val center = ui.action(label, 2).boundsInRoot.center
                ui.tap(center.x, center.y)
            }
            press(R.string.workbench_copy_project_folder)
            canOpen = true
            ui.settle()
            press(R.string.workbench_open_project_folder)
            assertTrue(directory.delete())
            press(R.string.workbench_open_project_folder)
            busy = true
            ui.settle()
            press(R.string.workbench_copy_project_folder)
            ui.action(R.string.workbench_copy_project_folder, 2)
                .config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
            assertEquals(listOf(folder.path), opened)
            assertEquals(listOf(folder.path, folder.path), copied)
            assertEquals(0, focused)
        }
    }

    @Test fun projectDraftRemovalNamesPositionAndDoesNotRemoveTheFollowingRowOnRepeat() {
        val paths = mutableStateListOf("one", "two", "three")
        var busy by mutableStateOf(true)
        renderKiyoriLayout(280, locale = "es") {
            Column {
                paths.forEachIndexed { index, path ->
                    WorkbenchDraftFolderRemoval(paths, index, path, busy)
                }
            }
        }.use { ui ->
            ui.action(R.string.workbench_remove_draft_folder, 2)
                .config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
            assertEquals(listOf("one", "two", "three"), paths.toList())
            busy = false
            ui.settle()
            val second = ui.action(R.string.workbench_remove_draft_folder, 2)
            val click = requireNotNull(second.config[SemanticsActions.OnClick].action)
            click()
            click()
            ui.settle()
            assertEquals(listOf("one", "three"), paths.toList())
            ui.action(R.string.workbench_remove_draft_folder, 2)
        }
    }

    @Test fun projectChoiceDistinguishesCurrentFromBusyAndOnlyDispatchesWhenAvailable() {
        var current by mutableStateOf(true)
        var busy by mutableStateOf(false)
        var calls = 0
        renderKiyoriLayout(280) {
            Box(Modifier.size(64.dp).workbenchProjectChoice(current, busy) { calls++ })
        }.use { ui ->
            for ((selected, loading) in listOf(true to false, false to true, false to false)) {
                current = selected
                busy = loading
                ui.settle()
                val choice = ui.nodes().single { SemanticsProperties.Selected in it.config }
                assertEquals(current, choice.config[SemanticsProperties.Selected])
                assertEquals(current || busy, SemanticsProperties.Disabled in choice.config)
                if (current || busy) choice.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke()
                val center = choice.boundsInRoot.center
                ui.tap(center.x, center.y)
                assertEquals(if (current || busy) 0 else 1, calls)
            }
        }
    }
}
