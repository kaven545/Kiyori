package com.kiyori.ui.components

import android.app.Application
import android.os.Build
import com.ai.assistance.operit.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipFile
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry

/** 分层主题在旧系统、浅深色及 API27 导航栏限定资源间都必须保留完整语义色。 */
@RunWith(KiyoriReaderThemeTestRunner::class)
@Config(application = Application::class, sdk = [26, 27, 35])
class KiyoriReaderThemeCompatibilityTest {
    @Test fun versionQualifiedNavigationBarsKeepBothColorSchemes() {
        for (dark in listOf(false, true)) {
            RuntimeEnvironment.setQualifiers(if (dark) "night" else "notnight")
            val theme = RuntimeEnvironment.getApplication().resources.newTheme().apply {
                applyStyle(R.style.KiyoriReaderTheme, true)
            }
            val colors = theme.obtainStyledAttributes(intArrayOf(
                androidx.appcompat.R.attr.colorPrimary,
                android.R.attr.windowLightStatusBar,
            ))
            try {
                assertEquals(if (dark) 0xff90caf9.toInt() else 0xff256db0.toInt(), colors.getColor(0, 0))
                assertEquals(!dark, colors.getBoolean(1, dark))
            } finally { colors.recycle() }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                val navigation = theme.obtainStyledAttributes(intArrayOf(android.R.attr.windowLightNavigationBar))
                try { assertEquals(!dark, navigation.getBoolean(0, dark)) }
                finally { navigation.recycle() }
            } else {
                val navigation = theme.obtainStyledAttributes(intArrayOf(android.R.attr.windowLightNavigationBar))
                try { assertFalse(navigation.hasValue(0)) } finally { navigation.recycle() }
            }
        }
    }
}

/**
 * Robolectric 4.18 的 API26/27 _FileAsset.close 尚未实现，读取 STORED Manifest 后会先于测试抛错。
 * 生产包的 XML 不压缩策略服务于其他资产，不能为测试改变；此夹具只重压缩 Manifest，
 * 资源/资产原始压缩流全部保留，仍在真实 API 沙箱运行所有浅深色和版本限定断言。
 */
class KiyoriReaderThemeTestRunner(testClass: Class<*>) : RobolectricTestRunner(testClass) {
    override fun getBuildSystemApiProperties(): Properties = super.getBuildSystemApiProperties().apply {
        val original = Path.of(checkNotNull(getProperty("android_resource_apk")))
        setProperty("android_resource_apk", fixtureApks.computeIfAbsent(original) { source ->
            val target = Files.createTempFile("kiyori-reader-theme-", ".ap_")
            target.toFile().deleteOnExit()
            ZipFile.builder().setPath(source).get().use { input ->
                ZipArchiveOutputStream(target.toFile()).use { output ->
                    input.entries.asSequence().forEach { entry ->
                        if (entry.name == "AndroidManifest.xml") {
                            val bytes = input.getInputStream(entry).use { it.readBytes() }
                            val compressed = ZipArchiveEntry(entry.name).apply {
                                method = ZipEntry.DEFLATED
                                size = bytes.size.toLong()
                                crc = entry.crc
                            }
                            output.putArchiveEntry(compressed)
                            output.write(bytes)
                            output.closeArchiveEntry()
                        } else {
                            input.getRawInputStream(entry).use { raw ->
                                output.addRawArchiveEntry(ZipArchiveEntry(entry), raw)
                            }
                        }
                    }
                }
                ZipFile.builder().setPath(target).get().use { copied ->
                    check(input.entries.asSequence().map { it.name }.toList() ==
                        copied.entries.asSequence().map { it.name }.toList())
                    input.entries.asSequence().forEach { entry ->
                        val actual = checkNotNull(copied.getEntry(entry.name))
                        check(actual.size == entry.size && actual.crc == entry.crc)
                    }
                    check(copied.getEntry("AndroidManifest.xml").method == ZipEntry.DEFLATED)
                    check(input.getInputStream(input.getEntry("AndroidManifest.xml")).use { it.readBytes() }
                        .contentEquals(copied.getInputStream(copied.getEntry("AndroidManifest.xml")).use { it.readBytes() }))
                }
            }
            target
        }.toString())
    }

    companion object {
        private val fixtureApks = ConcurrentHashMap<Path, Path>()
    }
}
