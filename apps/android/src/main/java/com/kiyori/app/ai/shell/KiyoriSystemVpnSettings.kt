package com.kiyori.app.ai.shell

import android.app.Activity
import android.content.Intent
import android.net.VpnService
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ai.assistance.operit.R
import com.kiyori.platform.network.KiyoriMihomoRuntimePhase
import com.kiyori.platform.network.KiyoriNetworkConnectionMode
import com.kiyori.platform.network.KiyoriNetworkProxyConfig
import com.kiyori.platform.network.KiyoriNetworkProxyManager
import com.kiyori.platform.network.KiyoriSystemVpnPhase
import com.kiyori.platform.network.KiyoriSystemVpnService
import com.kiyori.platform.network.KiyoriVpnAppMode
import com.kiyori.platform.network.VpnConnection
import com.kiyori.platform.network.VpnTrafficSnapshot
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriConfirmDialog
import com.kiyori.ui.components.KiyoriDialogConfirmButton
import com.kiyori.ui.components.KiyoriDialogDismissButton
import com.kiyori.ui.components.KiyoriOutlinedTextField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun KiyoriSystemVpnSettings(
    manager: KiyoriNetworkProxyManager,
    config: KiyoriNetworkProxyConfig,
    controlsEnabled: Boolean,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val phase by manager.systemVpnPhase.collectAsStateWithLifecycle()
    val core by manager.runtimeState.collectAsStateWithLifecycle()
    val connected = phase == KiyoriSystemVpnPhase.CONNECTED && core.phase == KiyoriMihomoRuntimePhase.RUNNING
    val changing = phase == KiyoriSystemVpnPhase.STARTING || phase == KiyoriSystemVpnPhase.STOPPING
    var showDisclosure by remember { mutableStateOf(false) }
    var editApps by remember { mutableStateOf(false) }
    var showTraffic by remember { mutableStateOf(false) }
    var awaitingPermission by remember { mutableStateOf(false) }
    val startVpn = {
        try {
            KiyoriSystemVpnService.start(context)
        } catch (error: Exception) {
            manager.systemVpnStartRejected(error)
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        awaitingPermission = false
        if (result.resultCode == Activity.RESULT_OK) startVpn() else manager.systemVpnPermissionRequired()
    }

    val status = when {
        awaitingPermission -> R.string.kiyori_system_vpn_permission
        connected -> R.string.kiyori_system_vpn_connected
        phase == KiyoriSystemVpnPhase.STARTING -> R.string.kiyori_system_vpn_starting
        phase == KiyoriSystemVpnPhase.STOPPING -> R.string.kiyori_system_vpn_stopping
        phase == KiyoriSystemVpnPhase.PERMISSION_REQUIRED -> R.string.kiyori_system_vpn_permission
        phase == KiyoriSystemVpnPhase.ERROR -> R.string.kiyori_system_vpn_error
        else -> R.string.kiyori_system_vpn_description
    }
    val description = if (connected && config.defaultMode == KiyoriNetworkConnectionMode.DIRECT) {
        stringResource(status) + "\n" + stringResource(R.string.kiyori_system_vpn_direct)
    } else stringResource(status)
    KiyoriSettingsDivider()
    KiyoriSettingsRow(
        title = stringResource(R.string.kiyori_system_vpn_switch),
        description = description,
        kind = KiyoriSettingsRowKind.TOGGLE,
        checked = connected,
        enabled = controlsEnabled && config.enabled && !changing && !awaitingPermission,
        onClick = {
            if (connected) coroutineScope.launch { manager.stopSystemVpn() }
            else showDisclosure = true
        },
    )
    KiyoriSettingsDivider()
    KiyoriSettingsRow(
        title = stringResource(R.string.kiyori_system_vpn_apps),
        description = stringResource(config.vpnAppMode.label),
        kind = KiyoriSettingsRowKind.NAVIGATION,
        icon = Icons.Outlined.Tune,
        enabled = controlsEnabled && !changing,
        onClick = { editApps = true },
    )
    if (connected) {
        KiyoriSettingsRow(
            title = stringResource(R.string.kiyori_system_vpn_traffic),
            description = "",
            kind = KiyoriSettingsRowKind.NAVIGATION,
            onClick = { showTraffic = true },
        )
    }
    if (phase == KiyoriSystemVpnPhase.ERROR || phase == KiyoriSystemVpnPhase.PERMISSION_REQUIRED) {
        KiyoriSettingsRow(
            title = stringResource(R.string.kiyori_system_vpn_android_settings),
            description = "",
            kind = KiyoriSettingsRowKind.NAVIGATION,
            onClick = { context.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) },
        )
    }
    if (showDisclosure) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.kiyori_system_vpn_switch),
            message = stringResource(R.string.kiyori_system_vpn_confirm),
            onDismiss = { showDisclosure = false },
            onConfirm = {
                showDisclosure = false
                val request = VpnService.prepare(context)
                if (request == null) startVpn() else {
                    awaitingPermission = true
                    permission.launch(request)
                }
            },
        )
    }
    if (editApps) {
        KiyoriVpnAppDialog(config, manager, onDismiss = { editApps = false })
    }
    if (showTraffic) KiyoriVpnTrafficDialog(manager, connected, onDismiss = { showTraffic = false })
}

