package com.wireturn.app

import android.content.Context
import androidx.annotation.StringRes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.net.URL
import java.util.concurrent.TimeUnit

/**
 * Tries ciadpi strategies one by one on a set of sites, the way ByeByeDPI's proxy test does: for
 * each one a ciadpi of its own on a free loopback port, every site fetched once through it. A
 * site counts when the whole response arrives - DPI here tends to let the handshake through and
 * then stall the connection. The strategies and sites are ByeByeDPI's lists (assets/byedpi).
 *
 * It goes straight out, like ByeDPI next to Xray: ciadpi runs under this app's UID, which the VPN
 * leaves out (see ByeDpi). One run at a time, kept for the process, not for the screen.
 */
object ByeDpiTester {

    enum class SiteGroup(val asset: String, @StringRes val label: Int) {
        YOUTUBE("youtube", R.string.byedpi_test_group_youtube),
        DISCORD("discord", R.string.byedpi_test_group_discord),
        TELEGRAM("telegram", R.string.byedpi_test_group_telegram),
        SOCIAL("social", R.string.byedpi_test_group_social),
        CLOUDFLARE("cloudflare", R.string.byedpi_test_group_cloudflare),
        GENERAL("general", R.string.byedpi_test_group_general);

        companion object {
            // vless-client's own DPI route when none is set (see ByeDpi.DEFAULT_ROUTE).
            val DEFAULT = setOf(YOUTUBE, DISCORD)
        }
    }

    enum class Status { PENDING, RUNNING, DONE, FAILED }

    data class SiteResult(val site: String, val ok: Boolean)

    data class StrategyResult(
        val args: String,
        // The strategy set in the settings when the run started (always tried first).
        val isCurrent: Boolean,
        val status: Status = Status.PENDING,
        val total: Int = 0,
        val sites: List<SiteResult> = emptyList()
    ) {
        val okCount: Int get() = sites.count { it.ok }
        val percent: Int get() = if (total > 0) okCount * 100 / total else 0
    }

    data class State(
        val running: Boolean = false,
        val strategies: List<StrategyResult> = emptyList(),
        // Index into strategies of the one being tried, -1 between runs.
        val current: Int = -1
    ) {
        val finishedCount: Int get() = strategies.count { it.status == Status.DONE || it.status == Status.FAILED }
    }

    // A {sni} strategy's fakes pretend to reach this - ByeByeDPI's default. Unquoted: ByeDpi.userArgs
    // splits on whitespace and passes each piece as is.
    private const val FAKE_SNI = "google.com"
    private const val REQUEST_TIMEOUT_MS = 5_000
    // A response still trickling in after this counts as stalled.
    private const val SITE_DEADLINE_MS = 10_000L
    private const val CONCURRENT_REQUESTS = 20
    private const val MAX_BODY_BYTES = 1L shl 20
    private const val START_TIMEOUT_MS = 2_000L

