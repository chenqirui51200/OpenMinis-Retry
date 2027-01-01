package com.openminis.app.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Info
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalFocusManager
import com.openminis.app.ui.components.DialogTextField
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.openminis.app.R
import com.openminis.app.data.model.IntervalMode
import com.openminis.app.data.model.RequestRetryPolicy
import com.openminis.app.data.model.RequestRetryStore
import com.openminis.app.data.model.RetryEnd
import com.openminis.app.data.model.RetryKind
import com.openminis.app.data.model.RetryRule

private val RetryKind.label: Int get() = when (this) {
    RetryKind.NETWORK -> R.string.rr_network
    RetryKind.TIMEOUT -> R.string.rr_timeout
    RetryKind.STREAM -> R.string.rr_stream
    RetryKind.CONCURRENCY -> R.string.rr_concurrency
    RetryKind.RATE_LIMIT -> R.string.rr_rate_limit
    RetryKind.SILENT -> R.string.rr_silent
    RetryKind.EMPTY -> R.string.rr_empty
    RetryKind.DSML -> R.string.rr_dsml
    RetryKind.HTTP_500 -> R.string.rr_http_500
    RetryKind.HTTP_502 -> R.string.rr_http_502
    RetryKind.HTTP_503 -> R.string.rr_http_503
    RetryKind.HTTP_504 -> R.string.rr_http_504
    RetryKind.HTTP_529 -> R.string.rr_http_529
    RetryKind.SERVER_OTHER -> R.string.rr_server_other
    RetryKind.AUTH -> R.string.rr_auth
    RetryKind.CERTIFICATE -> R.string.rr_certificate
    RetryKind.CLIENT -> R.string.rr_client
    RetryKind.PROVIDER -> R.string.rr_provider
    RetryKind.TRANSIENT -> R.string.rr_transient
    RetryKind.DECODE -> R.string.rr_decode
    RetryKind.UNKNOWN -> R.string.rr_unknown
    RetryKind.DNS -> R.string.r5_dns
    RetryKind.CONNECT -> R.string.r5_connect
    RetryKind.HTTP_404 -> R.string.r5_404
    RetryKind.HTTP_409 -> R.string.r5_409
    RetryKind.HTTP_422 -> R.string.r5_422
    RetryKind.HTTP_522 -> R.string.r5_522
    RetryKind.HTTP_524 -> R.string.r5_524
}

private val RetryKind.stock: Int get() = when (this) {
    RetryKind.CONCURRENCY -> R.string.rr_stock_concurrency
    RetryKind.RATE_LIMIT -> R.string.rr_stock_rate
    RetryKind.EMPTY -> R.string.rr_stock_empty
    RetryKind.DSML -> R.string.rr_stock_dsml
    RetryKind.STREAM -> R.string.rr_stock_stream
    RetryKind.TIMEOUT, RetryKind.SILENT, RetryKind.TRANSIENT -> R.string.rr_stock_timeout
    RetryKind.DNS, RetryKind.CONNECT, RetryKind.NETWORK, RetryKind.HTTP_500, RetryKind.HTTP_502, RetryKind.HTTP_503,
    RetryKind.HTTP_504, RetryKind.HTTP_529 -> R.string.rr_stock_transient
    else -> R.string.rr_stock_off
}

private val IntervalMode.title: Int get() = when (this) {
    IntervalMode.FIXED -> R.string.rr_fixed
    IntervalMode.DOUBLE -> R.string.rr_double
    IntervalMode.SERIES -> R.string.rr_series
}

@Composable
private fun RetryRule.summary(): String {
    if (count == 0) return stringResource(R.string.rr_no_retry)
    val waits = (0 until minOf(count, 5)).joinToString(" → ") { delayAt(it).toString() }
    return stringResource(R.string.rr_summary, count, stringResource(mode.title), waits + if (count > 5) " …" else "")
}

