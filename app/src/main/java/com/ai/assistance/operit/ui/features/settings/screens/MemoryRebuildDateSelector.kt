package com.ai.assistance.operit.ui.features.settings.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.ai.assistance.operit.R
import com.ai.assistance.operit.api.chat.library.ChatMemoryDateRange
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MemoryRebuildDateSelector(onChange: (ChatMemoryDateRange?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var description by remember { mutableStateOf<String?>(null) }
    val picker = rememberDateRangePickerState()
    Column {
        TextButton(onClick = { open = true }) {
            Text(description ?: stringResource(R.string.chat_memory_rebuild_all_dates))
        }
        if (description != null) TextButton(onClick = { description = null; onChange(null) }) {
            Text(stringResource(R.string.chat_memory_rebuild_all_dates))
        }
    }
    if (open) DatePickerDialog(
        onDismissRequest = { open = false },
        confirmButton = {
            TextButton(enabled = picker.selectedStartDateMillis != null && picker.selectedEndDateMillis != null,
                onClick = {
                    val start = ChatMemoryDateRange.pickerDate(requireNotNull(picker.selectedStartDateMillis))
                    val end = ChatMemoryDateRange.pickerDate(requireNotNull(picker.selectedEndDateMillis))
                    onChange(ChatMemoryDateRange.fromDates(start, end, ZoneId.systemDefault()))
                    val format = DateTimeFormatter.ISO_LOCAL_DATE
                    description = "${start.format(format)} — ${end.format(format)}"
                    open = false
                }) { Text(stringResource(R.string.confirm)) }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.cancel)) } },
    ) {
        DateRangePicker(state = picker, modifier = Modifier.heightIn(max = 480.dp),
            title = { Text(stringResource(R.string.chat_memory_rebuild_date_range)) })
    }
}
