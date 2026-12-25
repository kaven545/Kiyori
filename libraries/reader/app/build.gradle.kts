import com.kiyori.buildlogic.tasks.RelocateReaderJsoupTask
import com.kiyori.buildlogic.reader.ReaderMarkdownTransform
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(readerLibs.plugins.compose.compiler)
    alias(readerLibs.plugins.android.library)
    alias(readerLibs.plugins.aboutlibraries.android)
    alias(readerLibs.plugins.kotlin.parcelize)
    alias(readerLibs.plugins.kotlin.serialization)
    alias(readerLibs.plugins.room)
    alias(readerLibs.plugins.ksp)
}

val readerParserInputs = configurations.create("readerParserInputs") {
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}
dependencies {
    readerParserInputs(readerLibs.jsoup)
    readerParserInputs(readerLibs.jsoupxpath)
}
val relocateReaderJsoup = tasks.register<RelocateReaderJsoupTask>("relocateReaderJsoup") {
    jsoupJar.set(layout.file(readerParserInputs.elements.map { files -> files.single { it.asFile.name == "jsoup-1.16.2.jar" }.asFile }))
    xpathJar.set(layout.file(readerParserInputs.elements.map { files -> files.single { it.asFile.name == "JsoupXpath-2.5.5.jar" }.asFile }))
    outputJar.set(layout.buildDirectory.file("generated/readerParser/reader-jsoup.jar"))
}

// 源码版本用于原版“关于”界面；Kiyori 的包版本及更新入口独立管理。
val md3SourceVersion = "3.26.23"

aboutLibraries {
    collect {
        configPath = file("aboutlibraries")
    }
}

