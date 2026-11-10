import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(readerLibs.plugins.android.library)
}

android {
    compileSdk = 37
    namespace = "com.script"
    kotlin {
        jvmToolchain {
            languageVersion.set(JavaLanguageVersion.of(27))
        }
    }
    defaultConfig {
        minSdk = 26

        consumerProguardFiles += file("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        checkDependencies = true
        targetSdk = 37
    }
    testOptions {
        targetSdk = 37
    }
    tasks.withType<JavaCompile>().configureEach {
        options.compilerArgs.add("-Xlint:deprecation")
    }
}

dependencies {
    api(readerLibs.mozilla.rhino)

    implementation(readerLibs.kotlinx.coroutines.core)
    implementation(readerLibs.okhttp)
    implementation(readerLibs.androidx.collection)
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
