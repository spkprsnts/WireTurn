@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class
)

package com.wireturn.app.ui.screens

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wireturn.app.R
import com.wireturn.app.data.ThemeMode
import com.wireturn.app.data.WatchdogSettings
import com.wireturn.app.ui.AppTopAppBar
import com.wireturn.app.ui.ExpandableSection
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.IconTextButton
import com.wireturn.app.ui.ItemPosition
import com.wireturn.app.ui.LabeledButtonGroup
import com.wireturn.app.ui.RowLabel
import com.wireturn.app.ui.SectionGroup
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.SelectionDialog
import com.wireturn.app.ui.SupportingText
import com.wireturn.app.ui.SwitchRow
import com.wireturn.app.ui.subscriptionLockNote
import com.wireturn.app.ui.TextFieldRow
import com.wireturn.app.ui.UpdateBlock
import com.wireturn.app.ui.noFlingExpandConnection
import com.wireturn.app.ui.selectableButtonItem
import com.wireturn.app.ui.DigitsInput
import com.wireturn.app.viewmodel.MainViewModel
import com.wireturn.app.viewmodel.UpdateState
import kotlinx.coroutines.delay
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val dynamicTheme by viewModel.dynamicTheme.collectAsStateWithLifecycle()
    val privacyMode by viewModel.privacyMode.collectAsStateWithLifecycle()
    val activeSubSettings by viewModel.activeSubscriptionSettings.collectAsStateWithLifecycle()
    val profilesGestureEnabled by viewModel.profilesGestureEnabled.collectAsStateWithLifecycle()
    val allowUnstableUpdates by viewModel.allowUnstableUpdates.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val updateProgress by viewModel.updateProgress.collectAsStateWithLifecycle()

    val showResetDialog = rememberSaveable { mutableStateOf(false) }
    val showListenHelp = remember { mutableStateOf(false) }
    val showSocksHelp = remember { mutableStateOf(false) }

    val scrollState = rememberScrollState()

    val supportsDynamicColor = remember { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }
    val supportsSystemTheme = remember { Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q }

    LaunchedEffect(supportsDynamicColor) {
        if (!supportsDynamicColor && dynamicTheme) {
            viewModel.setDynamicTheme(false)
        }
    }

    LaunchedEffect(supportsSystemTheme) {
        if (!supportsSystemTheme && themeMode == ThemeMode.SYSTEM) {
            viewModel.setThemeMode(ThemeMode.DARK)
        }
    }

    val topAppBarState = rememberTopAppBarState()
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
        state = topAppBarState,
        flingAnimationSpec = null
    )

    val dash = stringResource(R.string.dash)
    val appVersion = remember {
        try {
            val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            packageInfo.versionName ?: dash
        } catch (_: Exception) {
            dash
        }
    }

    val showBottomSheet = rememberSaveable { mutableStateOf(false) }
    val bottomSheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden)

    Scaffold(
        modifier = modifier.nestedScroll(scrollBehavior.noFlingExpandConnection()),
        topBar = {
            AppTopAppBar(
                title = stringResource(R.string.app_settings_title),
                scrollBehavior = scrollBehavior,
                onBack = onBack,
                actions = {
                    IconButton(onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        showBottomSheet.value = true
                    }) {
                        Icon(
                            painter = painterResource(R.drawable.info_24px),
                            contentDescription = stringResource(R.string.info_desc)
                        )
                    }
                }
            )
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
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(19.dp)
        ) {
            // 1. Оформление
            val themeModes = remember(supportsSystemTheme) {
                if (supportsSystemTheme) {
                    ThemeMode.entries
                } else {
                    ThemeMode.entries.filter { it != ThemeMode.SYSTEM }
                }
            }
            val themeModeLabels = themeModes.associateWith { mode ->
                stringResource(
                    when (mode) {
                        ThemeMode.LIGHT -> R.string.theme_light
                        ThemeMode.DARK -> R.string.theme_dark
                        ThemeMode.SYSTEM -> R.string.theme_system
                    }
                )
            }

            SectionGroup(title = stringResource(R.string.app_appearance)) {
                SectionItem(
                    position = if (supportsDynamicColor) ItemPosition.Top else ItemPosition.Single
                ) {
                    LabeledButtonGroup(label = stringResource(R.string.theme_title)) {
                        themeModes.forEachIndexed { index, mode ->
                            selectableButtonItem(
                                selected = themeMode == mode,
                                onSelect = {
                                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                                    viewModel.setThemeMode(mode)
                                },
                                label = themeModeLabels[mode] ?: "",
                                index = index,
                                count = themeModes.size
                            )
                        }
                    }
                }

                if (supportsDynamicColor) {
                    SectionItem(
                        position = ItemPosition.Bottom,
                        onClick = {
                            val next = !dynamicTheme
                            HapticUtil.perform(
                                context,
                                if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                            )
                            viewModel.setDynamicTheme(next)
                        }
                    ) {
                        SwitchRow(
                            label = stringResource(R.string.dynamic_theme_title),
                            supportingText = stringResource(R.string.dynamic_theme_desc),
                            checked = dynamicTheme,
                            onCheckedChange = { viewModel.setDynamicTheme(it) }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                SectionItem(
                    position = ItemPosition.Single,
                    onClick = {
                        val next = !privacyMode
                        HapticUtil.perform(
                            context,
                            if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                        viewModel.setPrivacyMode(next)
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.privacy_mode_title),
                        supportingText = stringResource(R.string.privacy_mode_desc),
                        checked = privacyMode,
                        onCheckedChange = { viewModel.setPrivacyMode(it) }
                    )
                }

                Spacer(Modifier.height(12.dp))

                SectionItem(
                    position = ItemPosition.Single,
                    onClick = {
                        val next = !profilesGestureEnabled
                        HapticUtil.perform(
                            context,
                            if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                        viewModel.setProfilesGestureEnabled(next)
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.profiles_gesture_title),
                        supportingText = stringResource(R.string.profiles_gesture_desc),
                        checked = profilesGestureEnabled,
                        onCheckedChange = { viewModel.setProfilesGestureEnabled(it) }
                    )
                }
            }

            // 2.1 Сеть
            val waitForNetwork by viewModel.waitForNetwork.collectAsStateWithLifecycle()
            val restartOnNetworkChange by viewModel.restartOnNetworkChange.collectAsStateWithLifecycle()
            val autoLaunchSettings by viewModel.autoLaunchSettings.collectAsStateWithLifecycle()
            val pingUrl by viewModel.pingUrl.collectAsStateWithLifecycle()
            val countryDetectionMethod by viewModel.countryDetectionMethod.collectAsStateWithLifecycle()

            // What the selected profile's subscription sets here: shown, not editable - the
            // user's own values stay saved underneath.
            val subSettings = activeSubSettings?.settings
            val waitForNetworkLock = subscriptionLockNote(activeSubSettings, subSettings?.waitForNetwork != null)
            val eternalLock = subscriptionLockNote(activeSubSettings, subSettings?.watchdogEternal != null)
            val watchdogIntervalLock =
                subscriptionLockNote(activeSubSettings, subSettings?.watchdogMaxInterval != null)
            SectionGroup(title = stringResource(R.string.network_settings_title)) {
                SectionItem(
                    position = ItemPosition.Top,
                    enabled = waitForNetworkLock == null,
                    onClick = {
                        val next = !waitForNetwork
                        HapticUtil.perform(
                            context,
                            if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                        viewModel.setWaitForNetwork(next)
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.wait_for_network_title),
                        supportingText = waitForNetworkLock ?: stringResource(R.string.wait_for_network_desc),
                        checked = subSettings?.waitForNetwork ?: waitForNetwork,
                        onCheckedChange = { viewModel.setWaitForNetwork(it) },
                        enabled = waitForNetworkLock == null
                    )
                }

                SectionItem(
                    position = ItemPosition.Bottom,
                    onClick = {
                        val next = !restartOnNetworkChange
                        HapticUtil.perform(
                            context,
                            if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                        viewModel.setRestartOnNetworkChange(next)
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.restart_on_network_change_title),
                        supportingText = stringResource(R.string.restart_on_network_change_desc),
                        checked = restartOnNetworkChange,
                        onCheckedChange = { viewModel.setRestartOnNetworkChange(it) }
                    )
                }

                Spacer(Modifier.height(12.dp))

                val watchdogSettings by viewModel.watchdogSettings.collectAsStateWithLifecycle()
                var localWatchdogInterval by rememberSaveable {
                    mutableStateOf(watchdogSettings.maxIntervalMinutes.toString())
                }
                val watchdogMinutes = localWatchdogInterval.toIntOrNull()?.takeIf {
                    it in WatchdogSettings.MIN_MAX_INTERVAL_MINUTES..WatchdogSettings.MAX_MAX_INTERVAL_MINUTES
                }
                val isWatchdogIntervalValid = watchdogMinutes != null

                // The saved value changing under the field (a reset, the first load) - not while
                // it's being typed: that only ever saves what the field already shows.
                LaunchedEffect(watchdogSettings.maxIntervalMinutes) {
                    if (localWatchdogInterval.toIntOrNull() != watchdogSettings.maxIntervalMinutes) {
                        localWatchdogInterval = watchdogSettings.maxIntervalMinutes.toString()
                    }
                }

                LaunchedEffect(watchdogMinutes) {
                    val minutes = watchdogMinutes ?: return@LaunchedEffect
                    if (minutes != viewModel.watchdogSettings.value.maxIntervalMinutes) {
                        delay(600.milliseconds)
                        viewModel.updateWatchdogSettings(
                            viewModel.watchdogSettings.value.copy(maxIntervalMinutes = minutes)
                        )
                    }
                }

                val eternalShown = subSettings?.watchdogEternal ?: watchdogSettings.eternal
                SectionItem(
                    position = if (eternalShown) ItemPosition.Top else ItemPosition.Single,
                    enabled = eternalLock == null,
                    onClick = {
                        val next = !watchdogSettings.eternal
                        HapticUtil.perform(
                            context,
                            if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                        viewModel.updateWatchdogSettings(
                            viewModel.watchdogSettings.value.copy(
                                eternal = next
                            )
                        )
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.settings_eternal_watchdog_title),
                        supportingText = eternalLock ?: stringResource(R.string.settings_eternal_watchdog_desc),
                        checked = eternalShown,
                        enabled = eternalLock == null,
                        onCheckedChange = {
                            viewModel.updateWatchdogSettings(
                                viewModel.watchdogSettings.value.copy(
                                    eternal = it
                                )
                            )
                        }
                    )
                }

                ExpandableSection(visible = eternalShown) {
                    SectionGroup {
                        SectionItem(position = ItemPosition.Bottom, enabled = watchdogIntervalLock == null) {
                            TextFieldRow(
                                label = stringResource(R.string.settings_eternal_watchdog_interval),
                                value = subSettings?.watchdogMaxInterval?.toString() ?: localWatchdogInterval,
                                inputTransformation = DigitsInput,
                                onValueChange = {
                                    if (watchdogIntervalLock == null) localWatchdogInterval = it.filter(Char::isDigit)
                                },
                                supportingText = watchdogIntervalLock
                                    ?: stringResource(R.string.settings_eternal_watchdog_interval_desc),
                                isError = watchdogIntervalLock == null && !isWatchdogIntervalValid &&
                                        localWatchdogInterval.isNotBlank(),
                                enabled = watchdogIntervalLock == null,
                                placeholder = WatchdogSettings.DEFAULT_MAX_INTERVAL_MINUTES.toString(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                var localUrl by rememberSaveable { mutableStateOf(autoLaunchSettings.checkUrl) }
                var localInterval by rememberSaveable { mutableStateOf(autoLaunchSettings.intervalMinutes.toString()) }

                val defaultUrl = "https://www.google.com"
                val defaultInterval = 15

                val isUrlValid = remember(localUrl) {
                    localUrl.isNotBlank() && (localUrl.startsWith("http://") || localUrl.startsWith(
                        "https://"
                    ))
                }
                val minutesInt = localInterval.toIntOrNull()
                val isIntervalValid = minutesInt != null && minutesInt >= 1
                val canEnable = isUrlValid && isIntervalValid

                // Sync with VM only if local is empty or matching default (initial load case)
                LaunchedEffect(autoLaunchSettings) {
                    if (localUrl == defaultUrl && autoLaunchSettings.checkUrl != defaultUrl) {
                        localUrl = autoLaunchSettings.checkUrl
                    }
                    if (localInterval == defaultInterval.toString() && autoLaunchSettings.intervalMinutes != defaultInterval) {
                        localInterval = autoLaunchSettings.intervalMinutes.toString()
                    }
                }

                LaunchedEffect(localUrl, isUrlValid) {
                    if (isUrlValid && localUrl != autoLaunchSettings.checkUrl) {
                        delay(200.milliseconds)
                        if (localUrl != autoLaunchSettings.checkUrl) {
                            viewModel.updateAutoLaunchSettings(
                                autoLaunchSettings.copy(
                                    checkUrl = localUrl,
                                    enabled = false
                                )
                            )
                        }
                    }
                }

                LaunchedEffect(localInterval, isIntervalValid) {
                    if (isIntervalValid && minutesInt != autoLaunchSettings.intervalMinutes) {
                        delay(600.milliseconds)
                        viewModel.updateAutoLaunchSettings(autoLaunchSettings.copy(intervalMinutes = minutesInt))
                    }
                }

                LaunchedEffect(canEnable) {
                    if (!canEnable && autoLaunchSettings.enabled) {
                        viewModel.updateAutoLaunchSettings(autoLaunchSettings.copy(enabled = false))
                    }
                }

                SectionItem(
                    position = ItemPosition.Top,
                    enabled = canEnable,
                    onClick = {
                        if (!canEnable) return@SectionItem
                        val next = !autoLaunchSettings.enabled
                        HapticUtil.perform(
                            context,
                            if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                        viewModel.updateAutoLaunchSettings(autoLaunchSettings.copy(enabled = next))
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.settings_auto_launch_title),
                        supportingText = stringResource(R.string.settings_auto_launch_desc),
                        checked = autoLaunchSettings.enabled,
                        enabled = canEnable,
                        onCheckedChange = {
                            viewModel.updateAutoLaunchSettings(autoLaunchSettings.copy(enabled = it))
                        }
                    )
                }

                SectionItem {
                    TextFieldRow(
                        label = stringResource(R.string.settings_auto_launch_url),
                        value = localUrl,
                        onValueChange = { localUrl = it },
                        isError = !isUrlValid && localUrl.isNotBlank(),
                        placeholder = defaultUrl,
                        singleLine = false,
                        minLines = 1,
                        maxLines = 5
                    )
                }

                SectionItem(
                    position = ItemPosition.Bottom
                ) {
                    TextFieldRow(
                        label = stringResource(R.string.settings_auto_launch_interval),
                        value = localInterval,
                        onValueChange = { localInterval = it },
                        isError = !isIntervalValid && localInterval.isNotBlank(),
                        placeholder = defaultInterval.toString(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }

                Spacer(Modifier.height(12.dp))

                // Intent API (CoreReceiver): off by default - otherwise any app could stop the tunnel.
                val intentApiEnabled by viewModel.intentApiEnabled.collectAsStateWithLifecycle()
                SectionItem(
                    position = ItemPosition.Single,
                    onClick = {
                        val next = !intentApiEnabled
                        HapticUtil.perform(
                            context,
                            if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                        viewModel.setIntentApiEnabled(next)
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.settings_intent_api_title),
                        supportingText = stringResource(R.string.settings_intent_api_desc),
                        checked = intentApiEnabled,
                        onCheckedChange = { viewModel.setIntentApiEnabled(it) }
                    )
                }
            }

            // 2.2 Диагностика (пинг и определение страны выхода)
            var localPingUrl by rememberSaveable { mutableStateOf(pingUrl) }
            val isPingUrlValid =
                localPingUrl.isBlank() || localPingUrl.startsWith("http://") || localPingUrl.startsWith(
                    "https://"
                )

            LaunchedEffect(pingUrl) {
                if (localPingUrl.isEmpty()) localPingUrl = pingUrl
            }

            LaunchedEffect(localPingUrl, isPingUrlValid) {
                if (isPingUrlValid && localPingUrl != pingUrl) {
                    delay(400.milliseconds)
                    if (localPingUrl != pingUrl) {
                        viewModel.setPingUrl(localPingUrl)
                    }
                }
            }

            val countryMethods =
                listOf("auto", "ipwhois", "ipsb", "ipapico", "ipinfo", "cloudflare")
            val countryMethodLabels = mapOf(
                "auto" to stringResource(R.string.country_detection_auto),
                "ipwhois" to stringResource(R.string.country_detection_ipwhois),
                "ipsb" to stringResource(R.string.country_detection_ipsb),
                "ipapico" to stringResource(R.string.country_detection_ipapico),
                "ipinfo" to stringResource(R.string.country_detection_ipinfo),
                "cloudflare" to stringResource(R.string.country_detection_cloudflare)
            )
            val showCountryMethodDialog = remember { mutableStateOf(false) }

            SectionGroup(title = stringResource(R.string.diagnostics_settings_title)) {
                SectionItem(position = ItemPosition.Top) {
                    TextFieldRow(
                        label = stringResource(R.string.settings_ping_url),
                        value = localPingUrl,
                        onValueChange = { localPingUrl = it },
                        isError = !isPingUrlValid,
                        placeholder = MainViewModel.DEFAULT_PING_URL,
                        singleLine = false,
                        minLines = 1,
                        maxLines = 5
                    )
                }
                SectionItem(
                    position = ItemPosition.Bottom,
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        showCountryMethodDialog.value = true
                    }
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        RowLabel(text = stringResource(R.string.settings_country_detection_title))
                        Spacer(Modifier.height(2.dp))
                        SupportingText(
                            countryMethodLabels[countryDetectionMethod] ?: countryDetectionMethod
                        )
                    }
                }
            }

            if (showCountryMethodDialog.value) {
                SelectionDialog(
                    title = stringResource(R.string.settings_country_detection_title),
                    items = countryMethods,
                    isSelected = { it == countryDetectionMethod },
                    onSelect = {
                        viewModel.setCountryDetectionMethod(it)
                        showCountryMethodDialog.value = false
                    },
                    onDismiss = { showCountryMethodDialog.value = false }
                ) { method, _ ->
                    Text(
                        text = countryMethodLabels[method] ?: method,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)
                    )
                }
            }

            // 2.1 Капча
            val captchaStyleMod by viewModel.captchaStyleMod.collectAsStateWithLifecycle()
            val captchaForceTint by viewModel.captchaForceTint.collectAsStateWithLifecycle()
            val partialCaptchaAlerts by viewModel.partialCaptchaAlerts.collectAsStateWithLifecycle()

            SectionGroup(title = stringResource(R.string.captcha_settings_title)) {
                SectionItem(
                    position = ItemPosition.Top,
                    onClick = {
                        val next = !partialCaptchaAlerts
                        HapticUtil.perform(
                            context,
                            if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                        viewModel.setPartialCaptchaAlerts(next)
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.partial_captcha_alerts_title),
                        supportingText = stringResource(R.string.partial_captcha_alerts_desc),
                        checked = partialCaptchaAlerts,
                        onCheckedChange = { viewModel.setPartialCaptchaAlerts(it) }
                    )
                }

                SectionItem(
                    position = if (captchaStyleMod) ItemPosition.Middle else ItemPosition.Bottom,
                    onClick = {
                        val next = !captchaStyleMod
                        HapticUtil.perform(
                            context,
                            if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                        viewModel.setCaptchaStyleMod(next)
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.captcha_style_mod_title),
                        supportingText = stringResource(R.string.captcha_style_mod_desc),
                        checked = captchaStyleMod,
                        onCheckedChange = { viewModel.setCaptchaStyleMod(it) }
                    )
                }

                ExpandableSection(visible = captchaStyleMod) {
                    val originalLabel = stringResource(R.string.captcha_color_original)
                    val primaryLabel = stringResource(R.string.captcha_color_primary)
                    SectionItem(
                        position = ItemPosition.Bottom
                    ) {
                        LabeledButtonGroup(
                            label = stringResource(R.string.captcha_force_tint_title),
                            supportingText = stringResource(R.string.captcha_force_tint_desc)
                        ) {
                            selectableButtonItem(
                                selected = !captchaForceTint,
                                onSelect = {
                                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                                    viewModel.setCaptchaForceTint(false)
                                },
                                label = originalLabel,
                                index = 0,
                                count = 2
                            )
                            selectableButtonItem(
                                selected = captchaForceTint,
                                onSelect = {
                                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                                    viewModel.setCaptchaForceTint(true)
                                },
                                label = primaryLabel,
                                index = 1,
                                count = 2
                            )
                        }
                    }
                }
            }

            // 3. Обновление
            val isImportantState = updateState is UpdateState.Available ||
                    updateState is UpdateState.Downloading ||
                    updateState is UpdateState.ReadyToInstall

            val updateContainerColor = if (isImportantState) {
                MaterialTheme.colorScheme.surfaceContainerHigh
            } else {
                MaterialTheme.colorScheme.surface
            }

            SectionGroup(
                title = stringResource(R.string.update_title)
            ) {
                SectionItem(
                    position = ItemPosition.Top,
                    containerColor = updateContainerColor
                ) {
                    UpdateBlock(
                        state = updateState,
                        progress = updateProgress,
                        showChangelog = true,
                        onDownload = {
                            HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                            viewModel.downloadUpdate()
                        },
                        onInstall = {
                            HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                            viewModel.installUpdate(context)
                        },
                        onCheck = {
                            HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                            viewModel.checkForUpdate()
                        }
                    )
                }

                SectionItem(
                    position = ItemPosition.Bottom,
                    onClick = {
                        val next = !allowUnstableUpdates
                        HapticUtil.perform(
                            context,
                            if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                        )
                        viewModel.setAllowUnstableUpdates(next)
                    }
                ) {
                    SwitchRow(
                        label = stringResource(R.string.unstable_updates_title),
                        supportingText = stringResource(R.string.unstable_updates_desc),
                        checked = allowUnstableUpdates,
                        onCheckedChange = { viewModel.setAllowUnstableUpdates(it) }
                    )
                }
            }

            // Язык
            val appLanguage by viewModel.appLanguage.collectAsStateWithLifecycle()
            val languages = listOf("system", "en", "ru")
            val languageLabels = languages.associateWith { lang ->
                stringResource(
                    when (lang) {
                        "en" -> R.string.lang_en
                        "ru" -> R.string.lang_ru
                        else -> R.string.lang_system
                    }
                )
            }

            SectionGroup(title = stringResource(R.string.localization_title)) {
                SectionItem(position = ItemPosition.Single) {
                    LabeledButtonGroup(label = stringResource(R.string.lang_title)) {
                        languages.forEachIndexed { index, lang ->
                            selectableButtonItem(
                                selected = appLanguage == lang,
                                onSelect = {
                                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                                    viewModel.setAppLanguage(lang)
                                },
                                label = languageLabels[lang] ?: "",
                                index = index,
                                count = languages.size
                            )
                        }
                    }
                }
            }

            // 4. Сброс настроек
            IconTextButton(
                text = stringResource(R.string.reset_settings),
                icon = R.drawable.delete_24px,
                onClick = {
                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                    showResetDialog.value = true
                },
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                )
            )

            // Версия
            Text(
                text = stringResource(R.string.version_format, appVersion),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

        }
    }

    if (showResetDialog.value) {
        AlertDialog(
            onDismissRequest = { showResetDialog.value = false },
            title = { Text(stringResource(R.string.reset_all_settings_title)) },
            text = { Text(stringResource(R.string.reset_all_settings_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetDialog.value = false
                        viewModel.resetAllSettings(context)
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text(stringResource(R.string.reset))
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetDialog.value = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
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

    if (showBottomSheet.value) {
        val sheetColor = MaterialTheme.colorScheme.surfaceContainer

        ModalBottomSheet(
            onDismissRequest = {
                showBottomSheet.value = false
            },
            sheetState = bottomSheetState,
            containerColor = sheetColor,
            dragHandle = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                ) {
                    androidx.compose.material3.BottomSheetDefaults.DragHandle()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 24.dp, end = 24.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.repo_links),
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        ) {
            RepoLinksContent(
                containerColor = sheetColor
            )
        }
    }
}

// --- Repo Links Sheet Content ---
@Composable
private fun RepoLinksContent(
    containerColor: Color
) {
    // --- State & Data ---
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current

    val smartDismissNestedScroll = remember {
        object : NestedScrollConnection {
            private var hasScrolledDownInGesture = false

            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source == NestedScrollSource.UserInput) {
                    if (consumed.y > 0) {
                        hasScrolledDownInGesture = true
                    }
                    if (available.y > 0 && hasScrolledDownInGesture) {
                        return available
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(
                consumed: androidx.compose.ui.unit.Velocity,
                available: androidx.compose.ui.unit.Velocity
            ): androidx.compose.ui.unit.Velocity {
                hasScrolledDownInGesture = false
                return super.onPostFling(consumed, available)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
    ) {
        LazyColumn(modifier = Modifier.nestedScroll(smartDismissNestedScroll)) {
            item {
                RepoLinkItem(
                    title = stringResource(R.string.android_client),
                    subtitle = "spkprsnts/WireTurn",
                    url = "https://github.com/spkprsnts/WireTurn",
                    containerColor = containerColor,
                    onHaptic = { HapticUtil.perform(context, HapticUtil.Pattern.SELECTION) },
                    onOpen = { uriHandler.openUri(it) }
                )
            }

            item {
                RepoLinkItem(
                    title = stringResource(R.string.android_client_original),
                    subtitle = "hackdiaz-dev/turn-proxy-android",
                    url = "https://github.com/hackdiaz-dev/turn-proxy-android",
                    containerColor = containerColor,
                    onHaptic = { HapticUtil.perform(context, HapticUtil.Pattern.SELECTION) },
                    onOpen = { uriHandler.openUri(it) }
                )
            }

            item {
                RepoLinkItem(
                    title = stringResource(R.string.turnable_core),
                    subtitle = "TheAirBlow/Turnable",
                    url = "https://github.com/TheAirBlow/Turnable",
                    containerColor = containerColor,
                    onHaptic = { HapticUtil.perform(context, HapticUtil.Pattern.SELECTION) },
                    onOpen = { uriHandler.openUri(it) }
                )
            }

            item {
                RepoLinkItem(
                    title = stringResource(R.string.freeturn_core),
                    subtitle = "hackdiaz-dev/free-turn-proxy",
                    url = "https://github.com/hackdiaz-dev/free-turn-proxy",
                    containerColor = containerColor,
                    onHaptic = { HapticUtil.perform(context, HapticUtil.Pattern.SELECTION) },
                    onOpen = { uriHandler.openUri(it) }
                )
            }

            item {
                RepoLinkItem(
                    title = stringResource(R.string.qwdtt_core),
                    subtitle = "SpaceNeuroX/proxy-turn-vk-android",
                    url = "https://github.com/SpaceNeuroX/proxy-turn-vk-android",
                    containerColor = containerColor,
                    onHaptic = { HapticUtil.perform(context, HapticUtil.Pattern.SELECTION) },
                    onOpen = { uriHandler.openUri(it) }
                )
            }

            item {
                RepoLinkItem(
                    title = stringResource(R.string.olcrtc_core),
                    subtitle = "openlibrecommunity/olcrtc",
                    url = "https://github.com/openlibrecommunity/olcrtc",
                    containerColor = containerColor,
                    onHaptic = { HapticUtil.perform(context, HapticUtil.Pattern.SELECTION) },
                    onOpen = { uriHandler.openUri(it) }
                )
            }

            item {
                RepoLinkItem(
                    title = stringResource(R.string.webdav_core),
                    subtitle = "spkprsnts/webdav-tunnel",
                    url = "https://github.com/spkprsnts/webdav-tunnel",
                    containerColor = containerColor,
                    onHaptic = { HapticUtil.perform(context, HapticUtil.Pattern.SELECTION) },
                    onOpen = { uriHandler.openUri(it) }
                )
            }

            item {
                RepoLinkItem(
                    title = stringResource(R.string.openflux_core),
                    subtitle = "p1neappleXpress/OpenFlux",
                    url = "https://github.com/p1neappleXpress/OpenFlux",
                    containerColor = containerColor,
                    onHaptic = { HapticUtil.perform(context, HapticUtil.Pattern.SELECTION) },
                    onOpen = { uriHandler.openUri(it) }
                )
            }

            item {
                RepoLinkItem(
                    title = stringResource(R.string.csqtt_core),
                    subtitle = "Afteroid/csqttr",
                    url = "https://github.com/Afteroid/csqttr",
                    containerColor = containerColor,
                    onHaptic = { HapticUtil.perform(context, HapticUtil.Pattern.SELECTION) },
                    onOpen = { uriHandler.openUri(it) }
                )
            }

            item {
                RepoLinkItem(
                    title = stringResource(R.string.socks2tun),
                    subtitle = "spkprsnts/socks2tun",
                    url = "https://github.com/spkprsnts/socks2tun",
                    containerColor = containerColor,
                    onHaptic = { HapticUtil.perform(context, HapticUtil.Pattern.SELECTION) },
                    onOpen = { uriHandler.openUri(it) }
                )
            }

            item {
                RepoLinkItem(
                    title = stringResource(R.string.xray_core_name),
                    subtitle = "spkprsnts/vless-client",
                    url = "https://github.com/spkprsnts/vless-client",
                    containerColor = containerColor,
                    onHaptic = { HapticUtil.perform(context, HapticUtil.Pattern.SELECTION) },
                    onOpen = { uriHandler.openUri(it) }
                )
            }

            item {
                RepoLinkItem(
                    title = stringResource(R.string.xray_core_original),
                    subtitle = "XTLS/Xray-core",
                    url = "https://github.com/XTLS/Xray-core",
                    containerColor = containerColor,
                    onHaptic = { HapticUtil.perform(context, HapticUtil.Pattern.SELECTION) },
                    onOpen = { uriHandler.openUri(it) }
                )
            }

            item {
                RepoLinkItem(
                    title = stringResource(R.string.hev_socks5_tunnel),
                    subtitle = "heiher/hev-socks5-tunnel",
                    url = "https://github.com/heiher/hev-socks5-tunnel",
                    containerColor = containerColor,
                    onHaptic = { HapticUtil.perform(context, HapticUtil.Pattern.SELECTION) },
                    onOpen = { uriHandler.openUri(it) }
                )
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

// --- Repo Link Item Component ---
@Composable
private fun RepoLinkItem(
    title: String,
    subtitle: String,
    url: String,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    onHaptic: () -> Unit,
    onOpen: (String) -> Unit
) {
    // A plain list item: headline/supporting typography, padding and the press morph from the
    // list tokens; one accessibility node reading the name, the repo and "open".
    ListItem(
        onClick = {
            onHaptic()
            onOpen(url)
        },
        modifier = Modifier.fillMaxWidth(),
        supportingContent = { Text(subtitle) },
        trailingContent = {
            Icon(
                painter = painterResource(R.drawable.open_in_new_24px),
                contentDescription = stringResource(R.string.btn_open),
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary
            )
        },
        colors = ListItemDefaults.colors(containerColor = containerColor)
    ) {
        Text(title)
    }
}
