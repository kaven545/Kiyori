import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(readerLibs.plugins.android.library)
}

android {
    compileSdk = 37
    namespace = "me.ag2s"
    kotlin {
        jvmToolchain {
            languageVersion.set(JavaLanguageVersion.of(27))
        }
    }
    defaultConfig {
        minSdk = 26

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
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
}

dependencies {
    implementation(readerLibs.androidx.annotation)
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
