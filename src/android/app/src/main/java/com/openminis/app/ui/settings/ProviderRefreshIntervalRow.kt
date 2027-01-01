package com.openminis.app.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.data.repository.ProviderRepository

@Composable
private fun intervalLabel(minutes: Int): String = if (minutes % 60 == 0)
    stringResource(R.string.provider_refresh_interval_hour, minutes / 60)
else stringResource(R.string.provider_refresh_interval_min, minutes)

@Composable
internal fun ProviderRefreshIntervalRow(repo: ProviderRepository) {
    val current by repo.modelRefreshMinutes.collectAsState()
    var editing by rememberSaveable { mutableStateOf(false) }
    SettingsRow(title = stringResource(R.string.provider_refresh_interval_title),
        trailing = { Text(intervalLabel(current), color = MaterialTheme.colorScheme.primary) },
        onClick = { editing = true }, showDivider = false)
    if (!editing) return
    var value by rememberSaveable(current) { mutableStateOf(current.toString()) }
    val valid = value.toIntOrNull()?.takeIf { it in 1..10080 }
    AlertDialog(
        onDismissRequest = { editing = false },
        title = { Text(stringResource(R.string.provider_refresh_interval_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.provider_refresh_interval_help), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(value, { s ->
                    if (s.length <= 5 && s.all { it in '0'..'9' }) value = s
                }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    label = { Text(stringResource(R.string.provider_refresh_minutes_field)) },
                    isError = valid == null)
                Spacer(Modifier.height(8.dp))
                listOf(15, 30, 60, 180, 360, 720, 1440).forEach { minutes ->
                    SettingsChoiceRow(intervalLabel(minutes), valid == minutes,
                        { value = minutes.toString() }, showDivider = minutes != 1440)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid != null, onClick = {
                valid?.let { repo.setModelRefreshMinutes(it); editing = false }
            }) { Text(stringResource(R.string.rr_save)) }
        },
        dismissButton = { TextButton(onClick = { editing = false }) { Text(stringResource(R.string.rr_cancel)) } },
    )
}
