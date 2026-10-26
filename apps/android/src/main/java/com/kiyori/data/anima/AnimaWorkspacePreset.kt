package com.kiyori.data.anima

import android.content.Context
import org.json.JSONObject

internal data class AnimaWorkspacePreset(val request: AnimaGenerationRequest, val randomSeed: Boolean)

/** 仅保存用户明确选择的单个私有预设，不自动覆盖草稿或生成请求。 */
internal class AnimaWorkspacePresets(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("anima_workspace", Context.MODE_PRIVATE)

    fun save(preset: AnimaWorkspacePreset) {
        preset.request.validate()
        val request = preset.request
        val json = JSONObject().put("schema", 2).put("prompt", request.prompt).put("seed", request.seed)
            .put("steps", request.steps).put("threads", request.cpuThreads).put("model", request.modelId)
            .put("random_seed", preset.randomSeed).put("cache_enabled", request.cacheEnabled)
            .put("width", request.width).put("height", request.height)
        check(preferences.edit().putString("preset", json.toString()).commit()) { "ANIMA_PRESET_SAVE_FAILED" }
    }

    fun load(): AnimaWorkspacePreset? {
        val text = preferences.getString("preset", null) ?: return null
        require(text.toByteArray(Charsets.UTF_8).size <= 128 * 1024) { "ANIMA_PRESET_INVALID" }
        val json = JSONObject(text)
        require(json.opt("schema") is Int) { "ANIMA_PRESET_INVALID" }
        val schema = json.getInt("schema")
        require(schema in 1..2 && json.opt("random_seed") is Boolean) { "ANIMA_PRESET_INVALID" }
        require(json.opt("seed") is Long || json.opt("seed") is Int) { "ANIMA_PRESET_INVALID" }
        require(json.opt("steps") is Int && json.opt("threads") is Int && json.opt("prompt") is String && json.opt("model") is String) { "ANIMA_PRESET_INVALID" }
        require(!json.has("cache_enabled") || json.opt("cache_enabled") is Boolean) { "ANIMA_PRESET_INVALID" }
        require(schema == 1 || json.opt("width") is Int && json.opt("height") is Int) { "ANIMA_PRESET_INVALID" }
        val request = AnimaGenerationRequest(json.getString("prompt"), json.getLong("seed"), json.getInt("steps"),
            json.getInt("threads"), json.getString("model"), json.optBoolean("cache_enabled", false),
            if (schema == 1) 512 else json.getInt("width"), if (schema == 1) 512 else json.getInt("height")).also { it.validate() }
        return AnimaWorkspacePreset(request, json.getBoolean("random_seed"))
    }
}
