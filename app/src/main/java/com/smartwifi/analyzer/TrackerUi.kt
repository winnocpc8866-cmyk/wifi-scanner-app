package com.smartwifi.analyzer

import androidx.compose.foundation.background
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

private val services = linkedMapOf(
    "WhatsApp" to listOf("web.whatsapp.com", "g.whatsapp.net", "mmg.whatsapp.net", "static.whatsapp.net"),
    "YouTube" to listOf("www.youtube.com", "i.ytimg.com", "youtubei.googleapis.com", "redirector.googlevideo.com"),
    "Facebook" to listOf("www.facebook.com", "graph.facebook.com", "static.xx.fbcdn.net", "scontent.xx.fbcdn.net"),
    "Instagram" to listOf("www.instagram.com", "i.instagram.com", "scontent.cdninstagram.com"),
    "TikTok" to listOf("www.tiktok.com", "api.tiktokv.com", "v16m.tiktokcdn.com"),
    "imo" to listOf("imo.im", "www.imo.im", "cdn.imo.im"),
    "Telegram" to listOf("web.telegram.org", "telegram.org", "t.me"),
    "Google" to listOf("www.google.com", "dns.google", "www.gstatic.com"),
    "Netflix" to listOf("www.netflix.com", "api-global.netflix.com")
)

private val cdns = listOf(
    "cdnjs.cloudflare.com", "www.gstatic.com", "static.xx.fbcdn.net", "cdn.jsdelivr.net",
    "a248.e.akamai.net", "ajax.aspnetcdn.com", "cdn.fastly.net", "d1.awsstatic.com",
    "images.apple.com", "upload.wikimedia.org"
)

@Composable
fun TrackerScreen(vm: AppViewModel) {
    var tab by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 14.dp)) {
            UnderTabs(listOf("Apps", "Route", "CDN"), tab) { tab = it }
        }
        when (tab) {
            0 -> AppsTab(vm)
            1 -> RouteTab(vm)
            else -> CdnTab(vm)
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

@Composable
private fun AppsTab(vm: AppViewModel) {
    val rows by vm.probes.collectAsState()
    val busy by vm.probing.collectAsState()
    var open by remember { mutableStateOf(false) }
    var sel by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xFFF0F3F9))
                            .clickable { open = true }.padding(horizontal = 16.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("▦  ", color = Muted)
                        Text(sel ?: "Select an app", color = if (sel == null) Muted else Ink, modifier = Modifier.weight(1f))
                        Text("⌄", color = Muted)
                    }
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        DropdownMenuItem(text = { Text("All apps") }, onClick = { sel = "All apps"; open = false })
                        services.keys.forEach { k ->
                            DropdownMenuItem(text = { Text(k) }, onClick = { sel = k; open = false })
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                PlayButton(busy) {
                    if (!busy) {
                        val hosts = if (sel == null || sel == "All apps") services.values.flatten() else services[sel] ?: emptyList()
                        vm.runProbe(hosts)
                    }
                }
            }
        }
        if (rows.isEmpty()) {
            EmptyState(
                if (busy) "Checking…" else "Nothing captured yet",
                "Pick one app, or All apps, and press start. Every server it talks to — the IP, who owns it and the latency — shows up here."
            )
        } else {
            ProbeList(rows)
        }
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

@Composable
private fun CdnTab(vm: AppViewModel) {
    val rows by vm.probes.collectAsState()
    val busy by vm.probing.collectAsState()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Check which CDN edge servers answer for you and how fast.", fontSize = 13.sp, color = Muted)
        BigButton(if (busy) "Testing…" else "Test CDNs", enabled = !busy) { vm.runProbe(cdns) }
        if (rows.isNotEmpty()) ProbeList(rows)
    }
}
