@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
)

package com.wireturn.app.ui.screens.kernel

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wireturn.app.R
import com.wireturn.app.data.kernel.OpenFluxConfig
import com.wireturn.app.ui.AppDropdownMenu
import com.wireturn.app.ui.AppTopAppBar
import com.wireturn.app.ui.ExpandableSection
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.ItemPosition
import com.wireturn.app.ui.LabelGroupDefaults
import com.wireturn.app.ui.LargeLeadingIcon
import com.wireturn.app.ui.QrCodeDialog
import com.wireturn.app.ui.RowLabel
import com.wireturn.app.ui.ScreenSubtitle
import com.wireturn.app.ui.SectionGroup
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.SelectionDialog
import com.wireturn.app.ui.ShareDropdownMenu
import com.wireturn.app.ui.StandardLeadingIcon
import com.wireturn.app.ui.SupportingText
import com.wireturn.app.ui.SwitchRow
import com.wireturn.app.ui.TextFieldRow
import com.wireturn.app.ui.noFlingExpandConnection
import com.wireturn.app.ui.redact
import com.wireturn.app.ui.screens.QrScannerDialog
import com.wireturn.app.ui.showExclusiveToast
import kotlinx.coroutines.launch

@Composable
fun OpenFluxConfigScreen(
    isEditMode: Boolean = false,
    initialConfig: OpenFluxConfig = OpenFluxConfig(),
    profileName: String? = null,
    privacyMode: Boolean = false,
    onBack: () -> Unit,
    onSave: (OpenFluxConfig) -> Unit
) {
    val isPrivacyActive = privacyMode && isEditMode

    var config by remember(initialConfig) { mutableStateOf(initialConfig) }

    val isModified = config != initialConfig

    val showExitDialog = remember { mutableStateOf(false) }
    val showQrDialog = remember { mutableStateOf(false) }
    val showQrScanner = remember { mutableStateOf(false) }
    val showMenu = remember { mutableStateOf(false) }
    val showPlatformDialog = remember { mutableStateOf(false) }

    val handleBack = {
        if (isEditMode && isModified) {
            showExitDialog.value = true
        } else {
            onBack()
        }
    }

    BackHandler(enabled = isEditMode && isModified, onBack = handleBack)

    val scrollState = rememberScrollState()
    val context = LocalContext.current
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()

    val topAppBarState = rememberTopAppBarState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        state = topAppBarState,
        flingAnimationSpec = null
    )

    val importSuccessMessage = stringResource(R.string.import_success)
    val importErrorMessage = stringResource(R.string.import_error)

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
        onResult = { uri ->
            uri?.let {
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        val text = input.bufferedReader().use { r -> r.readText() }.trim()
                        val parsed = OpenFluxConfig.parse(text, config)
                        if (parsed != null) {
                            config = parsed
                            context.showExclusiveToast(importSuccessMessage)
                        } else {
                            context.showExclusiveToast(importErrorMessage)
                        }
                    }
                } catch (_: Exception) {
                    context.showExclusiveToast(importErrorMessage)
                }
            }
        }
    )

    if (showExitDialog.value) {
        AlertDialog(
            onDismissRequest = { showExitDialog.value = false },
            title = { Text(stringResource(R.string.unsaved_changes_title)) },
            text = { Text(stringResource(R.string.unsaved_changes_desc)) },
            confirmButton = {
                TextButton(onClick = {
                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                    showExitDialog.value = false
                    onSave(config)
                }) {
                    Text(stringResource(R.string.btn_save))
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showExitDialog.value = false
                    onBack()
                }) {
                    Text(stringResource(R.string.btn_discard))
                }
            }
        )
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.noFlingExpandConnection()),
        topBar = {
            AppTopAppBar(
                title = stringResource(R.string.kernel_openflux),
                onBack = handleBack,
                scrollBehavior = scrollBehavior,
                actions = {
                    IconButton(onClick = { showQrScanner.value = true }) {
                        Icon(
                            painter = painterResource(R.drawable.qr_code_24px),
                            contentDescription = stringResource(R.string.qr_import)
                        )
                    }

                    var showImportMenu by remember { mutableStateOf(false) }
                    IconButton(onClick = { showImportMenu = true }) {
                        Icon(
                            painter = painterResource(R.drawable.note_add_24px),
                            contentDescription = stringResource(R.string.profile_import_group)
                        )
                        AppDropdownMenu(
                            expanded = showImportMenu,
                            onDismissRequest = { showImportMenu = false },
                            title = stringResource(R.string.profile_import_group)
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.import_clipboard)) },
                                leadingIcon = {
                                    Icon(
                                        painterResource(R.drawable.content_paste_24px),
                                        null
                                    )
                                },
                                onClick = {
                                    showImportMenu = false
                                    scope.launch {
                                        val clipEntry = clipboard.getClipEntry()
                                        val text =
                                            clipEntry?.clipData?.getItemAt(0)?.text?.toString()
                                                ?: ""
                                        val parsed = OpenFluxConfig.parse(text, config)
                                        if (parsed != null) {
                                            config = parsed
                                            context.showExclusiveToast(importSuccessMessage)
                                        } else if (text.isNotBlank()) {
                                            context.showExclusiveToast(importErrorMessage)
                                        }
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.import_file)) },
                                leadingIcon = {
                                    Icon(
                                        painterResource(R.drawable.file_open_24px),
                                        null
                                    )
                                },
                                onClick = {
                                    showImportMenu = false
                                    filePickerLauncher.launch("*/*")
                                }
                            )
                        }
                    }

                    if (isEditMode) {
                        Box {
                            IconButton(onClick = { showMenu.value = true }) {
                                Icon(
                                    painter = painterResource(R.drawable.share_24px),
                                    contentDescription = stringResource(R.string.share)
                                )
                            }

                            ShareDropdownMenu(
                                expanded = showMenu.value,
                                onDismissRequest = { showMenu.value = false },
                                textToShare = config.toUri(profileName),
                                onShowQr = { showQrDialog.value = true }
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            AnimatedVisibility(
                visible = !isEditMode || isModified,
                enter = scaleIn(
                    initialScale = 0.8f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ) + fadeIn(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec()),
                exit = scaleOut(
                    targetScale = 0.8f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                ) + fadeOut(animationSpec = MaterialTheme.motionScheme.fastEffectsSpec())
            ) {
                SmallExtendedFloatingActionButton(
                    modifier = Modifier.navigationBarsPadding(),
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        onSave(config)
                    },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    icon = {
                        Icon(
                            painter = painterResource(
                                if (isEditMode) R.drawable.save_24px
                                else R.drawable.arrow_forward_ios_24px
                            ),
                            contentDescription = null
                        )
                    },
                    text = {
                        Text(
                            text = stringResource(if (isEditMode) R.string.btn_save else R.string.btn_next)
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
                .imePadding()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp)
                .padding(top = 18.dp)
                .navigationBarsPadding()
                .padding(bottom = 80.dp),
            verticalArrangement = Arrangement.spacedBy(19.dp)
        ) {
            if (isEditMode && profileName != null) {
                ScreenSubtitle(profileName)
            }

            // Connection Details - platform picker, same clickable-row-opens-a-dialog shape as
            // olcRTC's own carrier picker (OlcRtcConfigScreen): "yandex"/"oneme" are two different
            // host platforms being tunneled through (Yandex.Docs, MAX), same idea as olcRTC's
            // wbstream/telemost/jitsi carriers - it just happens to ride OpenFlux's own `-transport`
            // CLI flag under the hood, so the field name below stays `transport` to match.
            SectionGroup(title = stringResource(R.string.connection_details)) {
                SectionItem(
                    chevron = true,
                    position = ItemPosition.Single,
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        showPlatformDialog.value = true
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LargeLeadingIcon {
                            Icon(
                                painter = painterResource(getOpenFluxPlatformIcon(config.transport)),
                                contentDescription = null,
                                modifier = Modifier.size(32.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            RowLabel(
                                text = stringResource(R.string.openflux_platform_label),
                                isModified = isEditMode && config.transport != initialConfig.transport
                            )
                            Spacer(Modifier.height(LabelGroupDefaults.SupportingGap))
                            SupportingText(config.platformDisplayName)
                        }
                    }
                }
            }

            // Per-platform fields - only one of these is ever relevant at a time, same
            // MutableTransitionState/AnimatedVisibility pattern olcRTC uses for its own
            // vp8channel/seichannel/videochannel sections.
            val yandexVisible =
                remember { MutableTransitionState(initialConfig.transport != "oneme") }
            yandexVisible.targetState = config.transport != "oneme"

            val onemeVisible =
                remember { MutableTransitionState(initialConfig.transport == "oneme") }
            onemeVisible.targetState = config.transport == "oneme"

            Column {
                AnimatedVisibility(
                    visibleState = yandexVisible,
                    enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) + expandVertically(
                        MaterialTheme.motionScheme.defaultSpatialSpec()
                    ),
                    exit = fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()) + shrinkVertically(
                        MaterialTheme.motionScheme.defaultSpatialSpec()
                    )
                ) {
                    SectionGroup(
                        title = stringResource(
                            when (config.transport) {
                                "vyandex" -> R.string.openflux_vyandex_settings_title
                                "cupsonline" -> R.string.openflux_cupsonline_settings_title
                                "avito" -> R.string.openflux_avito_settings_title
                                "mailru" -> R.string.openflux_mailru_settings_title
                                "boards" -> R.string.openflux_boards_settings_title
                                "telemost" -> R.string.openflux_telemost_settings_title
                                "mtslink" -> R.string.openflux_mtslink_settings_title
                                "bitrix" -> R.string.openflux_bitrix_settings_title
                                else -> R.string.openflux_yandex_settings_title
                            }
                        )
                    ) {
                        val streamCapable = config.transport in OpenFluxConfig.STREAM_TRANSPORTS
                        SectionItem(position = if (streamCapable) ItemPosition.Top else ItemPosition.Single) {
                            TextFieldRow(
                                label = stringResource(
                                    when {
                                        config.transport == "telemost" -> R.string.openflux_telemost_url_label
                                        config.isScript -> R.string.openflux_board_url_label
                                        config.transport == "avito" -> R.string.openflux_cups_url_label
                                        config.transport != "cupsonline" -> R.string.openflux_url_label
                                        config.isStream -> R.string.openflux_cups_room_label
                                        else -> R.string.openflux_cups_url_label
                                    }
                                ),
                                value = config.url.redact(isPrivacyActive),
                                onValueChange = {
                                    if (!isPrivacyActive) config = config.copy(url = it)
                                },
                                readOnly = isPrivacyActive,
                                // A script profile is also invalid without its key - shown on the key's field.
                                isError = config.transport != "oneme" && !config.isValid() && !config.lacksScriptKey,
                                isModified = isEditMode && config.url != initialConfig.url,
                                privacyMode = isPrivacyActive,
                                singleLine = false,
                                minLines = 1,
                                maxLines = 5,
                                supportingText = stringResource(
                                    when (config.transport) {
                                        "cupsonline" -> if (config.isStream) R.string.openflux_cups_room_desc else R.string.openflux_cups_url_desc
                                        "avito" -> R.string.openflux_avito_url_desc
                                        // The stream mode's carrier is one document, never a group of them.
                                        "mailru" -> if (config.isStream) R.string.openflux_mailru_stream_url_desc else R.string.openflux_mailru_url_desc
                                        "boards" -> R.string.openflux_boards_url_desc
                                        "telemost" -> R.string.openflux_telemost_url_desc
                                        "mtslink" -> R.string.openflux_mtslink_url_desc
                                        "bitrix" -> R.string.openflux_bitrix_url_desc
                                        else -> R.string.openflux_url_desc
                                    }
                                ),
                                // Several links add up into one channel - not room lists, single
                                // boards, or the stream mode's one document.
                                helpText = if (config.isStream || config.transport in
                                    listOf("cupsonline", "avito", "mtslink", "bitrix")
                                ) null else stringResource(R.string.openflux_url_help)
                            )
                        }
                        // The mode without a server - only the carriers a PHP exit has.
                        ExpandableSection(visible = streamCapable) {
                            SectionItem(position = ItemPosition.Bottom) {
                                SwitchRow(
                                    label = stringResource(R.string.openflux_stream_mode_label),
                                    checked = config.streamMode,
                                    onCheckedChange = { config = config.copy(streamMode = it) },
                                    supportingText = stringResource(R.string.openflux_stream_mode_desc),
                                    helpText = stringResource(R.string.openflux_stream_mode_help),
                                    isModified = isEditMode && config.streamMode != initialConfig.streamMode
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visibleState = onemeVisible,
                    enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) + expandVertically(
                        MaterialTheme.motionScheme.defaultSpatialSpec()
                    ),
                    exit = fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()) + shrinkVertically(
                        MaterialTheme.motionScheme.defaultSpatialSpec()
                    )
                ) {
                    SectionGroup(title = stringResource(R.string.openflux_oneme_settings_title)) {
                        SectionItem(position = ItemPosition.Top) {
                            TextFieldRow(
                                label = stringResource(R.string.openflux_max_token_label),
                                value = config.maxToken.redact(isPrivacyActive),
                                onValueChange = {
                                    if (!isPrivacyActive) config = config.copy(maxToken = it)
                                },
                                readOnly = isPrivacyActive,
                                isError = config.transport == "oneme" && config.maxToken.isBlank(),
                                isModified = isEditMode && config.maxToken != initialConfig.maxToken,
                                privacyMode = isPrivacyActive,
                                singleLine = false,
                                minLines = 1,
                                maxLines = 5,
                                supportingText = stringResource(R.string.openflux_max_token_desc),
                                isSecret = true
                            )
                        }
                        SectionItem(position = ItemPosition.Bottom) {
                            TextFieldRow(
                                label = stringResource(R.string.openflux_max_uid_label),
                                value = config.maxUid,
                                onValueChange = { config = config.copy(maxUid = it) },
                                isError = config.transport == "oneme" && config.maxUid.isBlank(),
                                isModified = isEditMode && config.maxUid != initialConfig.maxUid,
                                supportingText = stringResource(R.string.openflux_max_uid_desc)
                            )
                        }
                    }
                }

                // The stream mode's carrier reads no cookie store (OpenFluxKernel.buildCommand).
                ExpandableSection(visible = config.transport == "mailru" && !config.isStream) {
                    MailruSignInSection(modifier = Modifier.padding(top = 19.dp))
                }
            }

            // Codec and encryption are the classic tunnel's - the stream mode has neither.
            ExpandableSection(visible = !config.isStream) {
                Column(verticalArrangement = Arrangement.spacedBy(19.dp)) {
                    // Transport-agnostic, like Encryption below - the binary wraps every transport
                    // (including oneme) with the same codec layer.
                    SectionGroup(title = stringResource(R.string.openflux_advanced_settings_title)) {
                        SectionItem(position = ItemPosition.Single) {
                            SwitchRow(
                                label = stringResource(R.string.openflux_legacy_codec_label),
                                checked = config.legacyCodec,
                                onCheckedChange = { config = config.copy(legacyCodec = it) },
                                supportingText = stringResource(R.string.openflux_legacy_codec_desc),
                                helpText = stringResource(R.string.openflux_legacy_codec_help),
                                isModified = isEditMode && config.legacyCodec != initialConfig.legacyCodec
                            )
                        }
                    }

                    // Optional, transport-agnostic - works on top of yandex/vyandex/oneme alike. The
                    // context only matters with a key; blank means the core's own rule, shown as the
                    // placeholder (OpenFluxConfig.derivedContext).
                    val showSessionContext = config.encryptionKey.isNotBlank()
                    SectionGroup(title = stringResource(R.string.openflux_encryption_settings_title)) {
                        SectionItem(position = if (showSessionContext) ItemPosition.Top else ItemPosition.Single) {
                            TextFieldRow(
                                label = stringResource(R.string.openflux_encryption_key_label),
                                value = config.encryptionKey.redact(isPrivacyActive),
                                onValueChange = {
                                    if (!isPrivacyActive) config = config.copy(encryptionKey = it)
                                },
                                readOnly = isPrivacyActive,
                                isError = (config.encryptionKey.isNotEmpty() || config.isScript) &&
                                        config.encryptionKey.trim().length < OpenFluxConfig.MIN_KEY_LENGTH,
                                isModified = isEditMode && config.encryptionKey != initialConfig.encryptionKey,
                                privacyMode = isPrivacyActive,
                                // A JS transport runs only as a Session, which takes a key.
                                supportingText = stringResource(
                                    if (config.isScript) R.string.openflux_script_key_required
                                    else R.string.openflux_encryption_key_desc
                                ),
                                isSecret = true
                            )
                        }

                        ExpandableSection(visible = showSessionContext) {
                            SectionItem(position = ItemPosition.Bottom) {
                                TextFieldRow(
                                    label = stringResource(R.string.openflux_session_context_label),
                                    value = config.sessionContext.redact(isPrivacyActive),
                                    onValueChange = {
                                        if (!isPrivacyActive) config =
                                            config.copy(sessionContext = it)
                                    },
                                    readOnly = isPrivacyActive,
                                    isModified = isEditMode && config.sessionContext != initialConfig.sessionContext,
                                    privacyMode = isPrivacyActive,
                                    placeholder = config.derivedContext.redact(isPrivacyActive),
                                    supportingText = stringResource(R.string.openflux_session_context_desc),
                                    helpText = stringResource(R.string.openflux_session_context_help)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPlatformDialog.value) {
        OpenFluxPlatformDialog(
            currentPlatform = config.transport,
            onSelect = {
                config = config.copy(transport = it)
                showPlatformDialog.value = false
            },
            onDismiss = { showPlatformDialog.value = false }
        )
    }

    if (showQrDialog.value) {
        QrCodeDialog(
            text = config.toUri(profileName),
            onDismiss = { showQrDialog.value = false }
        )
    }

    if (showQrScanner.value) {
        QrScannerDialog(
            title = stringResource(R.string.qr_import),
            message = stringResource(R.string.qr_scan_desc),
            onDismiss = { showQrScanner.value = false },
            onResult = { result: String ->
                val parsed = OpenFluxConfig.parse(result, config)
                if (parsed != null) {
                    config = parsed
                    context.showExclusiveToast(importSuccessMessage)
                } else {
                    context.showExclusiveToast(importErrorMessage)
                }
            }
        )
    }
}

private fun getOpenFluxPlatformIcon(transport: String): Int = when (transport) {
    "oneme" -> R.drawable.ic_max
    "cupsonline" -> R.drawable.ic_cupsonline
    "avito" -> R.drawable.ic_avito
    "mailru" -> R.drawable.ic_mailru
    "boards" -> R.drawable.ic_yandex_boards
    "telemost" -> R.drawable.ic_telemost
    "mtslink" -> R.drawable.ic_mts_link
    in OpenFluxConfig.SCRIPT_TRANSPORTS -> R.drawable.draw_24px
    else -> R.drawable.ic_yandex_docs
}

@Composable
private fun OpenFluxPlatformDialog(
    currentPlatform: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    SelectionDialog(
        title = stringResource(R.string.openflux_platform_label),
        items = OpenFluxConfig.PLATFORMS,
        isSelected = { it == currentPlatform },
        onSelect = { onSelect(it) },
        onDismiss = onDismiss
    ) { value, _ ->
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StandardLeadingIcon {
                Icon(
                    painter = painterResource(getOpenFluxPlatformIcon(value)),
                    contentDescription = null
                )
            }
            Text(
                text = OpenFluxConfig(transport = value).platformDisplayName,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
