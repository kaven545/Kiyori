package com.kiyori.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 全应用弹窗与描边输入框的唯一骨架合同。新增页面直接调用 Material3 `AlertDialog` 或
 * 手写输入框圆角会重新带回 4/8/16/20dp 混杂的外形，因此源码层面防止回退。
 */
class KiyoriDialogAndFieldContractTest {
    private val sourceRoot by lazy { repositoryFile("apps/android/src/main/java/com/kiyori") }

    @Test
    fun onlyTheSharedSkeletonCallsMaterialAlertDialog() {
        val offenders = kotlinSources()
            .filterNot { it.first.endsWith("ui/components/KiyoriAlertDialog.kt") }
            .filter { (_, text) -> DIRECT_ALERT_DIALOG.containsMatchIn(stripComments(text)) }
            .map { it.first }
        assertEquals("直接调用 Material AlertDialog 的文件：$offenders", emptyList<String>(), offenders)
    }

    @Test
    fun sharedDialogFixesTheModalShapeAndExposesNoShapeOverride() {
        val source = File(sourceRoot, "ui/components/KiyoriAlertDialog.kt").readText()
        assertTrue(source.contains("shape = KiyoriUiShapes.dialog"))
        val signature = source.substringAfter("fun KiyoriAlertDialog(").substringBefore(") {")
        assertFalse("骨架不能接受调用方圆角", signature.contains("shape"))
        // 危险确认只改变语义色；忙碌时禁止外部关闭，防止任务进行中误关后重复提交。
        assertTrue(source.contains("MaterialTheme.colorScheme.error"))
        assertTrue(source.contains("dismissOnClickOutside = !busy"))
    }

    @Test
    fun directOutlinedTextFieldsAreLimitedToTextFieldStateEditorsAndDocumentedExceptions() {
        val offenders = kotlinSources()
            .filter { (_, text) -> DIRECT_OUTLINED_FIELD.containsMatchIn(stripComments(text)) }
            .map { it.first }
            .filterNot { path -> ALLOWED_DIRECT_FIELDS.any(path::endsWith) }
        assertEquals("直接调用 Material OutlinedTextField 的文件：$offenders", emptyList<String>(), offenders)
        val shared = File(sourceRoot, "ui/components/KiyoriOutlinedTextField.kt").readText()
        assertEquals(2, Regex("shape = KiyoriUiShapes\\.field").findAll(shared).count())
    }

    private fun kotlinSources(): List<Pair<String, String>> =
        sourceRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }
            .map { it.relativeTo(sourceRoot).invariantSeparatorsPath to it.readText() }.toList()

    private fun stripComments(text: String): String =
        text.lineSequence().filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") }
            .joinToString("\n")

    private fun repositoryFile(relativePath: String): File {
        var current: File? = File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        repeat(5) {
            val candidate = current?.let { File(it, relativePath) }
            if (candidate?.exists() == true) return candidate
            current = current?.parentFile
        }
        error("Unable to locate $relativePath")
    }

    private companion object {
        // 排除声明自身（如适配层 `override fun AlertDialog(` 内部委托 `KiyoriAlertDialog(`），仅拦截直接调用。
        val DIRECT_ALERT_DIALOG = Regex("(?<!fun\\s)(?<![\\w.])(androidx\\.compose\\.material3\\.)?AlertDialog\\(")
        val DIRECT_OUTLINED_FIELD = Regex("(?<![\\w.])OutlinedTextField\\(")

        /**
         * 例外：共享组件本身；使用 `TextFieldState` 新 API 的提示词/角色卡编辑器（共享包装只覆盖
         * String/TextFieldValue 两种重载，形状已显式使用 field 令牌）；插件 DSL 渲染器（插件可声明
         * 形状，缺省同为 field）；相机追问栏按参考图保持 24dp 胶囊。
         */
        val ALLOWED_DIRECT_FIELDS = listOf(
            "ui/components/KiyoriOutlinedTextField.kt",
            "ui/common/composedsl/ToolPkgComposeDslGeneratedRenderers.kt",
            "feature/settings/screens/ModelPromptsSettingsScreen.kt",
            "feature/settings/components/CharacterCardDialog.kt",
            "feature/camera/PhotoWorkbenchScreen.kt",
        )
    }
}
