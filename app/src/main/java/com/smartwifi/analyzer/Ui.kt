package com.smartwifi.analyzer

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.util.Locale

private val Bg = Color(0xFFF3F6FB)
private val Blue = Color(0xFF2F6BFF)
private val Ink = Color(0xFF1B2433)
private val Muted = Color(0xFF7A8699)
private val Green = Color(0xFF1E9E5A)
private val Amber = Color(0xFFE59A00)
private val Red = Color(0xFFD63B3B)

private fun qColor(q: Int) = when {
    q >= 60 -> Green
    q >= 40 -> Amber
    else -> Red
}

private fun pingColor(v: Double?) = when {
    v == null -> Red
    v > 150 -> Amber
    v > 60 -> Amber
    else -> Green
}

private fun ms(v: Double?) = if (v == null) "-" else String.format(Locale.US, "%.0f", v)
private fun f1(v: Double?) = if (v == null) "-" else String.format(Locale.US, "%.1f", v)

@Composable
private fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(14.dp), content = content)
    }
}

@Composable
private fun BigButton(text: String, enabled: Boolean = true, outlined: Boolean = false, onClick: () -> Unit) {
    val m = Modifier.fillMaxWidth().height(52.dp)
    if (outlined) {
        OutlinedButton(onClick, m, enabled = enabled, shape = RoundedCornerShape(14.dp)) {
            Text(text, fontWeight = FontWeight.SemiBold)
        }
    } else {
        Button(
            onClick, m, enabled = enabled, shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Blue)
        ) { Text(text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
    }
}

@Composable
private fun Heading(text: String, sub: String? = null) {
    Column(Modifier.padding(top = 6.dp, bottom = 2.dp)) {
        Text(text, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Ink)
        if (sub != null) Text(sub, fontSize = 12.sp, color = Muted)
    }
}

// =================================================================== ROOT

@Composable
fun AppRoot(vm: AppViewModel) {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }

    val perms = remember {
        buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }.toTypedArray()
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        vm.scan()
        vm.startMonitoring()
    }
    LaunchedEffect(Unit) {
        val ok = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!ok) launcher.launch(perms)
    }

    val tabs = listOf("Home" to "🏠", "Wi-Fi" to "📶", "Ping" to "⏱", "Report" to "📄")
    Scaffold(
        containerColor = Bg,
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                tabs.forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Text(icon, fontSize = 20.sp) },
                        label = { Text(label, fontSize = 11.sp) }
                    )
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> HomeScreen(vm, onGo = { tab = it })
                1 -> WifiScreen(vm)
                2 -> PingScreen(vm)
                else -> ReportScreen(vm)
            }
        }
    }
}

// =================================================================== HOME

