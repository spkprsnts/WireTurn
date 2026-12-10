@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class
)

package com.wireturn.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.wireturn.app.R
import com.wireturn.app.domain.GeoResourceSet
import com.wireturn.app.domain.GeoRules
import com.wireturn.app.domain.ProviderLinkLoader
import com.wireturn.app.domain.RouteAction
import com.wireturn.app.domain.RouteProtocol
import com.wireturn.app.domain.RoutingProfile
import com.wireturn.app.domain.RoutingRule
import com.wireturn.app.domain.RoutingSettings
import com.wireturn.app.XrayServiceState
import com.wireturn.app.data.kernel.ActiveXrayConfigProfile
import com.wireturn.app.ui.AppTopAppBar
import com.wireturn.app.viewmodel.GeoAssetsState
import com.wireturn.app.ui.activities.RuleEditActivity
import com.wireturn.app.ui.activities.RuleEditResult
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.IconTextButton
import com.wireturn.app.ui.ItemPosition
import com.wireturn.app.ui.LabelGroup
import com.wireturn.app.ui.SectionHeader
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.SelectionDialog
import com.wireturn.app.ui.StandardLeadingIcon
import com.wireturn.app.ui.SupportingText
import com.wireturn.app.ui.SwitchRow
import com.wireturn.app.ui.noFlingExpandConnection
import com.wireturn.app.ui.redact
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** DNS settings an imported routing profile carries - the Xray settings take them over. */
data class RoutingImportedDns(val dns: String?, val fakeDns: Boolean?)

/**
 * The routing rules: an ordered list (first match wins) and where the rest goes, edited here and
 * saved with the Save button. [lockNote]: why they're shown, not edited - a subscription's
 * routing or a profile's own Xray config in effect; [effective] is then what runs.
 */
