package com.kiyori.data.imagegeneration

import com.kiyori.platform.storage.readAtMostBytes

import android.content.Context
import android.util.AtomicFile
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

internal data class LocalPromptTag(val category: String, val chinese: String, val english: String)
internal data class LocalPromptPreset(val name: String, val positive: String, val negative: String)
internal data class LocalPromptLibrary(val tags: List<LocalPromptTag>, val presets: List<LocalPromptPreset> = emptyList())

/** 串行显式写入后才发布 UI 状态；导入/删除失败不把未保存内容显示成已完成。 */
internal class LocalPromptLibraryStore(context: Context) {
    private val app = context.applicationContext
    private val file = AtomicFile(com.kiyori.platform.storage.KiyoriPaths.localImagePromptLibrary(app))
    @Synchronized fun load(): LocalPromptLibrary {
        if (!file.baseFile.exists()) return LocalPromptLibrary(bundled())
        val text = file.openRead().use { input -> input.readAtMostBytes(4 * 1024 * 1024 + 1) }
        require(text.size <= 4 * 1024 * 1024) { "ANIMA_LOCAL_TAGS_INVALID" }
        val json = JSONObject(text.toString(Charsets.UTF_8))
        require(json.getInt("schema") == 1)
        val tags = json.getJSONArray("tags")
        val presets = json.getJSONArray("presets")
        require(tags.length() <= 20000 && presets.length() <= 100)
        return LocalPromptLibrary((0 until tags.length()).map { index -> val tag = tags.getJSONObject(index)
            LocalPromptTag(tag.getString("category"), tag.getString("zh"), tag.getString("en")) },
            (0 until presets.length()).map { index -> val preset = presets.getJSONObject(index)
                LocalPromptPreset(preset.getString("name"), preset.getString("positive"), preset.getString("negative")) })
    }
    fun bundled(): List<LocalPromptTag> = app.assets.open("local_image/prompt-library.txt").bufferedReader().use { parse(it.readText()) }
    @Synchronized fun save(library: LocalPromptLibrary) {
        require(library.tags.size <= 20000 && library.presets.size <= 100) { "ANIMA_LOCAL_TAGS_INVALID" }
        val text = JSONObject().put("schema", 1).put("tags", JSONArray().apply { library.tags.forEach {
            put(JSONObject().put("category", it.category).put("zh", it.chinese).put("en", it.english))
        } }).put("presets", JSONArray().apply { library.presets.forEach {
            require(it.name.length in 1..80 && it.positive.toByteArray().size <= 16 * 1024 && it.negative.toByteArray().size <= 16 * 1024)
            put(JSONObject().put("name", it.name).put("positive", it.positive).put("negative", it.negative))
        } }).toString().toByteArray(Charsets.UTF_8)
        require(text.size <= 4 * 1024 * 1024) { "ANIMA_LOCAL_TAGS_INVALID" }
        val stream = file.startWrite()
        try { stream.write(text); file.finishWrite(stream) } catch (failure: Throwable) { file.failWrite(stream); throw failure }
    }
    companion object {
        fun parse(text: String): List<LocalPromptTag> {
            require(text.toByteArray().size <= 4 * 1024 * 1024) { "ANIMA_LOCAL_TAGS_INVALID" }
            val rows = linkedMapOf<Pair<String, String>, LocalPromptTag>()
            fun clean(value: String) = value.filterNot { it in "\uFEFF\u200B\u200C\u200D\u2060\u00A0" }.trim()
            text.lineSequence().forEach { line ->
                val fields = line.split('|', '｜', '\t').map(::clean)
                if (fields.first().isEmpty() || fields.first().startsWith('#') || fields.first().lowercase() in setOf("分类", "category")) return@forEach
                val tag = when (fields.size) {
                    1 -> LocalPromptTag("未分类", "", fields[0])
                    2 -> LocalPromptTag("未分类", fields[0], fields[1])
                    else -> LocalPromptTag(fields[0].split('/').map(String::trim).filter(String::isNotEmpty).joinToString("/"), fields[1], fields[2])
                }
                // 参考词库含整段魔法提示词的中文释义，最长 386 字，不能用短标签上限拒绝整库。
                require(tag.category.length <= 160 && tag.chinese.length <= 1024 && tag.english.length <= 512) { "ANIMA_LOCAL_TAGS_INVALID" }
                if (tag.english.isNotBlank()) rows[tag.category to tag.english] = tag
                require(rows.size <= 20000) { "ANIMA_LOCAL_TAGS_INVALID" }
            }
            return rows.values.toList()
        }
    }
}
