package com.smartwifi.analyzer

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

    fun scoreLabel(s: Int) = when {
        s >= 85 -> "Excellent"
        s >= 70 -> "Good"
        s >= 50 -> "Fair"
        else -> "Poor"
    }

    fun diagnose(
        ci: ConnInfo, nets: List<WifiNet>, stats: List<PingStat>,
        dns: List<Pair<String, Double?>>, speed: SpeedState
    ): List<String> {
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
            val me = Analysis.me(ci, nets)
            if (me != null) {
                val ov = Analysis.conflictsOf(me, nets).size
                if (ov >= 4) {
                    val best = Analysis.bestFreeChannel(me.band, nets)
                    out += "⚠ $ov nearby networks interfere with channel ${me.channel}." +
                        (best?.let { " Try channel $it" + (if (me.band == "2.4 GHz") " or switch to 5 GHz." else ".") } ?: "")
                } else {
                    out += "✔ Channel ${me.channel} congestion is low ($ov interfering networks)."
                }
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
        val others = stats.filter { it.key != "gateway" && it.key != "dns" && it !in ips && it.sent > 0 }
        val dead = others.filter { it.recv == 0 }
        if (ipsOk && dead.isNotEmpty()) {
            val dnsBroken = dns.isNotEmpty() && dns.all { it.second == null }
            out += if (dnsBroken) "✖ DNS is failing - domain names cannot be resolved. Try DNS 8.8.8.8 / 1.1.1.1."
            else "⚠ Unreachable/blocked: ${dead.joinToString { it.label }}. Could be ISP blocking or ping disabled by that service."
        }
        val lossy = others.filter { it.recv > 0 && it.lossPct >= 20 }
        if (lossy.isNotEmpty()) out += "⚠ High packet loss to: ${lossy.joinToString { it.label }}."
        if (dns.isNotEmpty() && dns.mapNotNull { it.second }.let { it.isNotEmpty() && it.average() > 300 }) {
            out += "⚠ DNS lookups are slow. Consider a faster DNS server."
        }
        val d = speed.down
        if (d != null) {
            out += when {
                d < 3 -> "✖ Download speed is very low (${f1(d)} Mbps)."
                d < 10 -> "⚠ Download speed is low (${f1(d)} Mbps)."
                else -> "✔ Download ${f1(d)} Mbps, upload ${f1(speed.up)} Mbps."
            }
        }
        if (out.none { it.startsWith("✖") || it.startsWith("⚠") }) out += "✔ No problems detected. Network looks healthy."
        return out
    }

    fun score(
        ci: ConnInfo, nets: List<WifiNet>, stats: List<PingStat>,
        dns: List<Pair<String, Double?>>, speed: SpeedState
    ): Int {
        if (ci.transport == "None") return 0
        var s = 100
        val q = ci.rssi?.let { qualityPct(it) }
        if (ci.transport == "Wi-Fi" && q != null) {
            if (q < 20) s -= 30 else if (q < 40) s -= 20 else if (q < 60) s -= 8
        }
        val gw = stats.firstOrNull { it.key == "gateway" }
        if (gw != null && gw.sent > 0 && gw.host.isNotEmpty()) {
            if (gw.recv == 0) s -= 25 else {
                if (gw.lossPct > 0) s -= minOf(15, (gw.lossPct * 2).toInt() + 3)
                if ((gw.avg ?: 0.0) > 20) s -= 5
            }
        }
        val ips = stats.filter { it.host == "8.8.8.8" || it.host == "1.1.1.1" }
        if (ips.any { it.sent > 0 }) {
            if (ips.none { it.recv > 0 }) s -= 40 else {
                val avg = ips.mapNotNull { it.avg }.average()
                if (avg > 150) s -= 10 else if (avg > 80) s -= 4
                if (ips.any { it.lossPct >= 20 }) s -= 8
            }
        }
        if (dns.isNotEmpty()) {
            if (dns.all { it.second == null }) s -= 15
            else if (dns.mapNotNull { it.second }.average() > 300) s -= 5
        }
        val d = speed.down
        if (d != null) {
            if (d < 3) s -= 20 else if (d < 10) s -= 10 else if (d < 25) s -= 4
        }
        val me = Analysis.me(ci, nets)
        if (me != null && Analysis.conflictsOf(me, nets).size >= 4) s -= 8
        val blocked = stats.count { it.key != "gateway" && it.key != "dns" && it.sent > 0 && it.recv == 0 }
        s -= minOf(3, blocked) * 3
        return s.coerceIn(0, 100)
    }

    fun build(fr: FullReport): String {
        val ci = fr.conn
        val sb = StringBuilder()
        sb.appendLine("===== SMART WIFI ANALYZER - NETWORK REPORT =====")
        sb.appendLine("Date   : ${fr.time}")
        sb.appendLine("Device : ${fr.device}")
        sb.appendLine()
        sb.appendLine("--- HEALTH SCORE ---")
        sb.appendLine("${fr.score}/100 (${scoreLabel(fr.score)})")
        sb.appendLine()
        sb.appendLine("--- SPEED TEST ---")
        sb.appendLine("Download : ${f1(fr.speed.down)} Mbps")
        sb.appendLine("Upload   : ${f1(fr.speed.up)} Mbps")
        sb.appendLine("Ping     : ${f1(fr.speed.pingMs)} ms")
        sb.appendLine()
        sb.appendLine("--- CONNECTION ---")
        sb.appendLine("Type       : ${ci.transport}")
        if (ci.transport == "Wi-Fi") {
            val q = ci.rssi?.let { qualityPct(it) }
            val me = Analysis.me(ci, fr.nets)
            sb.appendLine("SSID       : ${ci.ssid ?: "-"}")
            sb.appendLine("BSSID      : ${ci.bssid ?: "-"}")
            sb.appendLine("Signal     : ${ci.rssi ?: "-"} dBm" + (q?.let { " ($q% - ${qualityLabel(it)})" } ?: ""))
            sb.appendLine("Link speed : ${ci.linkSpeed ?: "-"} Mbps")
            sb.appendLine("Band/Chan  : ${ci.band ?: "-"} / ${ci.channel ?: "-"} (${me?.width ?: "-"})")
            sb.appendLine("Security   : ${me?.security ?: "-"}")
        }
        sb.appendLine("IP address : ${ci.ip ?: "-"}")
        sb.appendLine("Gateway    : ${ci.gateway ?: "-"}")
        sb.appendLine("DNS        : ${if (ci.dns.isEmpty()) "-" else ci.dns.joinToString(", ")}")
        sb.appendLine()
        sb.appendLine("--- ISP ---")
        if (fr.isp != null) {
            sb.appendLine("Provider : ${fr.isp.name}")
            sb.appendLine("Public IP: ${fr.isp.ip}")
            sb.appendLine("ASN      : ${fr.isp.asn}")
            sb.appendLine("Location : ${fr.isp.place.ifEmpty { "-" }}")
        } else sb.appendLine("not available")
        sb.appendLine()
        sb.appendLine("--- PING TEST (5 packets each) ---")
        fr.stats.forEach { s ->
            val name = "${s.label} (${s.host.ifEmpty { "n/a" }})"
            if (s.sent == 0) sb.appendLine("$name : ${s.note.ifEmpty { "no data" }}")
            else sb.appendLine(
                "$name : recv ${s.recv}/${s.sent}, loss ${f1(s.lossPct)}% | min ${f1(s.min)} / avg ${f1(s.avg)} / max ${f1(s.max)} ms"
            )
        }
        sb.appendLine()
        sb.appendLine("--- DNS RESOLUTION ---")
        fr.dns.forEach { (h, ms) -> sb.appendLine("$h : ${if (ms == null) "FAILED" else f1(ms) + " ms"}") }
        sb.appendLine()
        sb.appendLine("--- ROUTE TO INTERNET (1.1.1.1) ---")
        if (fr.hops.isEmpty()) sb.appendLine("not available")
        fr.hops.forEach { sb.appendLine("${it.ttl}. ${it.ip ?: "* no reply"}" + (it.ms?.let { m -> "  ~${f1(m)} ms" } ?: "")) }
        sb.appendLine()
        sb.appendLine("--- NEARBY WI-FI (${fr.nets.size} networks) ---")
        fr.nets.take(15).forEach {
            sb.appendLine("${it.ssid} | ch ${it.channel} (${it.band}, ${it.width}) | ${it.level} dBm | ${it.quality}% | ${it.security}")
        }
        if (fr.nets.size > 15) sb.appendLine("... and ${fr.nets.size - 15} more")
        if (fr.nets.isEmpty() && fr.scanNote != null) sb.appendLine(fr.scanNote)
        sb.appendLine()
        sb.appendLine("--- CHANNEL USAGE ---")
        fr.nets.groupBy { it.band to it.channel }
            .toSortedMap(compareBy<Pair<String, Int>>({ it.first }, { it.second }))
            .forEach { (k, v) ->
                sb.appendLine("${k.first} ch ${k.second}: ${v.size} network(s), strongest ${v.maxOf { it.level }} dBm")
            }
        if (fr.nets.any { it.band == "2.4 GHz" }) sb.appendLine("Least crowded 2.4 GHz channel: ${bestChannel24(fr.nets)}")
        sb.appendLine()
        sb.appendLine("--- THIS PHONE ---")
        if (fr.phone != null) {
            sb.appendLine("RAM ${fr.phone.first}% used (${fr.ramFreeMb} MB free), Storage ${fr.phone.second}% used, Battery ${fr.phone.third}%")
        }
        sb.appendLine()
        sb.appendLine("--- DIAGNOSIS ---")
        fr.findings.forEach { sb.appendLine(it) }
        sb.appendLine()
        sb.appendLine("Generated by Smart WiFi Analyzer")
        return sb.toString()
    }
}
