package com.kiyori.integration.ai

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.ai.assistance.operit.terminal.ui.EnvironmentDrawerHost
import com.ai.assistance.operit.terminal.ui.LocalEnvironmentDrawerHost
import com.kiyori.ui.components.KiyoriDrawerScaffold
import com.kiyori.ui.components.KiyoriModalBottomDrawer

@Composable
internal fun ProvideTerminalDrawers(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalEnvironmentDrawerHost provides KiyoriEnvironmentDrawer, content = content)
}

private object KiyoriEnvironmentDrawer : EnvironmentDrawerHost {
    @Composable
    override fun Show(
        title: String,
        onDismiss: () -> Unit,
        scrollable: Boolean,
        footer: (@Composable (finish: (() -> Unit) -> Unit) -> Unit)?,
        content: @Composable ColumnScope.() -> Unit,
    ) {
        // Commit a single decision. A second tap during exit must not turn Back into Confirm.
        var closing by remember { mutableStateOf(false) }
        var action by remember { mutableStateOf<(() -> Unit)?>(null) }
        KiyoriModalBottomDrawer(
            onDismissRequest = { (action ?: onDismiss).invoke() },
            confirmDismiss = { closing = true; true },
            gesturesEnabled = !closing,
        ) { dismiss ->
            KiyoriDrawerScaffold(
                title = title,
                onClose = dismiss,
                scrollableContent = scrollable,
                footer = if (footer == null) null else {
                    {
                        footer { next ->
                            if (!closing) {
                                action = next
                                dismiss()
                            }
                        }
                    }
                },
                content = content,
            )
        }
    }
}
