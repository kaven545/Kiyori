"""Explicit, reviewable build adapters for the locked upstream Gradle scripts."""
from pathlib import Path
import re
from integration import ROOT, MODULE, UPSTREAM, audit, write, replace_once


def extract(text: str, name: str) -> tuple[str, str]:
    pattern = rf"^abstract class {name}\b[\s\S]*?^}}\n"
    match = re.search(pattern, text, re.M)
    if not match:
        raise ValueError(f"Missing upstream task {name}")
    return text[:match.start()] + text[match.end():], match.group()


def native_executable_task(body: str) -> str:
    prefix, marker, _ = body.partition('    @TaskAction\n    fun sync() {')
    if not marker or body.count('@TaskAction') != 1:
        raise ValueError('Expected one native executable sync action')
    return prefix + '''    @get:Input
    abstract val expectedAbis: org.gradle.api.provider.SetProperty<String>

    @get:javax.inject.Inject
    abstract val fileSystem: FileSystemOperations

    @TaskAction
    fun sync() {
        val executable = executableName.get()
        val library = packagedLibraryName.get()
        val label = variantName.get() + "/" + executable
        if (executable !in setOf("node_launcher", "go_exec_loader") || library != "lib$executable.so") {
            throw GradleException("Unexpected native target for $label: $library")
        }
        val expected = expectedAbis.get().toSortedSet()
        val supported = setOf("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
        if (expected.isEmpty() || !supported.containsAll(expected)) {
            throw GradleException("Invalid ABI selection for $label: $expected")
        }

        val input = cxxRoot.get().asFile.toPath()
        val output = outputDir.get().asFile.toPath()
        val inputRoot = input.toFile().canonicalFile.toPath()
        val outputRoot = output.toFile().canonicalFile.toPath()
        if (inputRoot.startsWith(outputRoot) || outputRoot.startsWith(inputRoot)) {
            throw GradleException("Overlapping native input and output for $label")
        }

        // All ABIs for this target must belong to the same <hash>/obj/<abi>/<target> tree.
        val configurations = mutableSetOf<String>()
        val candidates = Files.walk(input).use { paths ->
            paths.iterator().asSequence().onEach { path ->
                if (Files.isSymbolicLink(path)) throw GradleException("Linked native input for $label: $path")
            }.filter { path -> path.fileName.toString() == executable }.groupBy { path ->
                val relative = input.relativize(path)
                if (relative.nameCount != 4 || relative.getName(1).toString() != "obj") {
                    throw GradleException("Unexpected CMake path for $label: $relative")
                }
                configurations.add(relative.getName(0).toString())
                relative.getName(2).toString()
            }
        }
        if (configurations.size != 1 || candidates.keys != expected || candidates.values.any { it.size != 1 }) {
            val counts = candidates.mapValues { it.value.size }.toSortedMap()
            throw GradleException("Expected one CMake configuration and one binary per ABI for $label: " +
                "configurations=$configurations, expected=$expected, found=$counts")
        }
        val binaries = expected.associateWith { abi ->
            val binary = candidates.getValue(abi).single()
            if (!Files.isRegularFile(binary, java.nio.file.LinkOption.NOFOLLOW_LINKS) || Files.size(binary) == 0L) {
                throw GradleException("Invalid native binary for $label: $binary")
            }
            binary.toFile()
        }

        // Sync only the task-owned variant directory, after checking the entire candidate set.
        if (Files.exists(output, java.nio.file.LinkOption.NOFOLLOW_LINKS) &&
            Files.walk(output).use { paths -> paths.anyMatch(Files::isSymbolicLink) }
        ) {
            throw GradleException("Linked native output for $label: $output")
        }
        fileSystem.sync {
            into(output.toFile())
            filePermissions { unix("rwxr-xr-x") }
            binaries.forEach { (abi, binary) ->
                from(binary) {
                    into(abi)
                    rename { library }
                }
            }
        }
    }
}
'''


