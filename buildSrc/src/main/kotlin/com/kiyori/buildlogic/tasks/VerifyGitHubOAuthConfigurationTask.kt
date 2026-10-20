package com.kiyori.buildlogic.tasks

import com.kiyori.buildlogic.GitHubOAuthBuildConfiguration
import org.gradle.api.DefaultTask
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

@DisableCachingByDefault(because = "Checks OAuth availability without storing credentials or producing output.")
abstract class VerifyGitHubOAuthConfigurationTask : DefaultTask() {
    @get:Input
    abstract val configured: Property<Boolean>

    @TaskAction
    fun verify() {
        check(configured.get()) { GitHubOAuthBuildConfiguration.SETUP_MESSAGE }
        logger.lifecycle("GitHub device authorization Client ID is present; real authorization still requires verification.")
    }
}
