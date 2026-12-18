package com.kiyori.ui.common.markdown

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbeddedChartGestureContractTest {
    @Test
    fun `all chat web chart surfaces own touch without forwarding nested fling to home pager`() {
        val codeBlockSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/ui/common/markdown/EnhancedCodeBlock.kt",
            ).readText()
        val xmlRendererSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/feature/chat/components/part/CustomXmlRenderer.kt",
            ).readText()
        val sandboxWebViewSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/feature/chat/components/visual/VisualSandboxWebViewCard.kt",
            ).readText()
        val nativeVisualSource =
            repositoryFile(
                "apps/android/src/main/java/com/kiyori/feature/chat/components/visual/NativeVisualCardRenderer.kt",
            ).readText()

        assertTrue(codeBlockSource.contains("horizontalGestureOwner.updateFromMotionEvent(event)"))
        assertTrue(sandboxWebViewSource.contains("horizontalGestureOwner.updateFromMotionEvent(event)"))
        assertTrue(
            sandboxWebViewSource.contains(
                "view.parent?.requestDisallowInterceptTouchEvent(true)",
            ),
        )
        assertTrue(nativeVisualSource.contains("ownAiContentInteractiveSurface"))
        assertFalse(codeBlockSource.contains("rememberNestedScrollInteropConnection"))
        assertFalse(xmlRendererSource.contains("rememberNestedScrollInteropConnection"))
        assertFalse(sandboxWebViewSource.contains("rememberNestedScrollInteropConnection"))
        assertFalse(codeBlockSource.contains(".nestedScroll(nestedScrollInterop)"))
        assertFalse(xmlRendererSource.contains(".nestedScroll(nestedScrollInterop)"))
        assertFalse(sandboxWebViewSource.contains(".nestedScroll(nestedScrollInterop)"))
    }

    private fun repositoryFile(relativePath: String): File {
        var current: File? =
            File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        repeat(4) {
            val candidate = current?.let { directory -> File(directory, relativePath) }
            if (candidate?.isFile == true) {
                return candidate
            }
            current = current?.parentFile
        }
        throw AssertionError("Repository file not found: $relativePath")
    }
}
