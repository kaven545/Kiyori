package com.kiyori.buildlogic.tasks
import org.gradle.api.*
import org.gradle.api.file.*
import org.gradle.api.tasks.*
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.HexFormat
abstract class BuildMuslBridgeTask : DefaultTask() {
    @get:Input
    abstract val muslVersion: org.gradle.api.provider.Property<String>

    @get:Input
    abstract val muslSha256: org.gradle.api.provider.Property<String>

    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val patches: ConfigurableFileCollection

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val x80ShimFile: RegularFileProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val ndkToolchainDir: DirectoryProperty

    @get:Optional
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val windowsMake: RegularFileProperty

    @get:Internal
    abstract val workDir: DirectoryProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    private fun run(cmd: List<String>, cwd: File? = null, env: Map<String, String> = emptyMap()) {
        val proc = ProcessBuilder(cmd).apply {
            if (cwd != null) directory(cwd)
            environment().putAll(env)
            redirectErrorStream(true)
        }.start()
        val out = proc.inputStream.bufferedReader().readText()
        val code = proc.waitFor()
        if (code != 0) throw GradleException("command failed ($code): ${cmd.joinToString(" ")}\n$out")
    }

    private fun sha256(file: File): String =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(file.readBytes()))

    private fun prepareMuslArchive(tarball: File) {
        val expectedSha256 = muslSha256.get()
        if (tarball.isFile && sha256(tarball) == expectedSha256) return
        val urls = listOf(
            "https://musl.libc.org/releases/${tarball.name}",
            "https://distfiles.alpinelinux.org/distfiles/v3.21/${tarball.name}"
        )
        val download = Files.createTempFile(tarball.parentFile.toPath(), "musl-", ".part")
        val failure = GradleException("Unable to download a verified ${tarball.name}")
        try {
            for (url in urls) {
                try {
                    run(listOf("curl", "-fsSL", "--connect-timeout", "10", "--max-time", "180", "-o", download.toString(), url))
                    if (sha256(download.toFile()) != expectedSha256) {
                        throw GradleException("SHA-256 mismatch for $url")
                    }
                } catch (error: GradleException) {
                    failure.addSuppressed(error)
                    continue
                }
                Files.move(download, tarball.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
                return
            }
            throw failure
        } finally {
            Files.deleteIfExists(download)
        }
    }

    @TaskAction
    fun build() {
        val tc = ndkToolchainDir.get().asFile
        val windows = windowsMake.isPresent
        val suffix = if (windows) ".exe" else ""
        val bin = File(tc, "bin")
        if (!File(bin, "clang$suffix").isFile) {
            throw GradleException("NDK toolchain not found at $tc (set NDKVersion or install the NDK)")
        }
        val libccDir = File(tc, "lib/clang")
            .listFiles { f -> f.isDirectory }?.map { File(it, "lib/linux") }.orEmpty()
        fun libcc(name: String): String =
            libccDir.firstOrNull { File(it, name).isFile }?.resolve(name)?.absolutePath
                ?: throw GradleException("compiler-rt $name not found under $tc")

        val unixTools = if (windows) {
            System.getenv("PATH").split(File.pathSeparatorChar)
                .flatMap { listOf(File(it), File(it, "../usr/bin")) }
                .firstOrNull { File(it, "sh.exe").isFile && File(it, "patch.exe").isFile }
                ?.canonicalFile ?: throw GradleException("Install Git for Windows and add its cmd directory to PATH to build musl.")
        } else null
        val path = listOfNotNull(bin.absolutePath, unixTools?.absolutePath, System.getenv("PATH")).joinToString(File.pathSeparator)
        val pathKey = System.getenv().keys.first { it.equals("PATH", ignoreCase = windows) }
        val toolsEnv = mapOf(pathKey to path)
        fun posixTool(name: String) = unixTools?.resolve("$name.exe")?.absolutePath ?: name
        val work = workDir.get().asFile.apply { mkdirs() }
        val version = muslVersion.get()
        val tarball = File(work, "musl-$version.tar.gz")
        prepareMuslArchive(tarball)
        val src = File(work, "musl-$version")
        src.deleteRecursively()
        run(listOf(posixTool("tar"), "xzf", tarball.name), cwd = work, env = toolsEnv)
        patches.forEach { patch ->
            run(listOf(posixTool("patch"), "-p1", "--input", patch.invariantSeparatorsPath), cwd = src, env = toolsEnv)
        }
        File(src, "src/math/x86_64").also { it.mkdirs() }
            .resolve(x80ShimFile.get().asFile.name).run {
                x80ShimFile.get().asFile.copyTo(this, overwrite = true)
            }

        val strip = File(bin, "llvm-strip$suffix").absolutePath
        val jobs = Runtime.getRuntime().availableProcessors().toString()
        val targets = listOf(
            "arm64-v8a" to ("aarch64-linux-musl" to "libclang_rt.builtins-aarch64-android.a"),
            "x86_64" to ("x86_64-linux-musl" to "libclang_rt.builtins-x86_64-android.a")
        )
        val out = outputDir.get().asFile
        out.deleteRecursively()
        for ((abi, target) in targets) {
            val (triple, rt) = target
            val buildDir = File(work, "build-$abi").apply { deleteRecursively(); mkdirs() }
            val libccPath = File(libcc(rt))
            val configureEnv = toolsEnv + mapOf(
                "CC" to "clang --target=$triple",
                "CROSS_COMPILE" to "llvm-",
                "CFLAGS" to "-O2",
                "LDFLAGS" to "-Wl,-z,max-page-size=16384"
            )
            run(listOf(posixTool("sh"), "../musl-$version/configure", "--target=$triple"), cwd = buildDir, env = configureEnv)
            libccPath.copyTo(File(buildDir, rt), overwrite = true)
            val make = windowsMake.orNull?.asFile?.absolutePath ?: "make"
            run(listOf(make, "-j$jobs", "LIBCC=$rt", "lib/libc.so"), cwd = buildDir, env = configureEnv)
            val dest = File(out, "$abi/libmusl-linker.so")
            dest.parentFile.mkdirs()
            run(listOf(strip, File(buildDir, "lib/libc.so").absolutePath, "-o", dest.absolutePath))
            dest.setExecutable(true, false)
        }
    }
}
