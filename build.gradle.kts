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
    // 集中输出但按完整模块 ID 隔离，避免各模块覆盖彼此的中间产物。
    layout.buildDirectory.set(rootProject.layout.buildDirectory.dir("android/${path.removePrefix(":").replace(':', '/')}"))
    val nativeStateDirectory = rootProject.layout.projectDirectory.dir(".cxx/android/${path.removePrefix(":").replace(':', '/')}")
    val selectedNdk = providers.gradleProperty("kiyori.android.ndkVersion")
    val selectedCmake = providers.gradleProperty("kiyori.android.cmakeVersion")
    plugins.withId("com.android.application") {
        extensions.configure<ApplicationAndroidComponentsExtension> {
            finalizeDsl { dsl ->
                dsl.ndkVersion = selectedNdk.get()
                dsl.externalNativeBuild.cmake.version = selectedCmake.get()
                // AGP 要求 staging 在临时 build 之外；集中到根 .cxx，避免污染源码目录。
                dsl.externalNativeBuild.cmake.buildStagingDirectory = nativeStateDirectory.dir("staging").asFile
                dsl.defaultConfig.externalNativeBuild.cmake.arguments.add(
                    "-DKIYORI_NATIVE_SOURCE_CACHE=${nativeStateDirectory.dir("sources").asFile.invariantSeparatorsPath}"
                )
            }
        }
    }
    plugins.withId("com.android.library") {
        extensions.configure<LibraryAndroidComponentsExtension> {
            finalizeDsl { dsl ->
                dsl.ndkVersion = selectedNdk.get()
                dsl.externalNativeBuild.cmake.version = selectedCmake.get()
                dsl.externalNativeBuild.cmake.buildStagingDirectory = nativeStateDirectory.dir("staging").asFile
                dsl.defaultConfig.externalNativeBuild.cmake.arguments.add(
                    "-DKIYORI_NATIVE_SOURCE_CACHE=${nativeStateDirectory.dir("sources").asFile.invariantSeparatorsPath}"
                )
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
