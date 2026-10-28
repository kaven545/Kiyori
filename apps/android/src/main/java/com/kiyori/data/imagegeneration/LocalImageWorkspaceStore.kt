package com.kiyori.data.imagegeneration

import android.content.Context

/** 选用模型与每模型参数的唯一持久化入口，页面只持有可编辑草稿。 */
internal class LocalImageWorkspaceStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("local_image_workspace", Context.MODE_PRIVATE)
    fun selectedModelId(): String? = preferences.getString("selected_local_image_model", null)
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
