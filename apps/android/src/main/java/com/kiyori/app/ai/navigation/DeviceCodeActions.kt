package com.kiyori.app.ai.navigation

import androidx.compose.runtime.Composable
import com.kiyori.ui.components.accounts.DeviceCodeActions as SharedDeviceCodeActions

@Composable
internal fun DeviceCodeActions(
    code: String,
    site: AccountSite,
    validity: String,
    enabled: Boolean,
    onOpen: (String) -> Unit,
) = SharedDeviceCodeActions(
    code = code,
    site = site,
    validity = validity,
    enabled = enabled,
    onOpen = onOpen,
)
