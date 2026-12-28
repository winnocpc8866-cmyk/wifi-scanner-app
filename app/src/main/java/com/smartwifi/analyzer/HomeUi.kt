package com.smartwifi.analyzer

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun HomeScreen(vm: AppViewModel, onOpenReport: () -> Unit, onOpenFast: (String, String) -> Unit, onOpenCache: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val conn by vm.conn.collectAsState()
    val nets by vm.networks.collectAsState()
    val stats by vm.stats.collectAsState()
    val isp by vm.isp.collectAsState()
    val dns by vm.dnsMs.collectAsState()
    val phone by vm.phone.collectAsState()
    val ramFree by vm.ramFreeMb.collectAsState()
    val speed by vm.speed.collectAsState()
    val fast by vm.fast.collectAsState()
    val report by vm.fullReport.collectAsState()

    var editing by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf<String?>(null) }
    var showAdd by remember { mutableStateOf(false) }

    val gw = stats.firstOrNull { it.key == "gateway" }
    val net = stats.firstOrNull { it.host == "8.8.8.8" }
    val c = conn

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.Image(
                androidx.compose.ui.res.painterResource(R.drawable.ar_logo), "AR ZONE",
                Modifier.height(44.dp).clip(RoundedCornerShape(12.dp)).background(Color.White).padding(horizontal = 6.dp, vertical = 2.dp),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit
            )
            Box(Modifier.weight(1f).padding(start = 10.dp)) { Heading("AR Analizer", "Live network health") }
            Box(
                Modifier.size(44.dp).background(Chip, CircleShape).clickable {
                    Palette.set(ctx, if (Palette.dark) 1 else 2)
                },
                contentAlignment = Alignment.Center
            ) { Text(if (Palette.dark) "☀" else "☾", fontSize = 20.sp, color = Ink) }
        }

        // hero
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(Grad).padding(20.dp)
        ) {
            Column {
                Text(c?.ssid?.trim('"') ?: (c?.transport ?: "Not connected"), color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Text(
                    listOfNotNull(c?.band, c?.channel?.let { "ch $it" }, c?.linkSpeed?.let { "$it Mbps" }).joinToString("  ·  ").ifEmpty { "—" },
                    color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HeroChip("Signal", c?.rssi?.let { "$it dBm" } ?: "-")
                    HeroChip("Router", if (gw?.last != null) "${ms(gw.last)} ms" else "-")
                    HeroChip("Internet", if (net?.last != null) "${ms(net.last)} ms" else "-")
                    HeroChip("DNS", if (dns != null) "${ms(dns)} ms" else "-")
                }
            }
        }

        // topology
        Panel {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val netSent = (net?.sent ?: 0) > 0
                Node(
                    NodeKind.Globe, isp?.name ?: "Internet", isp?.ip ?: "-",
                    if (net?.last != null) "${ms(net.last)} ms" else if (netSent) "offline" else "…",
                    if (netSent) pingColor(net?.last) else Muted,
                    Modifier.weight(1f)
                )
                Text(">", color = Muted, fontSize = 18.sp)
                val gwSent = (gw?.sent ?: 0) > 0
                Node(
                    NodeKind.Router, "Router", gw?.host?.ifEmpty { "-" } ?: "-",
                    if (gw?.last != null) "${ms(gw.last)} ms" else if (gwSent) "no reply" else "…",
                    if (gwSent) pingColor(gw?.last) else Muted,
                    Modifier.weight(1f)
                )
                Text(">", color = Muted, fontSize = 18.sp)
                Node(
                    NodeKind.Phone, Build.MODEL, c?.ip ?: "-",
                    if (c?.rssi != null) "${c.rssi} dBm" else c?.transport ?: "-",
                    c?.rssi?.let { dbmColor(it) } ?: Muted,
                    Modifier.weight(1f)
                )
            }
        }

        BigButton("Run full diagnosis", outlined = true) {
            vm.generateReport()
            onOpenReport()
        }
        BigButton("Facebook cache speed test", outlined = true) { onOpenCache() }
        if (report != null) {
            Text(
                "View saved report",
                color = Blue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().clickable { onOpenReport() }
            )
        }

        // stats grid
        Panel {
            val q = c?.rssi?.let { qualityPct(it) }
            val m = Analysis.me(c, nets)
            val ov = if (m != null) Analysis.conflictsOf(m, nets).size else 0
            Row(Modifier.fillMaxWidth()) {
                Stat(
                    "Signal", c?.rssi?.let { "$it dBm" } ?: "-",
                    q?.let { qualityLabel(it).lowercase() } ?: "-",
                    q?.let { qColor(it) } ?: Ink, Modifier.weight(1f)
                )
                Stat("Link speed", c?.linkSpeed?.let { "$it Mbps" } ?: "-", "wi-fi rate", Ink, Modifier.weight(1f))
                Stat(
                    "Overlap", if (m != null) "$ov" else "-",
                    if (m != null) "ch ${m.channel} · ${if (ov >= 4) "busy" else "quiet"}" else "-",
                    if (ov >= 4) Red else Ink, Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth()) {
                Stat(
                    "Gateway", if (gw?.last != null) "${ms(gw.last)} ms" else "-",
                    "loss ${f1(gw?.lossPct ?: 0.0)}%",
                    if ((gw?.lost ?: 0) > 0) Red else Ink, Modifier.weight(1f)
                )
                Stat("DNS", if (dns != null) "${ms(dns)} ms" else "-", "resolving", Ink, Modifier.weight(1f))
                Stat(
                    "This phone", phone?.let { "${it.first}% RAM" } ?: "-",
                    "$ramFree MB free", Ink, Modifier.weight(1f)
                )
            }
        }

        // speed test
        Panel {
            Text("Speed test", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
            Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 6.dp)) {
                Text(
                    if (speed.down != null) f1(speed.down) else "--",
                    fontSize = 46.sp, fontWeight = FontWeight.Bold, color = Ink
                )
                Text(" Mbps down", color = Muted, modifier = Modifier.padding(bottom = 8.dp))
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text("${if (speed.up != null) f1(speed.up) else "--"} up", fontWeight = FontWeight.SemiBold, color = Green)
                    Text("${if (speed.pingMs != null) ms(speed.pingMs) else "--"} ms ping", fontWeight = FontWeight.SemiBold, color = Blue)
                }
            }
            Text(
                if (speed.running) speed.phase else speed.time.ifEmpty { "Measure download, upload and ping" },
                fontSize = 12.sp, color = Muted, modifier = Modifier.padding(bottom = 10.dp)
            )
            BigButton(if (speed.running) "Testing…" else "Start speed test", enabled = !speed.running) { vm.runSpeedTest() }
            Spacer(Modifier.height(8.dp))
            Text("More speed test sites", fontSize = 12.sp, color = Muted)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                SiteTile("Fast.com", Color(0xFFE5202E)) { onOpenFast("Fast.com", "https://fast.com/") }
                SiteTile("Speedtest", Color(0xFF141526)) { onOpenFast("Speedtest.net", "https://www.speedtest.net/") }
                SiteTile("GFiber", Color(0xFF16A265)) { onOpenFast("GFiber speed test", "https://gfiber.com/speedtest") }
                FacebookTile { onOpenCache() }
            }
            fast?.let { f ->
                if (f.done) {
                    Text(
                        "Fast.com: ${f.down} ${f.unit}" + (f.up?.let { "  ·  ↑ $it" } ?: "") + (f.latency?.let { "  ·  $it ms" } ?: ""),
                        fontSize = 13.sp, color = Blue, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }

        // live ping list
        Panel {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Live ping", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink, modifier = Modifier.weight(1f))
                Text(
                    if (editing) "Done" else "Edit", color = Blue, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { editing = !editing }
                )
            }
            stats.forEach { s ->
                Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
                PingRow(
                    s, editing, expanded == s.key,
                    onClick = { expanded = if (expanded == s.key) null else s.key },
                    onDelete = { vm.removeCustom(s.host) }
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "+  Add an IP or hostname", color = Blue, fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f).clickable { showAdd = true }
                )
                Text("every 1 s", color = Muted, fontSize = 12.sp)
            }
        }

        // phone gauges
        Panel {
            Text("This phone", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
            Spacer(Modifier.height(10.dp))
            val p = phone
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                Gauge(p?.first ?: 0, if ((p?.first ?: 0) > 85) Red else if ((p?.first ?: 0) > 70) Amber else Green, "RAM")
                Gauge(p?.second ?: 0, if ((p?.second ?: 0) > 90) Red else if ((p?.second ?: 0) > 75) Amber else Green, "Storage")
                Gauge(p?.third ?: 0, if ((p?.third ?: 0) < 20) Red else if ((p?.third ?: 0) < 40) Amber else Green, "Battery")
            }
        }

        Panel {
            Text("Appearance", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("System", Palette.mode == 0) { Palette.set(ctx, 0) }
                Pill("Light", Palette.mode == 1) { Palette.set(ctx, 1) }
                Pill("Dark", Palette.mode == 2) { Palette.set(ctx, 2) }
            }
        }
        Spacer(Modifier.height(6.dp))
    }

    if (showAdd) AddDialog(onDismiss = { showAdd = false }, onAdd = { vm.addCustom(it) })
}

