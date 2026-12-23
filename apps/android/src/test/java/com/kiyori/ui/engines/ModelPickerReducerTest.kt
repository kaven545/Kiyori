package com.kiyori.ui.engines

import com.kiyori.capability.engines.ChoiceConsentToken
import com.kiyori.capability.engines.ChoiceImpact
import com.kiyori.capability.engines.ChoiceKey
import com.kiyori.capability.engines.EngineId
import com.kiyori.capability.engines.ModelRow
import com.kiyori.capability.engines.ModelRowGroup
import com.kiyori.capability.engines.ModelRowIconKind
import com.kiyori.capability.engines.ModelRowStatus
import com.kiyori.capability.engines.RuntimeRegistration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * B04-01 .. B04-05 + Chapter 13.1 picker fixture assertions:
 * - Opening, switching tabs, searching, dismissing, and late catalog arrivals produce ZERO writes
 * - Double-tapping a row while saving triggers at most ONE commit effect
 * - Consent and branch subpages step back cleanly inside the single-layer sheet without losing search/scroll
 * - Account change or chat switch immediately invalidates pending confirmation
 */
class ModelPickerReducerTest {

    private val kiyoriInst = RuntimeRegistration.BUILTIN_KIYORI.instanceKey()
    private val codexInst = RuntimeRegistration.COMPANION_CODEX.instanceKey()

    private val r1 = ModelRow(
        rowKey = ChoiceKey(EngineId.KIYORI, kiyoriInst, "existing_config", "cfg_1", "OPENAI", "sample-text"),
        group = ModelRowGroup.CURRENT,
        title = "示例模型",
        subtitle = "工作 API",
        iconKind = ModelRowIconKind.CLOUD,
        status = ModelRowStatus.READY,
        isSelected = true,
    )
    private val r2 = ModelRow(
        rowKey = ChoiceKey(EngineId.KIYORI, kiyoriInst, "chatgpt_plan", "opaque_2", "openai_chatgpt_plan", "sample-text"),
        group = ModelRowGroup.AVAILABLE,
        title = "示例模型",
        subtitle = "套餐 · 个人",
        iconKind = ModelRowIconKind.SPARK,
        status = ModelRowStatus.READY,
    )
    private val r3 = ModelRow(
        rowKey = ChoiceKey(EngineId.CODEX, codexInst, "codex_managed", "partition_demo", "openai", "sample-code"),
        group = ModelRowGroup.AVAILABLE,
        title = "Atlas Code",
        subtitle = "官方登录 · 工作",
        iconKind = ModelRowIconKind.CODE,
        status = ModelRowStatus.READY,
    )

    @Test
    fun `B04-01 browsing tabs, searching, dismissing, and late catalog produce zero writes`() {
        var s = ModelPickerState()
        s = ModelPickerReducer.reduce(s, ModelPickerEvent.Open("chat_a", EngineId.KIYORI, r1.rowKey)).state
        assertTrue(s.isOpen)
        assertEquals(0, s.commitRequestedCount)

        // Browse Codex -> DSH -> Kiyori
        val t1 = ModelPickerReducer.reduce(s, ModelPickerEvent.SelectTab(EngineId.CODEX))
        assertNull(t1.effect)
        assertEquals(EngineId.CODEX, t1.state.browseEngine)
        assertEquals(EngineId.KIYORI, t1.state.activeEngine)
        assertEquals(r1.rowKey, t1.state.selectedRowKey)

        val t2 = ModelPickerReducer.reduce(t1.state, ModelPickerEvent.SelectTab(EngineId.DEEPSEEK_HARNESS))
        assertNull(t2.effect)
        assertEquals(0, t2.state.commitRequestedCount)

        // Dismiss
        val t3 = ModelPickerReducer.reduce(t2.state, ModelPickerEvent.Dismiss)
        assertFalse(t3.state.isOpen)
        assertEquals(0, t3.state.commitRequestedCount)
        assertEquals(r1.rowKey, t3.state.selectedRowKey)

        // Late catalog arrives while closed -> stays closed, zero writes
        val t4 = ModelPickerReducer.reduce(t3.state, ModelPickerEvent.LateCatalogArrived("chat_a", EngineId.CODEX))
        assertFalse(t4.state.isOpen)
        assertNull(t4.effect)
        assertEquals(0, t4.state.commitRequestedCount)
    }

