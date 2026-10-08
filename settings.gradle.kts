pluginManagement {
    repositories {
        google()
        gradlePluginPortal()
        mavenCentral()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
        maven { url = uri("https://dl.bintray.com/rikkaw/Shizuku") }
        maven { url = uri("https://api.xposed.info/") }
        maven { url = uri("https://oss.sonatype.org/content/repositories/snapshots") }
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
