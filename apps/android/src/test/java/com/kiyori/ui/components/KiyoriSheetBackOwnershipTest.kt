package com.kiyori.ui.components

import android.app.Application
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import com.kiyori.design.theme.KiyoriTheme
import com.kiyori.design.theme.resolveKiyoriColorScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class KiyoriSheetBackOwnershipTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun pushBeforeNextFramePopsDetailWithoutClearingBrowseState() {
        val registry = KiyoriSheetBackRegistry()
        val stack = KiyoriSheetBackStack("browse")
        var query by mutableStateOf("book")
        var selecting by mutableStateOf(true)
        rule.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(darkTheme = false)) {
                CompositionLocalProvider(LocalKiyoriSheetBackRegistry provides registry) {
                    KiyoriSheetNavigator(stack) { route ->
                        if (route == "browse") {
                            KiyoriSheetBackHandler(selecting) { selecting = false }
                            KiyoriSheetBackHandler(query.isNotEmpty()) { query = "" }
                        }
                        Text(route)
                    }
                }
            }
        }
        rule.runOnIdle {
            stack.push("detail")
            assertTrue(registry.dispatchBack())
            assertEquals("browse", stack.current)
            assertEquals("book", query)
            assertTrue(selecting)
        }
        rule.runOnIdle {
            assertTrue(registry.dispatchBack())
            assertEquals("", query)
            assertTrue(selecting)
        }
        rule.runOnIdle {
            assertTrue(registry.dispatchBack())
            assertFalse(selecting)
        }
        rule.runOnIdle { assertFalse(registry.dispatchBack()) }
    }

    @Test
    fun nestedNavigatorCannotPopOrRunDetailActionWhileParentIsLeaving() {
        val registry = KiyoriSheetBackRegistry()
        val parent = KiyoriSheetBackStack("library")
        val child = KiyoriSheetBackStack("list").apply { push("entry") }
        var intercepted = 0
        var oldArrow: (() -> Unit)? = null
        rule.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(darkTheme = false)) {
                CompositionLocalProvider(LocalKiyoriSheetBackRegistry provides registry) {
                    KiyoriSheetNavigator(parent) { page ->
                        if (page == "library") {
                            KiyoriSheetNavigator(child) { item ->
                                oldArrow = LocalKiyoriSheetNavigateBack.current
                                KiyoriSheetBackHandler(true) { intercepted++ }
                                Text(item)
                            }
                        } else {
                            Text(page)
                        }
                    }
                }
            }
        }
        rule.runOnIdle {
            parent.push("settings")
            checkNotNull(oldArrow).invoke()
            assertEquals("entry", child.current)
            assertTrue(registry.dispatchBack())
            assertEquals("library", parent.current)
            assertEquals("entry", child.current)
            assertEquals(0, intercepted)
            assertTrue(registry.dispatchBack())
            assertEquals(1, intercepted)
        }
    }

    @Test
    fun inlineBackDuringTransitionOnlyPopsCurrentRoute() {
        val stack = KiyoriSheetBackStack("browse")
        lateinit var dispatcher: OnBackPressedDispatcher
        var cleared = false
        rule.setContent {
            KiyoriTheme(colorScheme = resolveKiyoriColorScheme(darkTheme = false)) {
                dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
                KiyoriSheetNavigator(stack) { route ->
                    if (route == "browse") KiyoriSheetBackHandler(true) { cleared = true }
                    Text(route)
                }
            }
        }
        rule.runOnIdle {
            stack.push("detail")
            dispatcher.onBackPressed()
            assertEquals("browse", stack.current)
            assertFalse(cleared)
        }
        rule.mainClock.autoAdvance = false
        try {
            rule.runOnUiThread { stack.push("detail") }
            rule.mainClock.advanceTimeByFrame()
            rule.runOnIdle {
                dispatcher.onBackPressed()
                assertEquals("browse", stack.current)
                assertFalse(cleared)
            }
        } finally {
            rule.mainClock.autoAdvance = true
        }
        rule.runOnIdle {
            dispatcher.onBackPressed()
            assertTrue(cleared)
        }
    }
}
