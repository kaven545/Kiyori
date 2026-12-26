package com.kiyori.design.theme

import android.app.Application
import android.content.Intent
import com.kiyori.integration.reading.readerHostAppearanceToSnapshot
import io.legado.app.embedded.ReaderDesign
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35], application = Application::class)
class ToolAppearanceRevisionTest {

    @After
    fun tearDown() {
        ReaderDesign.resetHostAppearanceForTest()
        ToolAppearanceCoordinator.ProcessInstance.resetForTest()
    }

    @Test
    fun revisionMatrixAndFontOnly() {
        val base0 = KiyoriCrossProcessAppearanceSnapshot(revision = 0L, darkTheme = false)
        val diff0 = base0.copy(darkTheme = true)
        val rev5 = base0.copy(revision = 5L, accentPresetId = "mist")
        val rev4 = base0.copy(revision = 4L, accentPresetId = "forest")
        val revNeg = base0.copy(revision = -1L)
        val rev5Same = rev5.copy()
        val rev5PackChanged = rev5.copy(activeThemePackId = "user-pack-a", themePackFingerprint = "fp-a")
        val rev5FontOnly = rev5.copy(
            useCustomFont = true,
            fontType = "file",
            customFontPath = "/fonts/book.ttf",
            customFontFingerprint = "1234:5678",
        )

        // 初始 null 接受非负，拒绝负数
        assertTrue(acceptToolSnapshot(null, base0))
        assertFalse(acceptToolSnapshot(null, revNeg))
        // 0→0 不同内容接收，相同去重
        assertTrue(acceptToolSnapshot(base0, diff0))
        assertFalse(acceptToolSnapshot(base0, base0.copy()))
        // 0→5 接收；5→0 / 5→4 拒绝；5→5 同内容去重
        assertTrue(acceptToolSnapshot(base0, rev5))
        assertFalse(acceptToolSnapshot(rev5, base0))
        assertFalse(acceptToolSnapshot(rev5, rev4))
        assertFalse(acceptToolSnapshot(rev5, rev5Same))
        // 5→5 同修订包变化或仅字体变化均准入
        assertTrue(acceptToolSnapshot(rev5, rev5PackChanged))
        assertTrue(acceptToolSnapshot(rev5, rev5FontOnly))

        // 重组重放相同 launchIdentity 的初始 Intent 不得覆盖已接收的更新广播；新 singleTop Intent 才重新仲裁
        val dispatcher = StandardTestDispatcher()
        val coordinator = ToolAppearanceCoordinator(ioDispatcher = dispatcher, mainDispatcher = dispatcher, defaultDispatcher = dispatcher)
        try {
            val launchIntent = rev5.toIntent()
            val launchId = System.identityHashCode(launchIntent)
            assertTrue(coordinator.acceptIntent(launchIntent, launchIdentity = launchId))
            assertTrue(coordinator.acceptSnapshot(rev5.copy(revision = 7L, darkTheme = true)))
            assertFalse(coordinator.acceptIntent(launchIntent, launchIdentity = launchId))
            assertEquals(7L, coordinator.snapshot.value?.revision)

            val newSingleTop = rev5.copy(revision = 8L, darkTheme = false).toIntent()
            assertTrue(coordinator.acceptIntent(newSingleTop, launchIdentity = System.identityHashCode(newSingleTop)))
            assertEquals(8L, coordinator.snapshot.value?.revision)
        } finally {
            coordinator.close()
        }
    }

