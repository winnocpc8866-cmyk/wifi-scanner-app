package com.smartwifi.analyzer

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun NearbyScreen(vm: AppViewModel) {
    val nets by vm.networks.collectAsState()
    val scanning by vm.scanning.collectAsState()
    val msg by vm.scanMsg.collectAsState()
    val conn by vm.conn.collectAsState()

    var band by remember { mutableStateOf("All") }
    var mode by remember { mutableIntStateOf(0) } // 0 = SSID scan, 1 = channel health
    var sort by remember { mutableIntStateOf(0) } // 0 signal, 1 channel, 2 name
    var open by remember { mutableStateOf<String?>(null) }

    val n24 = nets.count { it.band == "2.4 GHz" }
    val n5 = nets.count { it.band == "5 GHz" }
    val shown = nets.filter {
        band == "All" || (band == "2.4" && it.band == "2.4 GHz") || (band == "5" && it.band == "5 GHz") ||
            (band == "6" && it.band == "6 GHz")
    }.let { l ->
        when (sort) {
            1 -> l.sortedBy { it.channel }
            2 -> l.sortedBy { it.ssid.lowercase() }
            else -> l.sortedByDescending { it.level }
        }
    }
    val me = Analysis.me(conn, nets)
    val best = Analysis.bestFreeChannel(conn?.band ?: me?.band, nets)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Heading("Nearby", "Wi-Fi networks around you and which ones fight yours")
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill("All (${nets.size})", band == "All") { band = "All" }
            Pill("2.4 GHz ($n24)", band == "2.4") { band = "2.4" }
            Pill("5 GHz ($n5)", band == "5") { band = "5" }
            Spacer(Modifier.weight(1f))
            Button(
                onClick = { vm.scan() }, enabled = !scanning, shape = RoundedCornerShape(20.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Blue)
            ) { Text(if (scanning) "…" else "Scan", fontSize = 13.sp) }
        }
        msg?.let { Text(it, color = Red, fontSize = 13.sp) }

        // best channel tip
        if (best != null) {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(44.dp).background(Tint, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) { Text("📡", fontSize = 22.sp) }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Best free channel: $best", fontWeight = FontWeight.Bold, color = Ink)
                        Text(
                            if (me != null && me.channel == best) "You are already on the best channel."
                            else "Set your router to channel $best for less interference.",
                            fontSize = 12.sp, color = Muted
                        )
                    }
                }
            }
        }

        // channel graph (overlap view)
        var gBand by remember { mutableStateOf<Boolean?>(null) }
        val is24 = gBand ?: ((conn?.band ?: me?.band) != "5 GHz")
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Channel graph", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink, modifier = Modifier.weight(1f))
                Pill("2.4", is24) { gBand = true }
                Spacer(Modifier.width(6.dp))
                Pill("5", !is24) { gBand = false }
            }
            Text("Signal strength (dBm) vs Wi-Fi channel — যেগুলোর arc একটার উপর আরেকটা, সেগুলো overlap করছে।", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(vertical = 6.dp))
            ChannelGraph(nets, is24, me?.bssid)
            val inBand = nets.filter { it.band == (if (is24) "2.4 GHz" else "5 GHz") }
            val crowd = inBand.groupBy { it.channel }.maxByOrNull { it.value.size }
            if (me != null && me.band == (if (is24) "2.4 GHz" else "5 GHz")) {
                val ov = overlapping(me, nets)
                Text(
                    if (ov.isEmpty()) "✓ আপনার Wi-Fi (${me.ssid}, ch ${me.channel}) কোনো পাশের Wi-Fi-এর সাথে overlap করছে না।"
                    else "⚠ আপনার Wi-Fi (${me.ssid}, ch ${me.channel}) এর সাথে ${ov.size}টি নেটওয়ার্ক overlap করছে: " +
                        ov.sortedByDescending { it.level }.take(4).joinToString { "${it.ssid.ifEmpty { "hidden" }} (ch ${it.channel}, ${it.level} dBm)" },
                    fontSize = 12.sp, color = if (ov.isEmpty()) Green else Amber, fontWeight = FontWeight.SemiBold
                )
            }
            if (crowd != null && crowd.value.size > 1) {
                Text("সবচেয়ে ভিড় channel: ${crowd.key} (${crowd.value.size}টি নেটওয়ার্ক)", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
            }
        }

        // conflict map
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Conflict map", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink, modifier = Modifier.weight(1f))
                Text(if (band == "All") "All bands" else "$band GHz", color = Muted, fontSize = 12.sp)
            }
            ConflictMap(shown, nets, conn)
            val air = Analysis.airtime(conn, nets)
            val same = Analysis.sameChannel(conn, nets)
            val overl = if (me != null) Analysis.conflictsOf(me, nets).size - same else 0
            Text(
                if (me != null)
                    "Neighbours take about $air% of your airtime · $same on your channel, ${overl.coerceAtLeast(0)} overlapping" +
                        (best?.let { " · best free channel is $it." } ?: ".")
                else "Connect to Wi-Fi to see how neighbours affect your channel.",
                fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 4.dp)
            )
            if (me != null) {
                Box(Modifier.fillMaxWidth().padding(top = 10.dp).height(1.dp).background(Line))
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Dot(Blue, 10)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(me.ssid, fontWeight = FontWeight.Bold, color = Green, maxLines = 1)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Channel: ${me.channel}  ", fontSize = 12.sp, color = Ink)
                            Box(
                                Modifier.border(1.dp, Green, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp)
                            ) { Text("CONNECTED", fontSize = 9.sp, color = Green, fontWeight = FontWeight.Bold) }
                        }
                    }
                    Text("${me.level} dBm", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = dbmColor(me.level))
                }
            }
        }

        // segmented switch
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill("SSID Scan", mode == 0) { mode = 0 }
            Pill("Channel Health", mode == 1) { mode = 1 }
            Spacer(Modifier.weight(1f))
            Text(
                when (sort) {
                    1 -> "Sort: channel"
                    2 -> "Sort: name"
                    else -> "Sort: signal"
                },
                color = Blue, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clickable { sort = (sort + 1) % 3 }
            )
        }

        if (mode == 0) {
            Panel {
                if (shown.isEmpty()) Text("No networks to show. Tap Scan.", color = Muted, fontSize = 13.sp)
                shown.forEachIndexed { i, n ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
                    SsidRow(n, nets, n.bssid == open, onClick = { open = if (open == n.bssid) null else n.bssid })
                }
            }
        } else {
            ChannelHealth(shown, band, conn?.freq)
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun SsidRow(n: WifiNet, all: List<WifiNet>, open: Boolean, onClick: () -> Unit) {
    val conflicts = Analysis.conflictsOf(n, all)
    val col = dbmColor(n.level)
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 11.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(if (conflicts.isEmpty()) Muted else Amber, 9)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(n.ssid, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Ink, maxLines = 1)
                Text(
                    "${n.channel} · " + if (conflicts.isEmpty()) "no conflict" else "conflicts with ${conflicts.size}",
                    fontSize = 12.sp, color = if (conflicts.isEmpty()) Muted else Amber
                )
            }
            Text("${n.level} dBm", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = col)
            Text("  ›", color = Muted, fontSize = 18.sp)
        }
        if (open) {
            Column(Modifier.padding(start = 21.dp, top = 8.dp)) {
                Text("Channel ${n.channel}  ·  ${n.width}  ·  ${n.band}", fontSize = 12.sp, color = Ink)
                Text("${n.security}  ·  Quality ${n.quality}% (${qualityLabel(n.quality)})", fontSize = 12.sp, color = Ink)
                Text(n.bssid, fontSize = 11.sp, color = Muted)
            }
        }
    }
}

