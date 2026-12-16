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
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.wireturn.app.R
import com.wireturn.app.data.kernel.OlcrtcConfig
import com.wireturn.app.kernel.OlcrtcKernel
import com.wireturn.app.ui.AppDropdownMenu
import com.wireturn.app.ui.AppTopAppBar
import com.wireturn.app.ui.DigitsInput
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
import com.wireturn.app.ui.SliderRow
import com.wireturn.app.ui.StandardLeadingIcon
import com.wireturn.app.ui.SupportingText
import com.wireturn.app.ui.SwitchRow
import com.wireturn.app.ui.TextFieldRow
import com.wireturn.app.ui.ValidatorUtils
import com.wireturn.app.ui.noFlingExpandConnection
import com.wireturn.app.ui.redact
import com.wireturn.app.ui.screens.QrScannerDialog
import com.wireturn.app.ui.showExclusiveToast
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun OlcRtcConfigScreen(
    isEditMode: Boolean = false,
    initialConfig: OlcrtcConfig = OlcrtcConfig(),
    profileName: String? = null,
    privacyMode: Boolean = false,
    onBack: () -> Unit,
    onSave: (OlcrtcConfig) -> Unit
) {
    val isPrivacyActive = privacyMode && isEditMode

    var config by remember(initialConfig) { mutableStateOf(initialConfig) }

    val isModified = config != initialConfig

    val showExitDialog = remember { mutableStateOf(false) }
    val showQrDialog = remember { mutableStateOf(false) }
    val showQrScanner = remember { mutableStateOf(false) }
    val showMenu = remember { mutableStateOf(false) }

    val handleBack = {
        if (isEditMode && isModified) {
            showExitDialog.value = true
        } else {
            onBack()
        }
    }

    BackHandler(enabled = isEditMode && isModified, onBack = handleBack)

    val showProviderDialog = remember { mutableStateOf(false) }
    val showTransportDialog = remember { mutableStateOf(false) }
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
                        val parsed = OlcrtcConfig.parse(text)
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
                title = stringResource(R.string.kernel_olcrtc),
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
                                        val parsed = OlcrtcConfig.parse(text)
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

            SectionGroup(title = stringResource(R.string.connection_details)) {
                SectionItem(
                    chevron = true,
                    position = ItemPosition.Top,
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        showProviderDialog.value = true
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LargeLeadingIcon {
                            Icon(
                                painter = painterResource(getProviderIcon(config.provider)),
                                contentDescription = null,
                                modifier = Modifier.size(32.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            RowLabel(
                                text = stringResource(R.string.olcrtc_carrier_label),
                                isModified = isEditMode && config.provider != initialConfig.provider
                            )
                            val currentLabel = config.providerDisplayName
                            Spacer(Modifier.height(LabelGroupDefaults.SupportingGap))
                            SupportingText(currentLabel)
                        }
                    }
                }

                SectionItem(
                    chevron = true,
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        showTransportDialog.value = true
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LargeLeadingIcon {
                            Icon(
                                painter = painterResource(getTransportIcon(config.transport)),
                                contentDescription = null,
                                modifier = Modifier.size(32.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            RowLabel(
                                text = stringResource(R.string.olcrtc_transport_label),
                                isModified = isEditMode && config.transport != initialConfig.transport
                            )
                            val currentLabel = config.transportDisplayName
                            Spacer(Modifier.height(LabelGroupDefaults.SupportingGap))
                            SupportingText(currentLabel)
                        }
                        if (getCompatibility(
                                config.provider,
                                config.transport
                            ) != Compatibility.SUPPORTED
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.info_fill_24px),
                                contentDescription = null,
                                tint = if (getCompatibility(
                                        config.provider,
                                        config.transport
                                    ) == Compatibility.UNSUPPORTED
                                )
                                    MaterialTheme.colorScheme.error
                                else
                                    MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                SectionItem {
                    TextFieldRow(
                        label = stringResource(R.string.olcrtc_id_label),
                        value = config.id.redact(isPrivacyActive),
                        onValueChange = { if (!isPrivacyActive) config = config.copy(id = it) },
                        readOnly = isPrivacyActive,
                        isError = config.id.isBlank(),
                        isModified = isEditMode && config.id != initialConfig.id,
                        privacyMode = isPrivacyActive
                    )
                }
                SectionItem {
                    TextFieldRow(
                        label = stringResource(R.string.olcrtc_key_label),
                        value = config.key.redact(isPrivacyActive),
                        onValueChange = { if (!isPrivacyActive) config = config.copy(key = it) },
                        readOnly = isPrivacyActive,
                        isError = config.key.isBlank(),
                        isModified = isEditMode && config.key != initialConfig.key,
                        privacyMode = isPrivacyActive,
                        singleLine = false,
                        minLines = 1,
                        maxLines = 5,
                        isSecret = true
                    )
                }
                val tokenRequired = config.provider in OlcrtcConfig.TOKEN_REQUIRED
                if (tokenRequired || config.provider in OlcrtcConfig.TOKEN_OPTIONAL) {
                    SectionItem {
                        TextFieldRow(
                            label = stringResource(R.string.olcrtc_token_label),
                            value = config.token.redact(isPrivacyActive),
                            onValueChange = { if (!isPrivacyActive) config = config.copy(token = it) },
                            readOnly = isPrivacyActive,
                            isError = tokenRequired && config.token.isBlank(),
                            supportingText = stringResource(
                                if (tokenRequired) R.string.olcrtc_token_desc_max
                                else R.string.olcrtc_token_desc_optional
                            ),
                            isModified = isEditMode && config.token != initialConfig.token,
                            privacyMode = isPrivacyActive,
                            isSecret = true
                        )
                    }
                }
                SectionItem {
                    TextFieldRow(
                        label = stringResource(R.string.olcrtc_dns_label),
                        value = config.dns.redact(isPrivacyActive),
                        onValueChange = { if (!isPrivacyActive) config = config.copy(dns = it) },
                        placeholder = stringResource(R.string.olcrtc_dns_placeholder),
                        readOnly = isPrivacyActive,
                        isError = config.dns.isNotEmpty() && !ValidatorUtils.isValidHostPort(config.dns),
                        supportingText = stringResource(R.string.olcrtc_dns_desc),
                        helpText = stringResource(R.string.olcrtc_dns_help),
                        isModified = isEditMode && config.dns != initialConfig.dns,
                        privacyMode = isPrivacyActive
                    )
                }
                SectionItem(position = ItemPosition.Bottom) {
                    SwitchRow(
                        label = stringResource(R.string.olcrtc_restart_on_connection_errors_label),
                        checked = config.restartOnConnectionErrors,
                        onCheckedChange = { config = config.copy(restartOnConnectionErrors = it) },
                        supportingText = stringResource(R.string.olcrtc_restart_on_connection_errors_desc),
                        isModified = isEditMode && config.restartOnConnectionErrors != initialConfig.restartOnConnectionErrors
                    )
                }
            }

            // Additional transport settings
            val transportVp8Visible = remember {
                MutableTransitionState(initialConfig.transport == "vp8channel")
            }
            transportVp8Visible.targetState = config.transport == "vp8channel"

            val transportSeiVisible = remember {
                MutableTransitionState(initialConfig.transport == "seichannel")
            }
            transportSeiVisible.targetState = config.transport == "seichannel"

            val transportVideoVisible = remember {
                MutableTransitionState(initialConfig.transport == "videochannel")
            }
            transportVideoVisible.targetState = config.transport == "videochannel"

            Column {
                AnimatedVisibility(
                    visibleState = transportVp8Visible,
                    enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) + expandVertically(
                        MaterialTheme.motionScheme.defaultSpatialSpec()
                    ),
                    exit = fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()) + shrinkVertically(
                        MaterialTheme.motionScheme.defaultSpatialSpec()
                    )
                ) {
                    SectionGroup(title = stringResource(R.string.olcrtc_vp8_settings_title)) {
                        SectionItem(position = ItemPosition.Top) {
                            SliderRow(
                                label = stringResource(R.string.olcrtc_vp8_fps),
                                value = config.vp8Fps.toFloat(),
                                onValueChange = { config = config.copy(vp8Fps = it.roundToInt()) },
                                valueRange = 1f..60f,
                                steps = 59,
                                isModified = isEditMode && config.vp8Fps != initialConfig.vp8Fps
                            )
                        }
                        SectionItem(position = ItemPosition.Bottom) {
                            SliderRow(
                                label = stringResource(R.string.olcrtc_vp8_batch),
                                value = config.vp8Batch.toFloat(),
                                onValueChange = {
                                    config = config.copy(vp8Batch = it.roundToInt())
                                },
                                valueRange = 1f..100f,
                                steps = 99,
                                isModified = isEditMode && config.vp8Batch != initialConfig.vp8Batch
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visibleState = transportSeiVisible,
                    enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) + expandVertically(
                        MaterialTheme.motionScheme.defaultSpatialSpec()
                    ),
                    exit = fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()) + shrinkVertically(
                        MaterialTheme.motionScheme.defaultSpatialSpec()
                    )
                ) {
                    SectionGroup(title = stringResource(R.string.olcrtc_sei_settings_title)) {
                        SectionItem(position = ItemPosition.Top) {
                            SliderRow(
                                label = stringResource(R.string.olcrtc_sei_fps),
                                value = config.seiFps.toFloat(),
                                onValueChange = { config = config.copy(seiFps = it.roundToInt()) },
                                valueRange = 1f..120f,
                                steps = 119,
                                isModified = isEditMode && config.seiFps != initialConfig.seiFps
                            )
                        }
                        SectionItem {
                            SliderRow(
                                label = stringResource(R.string.olcrtc_sei_batch),
                                value = config.seiBatch.toFloat(),
                                onValueChange = {
                                    config = config.copy(seiBatch = it.roundToInt())
                                },
                                valueRange = 1f..256f,
                                steps = 255,
                                isModified = isEditMode && config.seiBatch != initialConfig.seiBatch
                            )
                        }
                        SectionItem {
                            SliderRow(
                                label = stringResource(R.string.olcrtc_sei_frag),
                                value = config.seiFrag.toFloat(),
                                onValueChange = { config = config.copy(seiFrag = it.roundToInt()) },
                                valueRange = 100f..1500f,
                                steps = 140,
                                isModified = isEditMode && config.seiFrag != initialConfig.seiFrag
                            )
                        }
                        SectionItem(position = ItemPosition.Bottom) {
                            SliderRow(
                                label = stringResource(R.string.olcrtc_sei_ack_ms),
                                value = config.seiAckMs.toFloat(),
                                onValueChange = {
                                    config = config.copy(seiAckMs = it.roundToInt())
                                },
                                valueRange = 100f..5000f,
                                steps = 49,
                                isModified = isEditMode && config.seiAckMs != initialConfig.seiAckMs
                            )
                        }
                    }
                }

                AnimatedVisibility(
                    visibleState = transportVideoVisible,
                    enter = fadeIn(MaterialTheme.motionScheme.defaultEffectsSpec()) + expandVertically(
                        MaterialTheme.motionScheme.defaultSpatialSpec()
                    ),
                    exit = fadeOut(MaterialTheme.motionScheme.defaultEffectsSpec()) + shrinkVertically(
                        MaterialTheme.motionScheme.defaultSpatialSpec()
                    )
                ) {
                    SectionGroup(title = stringResource(R.string.olcrtc_video_settings_title)) {
                        SectionItem(position = ItemPosition.Top) {
                            TextFieldRow(
                                label = stringResource(R.string.olcrtc_video_codec),
                                value = config.videoCodec,
                                onValueChange = { config = config.copy(videoCodec = it) },
                                isModified = isEditMode && config.videoCodec != initialConfig.videoCodec
                            )
                        }
                        SectionItem {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp)
                            ) {
                                TextFieldRow(
                                    label = stringResource(R.string.olcrtc_video_width),
                                    value = if (config.videoW == 0) "" else config.videoW.toString(),
                                    inputTransformation = DigitsInput,
                                    onValueChange = {
                                        config = config.copy(videoW = it.toIntOrNull() ?: 0)
                                    },
                                    modifier = Modifier.weight(1f),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    isError = config.videoW != 0 &&
                                            config.videoW !in OlcrtcConfig.VIDEO_MIN_DIMENSION..OlcrtcConfig.VIDEO_MAX_DIMENSION,
                                    isModified = isEditMode && config.videoW != initialConfig.videoW
                                )
                                TextFieldRow(
                                    label = stringResource(R.string.olcrtc_video_height),
                                    value = if (config.videoH == 0) "" else config.videoH.toString(),
                                    inputTransformation = DigitsInput,
                                    onValueChange = {
                                        config = config.copy(videoH = it.toIntOrNull() ?: 0)
                                    },
                                    modifier = Modifier.weight(1f),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    isError = config.videoH != 0 &&
                                            config.videoH !in OlcrtcConfig.VIDEO_MIN_DIMENSION..OlcrtcConfig.VIDEO_MAX_DIMENSION,
                                    isModified = isEditMode && config.videoH != initialConfig.videoH
                                )
                            }
                        }
                        SectionItem {
                            SliderRow(
                                label = stringResource(R.string.olcrtc_video_fps),
                                value = config.videoFps.toFloat(),
                                onValueChange = {
                                    config = config.copy(videoFps = it.roundToInt())
                                },
                                valueRange = 1f..60f,
                                steps = 59,
                                isModified = isEditMode && config.videoFps != initialConfig.videoFps
                            )
                        }
                        SectionItem {
                            TextFieldRow(
                                label = stringResource(R.string.olcrtc_video_qr_recovery),
                                value = config.videoQrRecovery,
                                onValueChange = { config = config.copy(videoQrRecovery = it) },
                                isError = config.videoQrRecovery.isNotBlank() &&
                                        config.videoQrRecovery !in OlcrtcConfig.VIDEO_QR_RECOVERY_LEVELS,
                                isModified = isEditMode && config.videoQrRecovery != initialConfig.videoQrRecovery
                            )
                        }
                        SectionItem {
                            SliderRow(
                                label = stringResource(R.string.olcrtc_video_qr_size),
                                value = config.videoQrSize.toFloat(),
                                onValueChange = {
                                    config = config.copy(videoQrSize = it.roundToInt())
                                },
                                valueRange = 0f..1000f,
                                steps = 100,
                                isModified = isEditMode && config.videoQrSize != initialConfig.videoQrSize
                            )
                        }
                        SectionItem {
                            SliderRow(
                                label = stringResource(R.string.olcrtc_video_tile_module),
                                value = config.videoTileModule.toFloat(),
                                onValueChange = {
                                    config = config.copy(videoTileModule = it.roundToInt())
                                },
                                valueRange = 1f..32f,
                                steps = 31,
                                isModified = isEditMode && config.videoTileModule != initialConfig.videoTileModule
                            )
                        }
                        SectionItem(position = ItemPosition.Bottom) {
                            SliderRow(
                                label = stringResource(R.string.olcrtc_video_tile_rs),
                                value = config.videoTileRs.toFloat(),
                                onValueChange = {
                                    config = config.copy(videoTileRs = it.roundToInt())
                                },
                                valueRange = 0f..100f,
                                steps = 100,
                                isModified = isEditMode && config.videoTileRs != initialConfig.videoTileRs
                            )
                        }
                    }
                }
            }
        }
    }

    if (showProviderDialog.value) {
        OlcrtcProviderDialog(
            currentProvider = config.provider,
            onSelect = {
                config = config.copy(provider = it)
                showProviderDialog.value = false
            },
            onDismiss = { showProviderDialog.value = false }
        )
    }

    if (showTransportDialog.value) {
        OlcrtcTransportDialog(
            currentProvider = config.provider,
            currentTransport = config.transport,
            onSelect = {
                config = config.copy(transport = it)
                showTransportDialog.value = false
            },
            onDismiss = { showTransportDialog.value = false }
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
                val parsed = OlcrtcConfig.parse(result)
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

private enum class Compatibility {
    SUPPORTED, UNSTABLE, UNSUPPORTED
}

private fun getCompatibility(provider: String, transport: String): Compatibility {
    return when (provider) {
        "telemost" -> when (transport) {
            "vp8channel" -> Compatibility.SUPPORTED
            "videochannel" -> Compatibility.UNSTABLE
            else -> Compatibility.UNSUPPORTED
        }

        // WB guests can't publish data.
        "wbstream" -> if (transport == "datachannel") Compatibility.UNSUPPORTED else Compatibility.SUPPORTED

        "jitsi" -> when (transport) {
            "datachannel" -> Compatibility.SUPPORTED
            else -> Compatibility.UNSTABLE
        }

        // What each carries, per the fork's docs/gate.md "Pairs".
        "vkcalls" -> when (transport) {
            "vp8channel", "videochannel" -> Compatibility.SUPPORTED
            else -> Compatibility.UNSUPPORTED
        }

        "mtslink", "dion" ->
            if (transport == "vp8channel") Compatibility.SUPPORTED else Compatibility.UNSUPPORTED

        "ktalk", "max", "salutejazz" -> if (transport == "datachannel") Compatibility.SUPPORTED else Compatibility.UNSUPPORTED

        else -> Compatibility.SUPPORTED
    }
}

private fun getProviderIcon(provider: String): Int =
    OlcrtcKernel.providerIconRes(provider) ?: R.drawable.call_quality_24px

private fun getTransportIcon(transport: String): Int = when (transport) {
    "datachannel" -> R.drawable.data_array_24px
    "vp8channel" -> R.drawable.movie_24px
    "seichannel" -> R.drawable.video_settings_24px
    "videochannel" -> R.drawable.grid_view_24px
    else -> R.drawable.route_24px
}

@Composable
fun OlcrtcProviderDialog(
    currentProvider: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val providers = OlcrtcConfig.PROVIDERS.toList()

    SelectionDialog(
        title = stringResource(R.string.olcrtc_carrier_label),
        items = providers,
        isSelected = { it.first == currentProvider },
        onSelect = { onSelect(it.first) },
        onDismiss = onDismiss
    ) { (value, label), _ ->
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StandardLeadingIcon {
                Icon(
                    painter = painterResource(getProviderIcon(value)),
                    contentDescription = null
                )
            }
            Text(
                text = label,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun OlcrtcTransportDialog(
    currentProvider: String,
    currentTransport: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val transports = listOf(
        "datachannel",
        "vp8channel",
        "seichannel",
        "videochannel"
    )

    SelectionDialog(
        title = stringResource(R.string.olcrtc_transport_label),
        items = transports,
        isSelected = { it == currentTransport },
        onSelect = { onSelect(it) },
        onDismiss = onDismiss
    ) { value, _ ->
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StandardLeadingIcon {
                Icon(
                    painter = painterResource(getTransportIcon(value)),
                    contentDescription = null
                )
            }
            Text(
                text = OlcrtcConfig.getTransportDisplayName(value),
                modifier = Modifier.weight(1f)
            )
            if (getCompatibility(currentProvider, value) != Compatibility.SUPPORTED) {
                Icon(
                    painter = painterResource(R.drawable.info_fill_24px),
                    contentDescription = null,
                    tint = if (getCompatibility(
                            currentProvider,
                            value
                        ) == Compatibility.UNSUPPORTED
                    )
                        MaterialTheme.colorScheme.error
                    else
                        MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
