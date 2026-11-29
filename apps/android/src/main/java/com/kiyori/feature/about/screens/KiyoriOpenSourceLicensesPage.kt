package com.kiyori.feature.about.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material.icons.outlined.Clear
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.kiyori.app.ai.shell.KiyoriSettingsDivider
import com.kiyori.app.ai.shell.KiyoriSettingsGroupSection
import com.kiyori.design.theme.KiyoriSemanticTone
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.design.theme.LocalKiyoriSettingsColors
import com.kiyori.design.theme.resolveColors
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.kiyoriIconColor
import com.kiyori.ui.components.rememberKiyoriSnackbarFeedback
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard

internal const val KIYORI_OPEN_SOURCE_LICENSES_PAGE_TITLE = "开源协议"

internal val openSourceCategoryOrder =
    listOf("界面与 Android", "媒体与图形", "AI 与本地推理", "网络与数据", "文档与文件", "开发工具")

private enum class OpenSourceLicenseFamily(val label: String) {
    ALL("全部许可"),
    APACHE("Apache"),
    MIT("MIT"),
    COPYLEFT("GPL / LGPL / MPL"),
    OTHER("BSD / CC / 其他"),
}

private fun matchesLicenseFamily(license: String, family: OpenSourceLicenseFamily): Boolean =
    when (family) {
        OpenSourceLicenseFamily.ALL -> true
        OpenSourceLicenseFamily.APACHE -> license.contains("Apache", ignoreCase = true)
        OpenSourceLicenseFamily.MIT -> license.contains("MIT", ignoreCase = true)
        OpenSourceLicenseFamily.COPYLEFT ->
            license.contains("GPL", ignoreCase = true) ||
                license.contains("MPL", ignoreCase = true)
        OpenSourceLicenseFamily.OTHER ->
            !license.contains("Apache", ignoreCase = true) &&
                !license.contains("MIT", ignoreCase = true) &&
                !license.contains("GPL", ignoreCase = true) &&
                !license.contains("MPL", ignoreCase = true)
    }

private fun resolveLicenseBadgeTone(license: String): KiyoriSemanticTone =
    when {
        license.contains("AGPL", ignoreCase = true) ||
            license.contains("GPL", ignoreCase = true) ||
            license.contains("LGPL", ignoreCase = true) -> KiyoriSemanticTone.ORANGE
        license.contains("CC BY-NC", ignoreCase = true) ||
            license.contains("MPL", ignoreCase = true) ||
            license.contains("未声明", ignoreCase = true) -> KiyoriSemanticTone.PURPLE
        license.contains("MIT", ignoreCase = true) -> KiyoriSemanticTone.GREEN
        else -> KiyoriSemanticTone.BLUE
    }

