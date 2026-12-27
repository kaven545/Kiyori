
import com.kiyori.buildlogic.tasks.GenerateShellStringsTask
import com.kiyori.buildlogic.tasks.SyncNativeExecutableJniLibsTask
plugins {
    id("com.android.application")
    alias(libs.plugins.kotlin.compose)
}

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

val isFdroidBuild: Boolean = run {
    val raw = findProperty("fdroid")?.toString()?.trim()?.lowercase()
    raw != null && raw != "false" && raw != "0" && raw != "no"
}

if (isFdroidBuild) {
    configurations.configureEach {
        exclude(group = "com.google.android.gms")
        exclude(group = "com.google.firebase")
        exclude(group = "com.google.android.libraries.identity.googleid")
    }
}

android {
    if (isFdroidBuild) {
        dependenciesInfo {
            includeInApk = false
            includeInBundle = false
        }
    }

    namespace = "com.webtoapp"
    compileSdk = 37
    compileSdkMinor = 2

    defaultConfig {
        applicationId = "com.webtoapp"
        minSdk = 23

        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        buildConfigField("boolean", "SHELL_RUNTIME_ONLY", "true")
        buildConfigField("boolean", "FDROID", isFdroidBuild.toString())


        vectorDrawables {
            useSupportLibrary = true
        }

        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
        }

        externalNativeBuild {
            cmake {
            }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("../upstream/app/src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    signingConfigs {
        getByName("debug") {
            enableV1Signing = false
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = if (isFdroidBuild) null else signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "../upstream/shell/proguard-rules.pro",
                "../upstream/app/src/godot/godot-proguard.pro"
            )
        }
    }

    sourceSets {
        getByName("main") {
            manifest.srcFile("../upstream/shell/src/main/AndroidManifest.xml")

            java.srcDirs(
                "../upstream/shell/src/main/java-overrides",
                "../upstream/app/src/godot/java",
                "${layout.buildDirectory.get().asFile}/generated/shellRuntimeSrc",
                "${layout.buildDirectory.get().asFile}/generated/shellStrings",
            )
            res.srcDirs("../upstream/app/src/main/res")
            assets.srcDirs("../upstream/shell/src/main/assets", "${layout.buildDirectory.get().asFile}/generated/shellRuntimeAssets")
        }
        if (isFdroidBuild) {
            getByName("debug") {
                manifest.srcFile("src/fdroid/AndroidManifest.xml")
            }
            getByName("release") {
                manifest.srcFile("src/fdroid/AndroidManifest.xml")
            }
        }
    }

    splits {
        abi {
            isEnable = false
        }
    }

    bundle {
        language {
            enableSplit = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }



    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {

        disable += "NullSafeMutableLiveData"

        disable += "ExpiredTargetSdkVersion"
        disable += "ExpiringTargetSdkVersion"
        disable += "OldTargetApi"
        abortOnError = false
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "META-INF/**/*.txt"
            excludes += "META-INF/**/LICENSE"
            excludes += "META-INF/**/NOTICE"
            excludes += "assets/omni.ja"
            excludes += "**/omni.ja"
            excludes += "**/org/bouncycastle/pqc/**"
        }
        jniLibs {
            useLegacyPackaging = true

            excludes += "**/libxul.so"
            excludes += "**/libmozglue.so"
            excludes += "**/libgeckoffi.so"
            excludes += "**/libmozavutil.so"
            excludes += "**/libmozavcodec.so"

            excludes += "**/libgkcodecs.so"
            excludes += "**/libminidump_analyzer.so"
            excludes += "**/libnss3.so"
            excludes += "**/libfreebl3.so"
            excludes += "**/libsoftokn3.so"
            excludes += "**/liblgpllibs.so"
            excludes += "**/libplugin-container.so"
            excludes += "**/libcrashhelper.so"

            excludes += "**/libphp.so"

            excludes += "**/libstatic_exec.so"

            excludes += "**/libc++_shared.so"
            excludes += "**/libgodot_android.so"

            excludes += "**/libcronet*.so"
        }
    }
    androidResources {
        ignoreAssetsPattern = ""

        localeFilters += listOf("zh", "en", "ar")
    }
}

