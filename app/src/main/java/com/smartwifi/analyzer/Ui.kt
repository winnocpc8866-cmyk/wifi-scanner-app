package com.smartwifi.analyzer

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.util.Locale

private val Green = Color(0xFF2E7D32)
private val Amber = Color(0xFFF9A825)
private val Red = Color(0xFFC62828)

private fun qColor(q: Int) = when {
    q >= 60 -> Green
    q >= 40 -> Amber
    else -> Red
}

private fun ms(v: Double?) = if (v == null) "-" else String.format(Locale.US, "%.0f", v)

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
        vm.startPing()
    }
    LaunchedEffect(Unit) {
        val ok = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!ok) launcher.launch(perms)
    }

    val items = listOf("Scan" to "📶", "Ping" to "⏱", "Report" to "📄")
    Scaffold(
        bottomBar = {
            NavigationBar {
                items.forEachIndexed { i, (label, icon) ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Text(icon, fontSize = 20.sp) },
                        label = { Text(label) }
                    )
                }
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> ScanScreen(vm)
                1 -> PingScreen(vm)
                else -> ReportScreen(vm)
            }
        }
    }
}

@Composable
private fun Title(text: String) {
    Text(text, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
}

// ------------------------------------------------------------------ SCAN

@Composable
fun ScanScreen(vm: AppViewModel) {
    val nets by vm.networks.collectAsState()
    val scanning by vm.scanning.collectAsState()
    val msg by vm.scanMsg.collectAsState()
    val conn by vm.conn.collectAsState()

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Column(Modifier.padding(top = 12.dp)) {
                Title("Wi-Fi Scanner")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Button(onClick = { vm.scan() }, enabled = !scanning) {
                        Text(if (scanning) "Scanning…" else "Scan Now")
                    }
                    Text("  ${nets.size} networks (auto-refresh 20s)", fontSize = 12.sp)
                }
            }
        }
        conn?.let { c -> item { ConnCard(c) } }
        msg?.let { m -> item { Text(m, color = Red, fontSize = 13.sp) } }
        if (nets.isNotEmpty()) item { ChannelSummary(nets) }
        items(nets) { n -> NetRow(n) }
        item { Box(Modifier.height(8.dp)) }
    }
}

@Composable
private fun ConnCard(c: ConnInfo) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE3F2FD))) {
        Column(Modifier.padding(12.dp)) {
            Text("Connected: ${c.transport}", fontWeight = FontWeight.Bold)
            if (c.transport == "Wi-Fi") {
                Text("${c.ssid ?: "-"}  (${c.bssid ?: "-"})", fontSize = 13.sp)
                val q = c.rssi?.let { qualityPct(it) }
                Text(
                    "Signal ${c.rssi ?: "-"} dBm" + (q?.let { "  •  $it% ${qualityLabel(it)}" } ?: "") +
                        "  •  Ch ${c.channel ?: "-"} (${c.band ?: "-"})  •  ${c.linkSpeed ?: "-"} Mbps",
                    fontSize = 13.sp
                )
            }
            Text("IP ${c.ip ?: "-"}   Gateway ${c.gateway ?: "-"}", fontSize = 13.sp)
        }
    }
}

@Composable
private fun ChannelSummary(nets: List<WifiNet>) {
    Card {
        Column(Modifier.padding(12.dp)) {
            Text("Channel usage", fontWeight = FontWeight.Bold)
            nets.groupBy { it.band to it.channel }
                .toSortedMap(compareBy<Pair<String, Int>>({ it.first }, { it.second }))
                .forEach { (k, v) ->
                    val crowd = v.size
                    Text(
                        "${k.first}  ch ${k.second}:  $crowd network${if (crowd > 1) "s" else ""}  (best ${v.maxOf { it.level }} dBm)",
                        fontSize = 13.sp,
                        color = if (crowd >= 4) Red else Color.Unspecified
                    )
                }
            if (nets.any { it.band == "2.4 GHz" }) {
                Text("Least crowded 2.4 GHz channel: ${ReportBuilder.bestChannel24(nets)}", fontSize = 13.sp, color = Green)
            }
        }
    }
}

@Composable
private fun NetRow(n: WifiNet) {
    Card {
        Column(Modifier.padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(n.ssid, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("${n.level} dBm", fontWeight = FontWeight.Bold, color = qColor(n.quality))
            }
            Text(
                "Ch ${n.channel} • ${n.band} • ${n.width} • ${n.security}",
                fontSize = 12.sp
            )
            Text(n.bssid, fontSize = 11.sp, color = Color.Gray)
            Row(verticalAlignment = Alignment.CenterVertically) {
                LinearProgressIndicator(
                    progress = { n.quality / 100f },
                    modifier = Modifier.weight(1f).height(8.dp),
                    color = qColor(n.quality)
                )
                Text("  ${n.quality}% ${qualityLabel(n.quality)}", fontSize = 12.sp)
            }
        }
    }
}

