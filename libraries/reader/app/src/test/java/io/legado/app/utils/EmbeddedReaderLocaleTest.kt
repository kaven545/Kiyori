package io.legado.app.utils

import android.app.Application
import android.content.res.Configuration
import io.legado.app.R
import io.legado.app.support.ReaderRobolectricTestRunner
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 英文默认与中文限定资源必须真实解析，不能靠重复英文目录或关闭缺译检查。 */
@RunWith(ReaderRobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class EmbeddedReaderLocaleTest {
    @Test fun englishAndUnsupportedLocalesUseEnglishDefaults() {
        for (locale in listOf("en", "de")) {
            assertEquals("Access Kiyori Reader data", permissionLabel(locale))
        }
    }

    @Test fun simplifiedChineseUsesTheChineseResource() {
        assertEquals("访问 Kiyori 阅读数据", permissionLabel("zh-CN"))
    }

    @Test fun traditionalChineseKeepsItsOwnTranslation() {
        assertEquals("存取 Kiyori 閱讀資料", permissionLabel("zh-TW"))
    }

    private fun permissionLabel(languageTag: String): String {
        val app = RuntimeEnvironment.getApplication()
        val configuration = Configuration(app.resources.configuration).apply {
            setLocale(Locale.forLanguageTag(languageTag))
        }
        return app.createConfigurationContext(configuration)
            .getString(R.string.legado_md3_data_permission_label)
    }
}