@Composable
private fun PingRow(s: PingStat, editing: Boolean, expanded: Boolean, onClick: () -> Unit, onDelete: () -> Unit) {
    val down = s.sent > 0 && s.last == null
    val col = when {
        s.sent == 0 || s.host.isEmpty() -> Muted
        down -> Red
        else -> pingColor(s.last)
    }
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Dot(col)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1.3f)) {
                Text(s.label, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Ink, maxLines = 1)
                Text(s.host.ifEmpty { s.note.ifEmpty { "detecting…" } }, fontSize = 11.sp, color = Muted, maxLines = 1)
            }
            MiniSpark(s.history, Modifier.weight(1f).height(28.dp), if (down) Red else Green)
            Spacer(Modifier.width(8.dp))
            Row(Modifier.width(62.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.Bottom) {
                Text(
                    if (s.sent == 0 || s.host.isEmpty()) "…" else if (down) "✕" else ms(s.last),
                    fontSize = 18.sp, fontWeight = FontWeight.Bold, color = col
                )
                if (!down && s.last != null) Text("ms", fontSize = 10.sp, color = Muted, modifier = Modifier.padding(bottom = 3.dp))
            }
            if (editing && s.custom) {
                Text("  ✕", color = Red, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { onDelete() })
            }
        }
        if (expanded) {
            Text(
                "Sent ${s.sent}  ·  Recv ${s.recv}  ·  Lost ${s.lost} (${f1(s.lossPct)}%)",
                fontSize = 12.sp, color = if (s.lost > 0) Red else Ink, modifier = Modifier.padding(top = 6.dp, start = 18.dp)
            )
            Text(
                "Min ${ms(s.min)}  ·  Avg ${ms(s.avg)}  ·  Max ${ms(s.max)} ms",
                fontSize = 12.sp, color = Muted, modifier = Modifier.padding(start = 18.dp)
            )
        }
    }
}

