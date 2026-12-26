package com.kiyori.feature.documents

import java.io.File
import org.junit.Assert.*
import org.junit.Test

class DocumentWorkbenchSourceContractTest {
    private val root = File(System.getProperty("user.dir"), "src/main/java")

    @Test fun `library routes search to shared document index and sessions to workspace`() {
        val library = File(root, "com/kiyori/feature/documents/DocumentLibraryScreen.kt").readText()
        val search = File(root, "com/kiyori/feature/documents/DocumentSearchScreen.kt").readText()
        val windows = File(root, "com/kiyori/feature/documents/DocumentWindowsScreen.kt").readText()
        val top = File(root, "com/kiyori/feature/documents/DocumentTopBar.kt").readText()
        assertFalse(library.contains("继续当前文档"))
        assertFalse(library.contains("办公工具"))
        assertFalse(library.contains("OutlinedTextField("))
        assertTrue(search.contains("KiyoriFileSearchPage(manager"))
        assertTrue(search.contains("documentSearch = true, consumeInsets = true"))
        assertTrue(search.contains("WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)"))
        assertFalse(search.contains(".safeDrawingPadding("))
        assertFalse(search.contains("scanFileManagerCategories("))
        assertFalse(search.contains("catalog.enter("))
        assertTrue(windows.contains("workspace.openedDocuments"))
        assertTrue(windows.contains("workspace.recentlyClosed"))
        assertTrue(top.filterNot(Char::isWhitespace).contains("WebSessionBrowserWindowCountIcon(count=count,modifier=Modifier.size(20.dp),)"))
    }

    @Test fun `document settings own an opaque themed page and no caller adds a second safe area`() {
        val settings = File(root, "com/kiyori/feature/documents/DocumentSettingsScreen.kt").readText()
        assertTrue(settings.contains("KiyoriSettingsTheme {"))
        assertTrue(settings.contains("Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background)"))
        assertTrue(settings.contains("KiyoriCollapsingSettingsPage(title = \"文档工作台\""))
        assertFalse(settings.contains("Slider("))
        val shell = File(root, "com/kiyori/app/shell/KiyoriAppShell.kt").readText()
        assertFalse(shell.contains("DocumentSettingsScreen"))
        val host = File(root, "com/kiyori/feature/documents/DocumentWorkbenchHost.kt").readText()
        val settingsBranch = host.substringAfter("if (settings) {").substringBefore("} else {")
        assertTrue(settingsBranch.contains("DocumentSettingsScreen(workspace"))
        assertFalse(settingsBranch.contains("safeDrawingPadding"))
        // 边到边宿主只处理 IME，安全区由各页的工具栏和共用搜索页消费一次。
        assertFalse(host.contains(".safeDrawingPadding("))
        assertTrue(host.contains(".imePadding()"))
        assertTrue(host.contains(".kiyoriMistBackdrop(mist, appearance = resolvedAppearance)"))
        val searchPage = File(root, "com/kiyori/app/ai/shell/KiyoriFileSearchPage.kt").readText()
        assertTrue(searchPage.contains("if (consumeInsets) Modifier.safeDrawingPadding().imePadding() else Modifier"))
    }

    @Test fun `one shell host and a distinct office route preserve source without drawer gating`() {
        val shell = File(root, "com/kiyori/app/shell/KiyoriAppShell.kt").readText()
        val app = File(root, "com/kiyori/app/KiyoriApp.kt").readText()
        assertEquals(1, Regex("DocumentWorkbenchHost\\(").findAll(shell).count())
        assertTrue(shell.contains("DocumentWorkbenchHost(onOpenOffice = onOpenDocumentOffice,"))
        assertTrue(shell.contains("fileManagerViewModel?.categoryCatalog?.invalidate()"))
        val office = app.substringAfter("onOpenDocumentOffice = {").substringBefore("onOpenAiHome =")
        assertTrue(office.contains("routerState.navigate("))
        assertTrue(office.contains("reuseOnTop = false"))
        assertFalse(office.contains("selectAiDrawerEntry("))
        assertTrue(app.contains("documentReturn?.first == routerState.currentEntry.instanceId"))
        assertTrue(app.contains("updateShellState(documentReturn.second)"))
    }

    @Test fun `file manager has no parallel text buffer and readers never start a web runtime`() {
        val manager = File(root, "com/kiyori/feature/files/viewmodel/FileManagerViewModel.kt").readText()
        assertFalse(manager.contains("var textDocument"))
        assertFalse(manager.contains("fun saveTextCopy"))
        val directory = File(root, "com/kiyori/feature/documents")
        assertTrue(directory.listFiles()!!.filter { it.extension == "kt" }.all { !it.readText().contains("WebView(") })
    }

    @Test fun `office handoff is routed as immutable compose input`() {
        val workspace = File(root, "com/kiyori/feature/documents/DocumentWorkspace.kt").readText()
        val model = File(root, "com/kiyori/feature/documents/DocumentModel.kt").readText()
        val compose = File(root, "com/kiyori/ui/common/composedsl/ToolPkgComposeDslScreen.kt").readText()
        val bridge = File(root, "com/kiyori/runtime/tools/javascript/JsComposeDslBridge.kt").readText()
        assertTrue(workspace.contains("prepareOfficeHandoff"))
        assertTrue(workspace.contains("office-handoff"))
        assertTrue(model.contains("document_handoff_read_only"))
        assertTrue(compose.contains("\"routeArgs\" to routeArgs"))
        assertTrue(bridge.contains("routeArgs: runtime.routeArgs"))
    }
}
