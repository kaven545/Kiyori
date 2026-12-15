package com.kiyori.integration.ai.onboarding

import android.app.Application
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.resolveKiyoriColorScheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class KiyoriOnboardingThemeTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun permissionSummaryRendersWithoutAnEnclosingSettingsPage() {
        val snapshot = KiyoriPermissionSnapshot(
            KiyoriPermissionId.entries.associateWith { KiyoriPermissionStatus.NOT_GRANTED },
        )
        rule.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(false)) {
                KiyoriOnboardingTheme {
                    LazyColumn {
                        item { KiyoriPermissionSummaryCard(snapshot) }
                    }
                }
            }
        }
        rule.onNodeWithText("权限，由你决定").assertIsDisplayed()
    }
}
