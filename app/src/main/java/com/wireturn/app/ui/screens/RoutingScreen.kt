@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class
)

package com.wireturn.app.ui.screens

import android.content.Intent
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.wireturn.app.R
import com.wireturn.app.domain.GeoResourceSet
import com.wireturn.app.domain.GeoRules
import com.wireturn.app.domain.RouteAction
import com.wireturn.app.domain.RouteProtocol
import com.wireturn.app.domain.RoutingRule
import com.wireturn.app.domain.RoutingSettings
import com.wireturn.app.domain.SavedRoutingPreset
import com.wireturn.app.XrayServiceState
import com.wireturn.app.data.kernel.ActiveXrayConfigProfile
import com.wireturn.app.ui.AppTopAppBar
import com.wireturn.app.viewmodel.GeoAssetsState
import com.wireturn.app.ui.activities.GeoResourcesActivity
import com.wireturn.app.ui.activities.RuleEditActivity
import com.wireturn.app.ui.activities.RuleEditResult
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.IconTextButton
import com.wireturn.app.ui.ItemPosition
import com.wireturn.app.ui.LabelGroup
import com.wireturn.app.ui.SectionHeader
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.StandardLeadingIcon
import com.wireturn.app.ui.SupportingText
import com.wireturn.app.ui.SwitchRow
import com.wireturn.app.ui.noFlingExpandConnection
import com.wireturn.app.ui.redact
import kotlinx.coroutines.launch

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
    // Geo sets already downloaded: a preset on one switches to it without downloading.
    cachedGeoIds: Set<String>,
    savedPresets: List<SavedRoutingPreset>,
    onSaveCustomGeoSource: (GeoResourceSet) -> Unit,
    onDownloadGeoAssets: (GeoResourceSet) -> Unit,
    onSavePreset: (SavedRoutingPreset) -> Unit,
    onDeletePreset: (String) -> Unit,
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
    val showImport = remember { mutableStateOf(false) }
    val showSavePreset = remember { mutableStateOf(false) }
    // What the export dialog exports: a saved preset, or the list as it is now.
    val exporting = remember { mutableStateOf<SavedRoutingPreset?>(null) }
    val pendingApply = remember { mutableStateOf<PendingPreset?>(null) }

    val installedGeo = GeoResourceSet.find(geoVariant, customGeoSources).takeIf { geoAssetsInstalled }
    val choices = PresetChoice.all(savedPresets)
    val matched = PresetChoice.find(choices, shown, installedGeo)
    val matchedLabel = matched?.label()

    // The list as a preset: no ByeDPI rules; the geo files when its rules name categories.
    fun currentAsPreset(name: String, id: String? = null): SavedRoutingPreset {
        val own = current.copy(rules = current.rules.filter { it.action != RouteAction.DPI }, preset = null)
        val geo = installedGeo?.takeIf { GeoRules.needsGeo(own) }
        return if (id != null) SavedRoutingPreset(id = id, name = name, routing = own, geo = geo)
        else SavedRoutingPreset(name = name, routing = own, geo = geo)
    }

    fun commit(p: PendingPreset) {
        current = p.next
        if (p.dns != null) importedDns = p.dns
        p.geo?.let { geo ->
            // A source not on the list yet is added to it; a cached one is switched to at once.
            val (source, isNew) = GeoRules.sourceFor(geo.geoipUrl, geo.geositeUrl, geo.name, customGeoSources)
            if (isNew) onSaveCustomGeoSource(source)
            onDownloadGeoAssets(source)
        }
    }

    // A preset takes over - asked first when it replaces own rules or changes the geo files.
    fun requestApply(
        name: String,
        key: String,
        routing: RoutingSettings,
        presetGeo: GeoResourceSet?,
        dns: RoutingImportedDns? = null
    ) {
        val next = routing.copy(rules = routing.rules.filter { it.action != RouteAction.DPI }, preset = key)
            .withDpiRulesOf(current)
        // Without a set of its own, its categories need whichever set - the default one when none is installed.
        val target = presetGeo ?: GeoResourceSet.RUNETFREEDOM.takeIf {
            installedGeo == null && GeoRules.needsGeo(next.copy(rules = next.rules.filter { r -> r.action != RouteAction.DPI }))
        }
        val geoChange = target?.takeIf { !GeoRules.sameFiles(it, installedGeo) }
        val ownRules = current.rules.any { it.action != RouteAction.DPI }
        val replacing = ownRules && matched == null && next != current
        val pending = PendingPreset(name, next, geoChange, dns, replacing)
        if (geoChange == null && !replacing) commit(pending) else pendingApply.value = pending
    }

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
            presetLabel = matchedLabel ?: stringResource(R.string.routing_preset_custom),
            onOpenPresets = { showPresets.value = true },
            onSavePreset = { showSavePreset.value = true },
            onOpenImport = { showImport.value = true },
            onOpenExport = { exporting.value = currentAsPreset(matchedLabel.orEmpty()) },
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
                    onOpen = { context.startActivity(Intent(context, GeoResourcesActivity::class.java)) }
                )
            }
        )
    }

    if (showPresets.value) {
        PresetsDialog(
            choices = choices,
            selected = matched,
            customGeoSources = customGeoSources,
            onSelect = { choice ->
                showPresets.value = false
                requestApply(choice.labelText(context), choice.key, choice.routing(context::getString), choice.geo)
            },
            onExport = { exporting.value = it },
            onDelete = { onDeletePreset(it.id) },
            onDismiss = { showPresets.value = false }
        )
    }

    pendingApply.value?.let { p ->
        ApplyPresetDialog(
            name = p.name,
            replacing = p.replacing,
            geo = p.geo,
            geoCached = p.geo != null && cachedGeoIds.any { id ->
                GeoRules.sameFiles(GeoResourceSet.find(id, customGeoSources), p.geo)
            },
            onConfirm = {
                commit(p)
                pendingApply.value = null
            },
            onDismiss = { pendingApply.value = null }
        )
    }

    if (showSavePreset.value) {
        // A user's preset the list is now keeps its name: saving again updates it.
        val matchedSaved = (matched as? PresetChoice.Saved)?.preset
        SavePresetDialog(
            initialName = matchedSaved?.name.orEmpty(),
            onSave = { name ->
                val preset = currentAsPreset(name, matchedSaved?.id?.takeIf { matchedSaved.name == name })
                onSavePreset(preset)
                // The list is that preset now, whichever else has the same rules.
                current = current.copy(preset = PresetChoice.savedKey(preset.id))
                showSavePreset.value = false
            },
            onDismiss = { showSavePreset.value = false }
        )
    }

    if (showImport.value) {
        RoutingImportDialog(
            installedGeoId = installedGeo?.id,
            customGeoSources = customGeoSources,
            onImport = { imported ->
                HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                showImport.value = false
                val ip = imported.geoipUrl
                val site = imported.geositeUrl
                val geo = if (ip != null && site != null) {
                    GeoRules.sourceFor(ip, site, imported.name.orEmpty(), customGeoSources).first
                } else null
                // Saved to the presets right away, then applied like one.
                val preset = SavedRoutingPreset(
                    name = imported.name ?: context.getString(R.string.routing_import_default_name),
                    routing = imported.routing,
                    geo = geo
                )
                onSavePreset(preset)
                val dns = RoutingImportedDns(imported.dns, imported.fakeDns)
                    .takeIf { imported.dns != null || imported.fakeDns != null }
                requestApply(preset.name, PresetChoice.savedKey(preset.id), preset.routing, geo, dns)
            },
            onDismiss = { showImport.value = false }
        )
    }

    exporting.value?.let { preset ->
        RoutingExportDialog(
            name = preset.name,
            routing = preset.routing,
            geo = preset.geo,
            onDismiss = { exporting.value = null }
        )
    }
}