val syncShellRuntimeSources = tasks.register<Sync>("syncShellRuntimeSources") {
    description = "Sync runtime-only Kotlin sources from app module to shell"
    group = "build"

    from("../upstream/app/src/main/java")
    if (isFdroidBuild) {
        from("../upstream/app/src/fdroid/java")
    } else {
        from("../upstream/app/src/google/java")
    }

    include(

        "**/ui/shell/**",
        "**/ui/theme/**",
        "**/ui/shared/**",
        "**/ui/design/**",
        "**/ui/plugin/**",

        "**/core/shell/**",
        "**/core/activation/**",
        "**/core/announcement/**",
        "**/core/adblock/**",
        "**/core/webview/**",
        "**/core/crypto/**",
        "**/core/i18n/**",
        "**/core/logging/**",
        "**/core/dns/**",
        "**/core/floatingwindow/**",
        "**/core/privacy/**",
        "**/core/appearance/**",
        "**/core/perf/**",
        "**/core/port/**",
        "**/core/extension/**",
        "**/core/plugin/**",
        "**/core/notification/**",
        "**/core/bgm/**",
        "**/core/engine/**",
        "**/core/script/**",
        "**/core/network/**",
        "**/core/errorpage/**",
        "**/core/golang/**",
        "**/core/python/**",
        "**/core/nodejs/**",
        "**/core/php/**",
        "**/core/wordpress/**",
        "**/core/autostart/**",
        "**/core/background/**",
        "**/core/linux/**",
        "**/core/download/**",
        "**/core/kernel/**",
        "**/core/share/**",

        "com/webtoapp/data/model/**",
        "com/webtoapp/data/converter/**",

        "**/ui/components/announcement/AnnouncementTemplates.kt",
        "**/ui/components/PremiumComponents.kt",
        "**/ui/components/EnhancedActivationDialog.kt",
        "**/ui/components/RemainingDaysNoticeDialog.kt",
        "**/ui/components/WebSwipeRefreshLayout.kt",
        "**/ui/components/VirtualNavigationBar.kt",
        "**/ui/components/StatusBarBackground.kt",
        "**/ui/components/LongPressMenu.kt",
        "**/ui/components/AutoRefreshCountdownOverlay.kt",

        "**/util/**"
    )

    exclude(

        "**/WebToAppApplication.kt",
        "**/core/kernel/BrowserIdentity.kt",

        "**/core/crypto/EncryptedApkBuilder.kt",
        "**/core/crypto/SecurityInitializer.kt",

        "**/core/autostart/AutoStartLauncher.kt",
        "**/core/autostart/BootReceiver.kt",
        "**/core/autostart/ScheduledStartReceiver.kt",

        "**/util/FaviconFetcher.kt",
        "**/util/UrlMetadataFetcher.kt",
        "**/util/MediaStorage.kt",
        "**/util/ZipProjectImporter.kt",
        "**/util/HtmlProjectHelper.kt",
        "**/util/OfflineManager.kt",

        "**/core/frontend/GitHubRepoFetcher.kt",

        "**/core/plugin/PluginStore.kt",
        "**/core/plugin/PluginImporter.kt",
        "**/core/plugin/PluginMigrator.kt",
        "**/core/plugin/ChromePluginRows.kt",

        "**/core/linux/StaticExecProcess.kt",
        "**/core/linux/NativeNodeEngine.kt",
        "**/core/linux/HtmlProjectOptimizer.kt",
        "**/core/linux/PerformanceOptimizerApk.kt",
        "**/core/linux/LinuxEnvironmentManager.kt",
        "**/core/linux/LocalBuildEnvironment.kt",
        "**/core/linux/NodeProjectBuilder.kt",
        "**/core/linux/PureBuildEngine.kt",

        "**/core/i18n/Strings*.kt",

        "**/core/i18n/HostLanguage.kt",

        "**/core/scraper/**",
        "**/core/frontend/**",
        "**/core/sample/**",
        "**/core/php/PhpSampleManager.kt",
        "**/core/nodejs/NodeSampleManager.kt",
        "**/core/wordpress/WordPressSampleManager.kt",
        "**/core/python/PythonSampleManager.kt",
        "**/core/golang/GoSampleManager.kt"
    )

    into(layout.buildDirectory.dir("generated/shellRuntimeSrc"))
}

