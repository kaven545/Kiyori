package com.kiyori.runtime.engines.codex

import com.kiyori.capability.engines.AdmittedRun
import org.json.JSONArray
import org.json.JSONObject

/** Dynamic tools are a thread property. Their declarations never grant access. */
object CodexDynamicTools {
    private class Spec(val group: String, val help: String, vararg val fields: String)
    private val specs = mapOf(
        "kiyori_memory" to Spec("memory", "Find AI-visible local notes by exact title after user approval.", "query"),
        "kiyori_image" to Spec("image", "Generate one image with a separately billed OpenAI API key after user confirmation. The image appears in Kiyori.", "prompt"),
        "kiyori_list_selection" to Spec("files", "List file references explicitly selected for this conversation."),
        "kiyori_read_selection" to Spec("files", "Read a slice of an approved file using its current sha256.", "fileRef", "expectedDigest", "startLine", "lineCount"),
        "kiyori_propose_patch" to Spec("files", "Propose complete replacement text in patch for explicit review. Does not write.", "fileRef", "baseDigest", "patch", "explanation"),
        "kiyori_get_patch_status" to Spec("files", "Read the review state of a proposal for this selection.", "proposalRef"),
    )
    private val numbers = setOf("startLine", "lineCount")

    fun declarations(): JSONArray = JSONArray().apply {
        specs.forEach { (name, spec) ->
            val props = JSONObject()
            spec.fields.forEach { field ->
                props.put(field, JSONObject().put("type", if (field in numbers) "integer" else "string"))
            }
            put(JSONObject().put("namespace", "kiyori").put("name", name).put("description", spec.help)
                .put("deferLoading", false).put("inputSchema", JSONObject().put("type", "object")
                    .put("additionalProperties", false).put("properties", props)
                    .put("required", JSONArray(spec.fields.toList()))))
        }
    }

    fun allowed(name: String, args: JSONObject, groups: Set<String>): Boolean {
        val spec = specs[name] ?: return false
        if (spec.group !in groups || args.length() != spec.fields.size) return false
        return spec.fields.all { field ->
            val value = args.opt(field)
            if (field in numbers) value is Int && value in 1..(if (field == "lineCount") 500 else 1_000_000)
            else value is String && (value.isNotBlank() || field == "patch") && value.length <= when (field) {
                "patch" -> 96_000
                "prompt" -> 4000
                "explanation" -> 1000
                else -> 256
            }
        }
    }

    fun result(success: Boolean, text: String): JSONObject = JSONObject().put("success", success)
        .put("contentItems", JSONArray().put(JSONObject().put("type", "inputText").put("text", text.take(64000))))
}

fun interface CodexToolHandler {
    suspend fun invoke(run: AdmittedRun, callId: String, name: String, args: JSONObject): JSONObject
}
