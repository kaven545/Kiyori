package com.kiyori.buildlogic.tasks

import org.gradle.api.GradleException
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class GenerateShellStringsTaskTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun fixture(source: String): GenerateShellStringsTask {
        val root = temporary.newFolder("standalone shell")
        val project = ProjectBuilder.builder().withProjectDir(root).build()
        return project.tasks.register("generateShellStrings", GenerateShellStringsTask::class.java).get().apply {
            pythonExecutable.set(requireNotNull(System.getProperty("kiyori.test.python")))
            script.set(root.resolve("generate strings.py").apply { writeText(source, Charsets.UTF_8) })
            syncedSrcDir.set(root.resolve("runtime sources").apply { mkdirs() })
            overridesDir.set(root.resolve("shell overrides").apply { mkdirs() })
            i18nDir.set(root.resolve("source strings").apply { mkdirs() })
            outDir.set(root.resolve("generated strings"))
        }
    }

    @Test
    fun passesEverySourceAndOutputAsAnIndependentArgument() {
        val task = fixture("""
            import sys
            from pathlib import Path
            target = Path(sys.argv[-1])
            target.mkdir(parents=True, exist_ok=True)
            (target / "arguments.txt").write_text("\n".join(sys.argv), encoding="utf-8")
        """.trimIndent())
        task.generate()
        assertEquals(
            listOf(
                task.script.get().asFile.absolutePath,
                "--synced-src", task.syncedSrcDir.get().asFile.absolutePath,
                "--also-scan", task.overridesDir.get().asFile.absolutePath,
                "--app-i18n", task.i18nDir.get().asFile.absolutePath,
                "--out", task.outDir.get().asFile.absolutePath,
            ),
            task.outDir.file("arguments.txt").get().asFile.readLines(Charsets.UTF_8)
        )
    }

    @Test
    fun aMissingInterpreterDoesNotUsePythonFromPath() {
        val task = fixture("from pathlib import Path\nPath(__file__).with_suffix('.ran').touch()")
        val script = task.script.get().asFile
        task.pythonExecutable.set(script.resolveSibling("unavailable interpreter").absolutePath)
        assertThrows(GradleException::class.java) { task.generate() }
        assertFalse(script.resolveSibling("generate strings.ran").exists())
    }

    @Test
    fun nonzeroExitRetainsTheGeneratorFailureCode() {
        val task = fixture("raise SystemExit(17)")
        val failure = assertThrows(GradleException::class.java) { task.generate() }
        assertEquals("generateShellStrings failed (17)", failure.message)
    }
}
