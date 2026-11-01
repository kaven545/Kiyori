package com.kiyori.data.imagegeneration

import java.io.File
import org.json.JSONObject

/** 单包入口的组件/图绑定。哈希来自同一次导入；执行时仍由QNN核验实际图IO。 */
internal object LocalImageFlexibleManifest {
    const val profile = "kiyori.anima.flexible.v1"
    const val attentionAbi = "kiyori.hmx.attention.v1"
    private val vaeKinds = listOf("stem", "residual", "attention_qkv", "attention_post", "residual") +
        (0..14).map { if (it in setOf(3, 7, 11)) "upsample" else "residual" } + "head"
    val graphKeys: Set<String> = buildSet {
        addAll(listOf("aux-input", "aux-time", "aux-finish"))
        for (index in 0..27) {
            val block = index.toString().padStart(2, '0')
            add("b$block-qkv"); add("b$block-post")
            add("aux-b$block-modulation"); add("aux-b$block-text")
            add("text-qwen-$block")
        }
        add("text-qwen-final"); add("text-adapter-final")
        for (index in 0..5) add("text-adapter-${index.toString().padStart(2, '0')}")
        vaeKinds.forEachIndexed { index, kind -> add("vae-${index.toString().padStart(2, '0')}-$kind") }
    }
    val componentFiles: Set<String> = graphKeys.map { "$it.bin" }.toSet() +
        setOf("tokenizer.json", "tokenizer_t5.json", "token_emb.bin", "adapter_emb.bin")
    val requiredFiles: Set<String> = componentFiles + "anima-flexible.json" + graphKeys.map { "$it-metadata.json" }

    fun validate(directory: File, format: LocalImageFormat, soc: String, names: Set<String>, hashes: JSONObject) {
        fun valid(condition: Boolean) = require(condition) { "ANIMA_FLEXIBLE_MANIFEST_INVALID" }
        fun json(name: String, maximum: Long = 1024 * 1024): JSONObject {
            val file = File(directory, name)
            valid(file.isFile && file.length() in 1..maximum)
            return JSONObject(file.readText(Charsets.UTF_8))
        }
        valid(format == LocalImageFormat.ANIMA_QNN && soc == "SM8850" && names.containsAll(requiredFiles) &&
            "anima-global.json" !in names && graphKeys.size == 172 && componentFiles.size == 176)
        val manifest = json("anima-flexible.json")
        valid(manifest.getInt("schema") == 1 && manifest.getString("profile") == profile &&
            manifest.getString("soc") == soc && manifest.getString("htp_arch") == "v81" &&
            manifest.getString("sdk_version") == "2.51.0.260929")
        val canvas = manifest.getJSONObject("canvas")
        valid(canvas.getInt("min_width") == 8 && canvas.getInt("min_height") == 8 &&
            canvas.getInt("max_width") == 2048 && canvas.getInt("max_height") == 2048 && canvas.getInt("alignment") == 8)
        val text = manifest.getJSONObject("text")
        valid(text.getString("embedding_dtype") == "BF16" && text.getInt("sequence_length") == 512 &&
            text.getInt("qwen_layers") == 28 && text.getInt("adapter_layers") == 6 &&
            text.getString("qwen_embedding") == "token_emb.bin" && text.getString("adapter_embedding") == "adapter_emb.bin")
        valid(hashes.getJSONObject("token_emb.bin").getLong("bytes") == 151936L * 1024 * 2 &&
            hashes.getJSONObject("adapter_emb.bin").getLong("bytes") == 32128L * 1024 * 2)
        val attention = manifest.getJSONObject("attention")
        valid(attention.getString("abi") == attentionAbi && attention.getBoolean("noncausal") &&
            attention.getBoolean("global_keys") && attention.getString("dsp_sha256").matches(Regex("[a-f0-9]{64}")))
        val sampling = manifest.getJSONObject("sampling")
        valid(sampling.getString("scheduler") == "flow_match_euler" && sampling.getDouble("shift") == 3.0 && sampling.getDouble("eta") == 0.0)
        val precision = manifest.getJSONObject("precision")
        valid(precision.getString("io") == "FP32" && precision.getString("internal") == "FP16" &&
            precision.getInt("hidden_residual_scale") == 128 && precision.getString("vae_working") == "FP16")
        val components = manifest.getJSONObject("components")
        valid(components.keys().asSequence().toSet() == componentFiles)
        componentFiles.forEach { valid(components.getString(it) == hashes.getJSONObject(it).getString("sha256")) }
        val graphs = manifest.getJSONArray("graphs")
        valid(graphs.length() == 172)
        val seen = mutableSetOf<String>()
        for (index in 0 until graphs.length()) {
            val binding = graphs.getJSONObject(index)
            val key = binding.getString("key")
            valid(key in graphKeys && seen.add(key) && binding.getString("file") == "$key.bin" &&
                binding.getString("metadata") == "$key-metadata.json" && binding.getString("sha256") == components.getString("$key.bin") &&
                binding.getString("metadata_sha256") == hashes.getJSONObject("$key-metadata.json").getString("sha256"))
            val info = json("$key-metadata.json").getJSONObject("info")
            valid(info.getInt("backendId") == 6 && info.getInt("numGraphs") == 1 &&
                info.getString("buildId").startsWith("v2.51.0.260929"))
            val graph = info.getJSONArray("graphs").getJSONObject(0).getJSONObject("info")
            valid(graph.getString("graphName") == binding.getString("graph"))
            for ((actualName, expectedName) in listOf("graphInputs" to "inputs", "graphOutputs" to "outputs")) {
                val tensors = graph.getJSONArray(actualName)
                val expected = binding.getJSONObject(expectedName)
                val tensorNames = mutableSetOf<String>()
                valid(tensors.length() == expected.length())
                for (tensorIndex in 0 until tensors.length()) {
                    val tensor = tensors.getJSONObject(tensorIndex).getJSONObject("info")
                    val tensorName = tensor.getString("name")
                    valid(tensorNames.add(tensorName) && expected.has(tensorName) && tensor.getString("dataType") == "QNN_DATATYPE_FLOAT_32")
                    val dimensions = tensor.getJSONArray("dimensions")
                    val wanted = expected.getJSONArray(tensorName)
                    valid(dimensions.length() == wanted.length())
                    for (dimension in 0 until dimensions.length()) valid(dimensions.getInt(dimension) > 0 &&
                        dimensions.getInt(dimension) == wanted.getInt(dimension))
                }
            }
        }
    }
}