tasks.named("preBuild") { dependsOn(syncShellRuntimeSources) }


val generateShellStrings = tasks.register<GenerateShellStringsTask>("generateShellStrings") {
    description = "Generate reduced Strings*.kt for shell runtime (referenced members only)"
    group = "build"
    dependsOn(syncShellRuntimeSources)

    val windows = providers.systemProperty("os.name").get().lowercase().contains("windows")
    val interpreter = if (windows) ".venv/Scripts/python.exe" else ".venv/bin/python"
    pythonExecutable.set(rootProject.layout.projectDirectory.file(interpreter).asFile.absolutePath)
    script.set(rootProject.layout.projectDirectory.file("libraries/webtoapp/upstream/scripts/generate_shell_strings.py"))
    i18nDir.set(rootProject.layout.projectDirectory.dir("libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/core/i18n"))
    syncedSrcDir.set(layout.buildDirectory.dir("generated/shellRuntimeSrc"))
    overridesDir.set(layout.projectDirectory.dir("../upstream/shell/src/main/java-overrides"))
    outDir.set(layout.buildDirectory.dir("generated/shellStrings"))
}

tasks.named("preBuild") { dependsOn(generateShellStrings) }

val syncShellRuntimeAssets = tasks.register<Copy>("syncShellRuntimeAssets") {
    description = "Mirror runtime-only asset files from app module to shell template (single source of truth: app/src/main/assets)."
    group = "build"

    from("../upstream/app/src/main/assets") {

        include("php_router_server.php")

        include("web_extensions/**")
    }

    into(layout.buildDirectory.dir("generated/shellRuntimeAssets"))
}

tasks.named("preBuild") { dependsOn(syncShellRuntimeAssets) }

tasks.matching { it.name == "mergeReleaseAssets" }.configureEach {
    doLast {
        val mergedAssetsDir = outputs.files.files.firstOrNull { it.isDirectory }
        val omniJa = mergedAssetsDir?.resolve("omni.ja")
        if (omniJa != null && omniJa.exists()) {
            val sizeKb = omniJa.length() / 1024
            if (omniJa.delete()) {
                logger.lifecycle("[shell-slim] Removed bundled GeckoView omni.ja from template assets (${sizeKb} KB)")
            } else {
                logger.warn("[shell-slim] Failed to remove omni.ja from $mergedAssetsDir")
            }
        }
    }
}