// ------------------------------------------------------------------ PING

@Composable
fun PingScreen(vm: AppViewModel) {
    val stats by vm.stats.collectAsState()
    val running by vm.pinging.collectAsState()
    var showAdd by remember { mutableStateOf(false) }

    LazyColumn(
        Modifier.fillMaxSize().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Column(Modifier.padding(top = 12.dp)) {
                Title("Live Ping Monitor")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { if (running) vm.stopPing() else vm.startPing() }) {
                        Text(if (running) "Stop" else "Start")
                    }
                    OutlinedButton(onClick = { vm.resetStats() }) { Text("Reset") }
                    OutlinedButton(onClick = { showAdd = true }) { Text("+ Add") }
                }
                Text(
                    if (running) "Auto pinging every 1 second…" else "Paused",
                    fontSize = 12.sp, color = Color.Gray
                )
            }
        }
        items(stats) { s -> PingCard(s, onDelete = { vm.removeCustom(s.host) }) }
        item { Box(Modifier.height(8.dp)) }
    }

    if (showAdd) AddDialog(onDismiss = { showAdd = false }, onAdd = { vm.addCustom(it) })
}

@Composable
private fun PingCard(s: PingStat, onDelete: () -> Unit) {
    val down = s.sent > 0 && s.last == null
    val statusColor = when {
        s.sent == 0 -> Color.Gray
        down -> Red
        (s.last ?: 0.0) > 150 -> Amber
        else -> Green
    }
    Card {
        Column(Modifier.padding(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f)) {
                    Text(s.label, fontWeight = FontWeight.Bold)
                    Text(s.host.ifEmpty { s.note.ifEmpty { "detecting…" } }, fontSize = 12.sp, color = Color.Gray)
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
                "Sent ${s.sent}  Recv ${s.recv}  Lost ${s.lost} (${String.format(Locale.US, "%.1f", s.lossPct)}%)",
                fontSize = 13.sp, color = if (s.lost > 0) Red else Color.Unspecified
            )
            Text("Min ${ms(s.min)}   Avg ${ms(s.avg)}   Max ${ms(s.max)} ms", fontSize = 12.sp)
            Spark(s.history)
            if (s.custom) TextButton(onClick = onDelete) { Text("Remove", color = Red) }
        }
    }
}

@Composable
private fun Spark(h: List<Double?>) {
    Canvas(Modifier.fillMaxWidth().height(32.dp).padding(top = 4.dp)) {
        if (h.isEmpty()) return@Canvas
        val w = size.width / 40f
        h.forEachIndexed { i, v ->
            val x = i * w
            if (v == null) {
                drawRect(Color(0xFFE53935), Offset(x, 0f), Size(w * 0.7f, size.height))
            } else {
                val hh = (v.toFloat().coerceAtMost(300f) / 300f).coerceAtLeast(0.06f) * size.height
                drawRect(Color(0xFF42A5F5), Offset(x, size.height - hh), Size(w * 0.7f, hh))
            }
        }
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
                    label = { Text("IP or domain (e.g. 9.9.9.9, google.com)") },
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

// ------------------------------------------------------------------ REPORT

@Composable
fun ReportScreen(vm: AppViewModel) {
    val report by vm.report.collectAsState()
    val busy by vm.reportBusy.collectAsState()
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current

    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Title("Full Diagnosis Report")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { vm.generateReport() }, enabled = !busy) {
                Text(if (busy) "Running…" else "Run Diagnosis")
            }
            if (busy) CircularProgressIndicator(Modifier.height(24.dp))
        }
        if (report.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "Network Diagnosis Report")
                        putExtra(Intent.EXTRA_TEXT, report)
                    }
                    ctx.startActivity(Intent.createChooser(send, "Share report via"))
                }) { Text("Share") }
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(report)) }) { Text("Copy") }
            }
        }
        Card(Modifier.fillMaxSize().padding(top = 8.dp)) {
            Box(Modifier.verticalScroll(rememberScrollState()).padding(10.dp)) {
                Text(
                    if (report.isEmpty()) "Tap \"Run Diagnosis\" to scan Wi-Fi, test the router, DNS and internet, and get a full report you can share."
                    else report,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }
        }
    }
}