def native_executable_wiring(text: str) -> str:
    text = replace_once(text, 'androidComponents {',
                        'val nativeExecutableAbis = android.defaultConfig.ndk.abiFilters.toSet()\nandroidComponents {',
                        'native ABI selection')
    for target in ('node_launcher', 'go_exec_loader'):
        marker = f'            executableName.set("{target}")'
        text = replace_once(text, marker, '            expectedAbis.set(nativeExecutableAbis)\n' + marker, target)
    return text


def common(text: str) -> str:
    text = text.replace('implementation("org.mozilla.geckoview:geckoview-arm64-v8a:142.0.20250827004350")',
        'implementation("org.mozilla.geckoview:geckoview-arm64-v8a:142.0.20250827004350") { attributes { attribute(com.kiyori.buildlogic.tasks.WebToAppGeckoTransform.attribute, "embedded") } }')
    text = text.replace('    id("org.jetbrains.kotlin.android")\n', '')
    text = text.replace('compileSdk = 36', 'compileSdk = 37\n    compileSdkMinor = 2')
    text = re.sub(r'    kotlinOptions \{[\s\S]*?\n    }', '', text)
    text = text.replace('versionCode = 93', 'versionCode = 1').replace('versionName = "2.9.9"', 'versionName = "0.1.0"')
    text = text.replace('"com.android.tools.build:apksig:8.3.0"', 'libs.android.apksig')
    text = text.replace('"org.bouncycastle:bcpkix-jdk15to18:1.78.1"', 'libs.bouncycastle.bcpkix')
    text = text.replace('"org.bouncycastle:bcprov-jdk15to18:1.78.1"', 'libs.bouncycastle.bcprov')
    text = text.replace('"androidx.compose.material3:material3:1.5.0-alpha17"', 'libs.compose.material3')
    text = text.replace('"androidx.compose.material:material-icons-extended:1.7.8"', 'libs.compose.material.icons.extended')
    text = text.replace('platform("androidx.compose:compose-bom:2026.06.01")', 'platform(libs.compose.bom)')
    text = text.replace('"io.insert-koin:koin-android:3.5.3"', 'readerLibs.koin.android')
    text = text.replace('"io.insert-koin:koin-androidx-compose:3.5.3"', 'readerLibs.koin.compose')
    text += '\nkotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }\n'
    return text


def shell_strings_task(body: str) -> str:
    """Preserve the locked inputs, ordered script arguments and nonzero exit contract."""
    body = replace_once(body, 'abstract class GenerateShellStringsTask : DefaultTask() {', '''package com.kiyori.buildlogic.tasks

import java.io.ByteArrayOutputStream
import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.*
import org.gradle.process.ExecOperations

abstract class GenerateShellStringsTask @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:Input
    abstract val pythonExecutable: Property<String>
''', 'shell strings task declaration')
    start = body.index('        val isWindows =')
    end = body.index('                script.get().asFile.absolutePath,', start)
    body = body[:start] + '''        val log = ByteArrayOutputStream()
        val code = exec.exec {
            commandLine(
                pythonExecutable.get(),
''' + body[end:]
    return replace_once(body, '''        )
        pb.redirectErrorStream(true)
        val proc = pb.start()
        val log = proc.inputStream.bufferedReader().readText()
        val code = proc.waitFor()
        logger.lifecycle(log.trim())''', '''            standardOutput = log
            errorOutput = log
            isIgnoreExitValue = true
        }.exitValue
        logger.lifecycle(log.toString(Charsets.UTF_8).trim())''', 'shell strings process result')


