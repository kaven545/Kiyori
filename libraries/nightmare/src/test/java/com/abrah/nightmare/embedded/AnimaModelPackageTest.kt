package com.abrah.nightmare.embedded

import androidx.test.core.app.ApplicationProvider
import com.abrah.nightmare.AnimaGguf
import com.abrah.nightmare.BackendProcess
import com.abrah.nightmare.CustomModels
import com.abrah.nightmare.Family
import com.abrah.nightmare.GgufHeader
import com.abrah.nightmare.ModelCatalog
import com.abrah.nightmare.ModelSpec
import com.abrah.nightmare.NODE_TYPES
import com.abrah.nightmare.Res
import com.abrah.nightmare.SdSampler
import com.abrah.nightmare.retargetedGraph
import com.abrah.nightmare.modelRecipeRetarget
import com.abrah.nightmare.canvas.defaultWorkflow
import com.abrah.nightmare.canvas.img2imgWorkflow
import com.abrah.nightmare.canvas.toJson
import com.abrah.nightmare.canvas.workflowFromJson
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 显式模型制作入口：对真实字节运行原版转换器与 importer，而非用缩小夹具代替完整模型。
 * 只由 package_anima.py 传入绝对 job 路径；普通回归不下载或生成多 GB 模型。
 */
@RunWith(RobolectricTestRunner::class)
class AnimaModelPackageTest {
    private fun workflows(
        spec: ModelSpec, res: Res = Res(2048, 2048), prefix: String = "anima-2048",
    ): Map<String, String> = mapOf(
        "$prefix-text-to-image.workflow.json" to defaultWorkflow(),
        "$prefix-image-to-image.workflow.json" to img2imgWorkflow(),
    ).mapValues { (filename, workflow) ->
        val graph = retargetedGraph(workflow.graph, NODE_TYPES, spec, res)
        val recipe = modelRecipeRetarget(graph, NODE_TYPES, spec)
        val ready = graph.copy(nodes = graph.nodes.map { node ->
            // 原版 recipe 读当前选中模型的提示词；独立导出必须改为目标 Anima 的推荐词，避免继承 SD 的反动漫负面词。
            if (node.type == "core.prompt") node.copy(params = mapOf("prompt" to spec.starterPrompt, "negative" to spec.starterNegative))
            else node.copy(params = node.params + recipe[node.id].orEmpty())
        })
        val json = workflow.copy(graph = ready).toJson(NODE_TYPES)
        val loaded = workflowFromJson(json)
        assertTrue(loaded.notes.isEmpty())
        assertTrue(loaded.requires.isEmpty())
        val sampler = loaded.workflow.graph.nodes.single { it.type == SdSampler.ANIMA_DIT.name }
        assertEquals(spec.id, sampler.params["model"])
        assertEquals(res.width.toString(), sampler.params["width"])
        assertEquals(res.height.toString(), sampler.params["height"])
        assertEquals(spec.steps.toString(), sampler.params["steps"])
        assertEquals(1.0, sampler.params.getValue("cfg").toDouble(), 0.0)
        assertEquals("euler", sampler.params["scheduler"])
        assertEquals(filename.contains("image-to-image"), sampler.inputs.containsKey("image"))
        val prompt = loaded.workflow.graph.nodes.single { it.type == "core.prompt" }
        assertEquals(spec.starterPrompt, prompt.params["prompt"])
        assertEquals(spec.starterNegative, prompt.params["negative"])
        json
    }

    private fun allWorkflows(spec: ModelSpec) = workflows(spec) +
        workflows(spec.copy(steps = 8), Res(2048, 1152), "anima-2048x1152-8step")

    @Test
    fun workflowParametersSurviveProductionParser() {
        val original = ModelCatalog.builtIn.single { it.id == "anima_turbo_1_1" }
        val job = System.getenv("KIYORI_ANIMA_MODEL_JOB")?.let { JSONObject(File(it).readText()) }
        val spec = if (job != null) original.copy(id = job.getString("model_id")) else original
        val flows = allWorkflows(spec)
        assertEquals(4, flows.size)
        if (job != null) for ((name, json) in flows) File(job.getString("output"), name).writeText(json + "\n")
    }

