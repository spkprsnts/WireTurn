@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class
)

package com.wireturn.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.wireturn.app.R
import com.wireturn.app.domain.RouteAction
import com.wireturn.app.domain.RouteNetwork
import com.wireturn.app.domain.RouteProtocol
import com.wireturn.app.domain.RoutingEntries
import com.wireturn.app.domain.RoutingRule
import com.wireturn.app.ui.AppTopAppBar
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.ItemPosition
import com.wireturn.app.ui.LabelGroup
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.SupportingText
import com.wireturn.app.ui.TextFieldRow
import com.wireturn.app.ui.noFlingExpandConnection
import com.wireturn.app.ui.redact

// A set of enum values as their names - a Bundle takes those.
private inline fun <reified E : Enum<E>> enumSetSaver() = Saver<Set<E>, ArrayList<String>>(
    save = { set -> ArrayList(set.map { it.name }) },
    restore = { names -> names.mapNotNull { n -> enumValues<E>().find { it.name == n } }.toSet() }
)

/**
 * One rule, edited: what it matches and where it sends it. Done hands it back to the list (the
 * list's Save button saves it); back drops it, asking first when anything changed.
 */
@Composable
fun RuleEditScreen(
    rule: RoutingRule,
    isNew: Boolean,
    dpiBypassOn: Boolean,
    privacyMode: Boolean,
    onDone: (RoutingRule) -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var name by rememberSaveable(rule.id) { mutableStateOf(rule.name) }
    var action by rememberSaveable(rule.id) { mutableStateOf(rule.action) }
    var entriesText by rememberSaveable(rule.id) { mutableStateOf(rule.entries.joinToString("\n")) }
    var ports by rememberSaveable(rule.id) { mutableStateOf(rule.ports) }
    var networks by rememberSaveable(rule.id, stateSaver = enumSetSaver<RouteNetwork>()) { mutableStateOf(rule.networks) }
    var protocols by rememberSaveable(rule.id, stateSaver = enumSetSaver<RouteProtocol>()) { mutableStateOf(rule.protocols) }

    val entries = RoutingEntries.parse(entriesText)
    val invalidEntries = entries.filter(RoutingEntries::isMalformed)
    val (domains, ips) = RoutingEntries.split(entries - invalidEntries.toSet())
    val portsInvalid = ports.isNotBlank() && !RoutingEntries.isValidPorts(ports)
    val edited = rule.copy(
        name = name.trim(),
        action = action,
        domains = domains,
        ips = ips,
        ports = ports.replace(" ", ""),
        networks = if (networks.size == RouteNetwork.entries.size) emptySet() else networks,
        protocols = protocols
    )
    val noConditions = !edited.hasConditions && action != RouteAction.DPI
    val valid = invalidEntries.isEmpty() && !portsInvalid && !noConditions
    // A new rule starts blank: leaving it as it is needs no question either.
    val dirty = edited != rule

    val showDiscard = remember { mutableStateOf(false) }
    val showDelete = remember { mutableStateOf(false) }
    val handleBack = { if (dirty) showDiscard.value = true else onBack() }
    // Only while there's something to lose: otherwise the system's predictive back plays.
    BackHandler(enabled = dirty, onBack = handleBack)

    if (showDiscard.value) {
        AlertDialog(
            onDismissRequest = { showDiscard.value = false },
            title = { Text(stringResource(R.string.unsaved_changes_title)) },
            text = { Text(stringResource(R.string.routing_rule_unsaved_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDiscard.value = false
                        if (valid) onDone(edited)
                    },
                    enabled = valid
                ) { Text(stringResource(R.string.routing_rule_done)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showDiscard.value = false
                    onBack()
                }) { Text(stringResource(R.string.btn_discard)) }
            }
        )
    }

    if (showDelete.value) {
        AlertDialog(
            onDismissRequest = { showDelete.value = false },
            title = { Text(stringResource(R.string.routing_rule_delete_title)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        showDelete.value = false
                        onDelete()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) { Text(stringResource(R.string.routing_rule_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { showDelete.value = false }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    val topAppBarState = rememberTopAppBarState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        state = topAppBarState,
        flingAnimationSpec = null
    )

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.noFlingExpandConnection()),
        topBar = {
            AppTopAppBar(
                title = stringResource(if (isNew) R.string.routing_rule_new else R.string.routing_rule_edit),
                scrollBehavior = scrollBehavior,
                onBack = handleBack,
                actions = if (isNew) null else {
                    {
                        IconButton(onClick = {
                            HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                            showDelete.value = true
                        }) {
                            Icon(
                                painterResource(R.drawable.delete_24px),
                                contentDescription = stringResource(R.string.routing_rule_delete)
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            AnimatedVisibility(
                visible = isNew || dirty,
                enter = scaleIn(initialScale = 0.8f) + fadeIn(),
                exit = scaleOut(targetScale = 0.8f) + fadeOut()
            ) {
                SmallExtendedFloatingActionButton(
                    modifier = Modifier.navigationBarsPadding(),
                    onClick = {
                        if (valid) {
                            HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                            onDone(edited)
                        } else {
                            HapticUtil.perform(context, HapticUtil.Pattern.ERROR)
                        }
                    },
                    containerColor = if (valid) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.errorContainer,
                    contentColor = if (valid) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onErrorContainer,
                    icon = { Icon(painterResource(R.drawable.check_24px), null) },
                    text = { Text(stringResource(R.string.routing_rule_done)) }
                )
            }
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .fillMaxWidth()
                .wrapContentWidth(Alignment.CenterHorizontally)
                .widthIn(max = 840.dp)
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 18.dp)
                .navigationBarsPadding()
                .padding(bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            SectionItem(position = ItemPosition.Top) {
                TextFieldRow(
                    label = stringResource(R.string.routing_rule_name),
                    value = name,
                    onValueChange = { name = it },
                    placeholder = stringResource(R.string.routing_rule_name_placeholder)
                )
            }
            SectionItem(position = ItemPosition.Middle) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LabelGroup(
                        label = stringResource(R.string.routing_rule_action),
                        supportingText = if (action == RouteAction.DPI && !dpiBypassOn) {
                            stringResource(R.string.routing_rule_dpi_off_hint)
                        } else null
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RouteAction.entries.forEach { a ->
                            ChoiceChip(
                                label = stringResource(actionShortLabel(a)),
                                selected = action == a,
                                onClick = { action = a }
                            )
                        }
                    }
                }
            }
            SectionItem(position = ItemPosition.Middle) {
                TextFieldRow(
                    label = stringResource(R.string.routing_rule_entries),
                    value = entriesText.redact(privacyMode),
                    onValueChange = { if (!privacyMode) entriesText = it },
                    placeholder = stringResource(R.string.routing_rule_entries_placeholder),
                    supportingText = when {
                        invalidEntries.isNotEmpty() -> stringResource(
                            R.string.routing_rule_entries_invalid,
                            invalidEntries.take(3).joinToString(", ")
                        )

                        action == RouteAction.DPI -> stringResource(R.string.routing_rule_entries_dpi_desc)
                        else -> stringResource(R.string.routing_rule_entries_desc)
                    },
                    helpText = stringResource(R.string.routing_rule_entries_help),
                    isError = invalidEntries.isNotEmpty(),
                    readOnly = privacyMode,
                    privacyMode = privacyMode,
                    singleLine = false,
                    minLines = 3,
                    maxLines = 12,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false)
                )
            }
            SectionItem(position = ItemPosition.Middle) {
                TextFieldRow(
                    label = stringResource(R.string.routing_rule_ports),
                    value = ports,
                    onValueChange = { ports = it },
                    placeholder = stringResource(R.string.routing_rule_ports_placeholder),
                    supportingText = stringResource(
                        if (portsInvalid) R.string.routing_rule_ports_invalid else R.string.routing_rule_ports_desc
                    ),
                    isError = portsInvalid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, autoCorrectEnabled = false)
                )
            }
            SectionItem(position = ItemPosition.Middle) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LabelGroup(
                        label = stringResource(R.string.routing_rule_network),
                        supportingText = stringResource(R.string.routing_rule_network_desc)
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RouteNetwork.entries.forEach { n ->
                            ChoiceChip(
                                label = n.json.uppercase(),
                                selected = n in networks,
                                onClick = { networks = if (n in networks) networks - n else networks + n }
                            )
                        }
                    }
                }
            }
            SectionItem(position = ItemPosition.Bottom) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LabelGroup(
                        label = stringResource(R.string.routing_rule_protocol),
                        supportingText = stringResource(R.string.routing_rule_protocol_desc)
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RouteProtocol.entries.forEach { p ->
                            ChoiceChip(
                                label = protocolLabel(p),
                                selected = p in protocols,
                                onClick = { protocols = if (p in protocols) protocols - p else protocols + p }
                            )
                        }
                    }
                }
            }
            if (noConditions) {
                SupportingText(
                    text = stringResource(R.string.routing_rule_no_conditions),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    FilterChip(
        selected = selected,
        onClick = {
            HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
            onClick()
        },
        label = { Text(label) },
        leadingIcon = if (selected) {
            { Icon(painterResource(R.drawable.check_24px), null, Modifier.size(18.dp)) }
        } else null
    )
}
