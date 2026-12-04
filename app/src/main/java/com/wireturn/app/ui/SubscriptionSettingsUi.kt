package com.wireturn.app.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.wireturn.app.R
import com.wireturn.app.data.ActiveSubscriptionSettings
import com.wireturn.app.data.Subscription
import com.wireturn.app.data.SubscriptionSettings

@Composable
fun subscriptionSettingLabel(key: SubscriptionSettings.Key): String = stringResource(
    when (key) {
        SubscriptionSettings.Key.VPN -> R.string.sub_setting_vpn
        SubscriptionSettings.Key.PER_APP -> R.string.sub_setting_per_app
        SubscriptionSettings.Key.ROUTING -> R.string.sub_setting_routing
        SubscriptionSettings.Key.FRAGMENT -> R.string.sub_setting_fragment
        SubscriptionSettings.Key.DPI_BYPASS -> R.string.sub_setting_dpi_bypass
        SubscriptionSettings.Key.WATCHDOG -> R.string.sub_setting_watchdog
        SubscriptionSettings.Key.LAN -> R.string.sub_setting_lan
        SubscriptionSettings.Key.IPV6 -> R.string.sub_setting_ipv6
        SubscriptionSettings.Key.WAIT_FOR_NETWORK -> R.string.sub_setting_wait_for_network
        SubscriptionSettings.Key.RELOAD_ON_NETWORK_CHANGE -> R.string.sub_setting_reload_on_network_change
    }
)

@Composable
fun subscriptionSettingsList(keys: List<SubscriptionSettings.Key>): String =
    keys.map { subscriptionSettingLabel(it) }.joinToString(", ")

/**
 * Asks once whether [sub] may set the app settings it sends (Subscription.settingsAsked) - the
 * home screen's, for a subscription added any way: a link, the add screen, a refresh that
 * started sending them.
 */
@Composable
fun SubscriptionSettingsConsentDialog(
    sub: Subscription,
    onAnswer: (allowed: Boolean) -> Unit
) {
    val context = LocalContext.current
    AlertDialog(
        // Dismissing isn't an answer: it comes back next time.
        onDismissRequest = {},
        icon = { Icon(painterResource(R.drawable.settings_24px), contentDescription = null) },
        title = { Text(stringResource(R.string.sub_settings_consent_title, sub.name)) },
        text = {
            Text(
                stringResource(
                    R.string.sub_settings_consent_desc,
                    subscriptionSettingsList(sub.settings.keys)
                )
            )
        },
        confirmButton = {
            TextButton(onClick = {
                HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                onAnswer(true)
            }) { Text(stringResource(R.string.sub_settings_allow)) }
        },
        dismissButton = {
            TextButton(onClick = {
                HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                onAnswer(false)
            }) { Text(stringResource(R.string.sub_settings_deny)) }
        }
    )
}

/**
 * On a settings screen: which of its settings the selected profile's subscription sets right
 * now (only [keys] - the screen's own). The screen still shows and saves the user's values; they
 * run with other profiles.
 */
@Composable
fun SubscriptionSettingsNote(
    active: ActiveSubscriptionSettings?,
    keys: Set<SubscriptionSettings.Key>,
    modifier: Modifier = Modifier
) {
    val set = active?.settings?.keys?.filter { it in keys }.orEmpty()
    if (set.isEmpty()) return
    SectionItem(
        position = ItemPosition.Single,
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        modifier = modifier
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StandardLeadingIcon {
                Icon(
                    painter = painterResource(R.drawable.settings_24px),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
            LabelGroup(
                label = stringResource(R.string.sub_settings_note_title, active!!.subscriptionName),
                supportingText = stringResource(R.string.sub_settings_note_desc, subscriptionSettingsList(set)),
                labelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                supportingColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f)
            )
        }
    }
}
