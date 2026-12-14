package com.kiyori.feature.chat.webview.workspace.editor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.graphics.PointF
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.graphics.Typeface
import android.os.Build
import android.util.AttributeSet
import android.util.TypedValue
import android.view.ActionMode
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.TextureView
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.OverScroller
import androidx.compose.ui.graphics.toArgb
import com.kiyori.feature.chat.webview.workspace.editor.completion.CompletionItem
import com.kiyori.feature.chat.webview.workspace.editor.completion.CompletionProvider
import com.kiyori.feature.chat.webview.workspace.editor.completion.CompletionProviderFactory
import com.kiyori.feature.chat.webview.workspace.editor.language.LanguageSupport
import com.kiyori.feature.chat.webview.workspace.editor.theme.EditorTheme
import com.kiyori.feature.chat.webview.workspace.editor.theme.getThemeForLanguage
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

interface EditorCompletionCallback {
    fun showCompletions(items: List<CompletionItem>, prefix: String)
    fun hideCompletions()
    fun isCompletionVisible(): Boolean
}

class CanvasCodeEditorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : TextureView(context, attrs, defStyleAttr), TextureView.SurfaceTextureListener {

    companion object {
        private const val MIN_SCALE = 0.5f
        private const val MAX_SCALE = 3.0f
        private const val DEFAULT_TEXT_SIZE_SP = 14f
        private const val TAB_SPACES = 4
        private const val MENU_COPY = 1
        private const val MENU_CUT = 2
        private const val MENU_PASTE = 3
        private const val MENU_SELECT_ALL = 4
    }

    private enum class DragHandle {
        NONE,
        START,
        END
    }

    private data class HandleCenters(
        val start: PointF,
        val end: PointF
    )

    private val density = resources.displayMetrics.density
    private val renderLock = ReentrantLock()
    private val renderRequested = renderLock.newCondition()
    private val scroller = OverScroller(context)
    private val viewConfig = ViewConfiguration.get(context)
    private val clipboardManager: ClipboardManager? =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    private val inputMethodManager: InputMethodManager? =
        context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager

