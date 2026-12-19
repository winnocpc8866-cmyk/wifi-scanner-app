package com.smartwifi.analyzer

data class WifiNet(
    val ssid: String,
    val bssid: String,
    val level: Int,
    val freq: Int,
    val channel: Int,
    val band: String,
    val width: String,
    val security: String
) {
    val quality: Int get() = qualityPct(level)
}

fun qualityPct(dbm: Int): Int = ((dbm + 100) * 2).coerceIn(0, 100)

fun qualityLabel(q: Int): String = when {
    q >= 80 -> "Excellent"
    q >= 60 -> "Good"
    q >= 40 -> "Fair"
    q >= 20 -> "Weak"
    else -> "Very weak"
}

data class ConnInfo(
    val transport: String = "None",
    val ssid: String? = null,
    val bssid: String? = null,
    val rssi: Int? = null,
    val linkSpeed: Int? = null,
    val freq: Int? = null,
    val channel: Int? = null,
    val band: String? = null,
    val ip: String? = null,
    val gateway: String? = null,
    val dns: List<String> = emptyList()
)

data class PingStat(
    val key: String,
    val label: String,
    val host: String,
    val custom: Boolean = false,
    val sent: Int = 0,
    val recv: Int = 0,
    val last: Double? = null,
    val min: Double? = null,
    val max: Double? = null,
    val sum: Double = 0.0,
    val history: List<Double?> = emptyList(),
    val note: String = ""
) {
    val lost: Int get() = sent - recv
    val lossPct: Double get() = if (sent == 0) 0.0 else lost * 100.0 / sent
    val avg: Double? get() = if (recv == 0) null else sum / recv

    fun record(ms: Double?): PingStat = copy(
        sent = sent + 1,
        recv = recv + if (ms != null) 1 else 0,
        last = ms,
        min = if (ms != null) minOf(min ?: ms, ms) else min,
        max = if (ms != null) maxOf(max ?: ms, ms) else max,
        sum = sum + (ms ?: 0.0),
        history = (history + listOf(ms)).takeLast(40)
    )

    fun reset(): PingStat = copy(
        sent = 0, recv = 0, last = null, min = null, max = null, sum = 0.0, history = emptyList()
    )
}

fun freqToChannel(f: Int): Int = when {
    f == 2484 -> 14
    f in 2412..2472 -> (f - 2407) / 5
    f in 5170..5895 -> (f - 5000) / 5
    f in 5955..7115 -> (f - 5950) / 5
    else -> -1
}

fun freqToBand(f: Int): String = when {
    f < 3000 -> "2.4 GHz"
    f < 5925 -> "5 GHz"
    else -> "6 GHz"
}

data class SpeedState(
    val running: Boolean = false,
    val phase: String = "",
    val down: Double? = null,
    val up: Double? = null,
    val pingMs: Double? = null,
    val time: String = ""
)

data class IspInfo(
    val name: String,
    val ip: String,
    val asn: String,
    val org: String,
    val place: String,
    val tz: String
)

data class ProbeRow(val host: String, val ip: String?, val owner: String?, val ms: Double?)

data class Hop(val ttl: Int, val ip: String?, val ms: Double?, val reached: Boolean = false)

data class Device(val ip: String, val ms: Double?, val label: String)

data class FullReport(
    val time: String,
    val device: String,
    val conn: ConnInfo,
    val isp: IspInfo?,
    val nets: List<WifiNet>,
    val stats: List<PingStat>,
    val dns: List<Pair<String, Double?>>,
    val speed: SpeedState,
    val hops: List<Hop>,
    val phone: Triple<Int, Int, Int>?,
    val ramFreeMb: Long,
    val findings: List<String>,
    val score: Int,
    val scanNote: String?
)
