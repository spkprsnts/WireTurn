package com.wireturn.app.ui.screens.kernel

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.wireturn.app.R
import com.wireturn.app.data.kernel.GoDns
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.LabelGroupDefaults
import com.wireturn.app.ui.RowLabel
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.SelectionDialog
import com.wireturn.app.ui.SupportingText
import com.wireturn.app.ui.TextInputDialog

// The list's last item: the user's own servers, typed in after it's picked.
private const val CUSTOM = ""

/**
 * qWDTT's resolver for its VK requests (QwdttConfig.goDns): picked from the core's presets, or
 * "Custom..." - servers typed in a dialog, kept as custom:/doh: (GoDns).
 */
@Composable
fun GoDnsItem(
    value: String,
    onValueChange: (String) -> Unit,
    isModified: Boolean
) {
    val context = LocalContext.current
    val label = stringResource(R.string.qwdtt_go_dns_label)
    val custom = GoDns.custom(value)
    var choosing by rememberSaveable { mutableStateOf(false) }
    var typing by rememberSaveable { mutableStateOf(false) }

    SectionItem(chevron = true, onClick = {
        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
        choosing = true
    }) {
        Column {
            RowLabel(text = label, isModified = isModified)
            Spacer(Modifier.height(LabelGroupDefaults.SupportingGap))
            SupportingText(custom ?: presetName(GoDns.preset(value) ?: GoDns.DEFAULT))
            Spacer(Modifier.height(4.dp))
            SupportingText(stringResource(R.string.qwdtt_go_dns_desc))
        }
    }

    if (choosing) {
        SelectionDialog(
            title = label,
            description = stringResource(R.string.qwdtt_go_dns_help),
            items = GoDns.PRESETS + CUSTOM,
            isSelected = { if (it == CUSTOM) custom != null else it == GoDns.preset(value) },
            onSelect = { if (it == CUSTOM) typing = true else onValueChange(it) },
            onDismiss = { choosing = false }
        ) { item, _ ->
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(if (item == CUSTOM) stringResource(R.string.qwdtt_go_dns_custom) else presetName(item))
                if (item == CUSTOM && custom != null) SupportingText(custom)
            }
        }
    }

    if (typing) {
        TextInputDialog(
            title = stringResource(R.string.qwdtt_go_dns_custom_title),
            initial = custom.orEmpty(),
            onConfirm = {
                onValueChange(GoDns.fromCustom(it))
                typing = false
            },
            onDismiss = { typing = false },
            placeholder = "1.1.1.1, 8.8.8.8",
            supportingText = stringResource(R.string.qwdtt_go_dns_custom_desc),
            isValid = GoDns::isValidCustom
        )
    }
}

@Composable
private fun presetName(preset: String): String {
    val yandex = stringResource(R.string.qwdtt_go_dns_yandex)
    return when (preset) {
        "yandex" -> yandex
        "doh-yandex" -> "$yandex (DoH)"
        "cloudflare" -> "Cloudflare"
        "doh-cloudflare" -> "Cloudflare (DoH)"
        "google" -> "Google"
        "doh-google" -> "Google (DoH)"
        "operator" -> stringResource(R.string.qwdtt_go_dns_operator)
        else -> preset
    }
}