    private val mutableState = MutableStateFlow(State())
    val state: StateFlow<State> = mutableState.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    fun start(context: Context, currentArgs: String, groups: Set<SiteGroup>) {
        if (job?.isActive == true || groups.isEmpty()) return
        val app = context.applicationContext
        val current = currentArgs.trim().replace(Regex("\\s+"), " ")
        mutableState.value = State(running = true)
        job = scope.launch {
            try {
                val sites = groups.sortedBy { it.ordinal }
                    .flatMap { readList(app, "byedpi/${it.asset}.sites") }
                    .distinct()
                val strategies = (listOfNotNull(current.ifEmpty { null }) +
                        readList(app, "byedpi/strategies.list").map { it.replace("{sni}", FAKE_SNI) })
                    .distinct()
                mutableState.value = State(
                    running = true,
                    strategies = strategies.map { StrategyResult(it, isCurrent = it == current) }
                )
                for (index in strategies.indices) {
                    ensureActive()
                    setStrategy(index) { it.copy(status = Status.RUNNING, total = sites.size, sites = emptyList()) }
                    mutableState.update { it.copy(current = index) }
                    val started = tryStrategy(app, strategies[index], sites) { site ->
                        setStrategy(index) { it.copy(sites = it.sites + site) }
                    }
                    setStrategy(index) { it.copy(status = if (started) Status.DONE else Status.FAILED) }
                }
            } finally {
                // Stopped midway: the one being tried goes back to untried.
                mutableState.update { state ->
                    state.copy(
                        running = false,
                        current = -1,
                        strategies = state.strategies.map {
                            if (it.status == Status.RUNNING) it.copy(status = Status.PENDING, sites = emptyList()) else it
                        }
                    )
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
    }

    private fun setStrategy(index: Int, change: (StrategyResult) -> StrategyResult) {
        mutableState.update { state ->
            state.copy(strategies = state.strategies.toMutableList().also { it[index] = change(it[index]) })
        }
    }

    private fun readList(context: Context, asset: String): List<String> =
        context.assets.open(asset).bufferedReader().use { reader ->
            reader.readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        }

    /** False when ciadpi didn't come up with these options (it rejects bad ones by exiting). */
    private suspend fun tryStrategy(
        context: Context,
        args: String,
        sites: List<String>,
        onSite: (SiteResult) -> Unit
    ): Boolean {
        val port = ByeDpi.freeLoopbackPort()
        val command = listOf(
            "${context.applicationInfo.nativeLibraryDir}/libbyedpi.so",
            "-i", "127.0.0.1",
            "-p", port.toString()
        ) + ByeDpi.userArgs(args)
        val process = try {
            ProcessBuilder(command).redirectErrorStream(true).start()
        } catch (_: java.io.IOException) {
            return false
        }
        return try {
            // Its output is of no use here - only read so that a full pipe never blocks it.
            scope.launch {
                try {
                    val buffer = ByteArray(4096)
                    do {
                        val n = process.inputStream.read(buffer)
                    } while (n != -1)
                } catch (_: java.io.IOException) {
                }
            }
            if (!awaitListening(process, port)) return false
            val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port))
            val permits = Semaphore(CONCURRENT_REQUESTS)
            coroutineScope {
                sites.map { site ->
                    async {
                        permits.withPermit {
                            onSite(SiteResult(site, fetchWhole(site, proxy)))
                        }
                    }
                }.awaitAll()
            }
            true
        } finally {
            process.destroyForcibly()
            process.waitFor(1, TimeUnit.SECONDS)
        }
    }

    private suspend fun awaitListening(process: Process, port: Int): Boolean {
        val deadline = System.currentTimeMillis() + START_TIMEOUT_MS
        while (System.currentTimeMillis() < deadline) {
            if (!process.isAlive) return false
            val listening = runCatching {
                Socket().use { it.connect(InetSocketAddress("127.0.0.1", port), 100) }
            }.isSuccess
            if (listening) return true
            delay(50)
        }
        return false
    }

    /** Whether the site's whole response (its declared length, or up to 1 MiB) arrived in time. */
    private suspend fun fetchWhole(site: String, proxy: Proxy): Boolean = coroutineScope {
        ensureActive()
        var connection: HttpURLConnection? = null
        try {
            val url = URL(if (site.contains("://")) site else "https://$site")
            connection = (url.openConnection(proxy) as HttpURLConnection).apply {
                connectTimeout = REQUEST_TIMEOUT_MS
                readTimeout = REQUEST_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("Connection", "close")
            }
            val deadline = System.currentTimeMillis() + SITE_DEADLINE_MS
            val code = connection.responseCode
            val declared = connection.contentLengthLong
            val limit = if (declared > 0) minOf(declared, MAX_BODY_BYTES) else MAX_BODY_BYTES
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            var read = 0L
            stream?.use {
                val buffer = ByteArray(8192)
                while (read < limit) {
                    ensureActive()
                    if (System.currentTimeMillis() > deadline) return@coroutineScope false
                    val n = it.read(buffer, 0, minOf(buffer.size.toLong(), limit - read).toInt())
                    if (n == -1) break
                    read += n
                }
            }
            declared <= 0 || read >= limit
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        } finally {
            connection?.disconnect()
        }
    }
}
