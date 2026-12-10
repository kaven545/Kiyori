import com.android.build.api.variant.ApplicationAndroidComponentsExtension
import com.android.build.api.variant.LibraryAndroidComponentsExtension
import com.kiyori.buildlogic.reader.ReaderMarkdownTransform
import com.kiyori.buildlogic.tasks.WebToAppGeckoTransform

buildscript {
    val objectboxVersion = "5.4.2"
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
    alias(readerLibs.plugins.ksp) apply false
    alias(readerLibs.plugins.room) apply false
    alias(readerLibs.plugins.aboutlibraries.android) apply false
}

// 单一版本来源也约束固定 gitlink 的 terminal。
// finalizeDsl 在模块自己的配置之后执行，避免生成目录或子模块出现未记录修改。
subprojects {
    // 变换注册在消费者项目；app 打包与 reader 单测必须解析同一份隔离制品。
    dependencies {
        attributesSchema.attribute(WebToAppGeckoTransform.attribute)
        artifactTypes.maybeCreate("aar").attributes.attribute(WebToAppGeckoTransform.attribute, "original")
        registerTransform(WebToAppGeckoTransform::class) {
            from.attribute(WebToAppGeckoTransform.attribute, "original")
            to.attribute(WebToAppGeckoTransform.attribute, "embedded")
        }
        attributesSchema.attribute(ReaderMarkdownTransform.attribute)
        ReaderMarkdownTransform.modules.filter { it.startsWith("io.noties.markwon:") }.forEach { module ->
            components.withModule(module) {
                allVariants {
                    withDependencies {
                        filter { it.group == "io.noties.markwon" }.forEach { dependency ->
                            dependency.attributes { attribute(ReaderMarkdownTransform.attribute, "embedded") }
                        }
                    }
                }
            }
        }
        artifactTypes.maybeCreate("aar").attributes.attribute(ReaderMarkdownTransform.attribute, "original")
        artifactTypes.configureEach {
            if (name in setOf("aar", "jar")) attributes.attribute(ReaderMarkdownTransform.attribute, "original")
        }
        registerTransform(ReaderMarkdownTransform::class) {
            from.attribute(ReaderMarkdownTransform.attribute, "original")
            to.attribute(ReaderMarkdownTransform.attribute, "embedded")
        }
    }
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
