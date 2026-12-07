package com.wireturn.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.wireturn.app.kernel.KernelRegistry
import com.wireturn.app.ui.ValidatorUtils
import com.wireturn.app.ui.activities.ProfileDialogActivity
import com.wireturn.app.viewmodel.VpnState
import com.wireturn.app.viewmodel.XrayState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

object NotificationHelper {
    const val NOTIFICATION_ID = 1
    const val CAPTCHA_NOTIFICATION_ID = 2
    const val ERROR_NOTIFICATION_ID = 3
    const val CHANNEL_ID = "CoreChannel"
    const val CAPTCHA_CHANNEL_ID = "CaptchaChannel"
    const val ERROR_CHANNEL_ID = "ErrorChannel"
    const val SUBSCRIPTION_CHANNEL_ID = "SubscriptionChannel"

    // One per subscription, from here up - its id hashed into the range.
    private const val SUBSCRIPTION_NOTIFICATION_BASE_ID = 1000

    fun createChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)

        val channel = NotificationChannel(
            CHANNEL_ID,
            context.getString(R.string.notification_title),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notification_channel_description)
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)

        val captchaChannel = NotificationChannel(
            CAPTCHA_CHANNEL_ID,
            context.getString(R.string.captcha_channel_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.captcha_channel_description)
            enableLights(true)
            enableVibration(true)
        }
        nm.createNotificationChannel(captchaChannel)

        val errorChannel = NotificationChannel(
            ERROR_CHANNEL_ID,
            context.getString(R.string.error_notification_title),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            enableLights(true)
            enableVibration(true)
        }
        nm.createNotificationChannel(errorChannel)

        val subscriptionChannel = NotificationChannel(
            SUBSCRIPTION_CHANNEL_ID,
            context.getString(R.string.subscriptions_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT
        )
        nm.createNotificationChannel(subscriptionChannel)
    }

    fun buildNotification(context: Context): Notification {
        val openAppIntent =
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE)
            }

        val statusParts = mutableListOf<String>()

        val coreStatus = CoreServiceState.status.value
        val coreStatusText = CoreServiceState.statusText.value
        val coreSession = CoreServiceState.session.value
        val profileNameSnapshot = coreSession?.profileName
        val clientConfig = coreSession?.clientConfig
        val xrayState = XrayServiceState.state.value
        val xraySession = XrayServiceState.session.value
        val vlessProtocolLabel = xraySession?.vless?.vlessLink?.let {
            context.getString(
                ValidatorUtils.uriProtocolStringRes(it)
            )
        }
            ?: context.getString(R.string.vless)
        val vpnState = VpnServiceState.state.value
        val restartAttempt = CoreServiceState.restartAttempt.value

        if (coreStatus !is CoreStatus.Idle) {
            val pStatus = when {
                coreStatusText != null -> coreStatusText
                restartAttempt != null -> restartAttempt.label(context)
                coreStatus is CoreStatus.Suppressed -> {
                    if (xrayState == XrayState.Running || xrayState == XrayState.DirectRoute) context.getString(
                        R.string.direct_route_active
                    )
                    else context.getString(R.string.connecting)
                }

                else -> when (coreStatus) {
                    is CoreStatus.Connected -> context.getString(R.string.core_active)
                    is CoreStatus.Starting -> context.getString(R.string.starting)
                    is CoreStatus.Stopping -> context.getString(R.string.stopping)
                    is CoreStatus.Connecting -> context.getString(R.string.connecting)
                    is CoreStatus.WaitingForNetwork -> context.getString(R.string.status_waiting_for_network)
                    is CoreStatus.CaptchaRequired -> context.getString(R.string.core_captcha_required)
                    is CoreStatus.Error -> coreStatus.message
                }
            }
            if (pStatus.isNotEmpty()) statusParts.add(pStatus)
        }

        val xrayProtocolLabel = when {
            clientConfig?.kernelVariant?.isSocks5Native == true -> {
                when (xrayState) {
                    XrayState.DirectRoute -> vlessProtocolLabel
                    XrayState.Running -> context.getString(R.string.socks5)
                    XrayState.Starting, XrayState.Connecting -> context.getString(R.string.socks5)
                    else -> null
                }
            }

            xrayState == XrayState.Running || xrayState == XrayState.DirectRoute || xrayState == XrayState.Starting || xrayState == XrayState.Connecting -> {
                if (xraySession?.vless != null) vlessProtocolLabel
                else context.getString(R.string.wg_short)
            }

            else -> null
        }

        if (xrayProtocolLabel != null) {
            statusParts.add(xrayProtocolLabel)
        }
        if (vpnState == VpnState.Running || vpnState == VpnState.Starting) {
            statusParts.add(context.getString(R.string.vpn_short))
        }

        val contentText = if (statusParts.isEmpty()) {
            context.getString(R.string.stopping)
        } else {
            statusParts.joinToString(" • ")
        }

        val limitedProfileName = profileNameSnapshot?.take(15)
        val kernelPart = clientConfig?.let {
            KernelRegistry.get(it.kernelVariant).description(context, it.kernelConfig)
        }
        val subText = listOfNotNull(limitedProfileName, kernelPart).joinToString(" • ")

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setContentTitle(context.getString(R.string.notification_title))
            .setContentText(contentText)
            .setSubText(subText)
            .setSmallIcon(R.drawable.ic_launcher_small)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setSound(null)
            .setContentIntent(openAppIntent)

        if (coreStatus !is CoreStatus.Idle || xrayState != XrayState.Idle) {
            val stopCoreIntent = CoreActionReceiver.intent(
                context, NotificationActionReceiver::class.java, CoreActionReceiver.STOP_CORE
            )
            val stopCorePendingIntent = PendingIntent.getBroadcast(
                context,
                100,
                stopCoreIntent,
                PendingIntent.FLAG_IMMUTABLE
            )

            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                context.getString(R.string.core_stop),
                stopCorePendingIntent
            )

            val changeProfileIntent = Intent(context, ProfileDialogActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val changeProfilePendingIntent = PendingIntent.getActivity(
                context,
                103,
                changeProfileIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                android.R.drawable.ic_menu_manage,
                context.getString(R.string.notification_btn_change_profile),
                changeProfilePendingIntent
            )
        }

        if (vpnState != VpnState.Idle) {
            val stopVpnIntent = CoreActionReceiver.intent(
                context, NotificationActionReceiver::class.java, CoreActionReceiver.STOP_VPN
            )
            val stopVpnPendingIntent = PendingIntent.getBroadcast(
                context,
                101,
                stopVpnIntent,
                PendingIntent.FLAG_IMMUTABLE
            )

            builder.addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                context.getString(R.string.vpn_stop),
                stopVpnPendingIntent
            )
        } else if (xrayState != XrayState.Idle) {
            val startVpnIntent = CoreActionReceiver.intent(
                context, NotificationActionReceiver::class.java, CoreActionReceiver.START_VPN
            )
            val startVpnPendingIntent = PendingIntent.getBroadcast(
                context,
                102,
                startVpnIntent,
                PendingIntent.FLAG_IMMUTABLE
            )

            builder.addAction(
                android.R.drawable.ic_menu_add,
                context.getString(R.string.vpn_start),
                startVpnPendingIntent
            )
        }

        return builder.build()
    }

    // partial: the tunnel still works on its other streams (see CaptchaSession.partial).
    fun notifyCaptcha(context: Context, url: String, partial: Boolean) {
        val captchaIntent =
            Intent(context, com.wireturn.app.ui.activities.CaptchaActivity::class.java).apply {
                putExtra("CAPTCHA_URL", url)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
        val pendingIntent = PendingIntent.getActivity(
            context,
            1,
            captchaIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(context, CAPTCHA_CHANNEL_ID)
            .setContentTitle(
                context.getString(
                    if (partial) R.string.captcha_partial_title else R.string.captcha_notification_title
                )
            )
            .setContentText(
                context.getString(
                    if (partial) R.string.captcha_partial_notification_text else R.string.captcha_notification_text
                )
            )
            .setSmallIcon(R.drawable.ic_launcher_small)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)

        context.getSystemService(NotificationManager::class.java)
            .notify(CAPTCHA_NOTIFICATION_ID, builder.build())
    }

    fun cancelCaptchaNotification(context: Context) {
        context.getSystemService(NotificationManager::class.java)
            .cancel(CAPTCHA_NOTIFICATION_ID)
    }

    fun notifyError(context: Context, message: String) {
        val openAppIntent =
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                PendingIntent.getActivity(context, 2, it, PendingIntent.FLAG_IMMUTABLE)
            }

        val builder = NotificationCompat.Builder(context, ERROR_CHANNEL_ID)
            .setContentTitle(context.getString(R.string.error_notification_title))
            .setContentText(message)
            .setSmallIcon(R.drawable.error_24px)
            .setContentIntent(openAppIntent)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)

        context.getSystemService(NotificationManager::class.java)
            .notify(ERROR_NOTIFICATION_ID, builder.build())
    }

    /**
     * The provider asked to be reminded (Happ's notification-subs-expire): [daysLeft], 1 to 3.
     * False when it can't be shown (notifications or the channel turned off) - so it's tried
     * again later, not counted as the day's.
     */
    fun notifySubscriptionExpiring(context: Context, subscriptionId: String, name: String, daysLeft: Int): Boolean {
        // The channels are otherwise made when a tunnel starts - this may come with none running.
        createChannel(context)
        val nm = context.getSystemService(NotificationManager::class.java)
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        if (nm.getNotificationChannel(SUBSCRIPTION_CHANNEL_ID)?.importance == NotificationManager.IMPORTANCE_NONE) return false
        val openAppIntent =
            context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                PendingIntent.getActivity(context, 3, it, PendingIntent.FLAG_IMMUTABLE)
            }
        val builder = NotificationCompat.Builder(context, SUBSCRIPTION_CHANNEL_ID)
            .setContentTitle(name)
            .setContentText(
                context.resources.getQuantityString(R.plurals.subscription_expires_in_days, daysLeft, daysLeft)
            )
            .setSmallIcon(R.drawable.ic_launcher_small)
            .setContentIntent(openAppIntent)
            .setAutoCancel(true)
        nm.notify(SUBSCRIPTION_NOTIFICATION_BASE_ID + (subscriptionId.hashCode() and 0xFFF), builder.build())
        return true
    }

    fun cancelErrorNotification(context: Context) {
        context.getSystemService(NotificationManager::class.java)
            .cancel(ERROR_NOTIFICATION_ID)
    }

    /**
     * Запускает наблюдение за всеми состояниями, влияющими на уведомление.
     * Достаточно вызвать в onCreate любого сервиса, который держит уведомление.
     */
    fun observeStates(context: Context, scope: CoroutineScope): Job {
        return scope.launch {
            combine(
                listOf(
                    CoreServiceState.status,
                    CoreServiceState.restartAttempt,
                    CoreServiceState.statusText,
                    CoreServiceState.session,
                    XrayServiceState.state,
                    XrayServiceState.session,
                    VpnServiceState.state
                )
            ) { _ ->
                updateNotification(context)
            }.collect()
        }
    }

    fun updateNotification(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        val status = CoreServiceState.status.value
        if (status !is CoreStatus.Idle ||
            XrayServiceState.state.value != XrayState.Idle ||
            VpnServiceState.state.value != VpnState.Idle
        ) {
            nm.notify(NOTIFICATION_ID, buildNotification(context))
        } else {
            nm.cancel(NOTIFICATION_ID)
        }
        // Также запрашиваем обновление плитки в шторке, чтобы они всегда были синхронны
        CoreTileService.requestUpdate(context)
    }
}
