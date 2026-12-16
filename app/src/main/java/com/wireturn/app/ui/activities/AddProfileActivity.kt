@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class
)

package com.wireturn.app.ui.activities

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wireturn.app.R
import com.wireturn.app.domain.ImportStatus
import com.wireturn.app.domain.isLocalNetworkHost
import com.wireturn.app.kernel.FreeTurnKernel
import com.wireturn.app.ui.AppTopAppBar
import com.wireturn.app.ui.HapticUtil
import com.wireturn.app.ui.ItemPosition
import com.wireturn.app.ui.LabelGroup
import com.wireturn.app.ui.SectionGroup
import com.wireturn.app.ui.SectionItem
import com.wireturn.app.ui.StandardLeadingIcon
import com.wireturn.app.ui.SubscriptionUserAgentDialog
import com.wireturn.app.ui.activities.kernel.FreeTurnConfigActivity
import com.wireturn.app.ui.activities.kernel.OlcRtcConfigActivity
import com.wireturn.app.ui.activities.kernel.OpenFluxConfigActivity
import com.wireturn.app.ui.activities.kernel.QwdttConfigActivity
import com.wireturn.app.ui.activities.kernel.TurnableConfigActivity
import com.wireturn.app.ui.activities.kernel.WebdavConfigActivity
import com.wireturn.app.ui.screens.ProfileNameDialog
import com.wireturn.app.ui.screens.QrScannerDialog
import com.wireturn.app.ui.showExclusiveToast
import com.wireturn.app.ui.theme.WireturnTheme
import com.wireturn.app.viewmodel.MainViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private const val ACCESS_LOCAL_NETWORK_PERMISSION = "android.permission.ACCESS_LOCAL_NETWORK"

class AddProfileActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
            val dynamicTheme by viewModel.dynamicTheme.collectAsStateWithLifecycle()
            val scope = rememberCoroutineScope()
            val clipboard = LocalClipboard.current
            val context = androidx.compose.ui.platform.LocalContext.current

            var isImporting by remember { mutableStateOf(false) }
            val showQrScanner = remember { mutableStateOf(false) }
            val detectedKernelConfig =
                remember { mutableStateOf<ImportStatus.KernelConfigDetected?>(null) }

            val errorNoLink = stringResource(R.string.import_error_no_link)
            val errorInvalidProfile = stringResource(R.string.import_error_invalid_profile)
            val errorConnection = stringResource(R.string.import_error_connection)
            val errorEmpty = stringResource(R.string.import_error_empty)
            val amneziaWgUnsupported = stringResource(R.string.import_amneziawg_unsupported)
            val errorTls = stringResource(R.string.import_error_tls)
            val scrollState = rememberScrollState()
            // A cleartext http:// subscription waiting for the user's go-ahead.
            var pendingInsecureUrl by remember { mutableStateOf<String?>(null) }

            fun handleImportResult(status: ImportStatus) {
                when (status) {
                    is ImportStatus.Success -> {
                        status.id?.let { com.wireturn.app.ui.UIEventBus.requestScroll(it) }
                        finish()
                    }

                    is ImportStatus.KernelConfigDetected -> {
                        HapticUtil.perform(this@AddProfileActivity, HapticUtil.Pattern.SUCCESS)
                        detectedKernelConfig.value = status
                    }

                    is ImportStatus.NetworkError -> {
                        HapticUtil.perform(this@AddProfileActivity, HapticUtil.Pattern.ERROR)
                        this@AddProfileActivity.showExclusiveToast(errorConnection)
                    }

                    is ImportStatus.TlsError -> {
                        HapticUtil.perform(this@AddProfileActivity, HapticUtil.Pattern.ERROR)
                        this@AddProfileActivity.showExclusiveToast(errorTls)
                    }

                    is ImportStatus.InsecureHttp -> {
                        pendingInsecureUrl = status.url
                    }

                    is ImportStatus.ServerError -> {
                        HapticUtil.perform(this@AddProfileActivity, HapticUtil.Pattern.ERROR)
                        val msg = this@AddProfileActivity.getString(
                            R.string.import_error_server,
                            status.code
                        )
                        this@AddProfileActivity.showExclusiveToast(msg)
                    }

                    is ImportStatus.EmptyResponse -> {
                        HapticUtil.perform(this@AddProfileActivity, HapticUtil.Pattern.ERROR)
                        this@AddProfileActivity.showExclusiveToast(errorEmpty)
                    }

                    // A new subscription sends its HWID, so only the limit can come up here.
                    is ImportStatus.HwidRequired, is ImportStatus.DeviceLimit -> {
                        HapticUtil.perform(this@AddProfileActivity, HapticUtil.Pattern.ERROR)
                        this@AddProfileActivity.showExclusiveToast(
                            this@AddProfileActivity.getString(
                                if (status is ImportStatus.DeviceLimit) R.string.import_error_device_limit
                                else R.string.import_error_hwid_required
                            )
                        )
                    }

                    is ImportStatus.InvalidFormat -> {
                        HapticUtil.perform(this@AddProfileActivity, HapticUtil.Pattern.ERROR)
                        this@AddProfileActivity.showExclusiveToast(errorInvalidProfile)
                    }
                    // The subscription was deleted while downloading - nothing to show.
                    is ImportStatus.Cancelled -> {}
                }
            }

            var pendingLinkImport by remember { mutableStateOf<String?>(null) }
            // A new subscription waiting for its User-Agent, and the one chosen for the import
            // under way - every retry below (permission, cleartext go-ahead) carries it on.
            var pendingUserAgentLink by remember { mutableStateOf<String?>(null) }
            var importUserAgent by remember { mutableStateOf<String?>(null) }
            val localNetworkPermissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { _ ->
                val link = pendingLinkImport
                pendingLinkImport = null
                if (link != null) {
                    isImporting = true
                    scope.launch {
                        val status = try {
                            viewModel.smartImport(link, userAgent = importUserAgent)
                        } catch (_: Exception) {
                            ImportStatus.NetworkError
                        }
                        isImporting = false
                        handleImportResult(status)
                    }
                }
            }

            // userAgentChosen: the User-Agent dialog already answered for this text.
            fun performSmartImport(text: String, userAgentChosen: Boolean = false) {
                if (text.isBlank()) {
                    HapticUtil.perform(this@AddProfileActivity, HapticUtil.Pattern.ERROR)
                    context.showExclusiveToast(errorNoLink)
                    return
                }
                // A settings link (wireturn://settings?...): confirmed and applied the way the
                // deep link is - by the home screen, this screen giving way to it.
                if (com.wireturn.app.domain.SettingsLink.parse(text) != null) {
                    com.wireturn.app.ui.DeepLinkBus.submit(com.wireturn.app.ui.DeepLinkRequest(text.trim()))
                    // Back to it, or brought up if this screen was opened on its own.
                    startActivity(
                        Intent(this@AddProfileActivity, MainActivity::class.java)
                            .addFlags(
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                            )
                    )
                    finish()
                    return
                }
                if (!userAgentChosen) {
                    importUserAgent = null
                    // A subscription not added yet: which User-Agent to fetch it with, first.
                    if (viewModel.isNewSubscriptionLink(text)) {
                        pendingUserAgentLink = text
                        return
                    }
                }

                val needsLocalNetworkPermission = Build.VERSION.SDK_INT >= 37 &&
                        isLocalNetworkHost(text) &&
                        ContextCompat.checkSelfPermission(
                            this@AddProfileActivity,
                            ACCESS_LOCAL_NETWORK_PERMISSION
                        ) != PackageManager.PERMISSION_GRANTED

                if (needsLocalNetworkPermission) {
                    pendingLinkImport = text
                    localNetworkPermissionLauncher.launch(ACCESS_LOCAL_NETWORK_PERMISSION)
                    return
                }

                isImporting = true
                scope.launch {
                    val status = try {
                        viewModel.smartImport(text, userAgent = importUserAgent)
                    } catch (_: Exception) {
                        ImportStatus.NetworkError
                    }
                    isImporting = false
                    handleImportResult(status)
                }
            }

            val topAppBarState = rememberTopAppBarState()
            val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
                state = topAppBarState,
                flingAnimationSpec = null
            )

            val profileImportLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenMultipleDocuments()
            ) { uris ->
                if (uris.isEmpty()) return@rememberLauncherForActivityResult

                scope.launch(Dispatchers.IO) {
                    var totalImported = 0
                    var filesFailed = 0
                    uris.forEach { uri ->
                        val importedBefore = totalImported
                        try {
                            val fileName =
                                contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                                    val index =
                                        cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                                    if (index != -1 && cursor.moveToFirst()) cursor.getString(index) else null
                                } ?: uri.lastPathSegment

                            if (fileName?.endsWith(".zip", ignoreCase = true) == true) {
                                contentResolver.openInputStream(uri)?.use { stream ->
                                    totalImported += viewModel.importProfilesFromZip(stream).total
                                }
                            } else {
                                val json = contentResolver.openInputStream(uri)?.use { stream ->
                                    stream.bufferedReader().readText()
                                }
                                if (json != null) {
                                    totalImported += viewModel.importProfiles(listOf(fileName to json)).total
                                }
                            }
                        } catch (_: Exception) {
                        }
                        if (totalImported == importedBefore) filesFailed++
                    }

                    launch(Dispatchers.Main) {
                        when {
                            totalImported > 0 && filesFailed == 0 -> finish()
                            totalImported > 0 -> {
                                HapticUtil.perform(
                                    this@AddProfileActivity,
                                    HapticUtil.Pattern.ERROR
                                )
                                @SuppressLint("StringFormatInvalid")
                                val msg = this@AddProfileActivity.resources.getQuantityString(
                                    R.plurals.profile_import_partial_failure,
                                    uris.size,
                                    filesFailed,
                                    uris.size
                                )
                                context.showExclusiveToast(
                                    msg,
                                    Toast.LENGTH_LONG
                                )
                                finish()
                            }

                            else -> {
                                HapticUtil.perform(
                                    this@AddProfileActivity,
                                    HapticUtil.Pattern.ERROR
                                )
                                context.showExclusiveToast(errorInvalidProfile)
                            }
                        }
                    }
                }
            }

            WireturnTheme(themeMode = themeMode, dynamicColor = dynamicTheme) {
                Scaffold(
                    modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
                    topBar = {
                        AppTopAppBar(
                            title = stringResource(R.string.profile_add),
                            onBack = { finish() },
                            scrollBehavior = scrollBehavior
                        )
                    }
                ) { padding ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                            .verticalScroll(scrollState)
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(19.dp)
                    ) {
                        SectionGroup(title = stringResource(R.string.profile_import_title)) {
                            SectionItem(
                                position = ItemPosition.Top,
                                onClick = {
                                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                                    showQrScanner.value = true
                                }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    StandardLeadingIcon {
                                        Icon(
                                            painterResource(R.drawable.qr_code_24px),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    LabelGroup(
                                        label = stringResource(R.string.profile_import_qr),
                                        supportingText = stringResource(R.string.profile_import_qr_hint)
                                    )
                                }
                            }

                            SectionItem(
                                onClick = {
                                    HapticUtil.perform(
                                        this@AddProfileActivity,
                                        HapticUtil.Pattern.CLICK
                                    )
                                    profileImportLauncher.launch(
                                        arrayOf(
                                            "application/json",
                                            "application/zip"
                                        )
                                    )
                                }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    StandardLeadingIcon {
                                        Icon(
                                            painterResource(R.drawable.file_open_24px),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    LabelGroup(
                                        label = stringResource(R.string.profile_import_json_zip),
                                        supportingText = stringResource(R.string.profile_import_file_hint)
                                    )
                                }
                            }
                            SectionItem(
                                position = ItemPosition.Bottom,
                                enabled = !isImporting,
                                onClick = {
                                    HapticUtil.perform(
                                        this@AddProfileActivity,
                                        HapticUtil.Pattern.CLICK
                                    )
                                    scope.launch {
                                        val clipEntry = clipboard.getClipEntry()
                                        val rawText =
                                            clipEntry?.clipData?.getItemAt(0)?.text?.toString()
                                                ?: ""
                                        performSmartImport(rawText.trim())
                                    }
                                }
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    StandardLeadingIcon {
                                        if (isImporting) {
                                            androidx.compose.material3.LoadingIndicator(
                                                modifier = Modifier
                                                    .size(24.dp)
                                                    .graphicsLayer(scaleX = 1.7f, scaleY = 1.7f)
                                            )
                                        } else {
                                            Icon(
                                                painterResource(R.drawable.content_paste_24px),
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    LabelGroup(
                                        label = stringResource(R.string.profile_import_link),
                                        supportingText = stringResource(R.string.profile_import_link_hint)
                                    )
                                }
                            }
                        }
                        SectionGroup(title = stringResource(R.string.profile_create_title)) {
                            SectionItem(
                                position = ItemPosition.Single,
                                onClick = {
                                    HapticUtil.perform(
                                        this@AddProfileActivity,
                                        HapticUtil.Pattern.CLICK
                                    )
                                    startActivity(
                                        Intent(
                                            this@AddProfileActivity,
                                            CreateProfileActivity::class.java
                                        )
                                    )
                                }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    StandardLeadingIcon {
                                        Icon(
                                            painterResource(R.drawable.add_24px),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    LabelGroup(
                                        label = stringResource(R.string.profile_create),
                                        supportingText = stringResource(R.string.profile_create_hint)
                                    )
                                }
                            }
                        }
                        ServerGuides()
                    }
                }

                if (showQrScanner.value) {
                    QrScannerDialog(
                        title = stringResource(R.string.qr_import),
                        message = stringResource(R.string.qr_scan_desc),
                        onDismiss = { showQrScanner.value = false },
                        onResult = { result ->
                            showQrScanner.value = false
                            performSmartImport(result)
                        }
                    )
                }

                pendingUserAgentLink?.let { link ->
                    SubscriptionUserAgentDialog(
                        current = null,
                        description = stringResource(R.string.subscription_ua_add_desc),
                        onSelect = { userAgent ->
                            pendingUserAgentLink = null
                            importUserAgent = userAgent
                            performSmartImport(link, userAgentChosen = true)
                        },
                        onDismiss = { pendingUserAgentLink = null }
                    )
                }

                pendingInsecureUrl?.let { url ->
                    AlertDialog(
                        onDismissRequest = { pendingInsecureUrl = null },
                        title = { Text(stringResource(R.string.import_insecure_http_title)) },
                        text = { Text(stringResource(R.string.import_insecure_http_note)) },
                        confirmButton = {
                            TextButton(onClick = {
                                pendingInsecureUrl = null
                                HapticUtil.perform(
                                    this@AddProfileActivity,
                                    HapticUtil.Pattern.CLICK
                                )
                                isImporting = true
                                scope.launch {
                                    val status = try {
                                        viewModel.smartImport(
                                            url,
                                            allowInsecureHttp = true,
                                            userAgent = importUserAgent
                                        )
                                    } catch (_: Exception) {
                                        ImportStatus.NetworkError
                                    }
                                    isImporting = false
                                    handleImportResult(status)
                                }
                            }) { Text(stringResource(R.string.btn_add)) }
                        },
                        dismissButton = {
                            TextButton(onClick = { pendingInsecureUrl = null }) {
                                Text(
                                    stringResource(R.string.cancel)
                                )
                            }
                        }
                    )
                }

                detectedKernelConfig.value?.let { status ->
                    // Try to extract name from source if possible
                    val source = status.source
                    val uriFragment = try {
                        source.toUri().fragment
                    } catch (_: Exception) {
                        null
                    }
                    // The spec grammar's own $MIMO (unencoded) only ever appears with "olcrtc://";
                    // the panel's internal olconnect:// dialect has no $MIMO at all and puts the
                    // name in the URL-encoded fragment instead (see OlcrtcConfig.parseUrlEmbeddedDialect).
                    val olcrtcMimo = if (source.startsWith("olcrtc://") && source.contains("$")) {
                        source.substringAfterLast("$")
                    } else if (source.startsWith("olconnect://")) {
                        try {
                            source.toUri().encodedFragment?.replace("+", "%20")
                                ?.let(android.net.Uri::decode)?.takeIf(String::isNotBlank)
                        } catch (_: Exception) {
                            null
                        }
                    } else null
                    val qwdttName = try {
                        source.toUri().getQueryParameter("name")
                    } catch (_: Exception) {
                        null
                    }
                    val openfluxName =
                        com.wireturn.app.kernel.OpenFluxKernel.displayNameFromUri(source)

                    val initialNameFromSource = when (status.type) {
                        "WebDAV" -> uriFragment
                        "olcRTC" -> olcrtcMimo
                        "FreeTurn" -> FreeTurnKernel.displayNameFromUri(source)
                            ?: uriFragment

                        "qWDTT" -> qwdttName
                        "OpenFlux" -> openfluxName
                        "CSQTT" -> com.wireturn.app.kernel.CsqttKernel.displayNameFromUri(source)
                        "Xray" -> com.wireturn.app.kernel.XrayKernel.displayNameFromUri(source)
                        else -> null
                    }

                    val initialName = if (!initialNameFromSource.isNullOrBlank()) {
                        initialNameFromSource
                    } else {
                        viewModel.nextDefaultProfileName()
                    }

                    ProfileNameDialog(
                        title = stringResource(R.string.profile_import_name_title),
                        initialName = initialName,
                        onDismiss = { detectedKernelConfig.value = null },
                        onConfirm = { name ->
                            val intent = when (status.type) {
                                "Turnable" -> Intent(
                                    this@AddProfileActivity,
                                    TurnableConfigActivity::class.java
                                )

                                "olcRTC" -> Intent(
                                    this@AddProfileActivity,
                                    OlcRtcConfigActivity::class.java
                                )

                                "WebDAV" -> Intent(
                                    this@AddProfileActivity,
                                    WebdavConfigActivity::class.java
                                )

                                "FreeTurn" -> Intent(
                                    this@AddProfileActivity,
                                    FreeTurnConfigActivity::class.java
                                )

                                "qWDTT" -> Intent(
                                    this@AddProfileActivity,
                                    QwdttConfigActivity::class.java
                                )

                                "OpenFlux" -> Intent(
                                    this@AddProfileActivity,
                                    OpenFluxConfigActivity::class.java
                                )

                                "CSQTT" -> Intent(
                                    this@AddProfileActivity,
                                    com.wireturn.app.ui.activities.kernel.CsqttConfigActivity::class.java
                                )

                                "Xray" -> Intent(
                                    this@AddProfileActivity,
                                    com.wireturn.app.ui.activities.kernel.XrayLinkConfigActivity::class.java
                                )

                                else -> null
                            }
                            intent?.let {
                                it.putExtra("EXTRA_PROFILE_NAME", name)
                                it.putExtra("EXTRA_CONFIG_JSON", status.json)
                                if (status.type == "FreeTurn") {
                                    com.wireturn.app.data.kernel.FreeTurnConfig.parseWg(source)
                                        ?.let { wg ->
                                            it.putExtra(
                                                "EXTRA_WG_CONFIG_JSON",
                                                com.google.gson.Gson().toJson(wg)
                                            )
                                        }
                                    if (com.wireturn.app.data.kernel.FreeTurnConfig.hasAmneziaWg(
                                            source
                                        )
                                    ) {
                                        this@AddProfileActivity.showExclusiveToast(
                                            amneziaWgUnsupported
                                        )
                                    }
                                }
                                startActivity(it)
                            }
                            detectedKernelConfig.value = null
                        }
                    )
                }
            }
        }
    }
}

/** Where a server comes from: WT Panel, then each kernel author's own setup guide. */
private data class ServerGuide(val name: Int, val description: Int, val url: Int?, val fixedUrl: String? = null)

private val SERVER_GUIDES = listOf(
    ServerGuide(R.string.guide_wt_panel, R.string.guide_wt_panel_desc, null, "https://github.com/spkprsnts/wt-panel"),
    ServerGuide(R.string.kernel_turnable, R.string.guide_server_setup, R.string.guide_url_turnable),
    ServerGuide(R.string.kernel_olcrtc, R.string.guide_quick_start, R.string.guide_url_olcrtc),
    ServerGuide(
        R.string.kernel_freeturn, R.string.guide_server_deploy, null,
        "https://github.com/hackdiaz-dev/free-turn-proxy/blob/master/docs/deploy.md"
    ),
    ServerGuide(
        R.string.kernel_qwdtt, R.string.guide_server_from_app, null,
        "https://github.com/SpaceNeuroX/proxy-turn-vk-android"
    ),
    ServerGuide(R.string.kernel_csqtt, R.string.guide_server_from_app, null, "https://github.com/Afteroid/csqttr"),
    ServerGuide(R.string.kernel_openflux, R.string.guide_quick_start, R.string.guide_url_openflux),
    ServerGuide(
        R.string.kernel_webdav, R.string.guide_quick_start, null,
        "https://github.com/spkprsnts/webdav-tunnel#quick-start"
    )
)

@Composable
private fun ServerGuides() {
    val context = LocalContext.current
    val uriHandler = LocalUriHandler.current
    SectionGroup(title = stringResource(R.string.server_guides_title)) {
        SERVER_GUIDES.forEachIndexed { i, guide ->
            val url = guide.fixedUrl ?: stringResource(guide.url!!)
            SectionItem(
                position = when (i) {
                    0 -> ItemPosition.Top
                    SERVER_GUIDES.lastIndex -> ItemPosition.Bottom
                    else -> ItemPosition.Middle
                },
                onClick = {
                    HapticUtil.perform(context, HapticUtil.Pattern.CLICK)
                    uriHandler.openUri(url)
                }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LabelGroup(
                        label = stringResource(guide.name),
                        supportingText = stringResource(guide.description),
                        modifier = Modifier.weight(1f)
                    )
                    Icon(
                        painterResource(R.drawable.open_in_new_24px),
                        contentDescription = stringResource(R.string.btn_open),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
