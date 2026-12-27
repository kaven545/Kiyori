import com.kiyori.buildlogic.tasks.PrepareWebToAppTask
import com.kiyori.buildlogic.tasks.BuildMuslBridgeTask
import com.kiyori.buildlogic.tasks.SyncNativeExecutableJniLibsTask
import java.io.File
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(readerLibs.plugins.ksp)
}
val isFdroidBuild = false
val prepareWebToApp = tasks.register<PrepareWebToAppTask>("prepareWebToApp") {
    script.set(rootProject.layout.projectDirectory.file("tools/webtoapp/integration.py"))
    sourceLock.set(layout.projectDirectory.file("upstream.json"))
    sourcePatches.set(layout.projectDirectory.file("source-patches.json"))
    upstream.set(layout.projectDirectory.dir("upstream"))
    val windows = System.getProperty("os.name").lowercase().contains("windows")
    python.set(rootProject.file(if (windows) ".venv/Scripts/python.exe" else ".venv/bin/python").absolutePath)
    output.set(layout.buildDirectory.dir("generated/main"))
}
android {
    namespace = "com.webtoapp"
    compileSdk = 37
    compileSdkMinor = 2
    defaultConfig {
        minSdk = 26
        buildConfigField("boolean", "SHELL_RUNTIME_ONLY", "false")
        buildConfigField("boolean", "FDROID", "false")
        buildConfigField("String", "VERSION_NAME", "\"2.9.9\"")
        buildConfigField("int", "VERSION_CODE", "93")
        ndk { abiFilters += "arm64-v8a" }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    sourceSets.getByName("main") {
        manifest.srcFile(layout.buildDirectory.file("generated/main/AndroidManifest.xml").get().asFile)
        kotlin.directories += layout.buildDirectory.dir("generated/main/java").get().asFile.absolutePath
        res.directories += layout.buildDirectory.dir("generated/main/res").get().asFile.absolutePath
        assets.directories += layout.buildDirectory.dir("generated/main/assets").get().asFile.absolutePath
        java.srcDir(layout.buildDirectory.dir("generated/proto/java").get().asFile)
    }
    externalNativeBuild { cmake { path = file("upstream/app/src/main/cpp/CMakeLists.txt") } }
    testOptions { unitTests.isIncludeAndroidResources = true }
}
// Robolectric 的 native runtime 需要显式授权，仅作用于宿主测试 JVM。
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}
ksp { arg("room.schemaLocation", layout.buildDirectory.dir("generated/schemas").get().asFile.absolutePath) }
tasks.named("preBuild") { dependsOn(prepareWebToApp) }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
val protocInput = configurations.create("webToAppProtoc") { isTransitive = false }
val protoDefinitions = configurations.create("webToAppProtoDefinitions") { isTransitive = false }
val protocPlatform = when {
    System.getProperty("os.name").lowercase().contains("windows") -> "windows-x86_64"
    System.getProperty("os.name").lowercase().contains("mac") -> "osx-aarch_64"
    else -> "linux-x86_64"
}
dependencies {
    add(protocInput.name, "com.google.protobuf:protoc:3.25.5:$protocPlatform@exe")
    add(protoDefinitions.name, "com.google.protobuf:protobuf-java:3.25.5")
}
val generateProtos = tasks.register<com.kiyori.buildlogic.tasks.GenerateWebToAppProtoTask>("generateWebToAppProtos") {
    compiler.set(layout.file(protocInput.elements.map { it.single().asFile }))
    definitions.set(layout.file(protoDefinitions.elements.map { it.single().asFile }))
    sources.set(layout.projectDirectory.dir("upstream/app/src/main/proto"))
    output.set(layout.buildDirectory.dir("generated/proto/java"))
}
tasks.named("preBuild") { dependsOn(generateProtos) }
val shellApk = project(":webtoapp:shell").layout.buildDirectory.file("outputs/apk/release/shell-release.apk")
val syncShellTemplate = tasks.register<Sync>("syncShellTemplate") {
    dependsOn(":webtoapp:shell:assembleRelease")
    from(shellApk) { rename { "webview_shell.apk" } }
    into(layout.buildDirectory.dir("generated/templateAssets/template"))
}
android.sourceSets.getByName("main").assets.directories += layout.buildDirectory.dir("generated/templateAssets").get().asFile.absolutePath
tasks.named("preBuild") { dependsOn(syncShellTemplate) }

