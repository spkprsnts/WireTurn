@file:OptIn(
    ExperimentalMaterial3ExpressiveApi::class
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
import androidx.compose.foundation.basicMarquee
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
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.wireturn.app.R
import com.wireturn.app.data.kernel.TurnableChoice
import com.wireturn.app.data.kernel.TurnableConfig
import com.wireturn.app.data.kernel.TurnablePlatform
import com.wireturn.app.data.kernel.TurnableRoute
import com.wireturn.app.data.kernel.TurnableServer
import com.wireturn.app.ui.AppDropdownMenu
import com.wireturn.app.ui.AppTopAppBar
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.IconTextButton
import com.wireturn.app.ui.ItemPosition
import com.wireturn.app.ui.LabelGroup
import com.wireturn.app.ui.LabeledButtonGroup
import com.wireturn.app.ui.LargeLeadingIcon
import com.wireturn.app.ui.ModifiedIndicator
import com.wireturn.app.ui.QrCodeDialog
import com.wireturn.app.ui.ScreenSubtitle
import com.wireturn.app.ui.SectionGroup
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.SelectionDialog
import com.wireturn.app.ui.ShareDropdownMenu
import com.wireturn.app.ui.SliderRow
import com.wireturn.app.ui.StandardLeadingIcon
import com.wireturn.app.ui.TextFieldRow
import com.wireturn.app.ui.ValidatorUtils
import com.wireturn.app.ui.noFlingExpandConnection
import com.wireturn.app.ui.redact
import com.wireturn.app.ui.screens.QrScannerDialog
import com.wireturn.app.ui.selectableButtonItem
import com.wireturn.app.ui.showExclusiveToast
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** A new profile's starting point: one server, reached as a VK Teams guest - no account needed. */
private val TEMPLATE_SERVER = TurnableServer(
    id = "main",
    cloak = "srtp",
    platforms = listOf(
        TurnablePlatform(id = TurnableConfig.PLATFORM_VKTEAMS, platform = TurnableConfig.PLATFORM_VKTEAMS)
            .withPeers(10)
    )
)

@Composable
fun TurnableConfigScreen(
    isEditMode: Boolean = false,
    initialConfig: TurnableConfig = TurnableConfig(),
    profileName: String? = null,
    privacyMode: Boolean = false,
    onBack: () -> Unit,
    onSave: (TurnableConfig) -> Unit
) {
    val isPrivacyActive = privacyMode && isEditMode
    // A profile from before Turnable 0.10 (or a new one) starts from the template: nothing of
    // the old one carries over, see TurnableConfig.isLegacy.
    val wasLegacy = initialConfig.isLegacy
    var config by remember(initialConfig) {
        mutableStateOf(
            if (initialConfig.servers.isEmpty()) TurnableConfig(
                uuid = initialConfig.uuid,
                servers = listOf(TEMPLATE_SERVER)
            ) else initialConfig
        )
    }
    val isModified = config != initialConfig

    val showRoutesDialog = remember { mutableStateOf(false) }
    val editingRoute = remember { mutableStateOf<TurnableRoute?>(null) }
    val isAddingRoute = remember { mutableStateOf(false) }
    val showChoiceDialog = remember { mutableStateOf(false) }
    // The server whose platforms are open, by index.
    val platformsOfServer = remember { mutableStateOf<Int?>(null) }
    // The platform being edited: server index, and the platform's index (-1 for a new one).
    val editingPlatform = remember { mutableStateOf<Pair<Int, Int>?>(null) }

    val showExitDialog = remember { mutableStateOf(false) }
    val showQrDialog = remember { mutableStateOf(false) }
    val showQrScanner = remember { mutableStateOf(false) }
    val showMenu = remember { mutableStateOf(false) }

    val handleBack = {
        if (isEditMode && isModified) showExitDialog.value = true else onBack()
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

    // A link or JSON in place of the config; the route and platform picked here stay where they still exist.
    fun import(text: String, quietIfBlank: Boolean = false) {
        val parsed = TurnableConfig.parse(text)
        if (parsed != null) {
            config = parsed.withLocalSettingsOf(config)
            context.showExclusiveToast(importSuccessMessage)
        } else if (!quietIfBlank || text.isNotBlank()) {
            context.showExclusiveToast(importErrorMessage)
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
        onResult = { uri ->
            uri?.let {
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        import(input.bufferedReader().use { r -> r.readText() })
                    }
                } catch (_: Exception) {
                    context.showExclusiveToast(importErrorMessage)
                }
            }
        }
    )

    // The link to share; Turnable's JSON if the link can't hold it (a malformed key).
    val shareText = remember(config) { runCatching { config.toUri() }.getOrElse { config.toJson() } }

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
                title = stringResource(R.string.kernel_turnable),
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
                                    Icon(painterResource(R.drawable.content_paste_24px), null)
                                },
                                onClick = {
                                    showImportMenu = false
                                    scope.launch {
                                        val text = clipboard.getClipEntry()?.clipData
                                            ?.getItemAt(0)?.text?.toString().orEmpty()
                                        import(text, quietIfBlank = true)
                                    }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.import_file)) },
                                leadingIcon = {
                                    Icon(painterResource(R.drawable.file_open_24px), null)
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
                                textToShare = shareText,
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
                                if (isEditMode) R.drawable.save_24px else R.drawable.arrow_forward_ios_24px
                            ),
                            contentDescription = null
                        )
                    },
                    text = {
                        Text(stringResource(if (isEditMode) R.string.btn_save else R.string.btn_next))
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

            if (wasLegacy) {
                SectionGroup {
                    SectionItem(position = ItemPosition.Single) {
                        LabelGroup(
                            label = stringResource(R.string.turnable_legacy_title),
                            supportingText = stringResource(R.string.turnable_legacy_desc)
                        )
                    }
                }
            }

            SectionGroup(
                title = stringResource(R.string.route_title),
                isModified = isEditMode && config.routes != initialConfig.routes
            ) {
                SectionItem(
                    chevron = true,
                    position = ItemPosition.Single,
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        showRoutesDialog.value = true
                    }
                ) {
                    val route = config.selectedRoute
                    if (route != null) {
                        RouteBlock(
                            route = route,
                            isModified = isEditMode && config.selectedRouteId != initialConfig.selectedRouteId
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LargeLeadingIcon {
                                Icon(
                                    painter = painterResource(R.drawable.route_24px),
                                    contentDescription = null,
                                    modifier = Modifier.size(32.dp),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = stringResource(R.string.route_add),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            SectionGroup(title = stringResource(R.string.connection_details)) {
                val usesVk = config.choices.any { it.platform.isVk }
                SectionItem(
                    position = ItemPosition.Top,
                    chevron = true,
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        showChoiceDialog.value = true
                    }
                ) {
                    val chosen = config.chosen
                    LabelGroup(
                        label = stringResource(R.string.turnable_platform_choice_label),
                        supportingText = chosen?.let { choiceLabel(it, config) }
                            ?: stringResource(R.string.turnable_platform_auto),
                        isModified = isEditMode && config.platformChoice != initialConfig.platformChoice
                    )
                }
                if (usesVk) {
                    VkSignInItem(signInDescription = stringResource(R.string.turnable_vk_signin_desc))
                }
                SectionItem {
                    val invalid = config.uuid.isNotBlank() && !ValidatorUtils.isValidUuid4(config.uuid)
                    TextFieldRow(
                        label = stringResource(R.string.user_uuid_label),
                        value = config.uuid.redact(isPrivacyActive),
                        onValueChange = { if (!isPrivacyActive) config = config.copy(uuid = it.trim()) },
                        readOnly = isPrivacyActive,
                        supportingText = stringResource(R.string.user_uuid_desc),
                        isModified = isEditMode && config.uuid != initialConfig.uuid,
                        isError = config.uuid.isBlank() || invalid,
                        privacyMode = isPrivacyActive
                    )
                }
                SectionItem(position = ItemPosition.Bottom) {
                    LabeledButtonGroup(
                        label = stringResource(R.string.connection_type_label),
                        supportingText = stringResource(R.string.connection_type_desc),
                        isModified = isEditMode && config.type != initialConfig.type
                    ) {
                        val types = listOf(TurnableConfig.TYPE_RELAY, TurnableConfig.TYPE_DIRECT)
                        types.forEachIndexed { index, t ->
                            selectableButtonItem(
                                selected = config.type == t,
                                onSelect = { config = config.copy(type = t) },
                                label = t.replaceFirstChar { it.uppercase() },
                                index = index,
                                count = types.size
                            )
                        }
                    }
                }
            }

            config.servers.forEachIndexed { index, server ->
                val initial = initialConfig.servers.find { it.id == server.id }
                fun update(s: TurnableServer) {
                    config = config.copy(servers = config.servers.toMutableList().also { it[index] = s })
                }
                ServerSection(
                    server = server,
                    initial = initial,
                    isEditMode = isEditMode,
                    isPrivacyActive = isPrivacyActive,
                    needsKey = config.type != TurnableConfig.TYPE_DIRECT,
                    canDelete = config.servers.size > 1,
                    onChange = ::update,
                    onOpenPlatforms = { platformsOfServer.value = index },
                    onDelete = {
                        config = config.copy(servers = config.servers.filterIndexed { i, _ -> i != index })
                    }
                )
            }
            IconTextButton(
                text = stringResource(R.string.turnable_server_add),
                icon = R.drawable.add_24px,
                onClick = {
                    val id = generateSequence(2) { it + 1 }.map { "server$it" }
                        .first { id -> config.servers.none { it.id == id } }
                    config = config.copy(servers = config.servers + TEMPLATE_SERVER.copy(id = id))
                }
            )
        }
    }

    if (showRoutesDialog.value) {
        RoutesDialog(
            config = config,
            onSelect = { routeId ->
                config = config.copy(selectedRouteId = routeId)
                showRoutesDialog.value = false
            },
            onAdd = {
                showRoutesDialog.value = false
                isAddingRoute.value = true
            },
            onEdit = { route ->
                showRoutesDialog.value = false
                editingRoute.value = route
            },
            onDelete = { route ->
                val newRoutes = config.routes.filter { it.id != route.id }
                config = config.copy(
                    routes = newRoutes,
                    selectedRouteId = if (config.selectedRouteId == route.id) {
                        newRoutes.firstOrNull()?.id.orEmpty()
                    } else config.selectedRouteId
                )
            },
            onDismiss = { showRoutesDialog.value = false }
        )
    }

    if (isAddingRoute.value || editingRoute.value != null) {
        val routeToEdit = editingRoute.value
        RouteEditDialog(
            route = routeToEdit,
            onSave = { newRoute ->
                config = if (routeToEdit != null) {
                    config.copy(
                        routes = config.routes.map { if (it.id == routeToEdit.id) newRoute else it },
                        selectedRouteId = if (config.selectedRouteId == routeToEdit.id) newRoute.id
                        else config.selectedRouteId
                    )
                } else {
                    config.copy(
                        routes = config.routes + newRoute,
                        selectedRouteId = if (config.routes.isEmpty()) newRoute.id else config.selectedRouteId
                    )
                }
                editingRoute.value = null
                isAddingRoute.value = false
                showRoutesDialog.value = true
            },
            onDismiss = {
                editingRoute.value = null
                isAddingRoute.value = false
                showRoutesDialog.value = true
            }
        )
    }

    if (showChoiceDialog.value) {
        // null: automatic.
        val items: List<TurnableChoice?> = listOf(null) + config.choices
        SelectionDialog(
            title = stringResource(R.string.turnable_platform_choice_label),
            description = stringResource(R.string.turnable_platform_choice_desc),
            items = items,
            isSelected = { it?.key.orEmpty() == (config.chosen?.key ?: "") },
            onSelect = { config = config.copy(platformChoice = it?.key.orEmpty()) },
            onDismiss = { showChoiceDialog.value = false }
        ) { choice, _ ->
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                StandardLeadingIcon {
                    Icon(
                        painter = painterResource(if (choice == null) R.drawable.route_24px else R.drawable.ic_vk),
                        contentDescription = null
                    )
                }
                LabelGroup(
                    label = choice?.let { choiceLabel(it, config) }
                        ?: stringResource(R.string.turnable_platform_auto),
                    supportingText = if (choice == null) stringResource(R.string.turnable_platform_auto_desc)
                    else stringResource(R.string.turnable_priority_value, choice.platform.priority),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    platformsOfServer.value?.let { serverIndex ->
        val server = config.servers.getOrNull(serverIndex)
        if (server == null) {
            platformsOfServer.value = null
        } else {
            PlatformsDialog(
                server = server,
                onAdd = {
                    platformsOfServer.value = null
                    editingPlatform.value = serverIndex to -1
                },
                onEdit = { i ->
                    platformsOfServer.value = null
                    editingPlatform.value = serverIndex to i
                },
                onDelete = { i ->
                    val s = server.copy(platforms = server.platforms.filterIndexed { j, _ -> j != i })
                    config = config.copy(
                        servers = config.servers.toMutableList().also { it[serverIndex] = s }
                    ).let { c ->
                        c.copy(platformChoice = c.platformChoice.takeIf { key -> c.choices.any { it.key == key } }.orEmpty())
                    }
                },
                onDismiss = { platformsOfServer.value = null }
            )
        }
    }

    editingPlatform.value?.let { (serverIndex, platformIndex) ->
        val server = config.servers.getOrNull(serverIndex)
        val reopen = {
            editingPlatform.value = null
            platformsOfServer.value = serverIndex
        }
        if (server == null) {
            editingPlatform.value = null
        } else {
            PlatformEditDialog(
                platform = server.platforms.getOrNull(platformIndex),
                takenIds = server.platforms.filterIndexed { j, _ -> j != platformIndex }.map { it.id },
                onSave = { p ->
                    val old = server.platforms.getOrNull(platformIndex)
                    val platforms = if (old == null) server.platforms + p
                    else server.platforms.toMutableList().also { it[platformIndex] = p }
                    val oldKey = old?.let { "${server.id}/${it.id}" }
                    config = config.copy(
                        servers = config.servers.toMutableList()
                            .also { it[serverIndex] = server.copy(platforms = platforms) },
                        // A renamed platform stays picked.
                        platformChoice = if (oldKey != null && config.platformChoice == oldKey) {
                            "${server.id}/${p.id}"
                        } else config.platformChoice
                    )
                    reopen()
                },
                onDismiss = reopen
            )
        }
    }

    if (showQrDialog.value) {
        QrCodeDialog(text = shareText, onDismiss = { showQrDialog.value = false })
    }

    if (showQrScanner.value) {
        QrScannerDialog(
            title = stringResource(R.string.qr_import),
            message = stringResource(R.string.qr_scan_desc),
            onDismiss = { showQrScanner.value = false },
            onResult = { result: String -> import(result) }
        )
    }
}

/** "VK Teams" - with the server's ID too where the config has more than one. */
private fun choiceLabel(choice: TurnableChoice, config: TurnableConfig): String =
    if (config.servers.size > 1) "${choice.platform.displayName} · ${choice.server.id}"
    else choice.platform.displayName

@Composable
private fun ServerSection(
    server: TurnableServer,
    initial: TurnableServer?,
    isEditMode: Boolean,
    isPrivacyActive: Boolean,
    needsKey: Boolean,
    canDelete: Boolean,
    onChange: (TurnableServer) -> Unit,
    onOpenPlatforms: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    SectionGroup(
        title = stringResource(R.string.turnable_server_title, server.id),
        isModified = isEditMode && server != initial
    ) {
        SectionItem(position = ItemPosition.Top) {
            TextFieldRow(
                label = stringResource(R.string.gateway_label),
                value = server.gateway.redact(isPrivacyActive),
                onValueChange = { if (!isPrivacyActive) onChange(server.copy(gateway = it.trim())) },
                readOnly = isPrivacyActive,
                supportingText = stringResource(R.string.gateway_desc),
                isModified = isEditMode && server.gateway != initial?.gateway,
                isError = !ValidatorUtils.isValidHostPort(server.gateway),
                privacyMode = isPrivacyActive,
                placeholder = "203.0.113.10:56000"
            )
        }
        if (needsKey) {
            SectionItem {
                TextFieldRow(
                    label = stringResource(R.string.pub_key_label),
                    value = server.pubKey.redact(isPrivacyActive),
                    onValueChange = { if (!isPrivacyActive) onChange(server.copy(pubKey = it.trim())) },
                    readOnly = isPrivacyActive,
                    supportingText = stringResource(R.string.pub_key_desc),
                    isModified = isEditMode && server.pubKey != initial?.pubKey,
                    isError = server.pubKey.isBlank(),
                    privacyMode = isPrivacyActive,
                    singleLine = false,
                    minLines = 1,
                    maxLines = 5
                )
            }
        }
        SectionItem(
            chevron = true,
            onClick = {
                HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                onOpenPlatforms()
            }
        ) {
            val names = TurnableConfig.dataPlatforms(server).joinToString(", ") { it.displayName }
            LabelGroup(
                label = stringResource(R.string.turnable_platforms_label),
                supportingText = names.ifBlank { stringResource(R.string.turnable_platform_add) },
                isModified = isEditMode && server.platforms != initial?.platforms
            )
        }
        SectionItem {
            LabeledButtonGroup(
                label = stringResource(R.string.turnable_cloak_label),
                supportingText = stringResource(R.string.turnable_cloak_desc),
                isModified = isEditMode && server.cloakName != initial?.cloakName
            ) {
                TurnableConfig.CLOAKS.forEachIndexed { index, cloak ->
                    selectableButtonItem(
                        selected = server.cloakName == cloak,
                        onSelect = { onChange(server.copy(cloak = if (cloak == "none") "" else cloak)) },
                        label = cloak.uppercase(),
                        index = index,
                        count = TurnableConfig.CLOAKS.size
                    )
                }
            }
        }
        SectionItem(position = if (canDelete) ItemPosition.Middle else ItemPosition.Bottom) {
            TextFieldRow(
                label = stringResource(R.string.turnable_retries_label),
                value = server.retries.toString(),
                onValueChange = { text ->
                    text.trim().toIntOrNull()?.takeIf { it >= -1 }?.let { onChange(server.copy(retries = it)) }
                },
                supportingText = stringResource(R.string.turnable_retries_desc),
                isModified = isEditMode && server.retries != initial?.retries,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
            )
        }
        if (canDelete) {
            SectionItem(position = ItemPosition.Bottom, onClick = onDelete) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StandardLeadingIcon {
                        Icon(
                            painter = painterResource(R.drawable.delete_24px),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                    Text(
                        text = stringResource(R.string.turnable_server_delete),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun RouteSummary(route: TurnableRoute, color: Color = Color.Unspecified) {
    Text(
        text = route.socket.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = color.takeOrElse { LocalContentColor.current },
        maxLines = 1
    )
}

private fun routeIcon(route: TurnableRoute): Int = when (route.socket.lowercase()) {
    TurnableRoute.SOCKET_TCP -> R.drawable.compare_arrows_24px
    TurnableRoute.SOCKET_UDP -> R.drawable.arrow_forward_24px
    else -> R.drawable.route_24px
}

@Composable
private fun RouteBlock(route: TurnableRoute, isModified: Boolean) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        LargeLeadingIcon {
            Icon(
                painter = painterResource(routeIcon(route)),
                contentDescription = null,
                modifier = Modifier.size(32.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = route.displayName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    modifier = Modifier
                        .basicMarquee()
                        .weight(1f, fill = false)
                )
                ModifiedIndicator(isModified)
            }
            RouteSummary(route = route)
        }
    }
}

/** A list item's ⋮ menu: edit and delete. */
@Composable
private fun EditDeleteMenu(editLabel: String, deleteLabel: String, onEdit: () -> Unit, onDelete: () -> Unit) {
    var showMenu by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { showMenu = true }) {
            Icon(
                painter = painterResource(R.drawable.more_vert_24px),
                contentDescription = stringResource(R.string.profile_actions)
            )
        }
        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
            DropdownMenuItem(
                text = { Text(editLabel) },
                onClick = { showMenu = false; onEdit() },
                leadingIcon = { Icon(painterResource(R.drawable.edit_24px), null) }
            )
            DropdownMenuItem(
                text = { Text(deleteLabel) },
                onClick = { showMenu = false; onDelete() },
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

@Composable
private fun RoutesDialog(
    config: TurnableConfig,
    onSelect: (String) -> Unit,
    onAdd: () -> Unit,
    onEdit: (TurnableRoute) -> Unit,
    onDelete: (TurnableRoute) -> Unit,
    onDismiss: () -> Unit
) {
    SelectionDialog(
        title = stringResource(R.string.route_title),
        items = config.routes,
        isSelected = { it.id == config.selectedRoute?.id },
        onSelect = { onSelect(it.id) },
        onDismiss = onDismiss,
        dismissOnSelect = false,
        footer = {
            IconTextButton(
                text = stringResource(R.string.route_add),
                icon = R.drawable.add_24px,
                onClick = onAdd,
                modifier = Modifier.padding(start = 4.dp)
            )
        }
    ) { route, _ ->
        Row(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StandardLeadingIcon {
                Icon(painter = painterResource(routeIcon(route)), contentDescription = null)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(text = route.displayName, maxLines = 1)
                RouteSummary(route = route)
            }
            EditDeleteMenu(
                editLabel = stringResource(R.string.route_edit),
                deleteLabel = stringResource(R.string.route_delete),
                onEdit = { onEdit(route) },
                onDelete = { onDelete(route) }
            )
        }
    }
}

@Composable
private fun RouteEditDialog(
    route: TurnableRoute?,
    onSave: (TurnableRoute) -> Unit,
    onDismiss: () -> Unit
) {
    val idState = rememberTextFieldState(route?.id ?: "")
    val nameState = rememberTextFieldState(route?.name ?: "")
    val id = idState.text.toString().trim()
    val name = nameState.text.toString()
    var socket by remember { mutableStateOf(route?.socket ?: TurnableRoute.SOCKET_UDP) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (route == null) R.string.route_add else R.string.route_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedTextField(
                    state = nameState,
                    label = { Text(stringResource(R.string.route_name_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    lineLimits = TextFieldLineLimits.SingleLine
                )
                OutlinedTextField(
                    state = idState,
                    label = { Text(stringResource(R.string.route_id_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    isError = id.isBlank(),
                    lineLimits = TextFieldLineLimits.SingleLine
                )
                SectionGroup(title = stringResource(R.string.route_socket_label)) {
                    LabeledButtonGroup {
                        val options = listOf(TurnableRoute.SOCKET_TCP, TurnableRoute.SOCKET_UDP)
                        options.forEachIndexed { index, s ->
                            selectableButtonItem(
                                selected = socket == s,
                                onSelect = { socket = s },
                                label = s.uppercase(),
                                index = index,
                                count = options.size
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        (route ?: TurnableRoute()).copy(id = id, name = name.trim(), socket = socket)
                    )
                },
                enabled = id.isNotBlank()
            ) {
                Text(stringResource(R.string.btn_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

@Composable
private fun PlatformsDialog(
    server: TurnableServer,
    onAdd: () -> Unit,
    onEdit: (Int) -> Unit,
    onDelete: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    SelectionDialog(
        title = stringResource(R.string.turnable_platforms_label),
        items = server.platforms.indices.toList(),
        isSelected = { false },
        onSelect = { onEdit(it) },
        onDismiss = onDismiss,
        dismissOnSelect = false,
        footer = {
            IconTextButton(
                text = stringResource(R.string.turnable_platform_add),
                icon = R.drawable.add_24px,
                onClick = onAdd,
                modifier = Modifier.padding(start = 4.dp)
            )
        }
    ) { index, _ ->
        val p = server.platforms[index]
        Row(
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StandardLeadingIcon {
                Icon(
                    painter = painterResource(R.drawable.ic_vk),
                    contentDescription = null
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(text = p.displayName, maxLines = 1)
                Text(
                    text = listOfNotNull(
                        TurnableConfig.platformDisplayName(p.platform),
                        stringResource(R.string.turnable_peers_value, p.peers.coerceAtLeast(1)),
                        stringResource(R.string.turnable_priority_value, p.priority)
                    ).joinToString(" • "),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1
                )
            }
            EditDeleteMenu(
                editLabel = stringResource(R.string.turnable_platform_edit),
                deleteLabel = stringResource(R.string.turnable_platform_delete),
                onEdit = { onEdit(index) },
                onDelete = { onDelete(index) }
            )
        }
    }
}

@Composable
private fun PlatformEditDialog(
    platform: TurnablePlatform?,
    takenIds: List<String>,
    onSave: (TurnablePlatform) -> Unit,
    onDismiss: () -> Unit
) {
    val start = platform ?: TurnablePlatform(platform = TurnableConfig.PLATFORM_VKTEAMS).withPeers(10)
    var kind by remember { mutableStateOf(start.platform) }
    val idState = rememberTextFieldState(platform?.id ?: kind)
    val nameState = rememberTextFieldState(start.name)
    val priorityState = rememberTextFieldState(start.priority.toString())
    var peers by remember { mutableStateOf(start.peers.coerceIn(1, MAX_PEERS)) }
    val id = idState.text.toString().trim()
    val priority = priorityState.text.toString().trim().toIntOrNull()
    val idTaken = id in takenIds

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (platform == null) R.string.turnable_platform_add else R.string.turnable_platform_edit))
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                SectionGroup(title = stringResource(R.string.turnable_platform_type_label)) {
                    LabeledButtonGroup {
                        TurnableConfig.PLATFORMS.forEachIndexed { index, p ->
                            selectableButtonItem(
                                selected = kind == p,
                                onSelect = { kind = p },
                                label = TurnableConfig.platformDisplayName(p),
                                index = index,
                                count = TurnableConfig.PLATFORMS.size
                            )
                        }
                    }
                }
                OutlinedTextField(
                    state = nameState,
                    label = { Text(stringResource(R.string.turnable_platform_name_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    lineLimits = TextFieldLineLimits.SingleLine
                )
                OutlinedTextField(
                    state = idState,
                    label = { Text(stringResource(R.string.turnable_platform_id_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    isError = id.isBlank() || idTaken,
                    lineLimits = TextFieldLineLimits.SingleLine
                )
                OutlinedTextField(
                    state = priorityState,
                    label = { Text(stringResource(R.string.turnable_priority_label)) },
                    modifier = Modifier.fillMaxWidth(),
                    isError = priority == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    lineLimits = TextFieldLineLimits.SingleLine
                )
                SliderRow(
                    label = stringResource(R.string.peers_label),
                    value = peers.toFloat(),
                    onValueChange = { peers = it.roundToInt() },
                    valueRange = 1f..MAX_PEERS.toFloat(),
                    steps = MAX_PEERS - 2,
                    supportingText = stringResource(R.string.peers_desc)
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val base = if (kind == start.platform) start else start.withPlatform(kind)
                    onSave(
                        base.copy(id = id, name = nameState.text.toString().trim(), priority = priority ?: 0)
                            .withPeers(peers)
                    )
                },
                enabled = id.isNotBlank() && !idTaken && priority != null
            ) {
                Text(stringResource(R.string.btn_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        }
    )
}

// VK's two TURN servers take 10 connections per IP each (docs/REFERENCE.md).
private const val MAX_PEERS = 20
