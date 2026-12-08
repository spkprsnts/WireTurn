package com.wireturn.app.domain

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.wireturn.app.AppLogsState
import com.wireturn.app.NotificationHelper
import com.wireturn.app.data.AppPreferences
import com.wireturn.app.data.ExpiryNotice
import com.wireturn.app.data.Subscription
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.TimeUnit

/**
 * Happ's notification-subs-expire: a notification once a day in a subscription's last 3, not
 * after it has run out. Checked by ProfileManager's update loop while the app is open, and by a
 * periodic background job ([schedule]) while it isn't - the reminder matters most when nobody
 * opens the app.
 */
object SubscriptionExpiryReminder {
    private const val DAY_MS = 24L * 60 * 60 * 1000

    // A little short of a day, so the time doesn't creep later with each check's delay.
    private const val REPEAT_AFTER_MS = DAY_MS - 60 * 60 * 1000

    // The background check: a reminder at most this late - the daily one comes in its window.
    private const val CHECK_EVERY_HOURS = 6L
    private const val WORK_NAME = "subscription_expiry_reminder"

    // The update loop and the background job may check at the same moment - one reminder each.
    private val mutex = Mutex()

    /** The subscriptions due a reminder at [now], each with its days left, 1 to 3. */
    internal fun due(subscriptions: List<Subscription>, now: Long): List<Pair<Subscription, Int>> =
        subscriptions.mapNotNull { sub ->
            if (!sub.notifyExpiry || sub.expiresAt <= now || !ExpiryNotice.isDue(sub.expiresAt, now)) return@mapNotNull null
            if (now - sub.expiryNotifiedAt < REPEAT_AFTER_MS) return@mapNotNull null
            sub to ((sub.expiresAt - now + DAY_MS - 1) / DAY_MS).toInt().coerceIn(1, 3)
        }

    /**
     * Sends the reminders due now; one that can't be shown is tried again at the next check. Never
     * throws but to cancel: ProfileManager's update loop would end with it, every auto-update too.
     */
    suspend fun check(context: Context, prefs: AppPreferences, now: Long = System.currentTimeMillis()) =
        mutex.withLock {
            try {
                due(prefs.subscriptionsFlow.first(), now).forEach { (sub, daysLeft) ->
                    val shown = NotificationHelper.notifySubscriptionExpiring(context, sub.id, sub.name, daysLeft)
                    AppLogsState.addLog(
                        "Subscription (${sub.name.ifBlank { "?" }}): expiry reminder " +
                                if (shown) "shown" else "not shown - notifications are off"
                    )
                    if (shown) {
                        prefs.updateSubscriptions { current ->
                            current.map { if (it.id == sub.id) it.copy(expiryNotifiedAt = now) else it }
                        }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogsState.addLog("Subscription expiry reminder failed: ${e.javaClass.simpleName}")
            }
        }

    /** The background check on while any subscription asks for reminders ([needed]), off otherwise. */
    fun schedule(context: Context, needed: Boolean) {
        val workManager = WorkManager.getInstance(context)
        if (!needed) {
            workManager.cancelUniqueWork(WORK_NAME)
            return
        }
        // KEEP: one already scheduled stays on its timing - each app start doesn't push it back.
        workManager.enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<Worker>(CHECK_EVERY_HOURS, TimeUnit.HOURS).build()
        )
    }

    class Worker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            check(applicationContext, AppPreferences(applicationContext))
            return Result.success()
        }
    }
}
