package com.kiyori.runtime.workspace

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitIgnoreFilterTest {
    @Test
    fun workspaceConfigurationDirectoryIsAlwaysIgnored() {
        val rules = GitIgnoreFilter.buildRulesFromContent(null)

        assertTrue(GitIgnoreFilter.shouldIgnoreFileRelativePath(".kiyori/config.json", rules))
        assertTrue(GitIgnoreFilter.shouldIgnoreFileRelativePath(".kiyori", rules))
        assertFalse(GitIgnoreFilter.shouldIgnoreFileRelativePath("src/main.kt", rules))
    }
}
