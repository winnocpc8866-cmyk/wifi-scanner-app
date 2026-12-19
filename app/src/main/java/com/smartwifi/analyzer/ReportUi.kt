package com.smartwifi.analyzer

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val STEPS = listOf(
    "Wi-Fi scan", "ISP & public IP", "DNS lookups", "Router & internet ping",
    "Route to internet", "Speed test", "Phone health"
)

@Composable
fun ReportScreen(vm: AppViewModel, onBack: () -> Unit) {
    val fr by vm.fullReport.collectAsState()
    val text by vm.report.collectAsState()
    val busy by vm.reportBusy.collectAsState()
    val step by vm.reportStep.collectAsState()
    val speed by vm.speed.collectAsState()
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = onBack, shape = RoundedCornerShape(12.dp)) { Text("←") }
            Text("Full Diagnosis", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Ink, modifier = Modifier.weight(1f))
            if (!busy) {
                Button(
                    onClick = { vm.generateReport() }, shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Blue)
                ) { Text("Run again", fontSize = 13.sp) }
            }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (busy || fr == null) {
                Panel {
                    Text(
                        if (busy) "Running diagnosis…" else "No report yet",
                        fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink
                    )
                    Text(
                        "Includes Wi-Fi scan, ISP, DNS, router & internet ping, route, speed test and phone health.",
                        fontSize = 12.sp, color = Muted, modifier = Modifier.padding(bottom = 10.dp)
                    )
                    if (busy) {
                        LinearProgressIndicator(
                            progress = { step / STEPS.size.toFloat() },
                            modifier = Modifier.fillMaxWidth().height(6.dp), color = Blue, trackColor = Line
                        )
                        if (step == 5) {
                            Text(
                                "${speed.phase}  ↓ ${f1(speed.down)}  ↑ ${f1(speed.up)} Mbps",
                                fontSize = 12.sp, color = Blue, modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                    }
                    STEPS.forEachIndexed { i, name ->
                        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (i < step) "✔" else if (i == step && busy) "●" else "○",
                                color = if (i < step) Green else if (i == step && busy) Blue else Muted,
                                fontWeight = FontWeight.Bold, modifier = Modifier.width(24.dp)
                            )
                            Text(
                                name, fontSize = 14.sp,
                                color = if (i <= step && busy || i < step) Ink else Muted,
                                fontWeight = if (i == step && busy) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    }
                }
                if (!busy) BigButton("Run full diagnosis") { vm.generateReport() }
                return@Column
            }
            val r = fr ?: return@Column

            // share row
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, "Network Diagnosis Report")
                            putExtra(Intent.EXTRA_TEXT, text)
                        }
                        ctx.startActivity(Intent.createChooser(send, "Share report via"))
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Green)
                ) { Text("Share report") }
                OutlinedButton(onClick = { clipboard.setText(AnnotatedString(text)) }, shape = RoundedCornerShape(12.dp)) {
                    Text("Copy")
                }
            }

            // score
            Panel {
                val sc = r.score
                val col = if (sc >= 70) Green else if (sc >= 50) Amber else Red
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Gauge(sc, col, "", diameter = 92, fontSp = 22)
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text("Network health", fontSize = 12.sp, color = Muted)
                        Text(ReportBuilder.scoreLabel(sc), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = col)
                        Text(r.time, fontSize = 11.sp, color = Muted)
                        Text(r.device, fontSize = 11.sp, color = Muted)
                    }
                }
            }

            // findings
            Panel {
                Text("What we found", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
                r.findings.forEach { f ->
                    val c = when {
                        f.startsWith("✖") -> Red
                        f.startsWith("⚠") -> Amber
                        else -> Green
                    }
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.Top) {
                        Text(f.take(1), color = c, fontWeight = FontWeight.Bold, modifier = Modifier.width(24.dp))
                        Text(f.drop(1).trim(), fontSize = 13.sp, color = Ink)
                    }
                }
            }

            // speed
            Panel {
                Text("Speed test", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
                Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Big("Download", f1(r.speed.down), "Mbps", Blue, Modifier.weight(1f))
                    Big("Upload", f1(r.speed.up), "Mbps", Green, Modifier.weight(1f))
                    Big("Ping", ms(r.speed.pingMs), "ms", pingColor(r.speed.pingMs), Modifier.weight(1f))
                }
            }

            // link
            val ci = r.conn
            Panel {
                Text("Connection", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
                KV("Type", ci.transport)
                if (ci.transport == "Wi-Fi") {
                    val me = Analysis.me(ci, r.nets)
                    KV("Network", ci.ssid ?: "-")
                    KV("Band / channel", "${ci.band ?: "-"} · ch ${ci.channel ?: "-"} · ${me?.width ?: "-"}")
                    KV("Signal", ci.rssi?.let { "$it dBm · ${qualityLabel(qualityPct(it))}" } ?: "-")
                    KV("Link speed", ci.linkSpeed?.let { "$it Mbps" } ?: "-")
                    KV("Security", me?.security ?: "-")
                }
                KV("IP address", ci.ip ?: "-")
                KV("Gateway", ci.gateway ?: "-")
                KV("DNS", if (ci.dns.isEmpty()) "-" else ci.dns.joinToString(", "))
            }

            // isp
            Panel {
                Text("ISP", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
                KV("Provider", r.isp?.name ?: "-")
                KV("Public IP", r.isp?.ip ?: "-")
                KV("ASN", r.isp?.asn ?: "-")
                KV("Location", r.isp?.place?.ifEmpty { "-" } ?: "-")
            }

            // latency
            Panel {
                Text("Router & internet latency", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
                r.stats.forEach { s ->
                    Box(Modifier.fillMaxWidth().padding(top = 8.dp).height(1.dp).background(Line))
                    val down = s.sent > 0 && s.recv == 0
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Dot(if (s.sent == 0) Muted else if (down) Red else pingColor(s.avg))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.label, fontWeight = FontWeight.SemiBold, color = Ink)
                            Text(
                                if (s.sent == 0) s.note.ifEmpty { "no data" } else "${s.host} · loss ${f1(s.lossPct)}% · max ${ms(s.max)} ms",
                                fontSize = 11.sp, color = if (s.lost > 0) Red else Muted
                            )
                        }
                        Text(
                            if (s.sent == 0) "-" else if (down) "✕" else "${ms(s.avg)} ms",
                            fontWeight = FontWeight.Bold, color = if (down) Red else pingColor(s.avg)
                        )
                    }
                }
            }

            // dns
            Panel {
                Text("DNS lookups", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
                r.dns.forEach { (h, t) ->
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Text(h, modifier = Modifier.weight(1f), color = Ink)
                        Text(
                            if (t == null) "failed" else "${ms(t)} ms", fontWeight = FontWeight.Bold,
                            color = if (t == null) Red else if (t > 200) Amber else Green
                        )
                    }
                }
            }

            // route
            Panel {
                Text("Route to internet (1.1.1.1)", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
                if (r.hops.isEmpty()) Text("not available", color = Muted, fontSize = 13.sp)
                r.hops.forEach { h ->
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${h.ttl}", color = Muted, fontWeight = FontWeight.Bold, modifier = Modifier.width(26.dp))
                        Text(h.ip ?: "* no reply", modifier = Modifier.weight(1f), color = if (h.ip == null) Muted else Ink)
                        if (h.ms != null) Text("~${ms(h.ms)} ms", fontWeight = FontWeight.Bold, color = pingColor(h.ms))
                    }
                }
            }

            // nearby wifi
            Panel {
                Text("Nearby Wi-Fi (${r.nets.size})", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
                r.nets.take(10).forEach { n ->
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(n.ssid, fontWeight = FontWeight.SemiBold, color = Ink, maxLines = 1)
                            Text("ch ${n.channel} · ${n.width} · ${n.band}", fontSize = 11.sp, color = Muted)
                        }
                        Text("${n.level} dBm", fontWeight = FontWeight.Bold, color = dbmColor(n.level))
                    }
                }
                if (r.nets.size > 10) Text("+ ${r.nets.size - 10} more", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(top = 6.dp))
                if (r.nets.any { it.band == "2.4 GHz" }) {
                    Text(
                        "Least crowded 2.4 GHz channel: ${ReportBuilder.bestChannel24(r.nets)}",
                        fontSize = 12.sp, color = Green, modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }

            // phone
            r.phone?.let { p ->
                Panel {
                    Text("This phone", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        Gauge(p.first, if (p.first > 85) Red else if (p.first > 70) Amber else Green, "RAM")
                        Gauge(p.second, if (p.second > 90) Red else if (p.second > 75) Amber else Green, "Storage")
                        Gauge(p.third, if (p.third < 20) Red else if (p.third < 40) Amber else Green, "Battery")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun Big(title: String, value: String, unit: String, color: Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, fontSize = 12.sp, color = Muted)
        Text(value, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = color)
        Text(unit, fontSize = 11.sp, color = Muted, textAlign = TextAlign.Center)
    }
}

@Composable
private fun KV(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(k, color = Muted, fontSize = 13.sp, modifier = Modifier.weight(0.38f))
        Text(v, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(0.62f))
    }
}
