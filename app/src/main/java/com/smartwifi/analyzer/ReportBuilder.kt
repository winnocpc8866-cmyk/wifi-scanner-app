package com.smartwifi.analyzer

import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

object ReportBuilder {

    private fun f1(v: Double?): String = if (v == null) "-" else String.format(Locale.US, "%.1f", v)

    /** Best of channels 1/6/11 on 2.4 GHz = fewest overlapping networks. */
    fun bestChannel24(nets: List<WifiNet>): Int {
        val n24 = nets.filter { it.band == "2.4 GHz" }
        return listOf(1, 6, 11).minByOrNull { c ->
            n24.sumOf { if (abs(it.channel - c) <= 4) (it.quality + 10) else 0 }
        } ?: 1
    }

    fun overlapping(ci: ConnInfo, nets: List<WifiNet>): Int {
        val ch = ci.channel ?: return 0
        val band = ci.band ?: return 0
        return nets.count {
            it.band == band && it.bssid != ci.bssid &&
                (if (band == "2.4 GHz") abs(it.channel - ch) <= 4 else it.channel == ch)
        }
    }

    fun diagnose(ci: ConnInfo, nets: List<WifiNet>, stats: List<PingStat>, dns: List<Pair<String, Double?>>): List<String> {
        val out = mutableListOf<String>()
        if (ci.transport == "None") {
            out += "✖ No active network connection."
            return out
        }
        if (ci.transport == "Wi-Fi" && ci.rssi != null) {
            val q = qualityPct(ci.rssi)
            out += when {
                q >= 60 -> "✔ Wi-Fi signal is ${qualityLabel(q).lowercase()} (${ci.rssi} dBm, $q%)."
                q >= 40 -> "⚠ Wi-Fi signal is only fair (${ci.rssi} dBm, $q%). Move closer to the router."
                else -> "✖ Wi-Fi signal is weak (${ci.rssi} dBm, $q%). Move closer to the router or remove obstacles."
            }
            val ov = overlapping(ci, nets)
            if (ov >= 4) {
                val tip = if (ci.band == "2.4 GHz") " Try channel ${bestChannel24(nets)} or switch to 5 GHz." else " Try a different channel."
                out += "⚠ $ov other networks overlap your channel ${ci.channel} - interference likely.$tip"
            } else {
                out += "✔ Channel ${ci.channel} congestion is low ($ov overlapping networks)."
            }
        }
        val gw = stats.firstOrNull { it.key == "gateway" }
        var gwOk = true
        if (gw != null && gw.host.isNotEmpty() && gw.sent > 0) {
            when {
                gw.recv == 0 -> {
                    gwOk = false
                    out += "✖ Router ${gw.host} is not responding (100% loss). Check Wi-Fi connection / router power."
                }
                gw.lossPct > 0 -> out += "⚠ Packet loss to router: ${f1(gw.lossPct)}%. Local Wi-Fi link is unstable."
                (gw.avg ?: 0.0) > 20 -> out += "⚠ Router latency is high (${f1(gw.avg)} ms avg). Wi-Fi is congested or weak."
                else -> out += "✔ Router link is healthy (${f1(gw.avg)} ms avg, 0% loss)."
            }
        }
        val ips = stats.filter { it.host == "8.8.8.8" || it.host == "1.1.1.1" }
        val ipsOk = ips.any { it.recv > 0 }
        if (ips.any { it.sent > 0 } && !ipsOk) {
            out += if (gwOk) "✖ Router is reachable but the Internet is not (8.8.8.8 / 1.1.1.1 fail). Check modem/ISP/broadband."
            else "✖ Internet unreachable."
        } else if (ipsOk) {
            val avg = ips.mapNotNull { it.avg }.average()
            out += if (avg > 150) "⚠ Internet latency is high (${f1(avg)} ms avg)."
            else "✔ Internet reachable (${f1(avg)} ms avg to DNS servers)."
        }
        val others = stats.filter { it.key != "gateway" && it !in ips && it.sent > 0 }
        val dead = others.filter { it.recv == 0 }
        if (ipsOk && dead.isNotEmpty()) {
            val dnsBroken = dns.isNotEmpty() && dns.all { it.second == null }
            out += if (dnsBroken) "✖ DNS is failing - domain names cannot be resolved. Try DNS 8.8.8.8 / 1.1.1.1."
            else "⚠ Unreachable/blocked: ${dead.joinToString { it.label + " (" + it.host + ")" }}. Could be ISP blocking, firewall or ping disabled by that service."
        }
        val lossy = others.filter { it.recv > 0 && it.lossPct >= 20 }
        if (lossy.isNotEmpty()) out += "⚠ High packet loss to: ${lossy.joinToString { it.label }}."
        val slowDns = dns.mapNotNull { it.second }.let { it.isNotEmpty() && it.average() > 300 }
        if (slowDns) out += "⚠ DNS lookups are slow. Consider a faster DNS server."
        if (out.none { it.startsWith("✖") || it.startsWith("⚠") }) out += "✔ No problems detected. Network looks healthy."
        return out
    }

