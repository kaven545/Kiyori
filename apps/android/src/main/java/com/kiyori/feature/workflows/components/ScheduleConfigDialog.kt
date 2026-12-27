package com.kiyori.feature.workflows.components

import com.kiyori.ui.components.KiyoriExposedDropdownMenu

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.kiyori.design.theme.KiyoriUiShapes
import com.kiyori.runtime.workflows.WorkflowScheduler
import com.kiyori.ui.components.KiyoriAlertDialog
import com.kiyori.ui.components.KiyoriOutlinedTextField
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Schedule Configuration Dialog
 * 
 * Provides a user-friendly interface for configuring workflow schedules
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleConfigDialog(
    initialScheduleType: String = "interval",
    initialConfig: Map<String, String> = emptyMap(),
    onDismiss: () -> Unit,
    onConfirm: (scheduleType: String, config: Map<String, String>) -> Unit
) {
    val context = LocalContext.current
    val currentLocale = LocalConfiguration.current.locales[0]
    var scheduleType by remember { mutableStateOf(initialScheduleType) }
    var scheduleTypeExpanded by remember { mutableStateOf(false) }
    
    // Interval configuration
    var intervalValue by remember { 
        mutableStateOf(initialConfig["interval_ms"]?.toLongOrNull()?.let { it / 60000 }?.toString() ?: "15") 
    }
    var intervalUnit by remember { mutableStateOf("minutes") }
    var intervalUnitExpanded by remember { mutableStateOf(false) }
    
    // 选择器可以从今天打开，但未解析成功的字段必须留空，不能把当前时间写回旧配置。
    val zone = remember(initialConfig) { ZoneId.systemDefault() }
    val original = initialConfig["specific_time"]
    val initialTime = remember(original, zone) {
        original?.let { WorkflowScheduler.parseSpecificTime(it, zone)?.toLocalDateTime() }
    }
    var selectedDate by remember(initialConfig) { mutableStateOf(initialTime?.toLocalDate()) }
    var selectedTime by remember(initialConfig) { mutableStateOf(initialTime?.toLocalTime()) }
    val specificTime = remember(selectedDate, selectedTime, original, zone) {
        selectedDate?.let { date ->
            selectedTime?.let { time ->
                WorkflowScheduler.formatSpecificTime(LocalDateTime.of(date, time), zone, original)
            }
        }
    }
    val target = remember(specificTime, zone) {
        specificTime?.let { WorkflowScheduler.parseSpecificTime(it, zone)?.toInstant() }
    }
    
    // Cron configuration
    var cronExpression by remember { mutableStateOf(initialConfig["cron_expression"] ?: "0 0 * * *") }
    var cronPresetExpanded by remember { mutableStateOf(false) }
    
    // Common settings
    var repeat by remember { mutableStateOf(initialConfig["repeat"]?.toBoolean() ?: true) }
    val initialEnabled = initialConfig["enabled"]
    var enabled by remember(initialConfig) { mutableStateOf(initialEnabled?.toBoolean() ?: true) }
    var invalidEnabled by remember(initialConfig) {
        mutableStateOf(initialEnabled != null && !initialEnabled.equals("true", true) && !initialEnabled.equals("false", true))
    }
    var confirmRejected by remember(selectedDate, selectedTime, enabled) { mutableStateOf(false) }
    val keepDisabled = !enabled && original != null && selectedDate == null && selectedTime == null
    fun validTime(): Boolean {
        if (invalidEnabled) return false
        if (keepDisabled) return true
        if (target == null || zone != ZoneId.systemDefault()) return false
        return !enabled || target.toEpochMilli() > System.currentTimeMillis()
    }
    
    val scheduleTypes = mapOf(
        "interval" to stringResource(R.string.workflow_schedule_type_interval),
        "specific_time" to stringResource(R.string.workflow_schedule_type_specific_time),
        "cron" to stringResource(R.string.workflow_schedule_type_cron)
    )
    
    val intervalUnits = mapOf(
        "minutes" to stringResource(R.string.workflow_interval_unit_minutes),
        "hours" to stringResource(R.string.workflow_interval_unit_hours),
        "days" to stringResource(R.string.workflow_interval_unit_days)
    )
    
    val cronPresets = mapOf(
        "0 0 * * *" to stringResource(R.string.workflow_cron_preset_daily_midnight),
        "0 9 * * *" to stringResource(R.string.workflow_cron_preset_daily_9am),
        "0 12 * * *" to stringResource(R.string.workflow_cron_preset_daily_noon),
        "0 18 * * *" to stringResource(R.string.workflow_cron_preset_daily_6pm),
        "0 */2 * * *" to stringResource(R.string.workflow_cron_preset_every_2_hours),
        "0 */6 * * *" to stringResource(R.string.workflow_cron_preset_every_6_hours),
        "*/15 * * * *" to stringResource(R.string.workflow_cron_preset_every_15_minutes),
        "*/30 * * * *" to stringResource(R.string.workflow_cron_preset_every_30_minutes),
        "0 0 * * 1" to stringResource(R.string.workflow_cron_preset_every_monday_midnight),
        "0 9 * * 1-5" to stringResource(R.string.workflow_cron_preset_workday_9am)
    )

    KiyoriAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.workflow_schedule_dialog_title)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Schedule type selector
                ExposedDropdownMenuBox(
                    expanded = scheduleTypeExpanded,
                    onExpandedChange = { scheduleTypeExpanded = !scheduleTypeExpanded }
                ) {
                    KiyoriOutlinedTextField(
                        value = scheduleTypes[scheduleType] ?: "",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text(stringResource(R.string.workflow_schedule_type_label)) },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = scheduleTypeExpanded) },
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    )
                    KiyoriExposedDropdownMenu(
                        expanded = scheduleTypeExpanded,
                        onDismissRequest = { scheduleTypeExpanded = false }
                    ) {
                        scheduleTypes.forEach { (key, value) ->
                            com.kiyori.ui.components.KiyoriMenuItem(
                                text = { Text(value) },
                                onClick = {
                                    scheduleType = key
                                    scheduleTypeExpanded = false
                                }
                            )
                        }
                    }
                }

                HorizontalDivider()

                // Configuration based on schedule type
                when (scheduleType) {
                    "interval" -> {
                        Text(
                            text = stringResource(R.string.workflow_interval_config_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            KiyoriOutlinedTextField(
                                value = intervalValue,
                                onValueChange = { intervalValue = it },
                                label = { Text(stringResource(R.string.workflow_interval_value_label)) },
                                modifier = Modifier.weight(1f),
                                singleLine = true
                            )
                            
                            ExposedDropdownMenuBox(
                                expanded = intervalUnitExpanded,
                                onExpandedChange = { intervalUnitExpanded = !intervalUnitExpanded },
                                modifier = Modifier.weight(1f)
                            ) {
                                KiyoriOutlinedTextField(
                                    value = intervalUnits[intervalUnit] ?: "",
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text(stringResource(R.string.workflow_interval_unit_label)) },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = intervalUnitExpanded) },
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                                )
                                KiyoriExposedDropdownMenu(
                                    expanded = intervalUnitExpanded,
                                    onDismissRequest = { intervalUnitExpanded = false }
                                ) {
                                    intervalUnits.forEach { (key, value) ->
                                        com.kiyori.ui.components.KiyoriMenuItem(
                                            text = { Text(value) },
                                            onClick = {
                                                intervalUnit = key
                                                intervalUnitExpanded = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        
                        Text(
                            text = stringResource(R.string.workflow_schedule_min_interval_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    
                    "specific_time" -> {
                        Text(
                            text = stringResource(R.string.workflow_specific_time_config_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        
                        // 日期选择器
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val date = selectedDate ?: LocalDate.now(zone)
                                    DatePickerDialog(
                                        context,
                                        { _, year, month, dayOfMonth ->
                                            selectedDate = LocalDate.of(year, month + 1, dayOfMonth)
                                        },
                                        date.year,
                                        date.monthValue - 1,
                                        date.dayOfMonth
                                    ).show()
                                }
                        ) {
                            KiyoriOutlinedTextField(
                                value = selectedDate?.let {
                                    String.format(currentLocale, "%04d-%02d-%02d", it.year, it.monthValue, it.dayOfMonth)
                                }.orEmpty(),
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(stringResource(R.string.workflow_date_label)) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.DateRange,
                                        contentDescription = stringResource(R.string.workflow_select_date)
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                enabled = false,
                                colors = OutlinedTextFieldDefaults.colors(
                                    disabledTextColor = MaterialTheme.colorScheme.onSurface,
                                    disabledBorderColor = MaterialTheme.colorScheme.outline,
                                    disabledLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                        
                        Spacer(modifier = Modifier.height(8.dp))
                        
                        // 时间选择器
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val time = selectedTime ?: LocalTime.now(zone)
                                    TimePickerDialog(
                                        context,
                                        { _, hourOfDay, minute ->
                                            selectedTime = LocalTime.of(hourOfDay, minute, selectedTime?.second ?: 0)
                                        },
                                        time.hour,
                                        time.minute,
                                        true // 24小时制
                                    ).show()
                                }
                        ) {
                            KiyoriOutlinedTextField(
                                value = selectedTime?.let {
                                    String.format(currentLocale, "%02d:%02d:%02d", it.hour, it.minute, it.second)
                                }.orEmpty(),
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(stringResource(R.string.workflow_time_label)) },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Schedule,
                                        contentDescription = stringResource(R.string.workflow_select_time)
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                enabled = false,
                                colors = OutlinedTextFieldDefaults.colors(
                                    disabledTextColor = MaterialTheme.colorScheme.onSurface,
                                    disabledBorderColor = MaterialTheme.colorScheme.outline,
                                    disabledLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    disabledLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                        }
                        
                        Spacer(modifier = Modifier.height(8.dp))
                        
                        val displayTime = specificTime ?: original
                        if (displayTime != null) {
                            Text(
                                text = stringResource(R.string.workflow_schedule_execute_time_format, "$displayTime (${zone.id})"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (confirmRejected || (displayTime != null && (target == null || !validTime()))) {
                            Text(
                                text = stringResource(R.string.workflow_error_cannot_schedule),
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                    
                    "cron" -> {
                        Text(
                            text = stringResource(R.string.workflow_cron_config_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        
                        ExposedDropdownMenuBox(
                            expanded = cronPresetExpanded,
                            onExpandedChange = { cronPresetExpanded = !cronPresetExpanded }
                        ) {
                            KiyoriOutlinedTextField(
                                value = stringResource(R.string.workflow_select_preset_template),
                                onValueChange = {},
                                readOnly = true,
                                label = { Text(stringResource(R.string.workflow_preset_template_label)) },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = cronPresetExpanded) },
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                            )
                            KiyoriExposedDropdownMenu(
                                expanded = cronPresetExpanded,
                                onDismissRequest = { cronPresetExpanded = false }
                            ) {
                                cronPresets.forEach { (expression, description) ->
                                    com.kiyori.ui.components.KiyoriMenuItem(
                                        text = { 
                                            Column {
                                                Text(description)
                                                Text(
                                                    text = expression,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        },
                                        onClick = {
                                            cronExpression = expression
                                            cronPresetExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                        
                        Spacer(modifier = Modifier.height(8.dp))
                        
                        KiyoriOutlinedTextField(
                            value = cronExpression,
                            onValueChange = { cronExpression = it },
                            label = { Text(stringResource(R.string.workflow_cron_expression_label)) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            placeholder = { Text(stringResource(R.string.workflow_cron_expression_placeholder)) }
                        )
                        
                        Text(
                            text = stringResource(R.string.workflow_cron_format_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HorizontalDivider()

                // Common settings
                Text(
                    text = stringResource(R.string.workflow_common_settings_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.workflow_repeat_label))
                    com.kiyori.ui.components.KiyoriSwitch(
                        checked = repeat,
                        onCheckedChange = { repeat = it }
                    )
                }
                
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.workflow_schedule_enabled_label))
                    com.kiyori.ui.components.KiyoriSwitch(
                        checked = enabled,
                        onCheckedChange = {
                            enabled = it
                            invalidEnabled = false
                        }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val config = mutableMapOf<String, String>()
                    config["schedule_type"] = scheduleType
                    config["enabled"] = enabled.toString()
                    config["repeat"] = repeat.toString()
                    
                    when (scheduleType) {
                        "interval" -> {
                            val value = intervalValue.toLongOrNull() ?: 15
                            val multiplier = when (intervalUnit) {
                                "hours" -> 60
                                "days" -> 60 * 24
                                else -> 1 // minutes
                            }
                            config["interval_ms"] = (value * multiplier * 60 * 1000).toString()
                        }
                        "specific_time" -> {
                            val raw = if (keepDisabled) original else specificTime
                            if (raw == null || !validTime()) {
                                confirmRejected = true
                                return@TextButton
                            }
                            config["specific_time"] = raw
                        }
                        "cron" -> {
                            if (cronExpression.isNotBlank()) {
                                config["cron_expression"] = cronExpression
                            }
                        }
                    }
                    
                    onConfirm(scheduleType, config)
                }
            ) {
                Text(stringResource(R.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel_action))
            }
        }
    )
}

