package com.smartwifi.analyzer

import android.annotation.SuppressLint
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
fun FastScreen(vm: AppViewModel, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val web = remember {
        WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = WebViewClient()
            loadUrl("https://fast.com")
        }
    }
    DisposableEffect(Unit) { onDispose { web.destroy() } }

    // Read the result from the page so it can also be shown on Home.
    LaunchedEffect(Unit) {
        while (true) {
            delay(1000)
            try {
                web.evaluateJavascript(READ_JS) { raw ->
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
            OutlinedButton(onClick = onBack, shape = RoundedCornerShape(12.dp)) { Text("←") }
            Text("Fast.com speed test", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ink, modifier = Modifier.weight(1f))
            Button(
                onClick = { web.reload() }, shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Blue)
            ) { Text("Restart", fontSize = 13.sp) }
        }
        AndroidView(factory = { web }, modifier = Modifier.weight(1f).fillMaxWidth())
    }
}
