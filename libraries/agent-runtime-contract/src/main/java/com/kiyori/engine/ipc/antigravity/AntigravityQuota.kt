package com.kiyori.engine.ipc.antigravity

import org.json.JSONArray
import org.json.JSONObject

data class AntigravityQuota(
    val group: String,
    val name: String,
    val window: String,
    val remaining: Double?,
    val amount: Long?,
    val reset: String?,
    val disabled: Boolean,
) {
    companion object {
        // CLI 1.6: agy usage --json. Only these display values may cross the binder boundary.
        fun fromCli(output: String): List<AntigravityQuota> {
            val root = JSONObject(output)
            check(root.getString("status") == "SUCCESS")
            val command = root.getJSONObject("command")
            check(command.getString("name") == "usage")
            val groups = command.getJSONObject("data").getJSONArray("groups")
            return buildList {
                for (i in 0 until groups.length()) {
                    val group = groups.getJSONObject(i)
                    val buckets = group.getJSONArray("buckets")
                    for (j in 0 until buckets.length()) {
                        val bucket = buckets.getJSONObject(j)
                        val fraction = (bucket.opt("remaining_fraction") as? Number)?.toDouble()?.takeIf { it in 0.0..1.0 }
                        val amount = (bucket.opt("remaining_amount") as? Number)?.toString()?.toLongOrNull()?.takeIf { it >= 0 }
                        val disabled = bucket.optBoolean("disabled")
                        if (fraction == null && amount == null && !disabled) continue
                        check(size < 96)
                        add(AntigravityQuota(
                            group.getString("name").take(96), bucket.optString("name").take(96),
                            bucket.optString("window").take(48), fraction, amount,
                            (bucket.opt("reset_time") as? String)?.take(48), disabled,
                        ))
                    }
                }
            }
        }

        fun encode(rows: List<AntigravityQuota>) = JSONArray().apply {
            rows.forEach { row ->
                put(JSONObject().put("group", row.group).put("name", row.name).put("window", row.window)
                    .put("remaining", row.remaining).put("amount", row.amount)
                    .put("reset", row.reset).put("disabled", row.disabled))
            }
        }.toString()

        fun decode(encoded: String): List<AntigravityQuota> {
            val rows = JSONArray(encoded)
            return List(rows.length()) { i ->
                val row = rows.getJSONObject(i)
                AntigravityQuota(
                    row.getString("group"), row.getString("name"), row.getString("window"),
                    (row.opt("remaining") as? Number)?.toDouble(), (row.opt("amount") as? Number)?.toLong(),
                    row.opt("reset") as? String, row.getBoolean("disabled"),
                )
            }
        }
    }
}