@Composable
@Composable
private fun FacebookTile(onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).background(Color(0xFF1877F2), RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
            Text("f", fontSize = 40.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        Spacer(Modifier.height(6.dp))
        Text("Facebook", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink)
    }
}

private fun SiteTile(label: String, color: Color, onClick: () -> Unit) {
    Column(Modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(64.dp).background(color, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
            androidx.compose.foundation.Canvas(Modifier.size(38.dp)) {
                val sw = 4.dp.toPx()
                drawArc(Color.White, 150f, 240f, false, androidx.compose.ui.geometry.Offset(sw, sw),
                    androidx.compose.ui.geometry.Size(size.width - 2 * sw, size.height - 2 * sw),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                drawLine(Color.White, center, androidx.compose.ui.geometry.Offset(size.width * 0.72f, size.height * 0.3f), sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawCircle(Color.White, sw * 0.9f, center)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink)
    }
}

@Composable
private fun HeroChip(t: String, v: String) {
    Column(
        Modifier.clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(t, color = Color.White.copy(alpha = 0.8f), fontSize = 10.sp)
        Text(v, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

internal enum class NodeKind { Globe, Router, Phone }

@Composable
internal fun NodeGlyph(kind: NodeKind, size: androidx.compose.ui.unit.Dp = 30.dp) {
    val line = Blue
    val acc = Accent
    androidx.compose.foundation.Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val st = androidx.compose.ui.graphics.drawscope.Stroke(w * 0.07f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        when (kind) {
            NodeKind.Router -> {
                // antennas
                drawLine(line, androidx.compose.ui.geometry.Offset(w * 0.28f, h * 0.55f), androidx.compose.ui.geometry.Offset(w * 0.18f, h * 0.12f), w * 0.07f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(line, androidx.compose.ui.geometry.Offset(w * 0.72f, h * 0.55f), androidx.compose.ui.geometry.Offset(w * 0.82f, h * 0.12f), w * 0.07f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                // body
                drawRoundRect(line, androidx.compose.ui.geometry.Offset(w * 0.06f, h * 0.55f), androidx.compose.ui.geometry.Size(w * 0.88f, h * 0.34f),
                    androidx.compose.ui.geometry.CornerRadius(w * 0.1f), style = androidx.compose.ui.graphics.drawscope.Fill)
                // leds
                for (i in 0..2) drawCircle(if (i == 0) acc else Color.White, w * 0.045f, androidx.compose.ui.geometry.Offset(w * (0.22f + i * 0.14f), h * 0.72f))
                drawLine(Color.White, androidx.compose.ui.geometry.Offset(w * 0.68f, h * 0.72f), androidx.compose.ui.geometry.Offset(w * 0.82f, h * 0.72f), w * 0.05f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
            }
            NodeKind.Globe -> {
                drawCircle(line, w * 0.44f, center, style = st)
                drawOval(line, androidx.compose.ui.geometry.Offset(w * 0.3f, h * 0.06f), androidx.compose.ui.geometry.Size(w * 0.4f, h * 0.88f), style = st)
                drawLine(line, androidx.compose.ui.geometry.Offset(w * 0.06f, h * 0.5f), androidx.compose.ui.geometry.Offset(w * 0.94f, h * 0.5f), w * 0.07f)
                drawCircle(acc, w * 0.07f, androidx.compose.ui.geometry.Offset(w * 0.78f, h * 0.24f))
            }
            NodeKind.Phone -> {
                drawRoundRect(line, androidx.compose.ui.geometry.Offset(w * 0.22f, h * 0.04f), androidx.compose.ui.geometry.Size(w * 0.56f, h * 0.92f),
                    androidx.compose.ui.geometry.CornerRadius(w * 0.12f), style = st)
                drawLine(line, androidx.compose.ui.geometry.Offset(w * 0.42f, h * 0.84f), androidx.compose.ui.geometry.Offset(w * 0.58f, h * 0.84f), w * 0.07f, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawCircle(acc, w * 0.07f, androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.3f))
            }
        }
    }
}

@Composable
private fun Node(icon: NodeKind, title: String, sub: String, ping: String, pingColor: Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(52.dp).background(Tint, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
            NodeGlyph(icon)
        }
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 1, color = Ink, textAlign = TextAlign.Center)
        Text(sub, fontSize = 10.sp, color = Muted, maxLines = 1)
        Text(ping, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = pingColor)
    }
}

@Composable
private fun Stat(title: String, value: String, sub: String, color: Color, modifier: Modifier) {
    Column(modifier) {
        Text(title, fontSize = 12.sp, color = Muted)
        Text(value, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
        Text(sub, fontSize = 11.sp, color = Muted, maxLines = 1)
    }
}

@Composable
internal fun AddDialog(onDismiss: () -> Unit, onAdd: (String) -> Boolean) {
    var text by remember { mutableStateOf("") }
    var err by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add ping target") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; err = false },
                    singleLine = true,
                    label = { Text("IP or domain (e.g. 9.9.9.9)") },
                    isError = err
                )
                if (err) Text("Invalid or already added", color = Red, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = { if (onAdd(text)) onDismiss() else err = true }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
