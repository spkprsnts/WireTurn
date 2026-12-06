package com.wireturn.app.ui.activities

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wireturn.app.R
import com.wireturn.app.ui.AppTopAppBar
import com.wireturn.app.ui.DigitsInput
import com.wireturn.app.ui.ExpandableSection
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.ItemPosition
import com.wireturn.app.ui.LabelGroup
import com.wireturn.app.ui.ScreenSubtitle
import com.wireturn.app.ui.SectionGroup
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.SubscriptionUserAgentDialog
import com.wireturn.app.ui.SwitchRow
import com.wireturn.app.ui.TextFieldRow
import com.wireturn.app.ui.ValidatorUtils
import com.wireturn.app.ui.subscriptionSettingsList
import com.wireturn.app.ui.subscriptionUserAgentLabel
import com.wireturn.app.ui.theme.WireturnTheme
import com.wireturn.app.viewmodel.MainViewModel

class SubscriptionConfigActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        splashScreen.setKeepOnScreenCondition { !viewModel.isInitialized.value }

        val subId = intent.getStringExtra("EXTRA_SUB_ID") ?: run {
            finish()
            return
        }

        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val dynamicTheme by viewModel.dynamicTheme.collectAsStateWithLifecycle()
            val subscriptions by viewModel.subscriptions.collectAsStateWithLifecycle()
            val isInitialized by viewModel.isInitialized.collectAsStateWithLifecycle()

            val sub = subscriptions.find { it.id == subId }

            if (!isInitialized || sub == null) {
                if (isInitialized) {
                    androidx.compose.runtime.LaunchedEffect(Unit) {
                        finish()
                    }
                }
                return@setContent
            }

            val context = LocalContext.current
            val topAppBarState = rememberTopAppBarState()
            val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
                state = topAppBarState,
                flingAnimationSpec = null
            )

            var url by remember(sub) { mutableStateOf(sub.url) }
            var autoUpdate by remember(sub) { mutableStateOf(sub.autoUpdate) }
            var onlyUpdateIfSelected by remember(sub) { mutableStateOf(sub.onlyUpdateIfSelected) }
            var requireTunnelForUpdate by remember(sub) { mutableStateOf(sub.requireTunnelForUpdate) }
            var updateIntervalMinutes by remember(sub) { mutableIntStateOf(sub.updateIntervalMinutes) }
            var userAgent by remember(sub) { mutableStateOf(sub.userAgent) }
            var settingsAllowed by remember(sub) { mutableStateOf(sub.settingsAllowed) }
            var sendHwid by remember(sub) { mutableStateOf(!sub.hwidDisabled) }
            val subSettingsKeys = remember(sub) { sub.settings.keys }
            val showUserAgentDialog = remember { mutableStateOf(false) }

            val isUrlValid = url.isNotBlank() && ValidatorUtils.isValidUrl(url)
            val isIntervalValid = !autoUpdate || updateIntervalMinutes >= 20
            val isModified = url != sub.url ||
                    autoUpdate != sub.autoUpdate ||
                    onlyUpdateIfSelected != sub.onlyUpdateIfSelected ||
                    requireTunnelForUpdate != sub.requireTunnelForUpdate ||
                    updateIntervalMinutes != sub.updateIntervalMinutes ||
                    userAgent != sub.userAgent ||
                    settingsAllowed != sub.settingsAllowed ||
                    sendHwid != !sub.hwidDisabled

            val showExitDialog = remember { mutableStateOf(false) }
            val showDeleteConfirm = remember { mutableStateOf(false) }

            val handleBack = {
                if (isModified) {
                    showExitDialog.value = true
                } else {
                    finish()
                }
            }

            BackHandler(onBack = handleBack)

            WireturnTheme(themeMode = themeMode, dynamicColor = dynamicTheme) {
                Scaffold(
                    modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
                    topBar = {
                        AppTopAppBar(
                            title = stringResource(R.string.subscription_settings),
                            onBack = handleBack,
                            scrollBehavior = scrollBehavior
                        )
                    },
                    floatingActionButton = {
                        AnimatedVisibility(
                            visible = isModified && isUrlValid && isIntervalValid,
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
                                onClick = {
                                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                                    // Onto the stored entry, not the copy this screen opened with: a
                                    // refresh meanwhile (traffic, profiles, update time) must stay.
                                    viewModel.updateSubscriptionById(sub.id) {
                                        it.copy(
                                            url = url,
                                            autoUpdate = autoUpdate,
                                            onlyUpdateIfSelected = onlyUpdateIfSelected,
                                            requireTunnelForUpdate = requireTunnelForUpdate,
                                            updateIntervalMinutes = updateIntervalMinutes,
                                            userAgent = userAgent,
                                            settingsAllowed = settingsAllowed,
                                            hwidDisabled = !sendHwid,
                                            // An answer here is one - the home screen won't ask.
                                            settingsAsked = it.settingsAsked ||
                                                    settingsAllowed != sub.settingsAllowed
                                        )
                                    }
                                    finish()
                                },
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                icon = {
                                    Icon(
                                        painterResource(R.drawable.save_24px),
                                        contentDescription = null
                                    )
                                },
                                text = { Text(stringResource(R.string.btn_save)) }
                            )
                        }
                    }
                ) { padding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        ScreenSubtitle(sub.name)

                        SectionGroup(title = stringResource(R.string.subscription_info)) {
                            SectionItem(position = ItemPosition.Top) {
                                TextFieldRow(
                                    label = stringResource(R.string.freeturn_sub_label),
                                    value = url,
                                    onValueChange = { url = it },
                                    isModified = url != sub.url,
                                    isError = url.isNotBlank() && !ValidatorUtils.isValidUrl(url),
                                    singleLine = false,
                                    minLines = 1,
                                    maxLines = 5
                                )
                            }
                            SectionItem(
                                chevron = true,
                                position = ItemPosition.Middle,
                                onClick = {
                                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                                    showUserAgentDialog.value = true
                                }
                            ) {
                                LabelGroup(
                                    label = stringResource(R.string.subscription_user_agent),
                                    supportingText = subscriptionUserAgentLabel(userAgent),
                                    isModified = userAgent != sub.userAgent
                                )
                            }
                            // On while the provider requires it (Subscription.hwidRequired), whatever
                            // was chosen here - kept for when it stops.
                            SectionItem(
                                position = ItemPosition.Bottom,
                                lockedBy = if (sub.hwidRequired) stringResource(R.string.subscription_hwid_required) else null,
                                onClick = {
                                    val next = !sendHwid
                                    HapticUtil.perform(
                                        context,
                                        if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                                    )
                                    sendHwid = next
                                }
                            ) {
                                SwitchRow(
                                    label = stringResource(R.string.subscription_send_hwid),
                                    supportingText = stringResource(R.string.subscription_send_hwid_desc),
                                    checked = sendHwid || sub.hwidRequired,
                                    onCheckedChange = { sendHwid = it },
                                    isModified = sendHwid != !sub.hwidDisabled
                                )
                            }
                        }

                        if (showUserAgentDialog.value) {
                            SubscriptionUserAgentDialog(
                                current = userAgent,
                                onSelect = {
                                    userAgent = it
                                    showUserAgentDialog.value = false
                                },
                                onDismiss = { showUserAgentDialog.value = false }
                            )
                        }

                        SectionGroup(title = stringResource(R.string.auto_update)) {
                            SectionItem(
                                position = ItemPosition.Top,
                                onClick = {
                                    val next = !requireTunnelForUpdate
                                    HapticUtil.perform(
                                        context,
                                        if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                                    )
                                    requireTunnelForUpdate = next
                                }
                            ) {
                                SwitchRow(
                                    label = stringResource(R.string.update_require_tunnel),
                                    supportingText = stringResource(R.string.update_require_tunnel_desc),
                                    checked = requireTunnelForUpdate,
                                    onCheckedChange = { requireTunnelForUpdate = it },
                                    isModified = requireTunnelForUpdate != sub.requireTunnelForUpdate
                                )
                            }

                            SectionItem(
                                position = if (autoUpdate) ItemPosition.Middle else ItemPosition.Bottom,
                                onClick = {
                                    val next = !autoUpdate
                                    HapticUtil.perform(
                                        context,
                                        if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                                    )
                                    autoUpdate = next
                                }
                            ) {
                                SwitchRow(
                                    label = stringResource(R.string.auto_update),
                                    checked = autoUpdate,
                                    onCheckedChange = { autoUpdate = it },
                                    isModified = autoUpdate != sub.autoUpdate
                                )
                            }

                            ExpandableSection(visible = autoUpdate) {
                                SectionGroup {
                                    SectionItem(
                                        position = ItemPosition.Middle,
                                        onClick = {
                                            val next = !onlyUpdateIfSelected
                                            HapticUtil.perform(
                                                context,
                                                if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                                            )
                                            onlyUpdateIfSelected = next
                                        }
                                    ) {
                                        SwitchRow(
                                            label = stringResource(R.string.auto_update_only_if_selected),
                                            supportingText = stringResource(R.string.auto_update_only_if_selected_desc),
                                            checked = onlyUpdateIfSelected,
                                            onCheckedChange = { onlyUpdateIfSelected = it },
                                            isModified = onlyUpdateIfSelected != sub.onlyUpdateIfSelected
                                        )
                                    }
                                    SectionItem(position = ItemPosition.Bottom) {
                                        TextFieldRow(
                                            label = stringResource(R.string.update_interval_min),
                                            value = if (updateIntervalMinutes == 0) "" else updateIntervalMinutes.toString(),
                                            inputTransformation = DigitsInput,
                                            onValueChange = {
                                                updateIntervalMinutes = it.toIntOrNull() ?: 0
                                            },
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                            isError = updateIntervalMinutes < 20,
                                            isModified = updateIntervalMinutes != sub.updateIntervalMinutes,
                                            supportingText = if (updateIntervalMinutes < 20) stringResource(
                                                R.string.update_interval_min_error
                                            ) else null
                                        )
                                    }
                                }
                            }
                        }

                        // Only for one that sends any - see SubscriptionSettings.
                        if (subSettingsKeys.isNotEmpty()) {
                            SectionGroup(title = stringResource(R.string.sub_settings_section)) {
                                SectionItem(
                                    position = ItemPosition.Single,
                                    onClick = {
                                        val next = !settingsAllowed
                                        HapticUtil.perform(
                                            context,
                                            if (next) HapticUtil.Pattern.TOGGLE_ON else HapticUtil.Pattern.TOGGLE_OFF
                                        )
                                        settingsAllowed = next
                                    }
                                ) {
                                    SwitchRow(
                                        label = stringResource(R.string.sub_settings_allow_label),
                                        supportingText = stringResource(
                                            R.string.sub_settings_allow_desc,
                                            subscriptionSettingsList(subSettingsKeys)
                                        ),
                                        checked = settingsAllowed,
                                        onCheckedChange = { settingsAllowed = it },
                                        isModified = settingsAllowed != sub.settingsAllowed
                                    )
                                }
                            }
                        }

                        SectionGroup {
                            SectionItem(
                                position = ItemPosition.Single,
                                onClick = {
                                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                                    showDeleteConfirm.value = true
                                }
                            ) {
                                Text(
                                    text = stringResource(R.string.profile_delete),
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(vertical = 4.dp)
                                )
                            }
                        }
                    }

                    if (showDeleteConfirm.value) {
                        AlertDialog(
                            onDismissRequest = { showDeleteConfirm.value = false },
                            title = {
                                Text(
                                    stringResource(
                                        R.string.subscription_delete_confirm,
                                        sub.name
                                    )
                                )
                            },
                            text = { Text(stringResource(R.string.subscription_delete_desc)) },
                            confirmButton = {
                                TextButton(
                                    onClick = {
                                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                                        viewModel.deleteSubscription(sub.id)
                                        finish()
                                    }
                                ) {
                                    Text(
                                        stringResource(R.string.profile_delete),
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showDeleteConfirm.value = false }) {
                                    Text(stringResource(R.string.cancel))
                                }
                            }
                        )
                    }

                    if (showExitDialog.value) {
                        AlertDialog(
                            onDismissRequest = { showExitDialog.value = false },
                            title = { Text(stringResource(R.string.exit_without_saving_title)) },
                            text = { Text(stringResource(R.string.exit_without_saving_desc)) },
                            confirmButton = {
                                TextButton(onClick = { finish() }) {
                                    Text(stringResource(R.string.btn_exit))
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { showExitDialog.value = false }) {
                                    Text(stringResource(R.string.cancel))
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}