@Composable
fun RoutingScreen(
    initial: RoutingSettings,
    effective: RoutingSettings,
    lockNote: String?,
    // The subscription the lock is from, or the profile whose own config runs instead.
    lockSubscriptionName: String?,
    xrayConfigProfile: ActiveXrayConfigProfile?,
    dpiBypassOn: Boolean,
    privacyMode: Boolean,
    geoVariant: String,
    geoAssetsState: GeoAssetsState,
    geoAssetsProgress: Int,
    geoAssetsInstalled: Boolean,
    geoAssetsInstalledAt: Long,
    missingGeo: XrayServiceState.MissingGeo?,
    customGeoSources: List<GeoResourceSet>,
    onSaveCustomGeoSource: (GeoResourceSet) -> Unit,
    onDeleteCustomGeoSource: (String) -> Unit,
    onDownloadGeoAssets: (GeoResourceSet) -> Unit,
    onCancelGeoAssetsDownload: () -> Unit,
    onDeleteGeoAssets: () -> Unit,
    onSave: (RoutingSettings, RoutingImportedDns?) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val locked = lockNote != null
    // Saved with the activity: the editor is an activity of its own, and this one may be gone
    // by the time it returns.
    var current by rememberSaveable(stateSaver = RoutingSettingsSaver) { mutableStateOf(initial) }
    var importedDns by rememberSaveable(stateSaver = ImportedDnsSaver) { mutableStateOf<RoutingImportedDns?>(null) }
    val rules = current.rules
    val isModified = !locked && (current != initial || importedDns != null)
    val shown = if (locked) effective else current
    val installedGeoId = geoVariant.takeIf { geoAssetsInstalled }

    // The geo files the rules shown name (a profile's config: its own); ByeDPI's only count while it runs.
    val routesNeedGeo = if (xrayConfigProfile != null) xrayConfigProfile.needsGeo
    else GeoRules.needsGeo(
        if (dpiBypassOn) shown else shown.copy(rules = shown.rules.filter { it.action != RouteAction.DPI })
    )
    val geoNeededNote = when {
        !routesNeedGeo -> null
        xrayConfigProfile != null -> stringResource(R.string.geo_resources_needed_profile, xrayConfigProfile.profileName)
        lockSubscriptionName != null -> stringResource(R.string.geo_resources_needed_sub, lockSubscriptionName)
        else -> stringResource(R.string.geo_resources_needed)
    }

    val listState = rememberLazyListState()
    val showExitDialog = remember { mutableStateOf(false) }
    val showPresets = remember { mutableStateOf(false) }
    val pendingPreset = remember { mutableStateOf<RoutingPreset?>(null) }
    val showImport = remember { mutableStateOf(false) }

    val editRule = rememberLauncherForActivityResult(RuleEditActivity.Edit) { result ->
        current = when (result) {
            is RuleEditResult.Saved -> {
                val edited = result.rule
                if (current.rules.any { it.id == edited.id }) {
                    current.copy(rules = current.rules.map { if (it.id == edited.id) edited else it })
                } else current.copy(rules = current.rules + edited)
            }

            is RuleEditResult.Deleted -> current.copy(rules = current.rules.filterNot { it.id == result.id })
            null -> current
        }
    }

    fun applyPreset(preset: RoutingPreset) {
        current = preset.settings(current)
    }

    val handleBack = { if (isModified) showExitDialog.value = true else onBack() }
    BackHandler(enabled = isModified, onBack = handleBack)

    if (showExitDialog.value) {
        AlertDialog(
            onDismissRequest = { showExitDialog.value = false },
            title = { Text(stringResource(R.string.unsaved_changes_title)) },
            text = { Text(stringResource(R.string.unsaved_changes_desc)) },
            confirmButton = {
                TextButton(onClick = {
                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                    showExitDialog.value = false
                    onSave(current, importedDns)
                }) { Text(stringResource(R.string.btn_save)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showExitDialog.value = false
                    onBack()
                }) { Text(stringResource(R.string.btn_discard)) }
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
                title = stringResource(R.string.routing_title),
                scrollBehavior = scrollBehavior,
                onBack = handleBack
            )
        },
        floatingActionButton = {
            SaveFab(visible = isModified) {
                HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                onSave(current, importedDns)
            }
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { padding ->
        RuleList(
            listState = listState,
            padding = padding,
            shown = shown,
            locked = locked,
            lockNote = lockNote,
            dpiBypassOn = dpiBypassOn,
            privacyMode = privacyMode,
            presetLabel = RoutingPreset.matching(shown)?.let { stringResource(it.labelRes) }
                ?: stringResource(R.string.routing_preset_custom),
            onOpenPresets = { showPresets.value = true },
            onOpenImport = { showImport.value = true },
            onEdit = { editRule.launch(it) },
            onToggle = { rule, on ->
                current = current.copy(rules = current.rules.map { if (it.id == rule.id) it.copy(enabled = on) else it })
            },
            onMove = { from, to ->
                current = current.copy(rules = current.rules.toMutableList().apply { add(to, removeAt(from)) })
            },
            onAdd = { editRule.launch(null) },
            onDefault = { current = current.copy(defaultAction = it) },
            geoSection = {
                GeoResourcesSection(
                    geoVariant = geoVariant,
                    state = geoAssetsState,
                    progress = geoAssetsProgress,
                    installed = geoAssetsInstalled,
                    installedAt = geoAssetsInstalledAt,
                    customSources = customGeoSources,
                    neededNote = geoNeededNote,
                    missingGeo = missingGeo,
                    onDownload = onDownloadGeoAssets,
                    onCancelDownload = onCancelGeoAssetsDownload,
                    onDelete = onDeleteGeoAssets,
                    onSaveSource = onSaveCustomGeoSource,
                    onDeleteSource = onDeleteCustomGeoSource
                )
            }
        )
    }

    if (showPresets.value) {
        val isAvailable =
            { preset: RoutingPreset -> installedGeoId == null || preset.supports(installedGeoId) }
        SelectionDialog(
            title = stringResource(R.string.routing_presets_title),
            description = stringResource(R.string.routing_presets_desc),
            items = RoutingPreset.entries,
            isSelected = { it == RoutingPreset.matching(current) },
            onSelect = { preset ->
                if (isAvailable(preset)) {
                    showPresets.value = false
                    // Own rules (beyond ByeDPI's, which stay) are asked about before they go.
                    val own = current.rules.filter { it.action != RouteAction.DPI }
                    if (own.isEmpty() || RoutingPreset.matching(current) != null) applyPreset(preset)
                    else pendingPreset.value = preset
                }
            },
            onDismiss = { showPresets.value = false },
            footer = if (geoAssetsInstalled) null else {
                {
                    // geosite:/geoip: entries need the geo files - without them Xray won't start.
                    SupportingText(
                        text = stringResource(R.string.routing_presets_no_geo),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        ) { preset, _ ->
            Column(
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                verticalArrangement = Arrangement.Center
            ) {
                val available = isAvailable(preset)
                Text(
                    text = stringResource(preset.labelRes),
                    color = if (available) Color.Unspecified else LocalContentColor.current.copy(alpha = 0.38f)
                )
                SupportingText(
                    text = when {
                        available -> stringResource(preset.descRes)
                        preset.requiredGeo != null -> stringResource(
                            R.string.routing_preset_needs_geo,
                            geoVariantLabel(GeoResourceSet.find(preset.requiredGeo, emptyList()))
                        )

                        else -> stringResource(
                            R.string.routing_preset_unsupported_geo,
                            geoVariantLabel(GeoResourceSet.find(installedGeoId.orEmpty(), customGeoSources))
                        )
                    },
                    color = if (available) LocalContentColor.current.copy(alpha = 0.75f) else MaterialTheme.colorScheme.error
                )
            }
        }
    }

    pendingPreset.value?.let { preset ->
        AlertDialog(
            onDismissRequest = { pendingPreset.value = null },
            title = { Text(stringResource(R.string.routing_preset_replace_title)) },
            text = { Text(stringResource(R.string.routing_preset_replace_desc, stringResource(preset.labelRes))) },
            confirmButton = {
                TextButton(onClick = {
                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                    applyPreset(preset)
                    pendingPreset.value = null
                }) { Text(stringResource(R.string.routing_preset_replace)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingPreset.value = null }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }

    if (showImport.value) {
        RoutingProfileImportDialog(
            installedGeoId = installedGeoId,
            customGeoSources = customGeoSources,
            onApply = { profile ->
                HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                current = RoutingSettings.fromProfile(profile).withDpiRulesOf(current)
                if (profile.remoteDnsIp != null || profile.fakeDns != null) {
                    importedDns = RoutingImportedDns(profile.remoteDnsIp, profile.fakeDns)
                }
                // The profile's geo files: a known source is reused, others are added to the list.
                // Downloaded right away - the rules need them.
                GeoRules.sourceFor(profile, customGeoSources)?.let { (source, isNew) ->
                    if (isNew) onSaveCustomGeoSource(source)
                    if (!geoAssetsInstalled || installedGeoId != source.id) onDownloadGeoAssets(source)
                }
                showImport.value = false
            },
            onDismiss = { showImport.value = false }
        )
    }
}

private val RoutingSettingsSaver = Saver<RoutingSettings, String>(
    save = { it.toJson() },
    restore = { RoutingSettings.fromJson(it) }
)

private val ImportedDnsSaver = Saver<RoutingImportedDns?, List<Any?>>(
    save = { listOf(it != null, it?.dns, it?.fakeDns) },
    restore = { if (it[0] == true) RoutingImportedDns(it[1] as String?, it[2] as Boolean?) else null }
)

@Composable
private fun SaveFab(visible: Boolean, text: String? = null, onClick: () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = scaleIn(
            initialScale = 0.8f,
            animationSpec = spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow)
        ) + fadeIn(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()),
        exit = scaleOut(
            targetScale = 0.8f,
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)
        ) + fadeOut(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec())
    ) {
        SmallExtendedFloatingActionButton(
            modifier = Modifier.navigationBarsPadding(),
            onClick = onClick,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            icon = { Icon(painterResource(R.drawable.save_24px), null) },
            text = { Text(text ?: stringResource(R.string.btn_save)) }
        )
    }
}

@Composable
private fun GroupHeader(title: String, hint: String? = null) {
    Column(Modifier.padding(start = 8.dp, end = 8.dp)) {
        SectionHeader(title = title)
        if (hint != null) {
            SupportingText(text = hint, modifier = Modifier.padding(bottom = 12.dp))
        }
    }
}

@Composable
private fun RuleList(
    listState: LazyListState,
    padding: androidx.compose.foundation.layout.PaddingValues,
    shown: RoutingSettings,
    locked: Boolean,
    lockNote: String?,
    dpiBypassOn: Boolean,
    privacyMode: Boolean,
    presetLabel: String,
    onOpenPresets: () -> Unit,
    onOpenImport: () -> Unit,
    onEdit: (RoutingRule) -> Unit,
    onToggle: (RoutingRule, Boolean) -> Unit,
    onMove: (from: Int, to: Int) -> Unit,
    onAdd: () -> Unit,
    onDefault: (RouteAction) -> Unit,
    geoSection: @Composable () -> Unit
) {
    val context = LocalContext.current
    val rules = shown.rules

    // Dragging a rule by its handle: it follows the finger, and passes each neighbour whose
    // middle it crosses. Read in the row's graphicsLayer only, so a move redraws just that row.
    var draggedId by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }

    // The gesture outlives compositions (keyed on the rule): it reads the list as it is now.
    val currentRules by rememberUpdatedState(rules)
    val currentOnMove by rememberUpdatedState(onMove)

    fun dragBy(delta: Float) {
        val rules = currentRules
        val onMove = currentOnMove
        val id = draggedId ?: return
        dragOffset += delta
        val items = listState.layoutInfo.visibleItemsInfo
        val cur = items.find { it.key == id } ?: return
        val index = rules.indexOfFirst { it.id == id }.takeIf { it != -1 } ?: return
        val center = cur.offset + dragOffset + cur.size / 2f
        if (dragOffset > 0 && index < rules.lastIndex) {
            val next = items.find { it.key == rules[index + 1].id } ?: return
            if (center > next.offset + next.size / 2f) {
                onMove(index, index + 1)
                // Where the row's slot moves to: below the neighbour it passed.
                dragOffset -= (next.offset + next.size - cur.offset - cur.size)
                HapticUtil.perform(context, HapticUtil.Pattern.SELECTION)
            }
        } else if (dragOffset < 0 && index > 0) {
            val prev = items.find { it.key == rules[index - 1].id } ?: return
            if (center < prev.offset + prev.size / 2f) {
                onMove(index, index - 1)
                dragOffset -= (prev.offset - cur.offset)
                HapticUtil.perform(context, HapticUtil.Pattern.SELECTION)
            }
        }
    }

    val upLabel = stringResource(R.string.profile_move_up)
    val downLabel = stringResource(R.string.profile_move_down)

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .fillMaxWidth()
            .wrapContentWidth(Alignment.CenterHorizontally)
            .widthIn(max = 840.dp)
            .padding(padding)
            .consumeWindowInsets(padding)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
    ) {
        item(key = "top") { Spacer(Modifier.height(18.dp)) }

        if (lockNote != null) {
            item(key = "lock") {
                SectionItem(position = ItemPosition.Single) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StandardLeadingIcon {
                            Icon(
                                painterResource(R.drawable.lock_24px),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        LabelGroup(label = stringResource(R.string.routing_locked), supportingText = lockNote)
                    }
                }
            }
            item(key = "lock_gap") { Spacer(Modifier.height(11.dp)) }
        }

        // The geo files first: the presets and geosite:/geoip: entries below need them.
        item(key = "geo") { geoSection() }
        item(key = "geo_gap") { Spacer(Modifier.height(11.dp)) }

        if (lockNote == null) {
            item(key = "sets_header") { GroupHeader(stringResource(R.string.routing_group_sets)) }
            item(key = "presets") {
                SectionItem(
                    position = ItemPosition.Top,
                    chevron = true,
                    onClick = {
                        if (privacyMode) return@SectionItem
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        onOpenPresets()
                    }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StandardLeadingIcon {
                            Icon(
                                painterResource(R.drawable.route_24px),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        LabelGroup(
                            label = stringResource(R.string.routing_presets_title),
                            supportingText = presetLabel,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            item(key = "import") {
                SectionItem(
                    position = ItemPosition.Bottom,
                    chevron = true,
                    onClick = {
                        if (privacyMode) return@SectionItem
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        onOpenImport()
                    }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StandardLeadingIcon {
                            Icon(
                                painterResource(R.drawable.content_paste_24px),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        LabelGroup(
                            label = stringResource(R.string.routing_import_title),
                            supportingText = stringResource(R.string.routing_import_desc),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            item(key = "sets_gap") { Spacer(Modifier.height(11.dp)) }
        }

        item(key = "rules_header") {
            GroupHeader(
                stringResource(R.string.routing_group_rules),
                hint = stringResource(if (locked) R.string.routing_rules_hint_locked else R.string.routing_rules_hint)
            )
        }

        if (rules.isEmpty()) {
            item(key = "empty") {
                SectionItem(position = if (locked) ItemPosition.Single else ItemPosition.Top) {
                    LabelGroup(
                        label = stringResource(R.string.routing_rules_empty),
                        supportingText = stringResource(
                            if (shown.defaultAction == RouteAction.DIRECT) R.string.routing_rules_empty_direct
                            else R.string.routing_rules_empty_proxy
                        )
                    )
                }
            }
        }

        itemsIndexed(rules, key = { _, rule -> rule.id }) { index, rule ->
            val isDragged = rule.id == draggedId
            val last = locked && index == rules.lastIndex
            val position = when {
                index == 0 && last -> ItemPosition.Single
                index == 0 -> ItemPosition.Top
                last -> ItemPosition.Bottom
                else -> ItemPosition.Middle
            }
            val moveActions = if (locked) emptyList() else listOfNotNull(
                CustomAccessibilityAction(upLabel) { onMove(index, index - 1); true }.takeIf { index > 0 },
                CustomAccessibilityAction(downLabel) { onMove(index, index + 1); true }
                    .takeIf { index < rules.lastIndex }
            )
            Box(
                modifier = Modifier
                    .then(if (isDragged) Modifier.zIndex(1f) else Modifier.animateItem())
                    .graphicsLayer {
                        if (isDragged) {
                            translationY = dragOffset
                            scaleX = 1.02f
                            scaleY = 1.02f
                        }
                    }
                    .semantics { if (moveActions.isNotEmpty()) customActions = moveActions }
            ) {
                RuleRow(
                    rule = rule,
                    position = position,
                    locked = locked,
                    dpiBypassOn = dpiBypassOn,
                    privacyMode = privacyMode,
                    onClick = { onEdit(rule) },
                    onToggle = { onToggle(rule, it) },
                    dragHandle = if (locked) null else Modifier.pointerInput(rule.id) {
                        detectDragGestures(
                            onDragStart = {
                                draggedId = rule.id
                                dragOffset = 0f
                                HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                            },
                            onDragEnd = { draggedId = null; dragOffset = 0f },
                            onDragCancel = { draggedId = null; dragOffset = 0f },
                            onDrag = { change, amount ->
                                change.consume()
                                dragBy(amount.y)
                            }
                        )
                    }
                )
            }
        }

        if (!locked) {
            item(key = "add") {
                SectionItem(position = ItemPosition.Bottom) {
                    IconTextButton(
                        text = stringResource(R.string.routing_rule_add),
                        icon = R.drawable.add_24px,
                        onClick = {
                            if (privacyMode) return@IconTextButton
                            HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                            onAdd()
                        }
                    )
                }
            }
        }

        item(key = "default_gap") { Spacer(Modifier.height(11.dp)) }
        item(key = "default_header") {
            GroupHeader(
                stringResource(R.string.routing_group_default),
                hint = stringResource(R.string.routing_default_hint)
            )
        }
        val defaults = listOf(RouteAction.PROXY, RouteAction.DIRECT)
        itemsIndexed(defaults, key = { _, a -> "default_${a.json}" }) { i, action ->
            val selected = shown.defaultAction == action
            SectionItem(
                position = if (i == 0) ItemPosition.Top else ItemPosition.Bottom,
                enabled = !locked || selected,
                onClick = if (locked) null else {
                    {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        onDefault(action)
                    }
                }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LabelGroup(
                        label = stringResource(actionLabel(action)),
                        supportingText = stringResource(
                            if (action == RouteAction.PROXY) R.string.routing_default_proxy_desc
                            else R.string.routing_default_direct_desc
                        ),
                        modifier = Modifier.weight(1f)
                    )
                    Box(Modifier.clearAndSetSemantics {}) {
                        RadioButton(selected = selected, onClick = null)
                    }
                }
            }
        }

        item(key = "bottom") {
            Spacer(
                Modifier
                    .navigationBarsPadding()
                    .imePadding()
                    .height(96.dp)
            )
        }
    }
}

@Composable
private fun RuleRow(
    rule: RoutingRule,
    position: ItemPosition,
    locked: Boolean,
    dpiBypassOn: Boolean,
    privacyMode: Boolean,
    onClick: () -> Unit,
    onToggle: (Boolean) -> Unit,
    dragHandle: Modifier?
) {
    val context = LocalContext.current
    val conditions = ruleConditions(rule).redact(privacyMode)
    val title = rule.name.ifBlank { conditions }
    val supporting = buildList {
        add(stringResource(actionLabel(rule.action)))
        if (rule.name.isNotBlank() && conditions.isNotBlank()) add(conditions)
        if (rule.action == RouteAction.DPI && !dpiBypassOn) add(stringResource(R.string.routing_rule_dpi_off))
    }.joinToString(" · ")

    SectionItem(
        position = position,
        enabled = !locked || rule.enabled,
        onClick = if (locked) null else {
            {
                if (!privacyMode) {
                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                    onClick()
                }
            }
        }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                SwitchRow(
                    label = title,
                    supportingText = supporting,
                    checked = rule.enabled,
                    onCheckedChange = { on ->
                        HapticUtil.perform(
                            context,
                            if (on) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                        onToggle(on)
                    },
                    enabled = !locked,
                    isSplit = !locked,
                    leadingIcon = {
                        Icon(
                            painterResource(actionIcon(rule.action)),
                            contentDescription = null,
                            tint = actionColor(rule.action)
                        )
                    }
                )
            }
            if (dragHandle != null) {
                Box(
                    modifier = dragHandle
                        .padding(start = 4.dp)
                        .size(40.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painterResource(R.drawable.drag_indicator_24px),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** What a rule matches, in short: its first sites and addresses, network, ports and protocols. */
@Composable
private fun ruleConditions(rule: RoutingRule): String {
    val parts = mutableListOf<String>()
    val entries = rule.entries
    when {
        entries.size > 2 -> parts += stringResource(
            R.string.routing_rule_more,
            entries.take(2).joinToString(", "),
            entries.size - 2
        )

        entries.isNotEmpty() -> parts += entries.joinToString(", ")
        rule.usesBuiltInDpiList -> parts += stringResource(R.string.routing_rule_builtin_dpi)
    }
    if (rule.networks.size == 1) parts += rule.networks.first().json.uppercase()
    if (rule.ports.isNotBlank()) parts += stringResource(R.string.routing_rule_ports_short, rule.ports)
    if (rule.protocols.isNotEmpty()) {
        parts += RouteProtocol.entries.filter { it in rule.protocols }.joinToString(", ") { protocolLabel(it) }
    }
    return parts.joinToString(" · ")
}

internal fun protocolLabel(p: RouteProtocol): String = when (p) {
    RouteProtocol.HTTP -> "HTTP"
    RouteProtocol.TLS -> "TLS"
    RouteProtocol.QUIC -> "QUIC"
    RouteProtocol.BITTORRENT -> "BitTorrent"
}

internal fun actionLabel(action: RouteAction): Int = when (action) {
    RouteAction.PROXY -> R.string.routing_action_proxy
    RouteAction.DIRECT -> R.string.routing_action_direct
    RouteAction.BLOCK -> R.string.routing_action_block
    RouteAction.DPI -> R.string.routing_action_dpi
}

internal fun actionShortLabel(action: RouteAction): Int = when (action) {
    RouteAction.PROXY -> R.string.routing_action_proxy_short
    RouteAction.DIRECT -> R.string.routing_action_direct_short
    RouteAction.BLOCK -> R.string.routing_action_block_short
    RouteAction.DPI -> R.string.routing_action_dpi_short
}

internal fun actionIcon(action: RouteAction): Int = when (action) {
    RouteAction.PROXY -> R.drawable.vpn_key_24px
    RouteAction.DIRECT -> R.drawable.ethernet_24px
    RouteAction.BLOCK -> R.drawable.block_24px
    RouteAction.DPI -> R.drawable.bolt_24px
}

@Composable
internal fun actionColor(action: RouteAction): Color = when (action) {
    RouteAction.PROXY -> MaterialTheme.colorScheme.primary
    RouteAction.DIRECT -> MaterialTheme.colorScheme.tertiary
    RouteAction.BLOCK -> MaterialTheme.colorScheme.error
    RouteAction.DPI -> MaterialTheme.colorScheme.secondary
}

/** A summary of [routing] for the Xray settings: the preset it is, or how many rules and where the rest goes. */
@Composable
fun routingSummary(routing: RoutingSettings): String {
    RoutingPreset.matching(routing)?.let { return stringResource(it.labelRes) }
    val count = routing.rules.count { it.enabled }
    val rest = stringResource(
        if (routing.defaultAction == RouteAction.DIRECT) R.string.routing_summary_rest_direct
        else R.string.routing_summary_rest_proxy
    )
    if (count == 0) {
        return stringResource(
            if (routing.defaultAction == RouteAction.DIRECT) R.string.routing_rules_empty_direct
            else R.string.routing_rules_empty_proxy
        )
    }
    return pluralStringResource(R.plurals.routing_rules_count, count, count) + " · " + rest
}

/**
 * Ready-made rule sets, like v2rayNG's routing presets (issue #45). Choosing one replaces the
 * list - ByeDPI's rules stay; saving the screen applies it. Every category used here is in all
 * three built-in geo sources (runetfreedom, v2fly, Loyalsoldier) unless [requiredGeo] says otherwise.
 */
private enum class RoutingPreset(
    val labelRes: Int,
    val descRes: Int,
    val direct: String,
    val block: String = "",
    // The installed geo source it needs (a GeoResourceSet id), or null: any with its categories.
    val requiredGeo: String? = null,
    // Geo sources it can't run on - Xray won't start on a missing category.
    val unsupportedGeo: Set<String> = emptySet()
) {
    // v2rayNG's "Russia whitelist".
    RUSSIA(
        R.string.routing_preset_russia,
        R.string.routing_preset_russia_desc,
        "geosite:private,geoip:private,geosite:category-ru,geoip:ru",
        // category-ads is in every built-in source, RoscomVPN's too.
        block = "geosite:category-ads",
        // RoscomVPN's geoip.dat has no geoip:ru.
        unsupportedGeo = setOf(GeoResourceSet.ROSCOMVPN.id)
    ),

    // The same on RoscomVPN's files: its geoip:direct holds RU and BY CIDRs (in place of
    // geoip:ru), and the whitelist categories are RU services and hosting outside category-ru.
    ROSCOMVPN_RUSSIA(
        R.string.routing_preset_roscomvpn_russia,
        R.string.routing_preset_roscomvpn_russia_desc,
        "geosite:private,geosite:category-ru,geosite:whitelist,geoip:private,geoip:direct,geoip:whitelist",
        block = "geosite:category-ads",
        requiredGeo = GeoResourceSet.ROSCOMVPN.id
    ),

    // hydraponique/roscomvpn-routing's DEFAULT profile, with its own geo files. Its "proxy" list
    // (YouTube, Telegram, GitHub, Google Play, Twitch ads) is left to the default - checked against
    // these files, of those only Twitch ads also falls under a direct category (twitch).
    ROSCOMVPN(
        R.string.routing_preset_roscomvpn,
        R.string.routing_preset_roscomvpn_desc,
        "geosite:private,geosite:category-ru,geosite:whitelist,geosite:microsoft,geosite:apple," +
                "geosite:epicgames,geosite:riot,geosite:escapefromtarkov,geosite:steam,geosite:twitch," +
                "geosite:pinterest,geosite:faceit,geoip:private,geoip:direct",
        block = "geosite:win-spy,geosite:torrent,geosite:category-ads",
        requiredGeo = GeoResourceSet.ROSCOMVPN.id
    ),

    // Its WHITELIST profile, for whitelist-only mobile internet: only what those lists let
    // through goes direct - Microsoft, Steam and the like from the one above don't work there.
    ROSCOMVPN_WHITELIST(
        R.string.routing_preset_roscomvpn_whitelist,
        R.string.routing_preset_roscomvpn_whitelist_desc,
        "geosite:private,geosite:whitelist,geoip:private,geoip:whitelist",
        block = "geosite:win-spy,geosite:torrent,geosite:category-ads",
        requiredGeo = GeoResourceSet.ROSCOMVPN.id
    ),
    LOCAL(
        R.string.routing_preset_local,
        R.string.routing_preset_local_desc,
        "geosite:private,geoip:private",
        block = "geosite:category-ads"
    ),

    // No rules but ByeDPI's: runs without the geo files.
    ALL_TUNNEL(
        R.string.routing_preset_all_tunnel,
        R.string.routing_preset_all_tunnel_desc,
        ""
    );

    private val rules: List<RoutingRule>
        get() = listOfNotNull(
            RoutingRule.forList(RouteAction.BLOCK, block),
            RoutingRule.forList(RouteAction.DIRECT, direct)
        )

    /** The list after choosing it in place of [current]: its rules, [current]'s ByeDPI ones kept. */
    fun settings(current: RoutingSettings): RoutingSettings =
        RoutingSettings(rules, RouteAction.PROXY).withDpiRulesOf(current)

    /** Whether it can run on the installed geo source [geoId]. */
    fun supports(geoId: String): Boolean =
        (requiredGeo == null || requiredGeo == geoId) && geoId !in unsupportedGeo

    companion object {
        // What a rule does, without its id and name - order of entries aside.
        private fun shape(r: RoutingRule) =
            listOf(r.enabled, r.action, r.domains.toSet(), r.ips.toSet(), r.ports, r.networks, r.protocols)

        /** The preset [settings] are as they are (ByeDPI's rules aside), or null for a custom list. */
        fun matching(settings: RoutingSettings): RoutingPreset? {
            if (settings.defaultAction != RouteAction.PROXY) return null
            val own = settings.rules.filter { it.action != RouteAction.DPI }.map(::shape)
            return entries.find { preset -> preset.rules.map(::shape) == own }
        }
    }
}

// A pasted link's profile: [done] once it answered, [profile] null if not with one.
private data class FetchedRoutingProfile(
    val link: String,
    val done: Boolean,
    val profile: RoutingProfile?
)

/**
 * Imports a Happ/INCY routing profile (see [RoutingProfile]) as the rules: pasted as a link (to
 * the profile or with it), base64 or JSON, with what it will change listed before applying. Like
 * the presets, nothing is kept until the screen is saved - only the geo files download right away.
 */
@Composable
private fun RoutingProfileImportDialog(
    installedGeoId: String?,
    customGeoSources: List<GeoResourceSet>,
    onApply: (RoutingProfile) -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val textState = rememberTextFieldState()
    val text = textState.text.toString()
    // A link to the profile (INCY's): fetched once pasted.
    val link = remember(text) { RoutingProfile.linkOf(text) }
    val fetched by produceState<FetchedRoutingProfile?>(null, link) {
        if (link == null) return@produceState
        value = FetchedRoutingProfile(link, done = false, profile = null)
        val profile = withContext(Dispatchers.IO) { ProviderLinkLoader.fetchRoutingProfile(link) }
            ?.let(RoutingProfile::parse)
        value = FetchedRoutingProfile(link, done = true, profile = profile)
    }
    // The previous link's answer counts as still loading until this one's starts.
    val fetchedNow = fetched?.takeIf { it.link == link }
    val loading = link != null && fetchedNow?.done != true
    val profile = remember(text, fetchedNow) {
        if (link != null) fetchedNow?.profile else RoutingProfile.parse(text)
    }
    val invalid = text.isNotBlank() && !loading && profile == null
    // Remembered: a new custom source gets a fresh id each time it's made.
    val geo = remember(profile, customGeoSources) {
        profile?.let { GeoRules.sourceFor(it, customGeoSources) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.routing_import_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    state = textState,
                    label = { Text(stringResource(R.string.routing_import_field_label)) },
                    supportingText = {
                        Text(
                            stringResource(
                                when {
                                    loading -> R.string.routing_import_loading
                                    invalid && link != null -> R.string.routing_import_load_failed
                                    invalid -> R.string.routing_import_invalid
                                    else -> R.string.routing_import_hint
                                }
                            )
                        )
                    },
                    isError = invalid,
                    trailingIcon = {
                        IconButton(onClick = {
                            scope.launch {
                                val clip = runCatching {
                                    clipboard.getClipEntry()?.clipData
                                        ?.takeIf { it.itemCount > 0 }
                                        ?.getItemAt(0)?.text?.toString()
                                }.getOrNull()
                                if (!clip.isNullOrBlank()) textState.setTextAndPlaceCursorAtEnd(clip.trim())
                            }
                        }) {
                            Icon(
                                painter = painterResource(R.drawable.content_paste_24px),
                                contentDescription = stringResource(R.string.routing_import_paste)
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 4),
                    modifier = Modifier.fillMaxWidth()
                )

                if (profile != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val lines = buildList {
                            profile.name?.let { add(stringResource(R.string.routing_import_name, it)) }
                            add(
                                stringResource(
                                    R.string.routing_import_direct,
                                    profile.directSites.size + profile.directIp.size
                                )
                            )
                            add(
                                stringResource(
                                    R.string.routing_import_proxy,
                                    profile.proxySites.size + profile.proxyIp.size
                                )
                            )
                            add(
                                stringResource(
                                    R.string.routing_import_block,
                                    profile.blockSites.size + profile.blockIp.size
                                )
                            )
                            if (profile.globalProxy == false) add(stringResource(R.string.routing_import_default_direct))
                            profile.remoteDnsIp?.let { add(stringResource(R.string.routing_import_dns, it)) }
                            profile.fakeDns?.let {
                                add(
                                    stringResource(
                                        if (it) R.string.routing_import_fakedns_on
                                        else R.string.routing_import_fakedns_off
                                    )
                                )
                            }
                            geo?.let { (source, _) ->
                                add(
                                    stringResource(
                                        if (source.id == installedGeoId) R.string.routing_import_geo_installed
                                        else R.string.routing_import_geo_download,
                                        geoVariantLabel(source)
                                    )
                                )
                            }
                        }
                        lines.forEach { line ->
                            Text(text = line, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (profile.unsupported.isNotEmpty()) {
                            SupportingText(
                                text = stringResource(
                                    R.string.routing_import_unsupported,
                                    profile.unsupported.joinToString(", ")
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { profile?.let(onApply) }, enabled = profile != null) {
                Text(stringResource(R.string.routing_import_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}
