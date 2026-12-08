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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.wireturn.app.ByeDpi
import com.wireturn.app.R
import com.wireturn.app.data.FragmentParams
import com.wireturn.app.data.NoiseParams
import com.wireturn.app.data.ServerResolveParams
import com.wireturn.app.data.XraySettings
import com.wireturn.app.domain.GeoResourceSet
import com.wireturn.app.domain.GeoRules
import com.wireturn.app.domain.RoutingProfile
import com.wireturn.app.domain.ProviderLinkLoader
import com.wireturn.app.ui.AppTopAppBar
import com.wireturn.app.ui.ExpandableSection
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.IconTextButton
import com.wireturn.app.ui.ItemPosition
import com.wireturn.app.ui.LabelGroup
import com.wireturn.app.ui.activities.ByeDpiTestActivity
import com.wireturn.app.ui.PortInput
import com.wireturn.app.ui.SectionGroup
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.SelectionDialog
import com.wireturn.app.ui.SliderRow
import com.wireturn.app.ui.StandardLeadingIcon
import com.wireturn.app.ui.SupportingText
import com.wireturn.app.ui.SwitchRow
import com.wireturn.app.ui.TextFieldRow
import com.wireturn.app.ui.ValidatorUtils
import com.wireturn.app.ui.noFlingExpandConnection
import com.wireturn.app.ui.redact
import com.wireturn.app.ui.subscriptionLockNote
import com.wireturn.app.viewmodel.GeoAssetsState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt

