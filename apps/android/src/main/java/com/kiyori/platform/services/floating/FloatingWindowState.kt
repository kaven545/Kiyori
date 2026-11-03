package com.kiyori.platform.services.floating

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kiyori.feature.floating.FloatingMode
import androidx.compose.runtime.mutableFloatStateOf

class FloatingWindowState(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("floating_chat_prefs", Context.MODE_PRIVATE)
    private val screenWidthDp: Dp
    private val screenHeightDp: Dp

    // Window position
    var x: Int = 200
    var y: Int = 200

    // Window size
    val windowWidth = mutableStateOf(300.dp)
    val windowHeight = mutableStateOf(400.dp)
    val windowScale = mutableFloatStateOf(0.8f)
    var lastWindowScale: Float = 0.8f

    // Mode state
    val currentMode = mutableStateOf(FloatingMode.WINDOW)
    var previousMode: FloatingMode = FloatingMode.WINDOW
    val ballSize = mutableStateOf(60.dp)
    val isAtEdge = mutableStateOf(false)

    // DragonBones pet mode lock state
    var isPetModeLocked = mutableStateOf(false)

    // Transition state
    var lastWindowPositionX: Int = 0
    var lastWindowPositionY: Int = 0
    var lastBallPositionX: Int = 0
    var lastBallPositionY: Int = 0
    var isTransitioning = false
    val transitionDebounceTime = 500L // 防抖时间
    
    // Ball explosion animation state
    val ballExploding = mutableStateOf(false)

    // Whether system-level cross-window blur is actually active for fullscreen
    val fullscreenSystemBlurActive = mutableStateOf(false)

    init {
        val displayMetrics = context.resources.displayMetrics
        screenWidthDp = (displayMetrics.widthPixels / displayMetrics.density).dp
        screenHeightDp = (displayMetrics.heightPixels / displayMetrics.density).dp
        restoreState()
    }

    fun saveState() {
        // 在构建 Editor 前校验全部值，禁止把半份或非有限几何状态写入下一次启动。
        val width = FloatingWindowBounds.dimension(windowWidth.value.value, screenWidthDp.value, 200f)
        val height = FloatingWindowBounds.dimension(windowHeight.value.value, screenHeightDp.value, 250f)
        val scale = FloatingWindowBounds.scale(windowScale.floatValue)
        val lastScale = FloatingWindowBounds.scale(lastWindowScale)
        prefs.edit().apply {
            putInt("window_x", x)
            putInt("window_y", y)
            putFloat(
                "window_width",
                width
            )
            putFloat(
                "window_height",
                height
            )
            putString("current_mode", currentMode.value.name)
            putString("previous_mode", previousMode.name)
            putFloat("window_scale", scale)
            putFloat("last_window_scale", lastScale)
            apply()
        }
    }

    fun restoreState() {
        val defaultX = 200
        val defaultY = 200
        x = prefs.getInt("window_x", defaultX)
        y = prefs.getInt("window_y", defaultY)

        val defaultWidth = (screenWidthDp.value * 0.8f).coerceAtLeast(200f)
        val defaultHeight = (screenHeightDp.value * 0.5f).coerceAtLeast(250f)
        val storedWidth = prefs.getFloat("window_width", defaultWidth)
        val storedHeight = prefs.getFloat("window_height", defaultHeight)
        windowWidth.value = FloatingWindowBounds.dimension(storedWidth, screenWidthDp.value, 200f).dp
        windowHeight.value = FloatingWindowBounds.dimension(storedHeight, screenHeightDp.value, 250f).dp

        val modeName = prefs.getString("current_mode", FloatingMode.WINDOW.name)
        currentMode.value = try {
            FloatingMode.valueOf(modeName ?: FloatingMode.WINDOW.name)
        } catch (_: Exception) {
            FloatingMode.WINDOW
        }

        val prevModeName = prefs.getString("previous_mode", FloatingMode.WINDOW.name)
        previousMode = try {
            FloatingMode.valueOf(prevModeName ?: FloatingMode.WINDOW.name)
        } catch (_: Exception) {
            FloatingMode.WINDOW
        }

        val storedScale = prefs.getFloat("window_scale", 0.8f)
        val storedLastScale = prefs.getFloat("last_window_scale", 0.8f)
        windowScale.floatValue = FloatingWindowBounds.scale(storedScale)
        lastWindowScale = FloatingWindowBounds.scale(storedLastScale)
    }
}
