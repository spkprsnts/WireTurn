package com.wireturn.app.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.core.content.edit
import java.security.MessageDigest
import java.util.UUID

/**
 * The device's HWID for subscription panels' device limits (Remnawave's "HWID device limit", the
 * x-hwid header Happ and INCY send): the same on every refresh and reinstall, never the raw
 * ANDROID_ID - a hash of it with the device's build properties, under WireTurn's own salt, so it
 * doesn't match the one another app sends for the same device.
 */
object DeviceHwid {
    private const val PREFS = "device_hwid"
    private const val KEY_RANDOM_ID = "random_device_id"

    // The ANDROID_ID a batch of old devices and emulators all share - no use telling them apart.
    private const val BROKEN_ANDROID_ID = "9774d56d682e549c"

    @Volatile
    private var cached: String? = null

    /** The request headers a subscription is fetched with while it sends its HWID. */
    fun headers(context: Context): Map<String, String> = mapOf(
        "x-hwid" to get(context),
        "x-device-os" to "Android",
        "x-ver-os" to Build.VERSION.RELEASE,
        "x-device-model" to Build.MODEL
    )

    fun get(context: Context): String = cached ?: synchronized(this) {
        cached ?: fromDeviceId(deviceId(context.applicationContext)).also { cached = it }
    }

    // Read once, hashed, never sent as is: per app signing key since Android 8, so it holds across
    // reinstalls (unlike an id the app would make up) - the point of a HWID.
    @SuppressLint("HardwareIds")
    private fun deviceId(context: Context): String {
        val androidId = Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
        if (!isUsable(androidId)) return randomId(context)
        return sha256Hex(
            listOf(
                androidId, Build.MANUFACTURER, Build.MODEL, Build.BRAND,
                Build.DEVICE, Build.PRODUCT, Build.BOARD, Build.HARDWARE
            ).joinToString("|")
        )
    }

    // No usable ANDROID_ID: one made up on this install, kept - it changes only with the app's data.
    private fun randomId(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getString(KEY_RANDOM_ID, null) ?: UUID.randomUUID().toString().also {
            prefs.edit { putString(KEY_RANDOM_ID, it) }
        }
    }

    internal fun isUsable(androidId: String?): Boolean =
        !androidId.isNullOrBlank() && androidId != BROKEN_ANDROID_ID && androidId.any { it != '0' }

    /** "XXXXXXXX-XXXX-XXXX-XXXX-XXXXXXXXXXXX", uppercase hex - the form panels expect (UUID-like). */
    internal fun fromDeviceId(deviceId: String): String {
        val hex = sha256Hex("wireturn_hwid_$deviceId").take(32).uppercase()
        return listOf(hex.substring(0, 8), hex.substring(8, 12), hex.substring(12, 16),
            hex.substring(16, 20), hex.substring(20, 32)).joinToString("-")
    }

    private fun sha256Hex(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            .joinToString("") { "%02x".format(it) }
}
