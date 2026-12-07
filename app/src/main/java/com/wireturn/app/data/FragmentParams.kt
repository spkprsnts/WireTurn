package com.wireturn.app.data

/**
 * The parts of the TLS ClientHello fragmentation (XraySettings.fragment), as Xray's "fragment"
 * mask takes them and vless-client's -fragment passes them on: which packets, the pieces' length
 * range in bytes and the delay range between them in ms. A range is "N" or "N-M".
 */
object FragmentParams {
    const val DEFAULT_PACKETS = "tlshello"
    const val DEFAULT_LENGTH = "100-200"
    const val DEFAULT_DELAY = "10-20"

    private val RANGE = Regex("""^(\d{1,5})(?:-(\d{1,5}))?$""")

    private fun isRange(value: String, min: Int, max: Int): Boolean {
        val match = RANGE.matchEntire(value.trim()) ?: return false
        val from = match.groupValues[1].toInt()
        val to = match.groupValues[2].ifEmpty { null }?.toInt() ?: from
        return from in min..max && to in from..max
    }

    /** "tlshello" - the ClientHello alone - or the packets' numbers, from 1. */
    fun isValidPackets(value: String): Boolean =
        value.trim().equals(DEFAULT_PACKETS, ignoreCase = true) || isRange(value, 1, 65535)

    fun isValidLength(value: String): Boolean = isRange(value, 1, 65535)

    fun isValidDelay(value: String): Boolean = isRange(value, 0, 10_000)

    /** vless-client's -fragment, "packets,length,delay" - a part that isn't valid as its default. */
    fun arg(packets: String, length: String, delay: String): String = listOf(
        packets.trim().lowercase().takeIf(::isValidPackets) ?: DEFAULT_PACKETS,
        length.trim().takeIf(::isValidLength) ?: DEFAULT_LENGTH,
        delay.trim().takeIf(::isValidDelay) ?: DEFAULT_DELAY
    ).joinToString(",")
}
