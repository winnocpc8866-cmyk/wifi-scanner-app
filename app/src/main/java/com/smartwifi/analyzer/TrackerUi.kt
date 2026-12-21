package com.smartwifi.analyzer

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.VpnService
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.lazy.items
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun TrackerScreen(vm: AppViewModel) {
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 14.dp)) {
            UnderTabs(listOf("Apps", "Route"), tab) { tab = it }
        }
        when (tab) {
            0 -> AppsTab()
            else -> RouteTab(vm)
        }
    }
}

@Composable
private fun PlayButton(running: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(if (running) Red else Blue).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(if (running) "■" else "▶", color = Color.White, fontSize = 18.sp) }
}

@Composable
private fun ProbeList(rows: List<ProbeRow>) {
    Panel {
        rows.forEachIndexed { i, r ->
            if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Dot(if (r.ip == null) Red else pingColor(r.ms))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.host, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Ink, maxLines = 1)
                    Text(
                        if (r.ip == null) "DNS lookup failed" else "${r.ip} · ${r.owner ?: "owner unknown"}",
                        fontSize = 11.sp, color = if (r.ip == null) Red else Muted, maxLines = 1
                    )
                }
                Text(
                    if (r.ip == null) "✕" else if (r.ms == null) "no reply" else "${ms(r.ms)} ms",
                    fontWeight = FontWeight.Bold, fontSize = 15.sp, color = if (r.ip == null) Red else pingColor(r.ms)
                )
            }
        }
    }
}

class AppItem(val pkg: String, val name: String, val icon: ImageBitmap?)

private fun loadApps(ctx: Context): List<AppItem> {
    val pm = ctx.packageManager
    return pm.getInstalledApplications(0)
        .filter { it.packageName != ctx.packageName }
        .map { ai ->
            val icon = try {
                pm.getApplicationIcon(ai).toBitmap(96, 96).asImageBitmap()
            } catch (_: Throwable) {
                null
            }
            AppItem(ai.packageName, pm.getApplicationLabel(ai).toString(), icon)
        }
        .sortedBy { it.name.lowercase() }
}

