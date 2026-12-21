package com.smartwifi.analyzer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun IspScreen(vm: AppViewModel, onLogout: () -> Unit) {
    val isp by vm.isp.collectAsState()
    val stats by vm.stats.collectAsState()
    val dnsTest by vm.dnsTest.collectAsState()
    val dnsBusy by vm.dnsTesting.collectAsState()
    val conn by vm.conn.collectAsState()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Heading("ISP", "Who provides your internet")

        Panel {
            Text(isp?.name ?: "Detecting…", fontWeight = FontWeight.Bold, fontSize = 22.sp, color = Ink)
            Text(conn?.transport ?: "-", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(bottom = 10.dp))
            InfoRow("Public IP", isp?.ip ?: "-")
            InfoRow("ASN", isp?.asn ?: "-")
            InfoRow("Organization", isp?.org ?: "-")
            InfoRow("Location", isp?.place?.ifEmpty { "-" } ?: "-")
            InfoRow("Time zone", isp?.tz?.ifEmpty { "-" } ?: "-")
            InfoRow("DNS servers", conn?.dns?.joinToString(", ")?.ifEmpty { "-" } ?: "-")
        }
        BigButton("Refresh ISP info", outlined = true) { vm.refreshIsp() }

        Panel {
            Text("Internet quality", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
            val rows = stats.filter { it.key == "gateway" || it.host == "1.1.1.1" || it.host == "8.8.8.8" }
            if (rows.all { it.sent == 0 }) Text("Collecting data…", color = Muted, fontSize = 13.sp)
            rows.filter { it.sent > 0 }.forEach { s ->
                Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.label, fontWeight = FontWeight.SemiBold, color = Ink)
                        Text(
                            "avg ${ms(s.avg)} ms · loss ${f1(s.lossPct)}% (${s.lost} of ${s.sent})",
                            fontSize = 11.sp, color = if (s.lost > 0) Red else Muted
                        )
                    }
                    Text(
                        if (s.last == null) "✕" else "${ms(s.last)} ms",
                        fontWeight = FontWeight.Bold, color = pingColor(s.last)
                    )
                }
            }
        }

        Panel {
            Text("DNS speed", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink)
            Text("How fast your DNS resolves popular sites.", fontSize = 12.sp, color = Muted, modifier = Modifier.padding(bottom = 8.dp))
            dnsTest.forEach { (h, t) ->
                Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
                Row(Modifier.fillMaxWidth().padding(vertical = 9.dp)) {
                    Text(h, modifier = Modifier.weight(1f), color = Ink)
                    Text(
                        if (t == null) "failed" else "${ms(t)} ms",
                        fontWeight = FontWeight.Bold, color = if (t == null) Red else if (t > 200) Amber else Green
                    )
                }
            }
            Box(Modifier.padding(top = 10.dp)) {
                BigButton(if (dnsBusy) "Testing…" else "Run DNS test", enabled = !dnsBusy) { vm.runDnsTest() }
            }
        }
        androidx.compose.foundation.layout.Spacer(Modifier.height(6.dp))
        BigButton("Logout", outlined = true) { onLogout() }
        androidx.compose.foundation.layout.Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun InfoRow(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(k, color = Muted, fontSize = 13.sp, modifier = Modifier.weight(0.4f))
        Text(v, color = Ink, fontSize = 13.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(0.6f))
    }
}