android {
    namespace = "io.legado.app"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        minSdk = 26
        buildConfigField("boolean", "MANGA_LOCAL_ENGINE", "true")
        buildConfigField("String", "VERSION_NAME", "\"0.1.0\"")
        buildConfigField("String", "MD3_ABOUT_VERSION", "\"$md3SourceVersion\"")
        buildConfigField("String", "Cronet_Version", "\"128.0.6613.40\"")
        buildConfigField("String", "Cronet_Main_Version", "\"128.0.0.0\"")
        consumerProguardFiles("proguard-rules.pro", "cronet-proguard-rules.pro", "proguard-manga-engine.pro")
    }

    buildTypes.named("debug") {
        buildConfigField("String", "MD3_ABOUT_VERSION", "\"${md3SourceVersion}_debug\"")
    }

    buildFeatures {
        compose = true
        buildConfig = true
        viewBinding = true
    }

    testOptions { unitTests.isIncludeAndroidResources = true }

    sourceSets {
        getByName("main") {
            kotlin.directories += "src/comic/java"
            assets.directories += "src/comic/assets"
        }
        getByName("test") { kotlin.directories += "src/testComic/java" }
        getByName("androidTest") { kotlin.directories += "src/androidTestComic/java" }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(27)
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

// 保留每类独立测试进程边界（forkEvery = 1），避免旧 Compose/Looper 队列和
// 已缓存的 Main dispatcher 跨类残留；同时按主机逻辑核数并行调度独立进程（上限 4），
// 将全量单测从单进程 21 分钟降至约 5-6 分钟，并支持属性覆盖。
tasks.withType<Test>().configureEach {
    // Robolectric 加载 native runtime、Gson 还原不可变配置均为测试 JVM 的明确许可；
    // JDK27 默认开始警告，不能让未来运行时把这些既有测试能力直接阻断。
    jvmArgs("--enable-native-access=ALL-UNNAMED", "--enable-final-field-mutation=ALL-UNNAMED")
    forkEvery = 1
    val requestedForks = providers.gradleProperty("kiyori.reader.test.maxParallelForks").orNull?.toIntOrNull()
    maxParallelForks = (requestedForks ?: (Runtime.getRuntime().availableProcessors() / 4).coerceIn(1, 4)).coerceAtLeast(1)
}

room { schemaDirectory("$projectDir/schemas") }
ksp {
    arg("room.incremental", "true")
    arg("room.expandProjection", "true")
    arg("room.generateKotlin", "false")
}

dependencies {
    implementation(readerLibs.androidx.profileinstaller)
    coreLibraryDesugaring(readerLibs.desugar)
    testImplementation(readerLibs.junit)
    testImplementation(readerLibs.robolectric)
    testImplementation(readerLibs.kotlinx.coroutines.test)
    testImplementation(readerLibs.androidx.compose.ui.test.junit4)
    debugImplementation(readerLibs.androidx.compose.ui.test.manifest)
    androidTestImplementation(readerLibs.bundles.androidTest)
    implementation(readerLibs.kotlin.stdlib)
    implementation(readerLibs.kotlinx.collections.immutable)
    implementation(readerLibs.kotlinx.serialization.json)
    implementation(readerLibs.bundles.coroutines)
    implementation(readerLibs.core.ktx)
    // SAF 是阅读器直接使用的 API，不能依赖其他库偶然传递提供。
    implementation(libs.androidx.documentfile)
    implementation(readerLibs.appcompat.appcompat)
    implementation(readerLibs.activity.ktx)
    implementation(readerLibs.fragment.ktx)
    implementation(readerLibs.preference.ktx)
    implementation(readerLibs.androidx.constraintlayout)
    implementation(readerLibs.androidx.swiperefreshlayout)
    implementation(readerLibs.androidx.recyclerview)
    implementation(readerLibs.androidx.viewpager2)
    implementation(readerLibs.androidx.webkit)
    implementation(readerLibs.material)
    implementation(readerLibs.flexbox)
    implementation(readerLibs.gson)
    implementation(readerLibs.lifecycle.common.java8)
    implementation(readerLibs.lifecycle.service)
    implementation(readerLibs.media.media)
    implementation(readerLibs.media3.exoplayer)
    implementation(readerLibs.media3.exoplayer.hls)
    implementation(readerLibs.media3.exoplayer.dash)
    implementation(readerLibs.media3.datasource.okhttp)
    implementation(readerLibs.media3.ui)
    implementation(readerLibs.splitties.appctx)
    implementation(readerLibs.splitties.systemservices)
    implementation(readerLibs.splitties.views)
    implementation(readerLibs.room.runtime)
    implementation(readerLibs.room.ktx)
    ksp(readerLibs.room.compiler)
    androidTestImplementation(readerLibs.room.testing)
    implementation(readerLibs.liveeventbus)
    implementation(readerLibs.json.path)
    implementation(files(relocateReaderJsoup.flatMap { it.outputJar }).builtBy(relocateReaderJsoup))
    implementation("org.antlr:antlr4-runtime:4.7.2")
    implementation("org.apache.commons:commons-lang3:3.12.0")
    implementation("org.slf4j:slf4j-api:1.7.36")
    implementation(readerLibs.intellij.markdown)
    implementation(project(":reader:book"))
    implementation(project(":reader:rhino"))
    implementation(readerLibs.okhttp)
    implementation(fileTree(mapOf("dir" to "cronetlib", "include" to listOf("*.jar", "*.aar"))))
    implementation(readerLibs.protobuf.javalite)
    implementation(readerLibs.glide.glide)
    implementation(readerLibs.glide.okhttp)
    ksp(readerLibs.glide.ksp)
    implementation(readerLibs.androidsvg)
    implementation(readerLibs.glide.svg)
    implementation(readerLibs.glide.recyclerview)
    implementation(readerLibs.ktor.server.core)
    implementation(readerLibs.ktor.server.cio)
    implementation(readerLibs.ktor.server.content.negotiation)
    implementation(readerLibs.ktor.serialization.gson)
    implementation(readerLibs.ktor.server.cors)
    implementation(readerLibs.ktor.server.websockets)
    implementation(readerLibs.zxing.lite)
    implementation(readerLibs.colorpicker)
    implementation(readerLibs.colorpicker.compose)
    implementation(readerLibs.libarchive)
    implementation(readerLibs.commons.text)
    // Markwon 与宿主 CommonMark 存在真实二进制断裂，不能靠排除旧 group 强行合并。
    // 同时迁移原解析器和四个插件的类型引用，保留 AAR 资源及原版排版行为。
    implementation(readerLibs.commonmark) {
        attributes { attribute(ReaderMarkdownTransform.attribute, "embedded") }
    }
    implementation(readerLibs.commonmark.tables) {
        attributes { attribute(ReaderMarkdownTransform.attribute, "embedded") }
        isTransitive = false
    }
    listOf(readerLibs.markwon.core, readerLibs.markwon.image.glide,
        readerLibs.markwon.ext.tables, readerLibs.markwon.html).forEach { markdown ->
        implementation(markdown) {
            attributes { attribute(ReaderMarkdownTransform.attribute, "embedded") }
            exclude(group = "com.atlassian.commonmark")
        }
    }
    implementation(readerLibs.quick.chinese.transfer.core)
    // 书源 JS 通过 Packages.cn.hutool.* 调用，保留在 classpath（应用代码不依赖，见 AGENTS.md）
    implementation(readerLibs.hutool.crypto)
    implementation(readerLibs.androidx.datastore.preferences)
    implementation(readerLibs.androidx.palette)
    implementation(readerLibs.androidx.biometric)
    implementation(readerLibs.androidx.core.splashscreen)
    implementation(readerLibs.androidx.startup.runtime)
    implementation(platform(readerLibs.androidx.compose.bom))
    implementation(readerLibs.activity.compose)
    implementation(readerLibs.androidx.compose.ui)
    // Compose 整条线对齐（版本见 gradle/readerLibs.versions.toml 的 composeTrain）：
    // platform(compose-bom) 不具强制力，material3 的传递依赖会把整线抬到缺少
    // b/549552303 修复的 alpha 版本，因此这些构件需要显式声明版本。
    implementation(readerLibs.androidx.compose.runtime)
    implementation(readerLibs.androidx.compose.ui.text)
    implementation(readerLibs.androidx.compose.ui.util)
    implementation(readerLibs.androidx.compose.foundation.layout)
    implementation(readerLibs.androidx.compose.material.ripple)
    implementation(readerLibs.androidx.compose.ui.tooling.preview)
    debugImplementation(readerLibs.androidx.compose.ui.tooling)
    implementation(readerLibs.androidx.compose.material3)
    implementation(readerLibs.aboutlibraries.core)
    implementation(readerLibs.androidx.lifecycle.runtime.compose)
    implementation(readerLibs.coil.compose)
    implementation(readerLibs.coil.gif)
    implementation(readerLibs.coil.svg)
    implementation(readerLibs.coil.network.okhttp)
    implementation(readerLibs.telephoto.zoomable.image.coil3)
    implementation(readerLibs.accompanist.webview)
    implementation(readerLibs.kotlinx.coroutines.android)
    // Bundled recognizers work without Google Play Services or first-use downloads.
    // 仅 comic（漫画增强版）内置；core 用 UnavailableMangaLocalEngine 装配，依赖图里不得出现这些库。
    implementation(readerLibs.onnxruntime.android)
    implementation("com.google.mlkit:text-recognition:${readerLibs.versions.mlkitText.get()}")
    implementation("com.google.mlkit:text-recognition-japanese:${readerLibs.versions.mlkitText.get()}")
    implementation("com.google.mlkit:text-recognition-chinese:${readerLibs.versions.mlkitText.get()}")
    implementation("com.google.mlkit:text-recognition-korean:${readerLibs.versions.mlkitText.get()}")
    implementation(readerLibs.kotlinx.datetime)
    implementation(readerLibs.androidx.lifecycle.viewmodel.compose)
    implementation(readerLibs.androidx.lifecycle.viewmodel.navigation3)
    implementation(readerLibs.androidx.compose.animation)
    implementation(readerLibs.androidx.compose.foundation)
    implementation(readerLibs.androidx.constraintlayout.compose)
    implementation(readerLibs.androidx.compose.ui.viewbinding)
    implementation(readerLibs.androidx.navigation3.runtime)
    implementation(readerLibs.androidx.navigation3.ui)
    // 显式保持 navigationevent 1.2 系列，保留已分离输入的预测式返回崩溃修复。
    implementation(readerLibs.androidx.navigationevent)
    implementation(readerLibs.androidx.navigationevent.compose)
    implementation(readerLibs.androidx.compose.adaptive)
    implementation(readerLibs.androidx.compose.adaptive.layout)
    implementation(readerLibs.androidx.compose.adaptive.navigation)
    implementation(readerLibs.androidx.navigation.compose)
    implementation(readerLibs.androidx.compose.material)
    implementation(readerLibs.compose.materialIcons)
    implementation(platform(readerLibs.koin.bom))
    implementation(readerLibs.koin.core)
    implementation(readerLibs.koin.android)
    implementation(readerLibs.koin.compose)
    implementation(readerLibs.koin.compose.viewmodel)
    implementation(readerLibs.reorderable)
    implementation(readerLibs.material.kolor)
    implementation(readerLibs.haze.core)
    implementation(readerLibs.haze.blur)
    implementation(readerLibs.miuix.ui.android)
    implementation(readerLibs.miuix.preference.android)
    implementation(readerLibs.miuix.icons.android)
    implementation(readerLibs.miuix.blur.android)
    implementation(readerLibs.miuix.core)
    implementation(readerLibs.capsule)
    implementation(readerLibs.backdrop)
    implementation(readerLibs.lyricViewx)
    implementation(readerLibs.timber)
}
