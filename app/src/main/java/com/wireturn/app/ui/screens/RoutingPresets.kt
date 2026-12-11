@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class
)

package com.wireturn.app.ui.screens

import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.toClipEntry
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.wireturn.app.R
import com.wireturn.app.domain.GeoResourceSet
import com.wireturn.app.domain.GeoRules
import com.wireturn.app.domain.ImportedRouting
import com.wireturn.app.domain.ProviderLinkLoader
import com.wireturn.app.domain.RouteAction
import com.wireturn.app.domain.RoutingExportLoss
import com.wireturn.app.domain.RoutingFormat
import com.wireturn.app.domain.RoutingFormats
import com.wireturn.app.domain.RoutingRule
import com.wireturn.app.domain.RoutingSettings
import com.wireturn.app.domain.SavedRoutingPreset
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.SelectionDialog
import com.wireturn.app.ui.SupportingText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// One rule of a built-in preset: its name (as a string resource, the list stores it in the
// language it was chosen in) and its comma-separated entries.
private class PresetRule(val nameRes: Int, val action: RouteAction, val entries: String)

private val ADS = PresetRule(R.string.routing_rule_name_ads, RouteAction.BLOCK, "geosite:category-ads")
private val WIN_SPY = PresetRule(R.string.routing_rule_name_win_spy, RouteAction.BLOCK, "geosite:win-spy")
private val TORRENT = PresetRule(R.string.routing_rule_name_torrent, RouteAction.BLOCK, "geosite:torrent")
private val LOCAL_NETWORK =
    PresetRule(R.string.routing_rule_name_local, RouteAction.DIRECT, "geosite:private,geoip:private")

/**
 * The built-in presets, like v2rayNG's (issue #45): named rules, the blocked ones first, the local
 * network apart from the rest. [geo]: the geo files they're written for, switched to with them;
 * null - categories every built-in set has.
 */
internal enum class BuiltInRoutingPreset(
    val labelRes: Int,
    val descRes: Int,
    private val presetRules: List<PresetRule>,
    val geo: GeoResourceSet? = null
) {
    // v2rayNG's "Russia whitelist" - geoip:ru isn't in RoscomVPN's files, so on runetfreedom's.
    RUSSIA(
        R.string.routing_preset_russia,
        R.string.routing_preset_russia_desc,
        listOf(
            ADS,
            LOCAL_NETWORK,
            PresetRule(R.string.routing_rule_name_russia, RouteAction.DIRECT, "geosite:category-ru,geoip:ru")
        ),
        geo = GeoResourceSet.RUNETFREEDOM
    ),

    // The same on RoscomVPN's files: its geoip:direct holds RU and BY CIDRs (in place of
    // geoip:ru), and the whitelist categories are RU services and hosting outside category-ru.
    ROSCOMVPN_RUSSIA(
        R.string.routing_preset_roscomvpn_russia,
        R.string.routing_preset_roscomvpn_russia_desc,
        listOf(
            ADS,
            LOCAL_NETWORK,
            PresetRule(R.string.routing_rule_name_russia_belarus, RouteAction.DIRECT, "geosite:category-ru,geoip:direct"),
            PresetRule(R.string.routing_rule_name_whitelists, RouteAction.DIRECT, "geosite:whitelist,geoip:whitelist")
        ),
        geo = GeoResourceSet.ROSCOMVPN
    ),

    // hydraponique/roscomvpn-routing's DEFAULT profile. Its "proxy" list (YouTube, Telegram,
    // GitHub, Google Play, Twitch ads) is left to the default - checked against these files, of
    // those only Twitch ads also falls under a direct category (twitch).
    ROSCOMVPN(
        R.string.routing_preset_roscomvpn,
        R.string.routing_preset_roscomvpn_desc,
        listOf(
            WIN_SPY,
            TORRENT,
            ADS,
            LOCAL_NETWORK,
            PresetRule(R.string.routing_rule_name_russia_belarus, RouteAction.DIRECT, "geosite:category-ru,geoip:direct"),
            PresetRule(R.string.routing_rule_name_whitelists, RouteAction.DIRECT, "geosite:whitelist"),
            PresetRule(
                R.string.routing_rule_name_games_services,
                RouteAction.DIRECT,
                "geosite:microsoft,geosite:apple,geosite:epicgames,geosite:riot,geosite:escapefromtarkov," +
                        "geosite:steam,geosite:twitch,geosite:pinterest,geosite:faceit"
            )
        ),
        geo = GeoResourceSet.ROSCOMVPN
    ),

    // Its WHITELIST profile, for whitelist-only mobile internet: only what those lists let
    // through goes direct - Microsoft, Steam and the like from the one above don't work there.
    ROSCOMVPN_WHITELIST(
        R.string.routing_preset_roscomvpn_whitelist,
        R.string.routing_preset_roscomvpn_whitelist_desc,
        listOf(
            WIN_SPY,
            TORRENT,
            ADS,
            LOCAL_NETWORK,
            PresetRule(R.string.routing_rule_name_whitelists, RouteAction.DIRECT, "geosite:whitelist,geoip:whitelist")
        ),
        geo = GeoResourceSet.ROSCOMVPN
    ),
    LOCAL(
        R.string.routing_preset_local,
        R.string.routing_preset_local_desc,
        listOf(ADS, LOCAL_NETWORK)
    ),

    // No rules but ByeDPI's: runs without the geo files.
    ALL_TUNNEL(
        R.string.routing_preset_all_tunnel,
        R.string.routing_preset_all_tunnel_desc,
        emptyList()
    );

    /** Its rules, named by [name] (a string resource's text). */
    fun routing(name: (Int) -> String): RoutingSettings = RoutingSettings(
        presetRules.mapNotNull { RoutingRule.forList(it.action, it.entries, name(it.nameRes)) },
        RouteAction.PROXY
    )
}

