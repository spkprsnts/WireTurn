package com.wireturn.app.ui.screens.kernel

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.wireturn.app.R
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.LabelGroup
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.StandardLeadingIcon
import com.wireturn.app.ui.TextFieldRow
import com.wireturn.app.ui.activities.kernel.VkLoginActivity
import com.wireturn.app.ui.redact

/**
 * A profile's VK access token - typed in, or got by signing in to VK (VkLoginActivity), which hands
 * it back into the field. CSQTT's account mode and qWDTT's "by token" both run on one. Blank runs
 * with the settings' token (ClientConfig.defaultVkToken) when there is one ([hasDefaultToken]).
 * Items rather than a section, to sit in the group of the setting they serve.
 */
@Composable
fun VkTokenItems(
    token: String,
    onTokenChange: (String) -> Unit,
    // The token as the client takes it (an access_token cut out of a pasted redirect) - blank is
    // an error unless the settings have one.
    cleanToken: String,
    hasDefaultToken: Boolean,
    isModified: Boolean,
    isPrivacyActive: Boolean
) {
    val context = LocalContext.current
    val loginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        result.data?.getStringExtra(VkLoginActivity.EXTRA_TOKEN)?.let(onTokenChange)
    }

    SectionItem {
        TextFieldRow(
            label = stringResource(R.string.csqtt_vk_token_label),
            value = token.redact(isPrivacyActive),
            onValueChange = { if (!isPrivacyActive) onTokenChange(it) },
            readOnly = isPrivacyActive,
            isError = cleanToken.isEmpty() && !hasDefaultToken,
            placeholder = if (hasDefaultToken) stringResource(R.string.csqtt_vk_token_default) else "",
            isModified = isModified,
            privacyMode = isPrivacyActive,
            isSecret = true,
            supportingText = stringResource(R.string.csqtt_vk_token_desc)
        )
    }
    if (!isPrivacyActive) SectionItem(
        onClick = {
            HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
            loginLauncher.launch(Intent(context, VkLoginActivity::class.java))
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
}