@Composable
private fun KiyoriVpnTrafficDialog(manager: KiyoriNetworkProxyManager, connected: Boolean, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Pair<Long, VpnConnection>?>(null) }
    var closeError by remember { mutableStateOf(false) }
    val snapshot by produceState<VpnTrafficSnapshot?>(null, manager, connected) {
        if (!connected) {
            value = null
            return@produceState
        }
        while (isActive) {
            value = try {
                manager.systemVpnTraffic()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                null
            }
            delay(2_000)
        }
    }
    val closing = selected
    if (closing != null) {
        KiyoriConfirmDialog(
            title = stringResource(R.string.kiyori_system_vpn_close_connection),
            message = stringResource(R.string.kiyori_system_vpn_close_connection_detail),
            destructive = true,
            onDismiss = { selected = null },
            onConfirm = {
                selected = null
                scope.launch {
                    closeError = try {
                        manager.closeSystemVpnConnection(closing.first, closing.second.id)
                        false
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        true
                    }
                }
            },
        )
        return
    }
    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.kiyori_system_vpn_traffic)) },
        text = {
            Column {
                val current = snapshot
                if (closeError || current == null) Text(stringResource(R.string.kiyori_system_vpn_traffic_error))
                if (current != null) {
                    Text(stringResource(R.string.kiyori_system_vpn_traffic_counts,
                        Formatter.formatShortFileSize(context, current.upload),
                        Formatter.formatShortFileSize(context, current.download),
                    ))
                    KiyoriOutlinedTextField(query, { query = it }, singleLine = true,
                        label = { Text(stringResource(R.string.kiyori_system_vpn_traffic_query)) })
                    val filtered = current.connections.filter {
                        it.transport.contains(query, true) || it.rule.contains(query, true) || it.outbound.contains(query, true)
                    }
                    if (filtered.isEmpty()) Text(stringResource(R.string.kiyori_system_vpn_traffic_empty))
                    LazyColumn(Modifier.heightIn(max = 340.dp)) {
                        items(filtered, key = VpnConnection::id) { connection ->
                            KiyoriSettingsRow(
                                title = listOf(connection.transport, connection.rule, connection.outbound).filter(String::isNotBlank).joinToString(" · "),
                                description = "↑ ${Formatter.formatShortFileSize(context, connection.upload)}  ↓ ${Formatter.formatShortFileSize(context, connection.download)}",
                                kind = KiyoriSettingsRowKind.NAVIGATION,
                                onClick = { selected = current.generation to connection },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { KiyoriDialogConfirmButton(stringResource(R.string.confirm), onDismiss) },
    )
}

private val KiyoriVpnAppMode.label: Int
    get() = when (this) {
        KiyoriVpnAppMode.ALL -> R.string.kiyori_system_vpn_apps_all
        KiyoriVpnAppMode.INCLUDE -> R.string.kiyori_system_vpn_apps_include
        KiyoriVpnAppMode.EXCLUDE -> R.string.kiyori_system_vpn_apps_exclude
    }

private data class VisibleVpnApp(val name: String, val packageName: String)

@Composable
private fun KiyoriVpnAppDialog(
    config: KiyoriNetworkProxyConfig,
    manager: KiyoriNetworkProxyManager,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val visibleApps by produceState<List<VisibleVpnApp>?>(null, context) {
        value = withContext(Dispatchers.IO) {
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val packages = context.packageManager
            @Suppress("DEPRECATION")
            packages.queryIntentActivities(launcher, 0)
                .filter { it.activityInfo.applicationInfo.uid != context.applicationInfo.uid }
                .distinctBy { it.activityInfo.packageName }
                .map { VisibleVpnApp(it.loadLabel(packages).toString(), it.activityInfo.packageName) }
                .sortedBy { it.name.lowercase() }
        }
    }
    var mode by remember { mutableStateOf(config.vpnAppMode) }
    var selected by remember { mutableStateOf(config.vpnPackages) }
    var query by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val installed = visibleApps?.mapTo(hashSetOf(), VisibleVpnApp::packageName).orEmpty()
    val availableSelection = selected.intersect(installed)
    val filtered = remember(visibleApps, query) {
        visibleApps.orEmpty().filter { it.name.contains(query, true) || it.packageName.contains(query, true) }
    }
    val canSave = !busy && visibleApps != null && (mode != config.vpnAppMode || availableSelection != config.vpnPackages) &&
        (mode != KiyoriVpnAppMode.INCLUDE || availableSelection.isNotEmpty())
    KiyoriAlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.kiyori_system_vpn_apps)) },
        text = {
            Column {
                Text(stringResource(R.string.kiyori_system_vpn_apps_hint, availableSelection.size))
                if (failed) Text(stringResource(R.string.kiyori_system_vpn_error))
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(KiyoriVpnAppMode.entries) { option ->
                        KiyoriSettingsRow(
                            title = stringResource(option.label),
                            description = "",
                            kind = KiyoriSettingsRowKind.TOGGLE,
                            checked = mode == option,
                            enabled = !busy,
                            onClick = { mode = option },
                        )
                    }
                    if (mode != KiyoriVpnAppMode.ALL) {
                        item("vpn-app-search") {
                            KiyoriOutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                enabled = !busy,
                                label = { Text(stringResource(R.string.kiyori_system_vpn_apps_search)) },
                            )
                        }
                        if (visibleApps != null && filtered.isEmpty()) item("vpn-app-empty") {
                            Text(stringResource(if (visibleApps.orEmpty().isEmpty()) R.string.kiyori_system_vpn_apps_empty else R.string.kiyori_system_vpn_apps_no_matches))
                        }
                        items(filtered, key = VisibleVpnApp::packageName) { row ->
                            KiyoriSettingsRow(
                                title = row.name,
                                description = row.packageName,
                                kind = KiyoriSettingsRowKind.TOGGLE,
                                checked = row.packageName in selected,
                                enabled = !busy,
                                onClick = {
                                    selected = if (row.packageName in selected) selected - row.packageName
                                    else selected + row.packageName
                                },
                            )
                        }
                    }
                }
            }
        },
        dismissButton = { KiyoriDialogDismissButton(stringResource(R.string.cancel), onClick = onDismiss, enabled = !busy) },
        confirmButton = {
            KiyoriDialogConfirmButton(stringResource(R.string.confirm), enabled = canSave, busy = busy, onClick = {
                busy = true
                failed = false
                scope.launch {
                    try {
                        manager.updateSystemVpnApps(mode, availableSelection)
                        onDismiss()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        failed = true
                    } finally {
                        busy = false
                    }
                }
            })
        },
    )
}
