import java.util.Properties
import groovy.json.JsonSlurper
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) {
        file.inputStream().use(::load)
    }
}

val lockFile = rootProject.file("config/agent-runtimes/antigravity.lock.json")
val lock = JsonSlurper().parse(lockFile) as Map<*, *>
val nativeDir = rootProject.file("build/agent-runtimes/antigravity/jniLibs")

// 仅复用无宿主依赖的 ACP 实现，验证 APK 不链接主应用或其账号、文件、工具服务。
// Only the existing ARM64 executable, never the host terminal service or its data.
val shellDir = layout.buildDirectory.dir("generated/acpShell").get().asFile
val stageShell = tasks.register<Sync>("stageAcpShell") {
    from(rootProject.file("libraries/terminal/src/main/jniLibs")) {
        include("arm64-v8a/libbash.so")
    }
    into(shellDir)
}

val protocolDir = layout.buildDirectory.dir("generated/probeAcp").get().asFile
val stageProtocol = tasks.register<Sync>("stageProbeAcp") {
    from(rootProject.file("apps/android/src/main/java/com/kiyori/platform/engines/acp")) {
        include("AcpTransport.kt", "AcpConnection.kt", "AcpSessionClient.kt")
    }
    into(protocolDir)
}

android {
    namespace = "com.kiyori.antigravityruntime"
    compileSdk = 37
    compileSdkMinor = 2
    signingConfigs {
        val releaseKeystorePath = localProperties.getProperty("RELEASE_STORE_FILE")
        val releaseStorePassword = localProperties.getProperty("RELEASE_STORE_PASSWORD")
        val releaseKeyAlias = localProperties.getProperty("RELEASE_KEY_ALIAS")
        val releaseKeyPassword = localProperties.getProperty("RELEASE_KEY_PASSWORD")

        if (releaseKeystorePath != null &&
            releaseStorePassword != null &&
            releaseKeyAlias != null &&
            releaseKeyPassword != null &&
            File(releaseKeystorePath).exists()
        ) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    defaultConfig {
        applicationId = "com.kiyori.antigravityruntime"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        ndk { abiFilters.add("arm64-v8a") }
        buildConfigField("String", "AGY_VERSION", "\"${lock["version"]}\"")
    }
    buildFeatures {
        buildConfig = true
    }
    // 本地验证包会持有真实登录状态，关闭调试器附加。
    buildTypes {
        debug {
            isDebuggable = false
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
        create("clone") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".clone"
            matchingFallbacks += listOf("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets.getByName("main") {
        kotlin.srcDir(protocolDir)
        jniLibs.srcDir(nativeDir)
        jniLibs.srcDir(shellDir)
    }
    packaging.jniLibs {
        useLegacyPackaging = true
        keepDebugSymbols.add("**/libantigravity_cli.so")
        keepDebugSymbols.add("**/libbash.so")
    }
}

androidComponents.beforeVariants { variant ->
    if (variant.buildType == "release") variant.enable = false
}

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

tasks.named("preBuild") { dependsOn(stageProtocol) }

val verifyBinary = tasks.register<Exec>("verifyAntigravityInput") {
    val python = if (File.separatorChar == '\\') ".venv/Scripts/python.exe" else ".venv/bin/python"
    workingDir(rootProject.projectDir)
    commandLine(rootProject.file(python), "-B", "tools/android/prepare_antigravity_runtime.py", "--verify")
}

tasks.matching { it.name in setOf("mergeDebugJniLibFolders", "mergeCloneJniLibFolders") }.configureEach {
    dependsOn(verifyBinary, stageShell)
}

dependencies {
    implementation(project(":agent-runtime-contract"))
    implementation(libs.coroutines.android)
    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}
