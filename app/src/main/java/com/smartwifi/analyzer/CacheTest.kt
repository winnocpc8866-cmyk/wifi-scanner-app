package com.smartwifi.analyzer

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform

data class CacheState(
    val running: Boolean = false,
    val platform: String = "facebook",
    val speed: Double = 0.0,
    val peak: Double = 0.0,
    val downloadedMb: Double = 0.0,
    val elapsed: Double = 0.0,
    val duration: Int = 30,
    val dst: String = "Waiting...",
    val host: String = "",
    val isp: String = "Waiting...",
    val status: String = "Ready to test",
    val done: Boolean = false,
    val failed: Boolean = false,
    val time: String = ""
)

private const val MB = 1024.0 * 1024.0
private val GOOGLE_AS = setOf("AS15169", "AS36040", "AS43515", "AS19527")

/** Facebook CDN cache speed test (port of the GGC speed tester): downloads a Facebook CDN file and reports speed, DST IP and BGP ISP. */
class CacheRunner(private val scope: CoroutineScope, private val ctx: Context) {
    val state = MutableStateFlow(CacheState())
    private var job: Job? = null
    @Volatile var lastErr: String = ""
    @Volatile var usedFallback = false

    fun setPlatform(p: String) {
        if (state.value.running) return
        state.value = CacheState(platform = p, status = "Ready to test ${p.replaceFirstChar { it.uppercase() }} Cache")
    }

    fun stop() {
        job?.cancel()
        state.value = state.value.copy(running = false, status = "Stopped")
    }