val nativeExecutableAbis = android.defaultConfig.ndk.abiFilters.toSet()
androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        variant.outputs.single().outputFileName.set("shell-release.apk")
    }

    onVariants { variant ->
        val capName = variant.name.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        val variantBuildTypeName = variant.buildType ?: "release"
        val cxxBuildType = if (variantBuildTypeName.equals("debug", ignoreCase = true)) "Debug" else "RelWithDebInfo"
        val nativeBuildTaskName = "buildCMake$cxxBuildType"
        val syncNodeLauncherTask = tasks.register<SyncNativeExecutableJniLibsTask>("syncNodeLauncherJniLibs$capName") {
            group = "build"
            description = "Copies ABI-specific node launcher executables into generated jniLibs for ${variant.name}."
            variantName.set(variant.name)
            buildTypeName.set(variantBuildTypeName)
            expectedAbis.set(nativeExecutableAbis)
            executableName.set("node_launcher")
            packagedLibraryName.set("libnode_launcher.so")
            cxxRoot.set(layout.buildDirectory.dir("intermediates/cxx/$cxxBuildType"))
            outputDir.set(layout.buildDirectory.dir("generated/jniLibs/nodeLauncher/${variant.name}"))
            dependsOn(nativeBuildTaskName)
        }

        val syncGoLoaderTask = tasks.register<SyncNativeExecutableJniLibsTask>("syncGoExecLoaderJniLibs$capName") {
            group = "build"
            description = "Copies ABI-specific Go exec loader executables into generated jniLibs for ${variant.name}."
            variantName.set(variant.name)
            buildTypeName.set(variantBuildTypeName)
            expectedAbis.set(nativeExecutableAbis)
            executableName.set("go_exec_loader")
            packagedLibraryName.set("libgo_exec_loader.so")
            cxxRoot.set(layout.buildDirectory.dir("intermediates/cxx/$cxxBuildType"))
            outputDir.set(layout.buildDirectory.dir("generated/jniLibs/goExecLoader/${variant.name}"))
            dependsOn(nativeBuildTaskName)
        }


        variant.sources.jniLibs?.addGeneratedSourceDirectory(
            syncNodeLauncherTask,
            SyncNativeExecutableJniLibsTask::outputDir
        )
        variant.sources.jniLibs?.addGeneratedSourceDirectory(
            syncGoLoaderTask,
            SyncNativeExecutableJniLibsTask::outputDir
        )
    }
}

dependencies {

    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation("androidx.documentfile:documentfile:1.0.1")

    if (!isFdroidBuild) {
        implementation("androidx.credentials:credentials:1.5.0")
        implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
        implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    }

    implementation("com.google.android.material:material:1.10.0")
    implementation("androidx.activity:activity-compose:1.8.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.6.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.6.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.6.2")

    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3:1.5.0-alpha17")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")

    implementation("androidx.room:room-runtime:2.7.2")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    implementation("io.coil-kt:coil-compose:2.5.0")

    implementation("com.google.code.gson:gson:2.10.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")

    if (!isFdroidBuild) {
        implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
        implementation("com.google.firebase:firebase-messaging")
    }

    implementation("org.bouncycastle:bcpkix-jdk15to18:1.78.1")
    implementation("org.bouncycastle:bcprov-jdk15to18:1.78.1")

    implementation("androidx.webkit:webkit:1.15.0")

    implementation("androidx.datastore:datastore-preferences:1.0.0")

    implementation("org.apache.commons:commons-compress:1.26.0")
    implementation("org.tukaani:xz:1.9")

    if (!isFdroidBuild) implementation("org.mozilla.geckoview:geckoview-arm64-v8a:142.0.20250827004350") { attributes { attribute(com.kiyori.buildlogic.tasks.WebToAppGeckoTransform.attribute, "embedded") } }

    implementation("org.chromium.net:cronet-embedded:143.7445.0")

    implementation("androidx.media:media:1.7.0")
    implementation("org.godotengine:godot:4.7.1.stable")
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

android.packaging.resources.pickFirsts += "META-INF/LICENSE.md"
android.sourceSets.getByName("main").res.directories += "../upstream/shell/src/main/res"
android.sourceSets.getByName("main").kotlin.directories += listOf(
    "../upstream/shell/src/main/java-overrides", "../upstream/app/src/godot/java",
    layout.buildDirectory.dir("generated/shellRuntimeSrc").get().asFile.absolutePath,
    layout.buildDirectory.dir("generated/shellStrings").get().asFile.absolutePath,
)

android.sourceSets.getByName("main").kotlin.directories += "../src/main/java/com/webtoapp/core/kernel"