// A preset waiting for the user's go-ahead: [next] the list it makes, [geo] the geo files it
// switches to (null: no change), [dns] an imported profile's DNS.
private data class PendingPreset(
    val name: String,
    val next: RoutingSettings,
    val geo: GeoResourceSet?,
    val dns: RoutingImportedDns?,
    val replacing: Boolean
)

private fun PresetChoice.labelText(context: android.content.Context): String = when (this) {
    is PresetChoice.BuiltIn -> context.getString(preset.labelRes)
    is PresetChoice.Saved -> preset.name.ifBlank { context.getString(R.string.routing_import_default_name) }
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
private fun SetsItem(
    position: ItemPosition,
    icon: Int,
    label: String,
    supporting: String,
    chevron: Boolean,
    privacyMode: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    SectionItem(
        position = position,
        chevron = chevron,
        onClick = {
            if (privacyMode) return@SectionItem
            HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
            onClick()
        }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StandardLeadingIcon {
                Icon(painterResource(icon), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
            LabelGroup(label = label, supportingText = supporting, modifier = Modifier.weight(1f))
        }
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
    onSavePreset: () -> Unit,
    onOpenImport: () -> Unit,
    onOpenExport: () -> Unit,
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
                SetsItem(
                    position = ItemPosition.Top,
                    icon = R.drawable.route_24px,
                    label = stringResource(R.string.routing_presets_choose),
                    supporting = presetLabel,
                    chevron = true,
                    privacyMode = privacyMode,
                    onClick = onOpenPresets
                )
            }
            item(key = "save_preset") {
                SetsItem(
                    position = ItemPosition.Middle,
                    icon = R.drawable.save_24px,
                    label = stringResource(R.string.routing_preset_save),
                    supporting = stringResource(R.string.routing_preset_save_desc),
                    chevron = false,
                    privacyMode = privacyMode,
                    onClick = onSavePreset
                )
            }
            item(key = "import") {
                SetsItem(
                    position = ItemPosition.Middle,
                    icon = R.drawable.content_paste_24px,
                    label = stringResource(R.string.routing_import_title),
                    supporting = stringResource(R.string.routing_import_desc),
                    chevron = true,
                    privacyMode = privacyMode,
                    onClick = onOpenImport
                )
            }
            item(key = "export") {
                SetsItem(
                    position = ItemPosition.Bottom,
                    icon = R.drawable.share_24px,
                    label = stringResource(R.string.routing_export_title),
                    supporting = stringResource(R.string.routing_export_desc),
                    chevron = true,
                    privacyMode = privacyMode,
                    onClick = onOpenExport
                )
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

/** How many rules [routing] has and where the rest goes. */
@Composable
fun routingSummary(routing: RoutingSettings): String {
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
