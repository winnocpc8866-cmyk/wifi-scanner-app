package com.smartwifi.analyzer

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

object Analysis {
    /** Other networks that interfere with [n] (strong enough and overlapping channel). */
    fun conflictsOf(n: WifiNet, all: List<WifiNet>): List<WifiNet> = all.filter {
        it.bssid != n.bssid && it.band == n.band && it.level >= -80 &&
            (if (n.band == "2.4 GHz") abs(it.channel - n.channel) <= 4 else it.channel == n.channel)
    }

    fun me(ci: ConnInfo?, all: List<WifiNet>): WifiNet? =
        if (ci?.bssid == null) null else all.firstOrNull { it.bssid.equals(ci.bssid, ignoreCase = true) }

    /** Rough estimate of how much airtime neighbours use on our channel (0-95). */
    fun airtime(ci: ConnInfo?, all: List<WifiNet>): Int {
        val m = me(ci, all) ?: return 0
        return conflictsOf(m, all).sumOf { (it.quality / 100.0 * 16).toInt() }.coerceAtMost(95)
    }

    fun sameChannel(ci: ConnInfo?, all: List<WifiNet>): Int {
        val m = me(ci, all) ?: return 0
        return all.count { it.bssid != m.bssid && it.band == m.band && it.channel == m.channel && it.level >= -80 }
    }

    fun bestFreeChannel(band: String?, all: List<WifiNet>): Int? = when (band) {
        "2.4 GHz" -> ReportBuilder.bestChannel24(all)
        "5 GHz" -> listOf(36, 40, 44, 48, 149, 153, 157, 161)
            .minByOrNull { c -> all.count { it.band == "5 GHz" && it.channel == c } }
        else -> null
    }

    /** Free-space estimate of distance to the access point in metres. */
    fun distanceM(rssi: Int, freqMhz: Int): Double {
        val exp = (27.55 - 20 * log10(freqMhz.toDouble()) + abs(rssi)) / 20.0
        return 10.0.pow(exp)
    }
}
