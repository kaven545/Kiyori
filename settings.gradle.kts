pluginManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }
}
val flutterFoundation = providers.gradleProperty("kiyori.flutter.foundation").orNull.let {
    require(it == null || it in listOf("true", "false")) { "kiyori.flutter.foundation must be true or false" }
    it == "true"
}
if (flutterFoundation) {
    val optedOut = providers.gradleProperty("android.newDsl.optOut").orNull?.split(",")?.toSet().orEmpty()
    require(setOf(":app", ":flutter").all { it in optedOut }) {
        "Pinned Flutter Add-to-app requires -Pandroid.newDsl.optOut=:app,:flutter; use tools/cross_platform/build_android.py --foundation."
    }
}
dependencyResolutionManagement {
    versionCatalogs {
        create("readerLibs") { from(files("libraries/reader/gradle/libs.versions.toml")) }
    }
    // Flutter 的官方 source plugin 会声明引擎 Maven 源；只在明确验证构建中允许声明，
    // 仍优先使用这里的集中源，普通产品构建保持原有禁止项目源的约束。
    repositoriesMode.set(if (flutterFoundation) RepositoriesMode.PREFER_SETTINGS else RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
        maven { url = uri("https://dl.bintray.com/rikkaw/Shizuku") }
        maven { url = uri("https://api.xposed.info/") }
        maven { url = uri("https://oss.sonatype.org/content/repositories/snapshots") }
        if (flutterFoundation) {
            maven { url = uri("${System.getenv("FLUTTER_STORAGE_BASE_URL") ?: "https://storage.googleapis.com"}/download.flutter.io") }
        }
    }
}

rootProject.name = "Kiyori"
include(":app")
include(":dragonbones")
include(":terminal")
include(":mnn")
include(":llama")
include(":mmd")
include(":fbx")
include(":showerclient")
include(":quickjs")
include(":reader", ":reader:book", ":reader:rhino")
include(":nightmare")

// Logical module identities stay stable; directories describe repository roles.
project(":app").projectDir = file("apps/android")
project(":dragonbones").projectDir = file("libraries/dragonbones")
project(":terminal").projectDir = file("libraries/terminal")
project(":mnn").projectDir = file("libraries/mnn")
project(":llama").projectDir = file("libraries/llama")
project(":mmd").projectDir = file("libraries/mmd")
project(":fbx").projectDir = file("libraries/fbx")
project(":showerclient").projectDir = file("libraries/shower")
project(":quickjs").projectDir = file("libraries/quickjs")
project(":reader").projectDir = file("libraries/reader/app")
project(":reader:book").projectDir = file("libraries/reader/modules/book")
project(":reader:rhino").projectDir = file("libraries/reader/modules/rhino")
project(":nightmare").projectDir = file("libraries/nightmare")

if (flutterFoundation) {
    val moduleLoader = file("apps/flutter_module/.android/include_flutter.groovy")
    require(moduleLoader.isFile) { "Run pinned Flutter pub get in apps/flutter_module before the foundation build." }
    apply(from = moduleLoader)
    include(":flutterFoundation")
    project(":flutterFoundation").projectDir = file("apps/android/foundation/manifest")
}
