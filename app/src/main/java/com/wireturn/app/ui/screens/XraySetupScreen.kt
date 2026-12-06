@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class
)

package com.wireturn.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wireturn.app.R
import com.wireturn.app.data.KernelConfig
import com.wireturn.app.data.KernelVariant
import com.wireturn.app.data.Profile
import com.wireturn.app.data.Subscription
import com.wireturn.app.data.VlessConfig
import com.wireturn.app.data.WgConfig
import com.wireturn.app.data.XrayConfig
import com.wireturn.app.data.XrayConfiguration
import com.wireturn.app.data.kernel.XrayLinkConfig
import com.wireturn.app.kernel.KernelRegistry
import com.wireturn.app.ui.AppDropdownMenu
import com.wireturn.app.ui.AppTopAppBar
import com.wireturn.app.ui.ExpandableSection
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.ItemPosition
import com.wireturn.app.ui.LabelGroupDefaults
import com.wireturn.app.ui.LabeledButtonGroup
import com.wireturn.app.ui.LargeLeadingIcon
import com.wireturn.app.ui.QrCodeDialog
import com.wireturn.app.ui.RowLabel
import com.wireturn.app.ui.ScreenSubtitle
import com.wireturn.app.ui.SectionGroup
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.ShareDropdownMenu
import com.wireturn.app.ui.SupportingText
import com.wireturn.app.ui.SwitchRow
import com.wireturn.app.ui.TextFieldRow
import com.wireturn.app.ui.UriProtocol
import com.wireturn.app.ui.ValidatorUtils
import com.wireturn.app.ui.noFlingExpandConnection
import com.wireturn.app.ui.redact
import com.wireturn.app.ui.selectableButtonItem
import com.wireturn.app.ui.showExclusiveToast
import kotlinx.coroutines.launch

