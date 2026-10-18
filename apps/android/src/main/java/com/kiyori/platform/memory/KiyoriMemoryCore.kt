package com.kiyori.platform.memory

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** JNI 仅跨越不可变算法快照；不持有 Context、ObjectBox 实体、路径或凭据。 */
internal object KiyoriMemoryCore {
    init { System.loadLibrary("kiyori_runtime_jni") }

    @JvmStatic private external fun planDocument(source: String): String
    @JvmStatic private external fun projectGraph(source: String): String

    data class Score(val id: Long, val score: Double)
    data class Edge(val source: Long, val target: Long, val weight: Double)
    data class Projection(val seedIds: List<Long>, val boosts: List<Score>, val traversed: Int)

    fun documentChunks(text: String): List<String> {
        val spans = JsonParser.parseString(planDocument(text)).asJsonArray
        return spans.map { span -> span.asJsonArray.let { text.substring(it[0].asInt, it[1].asInt) } }
    }

    fun graph(scope: Set<Long>, scores: Map<Long, Double>, edges: List<Edge>, edgeWeight: Double): Projection {
        // wire 字段显式装配，不依赖反射字段名；Release 混淆不能改变 Rust 协议。
        val payload = JsonObject().apply {
            addProperty("version", 1)
            add("scope", JsonArray().apply { scope.forEach { add(it) } })
            add("scores", JsonArray().apply { scores.forEach { (id, score) ->
                add(JsonObject().apply { addProperty("id", id); addProperty("score", score) })
            } })
            add("edges", JsonArray().apply { edges.forEach { edge ->
                add(JsonObject().apply {
                    addProperty("source", edge.source); addProperty("target", edge.target); addProperty("weight", edge.weight)
                })
            } })
            addProperty("edgeWeight", edgeWeight)
        }
        val result = JsonParser.parseString(projectGraph(payload.toString())).asJsonObject
        return Projection(result.getAsJsonArray("seedIds").map { it.asLong },
            result.getAsJsonArray("boosts").map { it.asJsonObject.let { row -> Score(row["id"].asLong, row["score"].asDouble) } },
            result["traversed"].asInt)
    }
}