@Composable
internal fun KiyoriOpenSourceLicensesPage(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val feedback = rememberKiyoriSnackbarFeedback()
    val libraries = remember { getOpenSourceLibraries() }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedFamily by rememberSaveable { mutableStateOf(OpenSourceLicenseFamily.ALL) }
    var inspectedLibrary by remember { mutableStateOf<OpenSourceLibrary?>(null) }

    val queryMatchedLibraries = remember(libraries, query) {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isBlank()) {
            libraries
        } else {
            libraries.filter { library ->
                library.name.contains(normalizedQuery, ignoreCase = true) ||
                    library.description.contains(normalizedQuery, ignoreCase = true) ||
                    library.license.contains(normalizedQuery, ignoreCase = true) ||
                    library.website.contains(normalizedQuery, ignoreCase = true) ||
                    library.licenseUrl.contains(normalizedQuery, ignoreCase = true)
            }
        }
    }

    val familyMatchedLibraries = remember(queryMatchedLibraries, selectedFamily) {
        queryMatchedLibraries.filter { matchesLicenseFamily(it.license, selectedFamily) }
    }

    val categoryCounts = remember(familyMatchedLibraries) {
        openSourceCategoryOrder.associateWith { cat ->
            familyMatchedLibraries.count { openSourceLibraryCategory(it) == cat }
        }
    }

    val familyCounts = remember(queryMatchedLibraries, selectedCategory) {
        val scoped = if (selectedCategory == null) queryMatchedLibraries
        else queryMatchedLibraries.filter { openSourceLibraryCategory(it) == selectedCategory }
        OpenSourceLicenseFamily.entries.associateWith { fam ->
            scoped.count { matchesLicenseFamily(it.license, fam) }
        }
    }

    val filteredLibraries = remember(familyMatchedLibraries, selectedCategory) {
        if (selectedCategory == null) familyMatchedLibraries
        else familyMatchedLibraries.filter { openSourceLibraryCategory(it) == selectedCategory }
    }

    fun openLink(url: String) {
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, url.toUri()).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                },
            )
        } catch (error: android.content.ActivityNotFoundException) {
            AppLogger.e("OpenSourceLicenses", "No browser handles the selected link", error)
            feedback.show("没有可打开链接的浏览器")
        } catch (error: SecurityException) {
            AppLogger.e("OpenSourceLicenses", "System rejected opening the selected link", error)
            feedback.show("系统不允许打开此链接")
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        KiyoriCollapsingSettingsPage(
            title = KIYORI_OPEN_SOURCE_LICENSES_PAGE_TITLE,
            onBack = onBack,
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "open_source_header") {
                val colors = LocalKiyoriSettingsColors.current
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = KiyoriUiShapes.card,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.6.dp, colors.divider.copy(alpha = 0.7f)),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            KiyoriSemanticIconBadge(
                                imageVector = Icons.Default.Code,
                                tone = KiyoriSemanticTone.ORANGE,
                                contentDescription = null,
                                containerSize = 40.dp,
                                iconSize = 21.dp,
                                toneIsAuthoritative = true,
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Kiyori 开源组件清单",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.primaryText,
                                )
                                Text(
                                    text = "当前显示 ${filteredLibraries.size} / ${libraries.size} 项 · 核对基线 $KIYORI_OPEN_SOURCE_INVENTORY_VERSION",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.accent,
                                )
                            }
                        }
                        Text(
                            text = "Kiyori 本体按 GPL-3.0-or-later 分发，完整保留上游项目（Operit、Legado、Nightmare Mobile、Kazumi 等）及 Gradle、Rust、Native 构建闭环的第三方署名与许可证声明。具体权利义务以各组件许可证正文为准。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryText,
                        )
                        KiyoriSearchField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                            trailingIcon = if (query.isNotEmpty()) {
                                {
                                    IconButton(onClick = { query = "" }) {
                                        Icon(Icons.Outlined.Clear, contentDescription = "清除搜索")
                                    }
                                }
                            } else null,
                            placeholder = { Text("搜索组件名、用途、许可证或项目地址") },
                        )
                        // 第一行横向筛选：按功能领域分类
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilterChip(
                                selected = selectedCategory == null,
                                onClick = { selectedCategory = null },
                                label = { Text("全部分类 ${familyMatchedLibraries.size}") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.accent.copy(alpha = 0.14f),
                                    selectedLabelColor = colors.accent,
                                ),
                            )
                            openSourceCategoryOrder.forEach { category ->
                                val count = categoryCounts[category] ?: 0
                                val selected = selectedCategory == category
                                FilterChip(
                                    selected = selected,
                                    onClick = { selectedCategory = if (selected) null else category },
                                    label = { Text("$category $count") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = colors.accent.copy(alpha = 0.14f),
                                        selectedLabelColor = colors.accent,
                                    ),
                                )
                            }
                        }
                        // 第二行横向筛选：按许可证家族快速过滤
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OpenSourceLicenseFamily.entries.forEach { family ->
                                val count = familyCounts[family] ?: 0
                                val selected = selectedFamily == family
                                FilterChip(
                                    selected = selected,
                                    onClick = { selectedFamily = if (selected && family != OpenSourceLicenseFamily.ALL) OpenSourceLicenseFamily.ALL else family },
                                    label = { Text("${family.label} $count") },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    ),
                                )
                            }
                        }
                    }
                }
            }
            val visibleCategories = selectedCategory?.let(::listOf) ?: openSourceCategoryOrder
            visibleCategories.forEach { category ->
                val categoryLibraries = filteredLibraries.filter { library ->
                    openSourceLibraryCategory(library) == category
                }
                if (categoryLibraries.isNotEmpty()) {
                    item(key = "open_source_cat_${category}_${selectedFamily.name}") {
                        KiyoriSettingsGroupSection(
                            title = "$category · ${categoryLibraries.size} 项",
                            description = openSourceCategoryDescription(category),
                        ) {
                            categoryLibraries.forEachIndexed { index, library ->
                                OpenSourceLicenseRow(
                                    library = library,
                                    onInspect = { inspectedLibrary = library },
                                    onOpenProject = { openLink(library.website) },
                                    onOpenLicense = { openLink(library.licenseUrl) },
                                )
                                if (index != categoryLibraries.lastIndex) {
                                    KiyoriSettingsDivider()
                                }
                            }
                        }
                    }
                }
            }
            if (filteredLibraries.isEmpty()) {
                item(key = "open_source_empty") {
                    KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                        KiyoriStateMessage(
                            title = "没有匹配的开源组件",
                            description = "请尝试调整关键词，或切换回全部分类与全部许可。",
                            badge = {
                                Icon(
                                    Icons.Outlined.SearchOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(28.dp),
                                    tint = kiyoriIconColor(Icons.Outlined.SearchOff),
                                )
                            },
                            action = {
                                TextButton(
                                    onClick = {
                                        query = ""
                                        selectedCategory = null
                                        selectedFamily = OpenSourceLicenseFamily.ALL
                                    },
                                ) {
                                    Text("重置全部筛选")
                                }
                            },
                        )
                    }
                }
            }
        }
        SnackbarHost(
            hostState = feedback.hostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding(),
        )
    }

    inspectedLibrary?.let { library ->
        val badgeColors = resolveLicenseBadgeTone(library.license).resolveColors()
        val category = openSourceLibraryCategory(library)
        KiyoriAlertDialog(
            onDismissRequest = { inspectedLibrary = null },
            title = { Text(library.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            shape = KiyoriUiShapes.small,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ) {
                            Text(
                                text = category,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            )
                        }
                        Surface(
                            shape = KiyoriUiShapes.small,
                            color = badgeColors.container,
                        ) {
                            Text(
                                text = library.license,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = badgeColors.icon,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                            )
                        }
                    }
                    Text(
                        text = openSourceLibrarySummary(library),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Surface(
                        shape = KiyoriUiShapes.control,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "项目来源",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = library.website,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(
                            onClick = {
                                context.copyPlainTextToClipboard(library.name, library.website)
                                feedback.show("已复制 ${library.name} 项目地址")
                            },
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("复制地址")
                        }
                        TextButton(onClick = { openLink(library.licenseUrl) }) {
                            Icon(Icons.Default.Policy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("许可证原文")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val url = library.website
                        inspectedLibrary = null
                        openLink(url)
                    },
                ) {
                    Text("访问主页")
                }
            },
            dismissButton = {
                TextButton(onClick = { inspectedLibrary = null }) { Text("关闭") }
            },
        )
    }
}

