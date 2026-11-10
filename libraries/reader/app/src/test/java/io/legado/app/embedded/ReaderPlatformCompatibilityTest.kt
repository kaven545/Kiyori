package io.legado.app.embedded

import android.app.Application
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import io.legado.app.support.ReaderRobolectricTestRunner as RobolectricTestRunner
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.shader.isRenderEffectSupported

/** 原版 Manifest 的 blur 兼容声明必须与实际能力检测一起保留。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class)
class ReaderPlatformCompatibilityTest {
    @Test @Config(sdk = [26, 28, 30])
    fun olderAndroidDoesNotEnterUnsupportedBlurOrShader() {
        assertFalse(isRenderEffectSupported())
        assertFalse(isRuntimeShaderSupported())
    }

    @Test @Config(sdk = [32])
    fun android12DoesNotEnterAndroid13RuntimeShaders() {
        assertFalse(isRuntimeShaderSupported())
    }
}
