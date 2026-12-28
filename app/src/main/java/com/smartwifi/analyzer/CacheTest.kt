package com.smartwifi.analyzer

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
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
    val mapping: String = "",
    val pingMin: Double = 0.0,
    val pingAvg: Double = 0.0,
    val errors: Int = 0,
    val status: String = "Ready to test",
    val done: Boolean = false,
    val failed: Boolean = false,
    val time: String = ""
)

// YouTube test: same as CashSpeedTest.py (GGC mapping, ping, 4 threads, 4 MB Range chunks, 403 -> re-extract)
private const val YT_LINK = "https://www.youtube.com/watch?v=aqz-KE-bpKQ" // Big Buck Bunny
private const val YT_THREADS = 4
private const val YT_CHUNK = 4L * 1024 * 1024
private const val MB = 1024.0 * 1024.0
private val GOOGLE_AS = setOf("AS15169", "AS36040", "AS43515", "AS19527")

/** Port of CashSpeedTest.py: downloads a real YouTube / Facebook CDN stream and reports speed, DST IP and BGP ISP. */
class CacheRunner(private val scope: CoroutineScope, private val ctx: Context) {
    val state = MutableStateFlow(CacheState())
    private var job: Job? = null
    @Volatile var lastErr: String = ""
    @Volatile var usedFallback = false
    @Volatile var cacheNote = ""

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
            cacheNote = ""

            if (p == "youtube") {
                runYouTube(durSec)
                return@launch
            }

            // ---- Facebook: yt-dlp first, then built-in page scraping ----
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

    // ---- YouTube: CashSpeedTest.py logic ----
    private suspend fun CoroutineScope.runYouTube(durSec: Int) {
        // 1) best googlevideo URL + its headers (get_video)
        val first = withContext(Dispatchers.IO) { resolveYoutube(YT_LINK) }
        if (first == null) {
            fail("Failed to extract stream! ($lastErr)")
            return
        }
        val srcUrl = AtomicReference(first.first)
        val srcHeaders = AtomicReference(first.second)
        val host = try { URL(first.first).host } catch (e: Exception) { "" }

        // 2) GGC mapping (show_mapping), server IP, ping (node_info), ISP
        val mapping = withContext(Dispatchers.IO) { fetchMapping() }
        val ip = withContext(Dispatchers.IO) {
            try { InetAddress.getByName(host).hostAddress ?: "Unknown IP" } catch (e: Exception) { "Unknown IP" }
        }
        val ping = if (ip == "Unknown IP") null else withContext(Dispatchers.IO) { pingIp(ip) }
        val info = if (ip == "Unknown IP") null else Net.ispInfo(ip)
        val ispTxt = if (info == null) "ISP Lookup Failed" else
            (if (info.asn != "-") "${info.asn} (${info.name})" else info.name)
        val note = when {
            info == null -> ""
            info.asn in GOOGLE_AS -> " | ⚠ Google AS — ISP GGC node পাওয়া যায়নি"
            else -> " | ✓ ISP/GGC cache node"
        }
        cacheNote = note
        state.value = state.value.copy(
            dst = ip, host = host, isp = ispTxt, mapping = mapping,
            pingMin = ping?.first ?: 0.0, pingAvg = ping?.second ?: 0.0,
            status = "Testing YouTube Cache Speed...$note"
        )

        // 3) speed test: THREADS connections, each reads 4 MB Range chunks interleaved with the others
        val total = AtomicLong(0)
        val errors = AtomicInteger(0)
        val stop = AtomicBoolean(false)
        val refreshLock = Any()

        // 403 -> get a fresh URL (one thread at a time)
        fun refresh(old: String) {
            synchronized(refreshLock) {
                if (srcUrl.get() != old || stop.get()) return
                val r = resolveYoutube(YT_LINK)
                if (r != null) { srcUrl.set(r.first); srcHeaders.set(r.second) }
                else Thread.sleep(2000)
            }
        }

        fun worker(index: Int) {
            var pos = index * YT_CHUNK
            val buf = ByteArray(64 * 1024)
            while (!stop.get()) {
                val cur = srcUrl.get()
                try {
                    val c = URL(cur).openConnection() as HttpURLConnection
                    try {
                        c.connectTimeout = 10000
                        c.readTimeout = 10000
                        c.setRequestProperty("Range", "bytes=$pos-${pos + YT_CHUNK - 1}")
                        for ((k, v) in srcHeaders.get()) if (!k.equals("Range", ignoreCase = true)) c.setRequestProperty(k, v)
                        when (val code = c.responseCode) {
                            200, 206 -> {
                                c.inputStream.use { ins ->
                                    while (!stop.get()) {
                                        val n = ins.read(buf)
                                        if (n < 0) break
                                        total.addAndGet(n.toLong())
                                    }
                                }
                                pos += YT_THREADS * YT_CHUNK
                            }
                            416 -> pos = index * YT_CHUNK          // end of file: start again
                            403 -> {
                                errors.incrementAndGet(); lastErr = "HTTP 403"
                                if (pos >= YT_THREADS * YT_CHUNK) pos = index * YT_CHUNK
                                else { refresh(cur); Thread.sleep(500) }
                            }
                            else -> { errors.incrementAndGet(); lastErr = "HTTP $code"; Thread.sleep(1000) }
                        }
                    } finally { c.disconnect() }
                } catch (e: Exception) {
                    errors.incrementAndGet(); lastErr = e.javaClass.simpleName
                    Thread.sleep(1000)
                }
            }
        }

        val threads = List(YT_THREADS) { i -> thread(start = true, isDaemon = true, name = "yt-speed-$i") { worker(i) } }

        val t0 = System.nanoTime()
        fun secs() = (System.nanoTime() - t0) / 1e9
        var lastT = t0
        var lastTotal = 0L
        var peak = 0.0
        try {
            // sample once per second, like the Python script
            while (isActive && secs() < durSec) {
                delay(1000)
                val now = System.nanoTime()
                val cur = total.get()
                val mbps = (cur - lastTotal) * 8 / ((now - lastT) / 1e9) / 1e6
                if (mbps > peak) peak = mbps
                lastT = now
                lastTotal = cur
                state.value = state.value.copy(
                    speed = mbps, peak = peak, downloadedMb = cur / MB, elapsed = secs(), errors = errors.get()
                )
            }
        } finally {
            stop.set(true)
        }
        withContext(Dispatchers.IO) { threads.forEach { it.join(2000) } }

        // 4) final result: average = total bytes * 8 / elapsed (decimal Mbps, as in the Python script)
        val el = secs()
        val bytes = total.get()
        val avg = bytes * 8 / el.coerceAtLeast(0.001) / 1e6
        val ok = bytes > 0
        val errTxt = if (errors.get() > 0) " (errors: ${errors.get()}, last: $lastErr)" else ""
        state.value = state.value.copy(
            running = false, done = ok, failed = !ok, speed = avg, peak = maxOf(peak, avg),
            downloadedMb = bytes / MB, elapsed = el, errors = errors.get(),
            status = if (ok) "Speed Test Completed!$note$errTxt" else "No data received$errTxt",
            time = SimpleDateFormat("d MMM yyyy, h:mm:ss a", Locale.US).format(Date())
        )
    }

