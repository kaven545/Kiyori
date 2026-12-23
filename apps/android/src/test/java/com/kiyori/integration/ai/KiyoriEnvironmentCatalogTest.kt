package com.kiyori.integration.ai

import org.junit.Assert.*
import org.junit.Test

class KiyoriEnvironmentCatalogTest {
    private val groups = KiyoriEnvironmentCatalog.categories
    private val office = groups.single { it.id == "office" }
    private val items = groups.flatMap { it.packages }.associateBy { it.id }

    @Test fun officePresetsExcludeHeavyOptInsAndReferenceKnownComponents() {
        assertEquals(groups.sumOf { it.packages.size }, items.size)
        assertTrue(items.values.all { it.localOnly })
        assertTrue(office.packages.all { it.leaseDirectory == "kiyori_office/work/.leases" })
        val standard = office.presets.getValue("日常办公")
        assertEquals(standard + "office-libreoffice", office.presets.getValue("完整办公"))
        assertTrue(office.presets.values.flatten().all { it in items || it == "pandoc" })
        assertFalse(office.presets.values.flatten().any { it == "office-ocr" || it == "office-tex" })
        assertTrue(items.getValue("office-ocr").check!!.contains("chi_sim"))
        assertTrue(items.getValue("office-tex").check!!.contains("xeCJK.sty"))
        assertTrue(items.getValue("android-sdk").inspectOnly)
    }

    @Test fun officeCannotBorrowProjectPackagesAndRunnerMigrationIsNonDestructive() {
        val runtime = requireNotNull(items.getValue("office-python").runtime)
        val runner = requireNotNull(items.getValue("runner-python").runtime)
        assertNotEquals(runtime.root, runner.root)
        assertFalse(runtime.prepare.contains(".code_runner"))
        assertFalse(runtime.prepare.contains("--user"))
        assertTrue(runtime.prepare.contains("--only-binary=:all:"))
        assertTrue(runtime.verify.contains("pip check"))
        val probe = requireNotNull(runtime.updateProbe)
        assertTrue(probe.contains("--dry-run"))
        assertTrue(probe.contains(runtime.prepare.substringAfter("--only-binary=:all: ")))
        assertNull(runner.updateProbe)
        assertTrue(runner.preserveUserPackages)
        assertTrue(runner.prepare.contains("pip freeze"))
        assertFalse(runner.prepare.contains("rm "))
    }
}
