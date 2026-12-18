package com.kiyori.app.ai.shell

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.kiyori.feature.browser.WebSessionBrowserSearchScreen
import com.kiyori.runtime.browser.browser.WebSessionIncognitoAvailability
import com.kiyori.runtime.browser.browser.WebSessionProfile
import com.kiyori.runtime.browser.browser.WebSessionSearchEngine
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class KiyoriFullScreenWebSearchAndroidTest {
    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun fullScreenSearchComposesWithItsExplicitBackOwner() {
        var compositionCompleted = false

        composeTestRule.setContent {
            MaterialTheme {
                WebSessionBrowserSearchScreen(
                    currentUrl = "",
                    currentTitle = "",
                    searchEngine = WebSessionSearchEngine.DEFAULT,
                    searchHistory = emptyList(),
                    draft = "",
                    isEnginePanelVisible = false,
                    onDraftChange = {},
                    onEnginePanelVisibleChange = {},
                    onBack = {},
                    systemBackEnabled = true,
                    onSubmit = {},
                    onSelectEngine = {},
                    onOpenSearchRecord = {},
                    onDeleteSearchRecords = {},
                    onClearSearchHistory = {},
                    onCopyCurrentUrl = {},
                    onOpenCurrentUrl = {},
                    onEditCurrentUrl = {},
                    selectedProfile = WebSessionProfile.NORMAL,
                    incognitoAvailability = WebSessionIncognitoAvailability.AVAILABLE,
                    onToggleProfile = {},
                    profileFeedback = null,
                )
                SideEffect {
                    compositionCompleted = true
                }
            }
        }

        composeTestRule.runOnIdle {
            assertTrue(compositionCompleted)
        }
    }
}
