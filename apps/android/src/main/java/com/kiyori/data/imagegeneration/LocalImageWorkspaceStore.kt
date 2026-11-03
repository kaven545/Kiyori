package com.kiyori.data.imagegeneration

import android.content.Context

/** 选用模型与每模型参数的唯一持久化入口，页面只持有可编辑草稿。 */
internal class LocalImageWorkspaceStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("local_image_workspace", Context.MODE_PRIVATE)
    fun selectedModelId(): String? = preferences.getString("selected_local_image_model", null)
    fun favoriteImageIds(): Set<String> = preferences.getStringSet("favorite_image_ids", emptySet()).orEmpty().toSet()
    fun saveFavoriteImageIds(ids: Set<String>) {
        check(preferences.edit().putStringSet("favorite_image_ids", ids.toSet()).commit()) { "ANIMA_LOCAL_SETTINGS_SAVE_FAILED" }
    }
    fun lanEnabled(): Boolean = preferences.getBoolean("lan_enabled", false)
    fun saveLanEnabled(enabled: Boolean) {
        check(preferences.edit().putBoolean("lan_enabled", enabled).commit()) { "ANIMA_LOCAL_SETTINGS_SAVE_FAILED" }
    }
    fun performance() = LocalImagePerformance(preferences.getBoolean("sdxl_low_ram", true),
        preferences.getBoolean("anima_low_ram", true), preferences.getBoolean("large_memory", false),
        preferences.getBoolean("dit_resident", false), preferences.getInt("sdxl_color", 0).coerceIn(0, 3))
    fun savePerformance(value: LocalImagePerformance) {
        check(preferences.edit().putBoolean("sdxl_low_ram", value.sdxlLowRam).putBoolean("anima_low_ram", value.animaLowRam)
            .putBoolean("large_memory", value.largeMemory).putBoolean("dit_resident", value.ditResident)
            .putInt("sdxl_color", value.colorCorrection).commit()) { "ANIMA_LOCAL_SETTINGS_SAVE_FAILED" }
    }
    fun downloadSource(): LocalImageDownloadSource = LocalImageDownloadSource.valueOf(
        preferences.getString("local_image_download_source", LocalImageDownloadSource.HUGGING_FACE.name)!!)
    fun saveDownloadSource(source: LocalImageDownloadSource) {
        check(preferences.edit().putString("local_image_download_source", source.name).commit()) { "ANIMA_LOCAL_SETTINGS_SAVE_FAILED" }
    }
    fun select(id: String) {
        check(preferences.edit().putString("selected_local_image_model", id).commit()) { "ANIMA_LOCAL_SETTINGS_SAVE_FAILED" }
    }
    fun savePreset(request: LocalImageRequest) {
        request.validate()
        check(preferences.edit().putString("preset:${request.modelId}", request.json().toString()).commit()) { "ANIMA_LOCAL_SETTINGS_SAVE_FAILED" }
    }
    fun preset(id: String): LocalImageRequest? = preferences.getString("preset:$id", null)?.let(LocalImageRequest::parse)
}
