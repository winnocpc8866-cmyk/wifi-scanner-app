package com.smartwifi.analyzer

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun CacheScreen(vm: AppViewModel, onBack: () -> Unit) {
    val st by vm.cacheRunner.state.collectAsState()
    val ctx = LocalContext.current
    var dur by remember { mutableIntStateOf(30) }
    var saved by remember { mutableStateOf<String?>(null) }
    var loginOpen by remember { mutableStateOf(false) }
    if (loginOpen) {
        YtLoginScreen { loginOpen = false }
        return
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("←", fontSize = 26.sp, color = Ink, modifier = Modifier.clickable { onBack() }.padding(end = 12.dp))
            Heading("ISP cache speed test", "YouTube & Facebook CDN analyzer")
        }

        Panel {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("YouTube", st.platform == "youtube") { vm.cacheRunner.setPlatform("youtube") }
                Pill("Facebook", st.platform == "facebook") { vm.cacheRunner.setPlatform("facebook") }
            }
            Spacer(Modifier.height(10.dp))
            Text("Duration", fontSize = 12.sp, color = Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                listOf(10, 20, 30, 60).forEach { Pill("${it}s", dur == it) { if (!st.running) dur = it } }
            }
        }

        Panel {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(String.format(java.util.Locale.US, "%.2f", st.speed), fontSize = 52.sp, fontWeight = FontWeight.ExtraBold, color = Green)
                Text("  Mbps", color = Muted, modifier = Modifier.padding(bottom = 10.dp))
            }
            if (st.running) {
                LinearProgressIndicator(
                    progress = { (st.elapsed / st.duration).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(8.dp).padding(vertical = 0.dp),
                    color = Blue, trackColor = Chip
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                Cell("Downloaded", "${f1(st.downloadedMb)} MB", Modifier.weight(1f))
                Cell("Elapsed", "${f1(st.elapsed)} s", Modifier.weight(1f))
                Cell("Peak", "${f1(st.peak)} Mbps", Modifier.weight(1f))
            }
        }

        Panel {
            Text("DESTINATION IP (DST)", fontSize = 10.sp, color = Muted)
            Text(st.dst, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Amber)
            if (st.host.isNotEmpty()) Text(st.host, fontSize = 11.sp, color = Muted, maxLines = 1)
            Spacer(Modifier.height(10.dp))
            Text("BGP ISP OWNER / AS NAME", fontSize = 10.sp, color = Muted)
            Text(st.isp, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Blue)
        }

        Text(
            st.status, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            color = if (st.failed) Red else Amber, modifier = Modifier.fillMaxWidth()
        )
        if (st.failed) {
            Text(
                "Stream লিংক বের করা যায়নি (YouTube/Facebook প্রায়ই নিয়ম বদলায়)। অন্য প্ল্যাটফর্ম বা পরে আবার চেষ্টা করুন।",
                fontSize = 11.sp, color = Muted
            )
        }

        if (!st.running && st.platform == "youtube") {
            BigButton(if (YtCookies.exists(ctx)) "YouTube login ✓ (বদলান)" else "YouTube login (cookie দিন)", outlined = true) { loginOpen = true }
        }
        if (st.running) BigButton("Stop") { vm.cacheRunner.stop() }
        else BigButton("Start speed test") { saved = null; vm.cacheRunner.start(dur) }

        if (st.done) {
            BigButton("Share result", outlined = true) {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, "ISP Cache Speed Test")
                    putExtra(Intent.EXTRA_TEXT, vm.cacheRunner.text(st))
                }
                ctx.startActivity(Intent.createChooser(send, "Share via"))
            }
            BigButton("Save JSON / TXT", outlined = true) { saved = vm.cacheRunner.save(st) ?: "Save failed" }
            saved?.let { Text("Saved: $it", fontSize = 11.sp, color = Muted) }
        }
        Spacer(Modifier.height(6.dp))
    }
}

@Composable
private fun Cell(l: String, v: String, m: Modifier) {
    Column(m) {
        Text(l, fontSize = 11.sp, color = Muted)
        Text(v, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Ink, maxLines = 1)
    }
}
