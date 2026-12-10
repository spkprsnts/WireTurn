@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class
)

package com.wireturn.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.wireturn.app.R
import com.wireturn.app.domain.GeoResourceSet
import com.wireturn.app.ui.ExpandableSection
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.IconTextButton
import com.wireturn.app.ui.ItemPosition
import com.wireturn.app.ui.LabelGroup
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.SelectionDialog
import com.wireturn.app.ui.StandardLeadingIcon
import com.wireturn.app.ui.SupportingText
import com.wireturn.app.ui.ValidatorUtils
import com.wireturn.app.viewmodel.GeoAssetsState
import java.text.DateFormat
import java.util.Date

/**
 * The geo files item: which set is installed and when, or what's missing - [neededNote] when
 * the rules in effect name categories and the files aren't there, [missing] the categories the
 * last run went without. Opens the sets dialog; offers the full v2fly set when categories are missing.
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
    onCancelDownload: () -> Unit,
    onDelete: () -> Unit,
    onSaveSource: (GeoResourceSet) -> Unit,
    onDeleteSource: (String) -> Unit
) {
    val context = LocalContext.current
    val showGeoDialog = remember { mutableStateOf(false) }
    val showSourceEditor = remember { mutableStateOf(false) }
    // Null while adding a new source.
    val editedSource = remember { mutableStateOf<GeoResourceSet?>(null) }
    val showDeleteConfirm = remember { mutableStateOf(false) }

    // Null: a custom source that was removed from the list after its files were downloaded.
    val installedVariant = GeoResourceSet.find(geoVariant, customSources)
    // While a download is in flight, reflect its target rather than the (possibly stale, or
    // just-deleted) previously installed variant - otherwise the label lies about what's
    // actually happening (e.g. still saying "v2fly" while RunetFreedom is being fetched).
    val displayedVariant =
        (state as? GeoAssetsState.Downloading)?.takeIf { it.asUsersSet }?.variant ?: installedVariant
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val statusText = when {
        state is GeoAssetsState.Downloading -> stringResource(R.string.geo_resources_downloading)
        installed -> stringResource(R.string.geo_resources_updated_at, dateFormat.format(Date(installedAt)))
        else -> stringResource(R.string.geo_resources_not_downloaded)
    }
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
                showGeoDialog.value = true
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

                        else -> "${geoVariantLabel(displayedVariant)} · $statusText"
                    },
                    supportingColor = if (geoNeeded || missingNow.isNotEmpty()) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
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

    if (showGeoDialog.value) {
        GeoResourcesDialog(
            selected = installedVariant,
            state = state,
            progress = progress,
            installed = installed,
            installedAt = installedAt,
            onDownload = onDownload,
            onCancelDownload = onCancelDownload,
            onRequestDelete = { showDeleteConfirm.value = true },
            onDismiss = { showGeoDialog.value = false },
            customSources = customSources,
            onAddSource = { editedSource.value = null; showSourceEditor.value = true },
            onEditSource = { editedSource.value = it; showSourceEditor.value = true },
            onDeleteSource = onDeleteSource
        )
    }

    if (showSourceEditor.value) {
        GeoSourceEditDialog(
            source = editedSource.value,
            onSave = {
                onSaveSource(it)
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

@Composable
private fun GeoResourcesDialog(
    selected: GeoResourceSet?,
    state: GeoAssetsState,
    progress: Int,
    installed: Boolean,
    installedAt: Long,
    onDownload: (GeoResourceSet) -> Unit,
    onCancelDownload: () -> Unit,
    onRequestDelete: () -> Unit,
    onDismiss: () -> Unit,
    customSources: List<GeoResourceSet>,
    onAddSource: () -> Unit,
    onEditSource: (GeoResourceSet) -> Unit,
    onDeleteSource: (String) -> Unit
) {
    val context = LocalContext.current
    // Ids, not objects: an edited custom source is a new object with the same id.
    var pendingId by remember {
        mutableStateOf(
            ((state as? GeoAssetsState.Downloading)?.variant ?: selected)?.id
        )
    }
    val items = GeoResourceSet.BUILT_IN + customSources
    val pending = items.find { it.id == pendingId }
    val isDownloading = state is GeoAssetsState.Downloading
    val dateFormat =
        remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    SelectionDialog(
        title = stringResource(R.string.xray_settings_group_geo),
        description = stringResource(R.string.geo_resources_dialog_desc),
        items = items,
        isSelected = { it.id == pendingId },
        onSelect = { if (!isDownloading) pendingId = it.id },
        onDismiss = onDismiss,
        dismissOnSelect = false,
        footer = {
            // Start-aligned with the options' icons above it.
            IconTextButton(
                text = stringResource(R.string.geo_source_add),
                icon = R.drawable.add_24px,
                onClick = {
                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                    onAddSource()
                },
                enabled = !isDownloading,
                modifier = Modifier.padding(start = 4.dp)
            )

            Column(modifier = Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp)) {
                val statusText = when {
                    isDownloading -> stringResource(R.string.geo_resources_downloading)
                    state is GeoAssetsState.Error -> stringResource(
                        R.string.geo_resources_download_failed,
                        state.message
                    )

                    installed && pendingId != null && pendingId == selected?.id -> stringResource(
                        R.string.geo_resources_updated_at,
                        dateFormat.format(Date(installedAt))
                    )

                    else -> stringResource(R.string.geo_resources_not_downloaded)
                }
                SupportingText(
                    text = statusText,
                    color = if (state is GeoAssetsState.Error) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isDownloading) {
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
                        } else {
                            FilledTonalIconButton(
                                onClick = {
                                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                                    pending?.let(onDownload)
                                },
                                enabled = pending != null,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.arrow_downward_24px),
                                    contentDescription = stringResource(R.string.geo_resources_download)
                                )
                            }
                        }
                    }

                    if (installed && !isDownloading) {
                        IconButton(
                            onClick = {
                                HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                                onRequestDelete()
                            },
                            modifier = Modifier.align(Alignment.CenterEnd)
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.delete_24px),
                                contentDescription = stringResource(R.string.geo_resources_delete),
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }
        }
    ) { variant, _ ->
        Row(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = geoVariantLabel(variant))
                SupportingText(
                    text = geoVariantDescription(variant),
                    color = LocalContentColor.current.copy(alpha = 0.75f)
                )
            }
            if (variant.isCustom) {
                var showMenu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick = { showMenu = true }, enabled = !isDownloading) {
                        Icon(
                            painter = painterResource(R.drawable.more_vert_24px),
                            contentDescription = stringResource(R.string.profile_actions)
                        )
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.geo_source_edit)) },
                            onClick = { showMenu = false; onEditSource(variant) },
                            leadingIcon = { Icon(painterResource(R.drawable.edit_24px), null) }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.geo_source_delete)) },
                            onClick = {
                                showMenu = false
                                if (pendingId == variant.id) pendingId = selected?.id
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