@Composable
private fun ConflictMap(shown: List<WifiNet>, all: List<WifiNet>, conn: ConnInfo?) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(210.dp)) {
        val hw = maxWidth.value / 2f
        val hh = 92f
        listOf(0.95f, 0.66f, 0.38f).forEachIndexed { i, f ->
            Box(
                Modifier.align(Alignment.Center)
                    .size(width = (2 * hw * f).dp, height = (2 * hh * f).dp)
                    .background(Blue.copy(alpha = 0.04f + 0.03f * i), CircleShape)
                    .border(1.dp, Blue.copy(alpha = 0.14f), CircleShape)
            )
        }
        shown.take(24).forEach { n ->
            val ang = Math.toRadians(((n.bssid.hashCode() and 0x7fffffff) % 360).toDouble())
            val r = 0.2f + ((-n.level - 35).coerceIn(0, 55)) / 55f * 0.7f
            val dx = (cos(ang) * r * (hw - 16)).toFloat()
            val dy = (sin(ang) * r * (hh - 12)).toFloat()
            val isMe = n.bssid.equals(conn?.bssid, ignoreCase = true)
            val c = if (isMe) Blue else if (Analysis.conflictsOf(n, all).isNotEmpty()) Amber else Muted
            Row(
                Modifier.align(Alignment.Center).offset(x = dx.dp, y = dy.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(if (isMe) 11.dp else 7.dp).background(c, CircleShape))
                Text("${n.channel}", fontSize = 9.sp, color = c)
            }
        }
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("📱", fontSize = 22.sp)
            Text("Your phone", fontSize = 10.sp, color = Blue, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun ChannelHealth(nets: List<WifiNet>, band: String, connFreq: Int?) {
    val byFreq = nets.groupBy { it.freq }.toSortedMap()
    val cols = mutableListOf<Triple<Int, Int, Int>>() // freq, channel, count
    if (band == "2.4") {
        for (ch in 1..13) cols += Triple(2407 + ch * 5, ch, byFreq[2407 + ch * 5]?.size ?: 0)
        byFreq[2484]?.let { cols += Triple(2484, 14, it.size) }
    } else {
        byFreq.forEach { (f, v) -> cols += Triple(f, v.first().channel, v.size) }
    }
    val maxCount = (cols.maxOfOrNull { it.third } ?: 1).coerceAtLeast(1)
    Panel {
        Text("Channel congestion", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Ink)
        Text("Bar = networks on a channel · blue number = your channel", fontSize = 11.sp, color = Muted)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 10.dp).height(130.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            cols.forEach { (f, ch, cnt) ->
                val color = when {
                    cnt == 0 -> Line
                    cnt >= 4 -> Red
                    cnt >= 2 -> Amber
                    else -> Green
                }
                Column(
                    Modifier.width(if (band == "2.4") 24.dp else 30.dp).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    if (cnt > 0) Text("$cnt", fontSize = 10.sp, color = Muted)
                    Box(
                        Modifier.width(14.dp).height((6 + 78f * cnt / maxCount).dp)
                            .background(color, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                    )
                    Text(
                        "$ch", fontSize = 10.sp,
                        color = if (f == connFreq) Blue else Muted,
                        fontWeight = if (f == connFreq) FontWeight.Bold else FontWeight.Normal
                    )
                }
            }
        }
        if (nets.any { it.band == "2.4 GHz" }) {
            Text(
                "Least crowded 2.4 GHz channel: ${ReportBuilder.bestChannel24(nets)}",
                fontSize = 12.sp, color = Green, modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}