@Composable
fun XraySetupScreen(
    isEditMode: Boolean,
    defaultProtocol: XrayConfiguration? = null,
    initialWgConfig: WgConfig = WgConfig(),
    initialVlessConfig: VlessConfig = VlessConfig(),
    initialXrayConfig: XrayConfig = XrayConfig(),
    privacyMode: Boolean = false,
    kernelVariant: KernelVariant = KernelVariant.TURNABLE,
    kernelConfig: KernelConfig? = null,
    profileName: String? = null,
    // Xray-only profiles (XrayKernel) whose link (and mux) can be taken over here, and the
    // subscriptions they're grouped under in that list.
    xrayProfiles: List<Profile> = emptyList(),
    subscriptions: List<Subscription> = emptyList(),
    onBack: () -> Unit,
    onSave: (XrayConfiguration, WgConfig, VlessConfig) -> Unit
) {
    val isPrivacyActive = privacyMode && isEditMode
    val kernelName = stringResource(KernelRegistry.get(kernelVariant).displayNameRes)
    val xraySubtitle = if (isEditMode && profileName != null) "$kernelName: $profileName" else null
    val canChangeProtocol = remember(kernelVariant) {
        !kernelVariant.isSocks5Native
    }

    var xrayConfiguration by remember(initialXrayConfig, kernelVariant, canChangeProtocol) {
        mutableStateOf(
            if (!canChangeProtocol) XrayConfiguration.VLESS
            else if (isEditMode) initialXrayConfig.protocol
            else (defaultProtocol ?: XrayConfiguration.WIREGUARD)
        )
    }

    // WireGuard states
    var privateKey by remember(initialWgConfig) { mutableStateOf(initialWgConfig.privateKey) }
    var address by remember(initialWgConfig) { mutableStateOf(initialWgConfig.address) }
    var mtu by remember(initialWgConfig) { mutableStateOf(initialWgConfig.mtu) }
    var publicKey by remember(initialWgConfig) { mutableStateOf(initialWgConfig.publicKey) }
    var endpoint by remember(initialWgConfig) { mutableStateOf(initialWgConfig.endpoint) }
    var persistentKeepalive by remember(initialWgConfig) { mutableStateOf(initialWgConfig.persistentKeepalive) }

    // VLESS states
    var vlessLink by remember(initialVlessConfig) { mutableStateOf(initialVlessConfig.vlessLink) }
    var vlessIsDualRoute by remember(initialVlessConfig) { mutableStateOf(initialVlessConfig.isDualRoute) }
    var vlessHcInterval by remember(initialVlessConfig) { mutableStateOf(initialVlessConfig.hcInterval) }
    var vlessHcDestination by remember(initialVlessConfig) { mutableStateOf(initialVlessConfig.hcDestination) }
    var vlessMux by remember(initialVlessConfig) { mutableStateOf(initialVlessConfig.mux) }
    var vlessIsSocks5Chain by remember(initialVlessConfig) { mutableStateOf(initialVlessConfig.isSocks5Chain) }

    val currentWg = remember(privateKey, address, mtu, publicKey, endpoint, persistentKeepalive) {
        WgConfig(privateKey, address, mtu, publicKey, endpoint, persistentKeepalive)
    }
    val currentVless = remember(
        vlessLink,
        vlessIsDualRoute,
        vlessHcInterval,
        vlessHcDestination,
        vlessMux,
        vlessIsSocks5Chain,
        initialVlessConfig
    ) {
        VlessConfig(
            vlessLink = vlessLink, isDualRoute = vlessIsDualRoute, hcInterval = vlessHcInterval,
            hcDestination = vlessHcDestination, mux = vlessMux, isSocks5Chain = vlessIsSocks5Chain
        )
    }

    val transportMismatchSocket = remember(kernelConfig, xrayConfiguration, currentVless) {
        ValidatorUtils.kernelTransportMismatch(
            kernelConfig,
            xrayConfiguration,
            currentVless.vlessLink
        )
    }

    val isModified by remember(
        xrayConfiguration,
        currentWg,
        currentVless,
        initialXrayConfig,
        initialWgConfig,
        initialVlessConfig,
        canChangeProtocol
    ) {
        derivedStateOf {
            val baseProtocol =
                if (!canChangeProtocol) XrayConfiguration.VLESS else initialXrayConfig.protocol
            xrayConfiguration != baseProtocol ||
                    currentWg != initialWgConfig ||
                    currentVless != initialVlessConfig
        }
    }

    val showExitDialog = remember { mutableStateOf(false) }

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

    val showQrScanner = remember { mutableStateOf(false) }
    val showQrDialog = remember { mutableStateOf(false) }
    val showShareMenu = remember { mutableStateOf(false) }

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
                        val wgParsed = WgConfig.parse(text)
                        if (wgParsed.isValid()) {
                            xrayConfiguration = XrayConfiguration.WIREGUARD
                            privateKey = wgParsed.privateKey
                            address = wgParsed.address
                            mtu = wgParsed.mtu
                            publicKey = wgParsed.publicKey
                            endpoint = wgParsed.endpoint
                            persistentKeepalive = wgParsed.persistentKeepalive
                            context.showExclusiveToast(importSuccessMessage)
                        } else if (ValidatorUtils.isValidVlessLink(text)) {
                            xrayConfiguration = XrayConfiguration.VLESS
                            vlessLink = text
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
                    val wg =
                        WgConfig(privateKey, address, mtu, publicKey, endpoint, persistentKeepalive)
                    onSave(xrayConfiguration, wg, currentVless)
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
                title = stringResource(R.string.xray_title),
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
                            contentDescription = stringResource(R.string.xray_import_config)
                        )
                        AppDropdownMenu(
                            expanded = showImportMenu,
                            onDismissRequest = { showImportMenu = false },
                            title = stringResource(R.string.xray_import_config)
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
                                        val wgParsed = WgConfig.parse(text)
                                        if (wgParsed.isValid()) {
                                            xrayConfiguration = XrayConfiguration.WIREGUARD
                                            privateKey = wgParsed.privateKey
                                            address = wgParsed.address
                                            mtu = wgParsed.mtu
                                            publicKey = wgParsed.publicKey
                                            endpoint = wgParsed.endpoint
                                            persistentKeepalive = wgParsed.persistentKeepalive
                                            context.showExclusiveToast(importSuccessMessage)
                                        } else if (ValidatorUtils.isValidVlessLink(text)) {
                                            xrayConfiguration = XrayConfiguration.VLESS
                                            vlessLink = text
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
                        val canShare = when (xrayConfiguration) {
                            XrayConfiguration.WIREGUARD -> currentWg.isValid()
                            XrayConfiguration.VLESS -> currentVless.isValid()
                        }

                        val textToShare = when (xrayConfiguration) {
                            XrayConfiguration.WIREGUARD -> currentWg.toWgString()
                            XrayConfiguration.VLESS -> currentVless.vlessLink
                        }

                        Box {
                            IconButton(
                                onClick = { showShareMenu.value = true },
                                enabled = canShare
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.share_24px),
                                    contentDescription = stringResource(R.string.share)
                                )
                            }

                            ShareDropdownMenu(
                                expanded = showShareMenu.value,
                                onDismissRequest = { showShareMenu.value = false },
                                textToShare = textToShare,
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
                        val wg = WgConfig(
                            privateKey,
                            address,
                            mtu,
                            publicKey,
                            endpoint,
                            persistentKeepalive
                        )
                        onSave(xrayConfiguration, wg, currentVless)
                    },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    icon = {
                        Icon(
                            painter = painterResource(R.drawable.save_24px),
                            contentDescription = null
                        )
                    },
                    text = {
                        Text(
                            text = stringResource(R.string.btn_save)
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
            if (xraySubtitle != null) {
                ScreenSubtitle(xraySubtitle)
            }

            // Выбор протокола
            if (canChangeProtocol) {
                SectionGroup {
                    SectionItem(position = ItemPosition.Single) {
                        val configurations = XrayConfiguration.entries
                        val protocolLabels = configurations.associateWith { config ->
                            stringResource(
                                when (config) {
                                    XrayConfiguration.WIREGUARD -> R.string.protocol_wireguard
                                    XrayConfiguration.VLESS -> R.string.uri
                                }
                            )
                        }
                        LabeledButtonGroup(
                            label = stringResource(R.string.xray_protocol_label),
                            supportingText = stringResource(R.string.xray_protocol_desc),
                            isModified = isEditMode && xrayConfiguration != initialXrayConfig.protocol
                        ) {
                            configurations.forEachIndexed { index, config ->
                                selectableButtonItem(
                                    selected = xrayConfiguration == config,
                                    onSelect = {
                                        HapticUtil.perform(
                                            context,
                                            HapticUtil.Pattern.TOGGLE_ON
                                        )
                                        xrayConfiguration = config
                                    },
                                    label = protocolLabels[config] ?: "",
                                    index = index,
                                    count = configurations.size
                                )
                            }
                        }
                    }
                }

                if (transportMismatchSocket != null) {
                    SectionGroup {
                        SectionItem(
                            position = ItemPosition.Single,
                            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                LargeLeadingIcon {
                                    Icon(
                                        painter = painterResource(R.drawable.error_24px),
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    RowLabel(stringResource(R.string.mismatch_title))
                                    Spacer(Modifier.height(LabelGroupDefaults.SupportingGap))
                                    SupportingText(
                                        stringResource(
                                            if (transportMismatchSocket == "tcp") R.string.xray_uri_mismatch_tcp
                                            else R.string.xray_uri_mismatch_udp,
                                            kernelName
                                        ),
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                            }
                        }
                    }
                }
            }

            when (xrayConfiguration) {
                XrayConfiguration.WIREGUARD -> {
                    WireGuardSettingsBlock(
                        privateKey = privateKey,
                        onPrivateKeyChange = { if (!isPrivacyActive) privateKey = it },
                        address = address,
                        onAddressChange = { if (!isPrivacyActive) address = it },
                        mtu = mtu,
                        onMtuChange = { mtu = it },
                        publicKey = publicKey,
                        onPublicKeyChange = { if (!isPrivacyActive) publicKey = it },
                        endpoint = endpoint,
                        persistentKeepalive = persistentKeepalive,
                        onPersistentKeepaliveChange = { persistentKeepalive = it },
                        initialWgConfig = initialWgConfig,
                        isPrivacyActive = isPrivacyActive,
                        kernelVariant = kernelVariant,
                        isEditMode = isEditMode
                    )
                }

                XrayConfiguration.VLESS -> {
                    VlessSettingsBlock(
                        vlessLink = vlessLink,
                        onVlessLinkChange = { if (!isPrivacyActive) vlessLink = it },
                        vlessIsDualRoute = vlessIsDualRoute,
                        onVlessIsDualRouteChange = { vlessIsDualRoute = it },
                        vlessHcInterval = vlessHcInterval,
                        onVlessHcIntervalChange = { vlessHcInterval = it },
                        vlessHcDestination = vlessHcDestination,
                        onVlessHcDestinationChange = { vlessHcDestination = it },
                        vlessMux = vlessMux,
                        onVlessMuxChange = { vlessMux = it },
                        vlessIsSocks5Chain = vlessIsSocks5Chain,
                        onVlessIsSocks5ChainChange = { vlessIsSocks5Chain = it },
                        xrayProfiles = xrayProfiles,
                        subscriptions = subscriptions,
                        initialVlessConfig = initialVlessConfig,
                        isPrivacyActive = isPrivacyActive,
                        kernelVariant = kernelVariant,
                        isEditMode = isEditMode
                    )
                }
            }
        }
    }

    if (showQrScanner.value) {
        QrScannerDialog(
            title = stringResource(R.string.qr_import),
            message = stringResource(R.string.qr_scan_desc),
            onDismiss = { showQrScanner.value = false },
            onResult = { result ->
                val wgParsed = WgConfig.parse(result)
                if (wgParsed.isValid()) {
                    xrayConfiguration = XrayConfiguration.WIREGUARD
                    privateKey = wgParsed.privateKey
                    address = wgParsed.address
                    mtu = wgParsed.mtu
                    publicKey = wgParsed.publicKey
                    endpoint = wgParsed.endpoint
                    persistentKeepalive = wgParsed.persistentKeepalive
                    context.showExclusiveToast(importSuccessMessage)
                } else if (ValidatorUtils.isValidVlessLink(result)) {
                    xrayConfiguration = XrayConfiguration.VLESS
                    vlessLink = result
                    context.showExclusiveToast(importSuccessMessage)
                } else {
                    context.showExclusiveToast(importErrorMessage)
                }
            }
        )
    }

    if (showQrDialog.value) {
        val textToShare = when (xrayConfiguration) {
            XrayConfiguration.WIREGUARD -> currentWg.toWgString()
            XrayConfiguration.VLESS -> currentVless.vlessLink
        }
        QrCodeDialog(
            text = textToShare,
            onDismiss = { showQrDialog.value = false }
        )
    }
}

@Composable
private fun WireGuardSettingsBlock(
    privateKey: String, onPrivateKeyChange: (String) -> Unit,
    address: String, onAddressChange: (String) -> Unit,
    mtu: String, onMtuChange: (String) -> Unit,
    publicKey: String, onPublicKeyChange: (String) -> Unit,
    endpoint: String,
    persistentKeepalive: String, onPersistentKeepaliveChange: (String) -> Unit,
    initialWgConfig: WgConfig,
    isPrivacyActive: Boolean,
    kernelVariant: KernelVariant,
    isEditMode: Boolean
) {
    Column(verticalArrangement = Arrangement.spacedBy(19.dp)) {
        if (kernelVariant.isSocks5Native) {
            SectionItem(position = ItemPosition.Single) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LargeLeadingIcon {
                        Icon(
                            painter = painterResource(R.drawable.info_fill_24px),
                            contentDescription = null,
                            modifier = Modifier.size(32.dp),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        val msg =
                            stringResource(KernelRegistry.get(kernelVariant).wgNotUsedMessageRes)
                        RowLabel(msg)
                    }
                }
            }
        }

        SectionGroup(title = stringResource(R.string.wg_interface)) {
            SectionItem(position = ItemPosition.Top) {
                TextFieldRow(
                    label = stringResource(R.string.wg_private_key),
                    value = privateKey.redact(isPrivacyActive),
                    onValueChange = { if (!isPrivacyActive) onPrivateKeyChange(it) },
                    placeholder = stringResource(R.string.wg_private_key_placeholder),
                    isError = privateKey.isBlank(),
                    readOnly = isPrivacyActive,
                    isModified = isEditMode && privateKey != initialWgConfig.privateKey,
                    privacyMode = isPrivacyActive,
                    isSecret = true
                )
            }
            SectionItem {
                TextFieldRow(
                    label = stringResource(R.string.wg_address),
                    value = address.redact(isPrivacyActive),
                    onValueChange = { if (!isPrivacyActive) onAddressChange(it) },
                    placeholder = stringResource(R.string.wg_address_placeholder),
                    isError = address.isBlank(),
                    readOnly = isPrivacyActive,
                    isModified = isEditMode && address != initialWgConfig.address,
                    privacyMode = isPrivacyActive
                )
            }
            SectionItem(position = ItemPosition.Bottom) {
                TextFieldRow(
                    label = stringResource(R.string.wg_mtu),
                    value = mtu,
                    onValueChange = onMtuChange,
                    placeholder = stringResource(R.string.wg_mtu_placeholder),
                    isError = mtu.isNotEmpty() && mtu.toIntOrNull() == null,
                    isModified = isEditMode && mtu != initialWgConfig.mtu,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            }
        }

        SectionGroup(title = stringResource(R.string.wg_peer)) {
            SectionItem(position = ItemPosition.Top) {
                TextFieldRow(
                    label = stringResource(R.string.wg_public_key),
                    value = publicKey.redact(isPrivacyActive),
                    onValueChange = { if (!isPrivacyActive) onPublicKeyChange(it) },
                    placeholder = stringResource(R.string.wg_public_key_placeholder),
                    isError = publicKey.isBlank(),
                    readOnly = isPrivacyActive,
                    isModified = isEditMode && publicKey != initialWgConfig.publicKey,
                    privacyMode = isPrivacyActive
                )
            }
            SectionItem {
                TextFieldRow(
                    label = stringResource(R.string.wg_endpoint),
                    value = endpoint.redact(isPrivacyActive),
                    onValueChange = { },
                    readOnly = true,
                    isModified = isEditMode && endpoint != initialWgConfig.endpoint,
                    privacyMode = isPrivacyActive
                )
            }
            SectionItem(position = ItemPosition.Bottom) {
                TextFieldRow(
                    label = stringResource(R.string.wg_persistent_keepalive),
                    value = persistentKeepalive,
                    onValueChange = onPersistentKeepaliveChange,
                    placeholder = stringResource(R.string.wg_persistent_keepalive_placeholder),
                    isError = persistentKeepalive.isNotEmpty() && persistentKeepalive.toIntOrNull() == null,
                    isModified = isEditMode && persistentKeepalive != initialWgConfig.persistentKeepalive,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            }
        }
    }
}

// Takes an Xray-only profile's link (and mux) over into this overlay - shown only if there are any.
// The user's own profiles come first, then each subscription's under its name - in the profile
// sheet's order (pinned subscriptions first).
@Composable
private fun XrayProfilePicker(
    profiles: List<Profile>,
    subscriptions: List<Subscription>,
    onSelect: (XrayLinkConfig) -> Unit
) {
    if (profiles.isEmpty()) return
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    val (ownProfiles, subscriptionGroups) = remember(profiles, subscriptions) {
        val known = subscriptions.mapTo(HashSet()) { it.id }
        // A profile left over from a deleted subscription counts as the user's own.
        val own = profiles.filter { it.subscriptionId == null || it.subscriptionId !in known }
        val groups = subscriptions.sortedBy { !it.pinned }.mapNotNull { sub ->
            profiles.filter { it.subscriptionId == sub.id }.takeIf { it.isNotEmpty() }
                ?.let { sub to it }
        }
        own to groups
    }

    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(
                painter = painterResource(R.drawable.ic_xray_24px),
                contentDescription = stringResource(R.string.xray_from_profile)
            )
        }
        AppDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            title = stringResource(R.string.xray_from_profile)
        ) {
            @Composable
            fun ProfileItem(profile: Profile) {
                val config = profile.xrayLinkConfig
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(profile.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                stringResource(ValidatorUtils.uriProtocolStringRes(config.link)),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.SELECTION)
                        onSelect(config)
                        expanded = false
                    }
                )
            }

            ownProfiles.forEach { ProfileItem(it) }
            subscriptionGroups.forEachIndexed { index, (sub, subProfiles) ->
                if (index > 0 || ownProfiles.isNotEmpty()) {
                    HorizontalDivider(modifier = Modifier.padding(MenuDefaults.HorizontalDividerPadding))
                }
                MenuDefaults.DropdownMenuGroupLabel(padding = PaddingValues(horizontal = 12.dp)) {
                    // Quieter than the items under it, and than the menu's own title.
                    Text(
                        sub.name,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                subProfiles.forEach { ProfileItem(it) }
            }
        }
    }
}

@Composable
private fun VlessSettingsBlock(
    vlessLink: String, onVlessLinkChange: (String) -> Unit,
    vlessIsDualRoute: Boolean, onVlessIsDualRouteChange: (Boolean) -> Unit,
    vlessHcInterval: String, onVlessHcIntervalChange: (String) -> Unit,
    vlessHcDestination: String, onVlessHcDestinationChange: (String) -> Unit,
    vlessMux: String, onVlessMuxChange: (String) -> Unit,
    vlessIsSocks5Chain: Boolean, onVlessIsSocks5ChainChange: (Boolean) -> Unit,
    xrayProfiles: List<Profile>,
    subscriptions: List<Subscription>,
    initialVlessConfig: VlessConfig,
    isPrivacyActive: Boolean,
    kernelVariant: KernelVariant,
    isEditMode: Boolean
) {
    val context = LocalContext.current
    val vlessName = remember(vlessLink, isPrivacyActive) {
        if (isPrivacyActive) ""
        else {
            val fragment = vlessLink.substringAfterLast('#', "")
            if (fragment.isNotEmpty()) " #${android.net.Uri.decode(fragment)}" else ""
        }
    }

    val vlessLinkError = if (kernelVariant.isSocks5Native) {
        if (vlessIsDualRoute || vlessIsSocks5Chain) {
            !ValidatorUtils.isValidVlessLink(vlessLink)
        } else {
            vlessLink.isNotBlank() && !ValidatorUtils.isValidVlessLink(vlessLink)
        }
    } else {
        !ValidatorUtils.isValidVlessLink(vlessLink)
    }

    val detectedUriProtocol = ValidatorUtils.detectUriProtocol(vlessLink)
    val vlessLinkLabel = if (vlessLink.isBlank() || detectedUriProtocol == null) {
        stringResource(R.string.xray_uri_config_label)
    } else {
        stringResource(
            when (detectedUriProtocol) {
                UriProtocol.VLESS -> R.string.vless
                UriProtocol.TROJAN -> R.string.trojan
                UriProtocol.HYSTERIA2 -> R.string.hysteria2
            }
        ) + vlessName
    }

    Column(verticalArrangement = Arrangement.spacedBy(19.dp)) {
        SectionGroup {
            SectionItem(position = ItemPosition.Single) {
                TextFieldRow(
                    label = vlessLinkLabel,
                    value = vlessLink.redact(isPrivacyActive),
                    onValueChange = { if (!isPrivacyActive) onVlessLinkChange(it) },
                    placeholder = stringResource(R.string.xray_uri_link_placeholder),
                    supportingText = stringResource(R.string.xray_uri_config_supported_protocols),
                    isError = vlessLinkError,
                    minLines = 4,
                    maxLines = 4,
                    singleLine = false,
                    readOnly = isPrivacyActive,
                    isModified = isEditMode && vlessLink.trim() != initialVlessConfig.vlessLink,
                    privacyMode = isPrivacyActive,
                    trailingIcon = {
                        XrayProfilePicker(
                            profiles = xrayProfiles,
                            subscriptions = subscriptions,
                            onSelect = { config ->
                                onVlessLinkChange(config.link)
                                onVlessMuxChange(config.mux)
                            }
                        )
                    }
                )
            }

            Spacer(Modifier.height(12.dp))

            SectionItem(position = ItemPosition.Single) {
                TextFieldRow(
                    label = stringResource(R.string.xray_uri_mux),
                    supportingText = stringResource(R.string.xray_uri_mux_desc),
                    value = vlessMux,
                    onValueChange = onVlessMuxChange,
                    placeholder = "0",
                    isError = vlessMux.isNotEmpty() && vlessMux.toIntOrNull() == null,
                    isModified = isEditMode && vlessMux != initialVlessConfig.mux,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            }

            Spacer(Modifier.height(12.dp))

            // Only meaningful for socks5-native kernels (olcrtc/webdav) - it chains this link
            // through the kernel's own local socks5 instead of the kernel providing it directly.
            if (kernelVariant.isSocks5Native) {
                val socks5ChainEnabled = detectedUriProtocol != UriProtocol.HYSTERIA2
                SectionItem(
                    position = ItemPosition.Single,
                    enabled = socks5ChainEnabled,
                    onClick = {
                        val next = !vlessIsSocks5Chain
                        HapticUtil.perform(
                            context,
                            if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                        onVlessIsSocks5ChainChange(next)
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.xray_uri_socks5_chain),
                        supportingText = if (socks5ChainEnabled)
                            stringResource(R.string.xray_uri_socks5_chain_desc)
                        else
                            stringResource(R.string.xray_uri_socks5_chain_hysteria2_unsupported),
                        checked = vlessIsSocks5Chain,
                        enabled = socks5ChainEnabled,
                        onCheckedChange = { next ->
                            HapticUtil.perform(
                                context,
                                if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                            )
                            onVlessIsSocks5ChainChange(next)
                        },
                        isModified = isEditMode && vlessIsSocks5Chain != initialVlessConfig.isSocks5Chain
                    )
                }
            }
        }

        SectionGroup(title = stringResource(R.string.xray_uri_dual_route_settings_title)) {
            SectionItem(
                position = if (vlessIsDualRoute) ItemPosition.Top else ItemPosition.Single,
                onClick = {
                    val next = !vlessIsDualRoute
                    HapticUtil.perform(
                        context,
                        if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                    )
                    onVlessIsDualRouteChange(next)
                }
            ) {
                SwitchRow(
                    label = stringResource(R.string.xray_uri_dual_route),
                    supportingText = stringResource(R.string.xray_uri_dual_route_desc),
                    checked = vlessIsDualRoute,
                    onCheckedChange = { next ->
                        HapticUtil.perform(
                            context,
                            if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                        onVlessIsDualRouteChange(next)
                    },
                    isModified = isEditMode && vlessIsDualRoute != initialVlessConfig.isDualRoute
                )
            }

            // The direct route goes to the link's own address - see VlessConfig.migrateDirectAddress.
            ExpandableSection(visible = vlessIsDualRoute) {
                SectionGroup {
                    SectionItem {
                        TextFieldRow(
                            label = stringResource(R.string.xray_uri_hc_interval),
                            value = vlessHcInterval,
                            onValueChange = onVlessHcIntervalChange,
                            placeholder = "30",
                            isError = vlessHcInterval.isNotEmpty() && vlessHcInterval.toIntOrNull() == null,
                            isModified = isEditMode && vlessHcInterval != initialVlessConfig.hcInterval,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                        )
                    }
                    SectionItem(position = ItemPosition.Bottom) {
                        TextFieldRow(
                            label = stringResource(R.string.xray_uri_hc_destination),
                            value = vlessHcDestination,
                            onValueChange = onVlessHcDestinationChange,
                            placeholder = "http://connectivitycheck.gstatic.com/generate_204",
                            isModified = isEditMode && vlessHcDestination != initialVlessConfig.hcDestination,
                            supportingText = stringResource(R.string.xray_uri_hc_destination_desc)
                        )
                    }
                }
            }
        }
    }
}