dependencies {
    implementation(platform(readerLibs.koin.bom))
    implementation(readerLibs.koin.compose.viewmodel)

    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation("androidx.documentfile:documentfile:1.0.1")

    implementation(readerLibs.protobuf.javalite)

    implementation("com.google.android.material:material:1.10.0")
    implementation("androidx.activity:activity-compose:1.8.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.6.2")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.6.2")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.6.2")

    implementation(platform(libs.compose.bom))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation(libs.compose.material3)

    implementation(libs.compose.material.icons.extended)
    implementation("androidx.navigation:navigation-compose:2.7.5")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    ksp("androidx.room:room-compiler:2.7.2")

    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.7.3")

    implementation("io.coil-kt:coil-compose:2.5.0")
    implementation("io.coil-kt:coil-video:2.5.0")

    implementation("com.google.code.gson:gson:2.10.1")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")

    if (!isFdroidBuild) {
        implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
        implementation("com.google.firebase:firebase-messaging")
    }

    implementation(libs.bouncycastle.bcpkix)
    implementation(libs.bouncycastle.bcprov)

    implementation(readerLibs.koin.android)
    implementation(readerLibs.koin.compose)

    implementation("androidx.webkit:webkit:1.15.0")

    implementation("androidx.datastore:datastore-preferences:1.2.1")
    implementation("androidx.datastore:datastore-preferences-proto:1.2.1")

    implementation("org.apache.commons:commons-compress:1.26.0")
    implementation("org.tukaani:xz:1.9")

    implementation(libs.android.apksig)

    if (!isFdroidBuild) implementation("org.mozilla.geckoview:geckoview-arm64-v8a:142.0.20250827004350") { attributes { attribute(com.kiyori.buildlogic.tasks.WebToAppGeckoTransform.attribute, "embedded") } }

    compileOnly(fileTree(rootProject.file("libraries/reader/app/cronetlib")) { include("*.aar", "*.jar") })

    if (!isFdroidBuild) {
        implementation("androidx.credentials:credentials:1.5.0")
        implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
        implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    }

    implementation("androidx.media:media:1.7.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.7.3")
    testImplementation("com.google.truth:truth:1.1.5")
    testImplementation(libs.robolectric)
    testImplementation(libs.mockito.core)
    testImplementation("androidx.test:core:1.5.0")

    androidTestImplementation("androidx.test.ext:junit:1.1.5")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.5.1")
}
val muslBridgeTask = tasks.register<BuildMuslBridgeTask>("buildMuslBridge") {
    group = "build"
    description = "Builds the patched musl dynamic linker (libmusl-linker.so) with the W^X exec bridge into generated jniLibs."
    muslVersion.set("1.2.5")
    muslSha256.set("a9a118bbe84d8764da0ea0d28b3ab3fae8477fc7e4085d90102b8596fc7c75e4")
    patches.from(rootProject.file("libraries/webtoapp/upstream/scripts/patches/musl-1.2.5-wta-exec-bridge.patch"))
    x80ShimFile.set(rootProject.file("libraries/webtoapp/upstream/scripts/musl-bridge/wta_mulxc3.c"))
    val hostTag = when {
        File.separatorChar == '\\' -> "windows-x86_64"
        System.getProperty("os.name").lowercase().contains("mac") -> "darwin-x86_64"
        else -> "linux-x86_64"
    }
    if (hostTag == "windows-x86_64") {
        windowsMake.set(File(File(androidComponents.sdkComponents.sdkDirectory.get().asFile, "ndk/${providers.gradleProperty("kiyori.android.ndkVersion").get()}"), "prebuilt/$hostTag/bin/make.exe"))
        patches.from(rootProject.file("libraries/webtoapp/upstream/scripts/patches/musl-1.2.5-windows-link.patch"))
    }
    ndkToolchainDir.set(File(File(androidComponents.sdkComponents.sdkDirectory.get().asFile, "ndk/${providers.gradleProperty("kiyori.android.ndkVersion").get()}"), "toolchains/llvm/prebuilt/$hostTag"))
    workDir.set(layout.buildDirectory.dir("musl-bridge"))
    outputDir.set(layout.buildDirectory.dir("generated/jniLibs/muslBridge"))
}

val nativeExecutableAbis = android.defaultConfig.ndk.abiFilters.toSet()
androidComponents {
    onVariants { variant ->
        val capName = variant.name.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        val variantBuildTypeName = variant.buildType ?: "release"
        val cxxBuildType = if (variantBuildTypeName.equals("debug", ignoreCase = true)) "Debug" else "RelWithDebInfo"
        val nativeBuildTaskName = "buildCMake$cxxBuildType"

        tasks.matching { it.name == "merge${capName}NativeLibs" }.configureEach {
            dependsOn(muslBridgeTask)
        }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(
            muslBridgeTask,
            BuildMuslBridgeTask::outputDir
        )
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

        tasks.matching { it.name == "merge${capName}NativeLibs" }.configureEach {
            dependsOn(syncNodeLauncherTask)
            dependsOn(syncGoLoaderTask)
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
