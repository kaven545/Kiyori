package com.kiyori.buildlogic

import com.kiyori.buildlogic.tasks.VerifyGitHubOAuthConfigurationTask
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubOAuthBuildConfigurationTest {
    private val id = GitHubOAuthBuildConfiguration.CLIENT_ID
    private val secret = GitHubOAuthBuildConfiguration.CLIENT_SECRET
    private val local = mapOf(id to "local-app", secret to "local-secret")

    @Test
    fun defaultBuildUsesPublicKiyoriIdWithoutASecret() {
        val config = GitHubOAuthBuildConfiguration.resolve(emptyMap(), emptyMap())
        assertTrue(config.isConfigured)
        assertFalse(config.isWebConfigured)
        assertEquals(GitHubOAuthBuildConfiguration.DEFAULT_CLIENT_ID, config.clientId)
        assertEquals("", config.clientSecret)
    }

    @Test
    fun readsBothLocalPropertiesWithoutJavaStringQuotes() {
        val config = GitHubOAuthBuildConfiguration.resolve(emptyMap(), local)
        assertTrue(config.isConfigured)
        assertEquals("local-app", config.clientId)
        assertEquals("local-secret", config.clientSecret)
    }

    @Test
    fun environmentOverridesTheWholePair() {
        val config = GitHubOAuthBuildConfiguration.resolve(
            mapOf(id to "env-app", secret to "env-secret"), local,
        )
        assertEquals("env-app", config.clientId)
        assertEquals("env-secret", config.clientSecret)
        assertFalse(config.toString().contains("env-secret"))
    }

    @Test
    fun deviceOnlyEnvironmentDoesNotUseLocalSecret() {
        val config = GitHubOAuthBuildConfiguration.resolve(mapOf(id to "env-app"), local)
        assertEquals("env-app", config.clientId)
        assertEquals("", config.clientSecret)
        assertTrue(config.isConfigured)
        assertFalse(config.isWebConfigured)
    }

    @Test
    fun incompleteLocalPairIsRejected() {
        assertThrows(IllegalArgumentException::class.java) {
            GitHubOAuthBuildConfiguration.resolve(emptyMap(), mapOf(secret to "local-secret"))
        }
    }

    @Test
    fun explicitEmptyEnvironmentDoesNotUseLocalCredentials() {
        val config = GitHubOAuthBuildConfiguration.resolve(mapOf(id to "", secret to " "), local)
        assertFalse(config.isConfigured)
    }

    @Test
    fun rejectsLegacyNullPlaceholdersQuotesAndCodeInjectionWithoutEchoingValues() {
        for (invalid in listOf("null", "NULL", "YOUR_OWN_GITHUB_CLIENT_ID_HERE", "\"secret\"", "bad\nsecret", "bad\\secret")) {
            val error = assertThrows(IllegalArgumentException::class.java) {
                GitHubOAuthBuildConfiguration.resolve(emptyMap(), mapOf(id to "app", secret to invalid))
            }
            assertFalse(error.message.orEmpty().contains(invalid))
        }
    }

    @Test
    fun verificationTaskRejectsMissingConfigurationAndAcceptsCompleteConfiguration() {
        val project = ProjectBuilder.builder().build()
        val task = project.tasks.register("verifyOAuth", VerifyGitHubOAuthConfigurationTask::class.java).get()
        task.configured.set(false)
        assertThrows(IllegalStateException::class.java) { task.verify() }
        task.configured.set(true)
        task.verify()
    }
}