@Composable
private fun AppIcon(icon: ImageBitmap?, name: String, size: Int = 32) {
    if (icon != null) {
        Image(icon, null, Modifier.size(size.dp).clip(RoundedCornerShape((size / 4).dp)))
    } else {
        Box(
            Modifier.size(size.dp).clip(RoundedCornerShape((size / 4).dp)).background(Chip),
            contentAlignment = Alignment.Center
        ) { Text(name.take(1).uppercase(), fontSize = (size / 2).sp, color = Muted, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun TickRow(icon: ImageBitmap?, name: String, sub: String, checked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon == null && name == "All Apps") {
            Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(Grad), contentAlignment = Alignment.Center) {
                Text("▦", color = Color.White, fontSize = 18.sp)
            }
        } else AppIcon(icon, name, 38)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, fontWeight = FontWeight.SemiBold, color = Ink, maxLines = 1, fontSize = 14.sp)
            Text(sub, fontSize = 10.sp, color = Muted, maxLines = 1)
        }
        Box(
            Modifier.size(26.dp).clip(RoundedCornerShape(8.dp))
                .background(if (checked) Blue else Color.Transparent)
                .border(1.5.dp, if (checked) Blue else Muted, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) { if (checked) Text("✓", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun AppsTab() {
    val ctx = LocalContext.current
    val running by CaptureState.running.collectAsState()
    val conns by CaptureState.conns.collectAsState()
    val apps by CaptureState.apps.collectAsState()
    val up by CaptureState.totalUp.collectAsState()
    val down by CaptureState.totalDown.collectAsState()
    val total by CaptureState.total.collectAsState()
    val err by CaptureState.error.collectAsState()
    val owners by CaptureState.owners.collectAsState()
    val target by CaptureState.target.collectAsState()

    val selected = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf<Long?>(null) }

    val installed by produceState(emptyList<AppItem>()) {
        value = withContext(Dispatchers.Default) { loadApps(ctx) }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) CaptureService.start(ctx, selected.toList())
    }
    LaunchedEffect(expanded) {
        val id = expanded
        if (id != null) conns.firstOrNull { it.id == id }?.let { CaptureState.lookupOwner(it.ip) }
    }

    val icons = remember(installed) { installed.associate { it.pkg to it.icon } }
    val shown = if (filter == null) conns else conns.filter { (it.pkg.ifEmpty { it.app }) == filter }
    val df = remember { SimpleDateFormat("HH:mm:ss", Locale.US) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Packet capture", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
                    Text(
                        if (selected.isEmpty()) "সব App (All Apps)" else "${selected.size}টি App নির্বাচিত",
                        fontSize = 12.sp, color = Muted
                    )
                }
                PlayButton(running) {
                    if (running) {
                        CaptureService.stop(ctx)
                    } else {
                        val i = VpnService.prepare(ctx)
                        if (i != null) launcher.launch(i) else CaptureService.start(ctx, selected.toList())
                    }
                }
            }
            if (running) {
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Dot(Green)
                    Text("  Capturing · $total connections · ↑ ${fmtB(up)}  ↓ ${fmtB(down)}", fontSize = 12.sp, color = Ink)
                }
            }
        }

        // app list with tick boxes
        Panel {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                label = { Text("App খুঁজুন") }, modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            )
            Spacer(Modifier.height(8.dp))
            val list = installed.filter { query.isBlank() || it.name.contains(query, true) || it.pkg.contains(query, true) }
            androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().height(380.dp)) {
                item {
                    TickRow(null, "All Apps", "সব App-এর traffic", selected.isEmpty(), !running) { selected.clear() }
                }
                items(list.size) { i ->
                    val app = list[i]
                    TickRow(app.icon, app.name, app.pkg, app.pkg in selected, !running) {
                        if (app.pkg in selected) selected.remove(app.pkg) else selected.add(app.pkg)
                    }
                }
            }
            if (installed.isEmpty()) Text("App list লোড হচ্ছে…", fontSize = 12.sp, color = Muted)
        }
        err?.let { Text(it, color = Red, fontSize = 13.sp) }

        if (conns.isEmpty()) {
            EmptyState(
                if (running) "Waiting for traffic…" else "Nothing captured yet",
                "Tick করে App বেছে নিন (বা All Apps) এবং start চাপুন. Every connection — the IP, who owns it and how much it moves — shows up here."
            )
            Text(
                "Capture uses Android's VPN slot on this phone. Nothing leaves your device.",
                fontSize = 11.sp, color = Muted, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
            )
        } else {
            Panel {
                Row(Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text("Connections", fontSize = 12.sp, color = Muted)
                        Text("$total", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ink)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Upload", fontSize = 12.sp, color = Muted)
                        Text(fmtB(up), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Green)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Download", fontSize = 12.sp, color = Muted)
                        Text(fmtB(down), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Blue)
                    }
                }
            }

            if (apps.size > 1) {
                Panel {
                    Text("Apps", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
                    apps.take(15).forEach { a ->
                        val key = a.pkg
                        Box(Modifier.fillMaxWidth().padding(top = 8.dp).height(1.dp).background(Line))
                        Row(
                            Modifier.fillMaxWidth().clickable { filter = if (filter == key) null else key }.padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AppIcon(icons[a.pkg], a.name, 34)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    a.name, fontWeight = FontWeight.SemiBold, maxLines = 1,
                                    color = if (filter == key) Blue else Ink
                                )
                                Text("${a.conns} connections", fontSize = 11.sp, color = Muted)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("↓ ${fmtB(a.down)}", fontSize = 12.sp, color = Blue)
                                Text("↑ ${fmtB(a.up)}", fontSize = 12.sp, color = Green)
                            }
                        }
                    }
                    if (filter != null) {
                        Text(
                            "Show all apps", color = Blue, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 4.dp).clickable { filter = null }
                        )
                    }
                }
            }

            Panel {
                Text("Connections", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
                shown.forEach { c ->
                    Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(1.dp).background(Line))
                    Column(
                        Modifier.fillMaxWidth().clickable { expanded = if (expanded == c.id) null else c.id }
                            .padding(vertical = 9.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (target == null) {
                                AppIcon(icons[c.pkg], c.app, 30)
                            } else {
                                Dot(if (c.closed) Muted else Green)
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(c.host ?: c.ip, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = Ink, maxLines = 1)
                                Text(
                                    "${c.proto} · ${c.ip}:${c.port}" + (if (target == null) " · ${c.app}" else ""),
                                    fontSize = 11.sp, color = Muted, maxLines = 1
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("↓ ${fmtB(c.down)}", fontSize = 12.sp, color = Blue)
                                Text("↑ ${fmtB(c.up)}", fontSize = 12.sp, color = Green)
                            }
                        }
                        if (expanded == c.id) {
                            Column(Modifier.padding(start = 18.dp, top = 6.dp)) {
                                Text("App: ${c.app}" + (if (c.pkg.isNotEmpty()) " (${c.pkg})" else ""), fontSize = 12.sp, color = Ink)
                                Text("Owner: ${owners[c.ip] ?: "looking up…"}", fontSize = 12.sp, color = Ink)
                                Text(
                                    "Started ${df.format(Date(c.start))} · active ${(c.last - c.start) / 1000}s · " +
                                        (if (c.closed) "closed" else "open"),
                                    fontSize = 12.sp, color = Muted
                                )
                            }
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "Traffic capture")
                            putExtra(Intent.EXTRA_TEXT, CaptureState.exportText())
                        }
                        ctx.startActivity(Intent.createChooser(send, "Share capture via"))
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Green)
                ) { Text("Share capture") }
                OutlinedButton(onClick = { CaptureState.clear(); filter = null }, shape = RoundedCornerShape(12.dp)) { Text("Clear") }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun RouteTab(vm: AppViewModel) {
    val hops by vm.hops.collectAsState()
    val tracing by vm.tracing.collectAsState()
    var host by remember { mutableStateOf("google.com") }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = host, onValueChange = { host = it }, singleLine = true,
                    label = { Text("Host or IP") }, modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(10.dp))
                PlayButton(tracing) { if (tracing) vm.stopTrace() else vm.trace(host) }
            }
        }
        if (hops.isEmpty()) {
            EmptyState(
                if (tracing) "Tracing…" else "No route yet",
                "Enter a website or IP and press start to see every router your traffic passes through."
            )
        } else {
            Panel {
                hops.forEachIndexed { i, h ->
                    if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
                    Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${h.ttl}", fontWeight = FontWeight.Bold, color = Muted, modifier = Modifier.width(28.dp))
                        Column(Modifier.weight(1f)) {
                            Text(h.ip ?: "* no reply", fontWeight = FontWeight.SemiBold, color = if (h.ip == null) Muted else Ink)
                            if (h.ip != null) Text(hopKind(h.ip), fontSize = 11.sp, color = Muted)
                        }
                        if (h.ms != null) Text("~${ms(h.ms)} ms", fontWeight = FontWeight.Bold, color = pingColor(h.ms))
                    }
                }
                if (tracing) Text("Tracing…", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
            }
            Text("Times are approximate (measured around each ping).", fontSize = 11.sp, color = Muted)
        }
    }
}

private fun hopKind(ip: String): String = when {
    ip.startsWith("192.168.") || ip.startsWith("10.") || ip.matches(Regex("172\\.(1[6-9]|2\\d|3[01])\\..*")) -> "Local / private network"
    ip.startsWith("100.64.") || ip.startsWith("100.65.") || ip.startsWith("100.66.") -> "ISP (carrier-grade NAT)"
    else -> "Public router"
}
