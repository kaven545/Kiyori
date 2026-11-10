package io.legado.app.embedded

import android.app.Application
import io.noties.markwon.Markwon
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.html.HtmlPlugin
import io.noties.markwon.image.glide.GlideImagesPlugin
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import io.legado.app.support.ReaderRobolectricTestRunner as RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 原版 Markwon/解析器隔离后，实际执行全部原版插件的解析与渲染路径。 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class, sdk = [35])
class ReaderMarkdownCompatibilityTest {
    @Test fun upstreamPluginsRenderWithIsolatedCommonMark() {
        val app = RuntimeEnvironment.getApplication()
        val markwon = Markwon.builder(app)
            .usePlugin(GlideImagesPlugin.create(app))
            .usePlugin(HtmlPlugin.create())
            .usePlugin(TablePlugin.create(app))
            .build()
        val result = markwon.toMarkdown("""
            # 阅读更新

            > 原版 **强调** 与 [链接](https://example.invalid)

            | 小说 | 漫画 |
            | --- | --- |
            | TXT | EPUB |

            <b>HTML 标题</b>

            ```kotlin
            val chapter = 1
            ```
        """.trimIndent())
        listOf("阅读更新", "原版", "强调", "HTML 标题", "val chapter = 1").forEach {
            assertTrue("Markdown 丢失内容：$it", result.toString().contains(it))
        }
        assertTrue("插件应生成真实文本 span", result.getSpans(0, result.length, Any::class.java).isNotEmpty())
    }
}