/** A preset to choose: a built-in one or one the user saved. */
internal sealed interface PresetChoice {
    val geo: GeoResourceSet?

    /** What [RoutingSettings.preset] names it by. */
    val key: String

    /** Its rules - no ByeDPI ones, those stay the device's. */
    fun routing(name: (Int) -> String): RoutingSettings

    data class BuiltIn(val preset: BuiltInRoutingPreset) : PresetChoice {
        override val geo get() = preset.geo
        override val key get() = "builtin:${preset.name}"
        override fun routing(name: (Int) -> String) = preset.routing(name)
    }

    data class Saved(val preset: SavedRoutingPreset) : PresetChoice {
        override val geo get() = preset.geo
        override val key get() = savedKey(preset.id)
        override fun routing(name: (Int) -> String) = preset.routing
    }

    /**
     * Whether [settings] (ByeDPI's rules aside) are this preset as it is, on the geo files it's
     * meant for - [installedGeo], null when none are installed.
     */
    fun matches(settings: RoutingSettings, installedGeo: GeoResourceSet?): Boolean {
        val own = routing { "" }
        if (settings.defaultAction != own.defaultAction) return false
        if (geo != null && !GeoRules.sameFiles(geo, installedGeo)) return false
        return presetShape(settings.rules.filter { it.action != RouteAction.DPI }) == presetShape(own.rules)
    }

    companion object {
        fun all(saved: List<SavedRoutingPreset>): List<PresetChoice> =
            BuiltInRoutingPreset.entries.map(::BuiltIn) + saved.map(::Saved)

        fun savedKey(id: String) = "saved:$id"

        /** The preset [settings] are: the one last picked when it still fits, else the first that does. */
        fun find(choices: List<PresetChoice>, settings: RoutingSettings, installedGeo: GeoResourceSet?): PresetChoice? {
            val fits = choices.filter { it.matches(settings, installedGeo) }
            return fits.find { it.key == settings.preset } ?: fits.firstOrNull()
        }
    }
}

@Composable
internal fun PresetChoice.label(): String = when (this) {
    is PresetChoice.BuiltIn -> stringResource(preset.labelRes)
    is PresetChoice.Saved -> preset.name.ifBlank { stringResource(R.string.routing_import_default_name) }
}

/** The name of the preset [routing] is, on the geo files installed ([installedGeo]) - or null. */
@Composable
fun routingPresetLabel(routing: RoutingSettings, saved: List<SavedRoutingPreset>, installedGeo: GeoResourceSet?): String? =
    PresetChoice.find(PresetChoice.all(saved), routing, installedGeo)?.label()

/**
 * What [rules] do, names aside: consecutive rules of one action that only list sites and
 * addresses as one - so a preset is recognized split or not (the list the old direct and block
 * fields became is one rule each), in any order of entries.
 */
