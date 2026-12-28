package com.smartwifi.analyzer

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.io.File

private const val YT_LOGIN_URL =
    "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fwww.youtube.com%2F"

/** Stores the YouTube login cookies as a Netscape cookies.txt (the format yt-dlp reads). */
object YtCookies {
    fun file(ctx: Context) = File(ctx.filesDir, "yt_cookies.txt")

    fun exists(ctx: Context): Boolean = file(ctx).let { it.exists() && it.length() > 0 }

    fun clear(ctx: Context) {
        file(ctx).delete()
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
    }

    /** Copies the WebView cookies to the cookies.txt file. Returns how many cookies were saved. */
    fun save(ctx: Context): Int {
        val cm = CookieManager.getInstance()
        cm.flush()
        val expiry = System.currentTimeMillis() / 1000 + 180L * 24 * 3600
        val seen = HashSet<String>()
        val lines = ArrayList<String>()
        val sources = listOf(
            "https://www.youtube.com" to ".youtube.com",
            "https://www.google.com" to ".google.com",
            "https://accounts.google.com" to ".google.com"
        )
        for ((url, domain) in sources) {
            val raw = cm.getCookie(url) ?: continue
            for (pair in raw.split(";")) {
                val kv = pair.trim().split("=", limit = 2)
                if (kv.size != 2 || kv[0].isEmpty()) continue
                if (!seen.add("$domain|${kv[0]}")) continue
                lines.add(listOf(domain, "TRUE", "/", "TRUE", expiry.toString(), kv[0], kv[1]).joinToString("\t"))
            }
        }
        if (lines.isEmpty()) return 0
        file(ctx).writeText("# Netscape HTTP Cookie File\n" + lines.joinToString("\n") + "\n")
        return lines.size
    }
}

/** In-app Google/YouTube sign-in. The login cookies stay on this phone. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YtLoginScreen(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var msg by remember {
        mutableStateOf(
            if (YtCookies.exists(ctx)) "আগে থেকেই login সেভ করা আছে। নতুন করে login করতে পারেন।"
            else "Google/YouTube-এ login করুন, তারপর 'Save login' চাপুন।"
        )
    }
    var web by remember { mutableStateOf<WebView?>(null) }

    Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("←", fontSize = 26.sp, color = Ink, modifier = Modifier.clickable { onClose() }.padding(end = 12.dp))
            Heading("YouTube login", "Cookie শুধু এই ফোনে থাকে")
        }
        Text(msg, fontSize = 12.sp, color = Muted)
        BigButton("Save login") {
            val n = YtCookies.save(ctx)
            msg = if (n > 0) "সেভ হয়েছে ($n টি cookie)। এখন back করে speed test চালান।"
            else "Cookie পাওয়া যায়নি। আগে YouTube-এ login সম্পন্ন করুন।"
        }
        BigButton("Clear login", outlined = true) {
            YtCookies.clear(ctx)
            msg = "Login মুছে ফেলা হয়েছে।"
            web?.loadUrl(YT_LOGIN_URL)
        }
        AndroidView(
            factory = { c ->
                WebView(c).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    // embedded WebViews are often refused by Google; a normal mobile UA helps a little
                    settings.userAgentString = settings.userAgentString.replace("; wv", "")
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = WebViewClient()
                    loadUrl(YT_LOGIN_URL)
                    web = this
                }
            },
            modifier = Modifier.fillMaxWidth().weight(1f)
        )
    }
}