    fun build(
        ci: ConnInfo,
        nets: List<WifiNet>,
        stats: List<PingStat>,
        dns: List<Pair<String, Double?>>,
        scanNote: String?
    ): String {
        val sb = StringBuilder()
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        sb.appendLine("===== SMART WIFI ANALYZER - NETWORK REPORT =====")
        sb.appendLine("Date   : $date")
        sb.appendLine("Device : ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})")
        sb.appendLine()
        sb.appendLine("--- CONNECTION ---")
        sb.appendLine("Type       : ${ci.transport}")
        if (ci.transport == "Wi-Fi") {
            sb.appendLine("SSID       : ${ci.ssid ?: "-"}")
            sb.appendLine("BSSID      : ${ci.bssid ?: "-"}")
            val q = ci.rssi?.let { qualityPct(it) }
            sb.appendLine("Signal     : ${ci.rssi ?: "-"} dBm" + (q?.let { " ($q% - ${qualityLabel(it)})" } ?: ""))
            sb.appendLine("Link speed : ${ci.linkSpeed ?: "-"} Mbps")
            sb.appendLine("Band/Chan  : ${ci.band ?: "-"} / ${ci.channel ?: "-"} (${ci.freq ?: "-"} MHz)")
        }
        sb.appendLine("IP address : ${ci.ip ?: "-"}")
        sb.appendLine("Gateway    : ${ci.gateway ?: "-"}")
        sb.appendLine("DNS        : ${if (ci.dns.isEmpty()) "-" else ci.dns.joinToString(", ")}")
        sb.appendLine()
        sb.appendLine("--- PING TEST (5 packets each) ---")
        stats.forEach { s ->
            val name = "${s.label} (${s.host.ifEmpty { "n/a" }})"
            if (s.sent == 0) sb.appendLine("$name : ${s.note.ifEmpty { "no data" }}")
            else sb.appendLine(
                "$name : sent ${s.sent}, recv ${s.recv}, loss ${f1(s.lossPct)}% | " +
                    "min ${f1(s.min)} / avg ${f1(s.avg)} / max ${f1(s.max)} ms"
            )
        }
        sb.appendLine()
        sb.appendLine("--- DNS RESOLUTION ---")
        dns.forEach { (h, ms) -> sb.appendLine("$h : ${if (ms == null) "FAILED" else f1(ms) + " ms"}") }
        sb.appendLine()
        sb.appendLine("--- NEARBY WI-FI (${nets.size} networks) ---")
        nets.take(20).forEach {
            sb.appendLine("${it.ssid} | ch ${it.channel} (${it.band}, ${it.width}) | ${it.level} dBm | ${it.quality}% | ${it.security}")
        }
        if (nets.size > 20) sb.appendLine("... and ${nets.size - 20} more")
        if (nets.isEmpty() && scanNote != null) sb.appendLine(scanNote)
        sb.appendLine()
        sb.appendLine("--- CHANNEL USAGE ---")
        nets.groupBy { it.band to it.channel }
            .toSortedMap(compareBy<Pair<String, Int>>({ it.first }, { it.second }))
            .forEach { (k, v) ->
                sb.appendLine("${k.first} ch ${k.second}: ${v.size} network(s), strongest ${v.maxOf { it.level }} dBm")
            }
        if (nets.any { it.band == "2.4 GHz" }) sb.appendLine("Least crowded 2.4 GHz channel (1/6/11): ${bestChannel24(nets)}")
        sb.appendLine()
        sb.appendLine("--- DIAGNOSIS ---")
        diagnose(ci, nets, stats, dns).forEach { sb.appendLine(it) }
        sb.appendLine()
        sb.appendLine("Generated by Smart WiFi Analyzer")
        return sb.toString()
    }
}
