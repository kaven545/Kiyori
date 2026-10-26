package com.kiyori.data.anima

import java.security.MessageDigest
import org.json.JSONObject

internal enum class AnimaEngine { HOST_QK_512, HAREM_1MP }

internal data class AnimaCatalogEntry(
    val id: String,
    val title: String,
    val archiveBytes: Long,
    val archiveSha256: String,
    val manifestSha256: String,
    val turboLoraMerged: Boolean = false,
    val engine: AnimaEngine = AnimaEngine.HOST_QK_512,
) {
    val directorySource: Boolean get() = engine == AnimaEngine.HAREM_1MP
    val generationSupported: Boolean get() = directorySource || id.endsWith("-r2")
    val graphRevisionLabel: String get() = if (generationSupported) "天玑 9400 / 9400+ · NPU" else "旧实验包 · 需更新"
    val recommended: Boolean get() = directorySource
    val displayName: String get() = if (directorySource) "Anima Harem" else if (turboLoraMerged) "Anima Base + Turbo LoRA" else "Anima Turbo v1.1"
    val profile: String get() = if (directorySource) "W8A16 · 1MP · 多比例" else "W8A16 · 512 × 512"
    val downloadBytes: Long get() = if (directorySource) AnimaHaremManifest.DOWNLOAD_BYTES else archiveBytes
    val requiredSpace: Long get() = (if (directorySource) AnimaHaremManifest.TOTAL_BYTES else archiveBytes * 2) + 512L * 1024 * 1024
    val archiveFileName: String get() = when (id.removeSuffix("-r1").removeSuffix("-r2")) {
        "anima-turbo11-mt6991-hostqk-512" -> "anima-turbo11-mt6991-512.anima.zip"
        "anima-base10-turbolora02-mt6991-hostqk-512" -> "anima-base10-turbolora02-mt6991-512.anima.zip"
        else -> error("ANIMA_UNKNOWN_MODEL")
    }
    val licenseName: String get() = AnimaModelManifest.LICENSE_NAME +
        if (turboLoraMerged) "; Turbo LoRA: CircleStone Labs Non-Commercial License v1.0" else ""
}

/** 内容身份与下载地址分离；镜像地址不能替换清单或模型。当前未发布公共托管地址。 */
internal object AnimaModelCatalog {
    val harem1mp = AnimaCatalogEntry(
        id = "anima-harem-mt6991-w8a16-1mp", title = "Anima Harem · W8A16 · 1MP",
        archiveBytes = 0, archiveSha256 = "",
        manifestSha256 = "d05ff94fcea13023421a3b3bb52aebc0e4ebdc74bede4697c1c22523059b3c39",
        engine = AnimaEngine.HAREM_1MP,
    )
    val turbo512 = AnimaCatalogEntry(
        id = "anima-turbo11-mt6991-hostqk-512-r2",
        title = "Anima Turbo v1.1 · W8A16 · 512×512",
        archiveBytes = 5_219_592_120L,
        archiveSha256 = "82c6afdb2bbb1b4fbd279c8eb9b28a665eda1fc7eb1f7f4687a4a3baef7d92b4",
        manifestSha256 = "004a8f12d12d288a8d3aaefb2b25cf8a91f62dc955bafe1149ef47119e650942",
    )
    val baseTurboLora512 = AnimaCatalogEntry(
        id = "anima-base10-turbolora02-mt6991-hostqk-512-r2",
        title = "Anima Base v1.0 + Turbo LoRA v0.2 · W8A16 · 512×512",
        archiveBytes = 5_219_608_695L,
        archiveSha256 = "d8f04982b793074a1c43b9a2df1f8223810b6164fa1f493a2c67ee316f25ca22",
        manifestSha256 = "9bc5ba9c19e97cd149b3234db6d89c5fba5b4cc2419ca892e1e532c82ab6d68e",
        turboLoraMerged = true,
    )
    // 旧身份仍供安装恢复、显式删除、历史/预设读取和既有诊断解析；不再开启新生成。
    val legacyTurbo512 = AnimaCatalogEntry(
        id = "anima-turbo11-mt6991-hostqk-512-r1",
        title = "Anima Turbo v1.1 · W8A16 · 512×512",
        archiveBytes = 5_219_573_864L,
        archiveSha256 = "bc3dd2ea6fce2c912574003403a1734fc1ca34443a33ae8f748db84c0d85b2f4",
        manifestSha256 = "6a9d53ed94aa82db166c55b0db245d24d9ac91751c9237ee4e60d9471e99e94e",
    )
    val legacyBaseTurboLora512 = AnimaCatalogEntry(
        id = "anima-base10-turbolora02-mt6991-hostqk-512-r1",
        title = "Anima Base v1.0 + Turbo LoRA v0.2 · W8A16 · 512×512",
        archiveBytes = 5_219_587_679L,
        archiveSha256 = "6f8d842bf6258006c749e53247a2285c78c4b0a422af4b72efc4a5dcb98fac44",
        manifestSha256 = "96426ade778c64d88974f35d957a86374d6994c4f9270c3eb4e16a66fba0a43e",
        turboLoraMerged = true,
    )
    val entries: List<AnimaCatalogEntry> = listOf(harem1mp, turbo512, baseTurboLora512, legacyTurbo512, legacyBaseTurboLora512)
}