@Composable
fun HomeScreen(vm: AppViewModel, onGo: (Int) -> Unit) {
    val conn by vm.conn.collectAsState()
    val nets by vm.networks.collectAsState()
    val stats by vm.stats.collectAsState()
    val isp by vm.isp.collectAsState()
    val dns by vm.dnsMs.collectAsState()
    val ram by vm.ram.collectAsState()
    val speed by vm.speed.collectAsState()
    val scanning by vm.scanning.collectAsState()

    val gw = stats.firstOrNull { it.key == "gateway" }
    val net = stats.firstOrNull { it.host == "8.8.8.8" }
    val c = conn

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Heading("Smart WiFi Analyzer", "Live network health")

        // topology
        Panel {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Node(
                    "🌐", isp?.first ?: "Internet", isp?.second ?: "-",
                    if (net?.last != null) "${ms(net.last)} ms" else if ((net?.sent ?: 0) > 0) "offline" else "…",
                    pingColor(net?.last).takeIf { (net?.sent ?: 0) > 0 } ?: Muted,
                    Modifier.weight(1f)
                )
                Text(">", color = Muted, fontSize = 18.sp)
                Node(
                    "📡", "Router", gw?.host?.ifEmpty { "-" } ?: "-",
                    if (gw?.last != null) "${ms(gw.last)} ms" else if ((gw?.sent ?: 0) > 0) "no reply" else "…",
                    pingColor(gw?.last).takeIf { (gw?.sent ?: 0) > 0 } ?: Muted,
                    Modifier.weight(1f)
                )
                Text(">", color = Muted, fontSize = 18.sp)
                Node(
                    "📱", Build.MODEL, c?.ip ?: "-",
                    if (c?.rssi != null) "${c.rssi} dBm" else c?.transport ?: "-",
                    c?.rssi?.let { qColor(qualityPct(it)) } ?: Muted,
                    Modifier.weight(1f)
                )
            }
        }

        BigButton(if (scanning) "Scanning…" else "Scan Wi-Fi Now", enabled = !scanning) {
            vm.scan()
            onGo(1)
        }
        BigButton("Run Full Diagnosis", outlined = true) {
            vm.generateReport()
            onGo(3)
        }

        // stats grid
        Panel {
            val q = c?.rssi?.let { qualityPct(it) }
            val ov = if (c != null) ReportBuilder.overlapping(c, nets) else 0
            Row(Modifier.fillMaxWidth()) {
                Stat(
                    "Signal", c?.rssi?.let { "$it dBm" } ?: "-",
                    q?.let { qualityLabel(it).lowercase() } ?: "-",
                    q?.let { qColor(it) } ?: Ink, Modifier.weight(1f)
                )
                Stat("Link speed", c?.linkSpeed?.let { "$it Mbps" } ?: "-", "wi-fi rate", Ink, Modifier.weight(1f))
                Stat(
                    "Overlap", if (c?.channel != null) "$ov" else "-",
                    if (c?.channel != null) "ch ${c.channel} · ${if (ov >= 4) "busy" else "quiet"}" else "-",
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
                    "This phone", ram?.let { "${it.first}% RAM" } ?: "-",
                    ram?.let { "${it.second} MB free" } ?: "-", Ink, Modifier.weight(1f)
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
                if (speed.running) speed.phase else speed.time.ifEmpty { "Tap to measure download, upload and ping" },
                fontSize = 12.sp, color = Muted, modifier = Modifier.padding(bottom = 10.dp)
            )
            BigButton(if (speed.running) "Testing…" else "Start speed test", enabled = !speed.running) { vm.runSpeedTest() }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun Node(icon: String, title: String, sub: String, ping: String, pingColor: Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(44.dp).background(Color(0xFFEAF0FF), CircleShape),
            contentAlignment = Alignment.Center
        ) { Text(icon, fontSize = 22.sp) }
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

// =================================================================== WIFI SCAN

@Composable
fun WifiScreen(vm: AppViewModel) {
    val nets by vm.networks.collectAsState()
    val scanning by vm.scanning.collectAsState()
    val msg by vm.scanMsg.collectAsState()
    val conn by vm.conn.collectAsState()
    var band by remember { mutableStateOf("All") }

    val shown = nets.filter { band == "All" || it.band.startsWith(band) }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Heading("Wi-Fi Scanner", "${nets.size} networks nearby · auto-refresh 20s") }
        item { BigButton(if (scanning) "Scanning…" else "Scan Now", enabled = !scanning) { vm.scan() } }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("All", "2.4", "5", "6").forEach { b ->
                    val label = if (b == "All") "All" else "$b GHz"
                    if (band == b) {
                        Button(
                            onClick = { band = b }, shape = RoundedCornerShape(20.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Blue)
                        ) { Text(label, fontSize = 13.sp) }
                    } else {
                        OutlinedButton(onClick = { band = b }, shape = RoundedCornerShape(20.dp)) {
                            Text(label, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
        msg?.let { m -> item { Text(m, color = Red, fontSize = 13.sp) } }
        if (shown.isNotEmpty()) item { ChannelChart(shown, band, conn?.freq) }
        items(shown) { n -> NetRow(n, n.bssid.equals(conn?.bssid, ignoreCase = true)) }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun ChannelChart(nets: List<WifiNet>, band: String, connFreq: Int?) {
    val byFreq = nets.groupBy { it.freq }.toSortedMap()
    // (freq, channel) -> count
    val cols = mutableListOf<Triple<Int, Int, Int>>()
    if (band == "2.4") {
        for (ch in 1..13) cols += Triple(2407 + ch * 5, ch, byFreq[2407 + ch * 5]?.size ?: 0)
        byFreq[2484]?.let { cols += Triple(2484, 14, it.size) }
    } else {
        byFreq.forEach { (f, v) -> cols += Triple(f, v.first().channel, v.size) }
    }
    val maxCount = (cols.maxOfOrNull { it.third } ?: 1).coerceAtLeast(1)
    Panel {
        Text("Channel congestion", fontWeight = FontWeight.Bold, color = Ink)
        Text("Bar = networks on that channel (blue number = your channel)", fontSize = 11.sp, color = Muted)
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 8.dp).height(120.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            cols.forEach { (f, ch, cnt) ->
                val color = when {
                    cnt == 0 -> Color(0xFFDDE3EE)
                    cnt >= 4 -> Red
                    cnt >= 2 -> Amber
                    else -> Green
                }
                Column(
                    Modifier.width(if (band == "2.4") 24.dp else 28.dp).fillMaxHeight(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Bottom
                ) {
                    if (cnt > 0) Text("$cnt", fontSize = 10.sp, color = Muted)
                    Box(
                        Modifier.width(14.dp)
                            .height((6 + 70f * cnt / maxCount).dp)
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
                fontSize = 12.sp, color = Green, modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

@Composable
private fun NetRow(n: WifiNet, connected: Boolean) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(46.dp).background(qColor(n.quality).copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center
            ) { Text("${n.quality}%", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = qColor(n.quality)) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(n.ssid, fontWeight = FontWeight.Bold, color = Ink, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                    if (connected) Text("  ● Connected", fontSize = 11.sp, color = Blue, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    "Channel ${n.channel}  ·  ${n.width}  ·  ${n.band}",
                    fontSize = 12.sp, color = Ink
                )
                Text("${n.security}  ·  ${n.bssid}", fontSize = 10.sp, color = Muted, maxLines = 1)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("${n.level}", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = qColor(n.quality))
                Text("dBm", fontSize = 10.sp, color = Muted)
            }
        }
        LinearProgressIndicator(
            progress = { n.quality / 100f },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(6.dp),
            color = qColor(n.quality),
            trackColor = Color(0xFFE8ECF3)
        )
        Text(qualityLabel(n.quality), fontSize = 11.sp, color = Muted, modifier = Modifier.padding(top = 2.dp))
    }
}

// =================================================================== PING

@Composable
fun PingScreen(vm: AppViewModel) {
    val stats by vm.stats.collectAsState()
    val running by vm.pinging.collectAsState()
    var showAdd by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column {
                Heading("Live Ping Monitor", if (running) "Auto pinging every 1 second…" else "Paused")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                    Button(
                        onClick = { if (running) vm.stopPing() else vm.startPing() },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Blue)
                    ) { Text(if (running) "Stop" else "Start") }
                    OutlinedButton(onClick = { vm.resetStats() }, shape = RoundedCornerShape(12.dp)) { Text("Reset") }
                    OutlinedButton(onClick = { showAdd = true }, shape = RoundedCornerShape(12.dp)) { Text("+ Add") }
                }
            }
        }
        items(stats) { s -> PingCard(s, onDelete = { vm.removeCustom(s.host) }) }
        item { Spacer(Modifier.height(8.dp)) }
    }
    if (showAdd) AddDialog(onDismiss = { showAdd = false }, onAdd = { vm.addCustom(it) })
}

@Composable
private fun PingCard(s: PingStat, onDelete: () -> Unit) {
    val down = s.sent > 0 && s.last == null
    val statusColor = when {
        s.sent == 0 -> Muted
        down -> Red
        else -> pingColor(s.last)
    }
    Panel {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.label, fontWeight = FontWeight.Bold, color = Ink)
                Text(s.host.ifEmpty { s.note.ifEmpty { "detecting…" } }, fontSize = 12.sp, color = Muted)
            }
            Text(
                when {
                    s.sent == 0 -> "…"
                    down -> "TIMEOUT"
                    else -> "${ms(s.last)} ms"
                },
                fontSize = 20.sp, fontWeight = FontWeight.Bold, color = statusColor
            )
        }
        Text(
            "Sent ${s.sent}  Recv ${s.recv}  Lost ${s.lost} (${f1(s.lossPct)}%)",
            fontSize = 13.sp, color = if (s.lost > 0) Red else Ink, modifier = Modifier.padding(top = 4.dp)
        )
        Text("Min ${ms(s.min)}   Avg ${ms(s.avg)}   Max ${ms(s.max)} ms", fontSize = 12.sp, color = Muted)
        Spark(s.history)
        if (s.custom) TextButton(onClick = onDelete) { Text("Remove", color = Red) }
    }
}

@Composable
private fun Spark(h: List<Double?>) {
    Row(
        Modifier.fillMaxWidth().height(34.dp).padding(top = 6.dp),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        h.forEach { v ->
            val hh = if (v == null) 28f else (v.toFloat().coerceAtMost(300f) / 300f * 28f).coerceAtLeast(3f)
            Box(
                Modifier.weight(1f).height(hh.dp)
                    .background(if (v == null) Red else Color(0xFF5B8CFF), RoundedCornerShape(2.dp))
            )
        }
        repeat((40 - h.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun AddDialog(onDismiss: () -> Unit, onAdd: (String) -> Boolean) {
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

// =================================================================== REPORT

@Composable
fun ReportScreen(vm: AppViewModel) {
    val report by vm.report.collectAsState()
    val busy by vm.reportBusy.collectAsState()
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current

    Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Heading("Full Diagnosis Report", "Wi-Fi + router + DNS + internet")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.weight(1f)) {
                BigButton(if (busy) "Running…" else "Run Diagnosis", enabled = !busy) { vm.generateReport() }
            }
            if (busy) CircularProgressIndicator(Modifier.size(28.dp))
        }
        if (report.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "Network Diagnosis Report")
                            putExtra(Intent.EXTRA_TEXT, report)
                        }
                        ctx.startActivity(Intent.createChooser(send, "Share report via"))
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Blue)
                ) { Text("Share") }
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(report)) }, shape = RoundedCornerShape(12.dp)) {
                    Text("Copy")
                }
            }
        }
        Card(
            Modifier.fillMaxSize(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White)
        ) {
            Box(Modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
                Text(
                    if (report.isEmpty()) "Tap \"Run Diagnosis\" to scan Wi-Fi, test the router, DNS and internet, then share the full report."
                    else report,
                    fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = Ink
                )
            }
        }
    }
}
