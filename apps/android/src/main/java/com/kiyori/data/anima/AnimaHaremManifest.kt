package com.kiyori.data.anima

import org.json.JSONObject

internal data class AnimaCanvas(val width: Int, val height: Int, val label: String)

/** 五个实际编译桶，宽高始终为像素；不把近似比例或同面积视为可执行画布。 */
internal object AnimaCanvases {
    val harem = listOf(
        AnimaCanvas(1152, 896, "横幅 · 9:7"), AnimaCanvas(896, 1152, "竖幅 · 7:9"),
        AnimaCanvas(768, 1344, "长竖图 · 4:7"), AnimaCanvas(1344, 768, "宽横图 · 7:4"),
        AnimaCanvas(1024, 1008, "近方形 · 64:63"),
    )
    val defaultHarem = harem[1]
    fun forModel(id: String): List<AnimaCanvas> = if (id == AnimaModelCatalog.harem1mp.id) harem
        else listOf(AnimaCanvas(512, 512, "方形 · 1:1"))
    fun defaultFor(id: String): AnimaCanvas = if (id == AnimaModelCatalog.harem1mp.id) defaultHarem else forModel(id).single()
}

/** 独立目录schema，SHA绑定随APK分发的封闭清单；不放宽旧ZIP/schema 1。 */
internal object AnimaHaremManifest {
    const val ASSET = "anima/harem1mp/manifest.json"
    const val EXTRA_ASSET = "anima/harem-steps/manifest.json"
    const val EXTRA_SHA256 = "b66d470ecd639ed97d875431c6ee1b16f88e26aa2062c4a2ca59c5364171403e"
    const val EXTRA_BYTES = 16_646_184L
    const val DOWNLOAD_BYTES = 3_429_891_045L
    const val TOTAL_BYTES = 3_444_000_398L
    private val hashPattern = Regex("[0-9a-f]{64}")

    fun parse(bytes: ByteArray, catalog: AnimaCatalogEntry): AnimaModelManifest {
        require(bytes.size in 1..AnimaModelManifest.MAX_MANIFEST_BYTES) { "ANIMA_MANIFEST_IDENTITY_MISMATCH" }
        val digest = AnimaModelManifest.digest(bytes)
        val extra = digest == EXTRA_SHA256
        require(catalog == AnimaModelCatalog.harem1mp &&
            (digest == catalog.manifestSha256 || extra)) { "ANIMA_MANIFEST_IDENTITY_MISMATCH" }
        val steps = if (extra) listOf(6, 8, 10, 12) else listOf(8, 12)
        val totalBytes = TOTAL_BYTES + if (extra) EXTRA_BYTES else 0L
        val downloadBytes = DOWNLOAD_BYTES + if (extra) EXTRA_BYTES else 0L
        val json = JSONObject(bytes.toString(Charsets.UTF_8))
        exact(json, setOf("format", "schema_version", "engine", "model_id", "title", "target", "generation",
            "source_sha256", "verification", "files", "download_bytes", "total_bytes"))
        require(json.getString("format") == "kiyori.anima.directory" && json.getInt("schema_version") == 2 &&
            json.getString("engine") == "anima_harem_fourgraph_v1" && json.getString("model_id") == catalog.id &&
            json.getString("title") == catalog.title && hashPattern.matches(json.getString("source_sha256"))) { "ANIMA_MANIFEST_CONTRACT_MISMATCH" }
        val target = json.getJSONObject("target")
        exact(target, setOf("soc", "neuron_major"))
        require(target.getString("soc") == "mt6991" && target.getInt("neuron_major") == 8) { "ANIMA_MANIFEST_TARGET_MISMATCH" }
        val generation = json.getJSONObject("generation")
        exact(generation, setOf("canvases", "default_width", "default_height", "steps", "cfg", "sampler", "schedule"))
        val canvases = generation.getJSONArray("canvases")
        require(canvases.length() == AnimaCanvases.harem.size && generation.getInt("default_width") == 896 &&
            generation.getInt("default_height") == 1152 && generation.getInt("cfg") == 1 && generation.getString("sampler") == "euler" &&
            generation.getString("schedule") == "continuous_shift3" && generation.getJSONArray("steps").toString() == steps.joinToString(",", "[", "]")) {
            "ANIMA_MANIFEST_GENERATION_MISMATCH"
        }
        AnimaCanvases.harem.forEachIndexed { index, canvas ->
            val row = canvases.getJSONObject(index)
            exact(row, setOf("width", "height"))
            require(row.getInt("width") == canvas.width && row.getInt("height") == canvas.height) { "ANIMA_MANIFEST_GENERATION_MISMATCH" }
        }
        val verification = json.getJSONObject("verification")
        exact(verification, setOf("state", "device_executed", "quality_accepted"))
        require(verification.getString("state") == "experimental" && verification.get("device_executed") == false &&
            verification.get("quality_accepted") == false) { "ANIMA_MANIFEST_VERIFICATION_MISMATCH" }
        val records = json.getJSONArray("files")
        require(records.length() == if (extra) 36 else 34) { "ANIMA_MANIFEST_FILE_COVERAGE" }
        val seen = mutableSetOf<String>()
        val assets = mutableSetOf<String>()
        val files = List(records.length()) { index ->
            val row = records.getJSONObject(index)
            val bundled = row.has("asset")
            exact(row, if (bundled) setOf("path", "bytes", "sha256", "asset") else setOf("path", "bytes", "sha256"))
            val path = row.getString("path")
            val size = row.getLong("bytes")
            val hash = row.getString("sha256")
            require(path.matches(Regex("[A-Za-z0-9_./-]+")) && path.split('/').none { it.isEmpty() || it == "." || it == ".." } &&
                !path.startsWith('/') && seen.add(path) && size in 1..1_500_000_000L && hashPattern.matches(hash)) { "ANIMA_MANIFEST_FILE_CONTRACT" }
            val asset = if (bundled) row.getString("asset").also {
                require(it.startsWith("anima/harem1mp/") && it.removePrefix("anima/harem1mp/").matches(Regex("[A-Za-z0-9_.-]+\\.gzip")) && assets.add(it)) {
                    "ANIMA_MANIFEST_FILE_CONTRACT"
                }
            } else null
            AnimaModelFile(path, size, hash, asset)
        }
        require(files.count { it.bundledAsset != null } == 8 && files.sumOf { it.bytes } == totalBytes &&
            files.filter { it.bundledAsset == null }.sumOf { it.bytes } == downloadBytes &&
            json.getLong("total_bytes") == totalBytes && json.getLong("download_bytes") == downloadBytes) { "ANIMA_MANIFEST_TOTAL_SIZE" }
        return AnimaModelManifest(catalog, files, totalBytes, bytes.copyOf(), steps)
    }

    private fun exact(value: JSONObject, keys: Set<String>) {
        require(value.keys().asSequence().toSet() == keys) { "ANIMA_MANIFEST_SCHEMA_MISMATCH" }
    }
}
