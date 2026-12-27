package com.dragonbones

import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.util.AttributeSet
import android.view.GestureDetector
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.RememberObserver
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** XML、Compose 与重建的 GL 线程共用一次登记。关闭中仍占用名额，销毁失败不能交接。 */
internal class DragonBonesOwnership {
    class Occupied : IllegalStateException("Only one DragonBonesView instance can be active at a time.")

    private var owner: Any? = null
    private var closing = false
    private var destroying = false
    private val releases = MutableStateFlow(Any())

    @Synchronized fun occupied() = owner != null
    @Synchronized fun competing() = owner != null && !closing

    suspend fun awaitAvailable() {
        // 首次订阅也检查当前状态，避免漏掉构造失败到启动 effect 之间的交接。
        releases.first { !occupied() }
    }

    @Synchronized fun register(): Any {
        if (owner != null) throw Occupied()
        return Any().also { owner = it }
    }

    @Synchronized fun accepts(token: Any) = owner === token && !closing

    @Synchronized fun beginClose(token: Any): Boolean {
        if (!accepts(token)) return false
        closing = true
        return true
    }

    fun finishClose(token: Any, release: Runnable): Boolean {
        synchronized(this) {
            if (owner !== token || !closing || destroying) return false
            destroying = true
        }
        // 不在登记锁内执行 JNI，避免查询或重入等待 GL。
        release.run()
        synchronized(this) {
            owner = null
            closing = false
            destroying = false
        }
        releases.value = Any()
        return true
    }
}

/** 只在 GL 线程操作。EGL 重建可恢复持续动作，不能重放一次性命令。 */
internal class DragonBonesLoops {
    private val layers = mutableMapOf<Int, FadeInAnimationCommand>()

    fun played(command: FadeInAnimationCommand) {
        if (command.loop == 0) layers[command.layer] = command else layers.remove(command.layer)
    }

    fun stopped(name: String) {
        layers.values.removeAll { it.name == name }
    }

    fun snapshot() = layers.values.toList()
}

