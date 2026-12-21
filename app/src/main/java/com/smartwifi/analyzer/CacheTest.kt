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
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform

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
            usedFallback = false
            lastErr = ""
            val googleAs = setOf("AS15169", "AS36040", "AS43515", "AS19527")
            val cands = withContext(Dispatchers.IO) {
                val list = ArrayList<String>()
                // 1) exactly like CashSpeedTest.py: yt-dlp (embedded Python)
                try {
                    if (!Python.isStarted()) Python.start(AndroidPlatform(ctx))
                    val r = Python.getInstance().getModule("cache_extract").callAttr("get_stream_url", p).toString()
                    if (r.startsWith("http")) list.add(r) else if (r.startsWith("ERR:")) lastErr = "yt-dlp: " + r.removePrefix("ERR:").take(120)
                } catch (e: Throwable) { lastErr = "yt-dlp: ${e.javaClass.simpleName}: ${e.message?.take(100)}" }
                // 2) built-in fallbacks
                try { if (p == "youtube") list.addAll(youtubeUrls()) else if (list.isEmpty()) facebookUrl()?.let { list.add(it) } } catch (e: Exception) { }
                list
            }.toMutableList()
            var pickedNote = ""
            if (cands.isEmpty() && p == "youtube") {
                cands.add("https://dl.google.com/android/repository/platform-tools-latest-linux.zip")
                usedFallback = true
            }
            if (cands.isEmpty()) {
                state.value = state.value.copy(
                    running = false, failed = true,
                    status = "Failed to extract stream!" + if (lastErr.isNotEmpty()) " ($lastErr)" else "", dst = "Error", isp = "Error"
                )
                return@launch
            }
            // resolve every candidate and prefer a cache node whose AS is NOT Google's own (i.e. a GGC inside the ISP)
            var su = cands[0]; var host = ""; var ip = "Unknown IP"; var info: IspInfo? = null
            var tried = 0
            for (u in cands) {
                val h = try { URL(u).host } catch (e: Exception) { "" }
                val i = withContext(Dispatchers.IO) {
                    try { InetAddress.getByName(h).hostAddress ?: "Unknown IP" } catch (e: Exception) { "Unknown IP" }
                }
                val inf = if (i == "Unknown IP") null else Net.ispInfo(i)
                tried++
                if (tried == 1 || (inf != null && inf.asn !in googleAs && (info == null || info!!.asn in googleAs))) {
                    su = u; host = h; ip = i; info = inf
                }
                state.value = state.value.copy(dst = ip, host = host)
                if (inf != null && inf.asn !in googleAs) break
            }
            val ispTxt = if (info == null) "ISP Lookup Failed" else
                (if (info!!.asn != "-") "${info!!.asn} (${info!!.name})" else info!!.name)
            if (p == "youtube" && info != null) {
                pickedNote = if (info!!.asn in googleAs) " | ⚠ Google AS — ISP GGC node পাওয়া যায়নি" else " | ✓ ISP/GGC cache node"
            }
            state.value = state.value.copy(
                dst = ip, host = host, isp = ispTxt,
                status = "Testing $pn Cache Speed..." + (if (usedFallback) " (fallback — NOT GGC)" else "") + pickedNote
            )
            cacheNote = pickedNote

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
                status = if (total > 0) "Speed Test Completed!" + (if (usedFallback) " (fallback — NOT GGC)" else "") + cacheNote else "No data received",
                time = SimpleDateFormat("d MMM yyyy, h:mm:ss a", Locale.US).format(Date())
            )
        }
    }

    // ---- stream URL extraction (best effort; sites change often) ----
    private class Cl(val name: String, val ver: String, val ua: String, val id: Int, val extra: JSONObject)

    private fun youtubeUrls(): List<String> {
        val cands = ArrayList<String>()
        var gotFor = ""
        val clients = listOf(
            Cl("ANDROID_VR", "1.60.19", "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip", 28,
                JSONObject().put("deviceMake", "Oculus").put("deviceModel", "Quest 3").put("osName", "Android").put("osVersion", "12L").put("androidSdkVersion", 32)),
            Cl("ANDROID", "19.44.38", "com.google.android.youtube/19.44.38 (Linux; U; Android 11) gzip", 3,
                JSONObject().put("androidSdkVersion", 30).put("osName", "Android").put("osVersion", "11")),
            Cl("IOS", "19.45.4", "com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 18_1_0 like Mac OS X;)", 5,
                JSONObject().put("deviceModel", "iPhone16,2").put("osName", "iPhone").put("osVersion", "18.1.0.22B83")),
            Cl("TVHTML5_SIMPLY_EMBEDDED_PLAYER", "2.0", "Mozilla/5.0 (PlayStation; PlayStation 4/12.00) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/15.4 Safari/605.1.15", 85, JSONObject())
        )
        val videos = listOf("LXb3EKWsInQ", "jNQXAC9IVRw", "aqz-KE-bpKQ")
        for (cl in clients) for (vid in videos) {
            if (gotFor == cl.name) continue
            var c: HttpURLConnection? = null
            try {
                val client = JSONObject().put("clientName", cl.name).put("clientVersion", cl.ver).put("hl", "en").put("gl", "US")
                cl.extra.keys().forEach { client.put(it, cl.extra.get(it)) }
                val ctx = JSONObject().put("client", client)
                if (cl.name.startsWith("TVHTML5")) ctx.put("thirdParty", JSONObject().put("embedUrl", "https://www.youtube.com/watch?v=$vid"))
                val body = JSONObject().put("context", ctx).put("videoId", vid)
                    .put("contentCheckOk", true).put("racyCheckOk", true)
                c = URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false").openConnection() as HttpURLConnection
                c.requestMethod = "POST"
                c.doOutput = true
                c.connectTimeout = 8000
                c.readTimeout = 10000
                c.setRequestProperty("Content-Type", "application/json")
                c.setRequestProperty("User-Agent", cl.ua)
                c.setRequestProperty("X-YouTube-Client-Name", cl.id.toString())
                c.setRequestProperty("X-YouTube-Client-Version", cl.ver)
                c.setRequestProperty("Origin", "https://www.youtube.com")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
                if (c.responseCode != 200) { lastErr = "YT ${cl.name} HTTP ${c.responseCode}"; continue }
                val j = JSONObject(c.inputStream.bufferedReader().readText())
                val sd = j.optJSONObject("streamingData")
                if (sd == null) {
                    lastErr = "YT ${cl.name}: " + j.optJSONObject("playabilityStatus")?.optString("status").orEmpty()
                    continue
                }
                var best: String? = null
                var bestBr = -1
                for (key in listOf("formats", "adaptiveFormats")) {
                    val arr: JSONArray = sd.optJSONArray(key) ?: continue
                    for (i in 0 until arr.length()) {
                        val f = arr.getJSONObject(i)
                        val u = f.optString("url")
                        if (u.isEmpty() || !f.optString("mimeType").startsWith("video/")) continue
                        val br = f.optInt("bitrate")
                        if (br > bestBr) { bestBr = br; best = u }
                    }
                    if (best != null) break
                }
                if (best != null) { cands.add(best); gotFor = cl.name } else lastErr = "YT ${cl.name}: no direct url"
            } catch (e: Exception) {
                lastErr = "YT ${cl.name}: ${e.javaClass.simpleName}"
            } finally { c?.disconnect() }
        }
        return cands
    }

    @Volatile var lastErr: String = ""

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

    @Volatile var usedFallback = false
    @Volatile var cacheNote = ""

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