    fun start(durSec: Int) {
        if (state.value.running) return
        val p = state.value.platform
        val pn = p.replaceFirstChar { it.uppercase() }
        job = scope.launch {
            state.value = CacheState(
                running = true, platform = p, duration = durSec,
                status = "Extracting $pn Stream Token...", dst = "Resolving IP...", isp = "Fetching BGP Info..."
            )
            usedFallback = false
            lastErr = ""

            // yt-dlp first, then built-in page scraping
            val cands = withContext(Dispatchers.IO) {
                val list = ArrayList<String>()
                try {
                    if (!Python.isStarted()) Python.start(AndroidPlatform(ctx))
                    val r = Python.getInstance().getModule("cache_extract").callAttr("get_stream_url", p).toString()
                    if (r.startsWith("http")) list.add(r) else if (r.startsWith("ERR:")) lastErr = "yt-dlp: " + r.removePrefix("ERR:").take(120)
                } catch (e: Throwable) { lastErr = "yt-dlp: ${e.javaClass.simpleName}: ${e.message?.take(100)}" }
                try { if (list.isEmpty()) facebookUrl()?.let { list.add(it) } } catch (e: Exception) { }
                list
            }.toMutableList()
            if (cands.isEmpty()) {
                fail("Failed to extract stream!" + if (lastErr.isNotEmpty()) " ($lastErr)" else "")
                return@launch
            }

            // prefer a cache node whose AS is NOT Google's own (i.e. a GGC inside the ISP)
            var su = cands[0]; var host = ""; var ip = "Unknown IP"; var info: IspInfo? = null
            var tried = 0
            for (u in cands) {
                val h = try { URL(u).host } catch (e: Exception) { "" }
                val i = withContext(Dispatchers.IO) {
                    try { InetAddress.getByName(h).hostAddress ?: "Unknown IP" } catch (e: Exception) { "Unknown IP" }
                }
                val inf = if (i == "Unknown IP") null else Net.ispInfo(i)
                tried++
                if (tried == 1 || (inf != null && inf.asn !in GOOGLE_AS && (info == null || info!!.asn in GOOGLE_AS))) {
                    su = u; host = h; ip = i; info = inf
                }
                state.value = state.value.copy(dst = ip, host = host)
                if (inf != null && inf.asn !in GOOGLE_AS) break
            }
            val ispTxt = if (info == null) "ISP Lookup Failed" else
                (if (info!!.asn != "-") "${info!!.asn} (${info!!.name})" else info!!.name)
            state.value = state.value.copy(
                dst = ip, host = host, isp = ispTxt,
                status = "Testing $pn Cache Speed..." + (if (usedFallback) " (fallback — NOT GGC)" else "")
            )

            val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64)"
            val t0 = System.nanoTime()
            var total = 0L
            var peak = 0.0
            var lastUi = 0L
            withContext(Dispatchers.IO) {
                val buf = ByteArray(256 * 1024)
                while (isActive && (System.nanoTime() - t0) / 1e9 < durSec) {
                    var c: HttpURLConnection? = null
                    try {
                        c = URL(su).openConnection() as HttpURLConnection
                        c.connectTimeout = 8000
                        c.readTimeout = 8000
                        c.setRequestProperty("User-Agent", ua)
                        c.setRequestProperty("Accept-Encoding", "identity")
                        c.setRequestProperty("Referer", "https://www.facebook.com/")
                        val code = c.responseCode
                        if (code != 200 && code != 206) { Thread.sleep(500); continue }
                        val ins = c.inputStream
                        while (isActive) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            total += n
                            val el = (System.nanoTime() - t0) / 1e9
                            val now = System.nanoTime()
                            if (now - lastUi > 200_000_000L) {
                                lastUi = now
                                val mbps = total * 8 / (MB * el.coerceAtLeast(0.001))
                                if (el > 1.5 && mbps > peak) peak = mbps
                                state.value = state.value.copy(
                                    speed = mbps, peak = peak, downloadedMb = total / MB, elapsed = el
                                )
                            }
                            if (el >= durSec) break
                        }
                    } catch (e: Exception) {
                        if (!isActive) break
                        Thread.sleep(300)
                    } finally { c?.disconnect() }
                }
            }
            val el = (System.nanoTime() - t0) / 1e9
            val mbps = total * 8 / (MB * el.coerceAtLeast(0.001))
            state.value = state.value.copy(
                running = false, done = total > 0, failed = total == 0L, speed = mbps, peak = maxOf(peak, mbps),
                downloadedMb = total / MB, elapsed = el,
                status = if (total > 0) "Speed Test Completed!" + (if (usedFallback) " (fallback — NOT GGC)" else "") else "No data received",
                time = SimpleDateFormat("d MMM yyyy, h:mm:ss a", Locale.US).format(Date())
            )
        }
    }

    private fun fail(msg: String) {
        state.value = state.value.copy(running = false, failed = true, status = msg, dst = "Error", isp = "Error")
    }

    // ---- Facebook helpers ----
    private fun get(url: String, ua: String): String? {
        var c: HttpURLConnection? = null
        return try {
            c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 10000
            c.instanceFollowRedirects = true
            c.setRequestProperty("User-Agent", ua)
            c.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            c.setRequestProperty("Accept", "text/html,application/xhtml+xml")
            if (c.responseCode != 200) { lastErr = "FB HTTP ${c.responseCode}"; null }
            else c.inputStream.bufferedReader().readText()
        } catch (e: Exception) { lastErr = "FB ${e.javaClass.simpleName}"; null } finally { c?.disconnect() }
    }

    private fun unesc(x: String) = x.replace("\\/", "/").replace("\\u0025", "%").replace("\\u0026", "&").replace("&amp;", "&")

    private fun facebookUrl(): String? {
        val desk = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36"
        val pages = listOf(
            "https://www.facebook.com/watch/?v=10153231379946729",
            "https://m.facebook.com/watch/?v=10153231379946729",
            "https://mbasic.facebook.com/watch/?v=10153231379946729"
        )
        val keys = listOf("browser_native_hd_url", "browser_native_sd_url", "playable_url_quality_hd", "playable_url", "hd_src_no_ratelimit", "hd_src", "sd_src_no_ratelimit", "sd_src")
        for (pg in pages) {
            val html = get(pg, desk) ?: continue
            for (k in keys) {
                val m = Regex("\"$k\"\\s*:\\s*\"(https:[^\"]+)\"").find(html) ?: continue
                return unesc(m.groupValues[1])
            }
            Regex("https:[^\"'\\s<>]+\\.mp4[^\"'\\s<>]*").find(html.replace("\\/", "/"))?.let { return unesc(it.value) }
        }
        // fallback: a static asset served from Facebook's CDN (fbcdn), downloaded repeatedly
        val home = get("https://m.facebook.com/", desk) ?: get("https://www.facebook.com/", desk)
        home?.let { h ->
            Regex("https:(?:\\\\?/){2}static\\.xx\\.fbcdn\\.net[^\"'\\s<>]+?\\.js").find(h)?.let {
                usedFallback = true
                return unesc(it.value)
            }
        }
        return null
    }

    fun text(s: CacheState): String = buildString {
        appendLine("AR Analizer - Facebook Cache Speed Test")
        appendLine("Time: ${s.time}")
        appendLine("Speed: ${f1(s.speed)} Mbps (peak ${f1(s.peak)})")
        appendLine("Downloaded: ${f1(s.downloadedMb)} MB in ${f1(s.elapsed)} s")
        appendLine("Destination IP: ${s.dst}  (${s.host})")
        appendLine("BGP ISP / AS: ${s.isp}")
    }

    fun save(s: CacheState): String? = try {
        val dir = File(ctx.getExternalFilesDir(null), "wifi_reports").also { it.mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val j = JSONObject().put("platform", s.platform).put("time", s.time).put("speed_mbps", s.speed)
            .put("peak_mbps", s.peak).put("downloaded_mb", s.downloadedMb).put("elapsed_sec", s.elapsed)
            .put("dst_ip", s.dst).put("host", s.host).put("isp", s.isp)
        File(dir, "cache_$stamp.json").writeText(j.toString(2))
        File(dir, "cache_$stamp.txt").writeText(text(s))
        dir.absolutePath
    } catch (e: Exception) { null }
}
