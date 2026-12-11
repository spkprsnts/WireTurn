@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class
)

package com.wireturn.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.wireturn.app.ByeDpi
import com.wireturn.app.R
import com.wireturn.app.data.FragmentParams
import com.wireturn.app.data.NoiseParams
import com.wireturn.app.data.ServerResolveParams
import com.wireturn.app.data.XraySettings
import com.wireturn.app.domain.GeoRules
import com.wireturn.app.domain.RouteAction
import com.wireturn.app.domain.RoutingSettings
import com.wireturn.app.ui.AppTopAppBar
import com.wireturn.app.ui.ExpandableSection
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.ItemPosition
import com.wireturn.app.ui.LabelGroup
import com.wireturn.app.ui.activities.ByeDpiTestActivity
import com.wireturn.app.ui.activities.RoutingActivity
import com.wireturn.app.ui.PortInput
import com.wireturn.app.ui.SectionGroup
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.SliderRow
import com.wireturn.app.ui.StandardLeadingIcon
import com.wireturn.app.ui.SwitchRow
import com.wireturn.app.ui.TextFieldRow
import com.wireturn.app.ui.ValidatorUtils
import com.wireturn.app.ui.noFlingExpandConnection
import com.wireturn.app.ui.redact
import com.wireturn.app.ui.subscriptionLockNote
import com.wireturn.app.viewmodel.GeoAssetsState
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun XraySettingsScreen(
    initialXraySettings: XraySettings,
    privacyMode: Boolean,
    onBack: () -> Unit,
    onSave: (XraySettings) -> Unit,
    modifier: Modifier = Modifier,
    geoAssetsState: GeoAssetsState = GeoAssetsState.Idle,
    geoAssetsInstalled: Boolean = false,
    // The selected profile's subscription's settings in effect - a note on what it sets here.
    activeSubscriptionSettings: com.wireturn.app.data.ActiveSubscriptionSettings? = null,
    // The selected profile when it's a full Xray config - what its config sets instead.
    activeXrayConfigProfile: com.wireturn.app.data.kernel.ActiveXrayConfigProfile? = null,
    // Categories the last run's rules named but the installed geo files lack.
    missingGeo: com.wireturn.app.XrayServiceState.MissingGeo? = null,
    // The routing rules in effect (edited on their own screen).
    routing: RoutingSettings = RoutingSettings(),
    // The preset they are, if any.
    routingPresetLabel: String? = null
) {
    val context = LocalContext.current

    var xraySocks by remember { mutableStateOf(initialXraySettings.socksBindAddress) }
    var xrayHttp by remember { mutableStateOf(initialXraySettings.httpBindAddress) }
    var xrayAuth by remember { mutableStateOf(initialXraySettings.isProxyAuthEnabled) }
    var xrayUser by remember { mutableStateOf(initialXraySettings.proxyUser) }
    var xrayPass by remember { mutableStateOf(initialXraySettings.proxyPass) }

    var dns by remember { mutableStateOf(initialXraySettings.dns) }
    var fakeDns by remember { mutableStateOf(initialXraySettings.fakeDns) }
    var fragment by remember { mutableStateOf(initialXraySettings.fragment) }
    var fragmentPackets by remember { mutableStateOf(initialXraySettings.fragmentPackets) }
    var fragmentLength by remember { mutableStateOf(initialXraySettings.fragmentLength) }
    var fragmentDelay by remember { mutableStateOf(initialXraySettings.fragmentDelay) }
    var serverResolve by remember { mutableStateOf(initialXraySettings.serverResolve) }
    var serverResolveDoh by remember { mutableStateOf(initialXraySettings.serverResolveDoh) }
    var serverResolveIp by remember { mutableStateOf(initialXraySettings.serverResolveIp) }
    var noise by remember { mutableStateOf(initialXraySettings.noise) }
    var noisePackets by remember { mutableStateOf(initialXraySettings.noisePackets) }
    var dpiBypass by remember { mutableStateOf(initialXraySettings.dpiBypass) }
    var dpiBypassArgs by remember { mutableStateOf(initialXraySettings.dpiBypassArgs) }
    val pickByeDpiStrategy = rememberLauncherForActivityResult(ByeDpiTestActivity.PickStrategy) { args ->
        if (args != null) dpiBypassArgs = args
    }
    // An imported routing profile's DNS, set on the rules screen: saved there already.
    val openRouting = rememberLauncherForActivityResult(RoutingActivity.Open) { imported ->
        imported?.dns?.let { dns = it }
        imported?.fakeDns?.let { fakeDns = it }
    }
    var dpiBypassPort by remember { mutableStateOf(initialXraySettings.dpiBypassPort) }
    var pingConcurrency by remember {
        mutableIntStateOf(
            initialXraySettings.pingCheckConcurrency.coerceIn(
                1,
                XraySettings.MAX_PING_CHECK_CONCURRENCY
            )
        )
    }
    var reloadOnNetworkChange by remember { mutableStateOf(initialXraySettings.reloadOnNetworkChange) }

    val scrollState = rememberScrollState()

    val currentXraySettings = remember(
        xraySocks,
        xrayHttp,
        xrayAuth,
        xrayUser,
        xrayPass,
        dns,
        fakeDns,
        fragment,
        fragmentPackets,
        fragmentLength,
        fragmentDelay,
        serverResolve,
        serverResolveDoh,
        serverResolveIp,
        noise,
        noisePackets,
        dpiBypass,
        dpiBypassArgs,
        dpiBypassPort,
        pingConcurrency,
        reloadOnNetworkChange,
        initialXraySettings
    ) {
        initialXraySettings.copy(
            socksBindAddress = xraySocks,
            httpBindAddress = xrayHttp,
            isProxyAuthEnabled = xrayAuth,
            proxyUser = xrayUser,
            proxyPass = xrayPass,
            dns = dns,
            fakeDns = fakeDns,
            fragment = fragment,
            fragmentPackets = fragmentPackets,
            fragmentLength = fragmentLength,
            fragmentDelay = fragmentDelay,
            serverResolve = serverResolve,
            serverResolveDoh = serverResolveDoh,
            serverResolveIp = serverResolveIp,
            noise = noise,
            noisePackets = noisePackets,
            dpiBypass = dpiBypass,
            dpiBypassArgs = dpiBypassArgs,
            dpiBypassPort = dpiBypassPort,
            pingCheckConcurrency = pingConcurrency,
            reloadOnNetworkChange = reloadOnNetworkChange
        )
    }

    val isModified = remember(currentXraySettings, initialXraySettings) {
        currentXraySettings.socksBindAddress != initialXraySettings.socksBindAddress ||
                currentXraySettings.httpBindAddress != initialXraySettings.httpBindAddress ||
                currentXraySettings.isProxyAuthEnabled != initialXraySettings.isProxyAuthEnabled ||
                currentXraySettings.proxyUser != initialXraySettings.proxyUser ||
                currentXraySettings.proxyPass != initialXraySettings.proxyPass ||
                currentXraySettings.dns != initialXraySettings.dns ||
                currentXraySettings.fakeDns != initialXraySettings.fakeDns ||
                currentXraySettings.fragment != initialXraySettings.fragment ||
                currentXraySettings.fragmentPackets != initialXraySettings.fragmentPackets ||
                currentXraySettings.fragmentLength != initialXraySettings.fragmentLength ||
                currentXraySettings.fragmentDelay != initialXraySettings.fragmentDelay ||
                currentXraySettings.serverResolve != initialXraySettings.serverResolve ||
                currentXraySettings.serverResolveDoh != initialXraySettings.serverResolveDoh ||
                currentXraySettings.serverResolveIp != initialXraySettings.serverResolveIp ||
                currentXraySettings.noise != initialXraySettings.noise ||
                currentXraySettings.noisePackets != initialXraySettings.noisePackets ||
                currentXraySettings.dpiBypass != initialXraySettings.dpiBypass ||
                currentXraySettings.dpiBypassArgs != initialXraySettings.dpiBypassArgs ||
                currentXraySettings.dpiBypassPort != initialXraySettings.dpiBypassPort ||
                currentXraySettings.pingCheckConcurrency != initialXraySettings.pingCheckConcurrency ||
                currentXraySettings.reloadOnNetworkChange != initialXraySettings.reloadOnNetworkChange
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
                    onSave(currentXraySettings)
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
                title = stringResource(R.string.xray_settings_title),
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
                        onSave(currentXraySettings)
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
            // What the selected profile's subscription sets here: shown, not editable. The user's
            // own values stay in the state above and are what gets saved.
            val sub = activeSubscriptionSettings?.settings
            val shown = remember(currentXraySettings, sub) {
                sub?.applyTo(currentXraySettings) ?: currentXraySettings
            }
            // A profile's own Xray config wins over both: vless-client runs its routing, DNS and
            // fragmentation instead (see XrayService).
            val profileLock = activeXrayConfigProfile?.let {
                stringResource(R.string.xray_settings_profile_lock, it.profileName)
            }
            // A routing profile's DNS and FakeDNS, when it carries them.
            val dnsLock = profileLock?.takeIf { activeXrayConfigProfile.hasDns }
                ?: subscriptionLockNote(activeSubscriptionSettings) { it.effectiveRouting?.remoteDns != null }
            val fakeDnsLock =
                subscriptionLockNote(activeSubscriptionSettings) { it.effectiveRouting?.fakeDns != null }
            val reloadLock =
                subscriptionLockNote(activeSubscriptionSettings) { it.reloadOnNetworkChange != null }
            val fragmentLock = profileLock
                ?: subscriptionLockNote(activeSubscriptionSettings) { it.fragment != null }
            val fragmentParamsLock = profileLock ?: subscriptionLockNote(activeSubscriptionSettings) {
                it.fragmentPackets != null || it.fragmentLength != null || it.fragmentDelay != null
            }
            val serverResolveLock = profileLock
                ?: subscriptionLockNote(activeSubscriptionSettings) { it.serverResolve != null }
            val serverResolveParamsLock = profileLock ?: subscriptionLockNote(activeSubscriptionSettings) {
                it.serverResolveDoh != null || it.serverResolveIp != null
            }
            val noiseLock = profileLock
                ?: subscriptionLockNote(activeSubscriptionSettings) { it.noise != null }
            val noiseParamsLock = profileLock
                ?: subscriptionLockNote(activeSubscriptionSettings) { it.noisePackets != null }
            val dpiBypassLock =
                subscriptionLockNote(activeSubscriptionSettings) { it.dpiBypass != null }
            val dpiArgsLock =
                subscriptionLockNote(activeSubscriptionSettings) { it.dpiBypassArgs != null }
            SectionGroup(title = stringResource(R.string.xray_settings_group_connection)) {
                SectionItem(position = ItemPosition.Top) {
                    TextFieldRow(
                        label = stringResource(R.string.socks5),
                        value = xraySocks.redact(privacyMode),
                        onValueChange = { if (!privacyMode) xraySocks = it },
                        placeholder = XraySettings.DEFAULT_SOCKS_BIND_ADDRESS,
                        isError = !ValidatorUtils.isValidHostPort(xraySocks),
                        readOnly = privacyMode,
                        isModified = xraySocks != initialXraySettings.socksBindAddress,
                        privacyMode = privacyMode
                    )
                }

                SectionItem {
                    TextFieldRow(
                        label = stringResource(R.string.xray_http),
                        value = xrayHttp.redact(privacyMode),
                        onValueChange = { if (!privacyMode) xrayHttp = it },
                        placeholder = XraySettings.DEFAULT_HTTP_BIND_ADDRESS,
                        isError = xrayHttp.isNotEmpty() && !ValidatorUtils.isValidHostPort(xrayHttp),
                        readOnly = privacyMode,
                        isModified = xrayHttp != initialXraySettings.httpBindAddress,
                        privacyMode = privacyMode
                    )
                }

                SectionItem(
                    lockedBy = reloadLock,
                    onClick = {
                        reloadOnNetworkChange = !reloadOnNetworkChange
                        HapticUtil.perform(
                            context,
                            if (reloadOnNetworkChange) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.xray_settings_reload_on_network_change_label),
                        supportingText = stringResource(R.string.xray_settings_reload_on_network_change_desc),
                        checked = shown.reloadOnNetworkChange,
                        onCheckedChange = { reloadOnNetworkChange = it },
                        isModified = reloadOnNetworkChange != initialXraySettings.reloadOnNetworkChange
                    )
                }

                SectionItem(
                    position = if (xrayAuth) ItemPosition.Middle else ItemPosition.Bottom,
                    onClick = {
                        xrayAuth = !xrayAuth
                        HapticUtil.perform(
                            context,
                            if (xrayAuth) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.xray_proxy_auth),
                        supportingText = stringResource(R.string.xray_proxy_auth_desc),
                        checked = xrayAuth,
                        onCheckedChange = { xrayAuth = it },
                        isModified = xrayAuth != initialXraySettings.isProxyAuthEnabled,
                    )
                }

                ExpandableSection(visible = xrayAuth) {
                    SectionGroup {
                        SectionItem {
                            TextFieldRow(
                                label = stringResource(R.string.xray_proxy_user),
                                value = xrayUser.redact(privacyMode),
                                onValueChange = { if (!privacyMode) xrayUser = it },
                                placeholder = stringResource(R.string.proxy_user_placeholder),
                                isError = !ValidatorUtils.isValidProxyUser(xrayUser),
                                readOnly = privacyMode,
                                isModified = xrayUser != initialXraySettings.proxyUser,
                                privacyMode = privacyMode
                            )
                        }
                        SectionItem(position = ItemPosition.Bottom) {
                            TextFieldRow(
                                label = stringResource(R.string.xray_proxy_pass),
                                value = xrayPass.redact(privacyMode),
                                onValueChange = { if (!privacyMode) xrayPass = it },
                                placeholder = stringResource(R.string.proxy_pass_placeholder),
                                isError = !ValidatorUtils.isValidProxyPass(xrayPass),
                                readOnly = privacyMode,
                                isModified = xrayPass != initialXraySettings.proxyPass,
                                privacyMode = privacyMode,
                                isSecret = true
                            )
                        }
                    }
                }
            }

            SectionGroup(title = stringResource(R.string.xray_settings_group_dns)) {
                SectionItem(position = ItemPosition.Top, lockedBy = dnsLock) {
                    TextFieldRow(
                        label = stringResource(R.string.xray_settings_dns_label),
                        value = shown.dns.redact(privacyMode),
                        onValueChange = { if (!privacyMode) dns = it },
                        placeholder = XraySettings.DEFAULT_DNS,
                        supportingText = stringResource(R.string.xray_settings_dns_desc),
                        readOnly = privacyMode,
                        isModified = dns != initialXraySettings.dns,
                        privacyMode = privacyMode,
                        singleLine = false,
                        minLines = 1,
                        maxLines = 5
                    )
                }

                SectionItem(
                    position = ItemPosition.Middle,
                    lockedBy = fakeDnsLock,
                    onClick = {
                        fakeDns = !fakeDns
                        HapticUtil.perform(
                            context,
                            if (fakeDns) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.xray_settings_fakedns_label),
                        supportingText = stringResource(R.string.xray_settings_fakedns_desc),
                        helpText = stringResource(R.string.xray_settings_fakedns_help),
                        checked = shown.fakeDns,
                        onCheckedChange = { fakeDns = it },
                        isModified = fakeDns != initialXraySettings.fakeDns
                    )
                }

                // The server's own domain through DoH - against a resolver that swaps or blocks it.
                SectionItem(
                    position = if (shown.serverResolve) ItemPosition.Middle else ItemPosition.Bottom,
                    lockedBy = serverResolveLock,
                    onClick = {
                        serverResolve = !serverResolve
                        HapticUtil.perform(
                            context,
                            if (serverResolve) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.xray_settings_server_resolve_label),
                        supportingText = stringResource(R.string.xray_settings_server_resolve_desc),
                        checked = shown.serverResolve,
                        onCheckedChange = { serverResolve = it },
                        isModified = serverResolve != initialXraySettings.serverResolve
                    )
                }

                ExpandableSection(visible = shown.serverResolve) {
                    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                        SectionItem(position = ItemPosition.Middle, lockedBy = serverResolveParamsLock) {
                            TextFieldRow(
                                label = stringResource(R.string.xray_settings_server_resolve_doh_label),
                                value = shown.serverResolveDoh,
                                onValueChange = { serverResolveDoh = it.trim() },
                                placeholder = ServerResolveParams.DEFAULT_DOH,
                                isError = !ServerResolveParams.isValidDoh(shown.serverResolveDoh),
                                isModified = serverResolveDoh != initialXraySettings.serverResolveDoh,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                            )
                        }
                        SectionItem(position = ItemPosition.Bottom, lockedBy = serverResolveParamsLock) {
                            TextFieldRow(
                                label = stringResource(R.string.xray_settings_server_resolve_ip_label),
                                value = shown.serverResolveIp,
                                onValueChange = { serverResolveIp = it.trim() },
                                supportingText = stringResource(R.string.xray_settings_server_resolve_ip_desc),
                                isError = !ServerResolveParams.isValidIp(shown.serverResolveIp),
                                isModified = serverResolveIp != initialXraySettings.serverResolveIp
                            )
                        }
                    }
                }
            }

            // Categories the last run went without, while those geo files are still installed.
            val missingNow = missingGeo
                ?.takeIf { geoAssetsInstalled && it.geoVariant == initialXraySettings.geoVariant }
                ?.entries.orEmpty()
            // With a profile's config, its own rules instead; ByeDPI's rules only count while it runs.
            val routesNeedGeo = if (activeXrayConfigProfile != null) activeXrayConfigProfile.needsGeo
            else GeoRules.needsGeo(
                if (shown.dpiBypass) routing
                else routing.copy(rules = routing.rules.filter { it.action != RouteAction.DPI })
            )
            val geoNeeded =
                !geoAssetsInstalled && geoAssetsState !is GeoAssetsState.Downloading && routesNeedGeo
            SectionGroup(title = stringResource(R.string.xray_settings_group_routing)) {
                SectionItem(
                    chevron = true,
                    position = ItemPosition.Single,
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        openRouting.launch(Unit)
                    }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StandardLeadingIcon {
                            Icon(
                                painter = painterResource(R.drawable.route_24px),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        LabelGroup(
                            label = stringResource(R.string.routing_title),
                            // The geo files live on the rules screen: what's wrong with them said here too.
                            supportingText = when {
                                geoNeeded -> stringResource(R.string.routing_summary_geo_needed)
                                missingNow.isNotEmpty() -> stringResource(
                                    R.string.geo_missing_categories,
                                    missingNow.take(5).joinToString(", ") +
                                            if (missingNow.size > 5) ", …" else ""
                                )

                                activeXrayConfigProfile != null -> stringResource(
                                    R.string.routing_summary_profile,
                                    activeXrayConfigProfile.profileName
                                )

                                else -> routingPresetLabel ?: routingSummary(routing)
                            },
                            supportingColor = if (geoNeeded || missingNow.isNotEmpty()) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            SectionGroup(title = stringResource(R.string.xray_settings_group_dpi)) {
                SectionItem(
                    position = ItemPosition.Top,
                    lockedBy = fragmentLock,
                    onClick = {
                        fragment = !fragment
                        HapticUtil.perform(
                            context,
                            if (fragment) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.xray_settings_fragment_label),
                        supportingText = stringResource(R.string.xray_settings_fragment_desc),
                        checked = shown.fragment,
                        onCheckedChange = { fragment = it },
                        isModified = fragment != initialXraySettings.fragment
                    )
                }

                // Its parts, while it's on - Xray's fragment mask takes them as they are.
                ExpandableSection(visible = shown.fragment) {
                    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                        SectionItem(position = ItemPosition.Middle, lockedBy = fragmentParamsLock) {
                            TextFieldRow(
                                label = stringResource(R.string.xray_settings_fragment_packets_label),
                                value = shown.fragmentPackets,
                                onValueChange = { fragmentPackets = it.trim() },
                                placeholder = FragmentParams.DEFAULT_PACKETS,
                                supportingText = stringResource(R.string.xray_settings_fragment_packets_desc),
                                isError = !FragmentParams.isValidPackets(shown.fragmentPackets),
                                isModified = fragmentPackets != initialXraySettings.fragmentPackets
                            )
                        }
                        SectionItem(position = ItemPosition.Middle, lockedBy = fragmentParamsLock) {
                            TextFieldRow(
                                label = stringResource(R.string.xray_settings_fragment_length_label),
                                value = shown.fragmentLength,
                                onValueChange = { fragmentLength = it.trim() },
                                placeholder = FragmentParams.DEFAULT_LENGTH,
                                supportingText = stringResource(R.string.xray_settings_fragment_range_desc),
                                isError = !FragmentParams.isValidLength(shown.fragmentLength),
                                isModified = fragmentLength != initialXraySettings.fragmentLength
                            )
                        }
                        SectionItem(position = ItemPosition.Middle, lockedBy = fragmentParamsLock) {
                            TextFieldRow(
                                label = stringResource(R.string.xray_settings_fragment_delay_label),
                                value = shown.fragmentDelay,
                                onValueChange = { fragmentDelay = it.trim() },
                                placeholder = FragmentParams.DEFAULT_DELAY,
                                supportingText = stringResource(R.string.xray_settings_fragment_range_desc),
                                isError = !FragmentParams.isValidDelay(shown.fragmentDelay),
                                isModified = fragmentDelay != initialXraySettings.fragmentDelay
                            )
                        }
                    }
                }

                SectionItem(
                    position = ItemPosition.Middle,
                    lockedBy = noiseLock,
                    onClick = {
                        noise = !noise
                        HapticUtil.perform(
                            context,
                            if (noise) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.xray_settings_noise_label),
                        supportingText = stringResource(R.string.xray_settings_noise_desc),
                        checked = shown.noise,
                        onCheckedChange = { noise = it },
                        isModified = noise != initialXraySettings.noise
                    )
                }

                // Its packets, as Xray's noise items - JSON, as vless-client's -noise takes it.
                ExpandableSection(visible = shown.noise) {
                    SectionItem(position = ItemPosition.Middle, lockedBy = noiseParamsLock) {
                        TextFieldRow(
                            label = stringResource(R.string.xray_settings_noise_packets_label),
                            value = shown.noisePackets,
                            onValueChange = { noisePackets = it },
                            placeholder = NoiseParams.DEFAULT,
                            supportingText = stringResource(R.string.xray_settings_noise_packets_desc),
                            isError = NoiseParams.normalize(shown.noisePackets) == null,
                            isModified = noisePackets != initialXraySettings.noisePackets,
                            singleLine = false,
                            minLines = 1,
                            maxLines = 5
                        )
                    }
                }

                SectionItem(
                    position = if (shown.dpiBypass) ItemPosition.Middle else ItemPosition.Bottom,
                    lockedBy = dpiBypassLock,
                    onClick = {
                        dpiBypass = !dpiBypass
                        HapticUtil.perform(
                            context,
                            if (dpiBypass) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.xray_settings_byedpi_label),
                        supportingText = stringResource(R.string.xray_settings_byedpi_desc),
                        helpText = stringResource(R.string.xray_settings_byedpi_help),
                        checked = shown.dpiBypass,
                        onCheckedChange = { dpiBypass = it },
                        isModified = dpiBypass != initialXraySettings.dpiBypass
                    )
                }

                ExpandableSection(visible = shown.dpiBypass) {
                    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                        SectionItem(position = ItemPosition.Middle, lockedBy = dpiArgsLock) {
                            TextFieldRow(
                                label = stringResource(R.string.xray_settings_byedpi_args_label),
                                value = shown.dpiBypassArgs,
                                onValueChange = { dpiBypassArgs = it },
                                placeholder = ByeDpi.DEFAULT_ARGS,
                                supportingText = stringResource(R.string.xray_settings_byedpi_args_desc),
                                helpText = stringResource(R.string.xray_settings_byedpi_args_help),
                                isModified = dpiBypassArgs != initialXraySettings.dpiBypassArgs,
                                singleLine = false,
                                minLines = 1,
                                maxLines = 5
                            )
                        }
                        // A strategy for this network, found here instead of in ByeByeDPI: the one
                        // picked lands in the field above, unsaved.
                        SectionItem(
                            position = ItemPosition.Middle,
                            lockedBy = dpiArgsLock,
                            chevron = true,
                            onClick = {
                                HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                                pickByeDpiStrategy.launch(shown.dpiBypassArgs)
                            }
                        ) {
                            LabelGroup(
                                label = stringResource(R.string.byedpi_test_open),
                                supportingText = stringResource(R.string.byedpi_test_open_desc)
                            )
                        }
                        SectionItem(position = ItemPosition.Bottom) {
                            TextFieldRow(
                                label = stringResource(R.string.xray_settings_byedpi_port_label),
                                value = dpiBypassPort,
                                inputTransformation = PortInput,
                                onValueChange = { value ->
                                    dpiBypassPort = value.filter(Char::isDigit).take(5)
                                },
                                placeholder = stringResource(R.string.xray_settings_byedpi_port_placeholder),
                                supportingText = stringResource(R.string.xray_settings_byedpi_port_desc),
                                isError = dpiBypassPort.isNotEmpty() && !ByeDpi.isValidPort(
                                    dpiBypassPort
                                ),
                                isModified = dpiBypassPort != initialXraySettings.dpiBypassPort,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                            )
                        }
                    }
                }
            }

            SectionGroup(title = stringResource(R.string.xray_settings_group_ping_check)) {
                SectionItem(position = ItemPosition.Single) {
                    SliderRow(
                        label = stringResource(R.string.xray_settings_ping_concurrency_label),
                        supportingText = stringResource(R.string.xray_settings_ping_concurrency_desc),
                        value = pingConcurrency.toFloat(),
                        onValueChange = { pingConcurrency = it.roundToInt() },
                        valueRange = 1f..XraySettings.MAX_PING_CHECK_CONCURRENCY.toFloat(),
                        steps = XraySettings.MAX_PING_CHECK_CONCURRENCY - 2,
                        isModified = pingConcurrency != initialXraySettings.pingCheckConcurrency
                    )
                }
            }
        }
    }
}
