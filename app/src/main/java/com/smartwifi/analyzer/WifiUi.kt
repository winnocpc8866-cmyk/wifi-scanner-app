package com.smartwifi.analyzer

import android.content.Context
import android.net.TrafficStats
import android.telephony.TelephonyManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.ln
import java.util.Locale

@Composable
fun WifiScreen(vm: AppViewModel) {
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 14.dp)) {
            UnderTabs(listOf("My link", "Devices", "Mobile data"), tab) { tab = it }
        }
        when (tab) {
            0 -> MyLink(vm)
            1 -> Devices(vm)
            else -> MobileData()
        }
    }
}

@Composable
private fun MyLink(vm: AppViewModel) {
    val conn by vm.conn.collectAsState()
    val nets by vm.networks.collectAsState()
    val hist by vm.rssiHist.collectAsState()
    val c = conn
    val me = Analysis.me(c, nets)

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (c == null || c.transport != "Wi-Fi") {
            Panel {
                Text("Not connected to Wi-Fi", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
                Text(
                    "Connect to a Wi-Fi network to see your link details. Current: ${c?.transport ?: "-"}",
                    color = Muted, fontSize = 13.sp
                )
            }
            return@Column
        }
        val dist = if (c.rssi != null && c.freq != null) Analysis.distanceM(c.rssi, c.freq) else null
        Panel {
            DistanceRings(dist)
        }
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(if (c.rssi != null) dbmColor(c.rssi) else Muted, 10)
                Spacer(Modifier.width(8.dp))
                Text(c.ssid ?: "-", fontWeight = FontWeight.Bold, fontSize = 19.sp, color = Ink, maxLines = 1)
            }
            Text(
                "${c.band ?: "-"} · channel ${c.channel ?: "-"} · ${me?.security ?: "-"}",
                fontSize = 13.sp, color = Muted, modifier = Modifier.padding(start = 18.dp, bottom = 12.dp)
            )
            Row(
                Modifier.fillMaxWidth().border(1.dp, Line, RoundedCornerShape(12.dp)).padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Connected on", fontSize = 11.sp, color = Muted)
                    Text(c.band ?: "-", fontWeight = FontWeight.Bold, color = Ink)
                    Text("(${me?.width ?: "-"})", fontSize = 11.sp, color = Muted)
                }
                Column(Modifier.weight(1f)) {
                    Text("Signal", fontSize = 11.sp, color = Muted)
                    Text(
                        "${c.rssi ?: "-"} dBm", fontWeight = FontWeight.Bold,
                        color = if (c.rssi != null) dbmColor(c.rssi) else Ink
                    )
                    Text(c.rssi?.let { qualityLabel(qualityPct(it)).lowercase() } ?: "-", fontSize = 11.sp, color = Muted)
                }
                Column(Modifier.weight(1f)) {
                    Text("PHY speed", fontSize = 11.sp, color = Muted)
                    Text("${c.linkSpeed ?: "-"} Mbps", fontWeight = FontWeight.Bold, color = Ink)
                    Text("link rate", fontSize = 11.sp, color = Muted)
                }
            }
            Text(
                "BSSID ${c.bssid ?: "-"}   ·   IP ${c.ip ?: "-"}   ·   GW ${c.gateway ?: "-"}",
                fontSize = 11.sp, color = Muted, modifier = Modifier.padding(top = 10.dp)
            )
        }
        Panel {
            Text("Signal over time", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Ink)
            SignalChart(hist)
        }
    }
}

