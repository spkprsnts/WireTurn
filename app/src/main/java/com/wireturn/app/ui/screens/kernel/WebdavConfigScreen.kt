@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class,
)

package com.wireturn.app.ui.screens.kernel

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
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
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
import com.wireturn.app.data.kernel.WebdavBackend
import com.wireturn.app.data.kernel.WebdavConfig
import com.wireturn.app.data.kernel.WebdavTuningPreset
import com.wireturn.app.ui.AppDropdownMenu
import com.wireturn.app.ui.AppTopAppBar
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.LabelGroup
import com.wireturn.app.ui.IconTextButton
import com.wireturn.app.ui.ItemPosition
import com.wireturn.app.ui.LargeLeadingIcon
import com.wireturn.app.ui.QrCodeDialog
import com.wireturn.app.ui.RedactedOutput
import com.wireturn.app.ui.ScreenSubtitle
import com.wireturn.app.ui.SectionGroup
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.SelectionDialog
import com.wireturn.app.ui.ShareDropdownMenu
import com.wireturn.app.ui.StandardLeadingIcon
import com.wireturn.app.ui.SwitchRow
import com.wireturn.app.ui.TextFieldRow
import com.wireturn.app.ui.ValidatorUtils
import com.wireturn.app.ui.noFlingExpandConnection
import com.wireturn.app.ui.redact
import com.wireturn.app.ui.screens.QrScannerDialog
import com.wireturn.app.ui.showExclusiveToast
import kotlinx.coroutines.launch

