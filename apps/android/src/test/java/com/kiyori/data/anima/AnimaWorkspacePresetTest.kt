package com.kiyori.data.anima

import android.app.Application
import android.content.Context
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class AnimaWorkspacePresetTest {
    private val app get() = RuntimeEnvironment.getApplication()
    @Before fun reset() { app.getSharedPreferences("anima_workspace", Context.MODE_PRIVATE).edit().clear().commit() }

    @Test fun explicitPresetRoundTripsPromptModelSignedSeedAndCpuChoice() {
        val store = AnimaWorkspacePresets(app)
        assertNull(store.load())
        val preset = AnimaWorkspacePreset(AnimaGenerationRequest("花园 / garden", Long.MIN_VALUE, 12, 2, AnimaModelCatalog.baseTurboLora512.id), true)
        store.save(preset)
        assertEquals(preset, AnimaWorkspacePresets(app).load())
        assertThrows(IllegalArgumentException::class.java) { store.save(preset.copy(request = preset.request.copy(steps = 9))) }
        assertEquals(preset, store.load())
    }

    @Test fun damagedOrUnsupportedPresetNeverSilentlyReplacesDraft() {
        val preferences = app.getSharedPreferences("anima_workspace", Context.MODE_PRIVATE)
        val store = AnimaWorkspacePresets(app)
        store.save(AnimaWorkspacePreset(AnimaGenerationRequest("garden", 42L, 8), false))
        val original = requireNotNull(preferences.getString("preset", null))
        for ((key, value) in listOf("schema" to 3, "threads" to 9, "model" to "unknown", "seed" to 1.5, "prompt" to "", "width" to 896.5, "height" to "1152")) {
            preferences.edit().putString("preset", JSONObject(original).put(key, value).toString()).commit()
            assertTrue("Invalid $key must be rejected", runCatching { store.load() }.isFailure)
        }
    }

    @Test fun newCanvasRoundTripsWhileSchemaOneKeepsItsOriginalSquareAndCacheDefault() {
        val store = AnimaWorkspacePresets(app)
        for (canvas in AnimaCanvases.harem) {
            val preset = AnimaWorkspacePreset(AnimaGenerationRequest("garden", 7, 12, width = canvas.width, height = canvas.height), false)
            store.save(preset)
            assertEquals(preset, store.load())
        }
        val old = JSONObject().put("schema", 1).put("prompt", "old garden").put("seed", 42)
            .put("steps", 8).put("threads", 4).put("model", AnimaModelCatalog.legacyTurbo512.id).put("random_seed", false)
        app.getSharedPreferences("anima_workspace", Context.MODE_PRIVATE).edit().putString("preset", old.toString()).commit()
        val restored = requireNotNull(store.load()).request
        assertEquals(512, restored.width); assertEquals(512, restored.height)
        assertFalse(restored.cacheEnabled)
        assertEquals(AnimaModelCatalog.legacyTurbo512.id, restored.modelId)
    }
}
