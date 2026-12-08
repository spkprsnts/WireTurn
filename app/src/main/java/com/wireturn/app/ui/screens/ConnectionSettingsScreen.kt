package com.wireturn.app.ui.screens

import android.content.Intent
import android.widget.Toast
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wireturn.app.R
import com.wireturn.app.data.ClientConfig
import com.wireturn.app.kernel.KernelRegistry
import com.wireturn.app.kernel.QwdttKernel
import com.wireturn.app.ui.AppTopAppBar
import com.wireturn.app.ui.ExpandableSection
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.ItemPosition
import com.wireturn.app.ui.LabelGroup
import com.wireturn.app.ui.SectionGroup
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.StandardLeadingIcon
import com.wireturn.app.ui.SwitchRow
import com.wireturn.app.ui.TextFieldRow
import com.wireturn.app.ui.ValidatorUtils
import com.wireturn.app.ui.activities.kernel.VkLoginActivity
import com.wireturn.app.ui.noFlingExpandConnection
import com.wireturn.app.ui.redact
import com.wireturn.app.ui.screens.kernel.MailruSignInSection
import com.wireturn.app.ui.screens.kernel.VkSignInItem

@Composable
fun ConnectionSettingsScreen(
    initialClientConfig: ClientConfig,
    privacyMode: Boolean,
    onBack: () -> Unit,
    onSave: (ClientConfig) -> Unit,
    onNavigateToXraySettings: () -> Unit,
    onNavigateToVpnSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    // Turnable states
    var listenAddr by remember { mutableStateOf(initialClientConfig.listenAddr) }
    var goDnsGo by remember { mutableStateOf(initialClientConfig.goDnsGo) }
    var useCustomCerts by remember { mutableStateOf(initialClientConfig.useCustomCerts) }

    // Default for olcRTC profiles that leave their own dns blank - WebDAV always uses its own
    // per-profile dns instead, never this one (see OlcrtcConfig.dns/WebdavConfig.dns).
    var dns by remember { mutableStateOf(initialClientConfig.dns) }

    // For FreeTurn/qWDTT/CSQTT/Turnable profiles that leave their VK calls blank, see
    // ClientConfig.withVkDefaults.
    var defaultVkCalls by remember { mutableStateOf(initialClientConfig.defaultVkCalls) }

    // For CSQTT account profiles that leave their token blank, see ClientConfig.withVkDefaults.
    var defaultVkToken by remember { mutableStateOf(initialClientConfig.defaultVkToken) }
    val vkLoginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        result.data?.getStringExtra(VkLoginActivity.EXTRA_TOKEN)?.let { defaultVkToken = it }
    }

    var hasTeamsCache by remember { mutableStateOf(QwdttKernel.hasTeamsCache(context)) }

    // SOCKS5-native kernel states (olcRTC, WebDAV, qWDTT)
    var clientSocks by remember { mutableStateOf(initialClientConfig.socksAddr) }
    var clientSocksAuth by remember { mutableStateOf(initialClientConfig.isSocksAuthEnabled) }
    var clientSocksUser by remember { mutableStateOf(initialClientConfig.socksUser) }
    var clientSocksPass by remember { mutableStateOf(initialClientConfig.socksPass) }

    val scrollState = rememberScrollState()

    val currentClientConfig = remember(
        listenAddr,
        clientSocks,
        clientSocksAuth,
        clientSocksUser,
        clientSocksPass,
        dns,
        goDnsGo,
        useCustomCerts,
        defaultVkCalls,
        defaultVkToken,
        initialClientConfig
    ) {
        initialClientConfig.copy(
            listenAddr = listenAddr,
            socksAddr = clientSocks,
            isSocksAuthEnabled = clientSocksAuth,
            socksUser = clientSocksUser,
            socksPass = clientSocksPass,
            dns = dns,
            goDnsGo = goDnsGo,
            useCustomCerts = useCustomCerts,
            defaultVkCalls = defaultVkCalls.trim(),
            defaultVkToken = defaultVkToken.trim()
        )
    }

    val isModified = remember(currentClientConfig, initialClientConfig) {
        currentClientConfig.listenAddr != initialClientConfig.listenAddr ||
                currentClientConfig.dns != initialClientConfig.dns ||
                currentClientConfig.defaultVkCalls != initialClientConfig.defaultVkCalls ||
                currentClientConfig.defaultVkToken != initialClientConfig.defaultVkToken ||
                currentClientConfig.goDnsGo != initialClientConfig.goDnsGo ||
                currentClientConfig.useCustomCerts != initialClientConfig.useCustomCerts ||
                currentClientConfig.socksAddr != initialClientConfig.socksAddr ||
                currentClientConfig.isSocksAuthEnabled != initialClientConfig.isSocksAuthEnabled ||
                currentClientConfig.socksUser != initialClientConfig.socksUser ||
                currentClientConfig.socksPass != initialClientConfig.socksPass
    }

    val showExitDialog = remember { mutableStateOf(false) }

    val handleBack = {
        if (isModified) {
            showExitDialog.value = true
        } else {
            onBack()
        }
    }

    BackHandler(enabled = isModified, onBack = handleBack)

    val showListenHelp = remember { mutableStateOf(false) }
    val showSocksHelp = remember { mutableStateOf(false) }

    val topAppBarState = rememberTopAppBarState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        state = topAppBarState,
        flingAnimationSpec = null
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
                    onSave(currentClientConfig)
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
        modifier = modifier.nestedScroll(scrollBehavior.noFlingExpandConnection()),
        topBar = {
            AppTopAppBar(
                title = stringResource(R.string.connection_settings_title),
                scrollBehavior = scrollBehavior,
                onBack = handleBack
            )
        },
        floatingActionButton = {
            AnimatedVisibility(
                visible = isModified,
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
                        onSave(currentClientConfig)
                    },
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    icon = { Icon(painterResource(R.drawable.save_24px), null) },
                    text = { Text(stringResource(R.string.btn_save)) }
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
            SectionGroup {
                SectionItem(
                    chevron = true,
                    position = ItemPosition.Top,
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        onNavigateToXraySettings()
                    }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StandardLeadingIcon {
                            Icon(
                                painter = painterResource(R.drawable.ic_xray_24px),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        LabelGroup(
                            label = stringResource(R.string.xray_settings_title),
                            supportingText = stringResource(R.string.xray_settings_desc),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                SectionItem(
                    chevron = true,
                    position = ItemPosition.Bottom,
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        onNavigateToVpnSettings()
                    }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StandardLeadingIcon {
                            Icon(
                                painter = painterResource(R.drawable.vpn_key_24px),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        LabelGroup(
                            label = stringResource(R.string.vpn_settings_title),
                            supportingText = stringResource(R.string.vpn_settings_desc),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            SectionGroup(title = stringResource(R.string.network_settings_title)) {
                SectionItem(
                    position = ItemPosition.Top,
                    onClick = {
                        goDnsGo = !goDnsGo
                        HapticUtil.perform(
                            context,
                            if (goDnsGo) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.go_internal_dns_title),
                        supportingText = stringResource(R.string.go_internal_dns_desc),
                        checked = goDnsGo,
                        onCheckedChange = { goDnsGo = it },
                        isModified = goDnsGo != initialClientConfig.goDnsGo,
                    )
                }

                SectionItem(
                    position = ItemPosition.Bottom,
                    onClick = {
                        useCustomCerts = !useCustomCerts
                        HapticUtil.perform(
                            context,
                            if (useCustomCerts) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.custom_certs_title),
                        supportingText = stringResource(R.string.custom_certs_desc),
                        helpText = stringResource(R.string.custom_certs_help),
                        checked = useCustomCerts,
                        onCheckedChange = { useCustomCerts = it },
                        isModified = useCustomCerts != initialClientConfig.useCustomCerts,
                    )
                }
            }

            // Local listen port (Turnable / FreeTurn / qWDTT - see the `listenAddr` comment above)
            SectionGroup(title = stringResource(R.string.settings_group_kernel_params)) {
                SectionItem(position = ItemPosition.Single) {
                    TextFieldRow(
                        label = stringResource(R.string.local_listen_address),
                        value = listenAddr.redact(privacyMode),
                        onValueChange = { if (!privacyMode) listenAddr = it },
                        placeholder = ClientConfig.DEFAULT_LISTEN_ADDR,
                        isError = !ValidatorUtils.isValidHostPort(listenAddr),
                        readOnly = privacyMode,
                        isModified = listenAddr != initialClientConfig.listenAddr,
                        onHelpClick = { showListenHelp.value = true },
                        privacyMode = privacyMode
                    )
                }
            }

            // SOCKS5-native kernels (olcRTC, WebDAV, qWDTT, OpenFlux - see KernelVariant.isSocks5Native)
            val kernelSupportsSocksAuth = initialClientConfig.kernelVariant.socks5SupportsAuth
            val clientSocksIsPublic = clientSocks.isNotEmpty() &&
                    ValidatorUtils.isValidHostPort(clientSocks) && !ValidatorUtils.isLoopbackHostPort(
                clientSocks
            )
            // Mirrors ClientConfig.socksNativeValidationError: OpenFlux can't authenticate at all,
            // so a public bind is never allowed for it, regardless of the auth toggle below.
            val clientSocksPublicNoAuthSupport = clientSocksIsPublic && !kernelSupportsSocksAuth
            val clientSocksPublicNeedsAuth =
                clientSocksIsPublic && kernelSupportsSocksAuth && !clientSocksAuth
            SectionGroup(title = stringResource(R.string.settings_group_kernel_socks5)) {
                SectionItem(position = ItemPosition.Top) {
                    TextFieldRow(
                        label = stringResource(R.string.socks5),
                        value = clientSocks.redact(privacyMode),
                        onValueChange = { if (!privacyMode) clientSocks = it },
                        placeholder = ClientConfig.DEFAULT_SOCKS_ADDR,
                        isError = (clientSocks.isNotEmpty() && !ValidatorUtils.isValidHostPort(
                            clientSocks
                        )) || clientSocksPublicNeedsAuth || clientSocksPublicNoAuthSupport,
                        supportingText = when {
                            clientSocksPublicNoAuthSupport -> stringResource(R.string.error_socks_public_no_auth_support)
                            clientSocksPublicNeedsAuth -> stringResource(R.string.error_socks_public_requires_auth)
                            else -> null
                        },
                        readOnly = privacyMode,
                        isModified = clientSocks != initialClientConfig.socksAddr,
                        onHelpClick = { showSocksHelp.value = true },
                        privacyMode = privacyMode
                    )
                }

                SectionItem {
                    // Blank is valid here (falls back to the OS resolver - see ClientConfig.dns's
                    // own doc comment) - only a non-empty value has to be a real host:port, same
                    // rule and isError-only treatment as clientSocks/listenAddr above. An
                    // unvalidated value used to be able to reach the kernel binary's -dns flag
                    // as-is and hard-crash the tunnel with an opaque Go dial error instead of
                    // failing here with a clear signal.
                    TextFieldRow(
                        label = stringResource(R.string.client_dns_label),
                        value = dns.redact(privacyMode),
                        onValueChange = { if (!privacyMode) dns = it },
                        placeholder = ClientConfig.DEFAULT_DNS,
                        isError = dns.isNotEmpty() && !ValidatorUtils.isValidHostPort(dns),
                        supportingText = stringResource(R.string.client_dns_desc),
                        readOnly = privacyMode,
                        isModified = dns != initialClientConfig.dns,
                        privacyMode = privacyMode
                    )
                }

                SectionItem(
                    position = if (clientSocksAuth) ItemPosition.Middle else ItemPosition.Bottom,
                    onClick = {
                        clientSocksAuth = !clientSocksAuth
                        HapticUtil.perform(
                            context,
                            if (clientSocksAuth) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.client_socks_auth),
                        supportingText = if (kernelSupportsSocksAuth) {
                            stringResource(R.string.client_socks_auth_desc)
                        } else {
                            stringResource(
                                R.string.client_socks_auth_not_supported_by_kernel,
                                stringResource(KernelRegistry.get(initialClientConfig.kernelVariant).displayNameRes)
                            )
                        },
                        checked = clientSocksAuth,
                        onCheckedChange = { clientSocksAuth = it },
                        isModified = clientSocksAuth != initialClientConfig.isSocksAuthEnabled,
                    )
                }

                ExpandableSection(visible = clientSocksAuth) {
                    SectionGroup {
                        SectionItem {
                            TextFieldRow(
                                label = stringResource(R.string.client_socks_user),
                                value = clientSocksUser.redact(privacyMode),
                                onValueChange = { if (!privacyMode) clientSocksUser = it },
                                placeholder = stringResource(R.string.proxy_user_placeholder),
                                isError = !ValidatorUtils.isValidProxyUser(clientSocksUser),
                                readOnly = privacyMode,
                                isModified = clientSocksUser != initialClientConfig.socksUser,
                                privacyMode = privacyMode
                            )
                        }
                        SectionItem(position = ItemPosition.Bottom) {
                            TextFieldRow(
                                label = stringResource(R.string.client_socks_pass),
                                value = clientSocksPass.redact(privacyMode),
                                onValueChange = { if (!privacyMode) clientSocksPass = it },
                                placeholder = stringResource(R.string.proxy_pass_placeholder),
                                isError = !ValidatorUtils.isValidProxyPass(clientSocksPass),
                                readOnly = privacyMode,
                                isModified = clientSocksPass != initialClientConfig.socksPass,
                                privacyMode = privacyMode,
                                isSecret = true
                            )
                        }
                    }
                }
            }

            SectionGroup(title = stringResource(R.string.default_vk_calls_title)) {
                SectionItem(position = ItemPosition.Top) {
                    TextFieldRow(
                        label = stringResource(R.string.default_vk_calls_label),
                        value = defaultVkCalls.redact(privacyMode),
                        onValueChange = { if (!privacyMode) defaultVkCalls = it },
                        readOnly = privacyMode,
                        isModified = defaultVkCalls.trim() != initialClientConfig.defaultVkCalls,
                        privacyMode = privacyMode,
                        singleLine = false,
                        minLines = 1,
                        maxLines = 4,
                        supportingText = stringResource(R.string.default_vk_calls_desc),
                        helpText = stringResource(R.string.default_vk_calls_help)
                    )
                }
                SectionItem(
                    position = if (privacyMode && !hasTeamsCache) ItemPosition.Bottom else ItemPosition.Middle
                ) {
                    TextFieldRow(
                        label = stringResource(R.string.default_vk_token_label),
                        value = defaultVkToken.redact(privacyMode),
                        onValueChange = { if (!privacyMode) defaultVkToken = it },
                        readOnly = privacyMode,
                        isModified = defaultVkToken.trim() != initialClientConfig.defaultVkToken,
                        privacyMode = privacyMode,
                        isSecret = true,
                        supportingText = stringResource(R.string.default_vk_token_desc)
                    )
                }
                // VK's OAuth page gives the token, as in a CSQTT profile.
                if (!privacyMode) SectionItem(
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        vkLoginLauncher.launch(Intent(context, VkLoginActivity::class.java))
                    }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StandardLeadingIcon {
                            Icon(
                                painter = painterResource(R.drawable.ic_vk),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        LabelGroup(
                            label = stringResource(R.string.csqtt_vk_token_get),
                            supportingText = stringResource(R.string.csqtt_vk_token_get_desc),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                // The WebViews' VK session for qWDTT's account mode and FreeTurn - one for every
                // profile, like Mail.ru's below. Applies at once, outside the screen's Save.
                if (!privacyMode) {
                    VkSignInItem(
                        signInDescription = stringResource(R.string.vk_signin_settings_desc),
                        position = if (hasTeamsCache) ItemPosition.Middle else ItemPosition.Bottom
                    )
                }
                // qWDTT's VK Teams creds, shared by every profile (QwdttKernel.clearTeamsCache).
                // Applies at once, outside the screen's Save.
                if (hasTeamsCache) SectionItem(
                    position = ItemPosition.Bottom,
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        if (QwdttKernel.clearTeamsCache(context)) {
                            hasTeamsCache = false
                            Toast.makeText(context, R.string.qwdtt_teams_cache_cleared, Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, R.string.error_stop_tunnel_first, Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StandardLeadingIcon {
                            Icon(
                                painter = painterResource(R.drawable.refresh_24px),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        LabelGroup(
                            label = stringResource(R.string.qwdtt_teams_cache_clear),
                            supportingText = stringResource(R.string.qwdtt_teams_cache_clear_desc),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // OpenFlux's mailru carrier - one sign-in for every profile, so it lives here too,
            // not only in a Mail.ru profile. Applies at once, outside the screen's Save.
            MailruSignInSection()
        }
    }

    if (showListenHelp.value) {
        AlertDialog(
            onDismissRequest = { showListenHelp.value = false },
            title = { Text(stringResource(R.string.local_listen_address)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.local_port_help_text),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = stringResource(R.string.local_port_help_secondary),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showListenHelp.value = false }) {
                    Text(stringResource(R.string.btn_close))
                }
            }
        )
    }

    if (showSocksHelp.value) {
        AlertDialog(
            onDismissRequest = { showSocksHelp.value = false },
            title = { Text(stringResource(R.string.socks5)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.client_socks_help_text),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = stringResource(R.string.client_socks_help_secondary),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showSocksHelp.value = false }) {
                    Text(stringResource(R.string.btn_close))
                }
            }
        )
    }
}
