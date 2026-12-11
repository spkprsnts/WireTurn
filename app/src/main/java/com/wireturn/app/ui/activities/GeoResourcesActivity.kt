package com.wireturn.app.ui.activities

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wireturn.app.domain.GeoResourceSet
import com.wireturn.app.ui.screens.GeoResourcesScreen
import com.wireturn.app.ui.theme.WireturnTheme
import com.wireturn.app.viewmodel.MainViewModel

/** The geo files: which set, downloading and deleting it. */
class GeoResourcesActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        splashScreen.setKeepOnScreenCondition { !viewModel.isInitialized.value }

        setContent {
            val isInitialized by viewModel.isInitialized.collectAsStateWithLifecycle()
            if (!isInitialized) return@setContent

            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val dynamicTheme by viewModel.dynamicTheme.collectAsStateWithLifecycle()
            val xraySettings by viewModel.xraySettings.collectAsStateWithLifecycle()
            val geoAssetsState by viewModel.geoAssetsState.collectAsStateWithLifecycle()
            val geoAssetsProgress by viewModel.geoAssetsProgress.collectAsStateWithLifecycle()
            val geoAssetsInstalledTick by viewModel.geoAssetsInstalledTick.collectAsStateWithLifecycle()
            val customGeoSources by viewModel.customGeoSources.collectAsStateWithLifecycle()
            // Derived from the tick so the content below re-reads them after a download or delete.
            val geoAssetsInstalled = geoAssetsInstalledTick.let { viewModel.geoAssetsInstalled() }
            val geoAssetsInstalledAt = geoAssetsInstalledTick.let { viewModel.geoAssetsInstalledAt() }
            val cachedIds = geoAssetsInstalledTick.let {
                (GeoResourceSet.BUILT_IN + customGeoSources).filter(viewModel::geoAssetsCached).map { it.id }.toSet()
            }

            WireturnTheme(themeMode = themeMode, dynamicColor = dynamicTheme) {
                GeoResourcesScreen(
                    geoVariant = xraySettings.geoVariant,
                    state = geoAssetsState,
                    progress = geoAssetsProgress,
                    installed = geoAssetsInstalled,
                    installedAt = geoAssetsInstalledAt,
                    customSources = customGeoSources,
                    cachedIds = cachedIds,
                    onDownload = { viewModel.downloadGeoAssets(it) },
                    onCancelDownload = { viewModel.cancelGeoAssetsDownload() },
                    onDelete = { viewModel.deleteGeoAssets() },
                    onSaveSource = { viewModel.saveCustomGeoSource(it) },
                    onDeleteSource = { viewModel.deleteCustomGeoSource(it) },
                    onBack = { finish() }
                )
            }
        }
    }
}
