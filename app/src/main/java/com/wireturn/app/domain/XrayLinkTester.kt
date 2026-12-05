package com.wireturn.app.domain

import android.content.Context
import com.google.gson.JsonParser
import com.wireturn.app.AppLogsState
import com.wireturn.app.CaBundleUtil
import com.wireturn.app.data.XraySettings
import com.wireturn.app.data.kernel.XrayJsonConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Measures the real delay of Xray links (and full Xray configs) in one go: vless-client's
 * -test-links and -test-configs modes (see external/vless-client linktest.go) - one process for the whole list, an HTTP request to the
 * ping URL through each server, straight from the device (this app is outside its own VPN, the
 * same way an Xray-only profile connects), one JSON line per link as soon as it is done.
 */
class XrayLinkTester(private val context: Context) {

    sealed class Result {
        data class Ok(val ms: Long) : Result()
        data class Failed(val reason: String) : Result()
    }

    /** What to test: a link, or a full Xray config (see XrayJsonConfig). */
    sealed class Target {
        data class Link(val link: String) : Target()
        data class Config(val json: String) : Target()
    }

    /**
     * Tests [targets], calling [onResult] with each one's index in [targets] as its result comes
     * in. Links go through -test-links, configs through -test-configs (their proxy outbound, see
     * vless-client), one run after the other. Cancelling the calling coroutine stops the process.
     */
    suspend fun test(
        targets: List<Target>,
        pingUrl: String,
        settings: XraySettings,
        useCustomCerts: Boolean,
        concurrency: Int,
        onResult: (index: Int, result: Result) -> Unit
    ) = withContext(Dispatchers.IO) {
        val links = targets.withIndex().filter { it.value is Target.Link }
        val configs = targets.withIndex().filter { it.value is Target.Config }
        if (links.isNotEmpty()) {
            run(
                mode = "-test-links",
                count = links.size,
                pingUrl = pingUrl,
                settings = settings,
                // The same ClientHello fragmentation the real connection would use (see XrayService).
                fragment = settings.fragment,
                useCustomCerts = useCustomCerts,
                concurrency = concurrency,
                // One link per line - a link never contains a line break, so the indexes line up.
                input = links.joinToString(
                    "\n",
                    postfix = "\n"
                ) { (it.value as Target.Link).link.trim() }
            ) { i, result -> onResult(links[i].index, result) }
        }
        if (configs.isNotEmpty()) {
            // A broken config would fail the whole array: answered here, left out of it.
            val (valid, broken) = configs.partition {
                XrayJsonConfig.isValid((it.value as Target.Config).json)
            }
            broken.forEach { onResult(it.index, Result.Failed("invalid config")) }
            if (valid.isNotEmpty()) run(
                mode = "-test-configs",
                count = valid.size,
                pingUrl = pingUrl,
                settings = settings,
                // A config brings its own fragmentation, if any.
                fragment = false,
                useCustomCerts = useCustomCerts,
                concurrency = concurrency,
                input = valid.joinToString(
                    ",",
                    prefix = "[",
                    postfix = "]"
                ) { (it.value as Target.Config).json }
            ) { i, result -> onResult(valid[i].index, result) }
        }
    }

    private suspend fun run(
        mode: String,
        count: Int,
        pingUrl: String,
        settings: XraySettings,
        fragment: Boolean,
        useCustomCerts: Boolean,
        concurrency: Int,
        input: String,
        onResult: (index: Int, result: Result) -> Unit
    ) {
        val cmd = mutableListOf(
            "${context.applicationInfo.nativeLibraryDir}/libxray.so",
            mode,
            "-",
            "-test-url",
            pingUrl,
            "-test-timeout",
            TIMEOUT_SEC.toString(),
            "-test-concurrency",
            concurrency.coerceIn(1, XraySettings.MAX_PING_CHECK_CONCURRENCY).toString()
        )
        if (settings.dns.isNotBlank()) cmd.addAll(listOf("-dns", settings.dns))
        if (fragment) cmd.addAll(listOf("-fragment", "tlshello,100-200,10-20"))
        // A config's DNS may name geosite:/geoip: lists - read from the downloaded geo files.
        if (GeoAssetsManager.filesExist(context)) {
            cmd.addAll(listOf("-assets-path", GeoAssetsManager.assetsDir(context).absolutePath))
        }

        val builder = ProcessBuilder(cmd)
        if (useCustomCerts) CaBundleUtil.ensure(context)
            ?.let { builder.environment()["SSL_CERT_FILE"] = it }
        val process = builder.start()
        // Reading its output blocks this thread - cancelling must end the process itself.
        val stopOnCancel =
            currentCoroutineContext()[kotlinx.coroutines.Job]?.invokeOnCompletion { process.destroy() }
        try {
            process.outputStream.bufferedWriter().use { it.write(input) }
            // Its log (stderr) only matters if something goes wrong - drained so it can't block.
            val stderr = StringBuilder()
            val stderrReader = Thread {
                val _ = runCatching {
                    process.errorStream.bufferedReader()
                        .forEachLine { if (stderr.length < 4000) stderr.appendLine(it) }
                }
            }.apply { start() }

            process.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    currentCoroutineContext().ensureActive()
                    parse(line)?.let { (index, result) ->
                        if (index in 0 until count) onResult(index, result)
                    }
                }
            }
            val code = process.waitFor()
            stderrReader.join(500)
            if (code != 0) {
                AppLogsState.addLog(
                    "Availability check failed (exit $code): ${
                        stderr.toString().trim().take(300)
                    }"
                )
            }
        } finally {
            stopOnCancel?.dispose()
            process.destroy()
        }
    }

    private fun parse(line: String): Pair<Int, Result>? = try {
        val o = JsonParser.parseString(line).asJsonObject
        val index = o.get("index").asInt
        val ms = o.get("ms")?.takeIf { it.isJsonPrimitive }?.asLong
        index to if (ms != null) Result.Ok(ms) else Result.Failed(o.get("error")?.asString.orEmpty())
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val TIMEOUT_SEC = 5
    }
}