@Composable
fun XraySettingsScreen(
    initialXraySettings: XraySettings,
    privacyMode: Boolean,
    onBack: () -> Unit,
    onSave: (XraySettings) -> Unit,
    modifier: Modifier = Modifier,
    geoAssetsState: GeoAssetsState = GeoAssetsState.Idle,
    geoAssetsProgress: Int = 0,
    geoAssetsInstalled: Boolean = false,
    geoAssetsInstalledAt: Long = 0L,
    onDownloadGeoAssets: (GeoResourceSet) -> Unit = {},
    onCancelGeoAssetsDownload: () -> Unit = {},
    onDeleteGeoAssets: () -> Unit = {},
    customGeoSources: List<GeoResourceSet> = emptyList(),
    onSaveCustomGeoSource: (GeoResourceSet) -> Unit = {},
    onDeleteCustomGeoSource: (String) -> Unit = {},
    // The selected profile's subscription's settings in effect - a note on what it sets here.
    activeSubscriptionSettings: com.wireturn.app.data.ActiveSubscriptionSettings? = null,
    // The selected profile when it's a full Xray config - what its config sets instead.
    activeXrayConfigProfile: com.wireturn.app.data.kernel.ActiveXrayConfigProfile? = null,
    // Categories the last run's rules named but the installed geo files lack.
    missingGeo: com.wireturn.app.XrayServiceState.MissingGeo? = null
) {
    val context = LocalContext.current

    var xraySocks by remember { mutableStateOf(initialXraySettings.socksBindAddress) }
    var xrayHttp by remember { mutableStateOf(initialXraySettings.httpBindAddress) }
    var xrayAuth by remember { mutableStateOf(initialXraySettings.isProxyAuthEnabled) }
    var xrayUser by remember { mutableStateOf(initialXraySettings.proxyUser) }
    var xrayPass by remember { mutableStateOf(initialXraySettings.proxyPass) }

    var dns by remember { mutableStateOf(initialXraySettings.dns) }
    var routeDirect by remember { mutableStateOf(initialXraySettings.routeDirect) }
    var routeBlock by remember { mutableStateOf(initialXraySettings.routeBlock) }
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
    var dpiBypassRoute by remember { mutableStateOf(initialXraySettings.dpiBypassRoute) }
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

    val showGeoDialog = remember { mutableStateOf(false) }
    val showRoutingPresets = remember { mutableStateOf(false) }
    val showRoutingImport = remember { mutableStateOf(false) }
    val showGeoSourceEditor = remember { mutableStateOf(false) }
    // Null while adding a new source.
    val editedGeoSource = remember { mutableStateOf<GeoResourceSet?>(null) }
    val showDeleteGeoConfirm = remember { mutableStateOf(false) }

    // Null: a custom source that was removed from the list after its files were downloaded.
    val installedVariant = GeoResourceSet.find(initialXraySettings.geoVariant, customGeoSources)
    // While a download is in flight, reflect its target rather than the (possibly stale, or
    // just-deleted) previously installed variant - otherwise the label lies about what's
    // actually happening (e.g. still saying "v2fly" while RunetFreedom is being fetched).
    val displayedVariant =
        (geoAssetsState as? GeoAssetsState.Downloading)?.takeIf { it.asUsersSet }?.variant ?: installedVariant
    val installedVariantLabel = geoVariantLabel(displayedVariant)
    val geoDateFormat =
        remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    val geoStatusText = when {
        geoAssetsState is GeoAssetsState.Downloading -> stringResource(R.string.geo_resources_downloading)
        geoAssetsInstalled -> stringResource(
            R.string.geo_resources_updated_at,
            geoDateFormat.format(Date(geoAssetsInstalledAt))
        )

        else -> stringResource(R.string.geo_resources_not_downloaded)
    }

    val scrollState = rememberScrollState()

    val currentXraySettings = remember(
        xraySocks,
        xrayHttp,
        xrayAuth,
        xrayUser,
        xrayPass,
        dns,
        routeDirect,
        routeBlock,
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
        dpiBypassRoute,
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
            routeDirect = routeDirect,
            routeBlock = routeBlock,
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
            dpiBypassRoute = dpiBypassRoute,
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
                currentXraySettings.routeDirect != initialXraySettings.routeDirect ||
                currentXraySettings.routeBlock != initialXraySettings.routeBlock ||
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
                currentXraySettings.dpiBypassRoute != initialXraySettings.dpiBypassRoute ||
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
            // Routing off, or a routing profile: the routes (and the presets/import that write
            // them); the profile's DNS and FakeDNS only when it carries them.
            val routingLock = profileLock ?: subscriptionLockNote(activeSubscriptionSettings) {
                it.routingEnabled == false || it.effectiveRouting != null
            }
            val dnsLock = profileLock?.takeIf { activeXrayConfigProfile.hasDns }
                ?: subscriptionLockNote(activeSubscriptionSettings) { it.effectiveRouting?.remoteDnsIp != null }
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
            val dpiRouteLock =
                subscriptionLockNote(activeSubscriptionSettings) { it.dpiBypassRoute != null }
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

            // Categories the last run went without, while those geo files are still installed -
            // the full v2fly set (Loyalsoldier's) offered unless it's the one installed.
            val missingNow = missingGeo
                ?.takeIf { geoAssetsInstalled && it.geoVariant == initialXraySettings.geoVariant }
                ?.entries.orEmpty()
            val offerFullGeo = missingNow.isNotEmpty() &&
                    initialXraySettings.geoVariant != GeoResourceSet.LOYALSOLDIER.id &&
                    geoAssetsState !is GeoAssetsState.Downloading
            // The geo files first: the geosite:/geoip: entries below (and the presets) need them.
            SectionGroup(title = stringResource(R.string.xray_settings_group_routing)) {
                SectionItem(
                    chevron = true,
                    position = ItemPosition.Top,
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        showGeoDialog.value = true
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StandardLeadingIcon {
                            if (geoAssetsState is GeoAssetsState.Downloading) {
                                LoadingIndicator(modifier = Modifier.size(24.dp))
                            } else {
                                Icon(
                                    painter = painterResource(R.drawable.globe_book_24px),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        // Missing files the rules in effect need: Xray runs without those rules
                        // until they're downloaded (see XrayService) - said here, not just "not
                        // downloaded".
                        // With a profile's config, its own rules instead of the routes here.
                        val configNeedsGeo = activeXrayConfigProfile?.needsGeo == true
                        val routesNeedGeo = if (activeXrayConfigProfile != null) configNeedsGeo
                        else GeoRules.needsGeo(shown.routeDirect) || GeoRules.needsGeo(shown.routeBlock)
                        val subRoutesNeedGeo =
                            activeXrayConfigProfile == null && routingLock != null && routesNeedGeo
                        val geoNeeded =
                            !geoAssetsInstalled && geoAssetsState !is GeoAssetsState.Downloading &&
                                    (routesNeedGeo || (shown.dpiBypass && GeoRules.needsGeo(shown.dpiBypassRoute)))
                        LabelGroup(
                            label = stringResource(R.string.xray_settings_group_geo),
                            supportingText = when {
                                !geoNeeded && missingNow.isNotEmpty() -> stringResource(
                                    R.string.geo_missing_categories,
                                    missingNow.take(5).joinToString(", ") +
                                            if (missingNow.size > 5) ", …" else ""
                                )

                                !geoNeeded -> "$installedVariantLabel · $geoStatusText"
                                configNeedsGeo -> stringResource(
                                    R.string.geo_resources_needed_profile,
                                    activeXrayConfigProfile.profileName
                                )

                                subRoutesNeedGeo -> stringResource(
                                    R.string.geo_resources_needed_sub,
                                    activeSubscriptionSettings!!.subscriptionName
                                )

                                else -> stringResource(R.string.geo_resources_needed)
                            },
                            supportingColor = if (geoNeeded || missingNow.isNotEmpty()) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                ExpandableSection(visible = offerFullGeo) {
                    SectionItem(
                        position = ItemPosition.Middle,
                        onClick = {
                            HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                            onDownloadGeoAssets(GeoResourceSet.LOYALSOLDIER)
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

                SectionItem(
                    chevron = true,
                    position = ItemPosition.Middle,
                    lockedBy = routingLock,
                    onClick = {
                        if (privacyMode) return@SectionItem
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        showRoutingPresets.value = true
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
                            label = stringResource(R.string.routing_presets_title),
                            supportingText = RoutingPreset.matching(routeDirect)
                                ?.let { stringResource(it.labelRes) }
                                ?: stringResource(R.string.routing_preset_custom),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                SectionItem(
                    chevron = true,
                    position = ItemPosition.Middle,
                    lockedBy = routingLock,
                    onClick = {
                        if (privacyMode) return@SectionItem
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        showRoutingImport.value = true
                    }
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StandardLeadingIcon {
                            Icon(
                                painter = painterResource(R.drawable.content_paste_24px),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        LabelGroup(
                            label = stringResource(R.string.routing_import_title),
                            supportingText = stringResource(R.string.routing_import_desc),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                SectionItem(position = ItemPosition.Middle, lockedBy = routingLock) {
                    TextFieldRow(
                        label = stringResource(R.string.xray_settings_route_direct_label),
                        value = shown.routeDirect.redact(privacyMode),
                        onValueChange = { if (!privacyMode) routeDirect = it },
                        placeholder = stringResource(R.string.xray_settings_route_direct_placeholder),
                        supportingText = stringResource(R.string.xray_settings_route_direct_desc),
                        helpText = stringResource(R.string.xray_settings_route_help),
                        readOnly = privacyMode,
                        isModified = routeDirect != initialXraySettings.routeDirect,
                        privacyMode = privacyMode,
                        singleLine = false,
                        minLines = 1,
                        maxLines = 5
                    )
                }

                SectionItem(position = ItemPosition.Bottom, lockedBy = routingLock) {
                    TextFieldRow(
                        label = stringResource(R.string.xray_settings_route_block_label),
                        value = shown.routeBlock.redact(privacyMode),
                        onValueChange = { if (!privacyMode) routeBlock = it },
                        placeholder = stringResource(R.string.xray_settings_route_block_placeholder),
                        supportingText = stringResource(R.string.xray_settings_route_block_desc),
                        helpText = stringResource(R.string.xray_settings_route_help),
                        readOnly = privacyMode,
                        isModified = routeBlock != initialXraySettings.routeBlock,
                        privacyMode = privacyMode,
                        singleLine = false,
                        minLines = 1,
                        maxLines = 5
                    )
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
                        SectionItem(position = ItemPosition.Middle, lockedBy = dpiRouteLock) {
                            TextFieldRow(
                                label = stringResource(R.string.xray_settings_byedpi_route_label),
                                value = shown.dpiBypassRoute,
                                onValueChange = { dpiBypassRoute = it },
                                placeholder = stringResource(R.string.xray_settings_byedpi_route_placeholder),
                                supportingText = stringResource(R.string.xray_settings_byedpi_route_desc),
                                helpText = stringResource(R.string.xray_settings_byedpi_route_help),
                                isModified = dpiBypassRoute != initialXraySettings.dpiBypassRoute,
                                singleLine = false,
                                minLines = 1,
                                maxLines = 5
                            )
                        }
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

    if (showGeoDialog.value) {
        GeoResourcesDialog(
            selected = installedVariant,
            state = geoAssetsState,
            progress = geoAssetsProgress,
            installed = geoAssetsInstalled,
            installedAt = geoAssetsInstalledAt,
            onDownload = onDownloadGeoAssets,
            onCancelDownload = onCancelGeoAssetsDownload,
            onRequestDelete = { showDeleteGeoConfirm.value = true },
            onDismiss = { showGeoDialog.value = false },
            customSources = customGeoSources,
            onAddSource = { editedGeoSource.value = null; showGeoSourceEditor.value = true },
            onEditSource = { editedGeoSource.value = it; showGeoSourceEditor.value = true },
            onDeleteSource = onDeleteCustomGeoSource
        )
    }

    if (showRoutingPresets.value) {
        // Which presets can run depends on the categories in the installed files; with none
        // installed yet the footer already says to download them first.
        val installedGeoId = initialXraySettings.geoVariant.takeIf { geoAssetsInstalled }
        val isAvailable =
            { preset: RoutingPreset -> installedGeoId == null || preset.supports(installedGeoId) }
        SelectionDialog(
            title = stringResource(R.string.routing_presets_title),
            description = stringResource(R.string.routing_presets_desc),
            items = RoutingPreset.entries,
            isSelected = { it == RoutingPreset.matching(routeDirect) },
            onSelect = { preset ->
                if (isAvailable(preset)) {
                    routeBlock = RoutingPreset.routeBlockFor(preset, routeBlock)
                    routeDirect = preset.routeDirect
                    showRoutingPresets.value = false
                }
            },
            onDismiss = { showRoutingPresets.value = false },
            footer = if (geoAssetsInstalled) null else {
                {
                    // geosite:/geoip: entries need the geo files - without them Xray won't start.
                    SupportingText(
                        text = stringResource(R.string.routing_presets_no_geo),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        ) { preset, _ ->
            Column(
                modifier = Modifier
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                verticalArrangement = Arrangement.Center
            ) {
                val available = isAvailable(preset)
                Text(
                    text = stringResource(preset.labelRes),
                    color = if (available) Color.Unspecified else LocalContentColor.current.copy(
                        alpha = 0.38f
                    )
                )
                SupportingText(
                    text = when {
                        available -> stringResource(preset.descRes)
                        preset.requiredGeo != null -> stringResource(
                            R.string.routing_preset_needs_geo,
                            geoVariantLabel(GeoResourceSet.find(preset.requiredGeo, emptyList()))
                        )

                        else -> stringResource(
                            R.string.routing_preset_unsupported_geo,
                            geoVariantLabel(
                                GeoResourceSet.find(
                                    installedGeoId.orEmpty(),
                                    customGeoSources
                                )
                            )
                        )
                    },
                    color = if (available) LocalContentColor.current.copy(alpha = 0.75f) else MaterialTheme.colorScheme.error
                )
            }
        }
    }

    if (showRoutingImport.value) {
        RoutingProfileImportDialog(
            installedGeoId = initialXraySettings.geoVariant.takeIf { geoAssetsInstalled },
            customGeoSources = customGeoSources,
            onApply = { profile ->
                HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                routeDirect = profile.routeDirect
                routeBlock = profile.routeBlock
                profile.remoteDnsIp?.let { dns = it }
                profile.fakeDns?.let { fakeDns = it }
                // The profile's geo files: a known source is reused, others are added to the list.
                // Downloaded right away, like from the geo dialog - the routes above need them.
                GeoRules.sourceFor(profile, customGeoSources)?.let { (source, isNew) ->
                    if (isNew) onSaveCustomGeoSource(source)
                    if (!geoAssetsInstalled || initialXraySettings.geoVariant != source.id) {
                        onDownloadGeoAssets(source)
                    }
                }
                showRoutingImport.value = false
            },
            onDismiss = { showRoutingImport.value = false }
        )
    }

    if (showGeoSourceEditor.value) {
        GeoSourceEditDialog(
            source = editedGeoSource.value,
            onSave = {
                onSaveCustomGeoSource(it)
                showGeoSourceEditor.value = false
            },
            onDismiss = { showGeoSourceEditor.value = false }
        )
    }

    if (showDeleteGeoConfirm.value) {
        AlertDialog(
            onDismissRequest = { showDeleteGeoConfirm.value = false },
            title = { Text(stringResource(R.string.geo_resources_delete_confirm_title)) },
            text = { Text(stringResource(R.string.geo_resources_delete_confirm_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        onDeleteGeoAssets()
                        showDeleteGeoConfirm.value = false
                    },
                    colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(R.string.geo_resources_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteGeoConfirm.value = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

/**
 * Ready-made "direct routes" (-route-direct) sets, like v2rayNG's routing presets (issue #45).
 * Choosing one replaces the field; saving the screen applies it as usual. Every category used
 * here is in all three built-in geo sources (runetfreedom, v2fly, Loyalsoldier).
 */
private enum class RoutingPreset(
    val labelRes: Int,
    val descRes: Int,
    val routeDirect: String,
    // Also replaces the blocked list; null leaves it as it is.
    val routeBlock: String? = null,
    // The installed geo source it needs (a GeoResourceSet id), or null: any with its categories.
    val requiredGeo: String? = null,
    // Geo sources it can't run on - Xray won't start on a missing category.
    val unsupportedGeo: Set<String> = emptySet()
) {
    // v2rayNG's "Russia whitelist", minus what -route-direct can't express (bittorrent, QUIC block).
    RUSSIA(
        R.string.routing_preset_russia,
        R.string.routing_preset_russia_desc,
        "geosite:private,geoip:private,geosite:category-ru,geoip:ru",
        // category-ads is in every built-in source, RoscomVPN's too.
        routeBlock = "geosite:category-ads",
        // RoscomVPN's geoip.dat has no geoip:ru.
        unsupportedGeo = setOf(GeoResourceSet.ROSCOMVPN.id)
    ),

    // The same on RoscomVPN's files: its geoip:direct holds RU and BY CIDRs (in place of
    // geoip:ru), and the whitelist categories are RU services and hosting outside category-ru.
    ROSCOMVPN_RUSSIA(
        R.string.routing_preset_roscomvpn_russia,
        R.string.routing_preset_roscomvpn_russia_desc,
        "geosite:private,geosite:category-ru,geosite:whitelist,geoip:private,geoip:direct,geoip:whitelist",
        routeBlock = "geosite:category-ads",
        requiredGeo = GeoResourceSet.ROSCOMVPN.id
    ),

    // hydraponique/roscomvpn-routing's DEFAULT profile, with its own geo files. Its "proxy" list
    // (YouTube, Telegram, GitHub, Google Play, Twitch ads) has no field here - checked against
    // these files, of those only Twitch ads also falls under a direct category (twitch).
    ROSCOMVPN(
        R.string.routing_preset_roscomvpn,
        R.string.routing_preset_roscomvpn_desc,
        "geosite:private,geosite:category-ru,geosite:whitelist,geosite:microsoft,geosite:apple," +
                "geosite:epicgames,geosite:riot,geosite:escapefromtarkov,geosite:steam,geosite:twitch," +
                "geosite:pinterest,geosite:faceit,geoip:private,geoip:direct",
        routeBlock = "geosite:win-spy,geosite:torrent,geosite:category-ads",
        requiredGeo = GeoResourceSet.ROSCOMVPN.id
    ),

    // Its WHITELIST profile, for whitelist-only mobile internet: only what those lists let
    // through goes direct - Microsoft, Steam and the like from the one above don't work there.
    // It has no "proxy" list, so it carries over as it is.
    ROSCOMVPN_WHITELIST(
        R.string.routing_preset_roscomvpn_whitelist,
        R.string.routing_preset_roscomvpn_whitelist_desc,
        "geosite:private,geosite:whitelist,geoip:private,geoip:whitelist",
        routeBlock = "geosite:win-spy,geosite:torrent,geosite:category-ads",
        requiredGeo = GeoResourceSet.ROSCOMVPN.id
    ),
    LOCAL(
        R.string.routing_preset_local,
        R.string.routing_preset_local_desc,
        "geosite:private,geoip:private",
        routeBlock = "geosite:category-ads"
    ),

    // Leaves a custom blocked list but drops a preset's, so it runs without the geo files.
    ALL_TUNNEL(
        R.string.routing_preset_all_tunnel,
        R.string.routing_preset_all_tunnel_desc,
        ""
    );

    /** Whether it can run on the installed geo source [geoId]. */
    fun supports(geoId: String): Boolean =
        (requiredGeo == null || requiredGeo == geoId) && geoId !in unsupportedGeo

    companion object {
        private fun entriesOf(list: String) =
            list.split(',').map(String::trim).filter(String::isNotEmpty).toSet()

        /** The preset the field holds as it is (order and spacing aside), or null for a custom one. */
        fun matching(routeDirect: String): RoutingPreset? {
            val entries = entriesOf(routeDirect)
            return RoutingPreset.entries.find { entriesOf(it.routeDirect) == entries }
        }

        /**
         * The blocked list after switching to [preset]: its own, if it has one; otherwise the
         * current one - unless that is just another preset's, whose categories may be missing
         * from the geo files the new one runs on (RoscomVPN's win-spy elsewhere).
         */
        fun routeBlockFor(preset: RoutingPreset, current: String): String = preset.routeBlock
            ?: if (RoutingPreset.entries.any {
                    it.routeBlock != null && entriesOf(it.routeBlock) == entriesOf(
                        current
                    )
                }) ""
            else current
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
private fun geoVariantLabel(variant: GeoResourceSet?): String = when {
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

// A pasted link's profile: [done] once it answered, [profile] null if not with one.
private data class FetchedRoutingProfile(
    val link: String,
    val done: Boolean,
    val profile: RoutingProfile?
)

/**
 * Imports a Happ/INCY routing profile (see [RoutingProfile]) into the screen's fields: pasted
 * as a link (to the profile or with it), base64 or JSON, with what it will change listed before applying. Like the presets,
 * nothing is kept until the screen is saved - only the geo files download right away.
 */
@Composable
private fun RoutingProfileImportDialog(
    installedGeoId: String?,
    customGeoSources: List<GeoResourceSet>,
    onApply: (RoutingProfile) -> Unit,
    onDismiss: () -> Unit
) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val textState = rememberTextFieldState()
    val text = textState.text.toString()
    // A link to the profile (INCY's): fetched once pasted.
    val link = remember(text) { RoutingProfile.linkOf(text) }
    val fetched by produceState<FetchedRoutingProfile?>(null, link) {
        if (link == null) return@produceState
        value = FetchedRoutingProfile(link, done = false, profile = null)
        val profile = withContext(Dispatchers.IO) { ProviderLinkLoader.fetchRoutingProfile(link) }
            ?.let(RoutingProfile::parse)
        value = FetchedRoutingProfile(link, done = true, profile = profile)
    }
    // The previous link's answer counts as still loading until this one's starts.
    val fetchedNow = fetched?.takeIf { it.link == link }
    val loading = link != null && fetchedNow?.done != true
    val profile = remember(text, fetchedNow) {
        if (link != null) fetchedNow?.profile else RoutingProfile.parse(text)
    }
    val invalid = text.isNotBlank() && !loading && profile == null
    // Remembered: a new custom source gets a fresh id each time it's made.
    val geo = remember(profile, customGeoSources) {
        profile?.let { GeoRules.sourceFor(it, customGeoSources) }
    }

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
                    lineLimits = TextFieldLineLimits.MultiLine(
                        minHeightInLines = 1,
                        maxHeightInLines = 4
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                if (profile != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val lines = buildList {
                            profile.name?.let {
                                add(
                                    stringResource(
                                        R.string.routing_import_name,
                                        it
                                    )
                                )
                            }
                            add(
                                stringResource(
                                    R.string.routing_import_direct,
                                    profile.directSites.size + profile.directIp.size
                                )
                            )
                            add(
                                stringResource(
                                    R.string.routing_import_block,
                                    profile.blockSites.size + profile.blockIp.size
                                )
                            )
                            profile.remoteDnsIp?.let {
                                add(
                                    stringResource(
                                        R.string.routing_import_dns,
                                        it
                                    )
                                )
                            }
                            profile.fakeDns?.let {
                                add(
                                    stringResource(
                                        if (it) R.string.routing_import_fakedns_on
                                        else R.string.routing_import_fakedns_off
                                    )
                                )
                            }
                            geo?.let { (source, _) ->
                                add(
                                    stringResource(
                                        if (source.id == installedGeoId) R.string.routing_import_geo_installed
                                        else R.string.routing_import_geo_download,
                                        geoVariantLabel(source)
                                    )
                                )
                            }
                        }
                        lines.forEach { line ->
                            Text(text = line, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (profile.unsupported.isNotEmpty()) {
                            SupportingText(
                                text = stringResource(
                                    R.string.routing_import_unsupported,
                                    profile.unsupported.joinToString(", ")
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { profile?.let(onApply) },
                enabled = profile != null
            ) {
                Text(stringResource(R.string.routing_import_apply))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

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