internal data class AnimaModelFile(val path: String, val bytes: Long, val sha256: String, val bundledAsset: String? = null)
internal data class AnimaModelManifest(
    val catalog: AnimaCatalogEntry,
    val files: List<AnimaModelFile>,
    val totalBytes: Long,
    val json: ByteArray,
    val supportedSteps: List<Int> = listOf(8, 12),
) {
    companion object {
        const val MAX_MANIFEST_BYTES = 256 * 1024
        const val SOURCE_LOCK_SHA256 = "faafc2e6cc9f265e6c331a14b2276542d17359ea44d601c9448c45a8d7232fbb"
        const val LICENSE_NAME = "CircleStone Labs Non-Commercial License v1.2"
        private val digestPattern = Regex("[0-9a-f]{64}")

        fun parse(bytes: ByteArray, catalog: AnimaCatalogEntry): AnimaModelManifest {
            if (catalog.directorySource) return AnimaHaremManifest.parse(bytes, catalog)
            require(bytes.size in 1..MAX_MANIFEST_BYTES && digest(bytes) == catalog.manifestSha256) {
                "ANIMA_MANIFEST_IDENTITY_MISMATCH"
            }
            // 摘要先绑定已审计目录，再做封闭 schema 检查；不信任任意导入清单的自报身份。
            val json = JSONObject(bytes.toString(Charsets.UTF_8))
            exactKeys(json, setOf("format", "schema_version", "engine", "model_id", "title", "target", "generation",
                "sources", "license", "verification", "files", "total_bytes"))
            require(json.string("format") == "kiyori.anima.package" && json.integer("schema_version") == 1L &&
                json.string("engine") == "anima2b_host_qk_v1" && json.string("model_id") == catalog.id &&
                json.string("title") == catalog.title && json.string("license") == catalog.licenseName) { "ANIMA_MANIFEST_CONTRACT_MISMATCH" }
            val target = json.getJSONObject("target")
            exactKeys(target, setOf("soc", "neuron_major", "compiler_version"))
            require(target.string("soc") == "mt6991" && target.integer("neuron_major") == 8L &&
                target.string("compiler_version") == "8.2.30") { "ANIMA_MANIFEST_TARGET_MISMATCH" }
            val generation = json.getJSONObject("generation")
            exactKeys(generation, setOf("width", "height", "steps", "cfg", "sampler", "schedule"))
            val steps = generation.getJSONArray("steps")
            require(generation.integer("width") == 512L && generation.integer("height") == 512L &&
                generation.integer("cfg") == 1L && generation.string("sampler") == "euler" &&
                generation.string("schedule") == "simple_1000_shift3" && steps.length() == 2 &&
                steps.get(0) is Int && steps.get(0) == 8 && steps.get(1) is Int && steps.get(1) == 12) {
                "ANIMA_MANIFEST_GENERATION_MISMATCH"
            }
            val verification = json.getJSONObject("verification")
            exactKeys(verification, setOf("state", "device_executed", "quality_accepted", "evidence_sha256"))
            require(verification.string("state") == "experimental" && verification.get("device_executed") == false &&
                verification.get("quality_accepted") == false) { "ANIMA_MANIFEST_VERIFICATION_MISMATCH" }
            val evidence = verification.getJSONObject("evidence_sha256")
            exactKeys(evidence, setOf("dit", "qwen", "adapter", "vae", "tokenizers"))
            require(evidence.keys().asSequence().all { digestPattern.matches(evidence.string(it)) })
            val bounds = fileBounds(catalog)
            val rows = json.getJSONArray("files")
            require(rows.length() == bounds.size) { "ANIMA_MANIFEST_FILE_COVERAGE" }
            val seen = mutableSetOf<String>()
            val files = List(rows.length()) { index ->
                val row = rows.getJSONObject(index)
                exactKeys(row, setOf("path", "bytes", "sha256"))
                val path = row.string("path")
                val size = row.integer("bytes")
                val hash = row.string("sha256")
                require(path in bounds && seen.add(path) && size in bounds.getValue(path) && digestPattern.matches(hash)) {
                    "ANIMA_MANIFEST_FILE_CONTRACT"
                }
                AnimaModelFile(path, size, hash)
            }
            val total = files.sumOf { it.bytes }
            require(total == json.integer("total_bytes") && total <= 8L * 1024 * 1024 * 1024) { "ANIMA_MANIFEST_TOTAL_SIZE" }
            require(files.single { it.path == "source-lock.json" }.sha256 == SOURCE_LOCK_SHA256) { "ANIMA_SOURCE_LOCK_MISMATCH" }
            return AnimaModelManifest(catalog, files, total, bytes.copyOf())
        }

        fun digest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
            .digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }

        /** 与 package_contract.py 的封闭 schema 对照；目录集合不由下载清单任意扩大。 */
        fun fileBounds(catalog: AnimaCatalogEntry = AnimaModelCatalog.turbo512): Map<String, LongRange> = buildMap {
            val mb = 1024L * 1024
            put("dit/outer.bin", 74_489_856L..74_489_856L)
            put("qwen/embedding.bf16", 311_164_928L..311_164_928L)
            put("qwen/final-norm.f32", 4096L..4096L)
            put("adapter/embedding.bf16", 65_798_144L..65_798_144L)
            put("adapter/adapter-final.mnn", mb..16 * mb)
            put("vae/vae.mnn", mb..256 * mb)
            put("tokenizers/qwen.json", 1L..16 * mb)
            put("tokenizers/t5.json", 1L..8 * mb)
            put("source-lock.json", 1L..64 * 1024L)
            put("licenses/Anima-LICENSE.md", 18_259L..18_259L)
            put("licenses/Anima-README.md", 11_846L..11_846L)
            put("licenses/NVIDIA-Open-Model-License.pdf", 79_005L..79_005L)
            if (catalog.turboLoraMerged) {
                put("licenses/Turbo-LoRA-LICENSE.md", 17_688L..17_688L)
                put("licenses/Turbo-LoRA-README.md", 218L..218L)
            }
            put("NOTICE.txt", 1L..16 * 1024L)
            for (index in 0 until 28) {
                val number = index.toString().padStart(2, '0')
                put("qwen/qwen-layer-$number.mnn", mb..128 * mb)
                put("dit/block-$number/host.bin", 25_167_872L..25_167_872L)
                for (branch in listOf("self_attn.pre", "self_attn.post", "cross_attn.pre", "cross_attn.post", "mlp")) {
                    put("dit/block-$number/$branch.dla", 1024L..256 * mb)
                }
            }
            for (index in 0 until 6) put("adapter/adapter-layer-0$index.mnn", mb..128 * mb)
        }

        private fun exactKeys(value: JSONObject, expected: Set<String>) {
            require(value.keys().asSequence().toSet() == expected) { "ANIMA_MANIFEST_SCHEMA_MISMATCH" }
        }
        private fun JSONObject.string(name: String): String = (get(name) as? String)
            ?: throw IllegalArgumentException("ANIMA_MANIFEST_STRING_REQUIRED")
        private fun JSONObject.integer(name: String): Long = when (val value = get(name)) {
            is Int -> value.toLong()
            is Long -> value
            else -> throw IllegalArgumentException("ANIMA_MANIFEST_INTEGER_REQUIRED")
        }
    }
}
