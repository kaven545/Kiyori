import com.kiyori.buildlogic.tasks.VerifyCodexRuntimeInputsTask
import java.io.File
import java.util.Properties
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

android {
    namespace = "com.kiyori.codexruntime"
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
        applicationId = "com.kiyori.codexruntime"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        ndk {
            abiFilters.addAll(listOf("arm64-v8a"))
        }
        buildConfigField("String", "CODEX_LOCK_CLI_VERSION", "\"0.178.0\"")
        buildConfigField(
            "String",
            "CODEX_LOCK_PROTOCOL_DIGEST",
            "\"7ff933f0b2690465848c50d69e18ee2a3064a62491793be3c38dd19f9c2d1224\"",
        )
    }

    buildTypes {
        val releaseSigningConfig = signingConfigs.findByName("release")
        debug {
            if (releaseSigningConfig != null) {
                signingConfig = releaseSigningConfig
            }
        }
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            if (releaseSigningConfig != null) {
                signingConfig = releaseSigningConfig
            }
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

    buildFeatures {
        compose = false
        aidl = false
        buildConfig = true
    }

    sourceSets.getByName("main").jniLibs.setSrcDirs(listOf(rootProject.file("build/agent-runtimes/codex")))
    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols.add("**/libcodex_cli.so")
            keepDebugSymbols.add("**/libcodexcode_host.so")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

val verifyCodexRuntimeInputs = tasks.register<VerifyCodexRuntimeInputsTask>("verifyCodexRuntimeInputs") {
    lockFile.set(rootProject.layout.projectDirectory.file("config/agent-runtimes/codex.lock.json"))
    requireBundledBinary.set(true)
    bundledBinaryFiles.from(fileTree(rootProject.file("build/agent-runtimes/codex/arm64-v8a")) { include("**/*.so") })
    verificationStamp.set(layout.buildDirectory.file("codex-runtime/verified-lock.txt"))
}

tasks.named("preBuild") {
    dependsOn(verifyCodexRuntimeInputs)
}

dependencies {
    implementation(project(":agent-runtime-contract"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.coroutines.core)
    implementation(libs.coroutines.android)
    testImplementation(libs.junit)
}
