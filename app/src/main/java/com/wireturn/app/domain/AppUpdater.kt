package com.wireturn.app.domain

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.wireturn.app.AppLogsState
import com.wireturn.app.R
import com.wireturn.app.viewmodel.UpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class AppUpdater(private val context: Context) {

    val state: StateFlow<UpdateState> = _state.asStateFlow()
    val downloadProgress: StateFlow<Int> = _downloadProgress.asStateFlow()

    private fun getCurrentVersion(): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.0.0"
    } catch (_: PackageManager.NameNotFoundException) {
        "0.0.0"
    }

    /**
     * @param silent true — при ошибке сети остаёмся в [UpdateState.Idle] (автопроверка при запуске).
     *               false — показываем [UpdateState.Error] (ручная проверка из UI).
     * @param force  true — игнорировать минутный кулдаун (при смене настроек).
     */
    suspend fun checkForUpdate(
        silent: Boolean = false,
        allowUnstable: Boolean = false,
        force: Boolean = false
    ) {
        if (!force && (_state.value == UpdateState.Checking || _state.value == UpdateState.Downloading)) return
        if (!force && _state.value == UpdateState.ReadyToInstall) return

        if (force) cancelOngoingWork()

        val now = System.currentTimeMillis()
        if (!force && silent && now - lastCheckTime < 60_000) return

        lastCheckTime = now

        withWorker {
            AppLogsState.addLog("Checking for updates...")
            _state.value = UpdateState.Checking
            try {
                var release = withContext(Dispatchers.IO) {
                    if (allowUnstable) fetchLatestUnstableRelease() else fetchLatestRelease()
                }

                if (release == null) {
                    // Try again via the active local proxy, if any is running
                    val proxy = activeLocalSocksProxy()
                    if (proxy != java.net.Proxy.NO_PROXY) {
                        release = withContext(Dispatchers.IO) {
                            if (allowUnstable) fetchLatestUnstableRelease(proxy) else fetchLatestRelease(
                                proxy
                            )
                        }
                    }
                }

                if (release == null) {
                    AppLogsState.addLog("Failed to fetch release info from GitHub")
                    _state.value = if (silent) UpdateState.Idle
                    else UpdateState.Error(context.getString(R.string.error_release_info_failed))
                    return@withWorker
                }

                val remoteTag = release.getString("tag_name")
                val remoteName = release.optString("name", "")

                // Извлекаем версию и хеш из названия: "Unstable Build v6.1.1-a1b2c3d" -> "6.1.1-unstable-a1b2c3d"
                val remoteVersion = if (remoteTag == "unstable-latest" && remoteName.isNotBlank()) {
                    val versionRegex = """v(\d+(?:\.\d+)*)(?:-([a-f0-9]+))?""".toRegex()
                    val match = versionRegex.find(remoteName)
                    if (match != null) {
                        val ver = match.groupValues[1]
                        val hash = match.groupValues[2]
                        if (hash.isNotBlank()) "$ver-unstable-$hash" else "$ver-unstable"
                    } else {
                        "unstable-latest"
                    }
                } else {
                    remoteTag.removePrefix("v")
                }

                val remoteBody = release.optString("body", "")

                if (isNewer(remoteVersion, getCurrentVersion(), remoteBody)) {
                    latestApkUrl = findApkUrl(release)
                    if (latestApkUrl != null) {
                        AppLogsState.addLog("Update available: $remoteVersion")
                        val changelog = release.optString("body", "").trim()
                        _state.value = UpdateState.Available(remoteVersion, changelog).also { available = it }
                    } else {
                        AppLogsState.addLog("Update available ($remoteVersion), but no suitable APK found")
                        _state.value = if (silent) UpdateState.Idle
                        else UpdateState.Error(context.getString(R.string.error_apk_not_found))
                    }
                } else {
                    AppLogsState.addLog("No update found (current: ${getCurrentVersion()}, remote: $remoteVersion)")
                    _state.value = UpdateState.NoUpdate
                }
            } catch (e: Exception) {
                AppLogsState.addLog("Update check failed: ${e.message}")
                _state.value = if (silent) UpdateState.Idle
                else UpdateState.Error(context.getString(R.string.error_no_connection))
            }
        }
    }

    suspend fun downloadUpdate() {
        val url = latestApkUrl ?: run {
            _state.value = UpdateState.Error(context.getString(R.string.error_update_url_not_found))
            return
        }

        cancelOngoingWork()

        withWorker {
            val job = currentCoroutineContext()[Job]
            AppLogsState.addLog("Downloading update...")
            _state.value = UpdateState.Downloading
            _downloadProgress.value = 0
            // A file of this download's own: one stopped a moment ago may still be closing its own.
            // Ones left from before (the app closed mid-download) go.
            context.cacheDir.listFiles { f -> f.name.startsWith("update-") && f.name.endsWith(".part") }
                ?.forEach { it.delete() }
            val partFile = File(context.cacheDir, "update-${System.nanoTime()}.part")
            try {
                val apkFile = File(context.cacheDir, "update.apk")
                withContext(Dispatchers.IO) {
                    val proxy = activeLocalSocksProxy()
                    AppLogsState.addLog("Starting download from: $url" + (if (proxy != java.net.Proxy.NO_PROXY) " (via proxy)" else ""))
                    val connection = URL(url).openConnection(proxy) as HttpURLConnection
                    connection.instanceFollowRedirects = true
                    // A stalled connection fails instead of hanging on forever.
                    connection.connectTimeout = 15_000
                    connection.readTimeout = 30_000
                    // A blocked read doesn't see the coroutine stopped - closing the connection breaks it off.
                    val closer = launch(start = CoroutineStart.UNDISPATCHED) {
                        try {
                            awaitCancellation()
                        } finally {
                            connection.disconnect()
                        }
                    }
                    try {
                        connection.connect()

                        val totalSize = connection.contentLength.toLong()
                        var downloaded = 0L

                        connection.inputStream.use { input ->
                            partFile.outputStream().use { output ->
                                val buffer = ByteArray(8192)
                                var bytesRead: Int
                                var lastProgress = -1
                                while (input.read(buffer).also { bytesRead = it } != -1) {
                                    ensureActive()
                                    output.write(buffer, 0, bytesRead)
                                    downloaded += bytesRead
                                    if (totalSize > 0) {
                                        val progress = (downloaded * 100 / totalSize).toInt()
                                        if (progress != lastProgress) {
                                            _downloadProgress.value = progress
                                            lastProgress = progress
                                        }
                                    }
                                }
                            }
                        }
                    } finally {
                        closer.cancel()
                    }
                    if (!partFile.renameTo(apkFile)) throw java.io.IOException("can't save the file")
                }
                AppLogsState.addLog("Update downloaded successfully")
                _state.value = UpdateState.ReadyToInstall
            } catch (e: Exception) {
                partFile.delete()
                // Stopped: the read broken off by the closed connection fails as an IOException.
                if (e is kotlinx.coroutines.CancellationException || job?.isActive == false) {
                    AppLogsState.addLog("Download stopped")
                    // Not stopped from cancelDownload (that sets the state itself) - the scope ended.
                    if (activeJob == job) _state.value = available ?: UpdateState.Idle
                    throw e as? kotlinx.coroutines.CancellationException ?: kotlinx.coroutines.CancellationException()
                }
                AppLogsState.addLog("Download failed: ${e.message}")
                _state.value =
                    UpdateState.Error(context.getString(R.string.error_download_failed, e.message))
            }
        }
    }

    /** Stops the download - back to the update on offer, to download again. */
    fun cancelDownload() {
        if (_state.value != UpdateState.Downloading) return
        cancelOngoingWork()
        _state.value = available ?: UpdateState.Idle
    }

    /**
     * Opens the system installer for the downloaded APK, from [launcher] - the screen's Activity.
     * Started from the Application context instead (a new task), the installer didn't open on the
     * first tap on some phones' ROMs, only on the second. Without the "install unknown apps"
     * permission the system screen for it opens first, and the install goes on by itself once the
     * app is back with it granted (see [resumePendingInstall]) - no second tap either.
     */
    fun installUpdate(launcher: Context = context) {
        AppLogsState.addLog("Launching APK installer")

        if (!context.packageManager.canRequestPackageInstalls()) {
            AppLogsState.addLog("Requesting unknown sources permission")
            pendingInstall = true
            launch(
                launcher,
                Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES)
                    .setData("package:${context.packageName}".toUri())
            )
            return
        }
        pendingInstall = false

        val apkFile = File(context.cacheDir, "update.apk")
        if (!apkFile.exists()) {
            _state.value =
                UpdateState.Error(context.getString(R.string.error_update_file_not_found))
            return
        }

        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", apkFile
        )
        launch(
            launcher,
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
    }

    /** Back from the "install unknown apps" screen: installs if it was granted there. */
    fun resumePendingInstall(launcher: Context) {
        if (!pendingInstall || _state.value != UpdateState.ReadyToInstall) return
        if (!context.packageManager.canRequestPackageInstalls()) return
        AppLogsState.addLog("Unknown sources permission granted - continuing the install")
        installUpdate(launcher)
    }

    private fun launch(launcher: Context, intent: Intent) {
        // Compose's LocalContext may wrap the Activity (a themed ContextWrapper).
        var activity: Context? = launcher
        while (activity is android.content.ContextWrapper && activity !is Activity) activity =
            activity.baseContext
        val starter = activity as? Activity ?: launcher
        if (starter !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            starter.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            AppLogsState.addLog("No activity for ${intent.action}: ${e.message}")
            pendingInstall = false
            _state.value = UpdateState.Error(context.getString(R.string.error_installer_not_found))
        }
    }

    // Private

    private fun fetchLatestRelease(proxy: java.net.Proxy? = null): JSONObject? {
        val json = fetchString(RELEASES_URL, proxy) ?: return null
        return try {
            JSONObject(json)
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchLatestUnstableRelease(proxy: java.net.Proxy? = null): JSONObject? {
        val url = "https://api.github.com/repos/spkprsnts/WireTurn/releases"
        val json = fetchString(url, proxy) ?: return null

        return try {
            val jsonArray = JSONArray(json)
            for (i in 0 until jsonArray.length()) {
                val release = jsonArray.getJSONObject(i)
                val tagName = release.getString("tag_name")
                if (tagName.contains(
                        "unstable",
                        ignoreCase = true
                    ) || release.getBoolean("prerelease")
                ) {
                    return release
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchString(url: String, proxy: java.net.Proxy? = null): String? {
        val connection = if (proxy != null) {
            URL(url).openConnection(proxy)
        } else {
            URL(url).openConnection()
        } as HttpURLConnection
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "wireturn-App")
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000

        return try {
            if (connection.responseCode == 200) {
                connection.inputStream.bufferedReader().readText()
            } else null
        } catch (_: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    private fun findApkUrl(release: JSONObject): String? {
        val assets = release.getJSONArray("assets")
        val apkAssets = mutableListOf<JSONObject>()

        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            if (asset.getString("name").endsWith(".apk", ignoreCase = true)) {
                apkAssets.add(asset)
            }
        }

        if (apkAssets.isEmpty()) return null

        // 1. Поиск под конкретную архитектуру устройства (в порядке приоритета ОС).
        // Матчим по суффиксу "_<abi>.apk" (наш собственный формат имени из build.gradle.kts),
        // а не по contains() - иначе abi="x86" ложно совпадает с файлом "..._x86_64.apk",
        // т.к. "x86_64" содержит "x86" как подстроку.
        for (abi in Build.SUPPORTED_ABIS) {
            val suffix = "_${abi.lowercase()}.apk"
            val match = apkAssets.find {
                it.getString("name").lowercase().endsWith(suffix)
            }
            if (match != null) return match.getString("browser_download_url")
        }

        // 2. Поиск универсальной сборки
        val universal = apkAssets.find {
            it.getString("name").lowercase().contains("universal")
        }
        if (universal != null) return universal.getString("browser_download_url")

        // 3. Фолбэк на любой найденный APK
        return apkAssets.firstOrNull()?.getString("browser_download_url")
    }

    private fun cancelOngoingWork() {
        activeJob?.cancel()
        activeJob = null
    }

    private suspend inline fun withWorker(crossinline block: suspend () -> Unit) {
        val job = currentCoroutineContext()[Job]
        activeJob = job
        try {
            block()
        } finally {
            if (activeJob == job) activeJob = null
        }
    }

    companion object {
        private const val RELEASES_URL =
            "https://api.github.com/repos/spkprsnts/WireTurn/releases/latest"

        private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
        private val _downloadProgress = MutableStateFlow(0)
        private var latestApkUrl: String? = null
        // The update last found, for a stopped download to go back to.
        private var available: UpdateState.Available? = null
        private var lastCheckTime = 0L
        private var activeJob: Job? = null

        // The unknown-sources screen was opened for an install - see resumePendingInstall.
        @Volatile
        private var pendingInstall = false

        fun isNewer(remote: String, current: String, remoteBody: String = ""): Boolean {
            // "1.0.2-unstable" -> [1, 0, 2]
            fun String.toVersionList(): List<Int> {
                val basePart = this.split("-").first()
                return basePart.split(".")
                    .map { it.filter { char -> char.isDigit() }.toIntOrNull() ?: 0 }
            }

            val remoteIsUnstable = remote.contains("unstable", ignoreCase = true)
            val currentIsUnstable = current.contains("unstable", ignoreCase = true)

            // Если обе версии нестабильные, сравниваем хеши (если они есть)
            if (remoteIsUnstable && currentIsUnstable) {
                val rHash = remote.split("-").lastOrNull()?.take(7)
                val cHash = current.split("-").lastOrNull()?.take(7)

                // Если хеши в самих тегах/версиях совпали — это та же версия
                if (rHash != null && cHash != null && rHash == cHash && rHash.length >= 7) return false

                // Если в удаленном теге нет хеша (напр. просто v1.0-unstable), 
                // ищем хеш текущей версии в описании релиза
                if (cHash != null && cHash.length >= 7 && remoteBody.contains(cHash)) {
                    return false
                }

                // Если номера версий одинаковые, но хеши разные (или текущий хеш не найден в удаленном)
                // считаем, что на GitHub более свежая сборка (так как мы пересоздаем релиз)
                val r = remote.toVersionList()
                val c = current.toVersionList()
                if (r == c) return true
            }

            val r = remote.toVersionList()
            val c = current.toVersionList()

            // Сравниваем основные числа версии
            for (i in 0 until maxOf(r.size, c.size)) {
                val rv = r.getOrElse(i) { 0 }
                val cv = c.getOrElse(i) { 0 }
                if (rv != cv) return rv > cv
            }

            // Если номера версий идентичны (напр. 1.0 и 1.0-unstable)
            // Стабильная версия всегда считается новее нестабильной
            if (!remoteIsUnstable && currentIsUnstable) return true

            // Если на GitHub пришла версия с суффиксом unstable, а у нас стабильная того же номера - это не обнова
            // Во всех остальных случаях (версии равны) - false
            return false
        }
    }
}
