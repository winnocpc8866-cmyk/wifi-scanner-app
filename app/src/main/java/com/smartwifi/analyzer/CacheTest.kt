package com.smartwifi.analyzer

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CacheState(
    val running: Boolean = false,
    val platform: String = "youtube",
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

/** Port of CashSpeedTest.py: downloads a real YouTube / Facebook CDN stream and reports speed, DST IP and BGP ISP. */
class CacheRunner(private val scope: CoroutineScope, private val ctx: Context) {
    val state = MutableStateFlow(CacheState())
    private var job: Job? = null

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
            val url = withContext(Dispatchers.IO) { if (p == "youtube") youtubeUrl() else facebookUrl() }
            if (url == null) {
                state.value = state.value.copy(
                    running = false, failed = true, status = "Failed to extract stream!", dst = "Error", isp = "Error"
                )
                return@launch
            }
            val host = try { URL(url).host } catch (e: Exception) { "" }
            val ip = withContext(Dispatchers.IO) {
                try { InetAddress.getByName(host).hostAddress ?: "Unknown IP" } catch (e: Exception) { "Unknown IP" }
            }
            state.value = state.value.copy(dst = ip, host = host)
            val info = if (ip == "Unknown IP") null else Net.ispInfo(ip)
            val ispTxt = if (info == null) "ISP Lookup Failed" else
                (if (info.asn != "-") "${info.asn} (${info.name})" else info.name)
            state.value = state.value.copy(isp = ispTxt, status = "Testing $pn Cache Speed...")

            val ua = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36"
            val t0 = System.nanoTime()
            var total = 0L
            var peak = 0.0
            var lastUi = 0L
            withContext(Dispatchers.IO) {
                val buf = ByteArray(256 * 1024)
                while (isActive && (System.nanoTime() - t0) / 1e9 < durSec) {
                    var c: HttpURLConnection? = null
                    try {
                        c = URL(url).openConnection() as HttpURLConnection
                        c.connectTimeout = 8000
                        c.readTimeout = 8000
                        c.setRequestProperty("User-Agent", ua)
                        c.setRequestProperty("Accept-Encoding", "identity")
                        if (p == "facebook") c.setRequestProperty("Referer", "https://www.facebook.com/")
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
                                val mbps = total * 8 / (1024.0 * 1024.0 * el.coerceAtLeast(0.001))
                                if (el > 1.5 && mbps > peak) peak = mbps
                                state.value = state.value.copy(
                                    speed = mbps, peak = peak, downloadedMb = total / (1024.0 * 1024.0), elapsed = el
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
            val mbps = total * 8 / (1024.0 * 1024.0 * el.coerceAtLeast(0.001))
            state.value = state.value.copy(
                running = false, done = total > 0, failed = total == 0L, speed = mbps, peak = maxOf(peak, mbps),
                downloadedMb = total / (1024.0 * 1024.0), elapsed = el,
                status = if (total > 0) "Speed Test Completed!" else "No data received",
                time = SimpleDateFormat("d MMM yyyy, h:mm:ss a", Locale.US).format(Date())
            )
        }
    }

    // ---- stream URL extraction (best effort; sites change often) ----
    private fun youtubeUrl(): String? {
        val clients = listOf(
            Triple("ANDROID", "19.09.37", "com.google.android.youtube/19.09.37 (Linux; U; Android 11) gzip"),
            Triple("IOS", "19.09.3", "com.google.ios.youtube/19.09.3 (iPhone14,3; U; CPU iOS 15_6 like Mac OS X)")
        )
        for ((name, ver, ua) in clients) {
            var c: HttpURLConnection? = null
            try {
                val client = JSONObject().put("clientName", name).put("clientVersion", ver).put("hl", "en").put("gl", "US")
                if (name == "ANDROID") client.put("androidSdkVersion", 30) else client.put("deviceModel", "iPhone14,3")
                val body = JSONObject()
                    .put("context", JSONObject().put("client", client))
                    .put("videoId", "LXb3EKWsInQ")
                    .put("contentCheckOk", true).put("racyCheckOk", true)
                c = URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false").openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.doOutput = true
                c.connectTimeout = 8000
                c.readTimeout = 10000
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("User-Agent", ua)
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                if (c.responseCode != 200) continue
                val j = JSONObject(c.inputStream.bufferedReader().readText())
                val sd = j.optJSONObject("streamingData") ?: continue
                var best: String? = null
                var bestBr = -1
                for (key in listOf("adaptiveFormats", "formats")) {
                    val arr: JSONArray = sd.optJSONArray(key) ?: continue
                    for (i in 0 until arr.length()) {
                        val f = arr.getJSONObject(i)
                        val u = f.optString("url")
                        if (u.isEmpty() || !f.optString("mimeType").startsWith("video/mp4")) continue
                        val br = f.optInt("bitrate")
                        if (br > bestBr) { bestBr = br; best = u }
                    }
                    if (best != null) break
                }
                if (best != null) return best
            } catch (e: Exception) {
            } finally { c?.disconnect() }
        }
        return null
    }

    private fun facebookUrl(): String? {
        var c: HttpURLConnection? = null
        return try {
            c = URL("https://www.facebook.com/watch/?v=10153231379946729").openConnection() as HttpURLConnection
            c.connectTimeout = 8000
            c.readTimeout = 10000
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120 Safari/537.36")
            c.setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            val html = c.inputStream.bufferedReader().readText()
            val keys = listOf("browser_native_hd_url", "browser_native_sd_url", "playable_url_quality_hd", "playable_url", "hd_src", "sd_src")
            for (k in keys) {
                val m = Regex("\"$k\"\\s*:\\s*\"(https:[^\"]+)\"").find(html) ?: continue
                return m.groupValues[1].replace("\\/", "/").replace("\\u0025", "%").replace("\\u0026", "&").replace("&amp;", "&")
            }
            null
        } catch (e: Exception) { null } finally { c?.disconnect() }
    }

    fun text(s: CacheState): String = buildString {
        appendLine("AR Analizer - ISP Cache Speed Test")
        appendLine("Time: ${s.time}")
        appendLine("Platform: ${s.platform}")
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
