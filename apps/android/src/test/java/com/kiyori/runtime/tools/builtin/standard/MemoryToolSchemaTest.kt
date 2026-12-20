package com.kiyori.runtime.tools.builtin.standard

import com.ai.assistance.operit.data.model.AITool
import com.ai.assistance.operit.data.model.ToolParameter
import com.kiyori.runtime.config.MemoryToolPrompts
import com.kiyori.runtime.extensions.plugins.memory.MemoryToolPresentation
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MemoryToolSchemaTest {
    @Test fun modelLanguagesAndBundledPackageDeclareTheExecutableFields() {
        val en = MemoryToolPrompts.english
        val zh = MemoryToolPrompts.chinese
        assertEquals(12, en.byName.size)
        assertEquals(en.byName.keys, zh.byName.keys)
        val file = generateSequence(File(System.getProperty("user.dir")).absoluteFile) { it.parentFile }
            .map { it.resolve("apps/android/src/main/assets/packages/extended_memory_tools.js") }
            .first { it.isFile }
        val tools = JSONObject(file.readText().substringAfter("/* METADATA").substringBefore("*/")).getJSONArray("tools")
        val bundled = (0 until tools.length()).map { tools.getJSONObject(it) }.associateBy { it.getString("name") }
        assertEquals(en.writes.map { it.name }.toSet(), bundled.keys - "update_user_preferences")
        for ((name, prompt) in en.byName) {
            assertNotNull("Every operation needs a localized label", MemoryToolPresentation.title(name))
            val chinese = zh.byName.getValue(name)
            val fields = requireNotNull(prompt.parametersStructured)
            assertEquals(fields.size, fields.distinctBy { it.name }.size)
            assertTrue(fields.none { it.name == "caller_card_id" })
            assertNotEquals(prompt.description, chinese.description)
            assertEquals(
                fields.map { it.copy(description = "") },
                requireNotNull(chinese.parametersStructured).map { it.copy(description = "") },
            )
            if (prompt in en.reads) continue
            val params = bundled.getValue(name).getJSONArray("parameters")
            val schema = (0 until params.length()).map { params.getJSONObject(it) }.associateBy { it.getString("name") }
            assertEquals(name, fields.map { it.name }.toSet(), schema.keys)
            for (field in fields) {
                val packaged = schema.getValue(field.name)
                assertEquals("$name.${field.name}", field.required, packaged.getBoolean("required"))
                val type = if (field.type == "integer") "number" else field.type
                assertEquals("$name.${field.name}", type, packaged.getString("type"))
            }
        }
    }

    @Test fun destructiveOperationsAndReadOnlyPreviewsNeverShareAnActionLabel() {
        val delete = MemoryToolPresentation.title("delete_memory")
        val preview = MemoryToolPresentation.title("extended_memory_tools:delete_memory") { "true" }
        assertNotNull(preview)
        assertNotEquals(delete, preview)
        assertNotEquals(delete, MemoryToolPresentation.title("query_memory"))
        assertNotEquals(MemoryToolPresentation.title("update_memory"), MemoryToolPresentation.title("create_memory"))
        assertNotEquals(MemoryToolPresentation.title("memory_folders") { "delete" }, MemoryToolPresentation.title("memory_folders") { "stats" })
        assertNull(MemoryToolPresentation.title("unrelated:delete_memory"))
    }

    @Test fun undeclaredFieldsDoNotSilentlySucceedButExistingAliasesRemainUsable() {
        fun verify(name: String, vararg params: Pair<String, String>) =
            MemoryToolArguments.validate(AITool(name, params.map { ToolParameter(it.first, it.second) }))
        assertThrows(IllegalArgumentException::class.java) {
            verify("query_memory", "query" to "*", "unknown_filter" to "true")
        }
        assertThrows(IllegalArgumentException::class.java) {
            verify("create_memory", "title" to "entry", "content" to "body", "library_kind" to "all")
        }
        val update = verify("update_memory", "uuid" to "one", "new_content" to "new")
        assertEquals("content", update.parameters.last().name)
        verify("query_memory", "query" to "*", "include_archived" to "false", "caller_card_id" to "card")
        verify("move_memory", "uuids" to "one", "target_folder_path" to "")
        assertThrows(IllegalArgumentException::class.java) {
            verify("append_diary", "uuid" to "d", "phase" to "closed", "reopen" to "true")
        }
    }
}