    /** get_video() from CashSpeedTest.py, run through the embedded yt-dlp. */
    private fun resolveYoutube(link: String): Pair<String, Map<String, String>>? = try {
        if (!Python.isStarted()) Python.start(AndroidPlatform(ctx))
        val cookie = if (YtCookies.exists(ctx)) YtCookies.file(ctx).absolutePath else ""
        val r = Python.getInstance().getModule("cache_extract").callAttr("get_video", link, cookie).toString()
        if (r.startsWith("ERR:")) {
            lastErr = "yt-dlp: " + r.removePrefix("ERR:").take(160)
            null
        } else {
            val j = JSONObject(r)
            val hdrs = j.optJSONObject("headers")
            val map = HashMap<String, String>()
            hdrs?.keys()?.forEach { k -> map[k] = hdrs.optString(k) }
            Pair(j.getString("url"), map)
        }
    } catch (e: Throwable) {
        lastErr = "yt-dlp: ${e.javaClass.simpleName}: ${e.message?.take(120)}"
        null
    }

    /** show_mapping() from CashSpeedTest.py. */
    private fun fetchMapping(): String = try {
        val c = URL("https://redirector.googlevideo.com/report_mapping?di=no").openConnection() as HttpURLConnection
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.inputStream.bufferedReader().readText().trim().take(400)
    } catch (e: Exception) {
        "Mapping পাওয়া যায়নি: ${e.javaClass.simpleName}"
    }

    /** 5 TCP connects to ip:443, like node_info() in the Python script. Returns (min, avg) in ms. */
    private fun pingIp(ip: String): Pair<Double, Double>? {
        val times = ArrayList<Double>()
        repeat(5) {
            val t0 = System.nanoTime()
            try {
                Socket().use { s ->
                    s.connect(InetSocketAddress(ip, 443), 3000)
                    times.add((System.nanoTime() - t0) / 1e6)
                }
            } catch (e: Exception) { }
        }
        if (times.isEmpty()) return null
        return Pair(times.minOrNull() ?: 0.0, times.average())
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
        appendLine("AR Analizer - ISP Cache Speed Test")
        appendLine("Time: ${s.time}")
        appendLine("Platform: ${s.platform}")
        appendLine("Speed: ${f1(s.speed)} Mbps (peak ${f1(s.peak)})")
        appendLine("Downloaded: ${f1(s.downloadedMb)} MB in ${f1(s.elapsed)} s")
        appendLine("Destination IP: ${s.dst}  (${s.host})")
        appendLine("BGP ISP / AS: ${s.isp}")
        if (s.pingAvg > 0) appendLine("Ping (TCP 443): min ${f1(s.pingMin)} ms, avg ${f1(s.pingAvg)} ms")
        if (s.mapping.isNotEmpty()) appendLine("GGC mapping: ${s.mapping}")
        if (s.errors > 0) appendLine("Errors: ${s.errors}")
    }

    fun save(s: CacheState): String? = try {
        val dir = File(ctx.getExternalFilesDir(null), "wifi_reports").also { it.mkdirs() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val j = JSONObject().put("platform", s.platform).put("time", s.time).put("speed_mbps", s.speed)
            .put("peak_mbps", s.peak).put("downloaded_mb", s.downloadedMb).put("elapsed_sec", s.elapsed)
            .put("dst_ip", s.dst).put("host", s.host).put("isp", s.isp)
            .put("ping_min_ms", s.pingMin).put("ping_avg_ms", s.pingAvg)
            .put("mapping", s.mapping).put("errors", s.errors)
        File(dir, "cache_$stamp.json").writeText(j.toString(2))
        File(dir, "cache_$stamp.txt").writeText(text(s))
        dir.absolutePath
    } catch (e: Exception) { null }
}
