package com.wireturn.app

import android.app.Application
import com.wireturn.app.data.AppPreferences
import com.wireturn.app.domain.SubscriptionExpiryReminder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class WireTurnApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        // Process-wide rather than tied to a screen: CoreService/XrayService log with no UI
        // around (auto-launch, quick-settings tile, dual-route fallback), and AppLogsState drops
        // lines below this level as they're written.
        val prefs = AppPreferences(this)
        appScope.launch {
            prefs.logsMinLevelFlow.collect { AppLogsState.setMinLevel(it) }
        }
        // The background expiry check, while some subscription asks for reminders.
        appScope.launch {
            prefs.subscriptionsFlow.map { subs -> subs.any { it.notifyExpiry } }
                .distinctUntilChanged()
                .collect { SubscriptionExpiryReminder.schedule(this@WireTurnApp, it) }
        }
    }
}