    private val backgroundPaint = Paint().apply { style = Paint.Style.FILL }
    private val gutterPaint = Paint().apply { style = Paint.Style.FILL }
    private val gutterBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private val indentGuidePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private val lineNumberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isSubpixelText = true
        textAlign = Paint.Align.RIGHT
    }
    private val activeLineNumberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isSubpixelText = true
        textAlign = Paint.Align.RIGHT
    }
    private val activeGutterLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val gutterAccentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isSubpixelText = true
        color = Color.WHITE
    }
    private val systemGlyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isSubpixelText = true
        color = Color.WHITE
        typeface = Typeface.DEFAULT
    }
    private val selectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val currentLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val composingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density * 1.5f
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val handleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density * 1.4f
    }
    private val diffAddedBgPaint = Paint().apply { style = Paint.Style.FILL }
    private val diffRemovedBgPaint = Paint().apply { style = Paint.Style.FILL }
    private val diffHunkBgPaint = Paint().apply { style = Paint.Style.FILL }
    private val diffAddedBarPaint = Paint().apply { style = Paint.Style.FILL }
    private val diffRemovedBarPaint = Paint().apply { style = Paint.Style.FILL }
    private val diffHunkBarPaint = Paint().apply { style = Paint.Style.FILL }
    private val diffSignPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        isSubpixelText = true
        textAlign = Paint.Align.CENTER
    }
    private val bracketMatchBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val bracketMatchBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
    }
    private val searchMatchBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val activeSearchMatchBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val diffOverviewPaint = Paint().apply { style = Paint.Style.FILL }

    private val horizontalPaddingPx = density * 12f
    private val verticalPaddingPx = density * 10f
    private val gutterAccentWidthPx = max(2f, density * 2f)
    private val cursorWidthPx = max(2f, density * 2f)
    private val handleRadiusPx = density * 10f
    private val touchSlop = viewConfig.scaledTouchSlop.toFloat()
    private val minFlingVelocity = viewConfig.scaledMinimumFlingVelocity.toFloat()
    private val maxFlingVelocity = viewConfig.scaledMaximumFlingVelocity.toFloat()

    private var theme: EditorTheme = getThemeForLanguage("text")
    private var metrics = EditorMetrics(textPaint, spToPx(DEFAULT_TEXT_SIZE_SP))
    private var document = EditorDocument()
    private var highlighter = EditorSyntaxHighlighter("text") { snapshot ->
        if (snapshot.version == document.version) {
            highlightSnapshot = snapshot
            requestRender()
        }
    }
    private var highlightSnapshot = HighlightSnapshot(0, IntArray(0))
    private var completionProvider: CompletionProvider = CompletionProviderFactory.getProvider("text")
    private var completionCallback: EditorCompletionCallback? = null
    private var currentLanguage = "text"
    private var currentScale = 1f
    private var showLineNumbers = true
    private var softWrap = false
    private var completionEnabled = true
    private var readOnly = false
    private var smoothMode = false
    @Volatile
    private var diffLineMetadata: List<EditorDiffLineMeta>? = null
    @Volatile
    private var searchMatches: List<EditorSearchMatch> = emptyList()
    @Volatile
    private var activeSearchMatchIndex: Int = -1
    @Volatile
    private var matchedBracketPair: Pair<Int, Int>? = null
    private val jumpBackStack = ArrayDeque<Int>()
    private val jumpForwardStack = ArrayDeque<Int>()
    private var lastRecordedJumpLine = 0
    private var suppressJumpHistory = false
    @Volatile
    private var scrollOffsetX = 0f
    @Volatile
    private var scrollOffsetY = 0f
    private var viewportBottomPaddingPx = 0f
    private var isReleased = false
    @Volatile
    private var isDirty = true
    private var renderThread: RenderThread? = null
    private var completionPrefix = ""
    private var preferredColumnCells: Int? = null
    private var editorTypeface: Typeface = Typeface.MONOSPACE

    private var actionMode: ActionMode? = null
    private var activeDragHandle = DragHandle.NONE
    private var touchDownX = 0f
    private var touchDownY = 0f
    private var hasMovedBeyondTouchSlop = false
    private var hadMultiTouch = false
    private var longPressSelectionStarted = false
    private var isScaling = false

    private var textChangedListener: ((String) -> Unit)? = null
    private var interactionStateChangedListener: ((EditorInteractionState) -> Unit)? = null
    private var viewportChangedListener: ((EditorViewportState) -> Unit)? = null
    private var resolvedKeywordColor = Color.WHITE
    private var resolvedTypeColor = Color.WHITE
    private var resolvedStringColor = Color.WHITE
    private var resolvedCommentColor = Color.WHITE
    private var resolvedNumberColor = Color.WHITE
    private var resolvedFunctionColor = Color.WHITE
    private var resolvedVariableColor = Color.WHITE
    private var resolvedTextColor = Color.WHITE
    private var cachedGutterWidth = 0f
    private var cachedGutterDigits = -1
    private var cachedGutterTextSize = -1f
    private var cachedVisualLayout: EditorVisualLayout? = null
    private var cachedVisualLayoutVersion = -1
    private var cachedVisualLayoutMaxCells = -1
    private var cachedVisualLayoutSoftWrap = false

    private val scaleGestureDetector =
        ScaleGestureDetector(
            context,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                    isScaling = true
                    if (!scroller.isFinished) {
                        scroller.forceFinished(true)
                    }
                    return true
                }

                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    applyScale(detector.scaleFactor, detector.focusX, detector.focusY)
                    return true
                }

                override fun onScaleEnd(detector: ScaleGestureDetector) {
                    isScaling = false
                    if (softWrap) {
                        // Keep the old row partition during the pinch and rebuild it once after
                        // the final text size is known; rebuilding on every scale event stalls
                        // large source documents and makes the gesture lose frames.
                        invalidateVisualLayout()
                    }
                    requestRender()
                }
            }
        )

    private val gestureDetector =
        GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onScroll(
                    e1: MotionEvent?,
                    e2: MotionEvent,
                    distanceX: Float,
                    distanceY: Float
                ): Boolean {
                    if (isScaling || activeDragHandle != DragHandle.NONE) {
                        return false
                    }
                    applyScroll(distanceX, distanceY)
                    return true
                }

                override fun onFling(
                    e1: MotionEvent?,
                    e2: MotionEvent,
                    velocityX: Float,
                    velocityY: Float
                ): Boolean {
                    if (isScaling || activeDragHandle != DragHandle.NONE) {
                        return false
                    }
                    startFling(velocityX, velocityY)
                    return true
                }

                override fun onLongPress(e: MotionEvent) {
                    if (isScaling) {
                        return
                    }
                    longPressSelectionStarted = true
                    val offset = screenToOffset(e.x, e.y)
                    document.selectWordAt(offset)
                    ensureCursorVisible()
                    notifySelectionChanged()
                    showSelectionMenu()
                    requestRender()
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (isScaling) {
                        return false
                    }
                    val offset = screenToOffset(e.x, e.y)
                    document.selectWordAt(offset)
                    ensureCursorVisible()
                    notifySelectionChanged()
                    showSelectionMenu()
                    requestRender()
                    return true
                }
            }
        )

    // OverScroller may consult Choreographer, so fling progression must stay on the UI thread.
    // The render thread only consumes the offsets published by this vsync-paced runnable.
    private val flingRunnable =
        object : Runnable {
            override fun run() {
                if (!scroller.computeScrollOffset()) {
                    return
                }
                setScrollOffsets(scroller.currX.toFloat(), scroller.currY.toFloat())
                postOnAnimation(this)
            }
        }

    init {
        // TextureView 参加宿主 View/Compose 的裁剪与合成，不在 Dialog 中打洞。
        // 独立 SurfaceView 的透明洞会在尺寸变化时露出后面的工具箱胶囊。
        isOpaque = true
        surfaceTextureListener = this
        setWillNotDraw(false)
        isFocusable = true
        isFocusableInTouchMode = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        editorTypeface = loadEditorTypeface()
        refreshPaints()
        requestHighlight()
    }

    fun release() {
        if (isReleased) {
            return
        }
        isReleased = true
        removeCallbacks(flingRunnable)
        stopRenderThread()
        actionMode?.finish()
        actionMode = null
        textChangedListener = null
        interactionStateChangedListener = null
        viewportChangedListener = null
        completionCallback = null
        highlighter.release()
    }

    fun setEditorTheme(theme: EditorTheme) {
        if (this.theme == theme) {
            return
        }
        this.theme = theme
        refreshPaints()
        clampScrollOffsets()
        ensureCursorVisible()
        requestRender()
    }

    fun setLanguage(language: String) {
        if (currentLanguage.equals(language, ignoreCase = true)) {
            return
        }
        currentLanguage = language
        completionProvider = CompletionProviderFactory.getProvider(language)
        highlighter.setLanguage(language)
        // 语言只控制高亮分类；颜色由宿主主题持有，不能覆盖浅色设置。
        requestHighlight()
        updateCompletion()
    }

    fun setReadOnly(readOnly: Boolean) {
        // Compose update 会反复投影同一个值；不能因此关闭查找框等其他控件正在使用的输入法。
        if (this.readOnly == readOnly) return
        this.readOnly = readOnly
        isFocusable = !readOnly
        isFocusableInTouchMode = !readOnly
        if (readOnly) {
            hideCompletions()
            hideSoftKeyboard()
        }
    }

    fun setShowLineNumbers(showLineNumbers: Boolean) {
        if (this.showLineNumbers == showLineNumbers) {
            return
        }
        this.showLineNumbers = showLineNumbers
        invalidateVisualLayout()
        clampScrollOffsets()
        ensureCursorVisible()
        requestRender()
    }

    fun setSoftWrap(softWrap: Boolean) {
        if (this.softWrap == softWrap) {
            return
        }
        val viewportTransition = resolveEditorWrapModeViewportTransition()
        this.softWrap = softWrap
        if (!scroller.isFinished) {
            scroller.forceFinished(true)
        }
        scrollOffsetX = viewportTransition.scrollX
        scrollOffsetY = viewportTransition.scrollY
        preferredColumnCells = null
        hideCompletions()
        invalidateVisualLayout()
        requestRender()
        notifyViewportChanged()
    }

    fun setCompletionEnabled(enabled: Boolean) {
        completionEnabled = enabled
        if (!enabled) {
            hideCompletions()
        } else {
            updateCompletion()
        }
    }

    fun setViewportBottomPadding(bottomPaddingPx: Int) {
        val resolvedPadding = bottomPaddingPx.coerceAtLeast(0).toFloat()
        if (abs(viewportBottomPaddingPx - resolvedPadding) < 0.5f) {
            return
        }
        viewportBottomPaddingPx = resolvedPadding
        ensureCursorVisible()
        requestRender()
    }

    fun setOnTextChangedListener(listener: (String) -> Unit) {
        textChangedListener = listener
    }

    fun setOnInteractionStateChangedListener(listener: ((EditorInteractionState) -> Unit)?) {
        interactionStateChangedListener = listener
        if (listener != null) {
            notifyInteractionStateChanged()
        }
    }

    fun setCompletionCallback(callback: EditorCompletionCallback?) {
        completionCallback = callback
        if (callback == null) {
            hideCompletions()
        } else {
            updateCompletion()
        }
    }

    fun setTextContent(text: String, placeCursorAtStart: Boolean = false) {
        document.setText(text, clearHistory = true)
        // 源码捕获默认从文首阅读；必须同步光标，否则 onSizeChanged 会再次滚到文末。
        if (placeCursorAtStart) document.collapseSelection(0)
        invalidateVisualLayout()
        highlightSnapshot = HighlightSnapshot(document.version, IntArray(text.length))
        completionPrefix = ""
        preferredColumnCells = null
        scrollOffsetX = 0f
        scrollOffsetY = 0f
        actionMode?.finish()
        hideCompletions()
        requestHighlight()
        notifySelectionChanged()
        inputMethodManager?.restartInput(this)
        requestRender()
        notifyViewportChanged()
    }

    fun setOnViewportChangedListener(listener: ((EditorViewportState) -> Unit)?) {
        viewportChangedListener = listener
        notifyViewportChanged()
    }

    private fun notifyViewportChanged() {
        val listener = viewportChangedListener ?: return
        val maximum = maxScrollY()
        listener(EditorViewportState(if (maximum > 0f) scrollOffsetY / maximum else 0f, maximum > 0f))
    }

    fun scrollToFraction(fraction: Float) {
        if (!fraction.isFinite()) return
        scroller.forceFinished(true)
        setScrollOffsets(scrollOffsetX, maxScrollY() * fraction.coerceIn(0f, 1f))
    }

    fun getTextContent(): String = document.textString()

    private var externalUndo: (() -> Unit)? = null
    private var externalRedo: (() -> Unit)? = null

    fun setHistoryActions(onUndo: (() -> Unit)?, onRedo: (() -> Unit)?) {
        externalUndo = onUndo
        externalRedo = onRedo
    }

    fun undo() {
        externalUndo?.let { it(); return }
        if (document.undo()) {
            onDocumentMutated()
        }
    }

    fun redo() {
        externalRedo?.let { it(); return }
        if (document.redo()) {
            onDocumentMutated()
        }
    }

    fun replaceAllText(newText: String) {
        if (readOnly) {
            return
        }
        document.replaceAllText(newText)
        onDocumentMutated()
    }

    fun replaceRange(
        start: Int,
        end: Int,
        replacement: String,
    ) {
        if (readOnly) {
            return
        }
        document.replaceRange(start, end, replacement)
        onDocumentMutated()
    }

    fun selectRange(
        start: Int,
        end: Int,
    ) {
        val safeStart = start.coerceIn(0, document.length())
        val safeEnd = end.coerceIn(0, document.length())
        document.setSelection(safeStart, safeEnd)
        preferredColumnCells = null
        actionMode?.finish()
        hideCompletions()
        ensureCursorVisible()
        notifySelectionChanged()
        inputMethodManager?.restartInput(this)
        requestRender()
    }

    fun insertSymbol(symbol: String) {
        if (readOnly) {
            return
        }
        val actual = if (symbol == "→") "    " else symbol
        document.insertTextAtCursor(actual)
        onDocumentMutated()
    }

    fun setDiffLineMetadata(metadata: List<EditorDiffLineMeta>?) {
        if (diffLineMetadata == metadata) return
        diffLineMetadata = metadata
        cachedGutterDigits = -1
        cachedGutterWidth = 0f
        invalidateVisualLayout()
        clampScrollOffsets()
        requestRender()
    }

    fun setSearchHighlights(matches: List<EditorSearchMatch>, activeIndex: Int) {
        searchMatches = matches
        activeSearchMatchIndex = activeIndex
        requestRender()
    }

    fun setSmoothMode(enabled: Boolean) {
        if (smoothMode == enabled) return
        smoothMode = enabled
        if (enabled) {
            highlightSnapshot = HighlightSnapshot(document.version, IntArray(0))
        } else {
            requestHighlight()
        }
        requestRender()
    }

    fun goToLine(line: Int, column: Int = 1) {
        val targetLineIndex = (line - 1).coerceIn(0, (document.lineCount() - 1).coerceAtLeast(0))
        val lineStart = document.getLineStart(targetLineIndex)
        val lineEnd = document.getLineEnd(targetLineIndex)
        val offset = (lineStart + (column - 1).coerceAtLeast(0)).coerceIn(lineStart, lineEnd)
        recordJumpOrigin(document.selectionEnd)
        suppressJumpHistory = true
        try {
            document.collapseSelection(offset)
            centerLogicalLineInViewport(targetLineIndex)
            notifySelectionChanged()
            requestRender()
        } finally {
            suppressJumpHistory = false
        }
    }

    fun scrollToLogicalLine(lineIndex: Int) {
        centerLogicalLineInViewport(lineIndex.coerceIn(0, (document.lineCount() - 1).coerceAtLeast(0)))
        requestRender()
    }

    private fun centerLogicalLineInViewport(lineIndex: Int) {
        val layout = visualLayout()
        val lineStart = document.getLineStart(lineIndex)
        val rowIndex = layout.rowIndexForOffset(lineStart)
        val targetY = (verticalPaddingPx + rowIndex * metrics.lineHeight - height * 0.35f)
            .coerceIn(0f, maxScrollY())
        scroller.forceFinished(true)
        setScrollOffsets(scrollOffsetX, targetY)
    }

    private fun recordJumpOrigin(originOffset: Int) {
        if (suppressJumpHistory) return
        val originLine = document.getLineForOffset(originOffset)
        if (jumpBackStack.lastOrNull()?.let { document.getLineForOffset(it) } != originLine) {
            jumpBackStack.addLast(originOffset.coerceIn(0, document.length()))
            while (jumpBackStack.size > 40) jumpBackStack.removeFirst()
            jumpForwardStack.clear()
        }
    }

    fun jumpBack(): Boolean {
        if (jumpBackStack.isEmpty()) return false
        val target = jumpBackStack.removeLast().coerceIn(0, document.length())
        jumpForwardStack.addLast(document.selectionEnd.coerceIn(0, document.length()))
        suppressJumpHistory = true
        try {
            document.collapseSelection(target)
            centerLogicalLineInViewport(document.getLineForOffset(target))
            notifySelectionChanged()
            requestRender()
        } finally {
            suppressJumpHistory = false
        }
        return true
    }

    fun jumpForward(): Boolean {
        if (jumpForwardStack.isEmpty()) return false
        val target = jumpForwardStack.removeLast().coerceIn(0, document.length())
        jumpBackStack.addLast(document.selectionEnd.coerceIn(0, document.length()))
        suppressJumpHistory = true
        try {
            document.collapseSelection(target)
            centerLogicalLineInViewport(document.getLineForOffset(target))
            notifySelectionChanged()
            requestRender()
        } finally {
            suppressJumpHistory = false
        }
        return true
    }

    fun setZoomScale(scale: Float) {
        val clamped = scale.coerceIn(MIN_SCALE, MAX_SCALE)
        if (abs(clamped - currentScale) < 0.005f) return
        currentScale = clamped
        refreshPaints(invalidateLayout = true)
        clampScrollOffsets()
        notifyInteractionStateChanged()
        requestRender()
    }

    fun getCurrentScale(): Float = currentScale

    fun getLineCount(): Int = document.lineCount()

    fun copyCurrentLineToClipboard(): Boolean {
        val lineText = EditorCodeOperations.copyCurrentLine(
            document.textString(),
            document.selectionStart,
            document.selectionEnd,
        )
        clipboardManager?.setPrimaryClip(ClipData.newPlainText("code-line", lineText))
        return true
    }

    fun cutCurrentLineToClipboard(): Boolean {
        if (readOnly) return false
        val result = EditorCodeOperations.cutCurrentLine(
            document.textString(),
            document.selectionStart,
            document.selectionEnd,
        )
        result.extractedText?.let {
            clipboardManager?.setPrimaryClip(ClipData.newPlainText("code-line", it))
        }
        applyTextTransform(result)
        return true
    }

    fun deleteCurrentLine(): Boolean {
        if (readOnly) return false
        val result = EditorCodeOperations.deleteCurrentLine(
            document.textString(),
            document.selectionStart,
            document.selectionEnd,
        )
        applyTextTransform(result)
        return true
    }

    fun clearCurrentLine(): Boolean {
        if (readOnly) return false
        val result = EditorCodeOperations.clearCurrentLine(
            document.textString(),
            document.selectionStart,
            document.selectionEnd,
        )
        applyTextTransform(result)
        return true
    }

    fun replaceCurrentLineWithClipboard(): Boolean {
        if (readOnly) return false
        val clip = clipboardManager?.primaryClip
        val replacement = if (clip != null && clip.itemCount > 0) {
            clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
        } else {
            return false
        }
        val result = EditorCodeOperations.replaceCurrentLine(
            document.textString(),
            document.selectionStart,
            document.selectionEnd,
            replacement,
        )
        applyTextTransform(result)
        return true
    }

    fun duplicateCurrentLine(): Boolean {
        if (readOnly) return false
        val result = EditorCodeOperations.duplicateCurrentLine(
            document.textString(),
            document.selectionStart,
            document.selectionEnd,
        )
        applyTextTransform(result)
        return true
    }

    fun moveCurrentLine(up: Boolean): Boolean {
        if (readOnly) return false
        val result = EditorCodeOperations.moveLine(
            document.textString(),
            document.selectionStart,
            document.selectionEnd,
            up = up,
        )
        applyTextTransform(result)
        return true
    }

    fun transformSelectionOrLineCase(uppercase: Boolean): Boolean {
        if (readOnly) return false
        val result = EditorCodeOperations.transformCase(
            document.textString(),
            document.selectionStart,
            document.selectionEnd,
            uppercase = uppercase,
        )
        applyTextTransform(result)
        return true
    }

    fun adjustIndent(increase: Boolean, indentSpaces: Int = TAB_SPACES): Boolean {
        if (readOnly) return false
        val unit = " ".repeat(indentSpaces.coerceIn(2, 8))
        val result = EditorCodeOperations.adjustIndent(
            document.textString(),
            document.selectionStart,
            document.selectionEnd,
            increase = increase,
            indentUnit = unit,
        )
        applyTextTransform(result)
        return true
    }

    fun toggleLineComment(): Boolean {
        if (readOnly) return false
        val result = EditorCodeOperations.toggleLineComment(
            document.textString(),
            document.selectionStart,
            document.selectionEnd,
            language = currentLanguage,
        )
        applyTextTransform(result)
        return true
    }

    fun formatDocument(): Boolean {
        if (readOnly) return false
        val current = document.textString()
        val formatted = EditorCodeOperations.formatCode(current, currentLanguage)
        if (formatted == current) return false
        document.replaceAllText(formatted)
        onDocumentMutated()
        return true
    }

    fun minifyDocument(): Boolean {
        if (readOnly) return false
        val current = document.textString()
        val minified = EditorCodeOperations.minifyCode(current, currentLanguage)
        if (minified == current) return false
        document.replaceAllText(minified)
        onDocumentMutated()
        return true
    }

    private fun applyTextTransform(result: EditorTextTransformResult) {
        if (result.text == document.textString()) {
            document.setSelection(result.selectionStart, result.selectionEnd)
            notifySelectionChanged()
            requestRender()
            return
        }
        document.replaceAllText(result.text)
        document.setSelection(
            result.selectionStart.coerceIn(0, document.length()),
            result.selectionEnd.coerceIn(0, document.length()),
        )
        onDocumentMutated()
    }

    fun applyCompletion(item: CompletionItem) {
        if (readOnly) {
            return
        }
        document.applyCompletion(completionPrefix.length, item.insertText)
        completionPrefix = ""
        hideCompletions()
        onDocumentMutated()
    }

    fun getCursorScreenPosition(): Point = offsetToPoint(document.selectionEnd)

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        startRenderThread()
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        clampScrollOffsets()
        requestRender()
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        removeCallbacks(flingRunnable)
        scroller.forceFinished(true)
        stopRenderThread()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!isReleased && isAvailable) {
            startRenderThread()
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(flingRunnable)
        scroller.forceFinished(true)
        stopRenderThread()
        actionMode?.finish()
        actionMode = null
        hideCompletions()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        clampScrollOffsets()
        ensureCursorVisible()
        requestRender()
    }

    override fun onCheckIsTextEditor(): Boolean = !readOnly

    override fun onCreateInputConnection(outAttrs: EditorInfo?): InputConnection {
        outAttrs?.apply {
            inputType = EditorInfo.TYPE_CLASS_TEXT or EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
            initialSelStart = document.selectionStart
            initialSelEnd = document.selectionEnd
        }
        return EditorInputConnection()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        parent?.requestDisallowInterceptTouchEvent(true)

        scaleGestureDetector.onTouchEvent(event)
        if (!isScaling) {
            gestureDetector.onTouchEvent(event)
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDownX = event.x
                touchDownY = event.y
                hasMovedBeyondTouchSlop = false
                hadMultiTouch = false
                longPressSelectionStarted = false
                if (!hasFocus() && !readOnly) {
                    requestFocus()
                }
                activeDragHandle = detectHandleHit(event.x, event.y)
                if (activeDragHandle != DragHandle.NONE && !scroller.isFinished) {
                    scroller.forceFinished(true)
                }
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                hadMultiTouch = true
                hasMovedBeyondTouchSlop = true
            }

            MotionEvent.ACTION_MOVE -> {
                if (!hasMovedBeyondTouchSlop) {
                    val dx = abs(event.x - touchDownX)
                    val dy = abs(event.y - touchDownY)
                    if (dx > touchSlop || dy > touchSlop) {
                        hasMovedBeyondTouchSlop = true
                    }
                }
                if (activeDragHandle != DragHandle.NONE) {
                    updateSelectionFromHandle(activeDragHandle, event.x, event.y)
                    notifySelectionChanged()
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        actionMode?.invalidateContentRect()
                    } else {
                        actionMode?.invalidate()
                    }
                    requestRender()
                    return true
                }
            }

            MotionEvent.ACTION_UP -> {
                if (activeDragHandle != DragHandle.NONE) {
                    activeDragHandle = DragHandle.NONE
                    showSelectionMenu()
                    notifySelectionChanged()
                    requestRender()
                    parent?.requestDisallowInterceptTouchEvent(false)
                    return true
                }

                val isTap = !hasMovedBeyondTouchSlop && !hadMultiTouch && !isScaling
                if (isTap && !longPressSelectionStarted) {
                    performClick()
                    if (document.hasSelection()) {
                        actionMode?.finish()
                    }
                    val offset = screenToOffset(event.x, event.y)
                    document.collapseSelection(offset)
                    preferredColumnCells = null
                    ensureCursorVisible()
                    notifySelectionChanged()
                    hideCompletions()
                    if (!readOnly) {
                        showSoftKeyboard()
                    }
                    requestRender()
                } else if (document.hasSelection()) {
                    showSelectionMenu()
                }
                activeDragHandle = DragHandle.NONE
                hasMovedBeyondTouchSlop = false
                hadMultiTouch = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }

            MotionEvent.ACTION_CANCEL -> {
                activeDragHandle = DragHandle.NONE
                hasMovedBeyondTouchSlop = false
                hadMultiTouch = false
                parent?.requestDisallowInterceptTouchEvent(false)
            }
        }

        return true
    }

    override fun performClick(): Boolean {
        return super.performClick()
    }

    private fun handleKeyEvent(event: KeyEvent): Boolean {
        val ctrlPressed = event.isCtrlPressed
        when (event.keyCode) {
            KeyEvent.KEYCODE_DEL -> {
                if (readOnly) {
                    return true
                }
                document.deleteBackward()
                onDocumentMutated()
                return true
            }

            KeyEvent.KEYCODE_FORWARD_DEL -> {
                if (readOnly) {
                    return true
                }
                document.deleteForward()
                onDocumentMutated()
                return true
            }

            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (readOnly) {
                    return true
                }
                document.insertNewlineWithIndent()
                onDocumentMutated()
                return true
            }

            KeyEvent.KEYCODE_TAB -> {
                if (readOnly) {
                    return true
                }
                document.replaceSelection(" ".repeat(TAB_SPACES), recordHistory = true)
                onDocumentMutated()
                return true
            }

            KeyEvent.KEYCODE_DPAD_LEFT -> {
                moveCursorHorizontal(-1, event.isShiftPressed)
                return true
            }

            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                moveCursorHorizontal(1, event.isShiftPressed)
                return true
            }

            KeyEvent.KEYCODE_DPAD_UP -> {
                moveCursorVertical(-1, event.isShiftPressed)
                return true
            }

            KeyEvent.KEYCODE_DPAD_DOWN -> {
                moveCursorVertical(1, event.isShiftPressed)
                return true
            }

            KeyEvent.KEYCODE_MOVE_HOME -> {
                val line = document.getLineForOffset(document.selectionEnd)
                val target = document.getLineStart(line)
                if (event.isShiftPressed) {
                    document.setSelection(document.selectionStart, target)
                } else {
                    document.collapseSelection(target)
                }
                preferredColumnCells = 0
                ensureCursorVisible()
                notifySelectionChanged()
                updateCompletion()
                requestRender()
                return true
            }

            KeyEvent.KEYCODE_MOVE_END -> {
                val line = document.getLineForOffset(document.selectionEnd)
                val target = document.getLineEnd(line)
                if (event.isShiftPressed) {
                    document.setSelection(document.selectionStart, target)
                } else {
                    document.collapseSelection(target)
                }
                preferredColumnCells = document.getCellColumnForOffset(target)
                ensureCursorVisible()
                notifySelectionChanged()
                updateCompletion()
                requestRender()
                return true
            }
        }

        if (ctrlPressed) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_A -> {
                    document.selectAll()
                    showSelectionMenu()
                    notifySelectionChanged()
                    requestRender()
                    return true
                }

                KeyEvent.KEYCODE_C -> {
                    copySelectionToClipboard()
                    return true
                }

                KeyEvent.KEYCODE_X -> {
                    cutSelectionToClipboard()
                    return true
                }

                KeyEvent.KEYCODE_V -> {
                    pasteFromClipboard()
                    return true
                }

                KeyEvent.KEYCODE_Z -> {
                    undo()
                    return true
                }

                KeyEvent.KEYCODE_Y -> {
                    redo()
                    return true
                }
            }
        }

        if (!readOnly) {
            val unicodeChar = event.unicodeChar
            if (unicodeChar != 0 && !Character.isISOControl(unicodeChar)) {
                document.replaceSelection(unicodeChar.toChar().toString(), recordHistory = true)
                onDocumentMutated()
                return true
            }
        }

        return false
    }

    private fun moveCursorHorizontal(delta: Int, extendSelection: Boolean) {
        val currentCaret =
            if (!extendSelection && document.hasSelection()) {
                if (delta < 0) {
                    min(document.selectionStart, document.selectionEnd)
                } else {
                    max(document.selectionStart, document.selectionEnd)
                }
            } else {
                document.selectionEnd
            }
        var target = currentCaret
        repeat(abs(delta)) {
            target =
                if (delta < 0) {
                    document.previousCursorOffset(target)
                } else {
                    document.nextCursorOffset(target)
                }
        }
        if (extendSelection) {
            document.setSelection(document.selectionStart, target)
        } else {
            document.collapseSelection(target)
        }
        preferredColumnCells = null
        ensureCursorVisible()
        notifySelectionChanged()
        updateCompletion()
        requestRender()
    }

    private fun moveCursorVertical(deltaLines: Int, extendSelection: Boolean) {
        val caret = document.selectionEnd
        val targetOffset: Int
        val targetColumn: Int
        if (softWrap) {
            val layout = visualLayout()
            val currentRowIndex = layout.rowIndexForOffset(caret)
            val currentRow = layout.row(currentRowIndex)
            val targetRow =
                layout.row((currentRowIndex + deltaLines).coerceIn(0, layout.rowCount - 1))
            targetColumn =
                preferredColumnCells
                    ?: (document.getCellColumnForOffset(caret) - currentRow.startCell)
                        .coerceAtLeast(0)
            targetOffset =
                document
                    .getOffsetForLineAndCellColumn(
                        targetRow.logicalLine,
                        targetRow.startCell + targetColumn,
                    )
                    .coerceIn(targetRow.startOffset, targetRow.endOffset)
        } else {
            val currentLine = document.getLineForOffset(caret)
            val targetLine = (currentLine + deltaLines).coerceIn(0, document.lineCount() - 1)
            targetColumn = preferredColumnCells ?: document.getCellColumnForOffset(caret)
            targetOffset = document.getOffsetForLineAndCellColumn(targetLine, targetColumn)
        }
        if (extendSelection) {
            document.setSelection(document.selectionStart, targetOffset)
        } else {
            document.collapseSelection(targetOffset)
        }
        preferredColumnCells = targetColumn
        ensureCursorVisible()
        notifySelectionChanged()
        updateCompletion()
        requestRender()
    }

    private fun applyScale(scaleFactor: Float, focusX: Float, focusY: Float) {
        val oldScale = currentScale
        val newScale = (currentScale * scaleFactor).coerceIn(MIN_SCALE, MAX_SCALE)
        if (abs(newScale - oldScale) < 0.001f) {
            return
        }

        val oldCharWidth = metrics.charWidth
        val oldLineHeight = metrics.lineHeight
        val oldTextLeft = textRegionLeft()
        val logicalX =
            if (oldCharWidth > 0f) {
                (scrollOffsetX + (focusX - oldTextLeft).coerceAtLeast(0f)) / oldCharWidth
            } else {
                0f
            }
        val logicalY =
            if (oldLineHeight > 0f) {
                (scrollOffsetY + (focusY - verticalPaddingPx).coerceAtLeast(0f)) / oldLineHeight
            } else {
                0f
            }

        currentScale = newScale
        refreshPaints(invalidateLayout = false)

        val newScrollX = logicalX * metrics.charWidth - (focusX - textRegionLeft())
        val newScrollY = logicalY * metrics.lineHeight - (focusY - verticalPaddingPx)
        // The renderer owns the newly scaled layout. Avoid rebuilding a large wrapped document
        // synchronously on the UI thread for every pinch event; the next frame clamps the origin.
        setScrollOffsets(newScrollX, newScrollY, clamp = false)
    }

    private fun applyScroll(distanceX: Float, distanceY: Float) {
        if (!scroller.isFinished) {
            scroller.forceFinished(true)
        }
        setScrollOffsets(scrollOffsetX + distanceX, scrollOffsetY + distanceY)
    }

    private fun startFling(velocityX: Float, velocityY: Float) {
        if (hypot(velocityX.toDouble(), velocityY.toDouble()) < minFlingVelocity) {
            return
        }
        scroller.fling(
            scrollOffsetX.roundToInt(),
            scrollOffsetY.roundToInt(),
            (-velocityX).coerceIn(-maxFlingVelocity, maxFlingVelocity).roundToInt(),
            (-velocityY).coerceIn(-maxFlingVelocity, maxFlingVelocity).roundToInt(),
            0,
            maxScrollX().roundToInt(),
            0,
            maxScrollY().roundToInt()
        )
        removeCallbacks(flingRunnable)
        postOnAnimation(flingRunnable)
    }

    private fun setScrollOffsets(
        x: Float,
        y: Float,
        request: Boolean = true,
        clamp: Boolean = true,
    ) {
        val clampedX = if (clamp) x.coerceIn(0f, maxScrollX()) else x.coerceAtLeast(0f)
        val clampedY = if (clamp) y.coerceIn(0f, maxScrollY()) else y.coerceAtLeast(0f)
        // 包括布局改变但偏移未变的情况，拖柄仍需更新其可滚动状态。
        if (abs(clampedX - scrollOffsetX) < 0.5f && abs(clampedY - scrollOffsetY) < 0.5f) {
            notifyViewportChanged()
            if (request) {
                requestRender()
            }
            return
        }
        scrollOffsetX = clampedX
        scrollOffsetY = clampedY
        notifyViewportChanged()
        if (request) {
            requestRender()
        }
    }

    private fun clampScrollOffsets() {
        setScrollOffsets(scrollOffsetX, scrollOffsetY)
    }

    private fun requestRender() {
        isDirty = true
        renderLock.withLock {
            renderRequested.signalAll()
        }
    }

    private fun startRenderThread() {
        if (renderThread?.isAlive == true) {
            requestRender()
            return
        }
        renderThread = RenderThread().also {
            it.start()
        }
        requestRender()
    }

    private fun stopRenderThread() {
        val activeThread = renderThread ?: return
        renderThread = null
        activeThread.finish()
        renderLock.withLock {
            renderRequested.signalAll()
        }
        runCatching {
            activeThread.join(500)
        }
    }

    private fun onDocumentMutated() {
        if (isReleased) {
            return
        }
        preferredColumnCells = null
        // 保留上一修订的布局；visualLayout 按 lastChange 增量更新被修改的行。
        ensureCursorVisible()
        notifySelectionChanged()
        requestHighlight()
        requestRender()
        updateCompletion()
        textChangedListener?.invoke(document.textString())
    }

    private fun requestHighlight() {
        if (isReleased || smoothMode) {
            return
        }
        highlighter.requestHighlight(document.textString(), document.version)
    }

    private fun notifySelectionChanged() {
        val cursor = document.selectionEnd
        val currentLine = document.getLineForOffset(cursor)
        if (!suppressJumpHistory && abs(currentLine - lastRecordedJumpLine) >= 8) {
            val prevOffset = document.getLineStart(lastRecordedJumpLine.coerceIn(0, (document.lineCount() - 1).coerceAtLeast(0)))
            recordJumpOrigin(prevOffset)
        }
        lastRecordedJumpLine = currentLine
        matchedBracketPair = if (!document.hasSelection() && !smoothMode) {
            EditorCodeOperations.findMatchingBracket(document.text(), cursor)
        } else {
            null
        }
        inputMethodManager?.updateSelection(
            this,
            document.selectionStart,
            document.selectionEnd,
            document.composingStart,
            document.composingEnd
        )
        notifyInteractionStateChanged()
    }

    private fun notifyInteractionStateChanged() {
        val listener = interactionStateChangedListener ?: return
        val cursor = document.selectionEnd
        val line = document.getLineForOffset(cursor)
        val lineStart = document.getLineStart(line)
        listener(
            EditorInteractionState(
                canUndo = document.canUndo(),
                canRedo = document.canRedo(),
                cursorLine = line + 1,
                cursorColumn = cursor - lineStart + 1,
                selectionCharacters = abs(document.selectionEnd - document.selectionStart),
                selectionStart = min(document.selectionStart, document.selectionEnd),
                selectionEnd = max(document.selectionStart, document.selectionEnd),
                lineCount = document.lineCount(),
                canJumpBack = jumpBackStack.isNotEmpty(),
                canJumpForward = jumpForwardStack.isNotEmpty(),
                zoomScale = currentScale,
            )
        )
    }

    private fun updateCompletion() {
        if (!completionEnabled || readOnly || document.hasSelection()) {
            hideCompletions()
            return
        }

        val cursor = document.selectionEnd
        val text = document.text()
        if (!completionProvider.shouldShowCompletion(text, cursor)) {
            hideCompletions()
            return
        }

        val items = completionProvider.getCompletionItems(text, cursor)
        if (items.isEmpty()) {
            hideCompletions()
            return
        }

        completionPrefix = completionProvider.getPrefix(text, cursor)
        completionCallback?.showCompletions(items, completionPrefix)
    }

    private fun hideCompletions() {
        completionPrefix = ""
        completionCallback?.hideCompletions()
    }

    private fun refreshPaints(invalidateLayout: Boolean = true) {
        val textSizePx =
            TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP,
                theme.fontSize.value.takeIf { it > 0f } ?: DEFAULT_TEXT_SIZE_SP,
                resources.displayMetrics
            ) * currentScale

        textPaint.typeface = editorTypeface
        metrics.update(textSizePx)

        val textColor = theme.textColor.toArgb()
        val lineNumberColor = theme.lineNumberColor.toArgb()
        val backgroundColor = theme.background.toArgb()
        val gutterBackgroundColor = theme.gutterBackground.toArgb()
        val gutterBorderColor = theme.gutterBorder.toArgb()
        val selectionColor = theme.selectionColor.toArgb()
        val cursorColor = theme.cursorColor.toArgb()
        val keywordColor = theme.keywordColor.toArgb()
        val typeColor = theme.typeColor.toArgb()
        val stringColor = theme.stringColor.toArgb()
        val commentColor = theme.commentColor.toArgb()
        val numberColor = theme.numberColor.toArgb()
        val functionColor = theme.codeColor.toArgb()
        val variableColor = theme.attributeColor.toArgb()

        lineNumberPaint.apply {
            textSize = textSizePx * 0.82f
            color = lineNumberColor
            typeface = editorTypeface
        }
        activeLineNumberPaint.apply {
            textSize = textSizePx * 0.82f
            color = textColor
            typeface = Typeface.create(editorTypeface, Typeface.BOLD)
        }

        textPaint.apply {
            color = textColor
            typeface = editorTypeface
        }
        systemGlyphPaint.apply {
            textSize = textSizePx
            color = textColor
            typeface = Typeface.DEFAULT
        }

        backgroundPaint.color = backgroundColor
        gutterPaint.color = gutterBackgroundColor
        gutterBorderPaint.color = gutterBorderColor
        indentGuidePaint.color = blendColors(backgroundColor, gutterBorderColor, 0.68f)
        activeGutterLinePaint.color = blendColors(gutterBackgroundColor, textColor, 0.08f)
        gutterAccentPaint.color = blendColors(gutterBackgroundColor, gutterBorderColor, 0.82f)
        selectionPaint.color = selectionColor
        cursorPaint.color = cursorColor
        currentLinePaint.color = blendColors(backgroundColor, selectionColor, 0.16f)
        composingPaint.color = cursorColor
        handlePaint.color = cursorColor
        handleStrokePaint.color = backgroundColor
        val isDark = (Color.red(backgroundColor) * 0.299f + Color.green(backgroundColor) * 0.587f + Color.blue(backgroundColor) * 0.114f) < 128f
        diffAddedBgPaint.color = if (isDark) Color.argb(46, 34, 197, 94) else Color.argb(40, 22, 163, 74)
        diffRemovedBgPaint.color = if (isDark) Color.argb(48, 239, 68, 68) else Color.argb(38, 220, 38, 38)
        diffHunkBgPaint.color = if (isDark) Color.argb(56, 59, 130, 246) else Color.argb(26, 37, 99, 235)
        diffAddedBarPaint.color = if (isDark) Color.rgb(74, 222, 128) else Color.rgb(22, 163, 74)
        diffRemovedBarPaint.color = if (isDark) Color.rgb(248, 113, 113) else Color.rgb(220, 38, 38)
        diffHunkBarPaint.color = if (isDark) Color.rgb(96, 165, 250) else Color.rgb(37, 99, 235)
        diffSignPaint.apply {
            textSize = textSizePx * 0.85f
            typeface = Typeface.create(editorTypeface, Typeface.BOLD)
        }
        bracketMatchBgPaint.color = if (isDark) Color.argb(72, 96, 165, 250) else Color.argb(66, 59, 130, 246)
        bracketMatchBorderPaint.color = if (isDark) Color.argb(150, 96, 165, 250) else Color.argb(135, 37, 99, 235)
        searchMatchBgPaint.color = if (isDark) Color.argb(75, 250, 204, 21) else Color.argb(95, 253, 224, 71)
        activeSearchMatchBgPaint.color = if (isDark) Color.argb(145, 251, 146, 60) else Color.argb(165, 249, 115, 22)

        resolvedKeywordColor = keywordColor
        resolvedTypeColor = typeColor
        resolvedStringColor = stringColor
        resolvedCommentColor = commentColor
        resolvedNumberColor = numberColor
        resolvedFunctionColor = functionColor
        resolvedVariableColor = variableColor
        resolvedTextColor = textColor
        cachedGutterDigits = -1
        cachedGutterTextSize = -1f
        cachedGutterWidth = 0f
        if (invalidateLayout) {
            invalidateVisualLayout()
        }
    }

    private fun blendColors(baseColor: Int, overlayColor: Int, overlayRatio: Float): Int {
        val ratio = overlayRatio.coerceIn(0f, 1f)
        val red =
            (Color.red(baseColor) + (Color.red(overlayColor) - Color.red(baseColor)) * ratio)
                .roundToInt()
                .coerceIn(0, 255)
        val green =
            (Color.green(baseColor) + (Color.green(overlayColor) - Color.green(baseColor)) * ratio)
                .roundToInt()
                .coerceIn(0, 255)
        val blue =
            (Color.blue(baseColor) + (Color.blue(overlayColor) - Color.blue(baseColor)) * ratio)
                .roundToInt()
                .coerceIn(0, 255)
        return Color.argb(255, red, green, blue)
    }

    private fun drawEditor(canvas: Canvas) {
        canvas.drawRect(0f, 0f, canvas.width.toFloat(), canvas.height.toFloat(), backgroundPaint)

        val visualLayout = visualLayout()
        if (visualLayout.rowCount <= 0) {
            return
        }
        // Scale gestures intentionally keep the previous wrapped row partition until the final
        // scale event. Clamp against the layout actually used by this frame before drawing.
        scrollOffsetX = scrollOffsetX.coerceIn(0f, maxScrollX())
        scrollOffsetY = scrollOffsetY.coerceIn(0f, maxScrollY())

        val gutterWidth = gutterWidth()
        val textRegionLeft = if (showLineNumbers) gutterWidth else horizontalPaddingPx
        if (showLineNumbers && gutterWidth > 0f) {
            canvas.drawRect(0f, 0f, gutterWidth, canvas.height.toFloat(), gutterPaint)
        }

        val firstVisibleRow =
            max(
                0,
                ((scrollOffsetY - verticalPaddingPx) / metrics.lineHeight).toInt()
            )
        val lastVisibleRow =
            min(
                visualLayout.rowCount - 1,
                ceil(
                    ((scrollOffsetY + canvas.height - verticalPaddingPx) / metrics.lineHeight)
                        .toDouble()
                ).toInt()
            )

        val diffMeta = diffLineMetadata
        val cursorRow = visualLayout.rowIndexForOffset(document.selectionEnd)
        val cursorLogicalLine = document.getLineForOffset(document.selectionEnd)
        if (diffMeta == null && !document.hasSelection() && cursorRow in firstVisibleRow..lastVisibleRow) {
            val rowTop = verticalPaddingPx + cursorRow * metrics.lineHeight - scrollOffsetY
            if (showLineNumbers && gutterWidth > 0f) {
                canvas.drawRect(
                    0f,
                    rowTop,
                    gutterWidth,
                    rowTop + metrics.lineHeight,
                    activeGutterLinePaint
                )
            }
            canvas.drawRect(
                textRegionLeft,
                rowTop,
                canvas.width.toFloat(),
                rowTop + metrics.lineHeight,
                currentLinePaint
            )
        }

        if (diffMeta != null) {
            for (rowIndex in firstVisibleRow..lastVisibleRow) {
                val row = visualLayout.row(rowIndex)
                val meta = diffMeta.getOrNull(row.logicalLine) ?: continue
                val rowTop = verticalPaddingPx + rowIndex * metrics.lineHeight - scrollOffsetY
                val bgPaint = when (meta.kind) {
                    EditorDiffLineKind.ADDED -> diffAddedBgPaint
                    EditorDiffLineKind.REMOVED -> diffRemovedBgPaint
                    EditorDiffLineKind.HUNK -> diffHunkBgPaint
                    EditorDiffLineKind.CONTEXT -> null
                }
                if (bgPaint != null) {
                    canvas.drawRect(0f, rowTop, canvas.width.toFloat(), rowTop + metrics.lineHeight, bgPaint)
                }
                val barPaint = when (meta.kind) {
                    EditorDiffLineKind.ADDED -> diffAddedBarPaint
                    EditorDiffLineKind.REMOVED -> diffRemovedBarPaint
                    EditorDiffLineKind.HUNK -> diffHunkBarPaint
                    EditorDiffLineKind.CONTEXT -> null
                }
                if (barPaint != null) {
                    canvas.drawRect(0f, rowTop, density * 3f, rowTop + metrics.lineHeight, barPaint)
                }
            }
        }

        for (rowIndex in firstVisibleRow..lastVisibleRow) {
            val row = visualLayout.row(rowIndex)
            val rowTop = verticalPaddingPx + rowIndex * metrics.lineHeight - scrollOffsetY
            if (showLineNumbers) {
                if (row.isContinuation) {
                    drawWrapContinuationMarker(canvas, rowTop, gutterWidth)
                } else if (diffMeta != null) {
                    drawDiffLineNumber(
                        canvas = canvas,
                        meta = diffMeta.getOrNull(row.logicalLine),
                        logicalLine = row.logicalLine,
                        rowTop = rowTop,
                        gutterWidth = gutterWidth,
                    )
                } else {
                    drawLineNumber(
                        canvas = canvas,
                        logicalLine = row.logicalLine,
                        rowTop = rowTop,
                        currentLogicalLine = cursorLogicalLine,
                        gutterWidth = gutterWidth,
                    )
                }
            }
        }

        canvas.save()
        canvas.clipRect(textRegionLeft, 0f, canvas.width.toFloat(), canvas.height.toFloat())
        val matchesSnapshot = searchMatches
        val activeMatchIdx = activeSearchMatchIndex
        val bracketSnapshot = matchedBracketPair
        for (rowIndex in firstVisibleRow..lastVisibleRow) {
            val row = visualLayout.row(rowIndex)
            val rowTop = verticalPaddingPx + rowIndex * metrics.lineHeight - scrollOffsetY
            drawIndentGuides(canvas, row, rowTop, textRegionLeft)
            if (matchesSnapshot.isNotEmpty()) {
                drawSearchMatchesForRow(canvas, row, rowTop, textRegionLeft, matchesSnapshot, activeMatchIdx)
            }
            if (bracketSnapshot != null) {
                drawBracketMatchForRow(canvas, row, rowTop, textRegionLeft, bracketSnapshot)
            }
            drawTextForRow(canvas, row, rowTop, textRegionLeft)
            drawSelectionForRow(canvas, row, rowTop, textRegionLeft)
            drawComposingUnderline(canvas, row, rowTop, textRegionLeft)
            drawCursorForRow(canvas, row, rowIndex, rowTop, cursorRow, textRegionLeft)
        }
        canvas.restore()

        if (diffMeta != null && diffMeta.isNotEmpty()) {
            drawDiffOverviewRuler(canvas, diffMeta)
        }

        if (document.hasSelection()) {
            drawSelectionHandles(canvas)
        }
    }

    private fun drawDiffLineNumber(
        canvas: Canvas,
        meta: EditorDiffLineMeta?,
        logicalLine: Int,
        rowTop: Float,
        gutterWidth: Float,
    ) {
        val baseline = rowTop + metrics.baseline
        if (baseline < 0f || baseline > canvas.height + metrics.lineHeight) return
        val signWidth = density * 12f
        val numWidth = (gutterWidth - signWidth - gutterLeadingPaddingPx() - gutterTrailingPaddingPx()).coerceAtLeast(density * 16f)
        val half = numWidth * 0.5f
        val oldX = gutterLeadingPaddingPx() + half - density * 2f
        val newX = gutterLeadingPaddingPx() + numWidth - density * 2f
        val signX = gutterWidth - signWidth * 0.5f
        if (meta == null) {
            canvas.drawText((logicalLine + 1).toString(), newX, baseline, lineNumberPaint)
            return
        }
        meta.oldLineNumber?.let { canvas.drawText(it.toString(), oldX, baseline, lineNumberPaint) }
        meta.newLineNumber?.let { canvas.drawText(it.toString(), newX, baseline, lineNumberPaint) }
        when (meta.kind) {
            EditorDiffLineKind.ADDED -> {
                diffSignPaint.color = diffAddedBarPaint.color
                canvas.drawText("+", signX, baseline, diffSignPaint)
            }
            EditorDiffLineKind.REMOVED -> {
                diffSignPaint.color = diffRemovedBarPaint.color
                canvas.drawText("-", signX, baseline, diffSignPaint)
            }
            EditorDiffLineKind.HUNK -> {
                diffSignPaint.color = diffHunkBarPaint.color
                canvas.drawText("@@", signX, baseline, diffSignPaint)
            }
            EditorDiffLineKind.CONTEXT -> Unit
        }
    }

    private fun drawSearchMatchesForRow(
        canvas: Canvas,
        row: EditorVisualRow,
        rowTop: Float,
        textRegionLeft: Float,
        matches: List<EditorSearchMatch>,
        activeIndex: Int,
    ) {
        val rowStart = row.startOffset
        val rowEnd = row.endOffset
        for (idx in matches.indices) {
            val match = matches[idx]
            if (match.end <= rowStart) continue
            if (match.start >= rowEnd) break
            val s = max(match.start, rowStart)
            val e = min(match.end, rowEnd)
            val left = textRegionLeft + xForOffsetInRow(s, row) - scrollOffsetX
            val right = textRegionLeft + xForOffsetInRow(e, row) - scrollOffsetX
            if (right > left) {
                canvas.drawRoundRect(
                    left,
                    rowTop + density,
                    right,
                    rowTop + metrics.lineHeight - density,
                    density * 2.5f,
                    density * 2.5f,
                    if (idx == activeIndex) activeSearchMatchBgPaint else searchMatchBgPaint,
                )
            }
        }
    }

    private fun drawBracketMatchForRow(
        canvas: Canvas,
        row: EditorVisualRow,
        rowTop: Float,
        textRegionLeft: Float,
        pair: Pair<Int, Int>,
    ) {
        val offsets = intArrayOf(pair.first, pair.second)
        for (pos in offsets) {
            if (pos in row.startOffset until row.endOffset) {
                val left = textRegionLeft + xForOffsetInRow(pos, row) - scrollOffsetX
                val right = textRegionLeft + xForOffsetInRow(pos + 1, row) - scrollOffsetX
                if (right > left) {
                    canvas.drawRoundRect(
                        left,
                        rowTop + density,
                        right,
                        rowTop + metrics.lineHeight - density,
                        density * 2f,
                        density * 2f,
                        bracketMatchBgPaint,
                    )
                    canvas.drawRoundRect(
                        left,
                        rowTop + density,
                        right,
                        rowTop + metrics.lineHeight - density,
                        density * 2f,
                        density * 2f,
                        bracketMatchBorderPaint,
                    )
                }
            }
        }
    }

    private fun drawDiffOverviewRuler(canvas: Canvas, diffMeta: List<EditorDiffLineMeta>) {
        val total = diffMeta.size.coerceAtLeast(1)
        val rulerWidth = density * 3f
        val left = canvas.width - rulerWidth - density * 1.5f
        val h = canvas.height.toFloat()
        if (h <= 0f) return
        val minTick = max(density * 2f, h / total)
        var i = 0
        while (i < diffMeta.size) {
            val kind = diffMeta[i].kind
            if (kind == EditorDiffLineKind.ADDED || kind == EditorDiffLineKind.REMOVED) {
                var j = i + 1
                while (j < diffMeta.size && diffMeta[j].kind == kind) j++
                val top = (i.toFloat() / total) * h
                val bottom = max(top + minTick, (j.toFloat() / total) * h).coerceAtMost(h)
                diffOverviewPaint.color = if (kind == EditorDiffLineKind.ADDED) diffAddedBarPaint.color else diffRemovedBarPaint.color
                canvas.drawRect(left, top, left + rulerWidth, bottom, diffOverviewPaint)
                i = j
            } else {
                i++
            }
        }
    }

    private fun drawLineNumber(
        canvas: Canvas,
        logicalLine: Int,
        rowTop: Float,
        currentLogicalLine: Int,
        gutterWidth: Float
    ) {
        val baseline = rowTop + metrics.baseline
        if (baseline < 0f || baseline > canvas.height + metrics.lineHeight) {
            return
        }
        val label = (logicalLine + 1).toString()
        val x = gutterWidth - gutterTrailingPaddingPx()
        if (logicalLine == currentLogicalLine) {
            canvas.drawText(label, x, baseline, activeLineNumberPaint)
            return
        }
        canvas.drawText(label, x, baseline, lineNumberPaint)
    }

    private fun drawWrapContinuationMarker(
        canvas: Canvas,
        rowTop: Float,
        gutterWidth: Float,
    ) {
        val markerRight = gutterWidth - gutterTrailingPaddingPx()
        val markerLeft = markerRight - density * 5f
        val markerY = rowTop + metrics.lineHeight * 0.5f
        canvas.drawRoundRect(
            markerLeft,
            markerY - density * 0.75f,
            markerRight,
            markerY + density * 0.75f,
            density,
            density,
            gutterAccentPaint,
        )
    }

    private fun drawIndentGuides(
        canvas: Canvas,
        row: EditorVisualRow,
        rowTop: Float,
        textRegionLeft: Float,
    ) {
        if (row.isContinuation) {
            return
        }
        val lineStart = row.lineStartOffset
        val lineEnd = row.lineEndOffset
        val text = document.text()
        var cells = 0
        var indentLevels = 0
        for (offset in lineStart until lineEnd) {
            val char = text[offset]
            if (char == ' ') {
                cells += 1
            } else if (char == '\t') {
                cells += TAB_SPACES
            } else {
                indentLevels = cells / TAB_SPACES
                break
            }
        }
        if (indentLevels == 0 && cells > 0) {
            indentLevels = cells / TAB_SPACES
        }

        for (level in 1..indentLevels) {
            val x =
                textRegionLeft +
                    level * TAB_SPACES * metrics.charWidth -
                    scrollOffsetX -
                    metrics.charWidth * 0.5f
            if (x < textRegionLeft || x > width.toFloat()) {
                continue
            }
            canvas.drawLine(
                x,
                rowTop + density * 2f,
                x,
                rowTop + metrics.lineHeight - density * 2f,
                indentGuidePaint
            )
        }
    }

    private fun drawSelectionForRow(
        canvas: Canvas,
        row: EditorVisualRow,
        rowTop: Float,
        textRegionLeft: Float
    ) {
        if (!document.hasSelection()) {
            return
        }

        val selectionStart = min(document.selectionStart, document.selectionEnd)
        val selectionEnd = max(document.selectionStart, document.selectionEnd)
        val rowStart = row.startOffset
        val rowEnd = row.endOffset

        val start = max(selectionStart, rowStart)
        val end = min(selectionEnd, rowEnd)

        if (selectionEnd <= rowStart || selectionStart >= rowEnd) {
            return
        }

        if (start == end && !(selectionStart < rowStart && selectionEnd > rowStart)) {
            return
        }

        val left =
            if (selectionStart < rowStart) {
                textRegionLeft
            } else {
                textRegionLeft + xForOffsetInRow(start, row) - scrollOffsetX
            }
        val right =
            if (selectionEnd > rowEnd) {
                textRegionLeft + xForOffsetInRow(rowEnd, row) - scrollOffsetX
            } else {
                textRegionLeft + xForOffsetInRow(end, row) - scrollOffsetX
            }
        if (right <= left) {
            return
        }

        canvas.drawRect(
            left.coerceAtLeast(textRegionLeft),
            rowTop,
            right.coerceAtMost(width.toFloat()),
            rowTop + metrics.lineHeight,
            selectionPaint
        )
    }

    private fun drawTextForRow(
        canvas: Canvas,
        row: EditorVisualRow,
        rowTop: Float,
        textRegionLeft: Float
    ) {
        val rowStart = row.startOffset
        val rowEnd = row.endOffset
        val text = document.text()
        val startCell =
            row.startCell +
                max(
                    0,
                    (scrollOffsetX / metrics.charWidth).toInt() - 4,
                )
        val drawStartOffset =
            visualLayout().offsetForCell(
                text = text,
                row = row,
                targetCell = startCell,
            )
        val drawStartCell =
            visualLayout().cellForOffset(
                text = text,
                row = row,
                targetOffset = drawStartOffset,
            )
        var x =
            textRegionLeft +
                (drawStartCell - row.startCell) * metrics.charWidth -
                scrollOffsetX
        val baseline = rowTop + metrics.baseline
        val leftClip = textRegionLeft - metrics.charWidth * TAB_SPACES
        val rightClip = width.toFloat() + metrics.charWidth * TAB_SPACES

        var offset = rowStart
        if (drawStartOffset > rowStart) {
            offset = drawStartOffset
        }
        var runStart = -1
        var runEnd = -1
        var runX = 0f
        var runColor = resolvedTextColor

        fun flushRun() {
            if (runStart < 0 || runEnd <= runStart) {
                return
            }
            textPaint.color = runColor
            canvas.drawText(text, runStart, runEnd, runX, baseline, textPaint)
            runStart = -1
            runEnd = -1
        }

        while (offset < rowEnd) {
            val nextOffset = editorNextSymbolOffset(text, offset, rowEnd)
            val cellWidth = editorCellWidth(text, offset, rowEnd)
            val advance = metrics.charWidth * cellWidth
            if (x + advance < leftClip) {
                x += advance
                offset = nextOffset
                continue
            }
            if (x > rightClip) {
                flushRun()
                break
            }

            if (text[offset] != '\t') {
                val usesSystemGlyphPaint =
                    if (nextOffset == offset + 1) {
                        shouldRenderWithSystemGlyphs(text[offset].code)
                    } else {
                        shouldRenderWithSystemGlyphs(text, offset, nextOffset)
                    }
                val color = colorForOffset(offset)
                val canBatch =
                    !usesSystemGlyphPaint &&
                        cellWidth == 1 &&
                        nextOffset == offset + 1

                if (canBatch) {
                    if (runStart >= 0 && runColor == color && runEnd == offset) {
                        runEnd = nextOffset
                    } else {
                        flushRun()
                        runStart = offset
                        runEnd = nextOffset
                        runX = x
                        runColor = color
                    }
                } else {
                    flushRun()
                    val paint = if (usesSystemGlyphPaint) systemGlyphPaint else textPaint
                    paint.color = color
                    canvas.drawText(text, offset, nextOffset, x, baseline, paint)
                }
            } else {
                flushRun()
            }
            x += advance
            offset = nextOffset
        }
        flushRun()
    }

    private fun drawComposingUnderline(
        canvas: Canvas,
        row: EditorVisualRow,
        rowTop: Float,
        textRegionLeft: Float
    ) {
        if (!document.hasComposingRegion()) {
            return
        }
        val composingStart = document.composingStart
        val composingEnd = document.composingEnd
        val start = max(composingStart, row.startOffset)
        val end = min(composingEnd, row.endOffset)
        if (start >= end) {
            return
        }
        val left = textRegionLeft + xForOffsetInRow(start, row) - scrollOffsetX
        val right = textRegionLeft + xForOffsetInRow(end, row) - scrollOffsetX
        val y = rowTop + metrics.lineHeight - density * 3f
        canvas.drawLine(left, y, right, y, composingPaint)
    }

    private fun drawCursorForRow(
        canvas: Canvas,
        row: EditorVisualRow,
        rowIndex: Int,
        rowTop: Float,
        cursorRow: Int,
        textRegionLeft: Float
    ) {
        if (document.hasSelection() || rowIndex != cursorRow) {
            return
        }
        val x = textRegionLeft + xForOffsetInRow(document.selectionEnd, row) - scrollOffsetX
        canvas.drawRect(
            x,
            rowTop + density,
            x + cursorWidthPx,
            rowTop + metrics.lineHeight - density,
            cursorPaint
        )
    }

    private fun drawSelectionHandles(canvas: Canvas) {
        val handles = selectionHandleCenters() ?: return
        drawHandle(canvas, handles.start)
        drawHandle(canvas, handles.end)
    }

    private fun drawHandle(canvas: Canvas, center: PointF) {
        canvas.drawLine(
            center.x,
            center.y - metrics.lineHeight * 0.45f,
            center.x,
            center.y,
            handlePaint
        )
        canvas.drawCircle(center.x, center.y, handleRadiusPx, handlePaint)
        canvas.drawCircle(center.x, center.y, handleRadiusPx, handleStrokePaint)
    }

    private fun colorForOffset(offset: Int): Int {
        val color =
            if (offset in highlightSnapshot.colors.indices) {
                highlightSnapshot.colors[offset]
            } else {
                LanguageSupport.DEFAULT_COLOR
            }
        return when (color) {
            LanguageSupport.KEYWORD_COLOR -> resolvedKeywordColor
            LanguageSupport.TYPE_COLOR -> resolvedTypeColor
            LanguageSupport.STRING_COLOR -> resolvedStringColor
            LanguageSupport.COMMENT_COLOR -> resolvedCommentColor
            LanguageSupport.NUMBER_COLOR -> resolvedNumberColor
            LanguageSupport.FUNCTION_COLOR -> resolvedFunctionColor
            LanguageSupport.VARIABLE_COLOR -> resolvedVariableColor
            LanguageSupport.OPERATOR_COLOR,
            LanguageSupport.DEFAULT_COLOR,
            0 -> resolvedTextColor
            else -> color
        }
    }

    private fun contentHeightPx(): Float {
        return verticalPaddingPx * 2f + visualLayout().rowCount * metrics.lineHeight
    }

    private fun contentWidthPx(): Float {
        if (softWrap) {
            return textViewportWidth()
        }
        return horizontalPaddingPx + document.maxLineCells * metrics.charWidth + horizontalPaddingPx
    }

    private fun gutterWidth(): Float {
        if (!showLineNumbers) {
            return 0f
        }
        val diffMeta = diffLineMetadata
        if (diffMeta != null) {
            val maxLineNum = diffMeta.maxOfOrNull { max(it.oldLineNumber ?: 0, it.newLineNumber ?: 0) }
                ?.coerceAtLeast(1) ?: document.lineCount()
            val digits = max(2, maxLineNum.toString().length)
            val digitsText = "9".repeat(digits)
            val singleCol = lineNumberPaint.measureText(digitsText)
            val padding = gutterLeadingPaddingPx() + gutterTrailingPaddingPx()
            val signWidth = density * 14f
            return max(singleCol * 2f + density * 8f + signWidth + padding, density * 56f)
        }
        val digits = document.lineDigits()
        val textSize = lineNumberPaint.textSize
        if (digits != cachedGutterDigits || abs(textSize - cachedGutterTextSize) >= 0.5f) {
            val digitsText = "9".repeat(digits)
            val lineNumberWidth = lineNumberPaint.measureText(digitsText)
            val padding = gutterLeadingPaddingPx() + gutterTrailingPaddingPx()
            cachedGutterWidth = max(lineNumberWidth + padding, density * 24f)
            cachedGutterDigits = digits
            cachedGutterTextSize = textSize
        }
        return cachedGutterWidth
    }

    private fun textRegionLeft(): Float {
        return if (showLineNumbers) gutterWidth() else horizontalPaddingPx
    }

    private fun gutterLeadingPaddingPx(): Float {
        return when (document.lineDigits()) {
            1 -> density * 5f
            2 -> density * 6f
            3 -> density * 7f
            else -> density * 8f
        }
    }

    private fun gutterTrailingPaddingPx(): Float {
        return when (document.lineDigits()) {
            1 -> density * 5f
            2 -> density * 6f
            3 -> density * 7f
            else -> density * 8f
        }
    }

    private fun textViewportWidth(): Float {
        return max(0f, width.toFloat() - textRegionLeft() - horizontalPaddingPx)
    }

    private fun maxScrollX(): Float {
        if (softWrap) {
            return 0f
        }
        return max(0f, contentWidthPx() - textViewportWidth())
    }

    private fun maxScrollY(): Float {
        return max(0f, contentHeightPx() - height.toFloat())
    }

    private fun xForOffsetInRow(
        offset: Int,
        row: EditorVisualRow,
    ): Float {
        val logicalCell =
            visualLayout().cellForOffset(
                text = document.text(),
                row = row,
                targetOffset = offset,
            )
        return (logicalCell - row.startCell).coerceAtLeast(0) * metrics.charWidth
    }

    private fun screenToOffset(x: Float, y: Float): Int {
        val layout = visualLayout()
        val rowIndex =
            (((y + scrollOffsetY - verticalPaddingPx) / metrics.lineHeight).toInt())
                .coerceIn(0, layout.rowCount - 1)
        val row = layout.row(rowIndex)
        val targetX = scrollOffsetX + (x - textRegionLeft()).coerceAtLeast(0f)
        val text = document.text()
        val targetCell =
            row.startCell +
                (targetX / metrics.charWidth).toInt().coerceAtLeast(0)
        val probeOffset =
            layout.offsetForCell(
                text = text,
                row = row,
                targetCell = targetCell - 2,
            )
        var currentX =
            (
                layout.cellForOffset(
                    text = text,
                    row = row,
                    targetOffset = probeOffset,
                ) - row.startCell
            ) * metrics.charWidth

        var offset = probeOffset
        while (offset < row.endOffset) {
            val nextOffset = editorNextSymbolOffset(text, offset, row.endOffset)
            val advance = editorCellWidth(text, offset, row.endOffset) * metrics.charWidth
            val midpoint = currentX + advance * 0.5f
            if (targetX < midpoint) {
                return offset
            }
            if (targetX < currentX + advance) {
                return nextOffset
            }
            currentX += advance
            offset = nextOffset
        }
        return row.endOffset
    }

    private fun offsetToPoint(offset: Int): Point {
        val safeOffset = offset.coerceIn(0, document.length())
        val layout = visualLayout()
        val rowIndex = layout.rowIndexForOffset(safeOffset)
        val row = layout.row(rowIndex)
        val x = textRegionLeft() + xForOffsetInRow(safeOffset, row) - scrollOffsetX
        val y = verticalPaddingPx + rowIndex * metrics.lineHeight - scrollOffsetY + metrics.lineHeight
        return Point(x.roundToInt(), y.roundToInt())
    }

    private fun ensureCursorVisible() {
        val layout = visualLayout()
        val rowIndex = layout.rowIndexForOffset(document.selectionEnd)
        val point = offsetToPoint(document.selectionEnd)
        val rowTop = verticalPaddingPx + rowIndex * metrics.lineHeight - scrollOffsetY
        val rowBottom = rowTop + metrics.lineHeight
        val leftLimit = textRegionLeft() + metrics.charWidth * 2f
        val rightLimit = width - horizontalPaddingPx - metrics.charWidth * 2f
        val topLimit = verticalPaddingPx
        val bottomLimit =
            max(
                topLimit + metrics.lineHeight,
                height - verticalPaddingPx - viewportBottomPaddingPx
            )

        var newScrollX = scrollOffsetX
        var newScrollY = scrollOffsetY

        if (!softWrap) {
            if (point.x < leftLimit) {
                newScrollX -= (leftLimit - point.x)
            } else if (point.x > rightLimit) {
                newScrollX += (point.x - rightLimit)
            }
        } else {
            newScrollX = 0f
        }

        if (rowTop < topLimit) {
            newScrollY -= (topLimit - rowTop)
        } else if (rowBottom > bottomLimit) {
            newScrollY += (rowBottom - bottomLimit)
        }

        setScrollOffsets(newScrollX, newScrollY, request = false)
    }

    private fun visualLayout(): EditorVisualLayout {
        val cached = cachedVisualLayout
        if (
            isScaling &&
                softWrap &&
                cached != null &&
                cachedVisualLayoutVersion == document.version &&
                cachedVisualLayoutSoftWrap == softWrap
        ) {
            // Pinch frames deliberately keep the existing row partition. Computing the new cell
            // capacity before this check would make the cache miss on every font-size update and
            // rebuild a large wrapped document repeatedly during the gesture.
            return cached
        }

        val maxCells = visualRowCellCapacity()
        if (
            cached != null &&
                cachedVisualLayoutVersion == document.version &&
                cachedVisualLayoutMaxCells == maxCells &&
                cachedVisualLayoutSoftWrap == softWrap
        ) {
            return cached
        }

        val change = document.lastChange
        val rebuilt = if (cached != null && change != null && cachedVisualLayoutVersion + 1 == document.version &&
            cachedVisualLayoutMaxCells == maxCells && cachedVisualLayoutSoftWrap == softWrap) {
            cached.updated(document.text(), change, softWrap && width > 0, maxCells)
        } else EditorVisualLayout.build(
                text = document.text(),
                softWrap = softWrap && width > 0,
                maxCellsPerRow = maxCells,
            )
        cachedVisualLayout = rebuilt
        cachedVisualLayoutVersion = document.version
        cachedVisualLayoutMaxCells = maxCells
        cachedVisualLayoutSoftWrap = softWrap
        return rebuilt
    }

    private fun visualRowCellCapacity(): Int {
        if (!softWrap || width <= 0 || metrics.charWidth <= 0f) {
            return Int.MAX_VALUE
        }
        return max(1, (textViewportWidth() / metrics.charWidth).toInt())
    }

    private fun invalidateVisualLayout() {
        cachedVisualLayout = null
        cachedVisualLayoutVersion = -1
        cachedVisualLayoutMaxCells = -1
    }

    private fun detectHandleHit(x: Float, y: Float): DragHandle {
        val centers = selectionHandleCenters() ?: return DragHandle.NONE
        val startDistance = hypot((x - centers.start.x).toDouble(), (y - centers.start.y).toDouble())
        val endDistance = hypot((x - centers.end.x).toDouble(), (y - centers.end.y).toDouble())
        val threshold = handleRadiusPx * 2.25f
        return when {
            startDistance <= threshold && endDistance <= threshold -> {
                if (startDistance <= endDistance) DragHandle.START else DragHandle.END
            }
            startDistance <= threshold -> DragHandle.START
            endDistance <= threshold -> DragHandle.END
            else -> DragHandle.NONE
        }
    }

    private fun updateSelectionFromHandle(handle: DragHandle, x: Float, y: Float) {
        if (!document.hasSelection()) {
            return
        }
        val otherStart = min(document.selectionStart, document.selectionEnd)
        val otherEnd = max(document.selectionStart, document.selectionEnd)
        val offset = screenToOffset(x, y)
        when (handle) {
            DragHandle.START -> document.setSelection(offset, otherEnd)
            DragHandle.END -> document.setSelection(otherStart, offset)
            DragHandle.NONE -> Unit
        }
        ensureCursorVisible()
    }

    private fun selectionHandleCenters(): HandleCenters? {
        if (!document.hasSelection()) {
            return null
        }
        val start = min(document.selectionStart, document.selectionEnd)
        val end = max(document.selectionStart, document.selectionEnd)
        val startPoint = offsetToPoint(start)
        val endPoint = offsetToPoint(end)
        return HandleCenters(
            start = PointF(startPoint.x.toFloat(), startPoint.y.toFloat()),
            end = PointF(endPoint.x.toFloat(), endPoint.y.toFloat())
        )
    }

    private fun showSelectionMenu() {
        if (!document.hasSelection()) {
            actionMode?.finish()
            return
        }
        if (actionMode != null) {
            actionMode?.invalidate()
            return
        }

        val callback =
            object : ActionMode.Callback2() {
                override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                    menu.add(0, MENU_COPY, 0, "复制")
                    if (!readOnly) {
                        menu.add(0, MENU_CUT, 1, "剪切")
                        menu.add(0, MENU_PASTE, 2, "粘贴")
                    }
                    menu.add(0, MENU_SELECT_ALL, 3, "全选")
                    return true
                }

                override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = false

                override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                    return when (item.itemId) {
                        MENU_COPY -> {
                            copySelectionToClipboard()
                            mode.finish()
                            true
                        }

                        MENU_CUT -> {
                            cutSelectionToClipboard()
                            mode.finish()
                            true
                        }

                        MENU_PASTE -> {
                            pasteFromClipboard()
                            mode.finish()
                            true
                        }

                        MENU_SELECT_ALL -> {
                            document.selectAll()
                            notifySelectionChanged()
                            requestRender()
                            true
                        }

                        else -> false
                    }
                }

                override fun onDestroyActionMode(mode: ActionMode) {
                    actionMode = null
                    if (document.hasSelection()) {
                        document.collapseSelection(document.selectionEnd)
                        notifySelectionChanged()
                        requestRender()
                    }
                }

                override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
                    val start = min(document.selectionStart, document.selectionEnd)
                    val end = max(document.selectionStart, document.selectionEnd)
                    val startPoint = offsetToPoint(start)
                    val endPoint = offsetToPoint(end)
                    val left = min(startPoint.x, endPoint.x).coerceIn(0, width)
                    val right = max(startPoint.x, endPoint.x).coerceIn(0, width)
                    val top =
                        (min(startPoint.y, endPoint.y) - metrics.lineHeight)
                            .roundToInt()
                            .coerceIn(0, height)
                    val bottom = max(startPoint.y, endPoint.y).coerceIn(0, height)
                    outRect.set(
                        left,
                        top,
                        right.coerceAtLeast(left + 1),
                        max(bottom, top + 1)
                    )
                }
            }

        actionMode =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                startActionMode(callback, ActionMode.TYPE_FLOATING)
            } else {
                startActionMode(callback)
            }
    }

    private fun copySelectionToClipboard() {
        if (!document.hasSelection()) {
            return
        }
        val start = min(document.selectionStart, document.selectionEnd)
        val end = max(document.selectionStart, document.selectionEnd)
        val selectedText = document.text().subSequence(start, end).toString()
        clipboardManager?.setPrimaryClip(ClipData.newPlainText("Code", selectedText))
    }

    private fun cutSelectionToClipboard() {
        if (readOnly || !document.hasSelection()) {
            return
        }
        copySelectionToClipboard()
        document.replaceSelection("", recordHistory = true)
        onDocumentMutated()
    }

    private fun pasteFromClipboard() {
        if (readOnly) {
            return
        }
        val clip = clipboardManager?.primaryClip ?: return
        if (clip.itemCount <= 0) {
            return
        }
        val pasted =
            clip.getItemAt(0).coerceToText(context)?.toString()?.replace("\r\n", "\n")?.replace('\r', '\n')
                ?: return
        if (pasted.isEmpty()) {
            return
        }
        document.replaceSelection(pasted, recordHistory = true)
        onDocumentMutated()
    }

    private fun showSoftKeyboard() {
        if (readOnly) {
            return
        }
        if (!hasFocus()) {
            requestFocus()
        }
        inputMethodManager?.restartInput(this)
        inputMethodManager?.showSoftInput(this, 0)
    }

    private fun hideSoftKeyboard() {
        inputMethodManager?.hideSoftInputFromWindow(windowToken, 0)
    }

    private fun spToPx(valueSp: Float): Float {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            valueSp,
            resources.displayMetrics
        )
    }

    private fun loadEditorTypeface(): Typeface {
        return try {
            resources.getFont(com.ai.assistance.operit.terminal.R.font.jetbrains_mono_nerd_font_regular)
        } catch (_: Exception) {
            Typeface.MONOSPACE
        }
    }

    private fun shouldRenderWithSystemGlyphs(codePoint: Int): Boolean {
        return codePoint in 0x1F000..0x1FAFF ||
            codePoint in 0x2600..0x27BF ||
            codePoint in 0x1F3FB..0x1F3FF ||
            codePoint in 0x1F1E6..0x1F1FF ||
            codePoint in 0xFE00..0xFE0F ||
            codePoint == 0x200D ||
            codePoint == 0x20E3
    }

    private fun shouldRenderWithSystemGlyphs(
        text: CharSequence,
        start: Int,
        end: Int
    ): Boolean {
        var index = start.coerceAtLeast(0)
        val safeEnd = end.coerceAtMost(text.length)
        while (index < safeEnd) {
            val codePoint = Character.codePointAt(text, index)
            if (shouldRenderWithSystemGlyphs(codePoint)) {
                return true
            }
            index += Character.charCount(codePoint)
        }
        return false
    }

    private inner class EditorInputConnection : BaseInputConnection(this@CanvasCodeEditorView, true) {
        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            if (readOnly) {
                return true
            }
            val normalized = text?.toString()?.replace("\r\n", "\n")?.replace('\r', '\n') ?: ""
            document.replaceSelection(normalized, recordHistory = true)
            document.finishComposingText()
            onDocumentMutated()
            return true
        }

        override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
            if (readOnly) {
                return true
            }
            val normalized = text?.toString()?.replace("\r\n", "\n")?.replace('\r', '\n') ?: ""
            document.setComposingText(normalized)
            preferredColumnCells = null
            ensureCursorVisible()
            notifySelectionChanged()
            requestRender()
            updateCompletion()
            return true
        }

        override fun finishComposingText(): Boolean {
            document.finishComposingText()
            notifySelectionChanged()
            requestRender()
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            if (readOnly) {
                return true
            }
            document.deleteSurroundingText(beforeLength, afterLength)
            onDocumentMutated()
            return true
        }

        override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
            if (readOnly) {
                return true
            }
            document.deleteSurroundingCodePoints(beforeLength, afterLength)
            onDocumentMutated()
            return true
        }

        override fun sendKeyEvent(event: KeyEvent?): Boolean {
            if (event == null || event.action != KeyEvent.ACTION_DOWN) {
                return true
            }
            if (handleKeyEvent(event)) {
                return true
            }
            return super.sendKeyEvent(event)
        }

        override fun setSelection(start: Int, end: Int): Boolean {
            document.setSelection(start, end)
            preferredColumnCells = null
            ensureCursorVisible()
            notifySelectionChanged()
            requestRender()
            updateCompletion()
            return true
        }

        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence {
            val end = document.selectionEnd
            val start = (end - n).coerceAtLeast(0)
            return document.text().subSequence(start, end)
        }

        override fun getTextAfterCursor(n: Int, flags: Int): CharSequence {
            val start = document.selectionEnd
            val end = (start + n).coerceAtMost(document.length())
            return document.text().subSequence(start, end)
        }

        override fun getSelectedText(flags: Int): CharSequence? {
            if (!document.hasSelection()) {
                return ""
            }
            val start = min(document.selectionStart, document.selectionEnd)
            val end = max(document.selectionStart, document.selectionEnd)
            return document.text().subSequence(start, end)
        }

        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText {
            return ExtractedText().apply {
                text = document.text()
                startOffset = 0
                selectionStart = document.selectionStart
                selectionEnd = document.selectionEnd
                partialStartOffset = -1
                partialEndOffset = -1
            }
        }

        override fun performContextMenuAction(id: Int): Boolean {
            return when (id) {
                android.R.id.copy -> {
                    copySelectionToClipboard()
                    true
                }

                android.R.id.cut -> {
                    cutSelectionToClipboard()
                    true
                }

                android.R.id.paste -> {
                    pasteFromClipboard()
                    true
                }

                android.R.id.selectAll -> {
                    document.selectAll()
                    notifySelectionChanged()
                    requestRender()
                    true
                }

                else -> super.performContextMenuAction(id)
            }
        }
    }

    private inner class RenderThread : Thread("CanvasCodeEditorRenderer") {
        @Volatile
        private var running = true

        fun finish() {
            running = false
            interrupt()
        }

        override fun run() {
            while (running) {
                if (!isDirty) {
                    renderLock.withLock {
                        if (!running && !isDirty) {
                            return
                        }
                        try {
                            renderRequested.await(24L, TimeUnit.MILLISECONDS)
                        } catch (_: InterruptedException) {
                            if (!running) {
                                return
                            }
                        }
                    }
                    continue
                }

                if (!isAvailable) {
                    renderLock.withLock {
                        try {
                            renderRequested.await(24L, TimeUnit.MILLISECONDS)
                        } catch (_: InterruptedException) {
                            if (!running) {
                                return
                            }
                        }
                    }
                    continue
                }

                val canvas =
                    runCatching {
                        lockCanvas()
                    }.getOrNull()

                if (canvas != null) {
                    // Clear before drawing so a UI-thread fling step arriving mid-frame remains
                    // dirty and schedules the next frame.
                    isDirty = false
                    try {
                        drawEditor(canvas)
                    } finally {
                        runCatching {
                            unlockCanvasAndPost(canvas)
                        }
                    }
                }

            }
        }
    }
}
