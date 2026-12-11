@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package com.wireturn.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.wireturn.app.R
import com.wireturn.app.domain.GeoResourceSet
import com.wireturn.app.ui.AppTopAppBar
import com.wireturn.app.ui.ExpandableSection
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.IconTextButton
import com.wireturn.app.ui.ItemPosition
import com.wireturn.app.ui.LabelGroup
import com.wireturn.app.ui.SectionHeader
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.StandardLeadingIcon
import com.wireturn.app.ui.SupportingText
import com.wireturn.app.ui.ValidatorUtils
import com.wireturn.app.ui.noFlingExpandConnection
import com.wireturn.app.viewmodel.GeoAssetsState
import java.text.DateFormat
import java.util.Date

/** What [geoVariant]'s set is called and its state: being downloaded, failed, when it was updated. */
@Composable
private fun geoStatus(
    geoVariant: String,
    state: GeoAssetsState,
    progress: Int,
    installed: Boolean,
    installedAt: Long,
    customSources: List<GeoResourceSet>
): Pair<String, String> {
    // While a download of the user's set is in flight, its target rather than the (possibly
    // stale, or just-deleted) installed one - otherwise the label lies about what's happening.
    val downloading = (state as? GeoAssetsState.Downloading)?.takeIf { it.asUsersSet }
    val shown = downloading?.variant ?: GeoResourceSet.find(geoVariant, customSources)
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val status = when {
        downloading != null -> stringResource(R.string.geo_resources_downloading_percent, progress)
        state is GeoAssetsState.Downloading -> stringResource(R.string.geo_resources_downloading)
        state is GeoAssetsState.Error -> stringResource(R.string.geo_resources_download_failed, state.message)
        installed -> stringResource(R.string.geo_resources_updated_at, dateFormat.format(Date(installedAt)))
        else -> stringResource(R.string.geo_resources_not_downloaded)
    }
    return (if (installed || downloading != null) geoVariantLabel(shown) else stringResource(R.string.geo_resources_not_downloaded)) to status
}

/**
 * The geo files item: which set is installed and when, or what's missing - [neededNote] when
 * the rules in effect name categories and the files aren't there, [missingGeo] the categories
 * the last run went without. Opens the geo screen; offers the full v2fly set when categories are missing.
 */