    @Test
    fun `B04-02 double-clicking an available row emits only one CommitSelection effect`() {
        var s = ModelPickerReducer.reduce(
            ModelPickerState(),
            ModelPickerEvent.Open("chat_a", EngineId.KIYORI, r1.rowKey),
        ).state

        val first = ModelPickerReducer.reduce(s, ModelPickerEvent.ClickRow(r2, ChoiceImpact.Allowed))
        assertTrue(first.state.saving)
        assertTrue(first.effect is ModelPickerEffect.CommitSelection)
        assertEquals(1, first.state.commitRequestedCount)

        // Rapid second tap while saving is ignored
        val second = ModelPickerReducer.reduce(first.state, ModelPickerEvent.ClickRow(r2, ChoiceImpact.Allowed))
        assertNull(second.effect)
        assertEquals(1, second.state.commitRequestedCount)
    }

    @Test
    fun `B04-05 layered back navigation exits subpage, clears query, collapses search, then closes`() {
        var s = ModelPickerReducer.reduce(
            ModelPickerState(),
            ModelPickerEvent.Open("chat_a", EngineId.KIYORI, r1.rowKey),
        ).state
        s = ModelPickerReducer.reduce(s, ModelPickerEvent.ToggleSearch).state
        s = ModelPickerReducer.reduce(s, ModelPickerEvent.UpdateQuery("示例")).state
        val consent = ChoiceImpact.RequiresConsent(
            title = "确认使用来源",
            body = "desc",
            billingScope = "套餐 · 个人",
            targetModelLabel = "示例模型",
            token = ChoiceConsentToken("tok1", "chat_a", r1.rowKey, r2.rowKey, "chatgpt_plan", 7L, 1000L, 9000L),
        )
        s = ModelPickerReducer.reduce(s, ModelPickerEvent.ClickRow(r2, consent)).state
        assertEquals(ModelPickerSubpage.CONSENT, s.subpage)

        // Back 1: exit consent subpage, preserving query!
        s = ModelPickerReducer.reduce(s, ModelPickerEvent.Back).state
        assertEquals(ModelPickerSubpage.LIST, s.subpage)
        assertEquals("示例", s.query)
        assertTrue(s.searchExpanded)

        // Back 2: clear query
        s = ModelPickerReducer.reduce(s, ModelPickerEvent.Back).state
        assertEquals("", s.query)
        assertTrue(s.searchExpanded)

        // Back 3: collapse search bar
        s = ModelPickerReducer.reduce(s, ModelPickerEvent.Back).state
        assertFalse(s.searchExpanded)
        assertTrue(s.isOpen)

        // Back 4: close sheet
        s = ModelPickerReducer.reduce(s, ModelPickerEvent.Back).state
        assertFalse(s.isOpen)
    }

    @Test
    fun `account change and chat switch invalidate pending confirmation immediately`() {
        var s = ModelPickerReducer.reduce(
            ModelPickerState(),
            ModelPickerEvent.Open("chat_a", EngineId.KIYORI, r1.rowKey),
        ).state
        val branch = ChoiceImpact.BranchRequired("另开分支", "body", EngineId.KIYORI, EngineId.CODEX, "Atlas", "官方登录")
        s = ModelPickerReducer.reduce(s, ModelPickerEvent.ClickRow(r3, branch)).state
        assertEquals(ModelPickerSubpage.BRANCH, s.subpage)

        val afterAccountChange = ModelPickerReducer.reduce(s, ModelPickerEvent.AccountOrGrantChanged).state
        assertEquals(ModelPickerSubpage.LIST, afterAccountChange.subpage)
        assertNull(afterAccountChange.pendingRow)
        assertNull(afterAccountChange.pendingImpact)

        val afterChatChange = ModelPickerReducer.reduce(afterAccountChange, ModelPickerEvent.ChatChanged("chat_b")).state
        assertFalse(afterChatChange.isOpen)
        assertEquals("chat_b", afterChatChange.chatId)
    }
}