def shell_task_registration(shell: str) -> str:
    # Match the checked-in Kotlin DSL syntax without changing either sync task's behavior.
    for name, task_type in (
        ('syncShellRuntimeSources', 'Sync'),
        ('generateShellStrings', 'GenerateShellStringsTask'),
        ('syncShellRuntimeAssets', 'Copy'),
    ):
        shell = replace_once(shell, f'val {name} by tasks.registering({task_type}::class) {{',
                             f'val {name} = tasks.register<{task_type}>("{name}") {{', name)
    script = '    script.set(rootProject.layout.projectDirectory.file("scripts/generate_shell_strings.py"))'
    return replace_once(shell, script, '''    val windows = providers.systemProperty("os.name").get().lowercase().contains("windows")
    val interpreter = if (windows) ".venv/Scripts/python.exe" else ".venv/bin/python"
    pythonExecutable.set(rootProject.layout.projectDirectory.file(interpreter).asFile.absolutePath)
''' + script, 'shell strings interpreter')


def configure() -> None:
    audit()
    app = (UPSTREAM / 'app/build.gradle.kts').read_text(encoding='utf-8')
    shell = (UPSTREAM / 'shell/build.gradle.kts').read_text(encoding='utf-8')
    tasks = {}
    for name in ('SyncNativeExecutableJniLibsTask', 'BuildMuslBridgeTask'):
        app, tasks[name] = extract(app, name)
    for name in ('GenerateShellStringsTask', 'SyncNativeExecutableJniLibsTask'):
        shell, body = extract(shell, name)
        if name not in tasks:
            tasks[name] = body
        elif tasks[name] != body:
            raise ValueError(f'Host and shell disagree on the shared {name} task')
    tasks['SyncNativeExecutableJniLibsTask'] = native_executable_task(tasks['SyncNativeExecutableJniLibsTask'])
    shell = native_executable_wiring(shell)
    task_imports = '''package com.kiyori.buildlogic.tasks
import org.gradle.api.*
import org.gradle.api.file.*
import org.gradle.api.tasks.*
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.HexFormat
'''
    for name, body in tasks.items():
        task = shell_strings_task(body) if name == 'GenerateShellStringsTask' else task_imports + body
        write(ROOT / f'buildSrc/src/main/kotlin/com/kiyori/buildlogic/tasks/{name}.kt', task)
    # Retain upstream shell inclusion/exclusion lists and runtime-only string generation.
    shell = common(shell_task_registration(shell))
    # The template is an independent APK. Keep its API23-compatible Compose ABI;
    # only the embedded host library shares Kiyori's existing Compose runtime.
    shell = shell.replace('implementation(libs.compose.material3)', 'implementation("androidx.compose.material3:material3:1.5.0-alpha17")')
    shell = shell.replace('platform(libs.compose.bom)', 'platform("androidx.compose:compose-bom:2026.06.01")')
    shell = shell.replace('implementation(libs.compose.material.icons.extended)', 'implementation("androidx.compose.material:material-icons-extended:1.7.8")')
    shell = shell.replace('implementation(libs.bouncycastle.bcpkix)', 'implementation("org.bouncycastle:bcpkix-jdk15to18:1.78.1")')
    shell = shell.replace('implementation(libs.bouncycastle.bcprov)', 'implementation("org.bouncycastle:bcprov-jdk15to18:1.78.1")')
    shell = shell.replace('"../app/', '"../upstream/app/').replace('"src/main/', '"../upstream/shell/src/main/')
    shell = shell.replace('"proguard-rules.pro"', '"../upstream/shell/proguard-rules.pro"')
    shell = shell.replace('"scripts/', '"libraries/webtoapp/upstream/scripts/')
    shell = shell.replace('"app/src/main/java/com/webtoapp/core/i18n"', '"libraries/webtoapp/upstream/app/src/main/java/com/webtoapp/core/i18n"')
    shell = shell.replace('"../app/src/godot/godot-proguard.pro"', '"../upstream/app/src/godot/godot-proguard.pro"')
    shell = shell.replace('"build/generated/', '"' + (ROOT / 'build/android/webtoapp/shell/generated').as_posix() + '/')
    # Build directory references must follow the root output contract on every machine.
    shell = shell.replace((ROOT / 'build/android/webtoapp/shell/generated').as_posix(), '${layout.buildDirectory.get().asFile}/generated')
    shell = shell.replace('    id("org.jetbrains.kotlin.plugin.compose")', '    alias(libs.plugins.kotlin.compose)')
    imports = '\nimport com.kiyori.buildlogic.tasks.GenerateShellStringsTask\nimport com.kiyori.buildlogic.tasks.SyncNativeExecutableJniLibsTask\n'
    shell = imports + shell
    shell += '''
android.packaging.resources.pickFirsts += "META-INF/LICENSE.md"
android.sourceSets.getByName("main").res.directories += "../upstream/shell/src/main/res"
android.sourceSets.getByName("main").kotlin.directories += listOf(
    "../upstream/shell/src/main/java-overrides", "../upstream/app/src/godot/java",
    layout.buildDirectory.dir("generated/shellRuntimeSrc").get().asFile.absolutePath,
    layout.buildDirectory.dir("generated/shellStrings").get().asFile.absolutePath,
)
'''
    shell = shell.replace('        "**/WebToAppApplication.kt",', '        "**/WebToAppApplication.kt",\n        "**/core/kernel/BrowserIdentity.kt",')
    shell += '\nandroid.sourceSets.getByName("main").kotlin.directories += "../src/main/java/com/webtoapp/core/kernel"\n'
    write(MODULE / 'shell/build.gradle.kts', shell)
    # Host dependencies are retained from the upstream, using the APK-wide ABI owners.
    dependency_block = re.search(r'^dependencies \{[\s\S]*?^}', app, re.M).group()
    dependency_block = common(dependency_block).split('\nkotlin {')[0]
    dependency_block = dependency_block.replace('testImplementation("org.robolectric:robolectric:4.12.2")',
        'testImplementation(libs.robolectric)\n    testImplementation(libs.mockito.core)')
    dependency_block = dependency_block.replace('implementation("com.google.protobuf:protobuf-javalite:3.25.5")', 'implementation(readerLibs.protobuf.javalite)')
    # The reader already supplies the APK-wide Cronet Java/native implementation.
    dependency_block = dependency_block.replace('implementation("org.chromium.net:cronet-embedded:143.7445.0")', 'compileOnly(fileTree(rootProject.file("libraries/reader/app/cronetlib")) { include("*.aar", "*.jar") })')
    native_wiring = app[app.index('val muslBridgeTask ='):app.index('\nprotobuf {')]
    native_wiring = native_executable_wiring(native_wiring)
    native_wiring = native_wiring.replace('"scripts/', '"libraries/webtoapp/upstream/scripts/')
    native_wiring = native_wiring.replace('android.ndkDirectory', 'File(androidComponents.sdkComponents.sdkDirectory.get().asFile, "ndk/${providers.gradleProperty("kiyori.android.ndkVersion").get()}")')
    header = '''import com.kiyori.buildlogic.tasks.PrepareWebToAppTask
import com.kiyori.buildlogic.tasks.BuildMuslBridgeTask
import com.kiyori.buildlogic.tasks.SyncNativeExecutableJniLibsTask
import java.io.File
plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
    alias(readerLibs.plugins.ksp)
}
val isFdroidBuild = false
val prepareWebToApp = tasks.register<PrepareWebToAppTask>("prepareWebToApp") {
    script.set(rootProject.layout.projectDirectory.file("tools/webtoapp/integration.py"))
    sourceLock.set(layout.projectDirectory.file("upstream.json"))
    sourcePatches.set(layout.projectDirectory.file("source-patches.json"))
    upstream.set(layout.projectDirectory.dir("upstream"))
    val windows = System.getProperty("os.name").lowercase().contains("windows")
    python.set(rootProject.file(if (windows) ".venv/Scripts/python.exe" else ".venv/bin/python").absolutePath)
    output.set(layout.buildDirectory.dir("generated/main"))
}
android {
    namespace = "com.webtoapp"
    compileSdk = 37
    compileSdkMinor = 2
    defaultConfig {
        minSdk = 26
        buildConfigField("boolean", "SHELL_RUNTIME_ONLY", "false")
        buildConfigField("boolean", "FDROID", "false")
        buildConfigField("String", "VERSION_NAME", "\\\"2.9.9\\\"")
        buildConfigField("int", "VERSION_CODE", "93")
        ndk { abiFilters += "arm64-v8a" }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    sourceSets.getByName("main") {
        manifest.srcFile(layout.buildDirectory.file("generated/main/AndroidManifest.xml").get().asFile)
        kotlin.directories += layout.buildDirectory.dir("generated/main/java").get().asFile.absolutePath
        res.directories += layout.buildDirectory.dir("generated/main/res").get().asFile.absolutePath
        assets.directories += layout.buildDirectory.dir("generated/main/assets").get().asFile.absolutePath
        java.srcDir(layout.buildDirectory.dir("generated/proto/java").get().asFile)
    }
    externalNativeBuild { cmake { path = file("upstream/app/src/main/cpp/CMakeLists.txt") } }
    testOptions { unitTests.isIncludeAndroidResources = true }
}
// Robolectric 的 native runtime 需要显式授权，仅作用于宿主测试 JVM。
tasks.withType<org.gradle.api.tasks.testing.Test>().configureEach {
    jvmArgs("--enable-native-access=ALL-UNNAMED")
}
ksp { arg("room.schemaLocation", layout.buildDirectory.dir("generated/schemas").get().asFile.absolutePath) }
tasks.named("preBuild") { dependsOn(prepareWebToApp) }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
val protocInput = configurations.create("webToAppProtoc") { isTransitive = false }
val protoDefinitions = configurations.create("webToAppProtoDefinitions") { isTransitive = false }
val protocPlatform = when {
    System.getProperty("os.name").lowercase().contains("windows") -> "windows-x86_64"
    System.getProperty("os.name").lowercase().contains("mac") -> "osx-aarch_64"
    else -> "linux-x86_64"
}
dependencies {
    add(protocInput.name, "com.google.protobuf:protoc:3.25.5:$protocPlatform@exe")
    add(protoDefinitions.name, "com.google.protobuf:protobuf-java:3.25.5")
}
val generateProtos = tasks.register<com.kiyori.buildlogic.tasks.GenerateWebToAppProtoTask>("generateWebToAppProtos") {
    compiler.set(layout.file(protocInput.elements.map { it.single().asFile }))
    definitions.set(layout.file(protoDefinitions.elements.map { it.single().asFile }))
    sources.set(layout.projectDirectory.dir("upstream/app/src/main/proto"))
    output.set(layout.buildDirectory.dir("generated/proto/java"))
}
tasks.named("preBuild") { dependsOn(generateProtos) }
val shellApk = project(":webtoapp:shell").layout.buildDirectory.file("outputs/apk/release/shell-release.apk")
val syncShellTemplate = tasks.register<Sync>("syncShellTemplate") {
    dependsOn(":webtoapp:shell:assembleRelease")
    from(shellApk) { rename { "webview_shell.apk" } }
    into(layout.buildDirectory.dir("generated/templateAssets/template"))
}
android.sourceSets.getByName("main").assets.directories += layout.buildDirectory.dir("generated/templateAssets").get().asFile.absolutePath
tasks.named("preBuild") { dependsOn(syncShellTemplate) }
'''
    dependency_block = dependency_block.replace('dependencies {', 'dependencies {\n    implementation(platform(readerLibs.koin.bom))\n    implementation(readerLibs.koin.compose.viewmodel)')
    write(MODULE / 'build.gradle.kts', header + '\n' + dependency_block + '\n' + native_wiring)
    print('Materialized Gradle adapters and reusable buildSrc task types')


if __name__ == '__main__':
    configure()