private fun presetShape(rules: List<RoutingRule>): List<Any> {
    val out = mutableListOf<Any>()
    var group: Pair<RouteAction, MutableSet<String>>? = null
    for (r in rules) {
        val plain = r.enabled && r.ports.isBlank() && r.networks.isEmpty() && r.protocols.isEmpty()
        if (plain && group?.first == r.action) {
            group.second += r.entries
            continue
        }
        group?.let(out::add)
        group = null
        if (plain) group = r.action to r.entries.toMutableSet()
        else out.add(listOf(r.enabled, r.action, r.domains.toSet(), r.ips.toSet(), r.ports, r.networks, r.protocols))
    }
    group?.let(out::add)
    return out
}

/** The presets to choose from: built-in, then the user's - which can be exported or deleted. */
@Composable
internal fun PresetsDialog(
    choices: List<PresetChoice>,
    selected: PresetChoice?,
    customGeoSources: List<GeoResourceSet>,
    onSelect: (PresetChoice) -> Unit,
    onExport: (SavedRoutingPreset) -> Unit,
    onDelete: (SavedRoutingPreset) -> Unit,
    onDismiss: () -> Unit
) {
    SelectionDialog(
        title = stringResource(R.string.routing_presets_title),
        description = stringResource(R.string.routing_presets_desc),
        items = choices,
        isSelected = { it == selected },
        onSelect = onSelect,
        onDismiss = onDismiss
    ) { choice, _ ->
        Row(
            modifier = Modifier
                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp)
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(text = choice.label())
                val desc = when (choice) {
                    is PresetChoice.BuiltIn -> stringResource(choice.preset.descRes)
                    is PresetChoice.Saved -> routingSummary(choice.preset.routing)
                }
                val geo = choice.geo?.let {
                    // A saved custom source: by its files, as it's listed now.
                    val listed = GeoRules.sourceFor(it.geoipUrl, it.geositeUrl, it.name, customGeoSources).first
                    stringResource(R.string.routing_preset_geo, geoVariantLabel(listed))
                }
                SupportingText(
                    text = listOfNotNull(desc, geo).joinToString("\n"),
                    color = LocalContentColor.current.copy(alpha = 0.75f)
                )
            }
            if (choice is PresetChoice.Saved) {
                var showMenu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { showMenu = true }) {
                        Icon(
                            painterResource(R.drawable.more_vert_24px),
                            contentDescription = stringResource(R.string.profile_actions)
                        )
                    }
                    DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.routing_export_title)) },
                            onClick = { showMenu = false; onExport(choice.preset) },
                            leadingIcon = { Icon(painterResource(R.drawable.share_24px), null) }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.routing_preset_delete)) },
                            onClick = { showMenu = false; onDelete(choice.preset) },
                            leadingIcon = {
                                Icon(
                                    painterResource(R.drawable.delete_24px),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        )
                    }
                }
            }
        }
    }
}

/**
 * Asks before a preset takes over: when it replaces the user's own rules ([replacing]) and when
 * it changes the geo files - [geo] switched to at once ([geoCached]) or downloaded.
 */
