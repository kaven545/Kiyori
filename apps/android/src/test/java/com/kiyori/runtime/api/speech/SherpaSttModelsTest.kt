package com.kiyori.runtime.api.speech

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SherpaSttModelsTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `pinned manifest has valid sha256 entries and exact total size`() {
        assertEquals(7, SherpaSttModels.FILES.size)
        assertEquals(141_346_210L, SherpaSttModels.TOTAL_BYTES)
        val hex64 = Regex("^[a-f0-9]{64}$")
        SherpaSttModels.FILES.forEach { spec ->
            assertTrue("invalid name: ${spec.name}", spec.name.isNotBlank() && "/" !in spec.name)
            assertTrue("invalid bytes: ${spec.name}", spec.bytes > 0L)
            assertTrue("invalid sha256: ${spec.name}", hex64.matches(spec.sha256))
        }
    }

    @Test
    fun `isInstalled rejects missing or truncated model files`() {
        val modelDir = tempFolder.newFolder("sherpa-model")
        assertFalse(SherpaSttModels.isInstalled(modelDir))

        // 只写入小文件而缺少大权重或长度不匹配时，必须判定未安装。
        File(modelDir, "tokens.txt").writeBytes(ByteArray(12))
        assertFalse(SherpaSttModels.isInstalled(modelDir))
    }

    @Test
    fun `active lease increments and decrements safely and is idempotent on double close`() {
        val before = SherpaSttModels.state.value.inUseCount
        val lease = SherpaSttModels.acquireLease()
        assertEquals(before + 1, SherpaSttModels.state.value.inUseCount)
        lease.close()
        assertEquals(before, SherpaSttModels.state.value.inUseCount)
        lease.close()
        assertEquals(before, SherpaSttModels.state.value.inUseCount)
    }
}