@Composable
private fun OpenSourceLicenseRow(
    library: OpenSourceLibrary,
    onInspect: () -> Unit,
    onOpenProject: () -> Unit,
    onOpenLicense: () -> Unit,
) {
    val colors = LocalKiyoriSettingsColors.current
    val badgeColors = resolveLicenseBadgeTone(library.license).resolveColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onInspect)
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = library.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryText,
                )
                Surface(
                    shape = KiyoriUiShapes.small,
                    color = badgeColors.container,
                ) {
                    Text(
                        text = library.license,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = badgeColors.icon,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                text = openSourceLibrarySummary(library),
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = library.website,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = colors.secondaryText.copy(alpha = 0.8f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row {
            IconButton(onClick = onOpenLicense) {
                Icon(
                    imageVector = Icons.Default.Policy,
                    contentDescription = "查看许可证正文",
                    tint = kiyoriIconColor(Icons.Default.Policy),
                )
            }
            IconButton(onClick = onOpenProject) {
                Icon(
                    imageVector = Icons.Default.OpenInBrowser,
                    contentDescription = "打开项目主页",
                    tint = kiyoriIconColor(Icons.Default.OpenInBrowser),
                )
            }
        }
    }
}

private fun openSourceCategoryDescription(category: String): String =
    when (category) {
        "界面与 Android" -> "Compose、AndroidX、Material 3 与交互动效基础组件"
        "媒体与图形" -> "视频播放、音乐、番剧、图像处理与 3D 实时渲染组件"
        "AI 与本地推理" -> "端侧大语言模型、生图、离线翻译、语音与向量推理引擎"
        "网络与数据" -> "网络路由、代理规则、序列化、数据库与加密安全组件"
        "文档与文件" -> "电子书阅读、Markdown、归档压缩、PDF 与 Office 处理组件"
        "开发工具" -> "Rust 核心运行时、脚本引擎、终端、日志与系统开发辅助"
        else -> "随 Kiyori 使用的开源组件"
    }

internal fun openSourceLibraryCategory(library: OpenSourceLibrary): String =
    when {
        library.name in setOf(
            "AndroidX Compose", "AndroidX Core KTX", "AndroidX AppCompat", "AndroidX DataStore", "AndroidX Security Crypto",
            "AndroidX Window", "AndroidX WorkManager", "AndroidX Glance", "AndroidX Media3", "AndroidX WebKit",
            "AndroidX Lifecycle", "AndroidX Navigation", "AndroidX CameraX", "AndroidX DocumentFile", "AndroidX Biometric",
            "AndroidX Palette", "Material Components for Android", "MaterialKolor", "Accompanist", "colorpicker-compose",
            "Reorderable", "Swipe", "Backdrop", "Liquid", "Haze", "Telephoto", "Capsule", "LyricViewX",
            "Kotlin", "Coil", "Glide", "AndroidSVG", "android-gif-drawable", "Android-Image-Cropper",
        ) -> "界面与 Android"
        library.name in setOf(
            "ExoPlayer", "FFmpeg", "FFmpegKit Maintained", "Smart Exception (FFmpegKit)", "LLVM libc++", "libplacebo", "shaderc",
            "mpv", "mpvlibAndroid", "mpv-android-anime4k", "Mbed TLS", "Anime4K", "Filament", "Saba", "GLM", "spdlog", "stb", "tinyddsloader", "ufbx", "DragonBones", "Bullet Physics",
            "cpu-features", "dav1d", "Expat", "Fontconfig", "FreeType", "FriBidi", "HarfBuzz", "Kvazaar", "LAME", "libaom", "libass", "libiconv",
            "libilbc", "libogg", "libpng", "libsndfile", "libtheora", "libuuid", "libvorbis", "libvpx", "libxml2", "OpenCORE AMR", "OpenH264", "Opus",
            "SDL2", "Shine", "Snappy", "SoX Resampler", "Speex", "TwoLAME", "VisualOn AMR-WB", "zimg", "libunibreak", "Lua", "MuJS",
            "BILIBILIAS", "xiaomiao-player", "Kazumi", "KazumiRules", "LX Music",
        ) -> "媒体与图形"
        library.name in setOf(
            "ML Kit", "MNN", "KleidiAI", "ONNX Runtime", "llama.cpp", "sherpa-ncnn", "sherpa-mnn", "ASR Bridge",
            "ncnn", "OpenFST", "Kaldi Native Fbank", "kaldifst", "RealSR-NCNN-Android", "HNSWLib", "Jieba-Android",
            "Nightmare Mobile", "local-dream", "Solium's Local Dream Frontend", "stable-diffusion.cpp",
            "Foxlet Translate", "Bergamot Translator", "Marian NMT", "SentencePiece", "Hugging Face Tokenizers",
        ) -> "AI 与本地推理"
        library.name in setOf(
            "Apache FTPServer", "Apache SSHD", "Apache MINA", "JSch", "Jsoup", "Ktor", "MCP SDK", "Mihomo", "MetaCubeX GeoData", "NanoHTTPD",
            "OkHttp", "Retrofit", "Gson", "HJSON", "kotlin-uuid", "kotlinx.serialization", "Moshi", "Guava", "Protocol Buffers",
            "JsonPath", "JsoupXpath", "Hutool", "LiveEventBus", "kotlinx-collections-immutable", "kotlinx-datetime", "Serde & serde_json",
            "SnakeYAML Engine", "ObjectBox", "Room", "Bouncy Castle", "Kotlin Coroutines", "SLF4J", "kotlin-logging", "ZXing", "org.json",
        ) -> "网络与数据"
        library.name in setOf(
            "Legado", "Legado with MD3", "quick-chinese-transfer", "Android libarchive", "XZ for Java",
            "CommonMark-Java", "Markwon", "JetBrains Markdown", "Apache Commons Text",
            "Apache Commons Compress", "Apache Commons IO", "junrar", "ZIP4J", "Apache PDFBox", "Apache POI",
            "iText (v5)", "XMLBeans", "CurvesAPI", "apk-parser", "apksig", "axml", "zipalign-java", "FlatBuffers", "RapidJSON", "java-diff-utils", "Android desugar library", "zlib",
        ) -> "文档与文件"
        else -> "开发工具"
    }

private fun openSourceLibrarySummary(library: OpenSourceLibrary): String =
    when (library.name) {
        "mpv", "mpvlibAndroid" -> "Kiyori 视频播放器使用的媒体内核与 Android JNI 构建"
        "mpv-android-anime4k" -> "Android mpv 播放器的 Anime4K 集成"
        "Operit" -> "Kiyori 继续开发所基于的上游应用源码"
        "hikerView" -> "浏览器规则解析、插件与播放器参考项目"
        "OperitTerminal" -> "Android Ubuntu 终端与 Operit 的集成项目"
        "FFmpegKit Maintained" -> "播放器与媒体工具使用的 FFmpegKit Android 构建"
        "FFmpeg" -> "播放器与媒体工具使用的音视频编解码库"
        "Smart Exception (FFmpegKit)" -> "FFmpegKit 的异常与堆栈跨语言传递组件"
        "Mihomo" -> "网络代理运行时，用于订阅解析和模块路由"
        "llama.cpp", "MNN", "ONNX Runtime" -> "端侧模型推理与本地 AI 能力"
        "AndroidX Compose", "AndroidX Media3", "AndroidX WebKit" -> "Android 原生界面、媒体与 WebView 基础设施"
        "Saba", "ufbx", "Filament", "GLM", "spdlog", "stb", "tinyddsloader" -> "模型解析、资源加载与 3D 渲染能力"
        "ncnn", "OpenFST", "Kaldi Native Fbank", "kaldifst", "sherpa-ncnn", "sherpa-mnn" -> "本地语音识别与音频特征处理"
        "Wasm Micro Runtime" -> "ToolPkg WebAssembly 沙箱运行时"
        else -> library.description
    }