    @Test
    fun lateAThenBThenACannotPublish() {
        val dispatcher = StandardTestDispatcher()
        runTest(dispatcher) {
            val gates = mutableMapOf<Int, CompletableDeferred<Result<ToolAppearanceFrame>>>()
            var callIndex = 0
            val coordinator = ToolAppearanceCoordinator(
                ioDispatcher = dispatcher,
                mainDispatcher = dispatcher,
                defaultDispatcher = dispatcher,
                frameAssembler = { key ->
                    val idx = ++callIndex
                    val gate = CompletableDeferred<Result<ToolAppearanceFrame>>()
                    gates[idx] = gate
                    gate.await()
                },
            )
            try {
                val keyA = ToolAppearanceKey(
                    snapshot = KiyoriCrossProcessAppearanceSnapshot(revision = 1L, activeThemePackId = "user-a"),
                    dark = false,
                )
                val keyB = ToolAppearanceKey(
                    snapshot = KiyoriCrossProcessAppearanceSnapshot(revision = 2L, activeThemePackId = "user-b"),
                    dark = true,
                )

                fun fakeFrame(key: ToolAppearanceKey, tag: String): ToolAppearanceFrame =
                    ToolAppearanceFrame(
                        key = key,
                        resolved = resolveKiyoriAppearance(key.snapshot.toGlobalAppearanceConfig(), key.dark, null),
                        typography = KiyoriTypography,
                        resolvedPackFingerprint = tag,
                    )

                // A → B → A（依靠 serial 区分第一次 A 与第二次 A）
                coordinator.request(keyA)
                advanceUntilIdle()
                coordinator.request(keyB)
                advanceUntilIdle()
                coordinator.request(keyA, revalidate = true)
                advanceUntilIdle()
                assertEquals(3, callIndex)

                // 旧 B 晚到失败，不得把状态改写成 Failed
                gates[2]!!.complete(Result.failure(IllegalStateException("pack-missing")))
                advanceUntilIdle()
                assertTrue(coordinator.state.value is ToolAppearanceState.Loading)

                // 旧 A1 晚到成功，不得提前发布过期指纹
                gates[1]!!.complete(Result.success(fakeFrame(keyA, "stale-A1")))
                advanceUntilIdle()
                assertTrue(coordinator.state.value is ToolAppearanceState.Loading)

                // 只有最新 A2 成功发布
                gates[3]!!.complete(Result.success(fakeFrame(keyA, "fresh-A2")))
                advanceUntilIdle()
                val ready = coordinator.state.value as ToolAppearanceState.Ready
                assertEquals("fresh-A2", ready.frame.resolvedPackFingerprint)
            } finally {
                coordinator.close()
            }
        }
    }

    @Test
    fun oneFrameFeedsEveryConsumer() {
        // 1. 纯内存快速路径：零磁盘访问，同步就绪
        val dispatcher = StandardTestDispatcher()
        val coordinator = ToolAppearanceCoordinator(ioDispatcher = dispatcher, mainDispatcher = dispatcher, defaultDispatcher = dispatcher)
        try {
            val pureSnapshot = KiyoriCrossProcessAppearanceSnapshot(
                revision = 3L,
                darkTheme = true,
                accentPresetId = "forest",
                liquidGlassOpacityPercent = 66,
                liquidGlassBlurDp = 21f,
                liquidGlassRefractionHeightDp = 24f,
                liquidGlassRefractionAmountDp = 30f,
                liquidGlassDepthEffect = false,
                liquidGlassChromaticAberration = false,
                liquidGlassReduceInPowerSave = false,
            )
            val key = ToolAppearanceKey(pureSnapshot, dark = true)
            assertTrue(coordinator.isPureMemoryKey(key))
            coordinator.request(key)
            val ready = coordinator.state.value as ToolAppearanceState.Ready
            assertEquals(key, ready.frame.key)

            // 2. 跨模块等价向量：宿主协议 Intent 经 ReaderDesignOwner 接收后还原出的 Snapshot 与宿主完全一致
            val intent: Intent = pureSnapshot.toIntent()
            val readerAppearance = ReaderDesign.acceptHostAppearance(intent)
            val roundTripped = readerHostAppearanceToSnapshot(darkTheme = true, appearance = readerAppearance)
            assertEquals(pureSnapshot.revision, roundTripped.revision)
            assertEquals(pureSnapshot.liquidGlassEnabled, roundTripped.liquidGlassEnabled)
            assertEquals(pureSnapshot.liquidGlassPresetId, roundTripped.liquidGlassPresetId)
            assertEquals(pureSnapshot.liquidGlassOpacityPercent, roundTripped.liquidGlassOpacityPercent)
            assertEquals(pureSnapshot.liquidGlassBlurDp, roundTripped.liquidGlassBlurDp, 0.001f)
            assertEquals(pureSnapshot.liquidGlassRefractionHeightDp, roundTripped.liquidGlassRefractionHeightDp, 0.001f)
            assertEquals(pureSnapshot.liquidGlassRefractionAmountDp, roundTripped.liquidGlassRefractionAmountDp, 0.001f)
            assertEquals(pureSnapshot.liquidGlassDepthEffect, roundTripped.liquidGlassDepthEffect)
            assertEquals(pureSnapshot.liquidGlassChromaticAberration, roundTripped.liquidGlassChromaticAberration)
            assertEquals(pureSnapshot.liquidGlassReduceInPowerSave, roundTripped.liquidGlassReduceInPowerSave)
        } finally {
            coordinator.close()
        }
    }
}
