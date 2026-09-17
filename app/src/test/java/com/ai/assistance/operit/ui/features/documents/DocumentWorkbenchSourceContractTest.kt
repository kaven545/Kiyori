package com.ai.assistance.operit.ui.features.documents

import org.junit.Assert.*
import org.junit.Test
import java.io.File

class DocumentWorkbenchSourceContractTest {
    private val root = File(System.getProperty("user.dir"), "src/main/java")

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
}