class DragonBonesView
@JvmOverloads
constructor(context: Context, attrs: AttributeSet? = null, zOrderOnTop: Boolean = true) :
        GLSurfaceView(context, attrs), RememberObserver {

    companion object {
        internal val ownership = DragonBonesOwnership()
        fun isInstanceActive() = ownership.occupied()
    }

    private class ModelData(val skeleton: ByteArray, val atlas: ByteArray, val texture: ByteArray)
    private class Request(val onError: () -> Unit) {
        val loops = DragonBonesLoops()
        @Volatile var data: ModelData? = null
        @Volatile var loaded = false
        @Volatile var names = emptyList<String>()
        var onComplete: (() -> Unit)? = null
        var failureReported = false
    }

    private val main = Handler(Looper.getMainLooper())
    private val owner: Any
    @Volatile private var request = Request {}
    private var detached = false
    private var initialized = false
    private var surfaceReady = false
    @Volatile private var surfaceFailed = false
    @Volatile private var worldScale = 0.5f
    @Volatile private var translation = 0f to 0f
    var onSlotTapListener: ((String) -> Unit)? = null
    @Volatile var onRenderStart: (() -> Unit)? = null
    @Volatile var onRenderFrame: (() -> Unit)? = null
    @Volatile var onRenderEnd: (() -> Unit)? = null

    init {
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        setEGLContextClientVersion(2)
        setBackgroundColor(0x00000000)
        setZOrderOnTop(zOrderOnTop)
        val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                // MotionEvent 在返回后可能被回收，点击与回调都属于此时的模型。
                val x = e.x
                val y = e.y
                val listener = onSlotTapListener ?: return true
                queueForModel { model ->
                    val name = JniBridge.containsPoint(x, y) ?: return@queueForModel
                    main.post {
                        if (isCurrent(model) && onSlotTapListener === listener) listener(name)
                    }
                }
                return true
            }
        })
        setOnTouchListener { _, event ->
            val handled = gestures.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP && handled) performClick()
            handled
        }

        owner = ownership.register()
        try {
            setRenderer(DragonBonesRenderer())
        } catch (error: Throwable) {
            ownership.beginClose(owner)
            ownership.finishClose(owner) {}
            throw error
        }
    }

    private fun isCurrent(model: Request) = ownership.accepts(owner) && model === request

    private fun queueForModel(block: (Request) -> Unit) {
        val model = request
        if (!isCurrent(model) || !model.loaded) return
        queueEvent { if (isCurrent(model) && model.loaded && surfaceReady) block(model) }
    }

    private fun failed(model: Request) {
        model.loaded = false
        model.names = emptyList()
        main.post {
            if (isCurrent(model) && !model.loaded && !model.failureReported) {
                model.failureReported = true
                model.onComplete = null
                model.onError()
            }
        }
    }

    private fun transform() {
        JniBridge.setWorldScale(worldScale)
        val (x, y) = translation
        JniBridge.setWorldTranslation(x, y)
    }

    private inner class DragonBonesRenderer : Renderer {
        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            if (!ownership.accepts(owner)) return
            surfaceReady = false
            val model = request
            try {
                if (!initialized) {
                    JniBridge.init()
                    initialized = true
                }
                JniBridge.onSurfaceCreated()
                surfaceReady = true
                surfaceFailed = false
                transform()
                if (model.loaded && isCurrent(model)) {
                    for (loop in model.loops.snapshot()) {
                        JniBridge.fadeInAnimation(loop.name, loop.layer, loop.loop, loop.fadeInTime)
                    }
                }
            } catch (_: IllegalStateException) {
                surfaceFailed = true
                failed(model)
                return
            }
            if (ownership.accepts(owner)) onRenderStart?.invoke()
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            if (ownership.accepts(owner) && surfaceReady) JniBridge.onSurfaceChanged(width, height)
        }

        override fun onDrawFrame(gl: GL10?) {
            val model = request
            if (!isCurrent(model) || !surfaceReady) return
            // queueEvent 可在 EGL 创建之前执行，只有本回调保证纹理上传时已有上下文。
            model.data?.let { data ->
                model.data = null
                try {
                    JniBridge.loadDragonBones(data.skeleton, data.atlas, data.texture)
                    if (!isCurrent(model)) return
                    transform()
                    model.names = JniBridge.getAnimationNames()?.toList().orEmpty()
                    model.loaded = true
                    main.post {
                        if (isCurrent(model) && model.loaded) {
                            val complete = model.onComplete
                            model.onComplete = null
                            complete?.invoke()
                        }
                    }
                } catch (_: IllegalStateException) {
                    failed(model)
                }
            }
            if (!model.loaded || !isCurrent(model)) {
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                return
            }
            JniBridge.onDrawFrame()
            if (isCurrent(model)) onRenderFrame?.invoke()
        }
    }

    private fun readBytes(path: String): ByteArray =
        if (path.startsWith("/")) File(path).readBytes() else context.assets.open(path).use { it.readBytes() }

    private fun readModel(model: DragonBonesModel) =
        ModelData(readBytes(model.skeletonPath), readBytes(model.textureJsonPath), readBytes(model.textureImagePath))

    internal fun resetModel(onError: () -> Unit = {}) {
        request = Request(onError)
    }

    fun loadModel(model: DragonBonesModel, onComplete: (() -> Unit)? = null) {
        val current = Request(request.onError)
        request = current
        current.onComplete = onComplete
        current.data = readModel(model)
    }

    internal suspend fun loadBoundModel(model: DragonBonesModel, onComplete: () -> Unit) {
        val current = request
        if (surfaceFailed) {
            failed(current)
            return
        }
        val data = try {
            withContext(Dispatchers.IO) { readModel(model) }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed(current)
            return
        }
        if (isCurrent(current)) {
            current.onComplete = onComplete
            current.data = data
        }
    }

    override fun onPause() {
        // 父类会等待 GL 线程确认。切勿把它排回 GL 队列。
        if (ownership.accepts(owner)) queueEvent { if (ownership.accepts(owner) && initialized) JniBridge.onPause() }
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (ownership.accepts(owner)) queueEvent { if (ownership.accepts(owner) && initialized) JniBridge.onResume() }
    }

    override fun onAttachedToWindow() {
        detached = false
        super.onAttachedToWindow()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        detached = true
        // 父类已停掉旧 GL 线程。临时脱离且未请求销毁时仍保留登记供重新挂载。
        finishDestroy()
    }

    override fun onRemembered() = Unit
    override fun onForgotten() = destroy()
    override fun onAbandoned() = destroy()

    fun destroy() {
        if (!ownership.beginClose(owner)) return
        resetModel()
        onSlotTapListener = null
        if (detached) finishDestroy() else queueEvent { finishDestroy() }
    }

    private fun finishDestroy() {
        val released = ownership.finishClose(owner) {
            if (initialized) JniBridge.onDestroy()
        }
        if (released) onRenderEnd?.invoke()
    }

    internal fun animationDuration(name: String): Float {
        val model = request
        if (!isCurrent(model) || !model.loaded || name !in model.names) return 0f
        val seconds = JniBridge.getAnimationDuration(name)
        return if (isCurrent(model) && model.loaded) seconds else 0f
    }

    internal fun animationNames(): List<String> {
        val model = request
        return if (isCurrent(model) && model.loaded) model.names else emptyList()
    }

    fun getAnimationNames(callback: (List<String>) -> Unit) {
        val model = request
        main.post { callback(if (isCurrent(model)) animationNames() else emptyList()) }
    }

    fun fadeInAnimation(name: String, layer: Int, loop: Int, fadeInTime: Float) {
        queueForModel { model ->
            JniBridge.fadeInAnimation(name, layer, loop, fadeInTime)
            if (name in model.names) model.loops.played(FadeInAnimationCommand(name, layer, loop, fadeInTime))
        }
    }

    fun stopAnimation(name: String) {
        queueForModel { model ->
            JniBridge.stopAnimation(name)
            model.loops.stopped(name)
        }
    }

    fun setWorldScale(scale: Float) {
        worldScale = scale
        queueForModel { JniBridge.setWorldScale(scale) }
    }

    fun setWorldTranslation(x: Float, y: Float) {
        translation = x to y
        queueForModel { JniBridge.setWorldTranslation(x, y) }
    }

    fun overrideBonePosition(boneName: String, x: Float, y: Float) {
        queueForModel { JniBridge.overrideBonePosition(boneName, x, y) }
    }

    fun resetBone(boneName: String) {
        queueForModel { JniBridge.resetBone(boneName) }
    }
}

