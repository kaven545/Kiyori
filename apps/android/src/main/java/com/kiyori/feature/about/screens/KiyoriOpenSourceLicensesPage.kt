package com.kiyori.feature.about.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.kiyori.platform.util.AppLogger
import com.kiyori.ui.common.copyPlainTextToClipboard
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriSearchField
import com.kiyori.ui.components.KiyoriSemanticIconBadge
import com.kiyori.ui.components.KiyoriStateMessage
import com.kiyori.ui.components.kiyoriIconColor
import com.kiyori.ui.components.settings.KiyoriCollapsingSettingsPage
import com.kiyori.ui.components.settings.KiyoriSettingsGroupCard

internal const val KIYORI_OPEN_SOURCE_LICENSES_PAGE_TITLE = "开源协议"

internal val openSourceCategoryOrder =
    listOf("界面与 Android", "媒体与图形", "AI 与本地推理", "网络与数据", "文档与文件", "开发工具")

@Composable
internal fun KiyoriOpenSourceLicensesPage(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val libraries = remember { getOpenSourceLibraries() }
    val categoryCounts = remember(libraries) {
        openSourceCategoryOrder.associateWith { cat -> libraries.count { openSourceLibraryCategory(it) == cat } }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    var inspectedLibrary by remember { mutableStateOf<OpenSourceLibrary?>(null) }

    val filteredLibraries =
        remember(libraries, query, selectedCategory) {
            val normalizedQuery = query.trim()
            libraries.filter { library ->
                val matchesCategory = selectedCategory == null || openSourceLibraryCategory(library) == selectedCategory
                val matchesQuery = normalizedQuery.isBlank() ||
                    library.name.contains(normalizedQuery, ignoreCase = true) ||
                    library.description.contains(normalizedQuery, ignoreCase = true) ||
                    library.license.contains(normalizedQuery, ignoreCase = true) ||
                    library.website.contains(normalizedQuery, ignoreCase = true) ||
                    library.licenseUrl.contains(normalizedQuery, ignoreCase = true)
                matchesCategory && matchesQuery
            }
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
            Toast.makeText(context, "没有可打开链接的浏览器", Toast.LENGTH_SHORT).show()
        } catch (error: SecurityException) {
            AppLogger.e("OpenSourceLicenses", "System rejected opening the selected link", error)
            Toast.makeText(context, "系统不允许打开此链接", Toast.LENGTH_SHORT).show()
        }
    }

    KiyoriCollapsingSettingsPage(
        title = KIYORI_OPEN_SOURCE_LICENSES_PAGE_TITLE,
        onBack = onBack,
        modifier = modifier,
    ) {
        item(key = "open_source_header") {
            val colors = LocalKiyoriSettingsColors.current
            KiyoriSettingsGroupCard(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        KiyoriSemanticIconBadge(
                            imageVector = Icons.Default.Code,
                            tone = KiyoriSemanticTone.ORANGE,
                            contentDescription = null,
                            containerSize = 38.dp,
                            iconSize = 20.dp,
                            toneIsAuthoritative = true,
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Kiyori 开源组成",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primaryText,
                            )
                            Text(
                                text = "共 ${filteredLibraries.size}/${libraries.size} 项 · 基线 $KIYORI_OPEN_SOURCE_INVENTORY_VERSION",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.accent,
                            )
                        }
                    }
                    Text(
                        text =
                            "本清单覆盖当前可由 Gradle、源码模块、native source lock、随包许可证或运行时装载证据确认的开源组件。" +
                                "具体权利义务以组件随附的许可证正文为准。",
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
                        placeholder = { Text("搜索组件名、许可证或项目地址") },
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { selectedCategory = null },
                            label = { Text("全部 (${libraries.size})") },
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
                                label = { Text("$category ($count)") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.accent.copy(alpha = 0.14f),
                                    selectedLabelColor = colors.accent,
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
                item(key = "open_source_cat_$category") {
                    KiyoriSettingsGroupSection(
                        title = "$category · ${categoryLibraries.size}",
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
                        description = "请尝试更短的关键词，或切换回全部分类。",
                        badge = {
                            Icon(
                                Icons.Outlined.SearchOff,
                                contentDescription = null,
                                modifier = Modifier.size(28.dp),
                                tint = kiyoriIconColor(Icons.Outlined.SearchOff),
                            )
                        },
                        action = {
                            TextButton(onClick = { query = ""; selectedCategory = null }) {
                                Text("清除筛选")
                            }
                        },
                    )
                }
            }
        }
    }

    inspectedLibrary?.let { library ->
        KiyoriAlertDialog(
            onDismissRequest = { inspectedLibrary = null },
            title = { Text(library.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = openSourceLibrarySummary(library),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Surface(
                        shape = KiyoriUiShapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                    ) {
                        Text(
                            text = "许可证：${library.license}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    Text(
                        text = library.website,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(
                            onClick = {
                                context.copyPlainTextToClipboard(library.name, library.website)
                                Toast.makeText(context, "已复制项目地址", Toast.LENGTH_SHORT).show()
                            },
                        ) {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("复制地址")
                        }
                        TextButton(onClick = { openLink(library.licenseUrl) }) {
                            Icon(Icons.Default.Policy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("查看许可证")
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onInspect)
            .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = library.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold,
                color = colors.primaryText,
            )
            Text(
                text = openSourceLibrarySummary(library),
                style = MaterialTheme.typography.bodySmall,
                color = colors.secondaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Surface(
                shape = KiyoriUiShapes.small,
                color = colors.accent.copy(alpha = 0.12f),
            ) {
                Text(
                    text = library.license,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = colors.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
            Text(
                text = library.website,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = colors.secondaryText,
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
        "界面与 Android" -> "Compose、AndroidX 与应用界面基础组件"
        "媒体与图形" -> "视频播放、图像、3D 与实时渲染组件"
        "AI 与本地推理" -> "文字识别、语音识别和端侧模型运行时"
        "网络与数据" -> "网络连接、代理、序列化、数据库和安全组件"
        "文档与文件" -> "阅读引擎、文档、压缩包、PDF 与 APK 处理组件"
        "开发工具" -> "脚本引擎、终端、日志与开发辅助组件"
        else -> "随 Kiyori 使用的开源组件"
    }

internal fun openSourceLibraryCategory(library: OpenSourceLibrary): String =
    when {
        library.name in setOf(
            "AndroidX Compose", "AndroidX Core KTX", "AndroidX AppCompat", "AndroidX DataStore", "AndroidX Security Crypto",
            "AndroidX Window", "AndroidX WorkManager", "AndroidX Glance", "AndroidX Media3", "AndroidX WebKit",
            "AndroidX Lifecycle", "AndroidX Navigation", "Material Components for Android", "Accompanist", "colorpicker-compose", "Reorderable", "Swipe", "Backdrop", "Liquid",
            "Kotlin", "Coil", "Glide", "AndroidSVG", "android-gif-drawable", "Android-Image-Cropper",
        ) -> "界面与 Android"
        library.name in setOf(
            "ExoPlayer", "FFmpeg", "FFmpegKit Maintained", "Smart Exception (FFmpegKit)", "LLVM libc++", "libplacebo", "shaderc",
            "mpv", "mpvlibAndroid", "mpv-android-anime4k", "Mbed TLS", "Anime4K", "Filament", "Saba", "GLM", "spdlog", "stb", "tinyddsloader", "ufbx", "DragonBones", "Bullet Physics",
            "cpu-features", "dav1d", "Expat", "Fontconfig", "FreeType", "FriBidi", "HarfBuzz", "Kvazaar", "LAME", "libaom", "libass", "libiconv",
            "libilbc", "libogg", "libpng", "libsndfile", "libtheora", "libuuid", "libvorbis", "libvpx", "libxml2", "OpenCORE AMR", "OpenH264", "Opus",
            "SDL2", "Shine", "Snappy", "SoX Resampler", "Speex", "TwoLAME", "VisualOn AMR-WB", "zimg", "libunibreak", "Lua", "MuJS",
        ) -> "媒体与图形"
        library.name in setOf(
            "ML Kit", "MNN", "KleidiAI", "ONNX Runtime", "llama.cpp", "sherpa-ncnn", "sherpa-mnn", "ASR Bridge",
        "ncnn", "OpenFST", "Kaldi Native Fbank", "kaldifst",
        ) -> "AI 与本地推理"
        library.name in setOf(
            "Apache FTPServer", "Apache SSHD", "Apache MINA", "JSch", "Jsoup", "Ktor", "MCP SDK", "Mihomo", "NanoHTTPD",
            "OkHttp", "Retrofit", "Gson", "HJSON", "kotlin-uuid", "kotlinx.serialization", "Moshi",
            "SnakeYAML Engine", "ObjectBox", "Room", "Bouncy Castle", "Kotlin Coroutines", "SLF4J", "kotlin-logging", "ZXing",
        ) -> "网络与数据"
        library.name in setOf(
            "Legado", "Legado with MD3",
            "Apache Commons Compress", "Apache Commons IO", "junrar", "ZIP4J", "Apache PDFBox", "Apache POI",
            "iText (v5)", "XMLBeans", "CurvesAPI", "apk-parser", "apksig", "axml", "zipalign-java", "FlatBuffers", "RapidJSON", "java-diff-utils", "Android desugar library",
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
