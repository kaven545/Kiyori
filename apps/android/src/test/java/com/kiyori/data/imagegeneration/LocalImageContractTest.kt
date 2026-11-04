package com.kiyori.data.imagegeneration

import com.kiyori.data.anima.AnimaGenerationRequest
import com.kiyori.data.anima.AnimaModelCatalog
import com.kiyori.data.anima.AnimaResultStore
import com.kiyori.runtime.imagegeneration.LocalDreamStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = android.app.Application::class)
class LocalImageContractTest {
    @get:Rule val folder = TemporaryFolder()
    private val id = "localdream-00000000-0000-0000-0000-000000000001"
    private fun request() = LocalImageRequest(id, LocalImageFormat.SD15_MNN, "a cat", seed = 0xffff_ffffL)
    private fun archive(format: LocalImageFormat, extra: Map<String, String> = emptyMap()): ByteArray = ByteArrayOutputStream().use { output ->
        ZipOutputStream(output).use { zip ->
            (format.requiredFiles.associateWith { "fixture:$it" } + extra).forEach { (name, data) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(data.toByteArray()); zip.closeEntry()
            }
        }; output.toByteArray()
    }
    private fun png(width: Int, height: Int): ByteArray = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN)
        .put(byteArrayOf(0x89.toByte(),80,78,71,13,10,26,10)).putInt(13).putInt(0x49484452).putInt(width).putInt(height).array()
    private fun complete(request: LocalImageRequest, image: ByteArray = png(request.width, request.height)) = JSONObject()
        .put("type", "complete").put("format", "png").put("width", request.width).put("height", request.height)
        .put("seed", request.seed).put("image", Base64.getEncoder().encodeToString(image))

    private fun engineEvent() = JSONObject().put("type", "diagnostic").put("schema", 1)
        .put("operation", 8).put("component", 2).put("graph", -1).put("state", 2).put("sampling_step", 1)
        .put("status", 0xffffL).put("microseconds", 600_000L).put("bytes", 2_512_814_080L)
        .put("rss_bytes", 3_000_000_000L).put("peak_rss_bytes", 4_000_000_000L)

    @Test fun engineDiagnosticsCarryLargeNumericBoundariesWithoutPrivateText() {
        val r = request()
        val event = engineEvent().put("prompt", "private prompt").put("path", "/private/model.bin")
        val received = mutableListOf<LocalImageEngineDiagnostic>()
        val input = "data: $event\n\ndata: ${complete(r)}\n\n"
        LocalDreamStream.readWithDiagnostics(StringReader(input), r.width, r.height, r.seed, { false }, received::add) { _, _, _ -> }
        val diagnostic = received.single()
        assertEquals(2_512_814_080L, diagnostic.values.getValue("bytes"))
        assertEquals("context_create", diagnostic.operation)
        assertEquals("dit_part1", diagnostic.component)
        val exited = LocalImageEngineDiagnostic.processExit(137)
        assertEquals("process_exit", exited.operation)
        assertEquals(137L, exited.values.getValue("status"))
        assertFalse(diagnostic.json().toString().contains("private"))
        assertThrows(UnsupportedOperationException::class.java) { (diagnostic.values as MutableMap<String, Long>)["seed"] = 1234L }
        for ((name, value) in listOf("schema" to 2, "operation" to 99, "component" to 9, "graph" to 7,
            "state" to 3, "sampling_step" to 51, "status" to -1, "status" to 65536, "bytes" to 0x1_0000_0000_0L,
            "rss_bytes" to "123", "microseconds" to 1.5)) {
            val invalid = engineEvent().put(name, value)
            assertThrows(IllegalArgumentException::class.java) { LocalImageEngineDiagnostic.parse(invalid) }
        }
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            LocalDreamStream.readWithDiagnostics(StringReader(input), r.width, r.height, r.seed, { false },
                { throw java.util.concurrent.CancellationException("ANIMA_OPERATION_CANCELLED") }) { _, _, _ -> }
        }
    }

    @Test fun graphSwitchPolicySurvivesStreamAndRejectsMissingOrInvalidNumbers() {
        val r = request()
        val event = engineEvent().put("operation", 16).put("state", 1).put("status", 0)
            .put("graph_switching", 1).put("persistent_binary", 1).put("graph_count", 7)
            .put("read_budget_mb", 25).put("capability", 0).put("removed_shared_group", 1)
            .put("prompt", "private prompt").put("path", "/private/model.bin")
        val received = mutableListOf<LocalImageEngineDiagnostic>()
        LocalDreamStream.readWithDiagnostics(StringReader("data: $event\n\ndata: ${complete(r)}\n\n"),
            r.width, r.height, r.seed, { false }, received::add) { _, _, _ -> }
        val diagnostic = received.single()
        assertEquals("graph_switch_policy", diagnostic.operation)
        assertEquals(7L, diagnostic.values.getValue("graph_count"))
        assertEquals(1L, diagnostic.values.getValue("removed_shared_group"))
        assertFalse(diagnostic.json().toString().contains("private"))
        for (name in listOf("graph_switching", "persistent_binary", "graph_count", "read_budget_mb", "capability", "removed_shared_group")) {
            val missing = JSONObject(event.toString()).apply { remove(name) }
            assertThrows(IllegalArgumentException::class.java) { LocalImageEngineDiagnostic.parse(missing) }
        }
        for ((name, value) in listOf("graph_switching" to 0, "persistent_binary" to 0, "graph_count" to 8,
            "read_budget_mb" to 0, "capability" to 4, "removed_shared_group" to 2, "capability" to "1")) {
            assertThrows(IllegalArgumentException::class.java) {
                LocalImageEngineDiagnostic.parse(JSONObject(event.toString()).put(name, value))
            }
        }
        for (capability in 1..3) {
            val unsupported = LocalImageEngineDiagnostic.parse(JSONObject(event.toString())
                .put("state", 2).put("capability", capability))
            assertEquals(capability.toLong(), unsupported.values.getValue("capability"))
        }
        val reclaimed = LocalImageEngineDiagnostic.parse(engineEvent().put("operation", 17).put("status", 0))
        assertEquals("mapped_page_reclaim", reclaimed.operation)
        assertFalse(reclaimed.values.containsKey("graph_switching"))
    }

    @Test fun engineErrorsPreserveKnownCodesAndHashUnknownCausesWithoutRetainingText() {
        val r = request()
        fun failure(message: String): com.kiyori.data.anima.AnimaFailure {
            val event = JSONObject().put("type", "error").put("message", message)
            val error = assertThrows(LocalImageEngineFailure::class.java) {
                LocalDreamStream.read(StringReader("data: $event\n\n"), r.width, r.height, r.seed, { false }) { _, _, _ -> }
            }
            assertFalse(error.toString().contains("private"))
            return com.kiyori.data.anima.AnimaFailure.classify(error, "本地推理")
        }
        assertEquals("ANIMA_QNN_CONTEXT_CREATE_FAILED", failure("ANIMA_QNN_CONTEXT_CREATE_FAILED").code)
        for (code in listOf("ANIMA_QNN_CONTEXT_ALLOCATION_FAILED", "ANIMA_QNN_GRAPH_SWITCH_UNSUPPORTED",
            "ANIMA_QNN_CONTEXT_POLICY_INVALID", "ANIMA_QNN_PERSISTENT_BINARY_REQUIRED",
            "ANIMA_QNN_NONFINITE_INPUT", "ANIMA_QNN_NONFINITE_OUTPUT",
            "ANIMA_NATIVE_NONFINITE_INPUT", "ANIMA_NATIVE_NONFINITE_OUTPUT")) {
            assertEquals(code, failure(code).code)
        }
        val first = failure("unknown private prompt /private/one.bin")
        val second = failure("unknown private prompt /private/two.bin")
        assertEquals("ANIMA_LOCAL_INFERENCE_FAILED", first.code)
        assertEquals("ANIMA_LOCAL_INFERENCE_FAILED", first.reason)
        assertNotEquals(first.fingerprint, second.fingerprint)
    }

    @Test fun nonfiniteBoundaryKeepsExactGraphAndOriginalDeviceFingerprint() {
        val event = LocalImageEngineDiagnostic.parse(engineEvent().put("operation", 18)
            .put("component", 3).put("graph", 6).put("sampling_step", 2).put("status", 0))
        assertEquals("tensor_finite", event.operation)
        assertEquals("dit_part2", event.component)
        assertEquals(6L, event.graph)
        assertEquals(2L, event.values.getValue("sampling_step"))
        val failure = LocalImageEngineFailure("ANIMA_NATIVE_NONFINITE_INPUT")
        assertEquals("ANIMA_NATIVE_NONFINITE_INPUT", failure.message)
        assertEquals("1b42aba51e72cda8f703e1e4bdaee5bb122a3826ee98bcbfd37ebbffb08c86d4", failure.sourceFingerprint)
    }

    @Test fun bindingAndShapeRejectionsAreDistinctFromActualGraphExecutionFailures() {
        for (code in listOf("ANIMA_QNN_INPUT_BINDING_FAILED", "ANIMA_QNN_TENSOR_SHAPE_INVALID")) {
            val failure = LocalImageEngineFailure(code)
            assertEquals(code, failure.message)
            assertEquals(code, com.kiyori.data.anima.AnimaFailure.classify(failure, "本地推理").code)
        }
        val rejected = LocalImageEngineDiagnostic.parse(engineEvent().put("operation", 12)
            .put("component", 2).put("state", 2).put("status", 3).put("sampling_step", 1))
        assertEquals("shape_check", rejected.operation)
        assertEquals("dit_part1", rejected.component)
        assertEquals(3L, rejected.values.getValue("status"))
        // 旧设备日志仍可识别；新 native 在绑定失败处抛出具体错误，不再落到该泛化消息。
        val legacy = LocalImageEngineFailure("Anima UNet part1 failed")
        assertEquals("ANIMA_QNN_GRAPH_EXECUTE_FAILED", legacy.message)
        assertEquals("ddaaab6c57ee84c8372af5721fb3de4a7e840dc3a80f5382d9652ebf31e8b3d6", legacy.sourceFingerprint)
    }

    @Test fun flexibleIoAndCacheBudgetEventsRemainNumericAndBounded() {
        for ((operation, name) in listOf(24 to "flexible_io_validation", 25 to "flexible_cache_budget", 26 to "flexible_cache_resident")) {
            val event = LocalImageEngineDiagnostic.parse(engineEvent().put("operation", operation).put("status", 0)
                .put("bytes", 1L shl 30).put("microseconds", 2000))
            assertEquals(name, event.operation)
            assertEquals(1L shl 30, event.values.getValue("bytes"))
        }
        assertThrows(IllegalArgumentException::class.java) { LocalImageEngineDiagnostic.parse(engineEvent().put("operation", 30)) }
    }

    @Test fun attentionRpcFailureKeepsFullStatusAndOriginalDeviceFingerprint() {
        val raw = "ANIMA_FLEXIBLE_HMX_EXECUTE_FAILED:-2147482237"
        val failure = LocalImageEngineFailure(raw)
        assertEquals("ANIMA_FLEXIBLE_HMX_RPC_BUSY", failure.message)
        assertEquals("df32b8e79f00cebcc29949fb5cdeabb91413adcc4d39b64564ce3ec74642911f", failure.sourceFingerprint)
        assertEquals("ANIMA_FLEXIBLE_HMX_RPC_BUSY", com.kiyori.data.anima.AnimaFailure.classify(failure, "本地推理").code)
        for ((op, name) in listOf(27 to "flexible_attention_open", 28 to "flexible_attention_execute", 29 to "flexible_attention_close")) {
            val event = LocalImageEngineDiagnostic.parse(engineEvent().put("operation", op).put("status", 0x80000583L).put("sampling_step", 1))
            assertEquals(name, event.operation)
            assertEquals(0x80000583L, event.values.getValue("status"))
            assertEquals(1L, event.values.getValue("sampling_step"))
        }
        assertThrows(IllegalArgumentException::class.java) { LocalImageEngineDiagnostic.parse(engineEvent().put("operation", 28).put("status", 0x100000000L)) }
        assertThrows(IllegalArgumentException::class.java) { LocalImageEngineDiagnostic.parse(engineEvent().put("operation", 13).put("status", 0x80000583L)) }
        assertEquals("ANIMA_FLEXIBLE_HMX_OPEN_FAILED", LocalImageEngineFailure("ANIMA_FLEXIBLE_HMX_OPEN_FAILED:14").message)
        for (unsafe in listOf("ANIMA_FLEXIBLE_HMX_EXECUTE_FAILED:14 /private/prompt", "ANIMA_FLEXIBLE_HMX_EXECUTE_FAILED:4294967296"))
            assertEquals("ANIMA_LOCAL_INFERENCE_FAILED", LocalImageEngineFailure(unsafe).message)
    }

    @Test fun actualBundledLibraryIncludesAllTagsAndRoundTripsLongDescriptions() {
        val tags = LocalPromptLibraryStore.parse(java.io.File("src/main/assets/local_image/prompt-library.txt").readText())
        assertEquals(3981, tags.size)
        assertTrue(tags.any { it.chinese.length > 200 })
        val store = LocalPromptLibraryStore(org.robolectric.RuntimeEnvironment.getApplication())
        val library = LocalPromptLibrary(tags, listOf(LocalPromptPreset("test", "cat", "bad")))
        store.save(library)
        assertEquals(library, store.load())
    }

    @Test fun chipCompatibilityDoesNotGrantNeuronOnSnapdragonOrUnknownFutureSoc() {
        assertNull(LocalImageFormat.SD15_QNN.unsupportedReason("SM8850",35))
        assertNull(LocalImageFormat.ZIMAGE.unsupportedReason("SM8850-AC",35))
        assertNotNull(LocalImageFormat.ZIMAGE.unsupportedReason("MT6991",35))
        assertNotNull(LocalImageFormat.ZIMAGE.unsupportedReason("SM9999",35))
        assertNotNull(LocalImageFormat.ANIMA_QNN.unsupportedReason("SM8550",35))
        assertNull(LocalImageFormat.SD15_MNN.unsupportedReason("MT6991",35))
        assertNotNull(LocalImageFormat.SD15_MNN.unsupportedReason("MT6991",34))
        AnimaGenerationRequest("cat", 0, 8, modelId = AnimaModelCatalog.harem1mp.id).validateForGeneration()
    }
    @Test fun requestsRoundTripEveryUserParameterAndRejectSilentSizeConversion() {
        val value = request().copy(negativePrompt = "bad", cfg = 4.5f, denoise = 0.75f, useOpenCl = true,
            scheduler = "euler_a", inputId = "00000000-0000-0000-0000-000000000002", upscale = true,
            maskId = "00000000-0000-0000-0000-000000000003")
        assertEquals(value, LocalImageRequest.parse(value.json().toString()))
        listOf(request().copy(seed = -1), request().copy(seed = 0x1_0000_0000L), request().copy(cfg = Float.NaN),
            request().copy(steps = 51), request().copy(width = 513), request().copy(scheduler = "unknown"),
            request().copy(format = LocalImageFormat.SDXL_QNN), request().copy(modelId = "../escape"),
            request().copy(format = LocalImageFormat.ZIMAGE, width = 1000)).forEach {
            assertThrows(IllegalArgumentException::class.java) { it.validate() }
        }
    }
    @Test fun progressCountsEncoderAndVaeStagesBeyondFiftySamplingSteps() {
        val r = request().copy(steps = 50)
        val input = "data: {\"type\":\"progress\",\"step\":1,\"total_steps\":53}\n\n" +
            "data: {\"type\":\"progress\",\"step\":53,\"total_steps\":53}\n\n" + "data: ${complete(r)}\n\n"
        val steps = mutableListOf<Pair<Int, Int>>()
        LocalDreamStream.read(StringReader(input), r.width, r.height, r.seed, { false }) { done, total, _ -> steps += done to total }
        assertEquals(listOf(1 to 53, 53 to 53), steps)
        assertThrows(IllegalArgumentException::class.java) { r.copy(inputId = null, maskId = "00000000-0000-0000-0000-000000000003").validate() }
    }
    @Test fun atomicImportLeaseIntegrityAndIndependentDeletion() {
        val store = LocalImageModelStore(folder.newFolder())
        val a = store.importZip(ByteArrayInputStream(archive(LocalImageFormat.SD15_MNN, mapOf("upscaler.bin" to "fixture"))), "Alpha", LocalImageFormat.SD15_MNN, "")
        assertFalse("A file alone must not advertise an unsupported MNN upscaler", a.upscaler)
        val b = store.importZip(ByteArrayInputStream(archive(LocalImageFormat.SDXL_MNN)), "Beta", LocalImageFormat.SDXL_MNN, "")
        store.acquire(a.id).use { assertThrows(IllegalArgumentException::class.java) { store.delete(a.id) } }
        store.delete(a.id); assertEquals(listOf(b.id), store.list().map { it.id })
        java.io.File(store.root, "${b.id}/unet.mnn").writeText("changed")
        assertThrows(IllegalArgumentException::class.java) { store.acquire(b.id) }
    }
    @Test fun invalidAndCancelledImportsCannotPublishOrOverwriteExistingModels() {
        val store = LocalImageModelStore(folder.newFolder())
        val stable = store.importZip(ByteArrayInputStream(archive(LocalImageFormat.SD15_MNN)), "Keep", LocalImageFormat.SD15_MNN, "")
        for (name in listOf("../escape.bin", "/absolute.bin", "evil.so", "a/../escape.bin")) {
            assertThrows(IllegalArgumentException::class.java) {
                store.importZip(ByteArrayInputStream(archive(LocalImageFormat.SD15_MNN, mapOf(name to "bad"))), "Bad", LocalImageFormat.SD15_MNN, "")
            }
        }
        assertThrows(java.util.concurrent.CancellationException::class.java) {
            store.importZip(ByteArrayInputStream(archive(LocalImageFormat.SD15_MNN)), "Cancel", LocalImageFormat.SD15_MNN, "", { true })
        }
        assertEquals(listOf(stable.id), store.list().map { it.id })
        assertFalse(store.root.listFiles()!!.any { it.name.startsWith(".import-") })
    }
    @Test fun npuImportRequiresDeclaredSocAndCompleteFormat() {
        val store = LocalImageModelStore(folder.newFolder())
        assertThrows(IllegalArgumentException::class.java) { store.importZip(ByteArrayInputStream(archive(LocalImageFormat.SD15_QNN)), "Q", LocalImageFormat.SD15_QNN, "") }
        assertThrows(IllegalArgumentException::class.java) { store.importZip(ByteArrayInputStream(archive(LocalImageFormat.SD15_MNN)), "Q", LocalImageFormat.SD15_QNN, "SM8850") }
        assertTrue(store.list().isEmpty())
    }
    @Test fun globalAnimaImportBindsCompiledCanvasToExactComponentsAndKeepsFailedImportsAtomic() {
        val store = LocalImageModelStore(folder.newFolder())
        val format = LocalImageFormat.ANIMA_QNN
        val components = JSONObject()
        format.requiredFiles.forEach { name -> components.put(name, java.security.MessageDigest.getInstance("SHA-256")
            .digest("fixture:$name".toByteArray()).joinToString("") { "%02x".format(it) }) }
        val manifest = JSONObject().put("schema", 1).put("profile", "kiyori.anima.global.v1").put("soc", "SM8850")
            .put("htp_arch", "v81").put("sdk_version", "2.51.0.260929").put("width", 1920).put("height", 1080).put("components", components)
        fun import(value: JSONObject) = store.importZip(ByteArrayInputStream(archive(format,
            mapOf("anima-global.json" to value.toString()))), "Global", format, "SM8850")
        val installed = import(manifest)
        assertTrue(installed.globalAnima); assertFalse(installed.img2img)
        assertEquals(1920, installed.nativeWidth); assertEquals(1080, installed.nativeHeight)
        store.acquire(installed.id).use { lease ->
            lease.model.validateRequest(LocalImageRequest(installed.id, format, "solo cat", width = 1920, height = 1080, animaNativeGlobal = true))
        }
        for (bad in listOf(JSONObject(manifest.toString()).put("width", 1919), JSONObject(manifest.toString()).put("soc", "SM8750"),
            JSONObject(manifest.toString()).put("sdk_version", "unknown"), JSONObject(manifest.toString()).put("components", JSONObject(components.toString()).put("clip.bin", "0".repeat(64))))) {
            assertThrows(IllegalArgumentException::class.java) { import(bad) }
        }
        assertEquals(listOf(installed.id), store.list().map { it.id })
        assertFalse(store.root.listFiles()!!.any { it.name.startsWith(".import-") })
    }
    @Test fun sseRequiresOneValidTerminalAndChecksSeedAndPixelBoundary() {
        val req = request()
        val event = complete(req)
        fun read(text: String) = LocalDreamStream.read(StringReader(text), req.width, req.height, req.seed, { false }) { _, _, _ -> }
        assertArrayEquals(png(512,512), read("event: complete\ndata: $event\n\n").png)
        assertThrows(IllegalArgumentException::class.java) { read("data: {\"type\":\"progress\",\"step\":20,\"total_steps\":20}\n\n") }
        assertThrows(IllegalStateException::class.java) { read("data: {\"type\":\"error\",\"message\":\"private prompt\"}\n\n") }
        assertThrows(IllegalArgumentException::class.java) { read("data: ${complete(req, png(256,512))}\n\n") }
        val wrongChunk = png(512, 512).also { ByteBuffer.wrap(it).putInt(12, 0x49444154) }
        assertThrows(IllegalArgumentException::class.java) { read("data: ${complete(req, wrongChunk)}\n\n") }
        assertThrows(IllegalArgumentException::class.java) { read("data: ${complete(req).put("seed", 2)}\n\n") }
        assertThrows(IllegalArgumentException::class.java) { read("data: $event\n\ndata: $event\n\n") }
    }
    @Test fun sharedResultOwnerKeepsOldSchemasAndNewModelIdentity() {
        val store = AnimaResultStore(folder.newFolder())
        val req = request().copy(negativePrompt = "blur", scheduler = "euler_a")
        val old = store.publish(png(512,512), AnimaGenerationRequest("old",7,8,modelId = AnimaModelCatalog.turbo512.id), 12, "8.0.10")
        val first = store.publishLocal(png(512,512), req, 23)
        val derived = store.publishLocal(png(2048,2048), req, 30, 2048,2048,first.id)
        assertThrows(IllegalArgumentException::class.java) { store.publishLocal(png(1024,1024), req, 30, 1024,1024) }
        assertThrows(IllegalArgumentException::class.java) { store.publishLocal(png(2048,2048), req, 30, 2048,2048,"../invalid") }
        val invalid = png(512,512).also { ByteBuffer.wrap(it).putInt(12, 0x49444154) }
        assertThrows(IllegalArgumentException::class.java) { store.publishLocal(invalid, req, 30) }
        assertEquals(req, store.localParameters(first.id)); assertEquals(req, store.localParameters(derived.id))
        assertNull(store.localParameters(old.id)); assertEquals("old",store.parameters(old.id).request.prompt)
        assertEquals(3, store.list().size)
        store.delete(first.id); assertTrue(store.get(derived.id).image.isFile); assertTrue(store.get(old.id).image.isFile)
    }
    @Test fun unifiedGalleryAcceptsOtherModelAndUpscaledPngSizesWithoutWeakeningHaremCanvas() {
        val image = folder.newFile("result.png")
        listOf(8 to 2048, 2048 to 8, 512 to 512, 1024 to 1024, 1280 to 768, 5120 to 3072).forEach { (width, height) ->
            image.writeBytes(png(width, height))
            assertEquals(width to height, LocalImageLibrary.resultDimensions(image))
        }
        image.writeBytes(png(8192, 8192))
        assertThrows(IllegalArgumentException::class.java) { LocalImageLibrary.resultDimensions(image) }
        image.writeBytes(png(1024, 1024).apply { this[12] = 0 })
        assertThrows(IllegalArgumentException::class.java) { LocalImageLibrary.resultDimensions(image) }
        image.writeBytes(byteArrayOf(1, 2))
        assertThrows(java.io.EOFException::class.java) { LocalImageLibrary.resultDimensions(image) }
        assertThrows(IllegalArgumentException::class.java) {
            AnimaGenerationRequest("cat", 0, 8, modelId = AnimaModelCatalog.harem1mp.id, width = 1024, height = 1024).validateForGeneration()
        }
    }
    @Test fun promptChipsPreserveNestedGroupsAndExplicitWeights() {
        listOf("((cat)), blue_eyes", "(red, blue:1.2), cat", "(a)(b), cat", "\\(literal\\), cat").forEach {
            val tokens = PromptTokens.parse(it)
            assertEquals(it, PromptTokens.join(tokens))
        }
        assertEquals(2, PromptTokens.parse("((cat))").single().weight)
        assertEquals("猫", PromptTokens.parse("cat") { "猫" }.single().zh)
        val tags = LocalPromptLibraryStore.parse("分类 | 中文 | 英文\n人物/眼睛 | 蓝眼睛 | blue_eyes\n人物/眼睛 | 新翻译 | blue_eyes\n背景 | 空白 | \u200Bwhite_background")
        assertEquals(2, tags.size); assertEquals("新翻译", tags.first().chinese); assertEquals("white_background", tags.last().english)
    }
}
