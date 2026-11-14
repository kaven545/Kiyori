import com.kiyori.buildlogic.tasks.PrepareNightmareTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

val prepareNightmare = tasks.register<PrepareNightmareTask>("prepareNightmare") {
    script.set(rootProject.layout.projectDirectory.file("tools/nightmare_mobile/integration.py"))
    uiScript.set(rootProject.layout.projectDirectory.file("tools/nightmare_mobile/ui_adaptation.py"))
    sourceLock.set(layout.projectDirectory.file("upstream.json"))
    originalSources.set(layout.projectDirectory.dir("upstream"))
    foxletSources.set(layout.projectDirectory.dir("foxlet"))
    nativeArchive.set(rootProject.layout.projectDirectory.file(".cxx/android/nightmare/inputs/nightmare-1.6.293.apk"))
    nativeScript.set(rootProject.layout.projectDirectory.file("tools/nightmare_mobile/native_build.py"))
    nativeLock.set(rootProject.layout.projectDirectory.file("tools/nightmare_mobile/native-inputs.json"))
    nativeInputs.set(rootProject.layout.projectDirectory.dir(".cxx/android/nightmare/jni-inputs"))
    val windows = System.getProperty("os.name").lowercase().contains("windows")
    pythonExecutable.set(rootProject.file(if (windows) ".venv/Scripts/python.exe" else ".venv/bin/python").absolutePath)
    outputDirectory.set(layout.buildDirectory.dir("generated/main"))
}

android {
    namespace = "com.abrah.nightmare"
    compileSdk = 37
    compileSdkMinor = 2
    ndkVersion = providers.gradleProperty("kiyori.android.ndkVersion").get()
    defaultConfig {
        // 引擎真实下限为 API31。宿主以显式 manifest override 保持 API26 安装，
        // 所有组件由版本限定资源禁用，Launcher 也在交接前验证系统版本。
        minSdk = 31
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild {
            cmake { arguments += listOf("-DANDROID_STL=c++_static", "-DCMAKE_SHARED_LINKER_FLAGS=-Wl,-z,max-page-size=16384",
                "-DNIGHTMARE_GENERATED_SOURCE=${layout.buildDirectory.dir("generated/native-source").get().asFile.absolutePath}") }
        }
        buildConfigField("String", "VERSION_NAME", "\"1.6.294\"")
        buildConfigField("int", "VERSION_CODE", "601")
        consumerProguardFiles("consumer-rules.pro")
    }
    buildFeatures { compose = true; buildConfig = true }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = providers.gradleProperty("kiyori.android.cmakeVersion").get()
        }
    }
    testOptions { unitTests.isIncludeAndroidResources = true; targetSdk = 36 }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets {
        getByName("main") {
            kotlin.directories += layout.buildDirectory.dir("generated/main/java").get().asFile.absolutePath
            kotlin.directories += "foxlet/foxlet/src/main/kotlin"
            resources.directories += "foxlet/foxlet/src/main/resources"
            res.directories += layout.buildDirectory.dir("generated/main/res").get().asFile.absolutePath
            assets.directories += layout.buildDirectory.dir("generated/main/assets").get().asFile.absolutePath
            jniLibs.directories += layout.buildDirectory.dir("generated/main/jniLibs").get().asFile.absolutePath
        }
        getByName("test") {
            kotlin.directories += layout.buildDirectory.dir("generated/test/java").get().asFile.absolutePath
            resources.directories += "upstream/app/src/test/resources"
        }
    }
    packaging { jniLibs.keepDebugSymbols += "**/libnightmare_diffusion_core.so" }
}
tasks.matching { it.name.startsWith("compile") && it.name.endsWith("UnitTestKotlin") }.configureEach {
    dependsOn(prepareNightmare)
}
tasks.named("preBuild") { dependsOn(prepareNightmare) }
tasks.matching { it.name.startsWith("configureCMake") || it.name.startsWith("buildCMake") }.configureEach {
    dependsOn(prepareNightmare)
}
tasks.withType<Test>().configureEach {
    // Robolectric 的 Android 35+ FileDescriptor 拦截需要此 JDK27 模块导出，仅作用于测试 JVM。
    jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED", "--enable-native-access=ALL-UNNAMED")
    maxHeapSize = "2g"
    maxParallelForks = 2
    forkEvery = 30
    // AGP9 的资源 APK 配置相对于模块目录；只重定向测试产物，不改变 workingDir。
    systemProperty("nightmare.test.output", layout.buildDirectory.dir("test-workspace").get().asFile.absolutePath.replace('\\', '/'))
    systemProperty("nightmare.test.sources", layout.buildDirectory.dir("generated/test/java").get().asFile.absolutePath.replace('\\', '/'))
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

// 保留原版的独立 JVM：完整 HarnessScreen/全屏作品测试会污染后续 Compose 空闲检测。
afterEvaluate {
    val base = tasks.named<Test>("testDebugUnitTest")
    base.configure { filter { excludeTestsMatching("*ResultsFullscreenTest") } }
    val isolated = tasks.register<Test>("testResultsFullscreen") {
        val original = base.get()
        testClassesDirs = original.testClassesDirs
        classpath = original.classpath
        jvmArgumentProviders.addAll(original.jvmArgumentProviders)
        jvmArgs(original.jvmArgs ?: emptyList<String>())
        systemProperties(original.systemProperties)
        javaLauncher.set(original.javaLauncher)
        dependsOn(original.dependsOn)
        mustRunAfter(original)
        filter { includeTestsMatching("*ResultsFullscreenTest") }
    }
    base.configure { finalizedBy(isolated) }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.coroutines.android)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.onnxruntime.android)
    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.ui.test.junit4)
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.26.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.26.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-junit-rule:1.26.0")
    debugImplementation(libs.compose.ui.test.manifest)
    constraints {
        listOf("androidx.compose.runtime:runtime", "androidx.compose.runtime:runtime-saveable",
            "androidx.compose.ui:ui", "androidx.compose.ui:ui-graphics", "androidx.compose.ui:ui-text",
            "androidx.compose.ui:ui-util", "androidx.compose.ui:ui-tooling", "androidx.compose.ui:ui-tooling-preview",
            "androidx.compose.ui:ui-test", "androidx.compose.ui:ui-test-junit4", "androidx.compose.ui:ui-test-manifest",
            "androidx.compose.foundation:foundation", "androidx.compose.foundation:foundation-layout",
            "androidx.compose.material:material", "androidx.compose.material:material-ripple",
            "androidx.compose.animation:animation", "androidx.compose.animation:animation-core")
            .forEach { implementation("$it:${libs.versions.compose.train.get()}") }
    }
}
