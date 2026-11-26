package com.kiyori.buildlogic.tasks

import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.LocalState
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import org.gradle.work.DisableCachingByDefault
@DisableCachingByDefault(
    because = "The output is built by the machine-local Rust and Android NDK toolchains."
)
abstract class BuildRustJniTask @Inject constructor(
    private val execOperations: ExecOperations,
) : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val cargoManifestFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val cargoLockFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val cargoWorkspaceFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val cargoToolchainFile: RegularFileProperty

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val dependencyInputs: ConfigurableFileCollection

    @get:Input
    abstract val libraryName: Property<String>

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val rustSourceDirectory: DirectoryProperty

    @get:Input
    abstract val rustTarget: Property<String>

    @get:Input
    abstract val rustToolchain: Property<String>

    @get:Input
    abstract val androidApiLevel: Property<Int>

    @get:Input
    abstract val ndkVersion: Property<String>

    @get:Internal
    abstract val ndkDirectory: DirectoryProperty

    @get:LocalState
    abstract val cargoTargetDirectory: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun build() {
        val target = rustTarget.get()
        val library = libraryName.get()
        check(library.matches(Regex("[a-z][a-z0-9_]*"))) { "Invalid Rust JNI library name" }
        val apiLevel = androidApiLevel.get()
        val osName = System.getProperty("os.name").lowercase()
        val hostTag =
            when {
                osName.contains("windows") -> "windows-x86_64"
                osName.contains("linux") -> "linux-x86_64"
                osName.contains("mac") || osName.contains("darwin") -> "darwin-x86_64"
                else -> error("Unsupported Rust JNI build host: $osName")
            }
        val linkerName =
            "aarch64-linux-android${apiLevel}-clang" +
                if (osName.contains("windows")) ".cmd" else ""
        val linker =
            ndkDirectory.get().asFile
                .resolve("toolchains/llvm/prebuilt/$hostTag/bin/$linkerName")
                .canonicalFile
        check(linker.isFile) {
            "Android linker for $library was not found: $linker"
        }
        val toolDirectory = linker.parentFile
        val executableSuffix = if (osName.contains("windows")) ".exe" else ""
        val archiver = toolDirectory.resolve("llvm-ar$executableSuffix")
        val cxx = toolDirectory.resolve(
            "aarch64-linux-android${apiLevel}-clang++" +
                if (osName.contains("windows")) ".cmd" else ""
        )
        check(archiver.isFile && cxx.isFile) {
            "Android C++ compiler or archiver for $library was not found in $toolDirectory"
        }

        val cargoTargetRoot = cargoTargetDirectory.get().asFile
        val cargoExecutable = if (osName.contains("windows")) "cargo.exe" else "cargo"
        val linkerEnvironmentName =
            "CARGO_TARGET_${target.uppercase().replace('-', '_')}_LINKER"
        val rustflagsEnvironmentName =
            "CARGO_TARGET_${target.uppercase().replace('-', '_')}_RUSTFLAGS"
        // minSdk=26（API 23+）原生支持 Android 压缩重定位（DT_ANDROID_RELA）与安全 ICF，
        // 同时显式锁定 16 KB ELF 段对齐，避免未来工具链默认参数漂移。
        val androidLinkerFlags =
            listOf(
                "-C", "link-arg=-Wl,--pack-dyn-relocs=android",
                "-C", "link-arg=-Wl,--icf=safe",
                "-C", "link-arg=-Wl,-z,max-page-size=16384",
            ).joinToString(" ")

        execOperations.exec {
            workingDir(cargoManifestFile.get().asFile.parentFile)
            executable(cargoExecutable)
            args(
                "+${rustToolchain.get()}",
                "build",
                "--manifest-path",
                cargoManifestFile.get().asFile.absolutePath,
                "--release",
                "--target",
                target,
                "--locked",
            )
            environment("CARGO_TARGET_DIR", cargoTargetRoot.absolutePath)
            environment(linkerEnvironmentName, linker.absolutePath)
            environment(rustflagsEnvironmentName, androidLinkerFlags)
            // Cargo 的 linker 只影响 Rust 链接。onig 等 cc-rs 依赖还会编译 C 源码，
            // 必须绑定同一 NDK/API；否则会从宿主 PATH 找 clang 或误用宿主工具。
            val nativeTarget = target.replace('-', '_')
            environment("CC_$nativeTarget", linker.absolutePath)
            environment("CXX_$nativeTarget", cxx.absolutePath)
            environment("AR_$nativeTarget", archiver.absolutePath)
        }.assertNormalExitValue()

        val builtLibrary =
            cargoTargetRoot.resolve("$target/release/lib$library.so")
        check(builtLibrary.isFile && builtLibrary.length() > 0L) {
            "Cargo did not produce $library: $builtLibrary"
        }

        val generatedRoot = outputDirectory.get().asFile
        check(!generatedRoot.exists() || generatedRoot.deleteRecursively()) {
            "Unable to clear generated Rust JNI directory: $generatedRoot"
        }
        val abiDirectory = generatedRoot.resolve("arm64-v8a")
        check(abiDirectory.mkdirs() || abiDirectory.isDirectory) {
            "Unable to create generated Rust JNI ABI directory: $abiDirectory"
        }
        builtLibrary.copyTo(abiDirectory.resolve("lib$library.so"), overwrite = true)
    }
}
