package com.kiyori.feature.anime

import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.kiyori.ui.components.LocalIsCurrentScreen
import com.kiyori.app.ai.screens.Screen
import com.kiyori.app.ai.screens.ScreenRouteRegistry
import com.kiyori.feature.toolbox.ToolboxCategory
import com.kiyori.feature.toolbox.buildToolboxCatalog
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.resolveKiyoriColorScheme
import com.kiyori.app.ai.shell.KiyoriNetworkProxySettingsPage
import com.kiyori.platform.network.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28], qualifiers = "zh-rCN", application = Application::class)
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AnimeScreenTest {
    @Before fun initializeHostFileSystems() {
        // Config.NONE 的纯布局宿主不加载 APK assets；显式挂载真实源码资产，禁止伪造内置源。
        val assetRoot = sequenceOf(java.io.File("src/main/assets"),java.io.File("apps/android/src/main/assets")).first { java.io.File(it,"anime/kazumi-rules/snapshot.json").isFile }
        val application = org.robolectric.RuntimeEnvironment.getApplication()
        val archive = java.io.File(application.cacheDir,"anime-test-assets.apk")
        java.util.zip.ZipOutputStream(archive.outputStream()).use { zip ->
            java.io.File(assetRoot,"anime/kazumi-rules").walkTopDown().filter { it.isFile }.forEach { file ->
                zip.putNextEntry(java.util.zip.ZipEntry("assets/" + file.relativeTo(assetRoot).invariantSeparatorsPath))
                file.inputStream().use { it.copyTo(zip) }; zip.closeEntry()
            }
        }
        val addAsset = android.content.res.AssetManager::class.java.getDeclaredMethod("addAssetPath",String::class.java).apply { isAccessible = true }
        assertTrue("无法挂载番剧真实 assets",(addAsset.invoke(application.assets,archive.absolutePath) as Int) != 0)
        val thread = Thread.currentThread()
        val previous = thread.contextClassLoader
        try {
            thread.contextClassLoader = Class.forName("org.apache.sshd.sftp.client.fs.SftpFileSystemProvider", false,
                ClassLoader.getSystemClassLoader()).classLoader
            java.nio.file.spi.FileSystemProvider.installedProviders()
        } finally { thread.contextClassLoader = previous }
    }

    @Test fun separateRouteAppearsInContentWithoutReplacingBilibili() {
        val context = Mockito.mock(Context::class.java)
        Mockito.`when`(context.getString(Mockito.anyInt())).thenReturn("fixture")
        val entries = ScreenRouteRegistry.toolboxEntries(context)
        assertEquals("native.anime", entries.single { it.entryId == "toolbox.anime" }.routeId)
        assertSame(Screen.Anime, ScreenRouteRegistry.buildScreen("native.anime", emptyMap()))
        assertTrue(Screen.Anime.usesEmbeddedSettingsTopBar)
        val item = buildToolboxCatalog(entries).single { it.id == "toolbox.anime" }
        assertEquals("番剧", item.title)
        assertEquals(ToolboxCategory.CONTENT, item.category)
        assertTrue(item.matches("Kazumi"))
        assertEquals(1, entries.count { it.entryId == "toolbox.bilibili" })
        assertSame(Screen.BilibiliBangumi, ScreenRouteRegistry.buildScreen("native.bilibili_bangumi", emptyMap()))
    }

    @Test fun tabsKeepSelectionAndSubpageBackReturnsToOrigin() {
        host().use { ui ->
            ui.click("时间表")
            ui.click("周一")
            ui.click("追番")
            ui.click("想看 (0)")
            ui.click("我的")
            ui.click("历史记录")
            assertFalse(ui.hasTab())
            ui.back()
            assertTrue(ui.texts().contains("登录 Bangumi"))
            assertTrue(ui.selected("我的"))
            ui.click("追番")
            assertTrue(ui.selected("想看 (0)"))
            ui.click("时间表")
            assertTrue(ui.selected("周一"))
            ui.back()
            assertEquals(1, ui.exits)
        }
    }

    @Test fun searchSubmitsKeywordAndBackRestoresTab() {
        host().use { ui ->
            ui.click("搜索番剧")
            assertTrue(ui.texts().contains("搜索历史"))
            listOf("热度排序","以图搜番","全部题材","全部年份","全部评分","全部星期","隐藏看过","隐藏抛弃").forEach { assertFalse(ui.texts().contains(it)) }
            assertFalse(ui.texts().any { it.contains("输入名称开始搜索") })
            val field = ui.nodes().single { it.config.getOrNull(SemanticsActions.SetText) != null }
            field.config[SemanticsActions.SetText].action!!.invoke(androidx.compose.ui.text.AnnotatedString("葬送的芙莉莲"))
            ui.settle()
            ui.click("搜索番剧")
            assertTrue(ui.texts().contains("搜索结果：0部番剧"))
            assertFalse(ui.texts().contains("搜索历史"))
            ui.click("筛选番剧"); assertTrue(ui.texts().contains("全部月份")); assertTrue(ui.texts().contains("全部星期"))
            ui.click("日常"); ui.click("原创"); assertTrue(ui.selected("日常")); assertTrue(ui.selected("原创"))
            ui.click("应用")
            ui.click("筛选番剧"); assertTrue(ui.selected("日常")); assertTrue(ui.selected("原创"))
            ui.click("日常"); ui.click("关闭筛选")
            ui.click("筛选番剧"); assertTrue(ui.selected("日常"))
            ui.click("重置"); ui.click("应用")
            ui.back()
            assertTrue(ui.selected("索引"))
        }
    }

    @Test fun backgroundScreenDoesNotHandleSystemBack() {
        host(active = false).use { ui ->
            ui.back()
            assertEquals(0, ui.exits)
        }
    }

    @Test fun sharedBrowserHistorySupportsEditRollbackDoneAndClearConfirmation() {
        pageHost().use { ui ->
            var searches by androidx.compose.runtime.mutableStateOf(mapOf("奇幻" to 3L,"日常" to 2L,"原创" to 1L))
            var opened = ""; var removed = emptySet<String>()
            ui.view.setContent { CompositionLocalProvider(LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) { AnimeSearchHistory(AnimeLibraryState(searches = searches,loading = false),
                    { opened = it },{ removed = it; searches = searches - it }) }
            } }
            ui.settle(); ui.screenshot("anime-browser-shared-history-tags"); ui.click("奇幻"); assertEquals("奇幻",opened)
            ui.click("编辑搜索历史"); ui.screenshot("anime-browser-shared-history-edit"); ui.click("奇幻"); assertEquals(3,searches.size)
            ui.back(); assertTrue(ui.texts().contains("奇幻")); assertEquals(3,searches.size)
            ui.click("编辑搜索历史"); ui.click("奇幻"); ui.click("完成"); assertEquals(1,removed.size); assertEquals(2,searches.size)
            ui.click("编辑搜索历史"); ui.click("清空"); assertEquals(2,searches.size); ui.click("取消"); assertEquals(2,searches.size)
            ui.click("清空"); ui.click("确认清空"); assertTrue(searches.isEmpty())
            ui.screenshot("anime-browser-shared-history-empty")
        }
    }

    @Test fun watchDrawerOpensImmediatelyAndShowsIndependentSourceStatuses() {
        for(dark in listOf(false,true)) for(font in listOf(1f,2f)) pageHost(width = if(font == 2f) 320 else 390,font = font).use { ui ->
            var queries = 0; var retried = ""; var closed = 0
            val first = AnimeRule.parse(org.json.JSONObject("""{"name":"来源一","api":"8","baseURL":"https://example.org","searchURL":"https://example.org?q=@keyword","searchList":"//li","searchName":"//a","searchResult":"//a","chapterRoads":"//ul","chapterResult":"//a"}"""))
            val second = AnimeRule.parse(first.json.put("name","来源二"))
            ui.view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,font),LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                KiyoriTheme(colorScheme = resolveKiyoriColorScheme(dark)) { Surface(Modifier.fillMaxSize()) {
                    AnimeDetail(AnimeSubject(11,"测试番剧"),emptyList(),emptyList(),null,AnimeLibraryState(loading = false),listOf(first,second),"all",{},"测试番剧",{},
                        listOf(AnimeSourceItem("第一部","/1",first.key)),null,0,{},onCollect = {},onSearch = { queries++ },onSource = {},onPlay = {},onDownload = {},onRelated = {},onRules = {},
                        sourceStatuses = mapOf(first.key to "1 个结果",second.key to "检索中…"),onRetrySource = { retried = it },onCloseWatch = { closed++ })
                } }
            } }
            ui.settle(); ui.click("开始观看"); assertEquals(1,queries)
            assertTrue(ui.texts().contains("播放来源")); assertFalse(ui.texts().contains("正在处理，请稍候")); assertTrue(ui.texts().contains("第一部"))
            ui.click("重试来源一"); assertEquals(first.key,retried)
            ui.assertNoVerticalTextOverflow(); ui.screenshot("anime-source-groups-${dark}-${font}x")
            ui.back(); assertEquals(1,closed); ui.awaitNoText("播放来源")
        }
    }

    @Test fun watchLongErrorsKeepNamesReadableAndEpisodeBackRetainsResults() {
        for(dark in listOf(false,true)) pageHost(width=320,font=2f).use { ui ->
            val r=AnimeRule.parse(org.json.JSONObject("""{"name":"1ANI","api":"8","baseURL":"https://example.org/","searchURL":"https://example.org?q=@keyword","searchList":"//li","searchName":"//a","searchResult":"//a","chapterRoads":"//ul","chapterResult":"//a"}"""))
            var roads by mutableStateOf<List<AnimeRoad>?>(null)
            var opened=""; var queries=0
            ui.view.setContent { CompositionLocalProvider(LocalResources provides ui.resources,LocalContext provides ui.resourceContext,LocalDensity provides Density(1f,2f)) {
                KiyoriTheme(colorScheme=resolveKiyoriColorScheme(dark)) {
                    AnimeDetail(AnimeSubject(11,"测试番剧"),emptyList(),emptyList(),null,AnimeLibraryState(loading=false),listOf(r),r.key,{},"测试番剧",{},
                        listOf(AnimeSourceItem("有效结果","/1",r.key)),roads,0,{},onCollect={},onSearch={ queries++ },
                        onSource={ roads=listOf(AnimeRoad("高清线路",listOf(AnimeEpisode("第1集","https://example.org/1")))) },onPlay={},onDownload={},onRelated={},onRules={},
                        sourceStatuses=mapOf(r.key to "检索失败：番剧网络请求失败，请检查网络或应用代理，完整错误信息不能挤压来源名称"),
                        onSourcesBack={ roads=null },onEpisodeWeb={ opened=it.toString() },
                        topBar={ com.kiyori.feature.bilibili.BiliTopBar("测试顶栏",{}) {} })
                }
            } }
            ui.settle(); ui.click("开始观看"); ui.assertNoVerticalTextOverflow()
            assertTrue(ui.texts().contains("1ANI")); assertTrue(ui.texts().contains("检索失败"))
            ui.screenshot("anime-source-long-error-${dark}-2x")
            ui.click("展开 / 收起"); ui.screenshot("anime-source-expanded-${dark}-2x")
            val header=ui.nodes().first { it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { t -> t.text == "播放来源" } }.boundsInRoot
            val top=ui.nodes().first { it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { t -> t.text == "测试顶栏" } }.boundsInRoot
            assertTrue("展开抽屉应覆盖原顶栏范围",header.top < top.bottom)
            ui.click("有效结果"); ui.assertNoVerticalTextOverflow(); ui.screenshot("anime-episodes-compact-${dark}-2x")
            ui.click("打开第1集网页"); assertEquals("0",opened)
            ui.back(); ui.awaitText("播放来源"); assertEquals(1,queries); assertTrue(ui.texts().contains("有效结果"))
        }
    }

    @Test fun watchSearchPublishesFastSourceWhileAnotherSourceIsStillPending() {
        val server = okhttp3.mockwebserver.MockWebServer(); server.start()
        val slowRequested = java.util.concurrent.CountDownLatch(1)
        val releaseSlow = java.util.concurrent.atomic.AtomicReference(java.util.concurrent.CountDownLatch(1))
        val fastRequests = java.util.concurrent.atomic.AtomicInteger()
        try {
            server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): okhttp3.mockwebserver.MockResponse {
                    val path = request.requestUrl!!.encodedPath
                    val body = when {
                        path == "/slow" -> { slowRequested.countDown(); releaseSlow.get().await(5,java.util.concurrent.TimeUnit.SECONDS); "<ul><li><a href='/slow-detail'>慢源结果</a></li></ul>" }
                        path == "/fast" -> { fastRequests.incrementAndGet(); "<ul><li><a href='/fast-detail'>快源结果</a></li></ul>" }
                        path == "/v0/subjects/11" -> """{"id":11,"name":"并行测试番剧"}"""
                        path == "/v0/subjects/11/persons" || path == "/v0/subjects/11/characters" || path == "/v0/subjects/11/subjects" -> "[]"
                        path == "/v0/episodes" -> """{"data":[],"total":0}"""
                        else -> """{"data":[{"id":11,"name":"并行测试番剧"}],"total":1}"""
                    }
                    return okhttp3.mockwebserver.MockResponse().setBody(body)
                }
            }
            val network = AnimeNetwork(okhttp3.OkHttpClient.Builder().addInterceptor { chain -> chain.proceed(chain.request().newBuilder()
                .url(server.url(chain.request().url.encodedPath + "?" + chain.request().url.encodedQuery.orEmpty())).build()) }.build())
            host(offline = false,network = network).use { ui ->
                ui.awaitText("并行测试番剧")
                val base = server.url("/").toString()
                fun rule(name: String,path: String) = AnimeRule.parse(org.json.JSONObject("""{"name":"$name","api":"8","baseURL":"$base","searchURL":"${base}$path?q=@keyword","searchList":"//li","searchName":"//a","searchResult":"//a","chapterRoads":"//ul","chapterResult":"//a"}"""))
                val repo = AnimeRepository.getInstance(ui.activity)
                runBlocking { repo.update { it.copy(rules = listOf(rule("快来源","fast"),rule("慢来源","slow")),disabled = emptySet()) } }
                ui.settle(); ui.click("并行测试番剧"); ui.click("开始观看")
                ui.awaitText("快源结果"); assertTrue(slowRequested.await(1,java.util.concurrent.TimeUnit.SECONDS))
                assertTrue(ui.texts().any { it.contains("检索中 1/2") }); assertFalse(ui.texts().contains("正在处理，请稍候"))
                ui.screenshot("anime-real-parallel-source-search")
                ui.click("关闭播放来源"); releaseSlow.get().countDown(); ui.awaitNoText("播放来源")
                // 每轮都保留同样的快慢条件；已释放的旧 latch 会让第二轮慢源抢先展开，
                // 从而把正确的到达顺序误报为快源没有发布。
                releaseSlow.set(java.util.concurrent.CountDownLatch(1))
                ui.click("开始观看"); ui.awaitText("快源结果")
                assertEquals("重开必须重新检索，不能仅展示旧结果",2,fastRequests.get())
                ui.click("关闭播放来源"); releaseSlow.get().countDown()
            }
        } finally { releaseSlow.get().countDown(); server.shutdown() }
    }

    @Test fun rootChromeHasOrderedFourActionsAndFiveTabs() {
        host().use { ui ->
            val actions = listOf("搜索番剧","历史记录","离线下载","刷新").map { label ->
                ui.nodes().single { it.config.getOrNull(SemanticsActions.OnClick) != null && ui.containsLabel(it,label) }.boundsInRoot
            }
            actions.forEach { assertEquals(48f,it.width,.1f); assertEquals(48f,it.height,.1f) }
            assertTrue(actions.zipWithNext().all { (a,b) -> a.left < b.left })
            val tabs = ui.nodes().filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }.sortedBy { it.boundsInRoot.left }
            assertEquals(listOf("索引","时间表","追番","规则","我的"),tabs.map { node -> AnimeTab.entries.single { ui.containsLabel(node,it.label) }.label })
            assertFalse(ui.texts().contains("热门番组")); assertFalse(ui.texts().contains("规则管理"))
            ui.click("评分排序"); assertTrue(ui.selected("评分排序"))
            ui.click("更多筛选")
            assertTrue(ui.texts().contains("全部月份")); assertTrue(ui.texts().contains("全部星期"))
            // 外层 HorizontalPager 也暴露横向滚动语义，只有离月份选项最近的 LazyRow 应接收滚动。
            fun filterRow(anchor: String) = generateSequence(ui.nodes().single { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == anchor }
            }) { it.parent }.first { it.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) != null }
            val monthRow = filterRow("全部月份")
            for(month in 1..12) {
                repeat(4) {
                    if(!ui.texts().contains("${month}月")) {
                        assertTrue(monthRow.config[SemanticsActions.ScrollBy].action!!.invoke(100f,0f)); ui.settle()
                    }
                }
                assertTrue("缺少${month}月",ui.texts().contains("${month}月"))
            }
            ui.click("12月"); assertTrue(ui.selected("12月")); ui.screenshot("index-months-december")
            assertTrue(monthRow.config[SemanticsActions.ScrollBy].action!!.invoke(-5000f,0f)); ui.settle()
            ui.click("全部月份"); assertTrue(ui.selected("全部月份"))
            val positions = listOf("全部年份","全部月份","全部星期","全部评分").map { label ->
                ui.nodes().single { it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == label } }.boundsInRoot.top
            }
            assertTrue(positions.zipWithNext().all { (a,b) -> a < b })
            ui.click("全部评分"); assertTrue(ui.selected("全部评分"))
            ui.click("4月"); assertTrue(ui.selected("4月")); ui.click("收起更多"); ui.click("更多筛选"); assertTrue(ui.selected("4月"))
            ui.click("1月"); assertTrue(ui.selected("4月")); assertTrue(ui.selected("1月"))
            ui.click("4月"); assertFalse(ui.selected("4月")); assertTrue(ui.selected("1月"))
            ui.click("全部月份"); assertTrue(ui.selected("全部月份")); assertFalse(ui.selected("1月"))
            ui.click("日常"); ui.click("原创"); assertTrue(ui.selected("日常")); assertTrue(ui.selected("原创")); assertFalse(ui.selected("全部题材"))
            ui.click("日常"); assertFalse(ui.selected("日常")); assertTrue(ui.selected("原创")); ui.click("全部题材"); assertTrue(ui.selected("全部题材"))
            // Pager 预加载的时间表也有周一、周二，点击和选中态必须来自索引的同一筛选行。
            fun weekday(label: String) = filterRow("全部星期").children.single { ui.containsLabel(it, label) }
            fun clickWeekday(label: String) {
                assertTrue(weekday(label).config[SemanticsActions.OnClick].action!!.invoke())
                ui.settle()
            }
            clickWeekday("周一")
            clickWeekday("周二")
            assertTrue(weekday("周一").config[SemanticsProperties.Selected])
            assertTrue(weekday("周二").config[SemanticsProperties.Selected])
            clickWeekday("全部星期")
            assertTrue(weekday("全部星期").config[SemanticsProperties.Selected])
            assertFalse(weekday("周一").config[SemanticsProperties.Selected])
            ui.screenshot("index-multi-select-expanded")
        }
    }

    @Test fun ruleRootOpensSourcesAndSourceSearchNeverRequestsBangumi() {
        val server = okhttp3.mockwebserver.MockWebServer(); server.start()
        try {
            val base = server.url("/").toString()
            val rule = AnimeRule.parse(org.json.JSONObject("""{"name":"独立测试来源","api":"8","baseURL":"$base","searchURL":"${base}search?q=@keyword","searchList":"//li","searchName":"//a","searchResult":"//a","chapterRoads":"//ul","chapterResult":"//a"}"""))
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("<ul><li><a href='/detail/7'>站点独有动画</a></li></ul>"))
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("<ul><a href='/episode/1.mp4'>第一集</a></ul>"))
            val requests = java.util.concurrent.CopyOnWriteArrayList<String>()
            val network = AnimeNetwork(okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
                requests += chain.request().url.toString(); chain.proceed(chain.request())
            }.build())
            for(dark in listOf(false,true)) pageHost(width = 320,font = 2f).use { ui ->
                var opened: AnimeRule? = null
                ui.view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,2f),LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                    KiyoriTheme(colorScheme = resolveKiyoriColorScheme(dark)) { Surface(Modifier.fillMaxSize()) {
                        AnimeRulesPage(AnimeLibraryState(rules = listOf(rule),loading = false),{ opened = it },{})
                    } }
                } }
                ui.settle(); ui.click(rule.name); assertSame(rule,opened)
                assertFalse(ui.texts().contains("编辑")); ui.assertNoVerticalTextOverflow(); ui.screenshot("sources-${dark}-2.0x")
            }
            pageHost().use { ui ->
                ui.view.setContent { CompositionLocalProvider(LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                    KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                        AnimeSourcePage(rule,AnimeLibraryState(rules = listOf(rule),loading = false),AnimeRepository.getInstance(ui.activity),network) { ui.exits++ }
                    }
                } }
                ui.settle()
                val field = ui.nodes().single { it.config.getOrNull(SemanticsActions.SetText) != null }
                field.config[SemanticsActions.SetText].action!!.invoke(androidx.compose.ui.text.AnnotatedString("站点独有动画")); ui.settle(); ui.click("搜索此来源")
                ui.awaitText("站点独有动画"); ui.screenshot("source-search-results")
                ui.click("站点独有动画"); ui.awaitText("第一集"); ui.screenshot("source-episodes")
                assertEquals(2,requests.size); assertTrue(requests.all { it.startsWith(base) })
                ui.back(); assertTrue(ui.texts().contains("站点独有动画"))
                ui.back(); assertEquals(1,ui.exits)
            }
        } finally { server.shutdown() }
    }

    @Test fun renderRealPagesAtNarrowLargeTextAndLightDark() {
        for (dark in listOf(false, true)) for (font in listOf(1f, 2f)) {
            host(width = if (font == 2f) 320 else 390, font = font, dark = dark).use { ui ->
                AnimeTab.entries.forEach { tab ->
                    ui.click(tab.label)
                    assertTrue(ui.selected(tab.label))
                    ui.screenshot("${tab.name.lowercase()}-${if (dark) "dark" else "light"}-${font}x")
                    val tabs = ui.nodes().filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
                    assertEquals(5, tabs.size)
                    // 悬浮胶囊高 60dp，操作行上下各留 4dp。
                    tabs.forEach { assertEquals(52f, it.boundsInRoot.height, .1f) }
                    ui.assertNoVerticalTextOverflow()
                }
                ui.click("搜索番剧")
                ui.screenshot("search-${if (dark) "dark" else "light"}-${font}x")
                ui.assertNoVerticalTextOverflow()
                val field = ui.nodes().single { it.config.getOrNull(SemanticsActions.SetText) != null }
                field.config[SemanticsActions.SetText].action!!.invoke(androidx.compose.ui.text.AnnotatedString("芙莉莲")); ui.settle(); ui.click("搜索番剧")
                ui.assertNoVerticalTextOverflow(); ui.screenshot("anime-search-result-${dark}-${font}x")
                ui.click("筛选番剧"); ui.screenshot("anime-search-filter-${dark}-${font}x"); ui.assertNoVerticalTextOverflow()
                ui.back(); ui.awaitNoText("全部月份")
            }
        }
    }
    @Test fun duplicateRoadNamesRemainIndependentlySelectableInSourcePage() {
        val server = okhttp3.mockwebserver.MockWebServer(); server.start()
        try {
            val base = server.url("/").toString()
            val rule = AnimeRule.parse(org.json.JSONObject("""{"name":"giriGiriLove","api":"9","baseURL":"$base",
                "searchMode":"api","chapterMode":"api",
                "searchApiConfig":{"request":{"url":"${base}search"},"listPath":"$.items[*]","namePath":"$.name","sourcePath":"$.id"},
                "chapterApiConfig":{"request":{"url":"${base}detail/@source"},"format":"delimited","roadNamesPath":"$.names","roadEpisodesPath":"$.urls"}}"""))
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody(org.json.JSONObject()
                .put("names", "chs\$\$\$chs")
                .put("urls", "第一组\$/one\$\$\$第二组\$/two").toString()))
            var opened = ""
            pageHost().use { ui ->
                ui.view.setContent { CompositionLocalProvider(LocalResources provides ui.resources, LocalContext provides ui.resourceContext) {
                    KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                        AnimeSourcePage(rule, AnimeLibraryState(rules = listOf(rule), loading = false),
                            AnimeRepository.getInstance(ui.activity), AnimeNetwork(okhttp3.OkHttpClient()),
                            initialItem = AnimeSourceItem("测试番剧", "7", rule.key),
                            onOpenWeb = { _, url -> opened = url }) {}
                    }
                } }
                ui.awaitText("第一组")
                ui.click("chs · 线路2"); ui.awaitText("第二组")
                assertTrue(ui.selected("chs · 线路2")); assertFalse(ui.selected("chs · 线路1"))
                ui.click("打开第二组网页"); assertEquals("${base}two", opened)
                ui.click("chs · 线路1"); ui.awaitText("第一组")
                assertEquals(1, server.requestCount)
            }
        } finally { server.shutdown() }
    }

    @Test fun duplicateRoadNamesRemainIndependentlySelectableInWatchDrawer() {
        val roads = listOf(
            AnimeRoad("chs", listOf(AnimeEpisode("第一组", "https://example.org/one"))),
            AnimeRoad("chs", listOf(AnimeEpisode("第二组", "https://example.org/two"))),
        )
        var selected by mutableStateOf(0)
        var played: Pair<Int, Int>? = null
        pageHost(width = 320, font = 2f).use { ui ->
            ui.view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                    AnimeWatchContent(AnimeSubject(1, "测试番剧"), AnimeLibraryState(loading = false),
                        emptyList(), "giriGiriLove", {}, "", {}, null, roads, selected, { selected = it },
                        {}, {}, { played = selected to it }, {}, {}, {}, {}, {}, "fixture")
                }
            } }
            ui.settle()
            ui.click("chs · 线路2")
            assertEquals(1, selected)
            assertTrue(ui.selected("chs · 线路2")); assertFalse(ui.selected("chs · 线路1"))
            ui.click("播放第二组"); assertEquals(1 to 0, played)
            ui.click("chs · 线路1")
            ui.click("播放第一组"); assertEquals(0 to 0, played)
            ui.assertNoVerticalTextOverflow()
        }
    }

    @Test fun detailsRenderActualRoadsAndDispatchSelectedEpisodeActions() {
        val subject = AnimeSubject(1,"测试番剧 · 很长的标题",summary = "这是完整简介，验证详情布局和选集操作。",score = 8.6,episodes = 12)
        val rule = AnimeRule.parse(org.json.JSONObject("""{"name":"测试来源","api":"8","baseURL":"https://example.org","searchURL":"https://example.org?q=@keyword","searchList":"//li","searchName":"//a","searchResult":"//a","chapterRoads":"//ul","chapterResult":"//a"}"""))
        var played = -1; var downloaded = -1
        pageHost(width = 320,font = 2f).use { ui ->
            ui.view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,2f),LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                KiyoriTheme(colorScheme = resolveKiyoriColorScheme(true)) {
                    Surface(Modifier.fillMaxSize()) {
                    AnimeDetail(subject,emptyList(),emptyList(),null,AnimeLibraryState(loading = false),listOf(rule),rule.key,{},subject.name,{},null,
                        listOf(AnimeRoad("播放线路1",listOf(AnimeEpisode("第一集","https://example.org/1.mp4")))),0,{},
                        onCollect = {},onSearch = {},onSource = {},onPlay = { played = it },onDownload = { downloaded = it },onRelated = {},onRules = {})
                    }
                }
            } }
            ui.settle(); ui.click("开始观看"); ui.click("播放第一集"); assertEquals(0,played)
            ui.click("下载第一集"); assertEquals(0,downloaded)
            ui.assertNoVerticalTextOverflow(); ui.screenshot("detail-roads-dark-2.0x")
        }
    }
    @Test fun recommendationContentRendersRealGridWithLongChineseTitles() {
        val subjects = (1L..6L).map { AnimeSubject(it,"长标题番剧第${it}部用于检查窄屏卡片",score = 8.0) }
        for(dark in listOf(false,true)) for(font in listOf(1f,2f)) pageHost(width = if(font == 2f) 320 else 390,font = font).use { ui ->
            ui.view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,font)) {
                KiyoriTheme(colorScheme = resolveKiyoriColorScheme(dark)) { AnimeSubjectList(subjects,{},false,null,"",false,{}) }
            } }
            ui.settle(); ui.assertNoVerticalTextOverflow(); ui.screenshot("three-covers-${dark}-${font}x")
            ui.assertThreeCoverColumns(subjects)
            val title = ui.nodes().single { it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == subjects.first().name } }
            val layout = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            assertTrue(title.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layout))
            assertEquals(resolveKiyoriColorScheme(dark).onSurface,layout.single().layoutInput.style.color)
        }
    }
    @Test fun manualPagingUsesRawOffsetWhenResultIdsRepeat() {
        val server = okhttp3.mockwebserver.MockWebServer(); server.start()
        try {
            fun page(id: Long,name: String) = org.json.JSONObject().put("total",40).put("data",org.json.JSONArray((1..20).map { org.json.JSONObject().put("id",id).put("name",name) })).toString()
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody(page(21,"第一页")))
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody(page(22,"第二页")))
            val network = AnimeNetwork(okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().url(server.url(chain.request().url.encodedPath + "?" + chain.request().url.encodedQuery)).build())
            }.build())
            host(offline = false,network = network).use { ui ->
                ui.awaitText("第一页")
                assertEquals("去重后的短列表不能自动遍历所有页",1,server.requestCount)
                ui.click("加载更多")
                ui.awaitText("第二页")
                val first = server.takeRequest(2,java.util.concurrent.TimeUnit.SECONDS)!!
                val second = server.takeRequest(2,java.util.concurrent.TimeUnit.SECONDS)!!
                assertEquals("0",first.requestUrl!!.queryParameter("offset")); assertEquals("20",second.requestUrl!!.queryParameter("offset"))
                assertEquals(2,server.requestCount); assertFalse(ui.texts().contains("加载更多")); assertTrue(ui.texts().contains("第一页"))
            }
        } finally { server.shutdown() }
    }

    @Test fun paginationWaitsForBottomAndStopsOnErrorOrLoading() {
        var requested = 0
        val subjects = (1L..30L).map { AnimeSubject(it,"番剧$it") }
        pageHost(height = 400).use { ui ->
            val error = androidx.compose.runtime.mutableStateOf<String?>(null)
            val loading = androidx.compose.runtime.mutableStateOf(false)
            ui.view.setContent { KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                AnimeSubjectList(subjects,{},false,error.value,"",true,{ requested++ },loadingMore = loading.value)
            } }
            ui.settle(); assertEquals(0,requested)
            ui.scrollBy(5000f); assertEquals(1,requested)
            error.value = "网络失败"; ui.settle(); assertEquals(1,requested)
            assertTrue(ui.texts().contains("重试下一页"))
            ui.click("重试下一页"); assertEquals(2,requested)
            loading.value = true; error.value = null; ui.settle(); assertEquals(2,requested)
            loading.value = false; ui.settle(); assertEquals(3,requested)
        }
    }

    @Test fun detailsHaveIndependentTabsAndAutomaticComments() {
        val subject = AnimeSubject(11,"葬送的芙莉莲",originalName = "葬送のフリーレン",summary = "勇者一行击败魔王之后，精灵魔法使踏上新的旅途。",score = 8.6,rank = 35,date = "2023-09-29",episodes = 28,tags = listOf("奇幻","冒险"))
        for(dark in listOf(false,true)) for(font in listOf(1f,2f)) pageHost(width = if(font == 2f) 320 else 390,font = font).use { ui ->
            var requested = 0; var selectedCharacter = 0L; var selectedRelated = 0L; var collected = ""
            // 本地几何海报夹具只验证 Coil/Crop 和背景绘制，不冒充线上番剧封面。
            val poster = java.io.File(ui.activity.cacheDir,"detail-poster-fixture.png")
            val bitmap = android.graphics.Bitmap.createBitmap(260,400,android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bitmap)
            val paint = android.graphics.Paint().apply { shader = android.graphics.LinearGradient(0f,0f,260f,400f,0xff163438.toInt(),0xff74aa8e.toInt(),android.graphics.Shader.TileMode.CLAMP) }
            canvas.drawRect(0f,0f,260f,400f,paint); paint.shader = null; paint.color = 0xffe9dfb8.toInt(); canvas.drawCircle(180f,100f,55f,paint)
            poster.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }; bitmap.recycle()
            var coverResult: coil.request.ImageResult? = null
            val imageScope = CoroutineScope(Dispatchers.Main)
            val imageServer = okhttp3.mockwebserver.MockWebServer().apply {
                dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                    override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest) = okhttp3.mockwebserver.MockResponse().setHeader("Content-Type","image/png").setBody(okio.Buffer().write(poster.readBytes()))
                }; start()
            }
            val imageUrl = imageServer.url("/poster.png").toString()
            imageScope.launch { coverResult = ui.activity.imageLoader.execute(ImageRequest.Builder(ui.activity).data(imageUrl).allowHardware(false).build()) }
            repeat(80) { if(coverResult == null) { ui.settle(); Thread.sleep(20) } }
            imageScope.cancel()
            assertTrue("海报夹具加载失败：$coverResult",coverResult is SuccessResult)
            ui.view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,font),LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                KiyoriTheme(colorScheme = resolveKiyoriColorScheme(dark)) { Surface(Modifier.fillMaxSize()) {
                    AnimeDetail(subject.copy(cover = imageUrl,ratingCount = 12345),emptyList(),listOf(AnimeSubject(12,"关联番剧",cover = imageUrl)),null,AnimeLibraryState(loading = false),emptyList(),"all",{},subject.name,{},null,null,0,{},
                        onCollect = { collected = it },onSearch = {},onSource = {},onPlay = {},onDownload = {},onRelated = { selectedRelated = it.id },onRules = {},
                        characters = listOf(AnimeInformationItem("芙莉莲","种崎敦美",id = 13)),staff = listOf(AnimeInformationItem("斋藤圭一郎","导演")),
                        onComments = { requested++ },onCharacter = { selectedCharacter = it.id })
                } }
            } }
            ui.settle(); Thread.sleep(250); ui.settle(); ui.screenshot("kazumi-detail-${dark}-${font}x"); ui.assertNoVerticalTextOverflow()
            assertFalse(ui.texts().contains("评分与吐槽"))
            val coverBounds = ui.nodes().single { it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains("${subject.name}封面") }.boundsInRoot
            val collectBounds = ui.nodes().single { it.config.getOrNull(SemanticsActions.OnClick) != null && ui.containsLabel(it,"加入追番") }.boundsInRoot
            assertEquals("追番按钮底边应与封面一致",coverBounds.bottom,collectBounds.bottom,.1f)
            val tabs = ui.nodes().filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }.sortedBy { it.boundsInRoot.left }
            assertEquals(5,tabs.size)
            assertEquals("标签应紧接封面下方",coverBounds.bottom,tabs.first().boundsInRoot.top,.1f)
            assertTrue("五标签应均分宽度",tabs.all { kotlin.math.abs(it.boundsInRoot.width - ui.width / 5f) <= 1f })
            ui.click("加入追番"); ui.click("在看"); assertEquals("在看",collected)
            if(font == 2f) ui.scrollBy(600f)
            ui.click("吐槽"); assertEquals(1,requested)
            if(font == 2f) ui.scrollBy(600f)
            ui.click("角色"); if(font == 2f) ui.scrollBy(600f)
            ui.click("芙莉莲"); assertEquals(13L,selectedCharacter)
            ui.click("关联"); if(font == 2f) ui.scrollBy(600f)
            ui.click("关联番剧"); assertEquals(12L,selectedRelated)
            ui.click("制作"); if(font == 2f) ui.scrollBy(600f)
            assertTrue(ui.texts().contains("导演")); ui.assertNoVerticalTextOverflow()
            ui.screenshot("kazumi-staff-${dark}-${font}x")
            imageServer.shutdown()
        }
    }

    @Test fun emptyFilteredPageCanContinueWithExplicitPagination() {
        var requested = 0
        pageHost().use { ui ->
            ui.view.setContent {
                KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                    AnimeSubjectList(emptyList(),{},false,null,"本页没有匹配结果",true,{ requested++ })
                }
            }
            ui.settle(); assertEquals(0,requested)
            assertTrue(ui.texts().contains("加载更多"))
            ui.click("加载更多"); assertEquals(1,requested)
        }
    }
    @Test fun installedAndCatalogRuleWithSameNameRenderTogether() {
        val server = okhttp3.mockwebserver.MockWebServer(); server.start()
        try {
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""[{"name":"7sefun","version":"1.0"}]"""))
            val rule = AnimeRule.parse(org.json.JSONObject("""{"name":"7sefun","api":"8","baseURL":"https://example.org","searchURL":"https://example.org?q=@keyword","searchList":"//li","searchName":"//a","searchResult":"//a","chapterRoads":"//","chapterResult":"//a"}"""))
            pageHost(height = 2000).use { ui ->
                ui.view.setContent { CompositionLocalProvider(LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                    KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) { Surface(Modifier.fillMaxSize()) {
                        AnimeUtilityPage(AnimePage.RULES,AnimeRepository.getInstance(ui.activity),
                            AnimeLibraryState(rules = listOf(rule),repository = server.url("/").toString(),loading = false),
                            AnimeNetwork(okhttp3.OkHttpClient()),{ _,block -> runBlocking { block() } },{},{},{},{})
                    } }
                } }
                ui.settle()
                val repo = AnimeRepository.getInstance(ui.activity)
                val initialized = runCatching { runBlocking { repo.backup() } }
                assertTrue(org.robolectric.shadows.ShadowLog.getLogs().joinToString("\n") { "${it.msg}\n${it.throwable?.stackTraceToString().orEmpty()}" },initialized.isSuccess)
                assertNull(org.robolectric.shadows.ShadowLog.getLogs().joinToString("\n") { it.toString() },repo.state.value.error)
                ui.click("仓库"); ui.click("浏览仓库")
                assertEquals(2,ui.texts().count { it == "7sefun" })
                ui.click("全部"); ui.click("未安装"); assertEquals(1,ui.texts().count { it == "7sefun" })
                ui.click("未安装"); ui.click("全部"); assertEquals(2,ui.texts().count { it == "7sefun" })
                ui.screenshot("rules-same-name")
            }
        } finally { server.shutdown() }
    }

    @Test fun subscriptionDialogFromPlainAppThemeKeepsSettingsPalette() {
        // 注入现有 owner 的事实，测试不会启动 Mihomo、写凭据或发起订阅请求。
        val manager = Mockito.mock(KiyoriNetworkProxyManager::class.java)
        Mockito.`when`(manager.configState).thenReturn(MutableStateFlow(KiyoriNetworkProxyStoreState.Ready(KiyoriNetworkProxyConfig())))
        Mockito.`when`(manager.runtimeState).thenReturn(MutableStateFlow(KiyoriMihomoRuntimeState()))
        Mockito.`when`(manager.systemVpnPhase).thenReturn(MutableStateFlow(KiyoriSystemVpnPhase.IDLE))
        Mockito.`when`(manager.probeState).thenReturn(MutableStateFlow(KiyoriMihomoProbeState()))
        Mockito.`when`(manager.logEntries).thenReturn(MutableStateFlow(emptyList()))
        Mockito.`when`(manager.droppedEntryCount).thenReturn(MutableStateFlow(0L))
        Mockito.`when`(manager.externalNetworkRouteState).thenReturn(MutableStateFlow(KiyoriExternalNetworkRouteState()))
        val instance = KiyoriNetworkProxyManager::class.java.getDeclaredField("instance").apply { isAccessible = true }
        val previous = instance.get(null); instance.set(null,manager)
        try {
            for(dark in listOf(false,true)) pageHost(height = 1800).use { ui ->
                ui.view.setContent { CompositionLocalProvider(LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                    KiyoriTheme(colorScheme = resolveKiyoriColorScheme(dark)) { KiyoriNetworkProxySettingsPage({}) }
                } }
                ui.settle()
                // 订阅操作不需要脚本/JNI；概览保持未读取状态，进入脚本规则才扫描。
                assertTrue(ui.texts().contains("进入后读取已安装的传统脚本"))
                assertFalse(ui.texts().contains("正在读取已安装脚本…"))
                ui.click("订阅管理"); ui.click("添加订阅地址")
                assertTrue(ui.texts().contains("HTTPS 订阅 URL"))
                assertTrue(ui.texts().contains("名称（可选）"))
                ui.click("显示订阅地址"); ui.click("隐藏订阅地址")
                ui.screenshot("proxy-subscription-${dark}"); ui.click("取消")
            }
        } finally { instance.set(null,previous) }
    }

    @Test fun collectionLegacyListPreferenceAndHistoryStillUseThreeCovers() {
        val subjects = (1L..6L).map { AnimeSubject(it,"番剧$it",score = 8.0) }
        var opened = 0L
        val state = AnimeLibraryState(loading = false,
            library = subjects.map { AnimeLibraryEntry(it,"在看",1) },
            history = subjects.map { AnimeHistoryEntry(it,"7sefun","https://example.org/1",0,0,"第一集",position = 90.0,updated = 1) })
        pageHost(width = 320,font = 2f,height = 1600).use { ui ->
            ui.view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,2f),LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) { AnimeCollectionPage(state,"",{},
                    AnimeCollectionPreferences(listLayout = true),{},{ opened = it.id },{ _,_ -> },AnimeRepository.getInstance(ui.activity)) }
            } }
            ui.settle(); ui.assertThreeCoverColumns(subjects); ui.click("番剧1"); assertEquals(1L,opened)
            ui.click("批量管理"); ui.assertThreeCoverColumns(subjects); ui.click("番剧1")
            assertTrue(ui.texts().contains("修改 1 部")); ui.screenshot("collection-three-batch-2x")
            ui.view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,2f),LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) { AnimeHistoryPage(state,{ _,_ -> },AnimeRepository.getInstance(ui.activity)) { opened = it.subject.id } }
            } }
            ui.settle(); ui.assertThreeCoverColumns(subjects); ui.click("番剧2"); assertEquals(2L,opened)
            ui.click("移除此观看记录"); assertTrue(ui.texts().contains("删除 1 部番剧的观看记录？"))
            ui.click("取消"); ui.assertNoVerticalTextOverflow(); ui.screenshot("history-three-2x")
        }
    }
    @Test fun installedRuleActionsStayAccessibleAtNarrowLargeText() {
        val rule = AnimeRule.parse(org.json.JSONObject("""{"name":"测试来源","api":"8","baseURL":"https://example.org","searchURL":"https://example.org?q=@keyword","searchList":"//li","searchName":"//a","searchResult":"//a","chapterRoads":"//","chapterResult":"//a"}"""))
        pageHost(width = 320,font = 2f,height = 1600).use { ui ->
            ui.view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,2f),LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                KiyoriTheme(colorScheme = resolveKiyoriColorScheme(true)) { Surface(Modifier.fillMaxSize()) {
                    AnimeUtilityPage(AnimePage.RULES,AnimeRepository.getInstance(ui.activity),AnimeLibraryState(rules = listOf(rule),loading = false),
                        AnimeNetwork(),{ _,_ -> },{},{},{},{})
                } }
            } }
            ui.settle()
            val actions = ui.nodes().filter { it.config.getOrNull(SemanticsActions.OnClick) != null }
            actions.forEach { node ->
                assertTrue("操作超出横向边界：${node.config}",node.boundsInRoot.left >= -0.1f && node.boundsInRoot.right <= 320.1f)
                assertTrue("操作没有点击区域：${node.config}",node.boundsInRoot.width > 0)
            }
            ui.click("操作"); assertTrue(ui.texts().contains("更新")); ui.assertNoVerticalTextOverflow()
            ui.screenshot("rules-installed-dark-2.0x")
        }
    }
    @Test fun changingSearchSortCancelsOldResponseBeforePublishingNewResults() {
        val server = okhttp3.mockwebserver.MockWebServer()
        server.start()
        try {
            val network = AnimeNetwork(okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().url(server.url(chain.request().url.encodedPath + (chain.request().url.encodedQuery?.let { "?$it" } ?: ""))).build())
            }.build())
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"data":[],"total":0}"""))
            host(offline = false,network = network).use { ui ->
                assertNotNull(server.takeRequest(2,java.util.concurrent.TimeUnit.SECONDS))
                ui.click("搜索番剧")
                val field = ui.nodes().single { it.config.getOrNull(SemanticsActions.SetText) != null }
                field.config[SemanticsActions.SetText].action!!.invoke(androidx.compose.ui.text.AnnotatedString("番剧"))
                ui.settle()
                server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"data":[{"id":1,"name":"旧结果"}],"total":1}""")
                    .setBodyDelay(1,java.util.concurrent.TimeUnit.SECONDS))
                ui.click("搜索番剧")
                assertNotNull(server.takeRequest(2,java.util.concurrent.TimeUnit.SECONDS))
                ui.click("排序方式")
                server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"data":[{"id":2,"name":"新结果"}],"total":1}"""))
                ui.click("评分排序")
                assertNotNull(server.takeRequest(2,java.util.concurrent.TimeUnit.SECONDS))
                ui.awaitText("新结果")
                Thread.sleep(1100); ui.settle()
                assertFalse(ui.texts().contains("旧结果"))
                assertTrue(ui.texts().contains("新结果"))
            }
        } finally { server.shutdown() }
    }

    @Test fun searchFilterDraftOnlyRequestsOnApplyAndKeepsInputGeometry() {
        val server = okhttp3.mockwebserver.MockWebServer(); server.start()
        try {
            server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest) = okhttp3.mockwebserver.MockResponse().setBody(
                    if(request.method == "POST") """{"data":[{"id":1,"name":"匹配番剧","date":"2026-02-02"},{"id":2,"name":"其他月份","date":"2026-03-01"}],"total":2}"""
                    else """{"data":[],"total":0}""")
            }
            val network = AnimeNetwork(okhttp3.OkHttpClient.Builder().addInterceptor { chain -> chain.proceed(chain.request().newBuilder()
                .url(server.url(chain.request().url.encodedPath + "?" + chain.request().url.encodedQuery.orEmpty())).build()) }.build())
            host(offline = false,network = network).use { ui ->
                assertNotNull(server.takeRequest(2,java.util.concurrent.TimeUnit.SECONDS))
                ui.click("搜索番剧")
                val field = ui.nodes().single { it.config.getOrNull(SemanticsActions.SetText) != null }
                val before = field.boundsInRoot
                field.config[SemanticsActions.SetText].action!!.invoke(androidx.compose.ui.text.AnnotatedString("番剧")); ui.settle(); ui.click("搜索番剧")
                assertNotNull(server.takeRequest(2,java.util.concurrent.TimeUnit.SECONDS)); ui.awaitText("搜索结果：2部番剧")
                val after = ui.nodes().single { it.config.getOrNull(SemanticsActions.SetText) != null }.boundsInRoot
                // 提示字与正文可有不同字形度量；输入框水平预算与文字中心必须保持。
                assertEquals(before.left,after.left,.1f); assertEquals(before.right,after.right,.1f)
                assertEquals(before.center.y,after.center.y,.1f)
                ui.click("筛选番剧"); ui.click("日常"); ui.click("原创"); ui.click("2月"); ui.click("周一")
                assertNull("编辑筛选草稿不能发起请求",server.takeRequest(100,java.util.concurrent.TimeUnit.MILLISECONDS))
                ui.click("应用")
                val request = server.takeRequest(2,java.util.concurrent.TimeUnit.SECONDS)!!
                val body = org.json.JSONObject(request.body.readUtf8())
                assertEquals(listOf("日常","原创"),body.getJSONObject("filter").getJSONArray("tag").let { a -> (0 until a.length()).map(a::getString) })
                ui.awaitText("搜索结果：1部番剧"); assertFalse(ui.texts().contains("其他月份"))
                ui.screenshot("anime-search-filtered-results")
                ui.click("筛选番剧"); ui.click("日常"); ui.back()
                assertNull("取消筛选不能发起请求",server.takeRequest(100,java.util.concurrent.TimeUnit.MILLISECONDS))
                ui.click("筛选番剧"); assertTrue(ui.selected("日常")); ui.click("关闭筛选")
            }
        } finally { server.shutdown() }
    }

    @Test fun reviewDraftIsLocalUntilExplicitPublishAndDiscardIsConfirmed() {
        var action: Triple<String,AnimeReview,Boolean>? = null
        var closed = false
        pageHost(width = 320,font = 2f).use { ui ->
            ui.view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,2f),LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                KiyoriTheme(colorScheme = resolveKiyoriColorScheme(true)) {
                    AnimeReviewDialog(AnimeSubject(12,"测试番剧"),null,{ closed = true }) { status,review,publish -> action = Triple(status,review,publish) }
                }
            } }
            ui.settle()
            val fields = ui.nodes().filter { it.config.getOrNull(SemanticsActions.SetText) != null }
            fields.first().config[SemanticsActions.SetText].action!!.invoke(androidx.compose.ui.text.AnnotatedString("新的吐槽"))
            ui.settle(); ui.click("取消"); assertFalse(closed)
            assertTrue(ui.texts().contains("放弃尚未保存的修改？"))
            ui.click("继续编辑"); ui.click("保存到本地")
            assertEquals("新的吐槽",action!!.second.comment); assertFalse(action!!.third)
            action = null; ui.click("发布至 Bangumi"); assertNull(action)
            ui.click("确认发布"); assertTrue(action!!.third)
            ui.assertNoVerticalTextOverflow(); ui.screenshot("review-dark-2.0x")
        }
    }

    @Test fun ruleFormAndEpisodeCommentsRenderAtNarrowLargeFont() {
        val server = okhttp3.mockwebserver.MockWebServer(); server.start()
        try {
            val network = AnimeNetwork(okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().url(server.url(chain.request().url.encodedPath + (chain.request().url.encodedQuery?.let { "?$it" } ?: ""))).build())
            }.build())
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"data":[{"id":10,"sort":1,"name":"第一集"}],"total":1}"""))
            repeat(2) { server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"id":10,"sort":1,"name":"第一集","desc":"分集简介"}""")) }
            // 并行请求根据 path 返回夹具，避免测试依赖 HTTP 完成顺序。
            server.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: okhttp3.mockwebserver.RecordedRequest): okhttp3.mockwebserver.MockResponse = okhttp3.mockwebserver.MockResponse().setBody(when {
                    request.path!!.contains("comments") -> """[{"id":1,"content":"分集评论","createdAt":1,"user":{"nickname":"用户"},"replies":[{"id":2,"content":"回复","createdAt":2,"user":{"nickname":"回复者"}}]}]"""
                    request.path!!.contains("subject_id") -> """{"data":[{"id":10,"sort":1,"name":"第一集"}],"total":1}"""
                    else -> """{"id":10,"sort":1,"name":"第一集","desc":"分集简介"}"""
                })
            }
            pageHost(width=320,font=2f).use { ui ->
                ui.view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,2f),LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                    KiyoriTheme(colorScheme=resolveKiyoriColorScheme(true)) { AnimeEpisodeContent(AnimeSubject(12,"番剧"),1,network) }
                } }
                ui.awaitText("分集评论"); assertTrue(ui.texts().contains("分集简介"))
                ui.assertNoVerticalTextOverflow(); ui.screenshot("episode-comments-dark-2.0x")
                ui.view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,2f),LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                    KiyoriTheme(colorScheme=resolveKiyoriColorScheme(true)) { AnimeRuleEditor("""{"name":"新规则","version":"1.0","baseURL":"https://example.test","searchURL":"https://example.test/?q=@keyword","searchList":"//a","searchName":".","searchResult":"@href","chapterRoads":"//ul","chapterResult":".//a"}""",null,{}) {} }
                } }
                ui.settle(); assertTrue(ui.texts().contains("新建规则")); assertTrue(ui.texts().contains("保存"))
                ui.assertNoVerticalTextOverflow(); ui.screenshot("rule-editor-dark-2.0x")
            }
        } finally { server.shutdown() }
    }

    @Test fun personalPageUsesAccountVideoLinkAndSeparateSyncWithoutDuplicateSettings() {
        for(dark in listOf(false,true)) for(font in listOf(1f,2f)) host(width = 320,font = font,dark = dark,height = 1600).use { ui ->
            ui.click("我的")
            assertTrue(ui.texts().contains("登录 Bangumi"))
            assertTrue(ui.texts().contains("不登录也可正常使用番剧"))
            assertTrue(ui.nodes().any { ui.containsLabel(it, "粘贴视频链接，解析并播放") })
            ui.assertNoVerticalTextOverflow(); ui.screenshot("personal-home-${dark}-${font}x")
            ui.click("登录 Bangumi")
            assertTrue(ui.texts().contains("Access Token"))
            ui.assertNoVerticalTextOverflow(); ui.screenshot("personal-login-${dark}-${font}x")
            ui.click("Cookie")
            assertTrue(ui.texts().contains("浏览器 UA"))
            ui.assertNoVerticalTextOverflow(); ui.screenshot("personal-cookie-${dark}-${font}x")
            ui.click("暂不登录")
            val history = ui.nodes().last { it.config.getOrNull(SemanticsActions.OnClick) != null && ui.containsLabel(it,"历史") }.boundsInRoot
            val downloads = ui.nodes().last { it.config.getOrNull(SemanticsActions.OnClick) != null && ui.containsLabel(it,"下载") }.boundsInRoot
            assertEquals(history.top,downloads.top,.1f); assertTrue(history.right <= downloads.left)
            assertFalse(ui.texts().contains("关于番剧"))
            ui.click("历史"); assertTrue(ui.texts().contains("还没有观看记录")); ui.back()
            ui.click("下载"); assertTrue(ui.texts().any { it.contains("还没有番剧下载") }); ui.back()
            ui.scrollBy(800f)
            assertTrue(ui.texts().contains("追番同步")); assertTrue(ui.texts().contains("多设备同步"))
            assertTrue(ui.texts().contains("设置"))
            ui.click("设置"); assertEquals(1,ui.settingsOpens)
            ui.click("追番同步"); assertTrue(ui.texts().contains("本地与 Bangumi")); ui.back()
            ui.click("多设备同步"); assertTrue(ui.texts().contains("文件备份")); ui.back()
            for(label in listOf("播放设置","弹幕设置","主题外观","下载设置","网络设置","关于番剧","同步备份")) assertFalse(ui.texts().contains(label))
            ui.assertNoVerticalTextOverflow(); ui.screenshot("personal-settings-${dark}-${font}x")
        }
    }

    @Test fun nestedPersonalPagesReturnToParentAndProtectUnsavedSyncSettings() {
        host(width = 320,font = 2f,height = 1600).use { ui ->
            ui.click("我的"); ui.scrollBy(5000f); ui.click("存储管理")
            ui.click("文件备份与多设备同步")
            ui.click("观看历史")
            ui.back(); ui.awaitText("放弃未保存的同步设置？")
            ui.click("继续编辑"); assertTrue(ui.texts().contains("资料范围"))
            ui.back(); ui.click("放弃修改")
            assertTrue(ui.texts().contains("历史与隐私"))
            assertFalse(ui.hasTab())
            ui.back(); assertTrue(ui.hasTab()); assertTrue(ui.selected("我的"))
        }
    }

    @Test fun syncDraftSurvivesInactiveScreenAndPreviewListsEveryOperation() {
        pageHost(width = 320,font = 2f,height = 1200).use { ui ->
            var active by mutableStateOf(true)
            val repo = AnimeRepository.getInstance(ui.activity)
            ui.view.setContent { CompositionLocalProvider(LocalIsCurrentScreen provides active,LocalDensity provides Density(1f,2f),LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) { AnimeSyncPage(repo,AnimeNetwork(),{ _,_ -> },{}, {},false,{}) }
            } }
            ui.awaitText("资料范围"); ui.scrollBy(5000f)
            val field = ui.nodes().first { it.config.getOrNull(SemanticsActions.SetText) != null }
            field.config[SemanticsActions.SetText].action!!.invoke(androidx.compose.ui.text.AnnotatedString("http://dav.test/invalid.json")); ui.settle()
            assertTrue(ui.texts().contains("请输入不含账号密码或片段的 HTTPS 文件地址"))
            active = false; ui.settle(); active = true; ui.settle()
            assertTrue(ui.nodes().any { it.config.getOrNull(SemanticsProperties.EditableText)?.text == "http://dav.test/invalid.json" })
            ui.assertNoVerticalTextOverflow(); ui.screenshot("device-sync-edit-2.0x")
            val entries = (1L..20L).map { AnimeLibraryEntry(AnimeSubject(it,"同步条目 $it"),"在看",it) }
            val preview = AnimeBangumiPreparedSync(AnimeLibraryState(loading = false),emptyList(),AnimeBangumiProfile(1,"test","测试账号",""),
                AnimeBangumiSyncPlan(entries,emptyList()),AnimeSyncPriority.LOCAL,true)
            var confirmed = false
            ui.view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,2f),LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) { AnimeBangumiSyncPreviewDialog(preview,{}, { confirmed = true }) }
            } }
            ui.settle(); ui.scrollBy(10000f); assertTrue(ui.texts().contains("同步条目 20 · 在看"))
            ui.assertNoVerticalTextOverflow(); ui.screenshot("sync-preview-all-2.0x")
            ui.click("确认同步"); assertTrue(confirmed)
        }
    }

    @Test fun settingsBangumiUsesSharedLoginAndReadableTheme() {
        for(dark in listOf(false,true)) for(font in listOf(1f,2f)) pageHost(width = 320,font = font,height = 1200).use { ui ->
            assertSame(AnimeBangumiAccount.getInstance(ui.activity),AnimeBangumiAccount.getInstance(ui.resourceContext))
            ui.view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,font),LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                KiyoriTheme(colorScheme = resolveKiyoriColorScheme(dark)) { com.kiyori.design.theme.KiyoriSettingsTheme {
                    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(16.dp)) {
                    com.kiyori.integration.ai.KiyoriBangumiAccountSection()
                    }
                } }
            } }
            ui.awaitText("登录 Bangumi"); ui.assertNoVerticalTextOverflow(); ui.screenshot("settings-bangumi-${dark}-${font}x")
            ui.click("登录 Bangumi"); assertTrue(ui.texts().contains("Access Token"))
            ui.assertNoVerticalTextOverflow(); ui.screenshot("settings-bangumi-login-${dark}-${font}x")
            ui.click("暂不登录")
        }
    }

    @Test fun imageRecognitionExplainsEmptyResultsWithoutShowingStaleMatches() {
        val server = okhttp3.mockwebserver.MockWebServer(); server.start()
        try {
            server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""{"error":"","result":[]}"""))
            val network = AnimeNetwork(okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().url(server.url("/search")).build())
            }.build())
            pageHost(width = 320,font = 2f).use { ui ->
                ui.view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,2f),LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                    KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                        val scope = rememberCoroutineScope()
                        AnimeImageSearch(network,{ _,block -> scope.launch { block() } },{})
                    }
                } }
                ui.settle()
                ui.nodes().single { it.config.getOrNull(SemanticsActions.SetText) != null }.config[SemanticsActions.SetText].action!!
                    .invoke(androidx.compose.ui.text.AnnotatedString("https://image.test/frame.jpg"))
                ui.settle(); ui.click("识别图片网址"); ui.awaitText("未找到匹配番剧")
                ui.assertNoVerticalTextOverflow(); ui.screenshot("image-recognition-empty-2.0x")
                assertNotNull(server.takeRequest(1,java.util.concurrent.TimeUnit.SECONDS))
            }
        } finally { server.shutdown() }
    }

    @Test fun danmakuSettingsPreviewSourceTogglesShieldValidationAndResetUseOneStore() {
        for(dark in listOf(false,true)) for(font in listOf(1f,2f)) pageHost(width = 320,font = font,height = 1200).use { ui ->
            val store = com.kiyori.runtime.player.PlayerSettingsStore.getInstance(ui.activity)
            store.setDanmaku(com.ai.assistance.operit.core.player.PlayerDanmakuSettings(blockedWords = "spam",server = "https://example.test"))
            ui.view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,font),LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                KiyoriTheme(colorScheme = resolveKiyoriColorScheme(dark)) {
                    val settings by store.state.collectAsState()
                    Column(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                        com.kiyori.feature.player.PlayerDanmakuSettingsContent(settings,store,true)
                    }
                }
            } }
            ui.settle(); ui.assertNoVerticalTextOverflow(); ui.screenshot("danmaku-settings-${dark}-${font}x")
            ui.click("BiliBili"); assertFalse(store.current.danmaku.sourceBilibili)
            ui.click("海量弹幕"); assertTrue(store.current.danmaku.massive)
            ui.click("跟随视频倍速"); assertFalse(store.current.danmaku.followSpeed)
            ui.scrollBy(5000f); ui.assertNoVerticalTextOverflow(); ui.screenshot("danmaku-style-${dark}-${font}x")
            ui.click("关键词屏蔽")
            val field = ui.nodes().first { it.config.getOrNull(SemanticsActions.SetText) != null }
            field.config[SemanticsActions.SetText].action!!.invoke(androidx.compose.ui.text.AnnotatedString("/[/")); ui.settle()
            ui.click("添加屏蔽规则"); assertEquals("spam",store.current.danmaku.blockedWords)
            assertTrue(ui.texts().any { it.startsWith("规则无效") })
            field.config[SemanticsActions.SetText].action!!.invoke(androidx.compose.ui.text.AnnotatedString("/^ad\\d$/")); ui.settle()
            ui.click("添加屏蔽规则"); assertTrue(store.current.danmaku.blockedWords.contains("/^ad\\d$/"))
            ui.assertNoVerticalTextOverflow(); ui.screenshot("danmaku-shield-${dark}-${font}x")
            ui.click("删除屏蔽规则 spam"); assertFalse(store.current.danmaku.blockedWords.contains("spam"))
            ui.click("返回屏蔽设置"); ui.click("恢复默认弹幕设置")
            assertFalse(store.current.danmaku.sourceBilibili)
            ui.click("恢复默认")
            assertTrue(store.current.danmaku.sourceBilibili); assertFalse(store.current.danmaku.massive)
            assertEquals("/^ad\\d$/",store.current.danmaku.blockedWords); assertEquals("https://example.test",store.current.danmaku.server)
        }
    }

    @Test fun personalUtilityCardsRemainReadableAtNarrowLargeText() {
        for(dark in listOf(false,true)) for(font in listOf(1f,2f)) pageHost(width = 320,font = font,height = 1200).use { ui ->
            for(page in listOf(AnimePage.STORAGE,AnimePage.COLLECTION_SYNC,AnimePage.DEVICE_SYNC,AnimePage.IMAGE_SEARCH)) {
                ui.view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,font),LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                    KiyoriTheme(colorScheme = resolveKiyoriColorScheme(dark)) {
                        if(page == AnimePage.IMAGE_SEARCH) AnimeImageSearch(AnimeNetwork(),{ _,_ -> },{})
                        else AnimeUtilityPage(page,AnimeRepository.getInstance(ui.activity),AnimeLibraryState(loading = false),AnimeNetwork(),{ _,_ -> },{},{},{},{})
                    }
                } }
                ui.settle(); ui.assertNoVerticalTextOverflow(); ui.screenshot("personal-${page.name.lowercase()}-${dark}-${font}x")
            }
        }
    }

    @Test fun shortSubjectListsDoNotAutoDrainPagesAndOfferManualPaginationAtLargeFont() {
        pageHost(width = 320, font = 2f).use { ui ->
            var requests = 0
            ui.view.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
                    KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                        AnimeSubjectList(emptyList(), {}, false, null, "没有结果", true, { requests++ })
                    }
                }
            }
            ui.settle()
            assertEquals("页脚可见不能自动遍历全部分页", 0, requests)
            ui.click("加载更多")
            assertEquals(1, requests)
            ui.assertNoVerticalTextOverflow()
        }
    }

    @Test fun rulesPageShowsProxyStatusAndOpensSourceWebsiteInBuiltInBrowser() {
        val rule = AnimeRule.parse(org.json.JSONObject("""{"name":"TvTFun","api":"9","version":"1.3","baseURL":"https://www.tvtfun.net","searchMode":"api","chapterMode":"xpath","searchApiConfig":{"request":{"method":"GET","url":"https://www.tvtfun.net/api/client/anime","query":{"keyword":"@keyword"}},"listPath":"$.data.items[*]","namePath":"$.name","sourcePath":"$.slug","sourceTemplate":"https://www.tvtfun.net/watch/@source/1"},"searchURL":"","searchList":"","searchName":"","searchResult":"","chapterRoads":"//ol[@class*='tvt-watch-episodes']","chapterResult":"//li/a"}"""))
        var openedWeb: String? = null
        var proxyDialogOpened = false
        val proxySnapshot = AnimeProxySnapshot(
            enabled = true,
            mode = KiyoriNetworkConnectionMode.RULE,
            hasUsableSubscription = true,
            activeSubscriptionName = "DemoSub",
        )
        pageHost(height = 1200).use { ui ->
            ui.view.setContent {
                CompositionLocalProvider(LocalResources provides ui.resources, LocalContext provides ui.resourceContext) {
                    KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                        Surface(Modifier.fillMaxSize()) {
                            AnimeRulesPage(
                                state = AnimeLibraryState(rules = listOf(rule), loading = false),
                                onOpen = {},
                                onManage = {},
                                onOpenWebsite = { openedWeb = it.base },
                                proxySnapshot = proxySnapshot,
                                onOpenProxyDialog = { proxyDialogOpened = true },
                            )
                        }
                    }
                }
            }
            ui.settle()
            assertTrue(ui.texts().any { it.contains("内置代理 · 规则模式") })
            ui.click("打开TvTFun官网")
            assertEquals("https://www.tvtfun.net", openedWeb)
            ui.click("内置代理 · 规则模式")
            assertTrue(proxyDialogOpened)
        }
    }

    // 页面测试直接挂载目标页面，避免先启动整套索引、Pager 和数据订阅再立即替换。
    private fun pageHost(width: Int = 390, font: Float = 1f, height: Int = 844): Host {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val ui = Host(controller.get(), width,height,font) { controller.pause().stop().destroy() }
        controller.get().setContentView(ui.view)
        controller.visible()
        return ui
    }

    private fun host(width: Int = 390,font: Float = 1f,dark: Boolean = false,active: Boolean = true,height: Int = 844,
        offline: Boolean = true,network: AnimeNetwork? = null): Host {
        val ui = pageHost(width, font, height)
        ui.view.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, font),LocalIsCurrentScreen provides active,LocalAnimeOpenSettingsHome provides { ui.settingsOpens++ },LocalResources provides ui.resources,LocalContext provides ui.resourceContext) {
                KiyoriTheme(colorScheme = resolveKiyoriColorScheme(dark)) {
                    AnimeScreen(offlinePreview = offline,networkOverride = network) { ui.exits++ }
                }
            }
        }
        ui.settle()
        return ui
    }

    private class Host(val activity: ComponentActivity,val width: Int,val height: Int,font: Float,val dispose: () -> Unit) : java.io.Closeable {
        // 与现有纯布局测试一致，只补充未装载的 Material 语义资源，不替换产品内容。
        // 原生 Dialog 会从 Context 重建 Density，必须同时模拟系统配置，不能只覆盖页面 LocalDensity。
        val resources = object : android.content.res.Resources(activity.resources.assets,
            android.util.DisplayMetrics().apply { setTo(activity.resources.displayMetrics); scaledDensity = density*font },
            android.content.res.Configuration(activity.resources.configuration).apply { fontScale = font }) {
            override fun getText(id: Int): CharSequence = when(id) {
                androidx.compose.ui.R.string.default_error_message -> "输入无效"
                androidx.compose.ui.R.string.state_on -> "开启"
                androidx.compose.ui.R.string.state_off -> "关闭"
                androidx.compose.ui.R.string.default_popup_window_title -> "弹出窗口"
                androidx.compose.ui.R.string.dropdown_menu -> "下拉菜单"
                androidx.compose.ui.R.string.close_sheet -> "关闭面板"
                com.ai.assistance.operit.R.string.expand_verb -> "展开"
                com.ai.assistance.operit.R.string.collapse_verb -> "收起"
                com.ai.assistance.operit.R.string.web_session_search_history -> "搜索历史"
                com.ai.assistance.operit.R.string.web_session_no_search_history -> "暂无搜索历史"
                com.ai.assistance.operit.R.string.web_session_edit_search_history -> "编辑搜索历史"
                com.ai.assistance.operit.R.string.web_session_delete_search_history_item -> "删除搜索历史"
                com.ai.assistance.operit.R.string.web_session_search_history_edit_hint -> "轻点记录标记删除"
                com.ai.assistance.operit.R.string.web_session_search_pending_delete -> "已选 %1\$d 条，返回可撤销"
                com.ai.assistance.operit.R.string.web_session_clear_search_history_confirmation -> "清空全部搜索历史？"
                com.ai.assistance.operit.R.string.web_session_clear_search_history_confirm -> "确认清空"
                com.ai.assistance.operit.R.string.clear_action -> "清空"
                com.ai.assistance.operit.R.string.done -> "完成"
                com.ai.assistance.operit.R.string.cancel_action -> "取消"
                com.ai.assistance.operit.R.string.web_session_normal_mode -> "普通模式"
                com.ai.assistance.operit.R.string.web_session_incognito_mode -> "无痕模式"
                androidx.compose.foundation.R.string.tooltip_label -> "长按显示提示"
                androidx.compose.foundation.R.string.tooltip_description -> "提示"
                androidx.compose.material3.R.string.m3c_dialog -> "对话框"
                androidx.compose.material3.R.string.m3c_tooltip_pane_description -> "提示"
                androidx.compose.material3.R.string.m3c_tooltip_long_press_label -> "长按显示提示"
                androidx.compose.material3.R.string.m3c_bottom_sheet_pane_title -> "底部面板"
                androidx.compose.material3.R.string.m3c_bottom_sheet_dismiss_description -> "关闭底部面板"
                androidx.compose.material3.R.string.m3c_bottom_sheet_expand_description -> "展开底部面板"
                androidx.compose.material3.R.string.m3c_bottom_sheet_collapse_description -> "收起底部面板"
                androidx.compose.material3.R.string.m3c_bottom_sheet_drag_handle_description -> "拖动底部面板"
                else -> super.getText(id)
            }
        }
        val resourceContext = object : android.content.ContextWrapper(activity) {
            override fun getResources(): android.content.res.Resources = this@Host.resources
        }
        val view = ComposeView(resourceContext)
        private val clock = BroadcastFrameClock()
        private var frameTimeNanos = System.nanoTime()
        private val coroutineErrors = mutableListOf<Throwable>()
        private val scope = CoroutineScope(Dispatchers.Main + clock + kotlinx.coroutines.CoroutineExceptionHandler { _,error -> coroutineErrors += error })
        private val recomposer = Recomposer(scope.coroutineContext)
        init {
            // 使用可控帧时钟驱动真实重组；手动 measure/layout 不会推进窗口 Choreographer。
            view.setParentCompositionContext(recomposer)
            scope.launch { recomposer.runRecomposeAndApplyChanges() }
        }
        var exits = 0
        var settingsOpens = 0
        // 复用同一帧离屏位图，并在 settle 推进完整 12×100ms 动画时钟时仅在首/中/末帧执行软件光栅化，
        // 保持动画与语义状态 100% 一致的同时避免每次 settle 12 次全屏软件绘制的 CPU 瓶颈。
        private val frameBitmap = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
        private val frameCanvas = android.graphics.Canvas(frameBitmap)
        private fun pumpFrame(draw: Boolean) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100))
            // 控制动画时间与 PAUSED looper 一致，避免抽屉截图停在进入动画半途。
            frameTimeNanos += 100_000_000L
            clock.sendFrame(frameTimeNanos)
            shadowOf(Looper.getMainLooper()).idle()
            coroutineErrors.firstOrNull()?.let { throw AssertionError("布局宿主重组失败", it) }
            view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, width, height)
            // DropdownMenu/Dialog 各有原生窗口；主 ComposeView 的树不含这些弹层。
            windowViews().filter { it !== activity.window.decorView }.forEach { popup ->
                popup.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.AT_MOST), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST))
                popup.layout(0, 0, popup.measuredWidth, popup.measuredHeight)
            }
            if (draw) {
                // Lazy 容器的可见项与文本语义在绘制阶段完成；复用单张离屏位图避免反复分配 GC。
                view.draw(frameCanvas)
            }
        }
        fun settle() {
            for (step in 0 until 12) {
                pumpFrame(draw = step == 0 || step == 5 || step == 11)
            }
        }
        fun nodes(): List<SemanticsNode> {
            val result = mutableListOf<SemanticsNode>()
            fun visit(node: SemanticsNode) { result += node; node.children.forEach(::visit) }
            fun visitView(current: View) {
                if(current is ViewRootForTest) visit(current.semanticsOwner.unmergedRootSemanticsNode)
                else if(current is android.view.ViewGroup) for(i in 0 until current.childCount) visitView(current.getChildAt(i))
            }
            windowViews().forEach(::visitView)
            return result
        }
        // 只在当前 Activity 生命周期内复用反射入口，每次仍读取最新窗口。
        private val windowManagerType = Class.forName("android.view.WindowManagerGlobal")
        private val windowManager = windowManagerType.getDeclaredMethod("getInstance").invoke(null)
        private val viewsField = windowManagerType.getDeclaredField("mViews").apply { isAccessible = true }
        private fun windowViews(): List<View> = (viewsField.get(windowManager) as List<*>).filterIsInstance<View>()
        fun texts() = nodes().flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text } }
        fun assertThreeCoverColumns(subjects: List<AnimeSubject>) {
            val covers = subjects.take(4).map { subject -> nodes().single {
                // Grid 列宽余数会令海报高度相差一个像素；按海报起点验证列数，而非标题起点。
                it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(subject.name)
            }.boundsInRoot }
            assertEquals(covers[0].top,covers[1].top,.1f); assertEquals(covers[0].top,covers[2].top,.1f)
            assertTrue(covers[0].left < covers[1].left && covers[1].left < covers[2].left)
            assertTrue(covers[3].top > covers[0].top); assertEquals(covers[0].left,covers[3].left,.1f)
        }
        fun containsLabel(node: SemanticsNode, label: String): Boolean =
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().contains(label) ||
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == label } ||
                node.children.any { containsLabel(it, label) }
        fun selected(label: String) = nodes().any {
            it.config.getOrNull(SemanticsProperties.Selected) == true &&
                containsLabel(it, label)
        }
        fun hasTab() = nodes().any { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }
        fun click(label: String) {
            val node = nodes().lastOrNull { node -> node.config.getOrNull(SemanticsActions.OnClick) != null &&
                containsLabel(node, label) }
            assertNotNull("找不到操作：$label；文字=${texts()}；窗口=${windowViews().map { it.javaClass.simpleName + ":" + it.measuredWidth + "x" + it.measuredHeight }}", node)
            assertTrue(node!!.config[SemanticsActions.OnClick].action!!.invoke())
            settle()
        }
        fun back() { activity.onBackPressedDispatcher.onBackPressed(); settle() }
        fun scrollBy(y: Float) {
            val node = nodes().last { it.config.getOrNull(SemanticsActions.ScrollBy) != null }
            assertTrue(node.config[SemanticsActions.ScrollBy].action!!.invoke(0f,y)); settle()
        }
        fun awaitText(text: String) {
            repeat(120) {
                pumpFrame(draw = true)
                if (texts().contains(text)) {
                    settle()
                    return
                }
                Thread.sleep(15)
            }
            fail("未等到界面文字：$text；当前文字=${texts()}")
        }
        fun awaitNoText(text: String) {
            repeat(120) {
                pumpFrame(draw = true)
                if (!texts().contains(text)) {
                    settle()
                    return
                }
                Thread.sleep(15)
            }
            fail("界面文字尚未退出：$text")
        }
        fun assertNoVerticalTextOverflow() {
            nodes().forEach { node ->
                val result = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
                node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(result)
                result.forEach { assertTrue("文字纵向裁切：${it.layoutInput.text}",
                    it.size.height >= it.multiParagraph.height && it.getLineBottom(it.lineCount - 1) <= it.size.height) }
            }
        }
        fun screenshot(name: String) {
            // 始终执行完整主树与弹层窗口绘制以验证无渲染崩溃；仅在开启截图导出开关时执行耗时 PNG 编码落盘。
            frameCanvas.drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
            view.draw(frameCanvas)
            windowViews().filter { it !== activity.window.decorView }.forEach { popup ->
                val save = frameCanvas.save()
                frameCanvas.translate((width - popup.width) / 2f, (height - popup.height) / 2f)
                popup.draw(frameCanvas)
                frameCanvas.restoreToCount(save)
            }
            if (java.lang.Boolean.getBoolean("kiyori.anime.writeScreenshots")) {
                val file = java.io.File("../../build/android/app/outputs/anime-ui-qa/$name.png")
                file.parentFile!!.mkdirs()
                file.outputStream().use { assertTrue(frameBitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it)) }
            }
        }
        override fun close() { view.disposeComposition(); recomposer.cancel(); scope.cancel(); frameBitmap.recycle(); dispose() }
    }
}
