package com.wireturn.app.ui.activities

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.res.stringResource
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wireturn.app.R
import com.wireturn.app.data.SubscriptionSettings
import com.wireturn.app.domain.GeoResourceSet
import com.wireturn.app.domain.RoutingSettings
import com.wireturn.app.ui.screens.RoutingImportedDns
import com.wireturn.app.ui.screens.RoutingScreen
import com.wireturn.app.ui.subscriptionLockNote
import com.wireturn.app.ui.theme.WireturnTheme
import com.wireturn.app.viewmodel.MainViewModel

/** The routing rules, saved on their own (see AppPreferences.XRAY_ROUTING). */
class RoutingActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        splashScreen.setKeepOnScreenCondition { !viewModel.isInitialized.value }

        setContent {
            val isInitialized by viewModel.isInitialized.collectAsStateWithLifecycle()
            // The user's own rules, read once: what the screen edits.
            val initial by produceState<RoutingSettings?>(null) { value = viewModel.loadUserRoutingSettings() }
            val routing = initial
            if (!isInitialized || routing == null) return@setContent

            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val dynamicTheme by viewModel.dynamicTheme.collectAsStateWithLifecycle()
            val effective by viewModel.routingSettings.collectAsStateWithLifecycle()
            val xraySettings by viewModel.xraySettings.collectAsStateWithLifecycle()
            val privacyMode by viewModel.privacyMode.collectAsStateWithLifecycle()
            val geoAssetsInstalledTick by viewModel.geoAssetsInstalledTick.collectAsStateWithLifecycle()
            val customGeoSources by viewModel.customGeoSources.collectAsStateWithLifecycle()
            val activeSubSettings by viewModel.activeSubscriptionSettings.collectAsStateWithLifecycle()
            val activeXrayConfigProfile by viewModel.activeXrayConfigProfile.collectAsStateWithLifecycle()
            val geoAssetsState by viewModel.geoAssetsState.collectAsStateWithLifecycle()
            val geoAssetsProgress by viewModel.geoAssetsProgress.collectAsStateWithLifecycle()
            val missingGeo by viewModel.missingGeo.collectAsStateWithLifecycle()
            // Derived from the tick so the content below re-reads them after a download or delete.
            val geoAssetsInstalled = geoAssetsInstalledTick.let { viewModel.geoAssetsInstalled() }
            val geoAssetsInstalledAt = geoAssetsInstalledTick.let { viewModel.geoAssetsInstalledAt() }
            val cachedGeoIds = geoAssetsInstalledTick.let {
                (GeoResourceSet.BUILT_IN + customGeoSources).filter(viewModel::geoAssetsCached).map { it.id }.toSet()
            }
            val routingPresets by viewModel.routingPresets.collectAsStateWithLifecycle()

            WireturnTheme(themeMode = themeMode, dynamicColor = dynamicTheme) {
                // A profile's own Xray config runs its routing instead; a subscription's routing
                // (or routing off) replaces these rules - see SubscriptionSettings.applyTo.
                val lockNote = activeXrayConfigProfile?.let {
                    stringResource(R.string.xray_settings_profile_lock, it.profileName)
                } ?: subscriptionLockNote(activeSubSettings, ::subscriptionSetsRouting)
                RoutingScreen(
                    initial = routing,
                    effective = effective,
                    lockNote = lockNote,
                    lockSubscriptionName = activeSubSettings
                        ?.takeIf { activeXrayConfigProfile == null && subscriptionSetsRouting(it.settings) }
                        ?.subscriptionName,
                    xrayConfigProfile = activeXrayConfigProfile,
                    dpiBypassOn = xraySettings.dpiBypass,
                    privacyMode = privacyMode,
                    geoVariant = xraySettings.geoVariant,
                    geoAssetsState = geoAssetsState,
                    geoAssetsProgress = geoAssetsProgress,
                    geoAssetsInstalled = geoAssetsInstalled,
                    geoAssetsInstalledAt = geoAssetsInstalledAt,
                    missingGeo = missingGeo,
                    customGeoSources = customGeoSources,
                    cachedGeoIds = cachedGeoIds,
                    savedPresets = routingPresets,
                    onSaveCustomGeoSource = { viewModel.saveCustomGeoSource(it) },
                    onDownloadGeoAssets = { viewModel.downloadGeoAssets(it) },
                    onSavePreset = { viewModel.saveRoutingPreset(it) },
                    onDeletePreset = { viewModel.deleteRoutingPreset(it) },
                    onSave = { rules, dns ->
                        viewModel.saveRoutingSettings(rules)
                        if (dns != null) {
                            viewModel.updateXraySettings(
                                xraySettings.copy(
                                    dns = dns.dns ?: xraySettings.dns,
                                    fakeDns = dns.fakeDns ?: xraySettings.fakeDns
                                )
                            )
                            setResult(
                                RESULT_OK,
                                Intent().apply {
                                    dns.dns?.let { putExtra(EXTRA_DNS, it) }
                                    dns.fakeDns?.let { putExtra(EXTRA_FAKE_DNS, it) }
                                }
                            )
                        }
                        finish()
                    },
                    onBack = { finish() }
                )
            }
        }
    }

    // A subscription's routing (or routing off, or ByeDPI's sites) replaces the user's rules.
    private fun subscriptionSetsRouting(s: SubscriptionSettings): Boolean =
        s.routingEnabled == false || s.effectiveRouting != null || s.dpiBypassRoute != null

    /** Opens the rules; the result is the DNS an imported profile set, for the Xray settings' fields. */
    object Open : ActivityResultContract<Unit, RoutingImportedDns?>() {
        override fun createIntent(context: Context, input: Unit): Intent =
            Intent(context, RoutingActivity::class.java)

        override fun parseResult(resultCode: Int, intent: Intent?): RoutingImportedDns? {
            if (resultCode != RESULT_OK || intent == null) return null
            return RoutingImportedDns(
                dns = intent.getStringExtra(EXTRA_DNS),
                fakeDns = if (intent.hasExtra(EXTRA_FAKE_DNS)) intent.getBooleanExtra(EXTRA_FAKE_DNS, false) else null
            )
        }
    }

    private companion object {
        const val EXTRA_DNS = "routing_dns"
        const val EXTRA_FAKE_DNS = "routing_fake_dns"
    }
}
