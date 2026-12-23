pluginManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }
}
// 旧命令必须明确失败，避免把退出的混合构建误认成成功。
require(providers.gradleProperty("kiyori.flutter.foundation").orNull == null) {
    "Flutter foundation builds were retired; use :app:assembleDebug for the native Android app."
}
dependencyResolutionManagement {
    versionCatalogs {
        create("readerLibs") { from(files("libraries/reader/gradle/libs.versions.toml")) }
    }
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
        maven { url = uri("https://maven.mozilla.org/maven2/") }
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
include(":webtoapp", ":webtoapp:shell")
include(":agent-runtime-contract")
include(":codex-runtime")
include(":antigravity-runtime")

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
project(":webtoapp").projectDir = file("libraries/webtoapp")
project(":webtoapp:shell").projectDir = file("libraries/webtoapp/shell")
project(":agent-runtime-contract").projectDir = file("libraries/agent-runtime-contract")
project(":codex-runtime").projectDir = file("apps/codex-runtime")
project(":antigravity-runtime").projectDir = file("apps/antigravity-runtime")
