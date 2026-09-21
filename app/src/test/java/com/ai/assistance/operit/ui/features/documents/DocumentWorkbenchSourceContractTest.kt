package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DocumentWorkbenchSourceContractTest {
    private val root = File(System.getProperty("user.dir"), "src/main/java")

    @Test fun `library routes search to shared document index and sessions to workspace`() {
        val library = File(root, "com/ai/assistance/operit/ui/features/documents/DocumentLibraryScreen.kt").readText()
        val search = File(root, "com/ai/assistance/operit/ui/features/documents/DocumentSearchScreen.kt").readText()
        val windows = File(root, "com/ai/assistance/operit/ui/features/documents/DocumentWindowsScreen.kt").readText()
        val top = File(root, "com/ai/assistance/operit/ui/features/documents/DocumentTopBar.kt").readText()
        assertFalse(library.contains("继续当前文档"))
        assertFalse(library.contains("办公工具"))
        assertFalse(library.contains("OutlinedTextField("))
        assertTrue(search.contains("KiyoriFileSearchPage(manager"))
        assertTrue(search.contains("documentSearch = true, consumeInsets = false"))
        assertFalse(search.contains("scanFileManagerCategories("))
        assertFalse(search.contains("catalog.enter("))
        assertTrue(windows.contains("workspace.openedDocuments"))
        assertTrue(windows.contains("workspace.recentlyClosed"))
        assertTrue(top.contains("WebSessionBrowserWindowCountIcon(count)"))
    }

    @Test fun `document settings own an opaque themed page and no caller adds a second safe area`() {
        val settings = File(root, "com/ai/assistance/operit/ui/features/documents/DocumentSettingsScreen.kt").readText()
        assertTrue(settings.contains("KiyoriSettingsTheme {"))
        assertTrue(settings.contains("Surface(modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background)"))
        assertTrue(settings.contains("KiyoriCollapsingSettingsPage(title = \"文档工作台\""))
        assertFalse(settings.contains("Slider("))
        val shell = File(root, "com/kiyori/app/shell/KiyoriAppShell.kt").readText()
        val route = shell.substringAfter("KiyoriSettingsRoute.DOCUMENT_WORKBENCH ->").substringBefore("KiyoriSettingsRoute.MORE_FEATURES ->")
        assertFalse(route.contains("safeDrawingPadding"))
        val host = File(root, "com/ai/assistance/operit/ui/features/documents/DocumentWorkbenchHost.kt").readText()
        val settingsBranch = host.substringAfter("if (settings) {").substringBefore("val viewing =")
        assertTrue(settingsBranch.contains("DocumentSettingsScreen(workspace"))
        assertFalse(settingsBranch.contains("safeDrawingPadding"))
        assertTrue(host.contains("if (viewing) Modifier else Modifier.safeDrawingPadding()"))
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
        val manager = File(root, "com/ai/assistance/operit/ui/features/toolbox/screens/filemanager/viewmodel/FileManagerViewModel.kt").readText()
        assertFalse(manager.contains("var textDocument"))
        assertFalse(manager.contains("fun saveTextCopy"))
        val directory = File(root, "com/ai/assistance/operit/ui/features/documents")
        assertTrue(directory.listFiles()!!.filter { it.extension == "kt" }.all { !it.readText().contains("WebView(") })
    }

    @Test fun `office handoff is routed as immutable compose input`() {
        val workspace = File(root, "com/ai/assistance/operit/ui/features/documents/DocumentWorkspace.kt").readText()
        val model = File(root, "com/ai/assistance/operit/ui/features/documents/DocumentModel.kt").readText()
        val compose = File(root, "com/ai/assistance/operit/ui/common/composedsl/ToolPkgComposeDslScreen.kt").readText()
        val bridge = File(root, "com/ai/assistance/operit/core/tools/javascript/JsComposeDslBridge.kt").readText()
        assertTrue(workspace.contains("prepareOfficeHandoff"))
        assertTrue(workspace.contains("office-handoff"))
        assertTrue(model.contains("document_handoff_read_only"))
        assertTrue(compose.contains("\"routeArgs\" to routeArgs"))
        assertTrue(bridge.contains("routeArgs: runtime.routeArgs"))
    }
}