    private fun digest(file: File): String {
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val bytes = ByteArray(4 * 1024 * 1024)
            while (true) {
                val count = input.read(bytes)
                if (count < 0) break
                hash.update(bytes, 0, count)
            }
        }
        return hash.digest().joinToString("") { "%02x".format(it) }
    }

    @Test
    fun produceCompleteModelAndImportOffline() {
        val path = System.getenv("KIYORI_ANIMA_MODEL_JOB")
        assumeTrue("Explicit real-model production job only", !path.isNullOrBlank())
        val job = JSONObject(File(requireNotNull(path)).readText())
        val output = File(job.getString("output"))
        val model = File(output, "model")
        val source = File(job.getString("source"))
        assertEquals(job.getString("source_sha256"), digest(source))
        val inputs = JSONObject(File(model, "inputs.json").readText()).getJSONArray("files")
        for (i in 1 until inputs.length()) {
            val expected = inputs.getJSONObject(i)
            val file = File(model, expected.getString("name"))
            assertEquals(file.name, expected.getLong("bytes"), file.length())
            assertEquals(file.name, expected.getString("sha256"), digest(file))
        }

        val bf16 = job.optString("precision", "q8") == "bf16"
        val converted = File(model, if (bf16) "dit.safetensors" else "dit.gguf")
        assertFalse("Never overwrite an existing model", converted.exists())
        val part = File(model, converted.name + ".part")
        val count = if (bf16) {
            // 保留官方 BF16 字节，禁止先量化再解量化；原版 DiT loader 支持 safetensors。
            source.inputStream().use { input -> part.outputStream().use { input.copyTo(it, 4 * 1024 * 1024) } }
            part.length()
        } else AnimaGguf.convert(source, part, { done, total ->
            if (done == total) println("Anima production conversion complete: $done/$total")
        }, { false })
        if (!bf16) assertEquals(AnimaGguf.TURBO_11_BYTES, count)
        assertEquals(job.getLong("expected_output_bytes"), part.length())
        if (bf16) {
            assertEquals("Official BF16 bytes must survive production", digest(source), digest(part))
            val header = RandomAccessFile(part, "r").use { input ->
                val prefix = ByteArray(8).also { input.readFully(it) }
                val size = ByteBuffer.wrap(prefix).order(ByteOrder.LITTLE_ENDIAN).long
                assertTrue(size in 1..(64L * 1024 * 1024))
                JSONObject(ByteArray(size.toInt()).also { input.readFully(it) }.toString(Charsets.UTF_8))
            }
            val names = header.keys().asSequence().filter { it != "__metadata__" }.toList()
            assertEquals(685, names.size)
            for (name in names) assertEquals("Unquantized tensor: $name", "BF16", header.getJSONObject(name).getString("dtype"))
            assertTrue("No Q8 sidecar can override BF16", !File(model, "dit.gguf").exists())
            val encoder = File(model, "llm.gguf")
            assertTrue(GgufHeader.isComplete(encoder))
            val encTable = encoder.inputStream().use { GgufHeader.parse(it.readNBytes(16 * 1024 * 1024)) }
            assertEquals("Text encoder must also be unquantized", setOf("F16", "F32"), encTable.types)
        } else {
            assertTrue("GGUF tensor offsets must account for the complete file", GgufHeader.isComplete(part))
            val table = part.inputStream().use { GgufHeader.parse(it.readNBytes(1024 * 1024)) }
            assertEquals(685, table.tensors)
            assertEquals(setOf("F32", "Q8_0"), table.types)
            val tensors = JSONObject(table.json)
            for (name in tensors.keys()) {
                val shape = tensors.getJSONObject(name).getJSONArray("shape")
                val f32 = shape.length() == 1 || name.startsWith("final_layer.") || name.startsWith("t_embedder.") ||
                    shape.getLong(shape.length() - 1) % 32 != 0L
                assertEquals("Sensitive tensor type: $name", if (f32) "F32" else "Q8_0", table.typeOf[name])
            }
        }
        assertTrue(part.renameTo(converted))

        val files = model.listFiles()!!.filter { it.isFile }.sortedBy { it.name }
        val records = JSONObject()
        for (file in files) records.put(file.name, JSONObject().put("bytes", file.length()).put("sha256", digest(file)))
        val manifest = JSONObject().put("schema", 1).put("model_id", job.getString("model_id"))
            .put("model", "Anima Turbo 1.1").put("precision", if (bf16)
                "BF16 DiT; F16/F32 text encoder; original VAE" else "Q8_0 with upstream F32 exceptions")
            .put("source_sha256", job.getString("source_sha256"))
            .put("nightmare_revision", job.getString("nightmare_revision"))
            .put("converter_sha256", job.getJSONObject("converter_sha256"))
            .put("canvas", "512..2048 per axis, step 64; 2048 quality verification_pending")
            .put("device_acceptance", "verification_pending").put("files", records)
        File(model, "model-manifest.json").writeText(manifest.toString(2) + "\n")

        val archive = File(output, job.getString("model_id") + ".zip")
        assertFalse("Never overwrite a delivered package", archive.exists())
        val zipPart = File(output, archive.name + ".part")
        ZipOutputStream(zipPart.outputStream().buffered(4 * 1024 * 1024)).use { zip ->
            for (file in model.listFiles()!!.filter { it.isFile }.sortedBy { it.name }) {
                // STORE 避免手机导入时消耗压缩解码计算；CRC 必须来自本次真实组件。
                val crc = java.util.zip.CRC32()
                file.inputStream().buffered().use { input ->
                    val bytes = ByteArray(4 * 1024 * 1024)
                    while (true) {
                        val n = input.read(bytes)
                        if (n < 0) break
                        crc.update(bytes, 0, n)
                    }
                }
                zip.putNextEntry(ZipEntry(file.name).apply {
                    method = ZipEntry.STORED
                    size = file.length()
                    compressedSize = file.length()
                    this.crc = crc.value
                    time = 315532800000L
                })
                file.inputStream().use { it.copyTo(zip, 4 * 1024 * 1024) }
                zip.closeEntry()
            }
        }

        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val id = job.getString("model_id")
        assertFalse("Import must not overwrite another model", File(ModelCatalog.root(context), id).exists())
        val installed = CustomModels.import(context, id, { zipPart.inputStream() })
        assertEquals(Family.ANIMA_DIT, installed.family)
        assertEquals(ModelCatalog.KREA2, installed.backendType)
        assertTrue(installed.ownDitParts)
        assertFalse(installed.fixedCanvas)
        assertEquals(10, installed.steps)
        assertEquals(1.0, installed.cfg, 0.0)
        assertEquals("euler", installed.scheduler)
        assertTrue("All own components must be ready offline", installed.missing(context).isEmpty())
        assertEquals(2048, ModelCatalog.ditSnap(2048))
        val imported = installed.dir(context)
        for (name in records.keys()) {
            assertEquals("Real importer payload: $name", records.getJSONObject(name).getString("sha256"), digest(File(imported, name)))
        }
        if (bf16) {
            assertEquals(digest(source), digest(File(imported, "dit.safetensors")))
            assertFalse("Import cannot silently replace BF16 with Q8", File(imported, "dit.gguf").exists())
            // 自定义模型没有下载清单（builds/files 为空）；运行时通过模型目录读取真实文件。
            assertEquals(listOf("--type", installed.backendType, "--model_dir", imported.absolutePath),
                BackendProcess.modelLaunchArgs(installed.backendType, imported))
            assertEquals("1", BackendProcess.ditSpeedEnv(installed, 16L shl 30, false)["NM_KEEP_RUNNERS"])
            assertFalse(BackendProcess.ditSpeedEnv(installed, 16L shl 30, false).containsKey("NM_SPECTRUM"))
            assertNull("16GB must retain the existing whole-model memory policy",
                BackendProcess.importBudget(installed, count, 16L shl 30, 6L shl 30))
        } else assertTrue("The imported GGUF must remain complete", GgufHeader.isComplete(File(imported, "dit.gguf")))
        for ((name, json) in allWorkflows(installed)) File(output, name).writeText(json + "\n")
        assertTrue(zipPart.renameTo(archive))
        val report = JSONObject().put("schema", 1).put("status", "host_verified_device_pending")
            .put("family", installed.family.name).put("backend", installed.backendType)
            .put("missing", org.json.JSONArray(installed.missing(context)))
            .put("precision", if (bf16) "BF16" else "Q8_0/F32")
            .put("tensors", 685).put("converted_bytes", count)
            .put("package_sha256", digest(archive)).put("package_bytes", archive.length())
            .put("device_generation", "not_run").put("performance", "not_measured")
        File(output, "production-report.json").writeText(report.toString(2) + "\n")
        println(report.toString())
    }
}
