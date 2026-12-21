package com.smartwifi.analyzer

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import org.json.JSONObject
import org.json.JSONTokener

data class FastResult(val down: String, val unit: String, val up: String?, val latency: String?, val done: Boolean)

private const val READ_JS = """
(function(){
  function t(id){var e=document.getElementById(id);return e?e.textContent.trim():'';}
  var s=document.getElementById('speed-value');
  var done=!!(s && s.classList.contains('succeeded'));
  if(done){var l=document.getElementById('show-more-details-link'); if(l && !window.__arMore){window.__arMore=1; l.click();}}
  return JSON.stringify({v:t('speed-value'),u:t('speed-units'),up:t('upload-value'),lat:t('latency-value'),done:done});
})()
"""

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun FastScreen(vm: AppViewModel, title: String, url: String, onBack: () -> Unit) {
    val isFast = url.contains("fast.com")
    val ctx = LocalContext.current
    val fast by vm.fast.collectAsState()
    var web by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    DisposableEffect(Unit) { onDispose { web?.destroy() } }

    // Read the result from the page so it can also be shown on Home.
    LaunchedEffect(web) {
        while (true) {
            delay(1000)
            val w = web ?: continue
            if (!isFast) continue
            try {
                w.evaluateJavascript(READ_JS) { raw ->
                    try {
                        val inner = JSONTokener(raw).nextValue() as? String
                        if (inner != null) {
                            val j = JSONObject(inner)
                            val v = j.optString("v")
                            if (v.isNotEmpty()) {
                                vm.fast.value = FastResult(
                                    v, j.optString("u"),
                                    j.optString("up").ifEmpty { null },
                                    j.optString("lat").ifEmpty { null },
                                    j.optBoolean("done")
                                )
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(onClick = onBack, shape = RoundedCornerShape(12.dp)) { Text("←", color = Ink) }
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ink, modifier = Modifier.weight(1f))
            Button(
                onClick = { err = null; loading = true; web?.loadUrl(url) }, shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Blue)
            ) { Text("Restart", fontSize = 13.sp, color = Color.White) }
        }
        if (isFast) fast?.let { f ->
            Text(
                "${f.down} ${f.unit}" + (f.up?.let { "   ↑ $it" } ?: "") + (f.latency?.let { "   $it ms" } ?: ""),
                fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Blue,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
            )
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Blue, trackColor = Chip)
        err?.let {
            Text(
                "$title লোড হয়নি: $it", color = Red, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(18.dp)).background(Color.White)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { c ->
                    WebView(c).apply {
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                        setBackgroundColor(android.graphics.Color.WHITE)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.loadWithOverviewMode = true
                        settings.useWideViewPort = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        settings.userAgentString =
                            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
                        webChromeClient = WebChromeClient()
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) { loading = false }
                            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                                if (request?.isForMainFrame == true) { loading = false; err = error?.description?.toString() }
                            }
                        }
                        loadUrl(url)
                        web = this
                    }
                }
            )
        }
    }
}