/**
 * DragonBones 模型信息数据类
 * @param skeletonPath DragonBones骨骼数据（.json文件）的路径，可以是assets相对路径或设备绝对路径。
 * @param textureJsonPath 纹理图集数据（.json文件）的路径。
 * @param textureImagePath 纹理图集图片（.png文件）的路径。
 */
data class DragonBonesModel(
        val skeletonPath: String,
        val textureJsonPath: String,
        val textureImagePath: String
)

@Composable
fun DragonBonesViewCompose(
        modifier: Modifier = Modifier,
        model: DragonBonesModel?,
        controller: DragonBonesController,
        zOrderOnTop: Boolean = true,
        onError: (String) -> Unit = {},
        onRenderStart: () -> Unit = {},
        onRenderFrame: () -> Unit = {},
        onRenderEnd: () -> Unit = {}
) {
    val context = LocalContext.current
    val currentError by rememberUpdatedState(onError)
    val currentStart by rememberUpdatedState(onRenderStart)
    val currentFrame by rememberUpdatedState(onRenderFrame)
    val currentEnd by rememberUpdatedState(onRenderEnd)
    // 视图持有唯一实例，控制器和模型只借用它。创建被放弃时 RememberObserver 也会退登记。
    var attempt by remember { mutableStateOf(Any()) }
    val view = remember(attempt) {
        try {
            DragonBonesView(context, zOrderOnTop = zOrderOnTop).apply {
                this.onRenderStart = { currentStart() }
                this.onRenderFrame = { currentFrame() }
                this.onRenderEnd = { currentEnd() }
            }
        } catch (_: DragonBonesOwnership.Occupied) {
            null
        }
    }
    if (view == null) {
        LaunchedEffect(attempt) {
            val registry = DragonBonesView.ownership
            if (registry.competing()) currentError("Only one DragonBonesView instance can be active at a time.")
            registry.awaitAvailable()
            attempt = Any()
        }
        return
    }

    DisposableEffect(view, controller, model) {
        val detach = controller.bind(view)
        view.resetModel {
            controller.setAnimationNames(emptyList())
            currentError("Failed to load DragonBones model")
        }
        onDispose {
            view.resetModel()
            detach()
        }
    }

    LaunchedEffect(view, controller, model) {
        if (model != null) {
            view.loadBoundModel(model) { controller.setAnimationNames(view.animationNames()) }
        }
    }

    LaunchedEffect(view, controller, model) {
        while (true) {
            if (controller.animationNames.isNotEmpty()) {
                when (val command = controller.consumeNextAnimationCommand()) {
                    is FadeInAnimationCommand -> view.fadeInAnimation(
                        command.name, command.layer, command.loop, command.fadeInTime
                    )
                    is StopAnimationCommand -> view.stopAnimation(command.name)
                    null -> Unit
                }
            }
            kotlinx.coroutines.delay(16)
        }
    }

    LaunchedEffect(view, controller, model, controller.scale) { view.setWorldScale(controller.scale) }
    LaunchedEffect(view, controller, model, controller.translationX, controller.translationY) {
        view.setWorldTranslation(controller.translationX, controller.translationY)
    }
    AndroidView(factory = { view }, modifier = modifier)
}
