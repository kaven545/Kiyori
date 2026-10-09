package com.kiyori.data.model

import com.ai.assistance.operit.data.model.*
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.objectbox.BoxStoreBuilder
import io.objectbox.ModelBuilder
import io.objectbox.model.EntityFlags
import io.objectbox.model.IdUid
import io.objectbox.model.Model
import java.nio.ByteBuffer
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** 固定迁移前 schema，不能用本轮生成器同时创建“旧模型”和“新模型”来证明兼容。 */
class ObjectBoxModelIdentityTest {
    @get:Rule val temporary = TemporaryFolder()
    private val legacy = javaClass.getResourceAsStream("/objectbox/model-before-build-layout-move.json")!!
        .bufferedReader().use { JsonParser.parseReader(it).asJsonObject }

    @Test fun generatedModelPreservesEveryPersistedIdentity() {
        val method = MyObjectBox::class.java.getDeclaredMethod("getModel").apply { isAccessible = true }
        val actual = Model.getRootAsModel(ByteBuffer.wrap(method.invoke(null) as ByteArray))
        assertIdentity(legacy["lastEntityId"].asString, actual.lastEntityId())
        assertIdentity(legacy["lastIndexId"].asString, actual.lastIndexId())
        assertIdentity(legacy["lastRelationId"].asString, actual.lastRelationId())
        val entities = (0 until actual.entitiesLength()).map { actual.entities(it)!! }.associateBy { it.name() }
        for (value in legacy.getAsJsonArray("entities")) {
            val expected = value.asJsonObject
            val entity = entities.getValue(expected["name"].asString)
            assertIdentity(expected["id"].asString, entity.id())
            assertIdentity(expected["lastPropertyId"].asString, entity.lastPropertyId())
            val properties = (0 until entity.propertiesLength()).map { entity.properties(it)!! }.associateBy { it.name() }
            for (propertyValue in expected.getAsJsonArray("properties")) {
                val property = propertyValue.asJsonObject
                val generated = properties.getValue(property["name"].asString)
                assertIdentity(property["id"].asString, generated.id())
                assertEquals(property["type"].asInt, generated.type())
                property["indexId"]?.let { assertIdentity(it.asString, generated.indexId()) }
            }
            val relations = (0 until entity.relationsLength()).map { entity.relations(it)!! }.associateBy { it.name() }
            expected.getAsJsonArray("relations")?.forEach {
                val relation = it.asJsonObject
                val generated = relations.getValue(relation["name"].asString)
                assertIdentity(relation["id"].asString, generated.id())
                assertIdentity(relation["targetId"].asString, generated.targetEntityId())
            }
        }
    }

    @Test fun opensLegacyDatabaseWithoutLosingMemoryRelationsOrPendingCandidates() {
        val directory = temporary.newFolder("legacy-profile")
        val memoryId: Long
        val candidateId: Long
        val oldBuilder = BoxStoreBuilder(legacyModel())
        listOf(Memory_.__INSTANCE, MemoryLink_.__INSTANCE, MemoryProperty_.__INSTANCE,
            MemoryTag_.__INSTANCE, DocumentChunk_.__INSTANCE, MemoryAutoSaveCandidate_.__INSTANCE)
            .forEach { oldBuilder.entity(it) }
        oldBuilder.directory(directory).build().use { store ->
            memoryId = store.boxFor(Memory::class.java).put(Memory(title = "既有记忆", content = "必须保留"))
            store.boxFor(DocumentChunk::class.java).put(DocumentChunk(content = "关联正文").apply { memory.targetId = memoryId })
            candidateId = store.boxFor(MemoryAutoSaveCandidate::class.java).put(MemoryAutoSaveCandidate(chatId = "existing-chat"))
        }
        MyObjectBox.builder().directory(directory).build().use { store ->
            val memory = store.boxFor(Memory::class.java).get(memoryId)
            assertEquals("必须保留", memory.content)
            assertEquals("关联正文", memory.documentChunks.single().content)
            val candidateBox = store.boxFor(MemoryAutoSaveCandidate::class.java)
            assertEquals("existing-chat", candidateBox.get(candidateId).chatId)
            candidateBox.put(candidateBox.get(candidateId).apply { attemptCount = 2 })
        }
        MyObjectBox.builder().directory(directory).build().use { store ->
            assertEquals(2, store.boxFor(MemoryAutoSaveCandidate::class.java).get(candidateId).attemptCount)
            assertEquals("既有记忆", store.boxFor(Memory::class.java).get(memoryId).title)
        }
    }

    private fun assertIdentity(expected: String, actual: IdUid?) {
        assertNotNull(expected, actual)
        assertEquals(expected, "${actual!!.id()}:${actual.uid()}")
    }

    private fun legacyModel(): ByteArray {
        val builder = ModelBuilder()
        pair(legacy, "lastEntityId").let { builder.lastEntityId(it.first, it.second) }
        pair(legacy, "lastIndexId").let { builder.lastIndexId(it.first, it.second) }
        pair(legacy, "lastRelationId").let { builder.lastRelationId(it.first, it.second) }
        legacy.getAsJsonArray("entities").forEach { value ->
            val definition = value.asJsonObject
            val entity = builder.entity(definition["name"].asString).flags(EntityFlags.USE_NO_ARG_CONSTRUCTOR)
            pair(definition, "id").let { entity.id(it.first, it.second) }
            pair(definition, "lastPropertyId").let { entity.lastPropertyId(it.first, it.second) }
            definition.getAsJsonArray("properties").forEach {
                val property = it.asJsonObject
                val field = entity.property(property["name"].asString, property["relationTarget"]?.asString, property["type"].asInt)
                pair(property, "id").let { id -> field.id(id.first, id.second) }
                property["flags"]?.let { flags -> field.flags(flags.asInt) }
                if (property.has("indexId")) pair(property, "indexId").let { id -> field.indexId(id.first, id.second) }
            }
            definition.getAsJsonArray("relations")?.forEach {
                val relation = it.asJsonObject
                val id = pair(relation, "id")
                val target = pair(relation, "targetId")
                entity.relation(relation["name"].asString, id.first, id.second, target.first, target.second)
            }
            entity.entityDone()
        }
        return builder.build()
    }

    private fun pair(value: JsonObject, name: String): Pair<Int, Long> = value[name].asString.split(':').let { it[0].toInt() to it[1].toLong() }
}
