package com.kiyori.runtime.extensions.toolpkg

import android.app.Application
import android.content.Context
import com.kiyori.runtime.tools.AIToolHandler
import java.util.concurrent.CompletableFuture
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.kotlin.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], manifest = Config.NONE, application = Application::class)
class PackageManagerHardeningTest {
    @Test fun bundledMinifiedGetterExportsPreserveEveryToolAndFullScript() = runBlocking {
        val root = generateSequence(java.io.File(requireNotNull(System.getProperty("user.dir")))) { it.parentFile }
            .first { it.resolve("extensions/bilibili_toolkit/dist/packages/bilibili.js").isFile }
        val script = root.resolve("extensions/bilibili_toolkit/dist/packages/bilibili.js").readText()
        val manager = manager()
        try {
            val parse = PackageManager::class.java.declaredMethods.single { it.name == "parseJsPackage" }
                .apply { isAccessible = true }
            val result = parse.invoke(manager, script, { _: String, error: String -> fail(error) })
                as com.ai.assistance.operit.core.tools.ToolPackage
            assertEquals(16, result.tools.size)
            assertTrue(result.tools.any { it.name == "bilibili_doctor" })
            assertTrue(result.tools.all { it.script == script })
        } finally { stopScope(manager) }
    }

    @Test fun cancelledInitializationFutureIsNotWrappedAsBusinessFailure() = runBlocking {
        val manager = manager()
        setFuture(manager, CompletableFuture<Unit>().apply { completeExceptionally(CancellationException("init-cancel")) })
        try { manager.awaitInitialization(); fail("cancel swallowed") }
        catch (expected: CancellationException) {
            assertTrue(
                generateSequence<Throwable>(expected) { it.cause }.any { it.message == "init-cancel" || it is CancellationException }
            )
        }
        finally { stopScope(manager) }
    }

    @Test fun ordinaryInitializationErrorKeepsOriginalMessageAndCause() = runBlocking {
        val manager = manager()
        val failure = IllegalArgumentException("ordinary-init")
        setFuture(manager, CompletableFuture<Unit>().apply { completeExceptionally(failure) })
        try { manager.awaitInitialization(); fail("failure swallowed") }
        catch (expected: IllegalStateException) {
            assertEquals("PackageManager initialization failed", expected.message)
            assertTrue(generateSequence<Throwable>(expected) { it.cause }.any { it === failure })
        } finally { stopScope(manager) }
    }

    private fun manager(): PackageManager = PackageManager::class.java
        .getDeclaredConstructor(Context::class.java, AIToolHandler::class.java).apply { isAccessible = true }
        .newInstance(RuntimeEnvironment.getApplication(), mock<AIToolHandler>())

    private fun setFuture(manager: PackageManager, future: CompletableFuture<Unit>) {
        PackageManager::class.java.getDeclaredField("initializationFuture").apply { isAccessible = true; set(manager, future) }
    }

    private suspend fun stopScope(manager: PackageManager) {
        val scope = PackageManager::class.java.getDeclaredField("initializationScope")
            .apply { isAccessible = true }.get(manager) as CoroutineScope
        scope.coroutineContext[Job]!!.cancelAndJoin()
    }
}
