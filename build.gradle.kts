import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension

buildscript {
    val objectboxVersion by extra("5.3.0")
    repositories {
        mavenCentral()
    }
    dependencies {
        classpath("io.objectbox:objectbox-gradle-plugin:$objectboxVersion")
    }
}

// Top-level build file where you can add configuration options common to all sub-projects/modules.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.legacy.kapt) apply false
    alias(libs.plugins.kotlin.parcelize) apply false
}

// 单一版本来源也约束固定 gitlink 的 terminal 和 Flutter 生成模块。
// finalizeDsl 在模块自己的配置之后执行，避免生成目录或子模块出现未记录修改。
subprojects {
    val selectedNdk = providers.gradleProperty("kiyori.android.ndkVersion")
    val selectedCmake = providers.gradleProperty("kiyori.android.cmakeVersion")
    plugins.withId("com.android.application") {
        extensions.configure<ApplicationAndroidComponentsExtension> {
            finalizeDsl { dsl ->
                dsl.ndkVersion = selectedNdk.get()
                dsl.externalNativeBuild.cmake.version = selectedCmake.get()
            }
        }
    }
    plugins.withId("com.android.library") {
        extensions.configure<LibraryAndroidComponentsExtension> {
            finalizeDsl { dsl ->
                dsl.ndkVersion = selectedNdk.get()
                dsl.externalNativeBuild.cmake.version = selectedCmake.get()
            }
        }
    }
}

tasks.register("clean", Delete::class) {
    delete(rootProject.layout.buildDirectory)
}

tasks.register("assembleDebugClone") {
    dependsOn(":app:assembleClone")
    description = "Build the clone (co-installable) debug APK with package name suffix .clone"
}