@Composable
fun WebdavConfigScreen(
    isEditMode: Boolean = false,
    initialConfig: WebdavConfig = WebdavConfig(),
    profileName: String? = null,
    privacyMode: Boolean = false,
    onBack: () -> Unit,
    onSave: (WebdavConfig) -> Unit
) {
    val isPrivacyActive = privacyMode && isEditMode

    var config by remember(initialConfig) { mutableStateOf(initialConfig) }

    val isModified = config != initialConfig

    val showExitDialog = remember { mutableStateOf(false) }
    val showQrDialog = remember { mutableStateOf(false) }
    val showQrScanner = remember { mutableStateOf(false) }
    val showMenu = remember { mutableStateOf(false) }

    val showBackendsDialog = remember { mutableStateOf(false) }
    val showPresetDialog = remember { mutableStateOf(false) }
    val editingBackend = remember { mutableStateOf<WebdavBackend?>(null) }
    val isAddingBackend = remember { mutableStateOf(false) }
    val isBackendsModified = isEditMode && config.backends != initialConfig.backends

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
                        val parsed = WebdavConfig.parse(text)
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
                title = stringResource(R.string.kernel_webdav),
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
                                        val parsed = WebdavConfig.parse(text)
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
                SectionItem(position = ItemPosition.Top) {
                    TextFieldRow(
                        label = stringResource(R.string.webdav_url_label),
                        value = config.webdav.redact(isPrivacyActive),
                        onValueChange = { if (!isPrivacyActive) config = config.copy(webdav = it) },
                        readOnly = isPrivacyActive,
                        isError = config.webdav.isBlank(),
                        isModified = isEditMode && config.webdav != initialConfig.webdav,
                        privacyMode = isPrivacyActive,
                        placeholder = "https://dav.example.com",
                        supportingText = stringResource(R.string.webdav_url_desc),
                        singleLine = false,
                        minLines = 1,
                        maxLines = 5
                    )
                }
                SectionItem {
                    TextFieldRow(
                        label = stringResource(R.string.webdav_login_label),
                        value = config.login.redact(isPrivacyActive),
                        onValueChange = { if (!isPrivacyActive) config = config.copy(login = it) },
                        readOnly = isPrivacyActive,
                        isModified = isEditMode && config.login != initialConfig.login,
                        privacyMode = isPrivacyActive
                    )
                }
                SectionItem {
                    TextFieldRow(
                        label = stringResource(R.string.webdav_password_label),
                        value = config.password.redact(isPrivacyActive),
                        onValueChange = {
                            if (!isPrivacyActive) config = config.copy(password = it)
                        },
                        readOnly = isPrivacyActive,
                        isModified = isEditMode && config.password != initialConfig.password,
                        privacyMode = isPrivacyActive,
                        isSecret = true
                    )
                }
                SectionItem(
                    position = ItemPosition.Bottom,
                    onClick = {
                        val next = !config.encrypt
                        HapticUtil.perform(
                            context,
                            if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                        config = config.copy(encrypt = next)
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.webdav_encrypt),
                        checked = config.encrypt,
                        onCheckedChange = { config = config.copy(encrypt = it) },
                        supportingText = stringResource(R.string.webdav_encrypt_desc),
                        isModified = isEditMode && config.encrypt != initialConfig.encrypt
                    )
                }
            }

            SectionGroup {
                SectionItem(
                    position = ItemPosition.Single
                ) {
                    TextFieldRow(
                        label = stringResource(R.string.webdav_dns_label),
                        value = config.dns,
                        onValueChange = { config = config.copy(dns = it) },
                        placeholder = "1.1.1.1:53",
                        isError = config.dns.isNotEmpty() && !ValidatorUtils.isValidHostPort(config.dns),
                        supportingText = stringResource(R.string.webdav_dns_desc),
                        isModified = isEditMode && config.dns != initialConfig.dns
                    )
                }
            }

            // Additional backends
            SectionGroup(
                title = stringResource(R.string.webdav_backends_title),
                isModified = isBackendsModified
            ) {
                SectionItem(
                    chevron = true,
                    position = ItemPosition.Single,
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        showBackendsDialog.value = true
                    }
                ) {
                    if (config.backends.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            StandardLeadingIcon {
                                Icon(
                                    painter = painterResource(R.drawable.lan_24px),
                                    contentDescription = null
                                )
                            }
                            Text(
                                text = "${stringResource(R.string.webdav_backends_title)} (${config.backends.size})",
                                maxLines = 1
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LargeLeadingIcon {
                                Icon(
                                    painter = painterResource(R.drawable.lan_24px),
                                    contentDescription = null,
                                    modifier = Modifier.size(32.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = stringResource(R.string.webdav_backend_add),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            SectionGroup(title = stringResource(R.string.webdav_advanced_settings)) {
                // Fills in the fields below; the profile keeps only those (WebdavTuningPreset).
                SectionItem(
                    chevron = true,
                    position = ItemPosition.Top,
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        showPresetDialog.value = true
                    }
                ) {
                    LabelGroup(
                        label = stringResource(R.string.webdav_preset),
                        supportingText = config.tuningPreset()?.let { webdavPresetName(it) }
                            ?: stringResource(R.string.webdav_preset_custom)
                    )
                }
                SectionItem {
                    TextFieldRow(
                        label = stringResource(R.string.webdav_poll_min),
                        value = config.pollMin,
                        onValueChange = { config = config.copy(pollMin = it) },
                        isModified = isEditMode && config.pollMin != initialConfig.pollMin
                    )
                }
                SectionItem {
                    TextFieldRow(
                        label = stringResource(R.string.webdav_poll_max),
                        value = config.pollMax,
                        onValueChange = { config = config.copy(pollMax = it) },
                        isModified = isEditMode && config.pollMax != initialConfig.pollMax
                    )
                }
                SectionItem {
                    TextFieldRow(
                        label = stringResource(R.string.webdav_poll_idle),
                        value = config.pollIdle,
                        onValueChange = { config = config.copy(pollIdle = it) },
                        isModified = isEditMode && config.pollIdle != initialConfig.pollIdle
                    )
                }
                SectionItem {
                    TextFieldRow(
                        label = stringResource(R.string.webdav_timeout),
                        value = config.timeout,
                        onValueChange = { config = config.copy(timeout = it) },
                        isModified = isEditMode && config.timeout != initialConfig.timeout
                    )
                }
                SectionItem {
                    TextFieldRow(
                        label = stringResource(R.string.webdav_coalesce),
                        value = config.coalesce,
                        onValueChange = { config = config.copy(coalesce = it) },
                        isModified = isEditMode && config.coalesce != initialConfig.coalesce
                    )
                }
                SectionItem {
                    TextFieldRow(
                        label = stringResource(R.string.webdav_chunk_size),
                        value = config.chunkSize,
                        onValueChange = { config = config.copy(chunkSize = it) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isModified = isEditMode && config.chunkSize != initialConfig.chunkSize
                    )
                }
                SectionItem {
                    TextFieldRow(
                        label = stringResource(R.string.webdav_puts),
                        value = config.puts,
                        onValueChange = { config = config.copy(puts = it) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isModified = isEditMode && config.puts != initialConfig.puts
                    )
                }
                SectionItem {
                    TextFieldRow(
                        label = stringResource(R.string.webdav_read_min),
                        value = config.readMin,
                        onValueChange = { config = config.copy(readMin = it) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isModified = isEditMode && config.readMin != initialConfig.readMin
                    )
                }
                SectionItem {
                    TextFieldRow(
                        label = stringResource(R.string.webdav_read_max),
                        value = config.readMax,
                        onValueChange = { config = config.copy(readMax = it) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        isModified = isEditMode && config.readMax != initialConfig.readMax
                    )
                }
                SectionItem {
                    TextFieldRow(
                        label = stringResource(R.string.webdav_user_agent),
                        value = config.userAgent,
                        onValueChange = { config = config.copy(userAgent = it) },
                        placeholder = "Chrome",
                        supportingText = stringResource(R.string.webdav_user_agent_desc),
                        helpText = stringResource(R.string.webdav_user_agent_help),
                        isModified = isEditMode && config.userAgent != initialConfig.userAgent
                    )
                }
                SectionItem(
                    position = ItemPosition.Bottom,
                    onClick = {
                        val next = !config.tlsChrome
                        HapticUtil.perform(
                            context,
                            if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                        config = config.copy(tlsChrome = next)
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.webdav_tls_chrome),
                        checked = config.tlsChrome,
                        onCheckedChange = { config = config.copy(tlsChrome = it) },
                        supportingText = stringResource(R.string.webdav_tls_chrome_desc),
                        isModified = isEditMode && config.tlsChrome != initialConfig.tlsChrome
                    )
                }
            }
        }
    }

    if (showPresetDialog.value) {
        SelectionDialog(
            title = stringResource(R.string.webdav_preset),
            description = stringResource(R.string.webdav_preset_desc),
            items = WebdavTuningPreset.entries,
            isSelected = { it == config.tuningPreset() },
            onSelect = {
                config = config.withPreset(it)
                showPresetDialog.value = false
            },
            onDismiss = { showPresetDialog.value = false }
        ) { preset, _ ->
            LabelGroup(
                label = webdavPresetName(preset),
                supportingText = stringResource(
                    when (preset) {
                        WebdavTuningPreset.STANDARD -> R.string.webdav_preset_standard_desc
                        WebdavTuningPreset.SLOW_REQUESTS -> R.string.webdav_preset_slow_requests_desc
                        WebdavTuningPreset.THROTTLED -> R.string.webdav_preset_throttled_desc
                        WebdavTuningPreset.OWN_SERVER -> R.string.webdav_preset_own_server_desc
                    }
                ),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }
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
                val parsed = WebdavConfig.parse(result)
                if (parsed != null) {
                    config = parsed
                    context.showExclusiveToast(importSuccessMessage)
                } else {
                    context.showExclusiveToast(importErrorMessage)
                }
            }
        )
    }

    if (showBackendsDialog.value) {
        BackendsDialog(
            backends = config.backends,
            onAdd = {
                showBackendsDialog.value = false
                isAddingBackend.value = true
            },
            onEdit = { backend ->
                showBackendsDialog.value = false
                editingBackend.value = backend
            },
            onDelete = { backend ->
                config = config.copy(backends = config.backends - backend)
            },
            onDismiss = { showBackendsDialog.value = false }
        )
    }

    if (isAddingBackend.value || editingBackend.value != null) {
        val backendToEdit = editingBackend.value
        BackendEditDialog(
            backend = backendToEdit,
            isPrivacyActive = isPrivacyActive,
            onSave = { newBackend ->
                config = if (backendToEdit != null) {
                    config.copy(backends = config.backends.map { if (it == backendToEdit) newBackend else it })
                } else {
                    config.copy(backends = config.backends + newBackend)
                }
                editingBackend.value = null
                isAddingBackend.value = false
                showBackendsDialog.value = true
            },
            onDismiss = {
                editingBackend.value = null
                isAddingBackend.value = false
                showBackendsDialog.value = true
            }
        )
    }
}

@Composable
private fun webdavPresetName(preset: WebdavTuningPreset): String = stringResource(
    when (preset) {
        WebdavTuningPreset.STANDARD -> R.string.webdav_preset_standard
        WebdavTuningPreset.SLOW_REQUESTS -> R.string.webdav_preset_slow_requests
        WebdavTuningPreset.THROTTLED -> R.string.webdav_preset_throttled
        WebdavTuningPreset.OWN_SERVER -> R.string.webdav_preset_own_server
    }
)

@Composable
private fun BackendsDialog(
    backends: List<WebdavBackend>,
    onAdd: () -> Unit,
    onEdit: (WebdavBackend) -> Unit,
    onDelete: (WebdavBackend) -> Unit,
    onDismiss: () -> Unit
) {
    SelectionDialog(
        title = stringResource(R.string.webdav_backends_title),
        description = stringResource(R.string.webdav_backends_desc),
        items = backends,
        isSelected = { false },
        onSelect = onEdit,
        onDismiss = onDismiss,
        dismissOnSelect = false,
        footer = {
            // Start-aligned with the options' icons above it.
            IconTextButton(
                text = stringResource(R.string.webdav_backend_add),
                icon = R.drawable.add_24px,
                onClick = onAdd,
                modifier = Modifier.padding(start = 4.dp)
            )
        }
    ) { backend, _ ->
        Row(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StandardLeadingIcon {
                Icon(painter = painterResource(R.drawable.lan_24px), contentDescription = null)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = backend.label.ifBlank { WebdavConfig.formatHost(backend.url) },
                    maxLines = 1
                )
                Text(
                    text = backend.login,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            var showMenu by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { showMenu = true }) {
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
                        text = { Text(stringResource(R.string.webdav_backend_edit)) },
                        onClick = { showMenu = false; onEdit(backend) },
                        leadingIcon = { Icon(painterResource(R.drawable.edit_24px), null) }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.webdav_backend_delete)) },
                        onClick = { showMenu = false; onDelete(backend) },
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

@Composable
private fun BackendEditDialog(
    backend: WebdavBackend?,
    isPrivacyActive: Boolean,
    onSave: (WebdavBackend) -> Unit,
    onDismiss: () -> Unit
) {
    val labelState = rememberTextFieldState(backend?.label ?: "")
    val urlState = rememberTextFieldState(backend?.url ?: "")
    val loginState = rememberTextFieldState(backend?.login ?: "")
    val passwordState = rememberTextFieldState(backend?.password ?: "")
    val label = labelState.text.toString()
    val url = urlState.text.toString()
    val login = loginState.text.toString()
    val password = passwordState.text.toString()
    var passwordVisible by remember { mutableStateOf(false) }
    // Privacy mode: the real text stays in the state and is shown as blanks (like redact()),
    // with the field disabled so it can't be selected and copied.
    val privacyOutput = if (isPrivacyActive) RedactedOutput else null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (backend == null) stringResource(R.string.webdav_backend_add)
                else stringResource(R.string.webdav_backend_edit)
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    state = labelState,
                    label = { Text(stringResource(R.string.webdav_backend_label_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    lineLimits = TextFieldLineLimits.SingleLine
                )
                OutlinedTextField(
                    state = urlState,
                    enabled = !isPrivacyActive,
                    outputTransformation = privacyOutput,
                    label = { Text(stringResource(R.string.webdav_backend_url_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    isError = url.isBlank(),
                    lineLimits = TextFieldLineLimits.SingleLine,
                    placeholder = { Text("https://dav.example.com") }
                )
                OutlinedTextField(
                    state = loginState,
                    enabled = !isPrivacyActive,
                    outputTransformation = privacyOutput,
                    label = { Text(stringResource(R.string.webdav_login_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    isError = login.isBlank(),
                    lineLimits = TextFieldLineLimits.SingleLine
                )
                if (isPrivacyActive) {
                    OutlinedTextField(
                        state = passwordState,
                        enabled = false,
                        outputTransformation = RedactedOutput,
                        label = { Text(stringResource(R.string.webdav_password_label)) },
                        modifier = Modifier.fillMaxWidth(),
                        isError = password.isBlank(),
                        lineLimits = TextFieldLineLimits.SingleLine
                    )
                } else {
                    OutlinedSecureTextField(
                        state = passwordState,
                        label = { Text(stringResource(R.string.webdav_password_label)) },
                        modifier = Modifier.fillMaxWidth(),
                        isError = password.isBlank(),
                        textObfuscationMode = if (passwordVisible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    painter = painterResource(
                                        if (passwordVisible) R.drawable.visibility_24px
                                        else R.drawable.visibility_off_24px
                                    ),
                                    contentDescription = null
                                )
                            }
                        }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        WebdavBackend(
                            label = label,
                            url = url,
                            login = login,
                            password = password
                        )
                    )
                },
                enabled = url.isNotBlank() && login.isNotBlank() && password.isNotBlank()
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
