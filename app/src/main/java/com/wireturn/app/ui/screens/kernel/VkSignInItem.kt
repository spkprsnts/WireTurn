package com.wireturn.app.ui.screens.kernel

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.wireturn.app.R
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.ItemPosition
import com.wireturn.app.ui.LabelGroup
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.StandardLeadingIcon
import com.wireturn.app.ui.activities.kernel.VkLoginActivity

/**
 * The app WebViews' VK session - what qWDTT's account mode and FreeTurn 5.0+ join calls as. Like
 * MailruSignInSection: sign in through VkLoginActivity, or, signed in, sign out after a confirmation
 * to take another account. One session for every profile, so it changes at once, with no Save.
 * An item rather than a section, to sit in the group of the setting it serves.
 */
@Composable
fun VkSignInItem(
    signInDescription: String,
    position: ItemPosition = ItemPosition.Middle
) {
    val context = LocalContext.current
    var signedIn by remember { mutableStateOf(VkLoginActivity.isSignedIn()) }
    var showSignOut by remember { mutableStateOf(false) }
    // The cookie jar is the whole app's: a captcha page or another screen may have changed it.
    LifecycleResumeEffect(Unit) {
        signedIn = VkLoginActivity.isSignedIn()
        onPauseOrDispose {}
    }
    val loginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { signedIn = VkLoginActivity.isSignedIn() }

    SectionItem(
        position = position,
        onClick = {
            HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
            if (signedIn) showSignOut = true
            else loginLauncher.launch(
                Intent(context, VkLoginActivity::class.java)
                    .putExtra(VkLoginActivity.EXTRA_SESSION_ONLY, true)
            )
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
                label = stringResource(if (signedIn) R.string.vk_signed_in else R.string.qwdtt_vk_signin),
                supportingText = if (signedIn) stringResource(R.string.vk_signed_in_desc) else signInDescription,
                modifier = Modifier.weight(1f)
            )
        }
    }

    if (showSignOut) {
        AlertDialog(
            onDismissRequest = { showSignOut = false },
            title = { Text(stringResource(R.string.vk_sign_out_title)) },
            text = { Text(stringResource(R.string.vk_sign_out_desc)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                        VkLoginActivity.signOut()
                        signedIn = false
                        showSignOut = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(R.string.openflux_mailru_sign_out)) }
            },
            dismissButton = {
                TextButton(onClick = { showSignOut = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}