@Composable
private fun DistanceRings(dist: Double?) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(230.dp)) {
        // ring radii (dp) on a log scale: 5 m, 15 m, 30 m
        val rings = listOf(Triple(104f, Red, "30 m"), Triple(78f, Amber, "15 m"), Triple(50f, Green, "5 m"))
        rings.forEach { (r, col, _) ->
            Box(
                Modifier.align(Alignment.Center).size((2 * r).dp)
                    .background(col.copy(alpha = 0.07f), CircleShape)
                    .border(1.dp, col.copy(alpha = 0.35f), CircleShape)
            )
        }
        rings.forEach { (r, col, label) ->
            Text(
                label, fontSize = 10.sp, color = col,
                modifier = Modifier.align(Alignment.Center).offset(x = (-r + 4).dp, y = (r * 0.62f).dp)
            )
        }
        Text("📡", fontSize = 30.sp, modifier = Modifier.align(Alignment.Center))
        if (dist != null) {
            val r = (ln(1 + dist) / ln(36.0) * 100).toFloat().coerceIn(14f, 104f)
            val ang = Math.toRadians(205.0)
            val dx = (kotlin.math.cos(ang) * r).toFloat()
            val dy = (kotlin.math.sin(ang) * r).toFloat()
            Column(
                Modifier.align(Alignment.Center).offset(x = dx.dp, y = dy.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier.background(Green, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        "~" + (if (dist < 10) String.format(Locale.US, "%.1f", dist) else String.format(Locale.US, "%.0f", dist)) + " m",
                        color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold
                    )
                }
                Text("📱 You", fontSize = 11.sp, color = Ink)
            }
        }
    }
    Text(
        "Distance is a rough estimate from signal strength.",
        fontSize = 11.sp, color = Muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun SignalChart(hist: List<Int>) {
    Row(Modifier.fillMaxWidth().height(130.dp).padding(top = 8.dp)) {
        Column(Modifier.fillMaxHeight().weight(0.12f), verticalArrangement = Arrangement.SpaceBetween) {
            listOf("-30", "-50", "-70", "-90").forEach { Text(it, fontSize = 10.sp, color = Muted) }
        }
        Canvas(Modifier.fillMaxHeight().weight(0.88f)) {
            val minD = -95f
            val maxD = -25f
            listOf(-30, -50, -70, -90).forEach { v ->
                val y = size.height * (maxD - v) / (maxD - minD)
                drawLine(Line, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            }
            if (hist.size >= 2) {
                val step = size.width / 59f
                val off = 60 - hist.size
                val path = Path()
                hist.forEachIndexed { i, v ->
                    val x = (off + i) * step
                    val y = size.height * (maxD - v.coerceIn(-95, -25)) / (maxD - minD)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, Blue, style = Stroke(2.2.dp.toPx(), join = StrokeJoin.Round))
            }
        }
    }
    Text("Last ${hist.size * 3} seconds", fontSize = 11.sp, color = Muted)
}

@Composable
private fun Devices(vm: AppViewModel) {
    val devices by vm.devices.collectAsState()
    val sweeping by vm.sweeping.collectAsState()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Find devices connected to the same Wi-Fi network.", fontSize = 13.sp, color = Muted)
        BigButton(if (sweeping) "Scanning network…" else "Scan network", enabled = !sweeping) { vm.sweepLan() }
        if (devices.isEmpty()) {
            if (!sweeping) Text("No scan yet.", color = Muted, fontSize = 13.sp)
        } else {
            Panel {
                Text("${devices.size} device(s) found", fontWeight = FontWeight.Bold, color = Ink)
                devices.forEach { d ->
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            when (d.label) {
                                "Router / Gateway" -> "📡"
                                "This phone" -> "📱"
                                else -> "💻"
                            },
                            fontSize = 20.sp
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(d.ip, fontWeight = FontWeight.SemiBold, color = Ink)
                            Text(d.label, fontSize = 11.sp, color = Muted)
                        }
                        if (d.ms != null) Text("${ms(d.ms)} ms", fontWeight = FontWeight.Bold, color = pingColor(d.ms))
                    }
                }
            }
        }
        Text("Some devices hide from ping, so the list may be incomplete.", fontSize = 11.sp, color = Muted)
    }
}

private fun fmtBytes(b: Long): String = when {
    b < 0 -> "-"
    b >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", b / (1024.0 * 1024 * 1024))
    b >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024))
    else -> String.format(Locale.US, "%.0f KB", b / 1024.0)
}

@Composable
private fun MobileData() {
    val ctx = LocalContext.current
    val tm = ctx.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
    val op = tm?.networkOperatorName.orEmpty().ifEmpty { "-" }
    val rx = TrafficStats.getMobileRxBytes()
    val tx = TrafficStats.getMobileTxBytes()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Panel {
            Text("Mobile network", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
            Text("Operator: $op", color = Ink, modifier = Modifier.padding(top = 6.dp))
            Text("Data used since last reboot", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 10.dp))
            Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Downloaded", fontSize = 11.sp, color = Muted)
                    Text(fmtBytes(rx), fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Blue)
                }
                Column(Modifier.weight(1f)) {
                    Text("Uploaded", fontSize = 11.sp, color = Muted)
                    Text(fmtBytes(tx), fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Green)
                }
            }
        }
        Text("Counts mobile-data traffic of the whole phone, not Wi-Fi.", fontSize = 11.sp, color = Muted)
    }
}
