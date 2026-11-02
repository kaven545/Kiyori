package com.kiyori.data.imagegeneration

import java.io.File
import org.json.JSONObject
import kotlin.math.roundToInt

/** Local Dream config.json中的可选默认值；不覆盖用户已保存的草稿/预设。 */
internal data class LocalImageModelDefaults(val prompt: String? = null, val negative: String? = null,
    val steps: Int? = null, val cfg: Float? = null, val scheduler: String? = null) {
    fun json() = JSONObject().put("default_prompt", prompt).put("default_negative_prompt", negative)
        .put("default_steps", steps).put("default_cfg", cfg?.toDouble()).put("default_scheduler", scheduler)

    companion object {
        fun read(directory: File): LocalImageModelDefaults {
            val file = File(directory, "config.json")
            if (!file.exists()) return LocalImageModelDefaults()
            require(file.isFile && !java.nio.file.Files.isSymbolicLink(file.toPath()) &&
                file.canonicalFile.parentFile == directory.canonicalFile && file.length() in 1..256 * 1024) { "ANIMA_LOCAL_MODEL_CONFIG_INVALID" }
            val json = try { JSONObject(file.readText(Charsets.UTF_8)) }
                catch (failure: org.json.JSONException) { throw IllegalArgumentException("ANIMA_LOCAL_MODEL_CONFIG_INVALID", failure) }
            return parse(json)
        }
        fun parse(json: JSONObject): LocalImageModelDefaults {
            fun text(key: String): String? = (json.opt(key) as? String)?.takeIf { '\u0000' !in it && it.toByteArray().size <= 16 * 1024 }
            fun number(key: String): Double? = (json.opt(key) as? Number)?.toDouble()?.takeIf { it.isFinite() }
            return LocalImageModelDefaults(text("default_prompt"), text("default_negative_prompt"),
                number("default_steps")?.coerceIn(1.0, 50.0)?.roundToInt(),
                number("default_cfg")?.coerceIn(1.0, 30.0)?.toFloat(),
                text("default_scheduler")?.takeIf { it in LocalImageRequest.schedulers })
        }
    }
}