@Composable
internal fun GeoResourcesSection(
    geoVariant: String,
    state: GeoAssetsState,
    progress: Int,
    installed: Boolean,
    installedAt: Long,
    customSources: List<GeoResourceSet>,
    neededNote: String?,
    missingGeo: com.wireturn.app.XrayServiceState.MissingGeo?,
    onDownload: (GeoResourceSet) -> Unit,
    onOpen: () -> Unit
) {
    val context = LocalContext.current
    val (label, status) = geoStatus(geoVariant, state, progress, installed, installedAt, customSources)
    // Categories the last run went without, while those geo files are still installed - the
    // full v2fly set (Loyalsoldier's) offered unless it's the one installed.
    val missingNow = missingGeo?.takeIf { installed && it.geoVariant == geoVariant }?.entries.orEmpty()
    val offerFullGeo = missingNow.isNotEmpty() && geoVariant != GeoResourceSet.LOYALSOLDIER.id &&
            state !is GeoAssetsState.Downloading
    val geoNeeded = neededNote != null && !installed && state !is GeoAssetsState.Downloading

    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        SectionItem(
            chevron = true,
            position = if (offerFullGeo) ItemPosition.Top else ItemPosition.Single,
            onClick = {
                HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                onOpen()
            }
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                StandardLeadingIcon {
                    if (state is GeoAssetsState.Downloading) {
                        LoadingIndicator(modifier = Modifier.size(24.dp))
                    } else {
                        Icon(
                            painter = painterResource(R.drawable.globe_book_24px),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                LabelGroup(
                    label = stringResource(R.string.xray_settings_group_geo),
                    supportingText = when {
                        geoNeeded -> neededNote
                        missingNow.isNotEmpty() -> stringResource(
                            R.string.geo_missing_categories,
                            missingNow.take(5).joinToString(", ") + if (missingNow.size > 5) ", …" else ""
                        )

                        installed || state is GeoAssetsState.Downloading -> "$label · $status"
                        else -> status
                    },
                    supportingColor = if (geoNeeded || missingNow.isNotEmpty() || state is GeoAssetsState.Error) {
                        MaterialTheme.colorScheme.error
                    } else MaterialTheme.colorScheme.onSurfaceVariant,
                    // The percentage changes faster than the slide finishes.
                    animateSupporting = false,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        ExpandableSection(visible = offerFullGeo) {
            SectionItem(
                position = ItemPosition.Bottom,
                onClick = {
                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                    onDownload(GeoResourceSet.LOYALSOLDIER)
                }
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StandardLeadingIcon {
                        Icon(
                            painter = painterResource(R.drawable.sync_24px),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    LabelGroup(
                        label = stringResource(R.string.geo_install_full),
                        supportingText = stringResource(R.string.geo_install_full_desc),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/**
 * The geo files: what's installed (with cancel and delete), the sets to pick from, and Download -
 * or Update for the installed one - always in sight at the bottom. A download goes on after
 * leaving the screen (see MainViewModel.downloadGeoAssets).
 */
@Composable
fun GeoResourcesScreen(
    geoVariant: String,
    state: GeoAssetsState,
    progress: Int,
    installed: Boolean,
    installedAt: Long,
    customSources: List<GeoResourceSet>,
    // Sets already downloaded (the user's, a subscription's, recent ones): switched to at once.
    cachedIds: Set<String>,
    onDownload: (GeoResourceSet) -> Unit,
    onCancelDownload: () -> Unit,
    onDelete: () -> Unit,
    onSaveSource: (GeoResourceSet) -> Unit,
    onDeleteSource: (String) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val isDownloading = state is GeoAssetsState.Downloading
    val installedVariant = GeoResourceSet.find(geoVariant, customSources).takeIf { installed }
    // Ids, not objects: an edited custom source is a new object with the same id.
    var pendingId by rememberSaveable {
        mutableStateOf(((state as? GeoAssetsState.Downloading)?.variant ?: installedVariant)?.id)
    }
    val items = GeoResourceSet.BUILT_IN + customSources
    val pending = items.find { it.id == pendingId }
    val (label, status) = geoStatus(geoVariant, state, progress, installed, installedAt, customSources)

    val showSourceEditor = remember { mutableStateOf(false) }
    // Null while adding a new source.
    val editedSource = remember { mutableStateOf<GeoResourceSet?>(null) }
    val showDeleteConfirm = remember { mutableStateOf(false) }

    val topAppBarState = rememberTopAppBarState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        state = topAppBarState,
        flingAnimationSpec = null
    )

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.noFlingExpandConnection()),
        topBar = {
            AppTopAppBar(
                title = stringResource(R.string.xray_settings_group_geo),
                scrollBehavior = scrollBehavior,
                onBack = onBack
            )
        },
        floatingActionButton = {
            AnimatedVisibility(
                visible = pending != null && !isDownloading,
                enter = scaleIn(initialScale = 0.8f) + fadeIn(),
                exit = scaleOut(targetScale = 0.8f) + fadeOut()
            ) {
                val update = pending != null && pending.id == installedVariant?.id
                val switch = !update && pending != null && pending.id in cachedIds
                SmallExtendedFloatingActionButton(
                    modifier = Modifier.navigationBarsPadding(),
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        pending?.let(onDownload)
                    },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    icon = {
                        Icon(
                            painterResource(
                                when {
                                    update -> R.drawable.sync_24px
                                    switch -> R.drawable.check_24px
                                    else -> R.drawable.arrow_downward_24px
                                }
                            ),
                            null
                        )
                    },
                    text = {
                        Text(
                            stringResource(
                                when {
                                    update -> R.string.geo_resources_update
                                    switch -> R.string.geo_resources_switch
                                    else -> R.string.geo_resources_download
                                }
                            )
                        )
                    }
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(top = 18.dp)
                .navigationBarsPadding()
                .padding(bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
        ) {
            // What's installed now.
            SectionItem(position = ItemPosition.Single) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StandardLeadingIcon {
                        Icon(
                            painter = painterResource(R.drawable.globe_book_24px),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    LabelGroup(
                        label = label,
                        supportingText = status,
                        supportingColor = if (state is GeoAssetsState.Error) MaterialTheme.colorScheme.error
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        // The percentage changes faster than the slide finishes.
                        animateSupporting = false,
                        modifier = Modifier.weight(1f)
                    )
                    when {
                        isDownloading -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            CircularWavyProgressIndicator(
                                progress = { progress / 100f },
                                modifier = Modifier.fillMaxSize()
                            )
                            IconButton(
                                onClick = {
                                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                                    onCancelDownload()
                                },
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.stop_24px),
                                    contentDescription = stringResource(R.string.cancel),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        installed -> IconButton(onClick = {
                            HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                            showDeleteConfirm.value = true
                        }) {
                            Icon(
                                painter = painterResource(R.drawable.delete_24px),
                                contentDescription = stringResource(R.string.geo_resources_delete),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(11.dp))
            Column(Modifier.padding(horizontal = 8.dp)) {
                SectionHeader(title = stringResource(R.string.geo_resources_sets))
                SupportingText(
                    text = stringResource(R.string.geo_resources_dialog_desc),
                    modifier = Modifier.padding(bottom = 12.dp)
                )
            }

            items.forEachIndexed { i, variant ->
                val selected = variant.id == pendingId
                SectionItem(
                    position = if (i == 0) ItemPosition.Top else ItemPosition.Middle,
                    enabled = !isDownloading,
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.SELECTION)
                        pendingId = variant.id
                    }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.clearAndSetSemantics {}) {
                            RadioButton(selected = selected, onClick = null)
                        }
                        Spacer(Modifier.width(16.dp))
                        LabelGroup(
                            label = geoVariantLabel(variant),
                            supportingText = when (variant.id) {
                                installedVariant?.id -> stringResource(R.string.geo_resources_active) + " · "
                                in cachedIds -> stringResource(R.string.geo_resources_cached) + " · "
                                else -> ""
                            } + geoVariantDescription(variant),
                            modifier = Modifier.weight(1f)
                        )
                        if (variant.isCustom) {
                            var showMenu by remember { mutableStateOf(false) }
                            Box {
                                IconButton(onClick = { showMenu = true }, enabled = !isDownloading) {
                                    Icon(
                                        painter = painterResource(R.drawable.more_vert_24px),
                                        contentDescription = stringResource(R.string.profile_actions)
                                    )
                                }
                                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.geo_source_edit)) },
                                        onClick = {
                                            showMenu = false
                                            editedSource.value = variant
                                            showSourceEditor.value = true
                                        },
                                        leadingIcon = { Icon(painterResource(R.drawable.edit_24px), null) }
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.geo_source_delete)) },
                                        onClick = {
                                            showMenu = false
                                            if (pendingId == variant.id) pendingId = installedVariant?.id
                                            onDeleteSource(variant.id)
                                        },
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
            SectionItem(position = ItemPosition.Bottom) {
                IconTextButton(
                    text = stringResource(R.string.geo_source_add),
                    icon = R.drawable.add_24px,
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        editedSource.value = null
                        showSourceEditor.value = true
                    },
                    enabled = !isDownloading
                )
            }
        }
    }

    if (showSourceEditor.value) {
        GeoSourceEditDialog(
            source = editedSource.value,
            onSave = {
                onSaveSource(it)
                // A new source is picked right away: the next tap downloads it.
                if (editedSource.value == null) pendingId = it.id
                showSourceEditor.value = false
            },
            onDismiss = { showSourceEditor.value = false }
        )
    }

    if (showDeleteConfirm.value) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm.value = false },
            title = { Text(stringResource(R.string.geo_resources_delete_confirm_title)) },
            text = { Text(stringResource(R.string.geo_resources_delete_confirm_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        onDelete()
                        showDeleteConfirm.value = false
                    },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) { Text(stringResource(R.string.geo_resources_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm.value = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

/** Null: a custom source removed from the list after its files were installed. */
@Composable
internal fun geoVariantLabel(variant: GeoResourceSet?): String = when {
    variant == null -> stringResource(R.string.geo_source_removed)
    variant.isCustom -> variant.displayName
    else -> stringResource(
        when (variant.id) {
            GeoResourceSet.LOYALSOLDIER.id -> R.string.geo_variant_loyalsoldier
            GeoResourceSet.ROSCOMVPN.id -> R.string.geo_variant_roscomvpn
            GeoResourceSet.V2FLY.id -> R.string.geo_variant_v2fly
            else -> R.string.geo_variant_runetfreedom
        }
    )
}

@Composable
private fun geoVariantDescription(variant: GeoResourceSet): String =
    if (variant.isCustom) stringResource(R.string.geo_source_custom_desc)
    else stringResource(
        when (variant.id) {
            GeoResourceSet.LOYALSOLDIER.id -> R.string.geo_variant_loyalsoldier_desc
            GeoResourceSet.ROSCOMVPN.id -> R.string.geo_variant_roscomvpn_desc
            GeoResourceSet.V2FLY.id -> R.string.geo_variant_v2fly_desc
            else -> R.string.geo_variant_runetfreedom_desc
        }
    )

@Composable
private fun GeoSourceEditDialog(
    source: GeoResourceSet?,
    onSave: (GeoResourceSet) -> Unit,
    onDismiss: () -> Unit
) {
    val nameState = rememberTextFieldState(source?.name ?: "")
    val geoipState = rememberTextFieldState(source?.geoipUrl ?: "")
    val geositeState = rememberTextFieldState(source?.geositeUrl ?: "")
    val name = nameState.text.toString()
    val geoipUrl = geoipState.text.toString()
    val geositeUrl = geositeState.text.toString()
    val geoipValid = ValidatorUtils.isValidUrl(geoipUrl.trim())
    val geositeValid = ValidatorUtils.isValidUrl(geositeUrl.trim())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (source == null) R.string.geo_source_add else R.string.geo_source_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    state = nameState,
                    label = { Text(stringResource(R.string.geo_source_name_label)) },
                    supportingText = { Text(stringResource(R.string.geo_source_name_desc)) },
                    modifier = Modifier.fillMaxWidth(),
                    lineLimits = TextFieldLineLimits.SingleLine
                )
                OutlinedTextField(
                    state = geoipState,
                    label = { Text(stringResource(R.string.geo_source_geoip_label)) },
                    supportingText = { Text(stringResource(R.string.geo_source_url_desc)) },
                    isError = geoipUrl.isNotBlank() && !geoipValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                    lineLimits = TextFieldLineLimits.SingleLine
                )
                OutlinedTextField(
                    state = geositeState,
                    label = { Text(stringResource(R.string.geo_source_geosite_label)) },
                    supportingText = { Text(stringResource(R.string.geo_source_url_desc)) },
                    isError = geositeUrl.isNotBlank() && !geositeValid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                    lineLimits = TextFieldLineLimits.SingleLine
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        source?.copy(
                            name = name.trim(),
                            geoipUrl = geoipUrl.trim(),
                            geositeUrl = geositeUrl.trim()
                        )
                            ?: GeoResourceSet.custom(name, geoipUrl, geositeUrl)
                    )
                },
                enabled = geoipValid && geositeValid
            ) {
                Text(stringResource(R.string.btn_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}
