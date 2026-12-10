package com.kiyori.capability.entitlement

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KiyoriEntitlementCatalogTest {
    @Test
    fun moduleKeyValidationMatchesServerSchemaConstraint() {
        assertTrue(KiyoriModuleId.isValidKey("toolbox.model"))
        assertTrue(KiyoriModuleId.isValidKey("toolbox.media_studio"))
        assertTrue(KiyoriModuleId.isValidKey("ai.pro_2026"))
        assertFalse(KiyoriModuleId.isValidKey(""))
        assertFalse(KiyoriModuleId.isValidKey(" "))
        assertFalse(KiyoriModuleId.isValidKey("Toolbox.Model"))
        assertFalse(KiyoriModuleId.isValidKey("1invalid"))
        assertFalse(KiyoriModuleId.isValidKey("bad-dash"))
        assertFalse(KiyoriModuleId.isValidKey("a"))
    }

    @Test
    fun catalogPrefersServerDisplayNameAndFallsBackCleanly() {
        assertEquals("图片生成与模型工具", KiyoriEntitlementCatalog.resolveDisplayName("toolbox.model"))
        assertEquals(
            "模型创作 Pro",
            KiyoriEntitlementCatalog.resolveDisplayName(
                "toolbox.model",
                mapOf("toolbox.model" to "模型创作 Pro"),
            ),
        )
        assertEquals(
            "专业剪辑套件",
            KiyoriEntitlementCatalog.resolveDisplayName(
                "toolbox.media_studio",
                mapOf("toolbox.media_studio" to "专业剪辑套件"),
            ),
        )
        assertEquals("toolbox.future_plugin", KiyoriEntitlementCatalog.resolveDisplayName("toolbox.future_plugin"))
        // 当前未对任何模块启用激活码限制，确保未绑定激活码时不阻断使用。
        assertFalse(KiyoriEntitlementCatalog.isEnforcedLocally(KiyoriModuleId.TOOLBOX_MODEL))
        assertFalse(KiyoriEntitlementCatalog.isEnforcedLocally("toolbox.media_studio"))
        assertTrue(KiyoriEntitlementCatalog.allBuiltin().none { it.enforcedLocally })
    }

    @Test
    fun activationCodeFormatterNormalizesExtractsAndMasks() {
        val sample = "KIYORI-ABCDE-FGHIJ-KLMNP-QRSTU-VWXYZ2"
        assertTrue(KiyoriActivationCodeFormatter.isValidFormat(sample))
        assertEquals(
            sample,
            KiyoriActivationCodeFormatter.normalize("  kiyori—abcde – fghij－klmnp_qrstu-vwxyz2 \u200B "),
        )
        assertEquals(
            sample,
            KiyoriActivationCodeFormatter.extractFromClipboard(
                "感谢购买 Kiyori！您的激活码是：kiyori—abcde-fghij-klmnp-qrstu-vwxyz2，请在应用内兑换。",
            ),
        )
        assertNull(KiyoriActivationCodeFormatter.extractFromClipboard("这里没有合法激活码 12345"))
        assertFalse(KiyoriActivationCodeFormatter.isValidFormat("KIYORI-00000-00000-00000-00000-000000"))
        assertEquals("KIYORI-****-****-XYZ2", KiyoriActivationCodeFormatter.maskForDisplay(sample))
    }
}
