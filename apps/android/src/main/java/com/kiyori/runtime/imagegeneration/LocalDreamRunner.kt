package com.kiyori.runtime.imagegeneration

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.kiyori.data.imagegeneration.LocalImageFormat
import com.kiyori.data.imagegeneration.LocalImageLibrary
import com.kiyori.data.imagegeneration.LocalImageModelStore
import com.kiyori.data.imagegeneration.LocalImageRequest
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody

/** 全程同步运行在 worker 的同一线程；parent-death launcher 绑定此线程的完整生命期。 */
internal class LocalDreamRunner(private val context: Context, private val cancelled: () -> Boolean) : AutoCloseable {
    @Volatile private var process: Process? = null
    @Volatile private var call: Call? = null
    private val client = OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).retryOnConnectionFailure(false)
        .followRedirects(false).followSslRedirects(false).connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.MINUTES).writeTimeout(30, TimeUnit.SECONDS).callTimeout(55, TimeUnit.MINUTES).build()
    private var baseUrl = ""
    private var active: LocalImageModelStore.Lease? = null

    fun generate(request: LocalImageRequest, stage: (String) -> Unit = {},
        timing: (Long?, Long?) -> Unit = { _, _ -> },
        diagnostic: (com.kiyori.data.imagegeneration.LocalImageEngineDiagnostic) -> Unit = {},
        progress: (Int, Int, ByteArray?) -> Unit): ByteArray {
        request.validate()
        val memory = android.app.ActivityManager.MemoryInfo()
        context.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(memory)
        com.kiyori.data.imagegeneration.LocalImagePerformance.validateMemory(request, memory.totalMem, memory.availMem)
        stage("校验本地模型")
        val lease = LocalImageLibrary.store(context).acquire(request.modelId, cancelled)
        active = lease
        require(lease.model.format == request.format && lease.model.unsupportedReason() == null) { "ANIMA_DEVICE_UNSUPPORTED" }
        // 缺 encoder 时上游会静默忽略比例。必须在启动前拒绝，不能把方图发布为所选比例。
        lease.model.validateRequest(request)
        require(request.inputId == null || lease.model.img2img) { "ANIMA_LOCAL_IMG2IMG_UNSUPPORTED" }
        require(!request.upscale || lease.model.upscaler && (request.format.qnn || request.format.dit)) { "ANIMA_LOCAL_UPSCALER_REQUIRED" }
        stage("准备本地运行时")
        val runtime = prepareRuntime()
        if (request.animaFlexible) prepareFlexibleRuntime(runtime, lease.directory)
        checkCancelled()
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val core = File(nativeDir, "libkiyori_anima_core.so")
        val launcher = File(nativeDir, "libkiyori_mihomo_launcher.so")
        require(core.isFile && launcher.isFile && (!request.format.dit || File(nativeDir, "libdit_engine.so").isFile)) { "ANIMA_LOCAL_RUNTIME_MISSING" }
        val port = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
        baseUrl = "http://127.0.0.1:$port"
        val command = mutableListOf(launcher.absolutePath, core.absolutePath, "--type", request.format.backend,
            "--model_dir", lease.directory.absolutePath, "--port", port.toString())
        if (request.format == LocalImageFormat.SD15_QNN) {
            require(request.width to request.height in lease.model.compiledCanvases) { "ANIMA_CANVAS_INVALID" }
            if (request.width != 512 || request.height != 512) {
                val name = if (request.width == request.height && "${request.width}.patch" in lease.model.files) "${request.width}.patch"
                    else "${request.width}x${request.height}.patch"
                command += listOf("--patch", File(lease.directory, name).absolutePath)
            }
        }
        if (request.format.dit) command += listOf("--lib_dir", nativeDir.absolutePath, "--qnn_lib_dir", runtime.absolutePath)
        else if (request.format.qnn) command += listOf("--lib_dir", runtime.absolutePath)
        if (!lease.model.img2img) command += "--no_img2img"
        if (request.lowRam && request.format.fixedCanvas) command += "--lowram"
        if (request.animaSequential) command += "--anima_seq_dit"
        if (request.animaFlexible) command += "--anima_flexible"
        if (File(lease.directory, "V_PRED").isFile) command += "--use_v_pred"
        val child = ProcessBuilder(command).directory(nativeDir).redirectErrorStream(true).apply {
            environment()["LD_LIBRARY_PATH"] = "${runtime.absolutePath}:${nativeDir.absolutePath}:/system/lib64:/vendor/lib64:/vendor/lib64/egl"
            val dsp = "${runtime.absolutePath};/vendor/lib/rfsa/adsp;/vendor/dsp/cdsp;/dsp"
            environment()["ADSP_LIBRARY_PATH"] = dsp; environment()["DSP_LIBRARY_PATH"] = dsp
            environment()["KIYORI_ANIMA_GRAPH_CACHE"] = request.animaGraphCache
            environment()["KIYORI_DIT_RESIDENT"] = if (request.ditResident) "1" else "0"
        }.start()
        process = child
        stage("等待本地引擎")
        // 上游 stdout 含用户提示词。只排空管道，绝不能写入应用日志或诊断导出。
        val drain = Thread({
            try { child.inputStream.use { input -> val buffer = ByteArray(8192); while (input.read(buffer) >= 0) Unit } }
            catch (_: java.io.IOException) { /* 取消会关闭管道，用户提示词不进入日志。 */ }
        }, "local-image-output").apply { isDaemon = true; start() }
        try {
            val health = client.newBuilder().readTimeout(2, TimeUnit.SECONDS).callTimeout(3, TimeUnit.SECONDS).build()
            val deadline = android.os.SystemClock.elapsedRealtime() + 180_000
            while (true) {
                checkCancelled()
                require(child.isAlive) { "ANIMA_LOCAL_PROCESS_EXITED" }
                val ready = try { health.newCall(Request.Builder().url("$baseUrl/health").build()).execute().use {
                    if (it.isSuccessful && request.animaFlexible) {
                        val status = org.json.JSONObject(it.body?.string().orEmpty())
                        require(status.optBoolean("anima_flexible") && status.optString("profile") == "kiyori.anima.flexible.v1") { "ANIMA_LOCAL_RUNTIME_INVALID" }
                    } else if (it.isSuccessful && request.animaNativeGlobal) {
                        val status = org.json.JSONObject(it.body?.string().orEmpty())
                        require(status.optBoolean("anima_native_global") && status.optString("profile") == "kiyori.anima.native_global.v1") { "ANIMA_LOCAL_RUNTIME_INVALID" }
                    }
                    it.isSuccessful
                } }
                    catch (_: java.io.IOException) { false }
                if (ready) break
                require(android.os.SystemClock.elapsedRealtime() < deadline) { "ANIMA_LOCAL_START_TIMEOUT" }
                Thread.sleep(500)
            }
            val json = payload(request)
            if (request.animaFlexible) {
                // 两份JSON已在当前lease中逐字节校验，不能绕开模型owner读取其他分词器。
                val qwen = File(lease.directory, "tokenizer.json").readText(Charsets.UTF_8)
                val t5 = File(lease.directory, "tokenizer_t5.json").readText(Charsets.UTF_8)
                fun tokens(prompt: String, negative: Boolean): org.json.JSONObject {
                    checkCancelled()
                    val value = if (negative && prompt.isEmpty())
                        com.kiyori.platform.anima.AnimaTokens(listOf(151643), listOf(1), listOf(1f))
                    else com.kiyori.platform.anima.AnimaTokenizerBridge.encode(qwen, t5, prompt)
                    return org.json.JSONObject().put("qwen_ids", org.json.JSONArray(value.qwenIds))
                        .put("target_ids", org.json.JSONArray(value.t5Ids)).put("target_weights", org.json.JSONArray(value.t5Weights))
                }
                json.put("tokens_positive", tokens(request.prompt, false))
                if (request.cfg != 1f) json.put("tokens_negative", tokens(request.negativePrompt, true))
            }
            request.inputId?.let { id ->
                val file = LocalImageLibrary.input(context, id)
                require(file.isFile && file.length() in 24..24 * 1024 * 1024) { "ANIMA_LOCAL_INPUT_INVALID" }
                val encoded = Base64.getEncoder().encodeToString(file.readBytes())
                if (request.format.referenceEdit) json.put("reference_images", org.json.JSONArray().put(encoded)) else json.put("image", encoded)
            }
            request.maskId?.let { id ->
                val file = LocalImageLibrary.input(context, id)
                require(file.isFile && file.length() in 24..24 * 1024 * 1024) { "ANIMA_LOCAL_MASK_INVALID" }
                json.put("mask", Base64.getEncoder().encodeToString(file.readBytes()))
            }
            // 大画布一步包含多次图执行，不能套用普通模式的 55 分钟总时限/10 分钟静默时限。
            // 用户取消、客户端死亡和系统停止仍通过同一 call/子进程 owner 立即中止。
            val inferenceClient = if (request.animaNativeGlobal || request.animaFlexible) client.newBuilder()
                .readTimeout(0, TimeUnit.MILLISECONDS).callTimeout(0, TimeUnit.MILLISECONDS).build() else client
            val generation = inferenceClient.newCall(Request.Builder().url("$baseUrl/generate")
                .post(json.toString().toRequestBody("application/json".toMediaType())).build())
            call = generation
            stage("本地推理")
            generation.execute().use { response ->
                require(response.isSuccessful) { "ANIMA_LOCAL_HTTP_${response.code}" }
                val source = requireNotNull(response.body) { "ANIMA_LOCAL_STREAM_INCOMPLETE" }.charStream()
                val result = LocalDreamStream.readWithDiagnostics(source, request.outputWidth, request.outputHeight,
                    request.seed, cancelled, diagnostic, progress)
                timing(result.generationTimeMs, result.firstStepTimeMs)
                return result.png
            }
        } catch (failure: Exception) {
            if (!child.isAlive && !cancelled()) {
                diagnostic(com.kiyori.data.imagegeneration.LocalImageEngineDiagnostic.processExit(child.exitValue()))
                if (failure !is com.kiyori.data.imagegeneration.LocalImageEngineFailure)
                    throw com.kiyori.data.imagegeneration.LocalImageEngineFailure("ANIMA_LOCAL_PROCESS_EXITED")
            }
            throw failure
        } finally { call = null; if (!child.isAlive) drain.join(1000) }
    }

    companion object {
        /** 普通固定图保留区域合同；显式原生分块档直接消费目标 width/height。 */
        internal fun payload(request: LocalImageRequest) = request.json().put("denoise_strength", request.denoise.toDouble())
            .put("output_format", "png").put("preview_format", "jpeg")
            .put("show_diffusion_process", request.previewEnabled).put("show_diffusion_stride", 4)
    }

    /** 上游超分返回 JPEG；作为派生作品保存，生成的原始 PNG 必须已先发布。 */
    fun upscale(png: ByteArray): ByteArray {
        checkCancelled()
        val lease = requireNotNull(active)
        val bitmap = requireNotNull(BitmapFactory.decodeByteArray(png, 0, png.size))
        val width = bitmap.width; val height = bitmap.height
        val rgb = try {
            require(width.toLong() * height <= 1024 * 1024) { "ANIMA_LOCAL_UPSCALE_SIZE" }
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
            ByteArray(pixels.size * 3).also { bytes -> pixels.forEachIndexed { index, pixel ->
                bytes[index * 3] = (pixel shr 16).toByte(); bytes[index * 3 + 1] = (pixel shr 8).toByte(); bytes[index * 3 + 2] = pixel.toByte()
            } }
        } finally { bitmap.recycle() }
        val upscale = client.newCall(Request.Builder().url("$baseUrl/upscale").header("X-Image-Width", width.toString())
            .header("X-Image-Height", height.toString()).header("X-Upscaler-Path", File(lease.directory, "upscaler.bin").absolutePath)
            .post(rgb.toRequestBody("application/octet-stream".toMediaType())).build())
        call = upscale
        try { upscale.execute().use { response ->
            require(response.isSuccessful) { "ANIMA_LOCAL_UPSCALE_FAILED" }
            val bytes = requireNotNull(response.body).source().let { source ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                source.inputStream().use { stream -> var count: Int
                    while (stream.read(buffer).also { count = it } >= 0) {
                        check(output.size() + count <= 64 * 1024 * 1024) { "ANIMA_LOCAL_UPSCALE_FAILED" }
                        output.write(buffer, 0, count)
                    } }
                output.toByteArray()
            }
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            require(options.outWidth == width * 4 && options.outHeight == height * 4) { "ANIMA_IMAGE_BOUNDARY_INVALID" }
            val image = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
            return try { ByteArrayOutputStream().use { output -> check(image.compress(Bitmap.CompressFormat.PNG, 100, output)); output.toByteArray() } }
                finally { image.recycle() }
        } } finally { call = null }
    }

    private fun prepareRuntime(): File {
        val root = com.kiyori.platform.storage.KiyoriPaths.localImageRuntimeDir(context)
        val rows = context.assets.open("local_image/runtime/SHA256SUMS").bufferedReader().use { it.readLines() }
        rows.forEach { row ->
            checkCancelled()
            val parts = row.split(' ')
            require(parts.size == 2 && parts[0].matches(Regex("[a-f0-9]{64}")) && parts[1].matches(Regex("lib[A-Za-z0-9_.-]+\\.so"))) { "ANIMA_LOCAL_RUNTIME_INVALID" }
            val target = File(root, parts[1])
            fun digest(file: File): String = file.inputStream().use { stream -> val hash = MessageDigest.getInstance("SHA-256"); val buffer = ByteArray(256 * 1024)
                while (true) { checkCancelled(); val count = stream.read(buffer); if (count < 0) break; hash.update(buffer, 0, count) }
                hash.digest().joinToString("") { "%02x".format(it) } }
            if (!target.isFile || digest(target) != parts[0]) {
                val temporary = File(root, ".${parts[1]}.copy")
                try { context.assets.open("local_image/runtime/${parts[1]}").use { input -> temporary.outputStream().use { output -> input.copyTo(output) } }
                    require(digest(temporary) == parts[0]) { "ANIMA_LOCAL_RUNTIME_INVALID" }
                    java.nio.file.Files.move(temporary.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
                } finally { temporary.delete() }
            }
        }
        return root
    }
    private fun prepareFlexibleRuntime(root: File, model: File) {
        val assetRoot = "local_image/anima_flexible"
        val source = context.assets.open("$assetRoot/source.json").bufferedReader().use { org.json.JSONObject(it.readText()) }
        val manifest = org.json.JSONObject(File(model, "anima-flexible.json").readText(Charsets.UTF_8))
        val kernelHash = source.getString("dsp_sha256")
        require(source.getInt("schema") == 1 && source.getString("profile") == "kiyori.anima.flexible.v1" &&
            source.getString("attention_abi") == manifest.getJSONObject("attention").getString("abi") &&
            kernelHash == manifest.getJSONObject("attention").getString("dsp_sha256") && kernelHash.matches(Regex("[a-f0-9]{64}")) &&
            android.os.Build.VERSION.SDK_INT >= source.getInt("android_api")) { "ANIMA_LOCAL_RUNTIME_INVALID" }
        fun digest(file: File): String = file.inputStream().use { input ->
            val hash = MessageDigest.getInstance("SHA-256"); val buffer = ByteArray(64 * 1024)
            while (true) { checkCancelled(); val count = input.read(buffer); if (count < 0) break; hash.update(buffer, 0, count) }
            hash.digest().joinToString("") { "%02x".format(it) }
        }
        val client = File(context.applicationInfo.nativeLibraryDir, "libkiyori_attention_client.so")
        require(client.isFile && digest(client) == source.getString("client_sha256")) { "ANIMA_LOCAL_RUNTIME_INVALID" }
        val coreSource = context.assets.open("local_image/anima_native/source.json").bufferedReader().use { org.json.JSONObject(it.readText()) }
        val core = File(context.applicationInfo.nativeLibraryDir, "libkiyori_anima_core.so")
        require(core.isFile && digest(core) == coreSource.getString("binarySha256")) { "ANIMA_LOCAL_RUNTIME_INVALID" }
        val target = File(root, "libkiyori_hmx_skel.so")
        require(!java.nio.file.Files.isSymbolicLink(target.toPath())) { "ANIMA_LOCAL_RUNTIME_INVALID" }
        if (target.isFile && target.length() == source.getLong("dsp_bytes") && digest(target) == kernelHash) return
        val pending = File.createTempFile(".anima-flexible-", ".copy", root)
        try {
            context.assets.open("$assetRoot/libkiyori_hmx_skel.so.gzip").use { packed ->
                java.util.zip.GZIPInputStream(packed).use { input -> pending.outputStream().use { output ->
                    val buffer = ByteArray(16 * 1024); var total = 0L
                    while (true) { checkCancelled(); val count = input.read(buffer); if (count < 0) break
                        total += count; require(total <= source.getLong("dsp_bytes")) { "ANIMA_LOCAL_RUNTIME_INVALID" }; output.write(buffer, 0, count) }
                } }
            }
            require(pending.length() == source.getLong("dsp_bytes") && digest(pending) == kernelHash) { "ANIMA_LOCAL_RUNTIME_INVALID" }
            java.nio.file.Files.move(pending.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        } finally { if (pending.exists()) check(pending.delete()) { "ANIMA_LOCAL_RUNTIME_INVALID" } }
    }
    private fun checkCancelled() { if (cancelled()) throw java.util.concurrent.CancellationException("ANIMA_OPERATION_CANCELLED") }
    fun cancel() { call?.cancel(); process?.destroy() }
    override fun close() {
        try {
            cancel()
            process?.let { if (!it.waitFor(3, TimeUnit.SECONDS)) { it.destroyForcibly(); check(it.waitFor(3, TimeUnit.SECONDS)) { "ANIMA_LOCAL_PROCESS_STOP_FAILED" } } }
        } finally {
            // 确认进程退出后再释放模型占用，避免 native 访问已删除的文件。
            if (process?.isAlive != true) { process = null; active?.close(); active = null }
            client.dispatcher.executorService.shutdown(); client.connectionPool.evictAll()
        }
    }
}