@Composable
internal fun RequestRetryScreen(repo: com.openminis.app.data.repository.ProviderRepository, onBack: () -> Unit) {
    val context = LocalContext.current
    val config by repo.config.collectAsState()
    var grouped by remember { mutableStateOf(RequestRetryStore.grouped(context)) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    val target = config.modelGroups.firstOrNull { grouped && it.id == selected }?.id
    LaunchedEffect(selected, grouped, target) {
        if (selected != null && target == null) {
            repo.awaitConfigLoaded()
            if (repo.config.value.modelGroups.none { it.id == selected }) selected = null
        }
    }
    var revision by remember { mutableIntStateOf(0) }
    val policy = remember(grouped, target, revision) { RequestRetryStore.load(context, target) }
    var picking by rememberSaveable { mutableStateOf(false) }

    var editing by rememberSaveable(grouped, selected) { mutableStateOf<RetryKind?>(null) }
    var editWindow by rememberSaveable(grouped, selected) { mutableStateOf(false) }
    var resetting by rememberSaveable(grouped, selected) { mutableStateOf(false) }
    fun save(next: RequestRetryPolicy, window: Boolean = false) {
        if (grouped && selected != null && target == null) return
        RequestRetryStore.save(context, next, target, window)
        revision++
    }
    var panel by rememberSaveable(selected,grouped) { mutableStateOf("") }
    val selectedGroup = config.modelGroups.firstOrNull { it.id == target }
    val targetName = selectedGroup?.let { g ->
        if (config.modelGroups.count { it.name == g.name } > 1) "${g.name} · ${g.id.takeLast(8)}" else g.name
    } ?: stringResource(R.string.r7_global)
    val endLabels = listOf(R.string.rr_end_default,R.string.rr_end_next,R.string.rr_end_stop)
    val options = listOf(0, 50, 80, com.openminis.app.ui.chat.QuotedHistory.DEFAULT_KEEP, 99)
    val modes = listOf(R.string.r7_default, R.string.r7_next, R.string.r7_stop)
    val ownRetry = target != null && RequestRetryStore.overrides(context, target, false)
    val ownWindow = target != null && RequestRetryStore.overrides(context, target, true)
    fun inherit(window: Boolean) {
        target?.let { RequestRetryStore.inherit(context, it, window); revision++ }
    }
    var showRules by rememberSaveable(grouped, selected) { mutableStateOf(false) }
    val holder = rememberSaveableStateHolder()
    if (grouped && selected != null && target == null) {
        SettingsScaffold(title = stringResource(R.string.rr_title), onBack = onBack) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        return
    }
    val editor = editing
    val closeRules = { showRules = false }
    val closeEditor = { editing = null }
    BackHandler(enabled = showRules) { if (editing != null) closeEditor() else closeRules() }
    when {
        showRules && editor != null -> RetryEditor(editor, policy.rule(editor), editor in policy.rules,
            editor.parent?.let { it in policy.rules } == true, closeEditor) { rule ->
            save(RetryMenu.edit(policy, editor, rule))
            closeEditor()
        }
        showRules -> holder.SaveableStateProvider("rules:$grouped:${selected?.let { "id:$it" } ?: "global"}") {
            RetryRules(policy, if (grouped) targetName else null, closeRules, { editing = it }, { panel = "help" })
        }
        else -> holder.SaveableStateProvider("main") {
            SettingsScaffold(title = stringResource(R.string.rr_title), onBack = onBack) {
                SettingsSection(footer = if (grouped) stringResource(R.string.rx_help) else null) {
                    SettingsValueRow(stringResource(R.string.rx_scope),
                        stringResource(if (grouped) R.string.r7_each else R.string.r7_all),
                        onClick = { panel = "scope" }, showDivider = grouped)
                    if (grouped) SettingsRow(stringResource(R.string.rx_edit), subtitle = targetName,
                        onClick = { picking = true }, showDivider = false)
                }
                val status = if (target == null) null else stringResource(if (ownRetry) R.string.r6_own else R.string.rx_follow)
                SettingsSection(footer = stringResource(if (policy.enabled) R.string.r7_hint else R.string.r6_paused)) {
                    SettingsSwitchRow(stringResource(R.string.rr_enabled), subtitle = status, checked = policy.enabled,
                        onCheckedChange = { save(policy.copy(enabled = it)) })
                    if (policy.enabled) SettingsSwitchRow(stringResource(R.string.r7_wait),
                        checked = policy.respectServer, onCheckedChange = { save(policy.copy(respectServer = it)) })
                    SettingsValueRow(stringResource(R.string.rr_end), stringResource(modes[policy.end.ordinal]),
                        onClick = { panel = "end" }, showDivider = policy.enabled || ownRetry)
                    if (policy.enabled) SettingsValueRow(stringResource(R.string.r7_rules),
                        if (policy.rules.isEmpty()) stringResource(R.string.r7_stock)
                        else stringResource(R.string.r7_custom, policy.rules.size),
                        onClick = { showRules = true }, showDivider = ownRetry)
                    if (ownRetry) SettingsRow(stringResource(R.string.r7_follow), onClick = { panel = "inheritRetry" },
                        showChevron = false, showDivider = false, titleColor = MaterialTheme.colorScheme.primary)
                }
                val active = policy.historyKeep > 0
                SettingsSection(header = stringResource(R.string.rr_history),
                    footer = if (active) stringResource(R.string.rr_window_unit) else null) {
                    SettingsValueRow(stringResource(R.string.r7_keep),
                        if (active) stringResource(R.string.r7_turns, policy.historyKeep) else stringResource(R.string.r7_off),
                        subtitle = if (target == null) null else stringResource(if (ownWindow) R.string.r6_own else R.string.rx_follow),
                        onClick = { panel = "window" }, showDivider = active || ownWindow)
                    if (active) SettingsValueRow(stringResource(R.string.r7_outside),
                        stringResource(if (policy.summaryOutside) R.string.r7_summary else R.string.r7_quote),
                        onClick = { panel = "mode" }, showDivider = ownWindow)
                    if (ownWindow) SettingsRow(stringResource(R.string.r7_follow), onClick = { panel = "inheritWindow" },
                        showChevron = false, showDivider = false, titleColor = MaterialTheme.colorScheme.primary)
                }
                SettingsSection {
                    SettingsRow(stringResource(R.string.r6_reset), onClick = { resetting = true }, showDivider = false,
                        showChevron = false, titleColor = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
    if (panel.isNotEmpty()) {
        val reverting = panel.startsWith("inherit")
        val title = when (panel) {
            "end" -> R.string.rr_end
            "scope" -> R.string.rx_scope
            "window" -> R.string.rr_history
            "mode" -> R.string.r5_mode
            "inheritRetry" -> R.string.r6_follow_retry
            "inheritWindow" -> R.string.r6_follow_window
            else -> R.string.r6_help
        }
        val hint = when (panel) {
            "end" -> R.string.rr_end_help
            "scope" -> R.string.rx_help
            "window" -> R.string.rr_history_help
            "mode" -> null
            "help" -> R.string.rr_scope
            else -> R.string.r6_confirm
        }
        AlertDialog(onDismissRequest = { panel = "" }, title = { Text(stringResource(title)) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                if (hint != null) Text(stringResource(hint),style = MaterialTheme.typography.bodySmall)
                when (panel) {
                    "scope" -> listOf(false,true).forEach { each ->
                        SettingsChoiceRow(stringResource(if (each) R.string.rx_each else R.string.rx_all), grouped == each, {
                            panel = ""
                            if (each != grouped) {
                                RequestRetryStore.setGrouped(context,each); grouped = each; selected = null
                                if (each) picking = true
                            }
                        }, showDivider = !each)
                    }
                    "end" -> RetryEnd.entries.forEach { action ->
                        SettingsChoiceRow(stringResource(endLabels[action.ordinal]), policy.end == action,
                            { save(policy.copy(end = action)); panel = "" }, showDivider = action != RetryEnd.STOP)
                    }
                    "window" -> {
                        options.forEach { n ->
                            SettingsChoiceRow(if (n == 0) stringResource(R.string.rr_history_off) else stringResource(R.string.rr_history_keep,n),
                                policy.historyKeep == n, { save(policy.copy(historyKeep = n), true); panel = "" })
                        }
                        SettingsChoiceRow(stringResource(R.string.rr_window_custom), policy.historyKeep !in options,
                            { panel = ""; editWindow = true }, showDivider = false,
                            subtitle = if (policy.historyKeep !in options) stringResource(R.string.rr_history_keep,policy.historyKeep)
                                else stringResource(R.string.rr_window_range, RequestRetryStore.MAX_KEEP))
                    }
                    "mode" -> listOf(false, true).forEach { summary ->
                        SettingsChoiceRow(stringResource(if (summary) R.string.r5_summary else R.string.r5_quotes),
                            policy.summaryOutside == summary,
                            { save(policy.copy(summaryOutside = summary), true); panel = "" },
                            subtitle = stringResource(if (summary) R.string.r5_summary_hint else R.string.r5_quote_hint),
                            showDivider = !summary)
                    }
                    "help" -> listOf(R.string.rr_respect_help,R.string.rr_warning,R.string.rr_end_help,R.string.r6_guard).forEach {
                        Text(stringResource(it), modifier = Modifier.padding(top=12.dp),style = MaterialTheme.typography.bodySmall)
                    }
                    else -> Unit
                }
            } },
            confirmButton = { TextButton(onClick = { if (reverting) inherit(panel == "inheritWindow"); panel = "" }) {
                Text(stringResource(if (reverting) R.string.r7_follow else R.string.r6_done))
            } }, dismissButton = { if (reverting) TextButton(onClick = { panel = "" }) { Text(stringResource(R.string.rr_cancel)) } })
    }
    if (picking) AlertDialog(onDismissRequest = { picking = false },
        title = { Text(stringResource(R.string.rx_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SettingsChoiceRow(stringResource(R.string.rx_default), target == null, { selected = null; picking = false })
                config.modelGroups.forEach { g ->
                    SettingsChoiceRow(g.name, target == g.id, { selected = g.id; picking = false },
                        subtitle = if (config.modelGroups.count { it.name == g.name } > 1) g.id.takeLast(8) else null)
                }
            }
        }, confirmButton = { TextButton(onClick = { picking = false }) { Text(stringResource(R.string.rr_cancel)) } })
    if (editWindow) {
        var text by rememberSaveable { mutableStateOf((policy.customKeep ?: policy.historyKeep.takeIf { it > 0 }
            ?: com.openminis.app.ui.chat.QuotedHistory.DEFAULT_KEEP).toString()) }
        val n = RequestRetryStore.customTurns(text)
        AlertDialog(onDismissRequest = { editWindow = false; panel = "window" },
            title = { Text(stringResource(R.string.rr_window_custom)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.rr_window_range, RequestRetryStore.MAX_KEEP))
                    Spacer(Modifier.height(8.dp))
                    DialogTextField(text, { text = it }, singleLine = true, isError = n == null,
                        modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        placeholder = stringResource(R.string.rr_window_range, RequestRetryStore.MAX_KEEP))
                    Spacer(Modifier.height(8.dp))
                    Text(stringResource(if ((n ?: 0) >= 100) R.string.rr_window_limit else R.string.rr_window_unit),
                        style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(enabled = n != null, onClick = {
                n?.let { save(policy.copy(historyKeep = it, customKeep = it), true); editWindow = false }
            }) { Text(stringResource(R.string.rr_save)) } },
            dismissButton = { TextButton(onClick = { editWindow = false; panel = "window" }) { Text(stringResource(R.string.rr_cancel)) } })
    }
    if (resetting) AlertDialog(onDismissRequest = { resetting = false },
        title = { Text(stringResource(R.string.r6_reset)) },
        text = { Text(stringResource(R.string.r6_reset_hint)) },
        dismissButton = { TextButton(onClick = { resetting = false }) { Text(stringResource(R.string.rr_cancel)) } },
        confirmButton = { TextButton(onClick = { save(RequestRetryPolicy(historyKeep = policy.historyKeep, customKeep = policy.customKeep, summaryOutside = policy.summaryOutside)); resetting = false }) { Text(stringResource(R.string.rr_reset)) } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RetryRules(
    policy: RequestRetryPolicy, group: String?, back: () -> Unit,
    edit: (RetryKind) -> Unit, help: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var changed by rememberSaveable { mutableStateOf(false) }
    var open by rememberSaveable { mutableIntStateOf(-1) }
    val focus = LocalFocusManager.current
    val labels = RetryKind.entries.map { stringResource(it.label) }
    val visible = remember(labels, policy, query, changed) { RetryMenu.visible(labels, query, changed, policy) }
    val searching = query.isNotBlank() || changed
    SettingsScaffold(
        title = stringResource(R.string.r7_rules),
        navigation = { IconButton(onClick = back) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.common_back))
        } },
        actions = { IconButton(onClick = help) {
            Icon(Icons.Outlined.Info, stringResource(R.string.r6_help))
        } },
    ) {
        DialogTextField(
            value = query, onValueChange = { query = it.take(100) },
            placeholder = stringResource(R.string.r6_find),
            modifier = Modifier.padding(horizontal = 16.dp).padding(top = 12.dp),
            trailingIcon = if (query.isEmpty()) null else ({
                IconButton(onClick = { query = "" }) { Icon(Icons.Outlined.Close, stringResource(R.string.r6_clear)) }
            }),
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 8.dp)) {
            listOf(R.string.r6_all, R.string.r6_changed).forEachIndexed { i, title ->
                SegmentedButton(selected = changed == (i == 1), icon = {},
                    shape = SegmentedButtonDefaults.itemShape(index = i, count = 2),
                    onClick = { focus.clearFocus(); changed = i == 1 }) { Text(stringResource(title)) }
            }
        }
        if (visible.isEmpty()) {
            val hint = when (RetryMenu.code(query)) {
                413 -> R.string.r6_413
                499 -> R.string.r6_499
                else -> if (query.isBlank() && changed) R.string.r7_empty else R.string.r6_none
            }
            SettingsSection(header = group) {
                SettingsRow(stringResource(hint), showDivider = false, showChevron = false,
                    titleColor = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else if (searching) {
            visible.forEach { (name, kinds) ->
                SettingsSection(header = stringResource(name)) {
                    kinds.forEachIndexed { i, k ->
                        RetryItem(k, policy, i < kinds.lastIndex) { focus.clearFocus(); edit(k) }
                    }
                }
            }
        } else {
            SettingsSection(header = group) {
                visible.forEachIndexed { index, (title, kinds) ->
                    val expanded = open == index
                    val count = kinds.count { it in policy.rules }
                    val more = index < visible.lastIndex
                    SettingsRow(stringResource(title), showChevron = false, showDivider = expanded || more,
                        onClick = { focus.clearFocus(); open = if (expanded) -1 else index },
                        trailing = {
                            val secondary = MaterialTheme.colorScheme.onSurfaceVariant
                            if (count > 0) Text(stringResource(R.string.r7_custom, count),
                                style = MaterialTheme.typography.bodySmall, color = secondary)
                            Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                stringResource(if (expanded) R.string.r6_less else R.string.r6_more),
                                modifier = Modifier.size(20.dp), tint = secondary)
                        })
                    if (expanded) kinds.forEachIndexed { i, k ->
                        RetryItem(k, policy, i < kinds.lastIndex || more) { edit(k) }
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun RetryItem(kind: RetryKind, policy: RequestRetryPolicy, divider: Boolean, edit: () -> Unit) {
    val summary = policy.rules[kind]?.summary() ?: policy.rule(kind)?.let {
        stringResource(R.string.r5_inherit, stringResource(checkNotNull(kind.parent).label), it.summary())
    } ?: stringResource(kind.stock)
    SettingsRow(stringResource(kind.label), subtitle = summary, onClick = edit, showDivider = divider, minHeight = 72.dp)
}

@Composable
private fun RetryEditor(kind: RetryKind, current: RetryRule?, direct: Boolean, hasParentRule: Boolean, close: () -> Unit, save: (RetryRule?) -> Unit) {
    var confirmReset by rememberSaveable(kind) { mutableStateOf(false) }
    val resetLabel = stringResource(if (hasParentRule) R.string.r7_revert else R.string.rr_reset)
    if (confirmReset) AlertDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text(resetLabel) }, text = { Text(stringResource(kind.label)) },
        confirmButton = { TextButton(onClick = { save(null) }) { Text(resetLabel) } },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.rr_cancel)) } },
    )
    val initial = current ?: kind.seed()
    var mode by rememberSaveable(kind) { mutableStateOf(initial.mode) }
    var count by rememberSaveable(kind) { mutableStateOf(initial.count.toString()) }
    var base by rememberSaveable(kind) { mutableStateOf((initial.seconds.firstOrNull() ?: 1).toString()) }
    var sequence by rememberSaveable(kind) {
        mutableStateOf((0 until initial.count).joinToString(", ") { initial.delayAt(it).toString() })
    }
    val off = count.toIntOrNull() == 0
    val countOk = count.toIntOrNull() in 0..RetryRule.MAX_COUNT
    val rule = if (off) RetryRule(IntervalMode.FIXED, 0, listOf(1)) else
        RetryRule.parse(mode, count, if (mode == IntervalMode.SERIES) sequence else base)
    val custom = mode == IntervalMode.SERIES
    val fallback = if (!direct && current != null) {
        stringResource(R.string.r5_inherit, stringResource(checkNotNull(kind.parent).label), current.summary())
    } else stringResource(kind.stock)
    SettingsScaffold(
        title = stringResource(R.string.r7_interval),
        navigation = { TextButton(onClick = close) { Text(stringResource(R.string.rr_cancel)) } },
        actions = { TextButton(enabled = rule != null, onClick = { rule?.let(save) }) {
            Text(stringResource(R.string.rr_save))
        } }, centerTitle = true,
    ) {
        SettingsSection(header = stringResource(kind.label), footer = fallback) {
            SettingsCardBlock {
                Text(stringResource(R.string.rr_count), style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                DialogTextField(value = count, onValueChange = {
                    if (it.length <= 3 && it.all(Char::isDigit)) count = it
                }, isError = !countOk, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
        }
        if (!off) {
            SettingsSection(footer = stringResource(if (custom) R.string.rr_series_help else R.string.rr_seconds_help)) {
                IntervalMode.entries.forEach { option ->
                    SettingsChoiceRow(stringResource(option.title), mode == option, {
                        if (option == IntervalMode.SERIES && mode != option && rule != null) {
                            sequence = (0 until rule.count).joinToString(", ") { rule.delayAt(it).toString() }
                        }
                        mode = option
                    })
                }
                SettingsCardBlock {
                    Text(stringResource(if (custom) R.string.rr_values else R.string.rr_seconds),
                        style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    DialogTextField(value = if (custom) sequence else base, onValueChange = {
                        if (custom) {
                            if (it.length <= 650) sequence = it
                        } else if (it.length <= 4 && it.all(Char::isDigit)) base = it
                    }, singleLine = !custom, maxLines = if (custom) 4 else 1,
                        keyboardOptions = KeyboardOptions(keyboardType = if (custom) KeyboardType.Text else KeyboardType.Number),
                        isError = countOk && rule == null)
                }
            }
        }
        val note = when {
            off -> R.string.r7_zero
            kind == RetryKind.RATE_LIMIT || kind == RetryKind.CONCURRENCY -> R.string.rr_respect_help
            else -> null
        }
        if (rule != null) SettingsSection(header = stringResource(R.string.r7_preview),
            footer = note?.let { stringResource(it) }) {
            SettingsRow(rule.summary(), showDivider = false)
        }
        if (direct) SettingsSection {
            SettingsRow(resetLabel,
                onClick = { confirmReset = true }, showChevron = false, showDivider = false,
                titleColor = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(24.dp))
    }
}