@Composable
internal fun ApplyPresetDialog(
    name: String,
    replacing: Boolean,
    geo: GeoResourceSet?,
    geoCached: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.routing_preset_apply_title, name)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (replacing) Text(stringResource(R.string.routing_preset_replace_desc, name))
                if (geo != null) {
                    Text(
                        stringResource(
                            if (geoCached) R.string.routing_preset_geo_switch else R.string.routing_preset_geo_download,
                            geoVariantLabel(geo)
                        )
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                onConfirm()
            }) { Text(stringResource(R.string.routing_preset_apply)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

/** The name to save the current rules under; one with the same name is replaced. */
@Composable
internal fun SavePresetDialog(initialName: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val nameState = rememberTextFieldState(initialName)
    val name = nameState.text.toString().trim()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.routing_preset_save)) },
        text = {
            OutlinedTextField(
                state = nameState,
                label = { Text(stringResource(R.string.routing_preset_name)) },
                supportingText = { Text(stringResource(R.string.routing_preset_save_hint)) },
                lineLimits = TextFieldLineLimits.SingleLine,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                    onSave(name)
                },
                enabled = name.isNotEmpty()
            ) { Text(stringResource(R.string.btn_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

// A pasted link's rule set: [done] once it answered, [imported] null if not with one.
private data class FetchedRouting(val link: String, val done: Boolean, val imported: ImportedRouting?)

/**
 * Imports a rule set in any of the formats (see [RoutingFormats]): pasted, from a file, or a
 * link to one (INCY's), with what it brings listed before it's saved to the presets and applied.
 */
@Composable
internal fun RoutingImportDialog(
    installedGeoId: String?,
    customGeoSources: List<GeoResourceSet>,
    onImport: (ImportedRouting) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val textState = rememberTextFieldState()
    val text = textState.text.toString()
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val read = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        // A rule set is a few KB; anything far past that isn't one.
                        val out = java.io.ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        while (out.size() <= MAX_FILE_BYTES) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                        }
                        out.takeIf { it.size() <= MAX_FILE_BYTES }?.toByteArray()?.decodeToString()
                    }
                }.getOrNull()
            }
            if (!read.isNullOrBlank()) textState.setTextAndPlaceCursorAtEnd(read.trim())
        }
    }
    val link = remember(text) { RoutingFormats.linkOf(text) }
    val fetched by produceState<FetchedRouting?>(null, link) {
        if (link == null) return@produceState
        value = FetchedRouting(link, done = false, imported = null)
        val body = withContext(Dispatchers.IO) { ProviderLinkLoader.fetchRoutingProfile(link) }
        value = FetchedRouting(link, done = true, imported = body?.let(RoutingFormats::parse))
    }
    // The previous link's answer counts as still loading until this one's starts.
    val fetchedNow = fetched?.takeIf { it.link == link }
    val loading = link != null && fetchedNow?.done != true
    val imported = remember(text, fetchedNow) {
        if (link != null) fetchedNow?.imported else RoutingFormats.parse(text)
    }
    val invalid = text.isNotBlank() && !loading && imported == null
    // A profile's DNS replaces the app's own only when asked to: it's not part of the rules.
    var replaceDns by remember(imported) { mutableStateOf(false) }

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
                TextButton(onClick = {
                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                    openFile.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                }) {
                    Icon(painterResource(R.drawable.file_open_24px), null, Modifier.size(18.dp))
                    Text(stringResource(R.string.routing_import_file), Modifier.padding(start = 8.dp))
                }

                if (imported != null) {
                    ImportSummary(imported, installedGeoId, customGeoSources)
                    if (imported.dns != null || imported.fakeDns != null) {
                        ReplaceDnsRow(imported, replaceDns) { replaceDns = it }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    imported?.let { onImport(if (replaceDns) it else it.copy(dns = null, fakeDns = null)) }
                },
                enabled = imported != null
            ) {
                Text(stringResource(R.string.routing_import_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

private const val MAX_FILE_BYTES = 1 shl 20

@Composable
private fun ImportSummary(imported: ImportedRouting, installedGeoId: String?, customGeoSources: List<GeoResourceSet>) {
    // Remembered: a new custom source gets a fresh id each time it's made.
    val geo = remember(imported, customGeoSources) {
        val ip = imported.geoipUrl
        val site = imported.geositeUrl
        if (ip != null && site != null) GeoRules.sourceFor(ip, site, imported.name.orEmpty(), customGeoSources).first
        else null
    }
    fun count(action: RouteAction) = imported.routing.rules.filter { it.action == action }.sumOf { it.entries.size }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val lines = buildList {
            add(stringResource(R.string.routing_import_format, formatLabel(imported.format)))
            imported.name?.let { add(stringResource(R.string.routing_import_name, it)) }
            add(stringResource(R.string.routing_import_rules, imported.routing.rules.size))
            add(stringResource(R.string.routing_import_direct, count(RouteAction.DIRECT)))
            add(stringResource(R.string.routing_import_proxy, count(RouteAction.PROXY)))
            add(stringResource(R.string.routing_import_block, count(RouteAction.BLOCK)))
            if (imported.routing.defaultAction == RouteAction.DIRECT) add(stringResource(R.string.routing_import_default_direct))
            geo?.let {
                add(
                    stringResource(
                        if (it.id == installedGeoId) R.string.routing_import_geo_installed
                        else R.string.routing_import_geo_download,
                        geoVariantLabel(it)
                    )
                )
            }
        }
        lines.forEach { Text(text = it, style = MaterialTheme.typography.bodyMedium) }
        if (imported.unsupported.isNotEmpty()) {
            SupportingText(
                text = stringResource(R.string.routing_import_unsupported, imported.unsupported.joinToString(", ")),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// The profile's DNS, with a checkbox to put it in place of the app's own.
@Composable
private fun ReplaceDnsRow(imported: ImportedRouting, checked: Boolean, onChange: (Boolean) -> Unit) {
    val details = buildList {
        imported.dns?.let { add(stringResource(R.string.routing_import_dns, it)) }
        imported.fakeDns?.let {
            add(stringResource(if (it) R.string.routing_import_fakedns_on else R.string.routing_import_fakedns_off))
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = null, modifier = Modifier.padding(horizontal = 12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.routing_import_replace_dns), style = MaterialTheme.typography.bodyLarge)
            Text(
                details.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun formatLabel(format: RoutingFormat): String = when (format) {
    RoutingFormat.WIRETURN -> "WireTurn"
    RoutingFormat.HAPP -> "Happ / INCY"
    RoutingFormat.V2RAYNG -> "v2rayNG"
}

/**
 * Exports [routing] (named [name], meant for the [geo] files) in a format chosen here: copied,
 * shared or saved as a file - with what the format leaves out said first.
 */
@Composable
internal fun RoutingExportDialog(
    name: String,
    routing: RoutingSettings,
    geo: GeoResourceSet?,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var format by remember { mutableStateOf(RoutingFormat.WIRETURN) }
    val export = remember(format, name, routing, geo) { RoutingFormats.export(format, name, routing, geo) }
    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val content = export.fileText
        val resolver = context.contentResolver
        // Past the dialog's own scope: it closes right away.
        ProcessLifecycleOwner.get().lifecycleScope.launch(Dispatchers.IO) {
            try {
                resolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) }
            } catch (_: Exception) {
                // The place picked went away or can't be written: nothing saved, as if cancelled.
            }
        }
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.routing_export_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoutingFormat.entries.forEach { f ->
                        FilterChip(
                            selected = format == f,
                            onClick = {
                                HapticUtil.perform(context, HapticUtil.Pattern.SELECTION)
                                format = f
                            },
                            label = { Text(formatLabel(f)) }
                        )
                    }
                }
                Text(
                    text = stringResource(
                        when (format) {
                            RoutingFormat.WIRETURN -> R.string.routing_export_desc_wireturn
                            RoutingFormat.HAPP -> R.string.routing_export_desc_happ
                            RoutingFormat.V2RAYNG -> R.string.routing_export_desc_v2rayng
                        }
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                if (export.losses.isNotEmpty()) {
                    SupportingText(
                        text = export.losses.joinToString("\n") { lossText(it, context) },
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, export.text)
                        context.startActivity(Intent.createChooser(send, null))
                    }) {
                        Icon(painterResource(R.drawable.share_24px), null, Modifier.size(18.dp))
                        Text(stringResource(R.string.routing_export_share), Modifier.padding(start = 8.dp))
                    }
                    TextButton(onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        saveFile.launch(fileName(name, format))
                    }) {
                        Icon(painterResource(R.drawable.save_24px), null, Modifier.size(18.dp))
                        Text(stringResource(R.string.routing_export_file), Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                scope.launch {
                    clipboard.setClipEntry(ClipData.newPlainText("routing", export.text).toClipEntry())
                    onDismiss()
                }
            }) { Text(stringResource(R.string.routing_export_copy)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

private fun lossText(loss: RoutingExportLoss, context: android.content.Context): String = context.getString(
    when (loss) {
        RoutingExportLoss.DPI_RULES -> R.string.routing_export_loss_dpi
        RoutingExportLoss.CONDITIONS -> R.string.routing_export_loss_conditions
        RoutingExportLoss.ORDER -> R.string.routing_export_loss_order
        RoutingExportLoss.DISABLED -> R.string.routing_export_loss_disabled
        RoutingExportLoss.GEO -> R.string.routing_export_loss_geo
    }
)

private fun fileName(name: String, format: RoutingFormat): String {
    val base = name.trim().replace(Regex("""[\\/:*?"<>|\s]+"""), "-").trim('-').ifEmpty { "routing" }
    val suffix = when (format) {
        RoutingFormat.WIRETURN -> "wireturn"
        RoutingFormat.HAPP -> "happ"
        RoutingFormat.V2RAYNG -> "v2rayng"
    }
    return "$base-$suffix.json"
}
