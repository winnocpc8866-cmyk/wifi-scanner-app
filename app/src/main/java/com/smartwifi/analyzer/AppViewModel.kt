package com.smartwifi.analyzer

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AppViewModel(private val app: Application) : AndroidViewModel(app) {

    // ---- wifi scan
    val cacheRunner = CacheRunner(viewModelScope, app)
    val scanning = MutableStateFlow(false)
    val networks = MutableStateFlow<List<WifiNet>>(emptyList())
    val conn = MutableStateFlow<ConnInfo?>(null)
    val scanMsg = MutableStateFlow<String?>(null)

    // ---- live ping
    val stats = MutableStateFlow<List<PingStat>>(emptyList())
    val pinging = MutableStateFlow(false)
    val custom = MutableStateFlow(loadCustom())

    // ---- report
    val report = MutableStateFlow("")
    val reportBusy = MutableStateFlow(false)

    // ---- status
    val isp = MutableStateFlow<IspInfo?>(null)
    val dnsMs = MutableStateFlow<Double?>(null)
    val phone = MutableStateFlow<Triple<Int, Int, Int>?>(null) // ram %, storage %, battery %
    val ramFreeMb = MutableStateFlow(0L)
    val rssiHist = MutableStateFlow<List<Int>>(emptyList())
    val speed = MutableStateFlow(SpeedState())
    val fast = MutableStateFlow<FastResult?>(null)

    // ---- tracker
    val probes = MutableStateFlow<List<ProbeRow>>(emptyList())
    val probing = MutableStateFlow(false)
    val hops = MutableStateFlow<List<Hop>>(emptyList())
    val tracing = MutableStateFlow(false)

    // ---- LAN devices / DNS test
    val devices = MutableStateFlow<List<Device>>(emptyList())
    val sweeping = MutableStateFlow(false)
    val dnsTest = MutableStateFlow<List<Pair<String, Double?>>>(emptyList())
    val dnsTesting = MutableStateFlow(false)

    private var statusJob: Job? = null
    private var pingJob: Job? = null
    private var scanJob: Job? = null
    private var traceJob: Job? = null
    private val ownerCache = HashMap<String, String>()

    private val builtIn = listOf(
        "Cloudflare" to "1.1.1.1",
        "Google DNS" to "8.8.8.8",
        "Facebook" to "facebook.com",
        "YouTube" to "youtube.com",
        "WhatsApp" to "web.whatsapp.com",
        "imo" to "imo.im",
        "TikTok" to "tiktok.com"
    )

    // ---------- custom ping targets ----------
    private fun prefs() = app.getSharedPreferences("smartwifi", Context.MODE_PRIVATE)

    private fun loadCustom(): List<String> =
        prefs().getString("custom", "")!!.split("\n").map { it.trim() }.filter { it.isNotEmpty() }

    private fun saveCustom(list: List<String>) {
        prefs().edit().putString("custom", list.joinToString("\n")).apply()
    }

    fun addCustom(input: String): Boolean {
        val host = input.trim()
            .removePrefix("https://").removePrefix("http://")
            .substringBefore("/").substringBefore(":")
            .trim()
        if (host.isEmpty() || host.contains(" ")) return false
        if (host in custom.value || builtIn.any { it.second == host }) return false
        val list = custom.value + host
        custom.value = list
        saveCustom(list)
        restartPing()
        return true
    }

    fun removeCustom(host: String) {
        val list = custom.value - host
        custom.value = list
        saveCustom(list)
        restartPing()
    }

    // ---------- scanning ----------
    fun scan() {
        if (scanning.value) return
        viewModelScope.launch {
            scanning.value = true
            try {
                val r = WifiTools.scan(app)
                if (r.list.isNotEmpty() || networks.value.isEmpty()) networks.value = r.list
                scanMsg.value = r.message
                conn.value = WifiTools.connectionInfo(app)
            } finally {
                scanning.value = false
            }
        }
    }

    // ---------- status loop (conn, dns, ram, isp, rssi history) ----------
    private fun readPhone(): Triple<Int, Int, Int> {
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val ram = if (mi.totalMem > 0) (100 - mi.availMem * 100 / mi.totalMem).toInt() else 0
        ramFreeMb.value = mi.availMem / (1024 * 1024)
        val sf = StatFs(Environment.getDataDirectory().path)
        val total = sf.totalBytes
        val storage = if (total > 0) (100 - sf.availableBytes * 100 / total).toInt() else 0
        val bm = app.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val bat = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
        return Triple(ram, storage, bat)
    }

    private fun startStatus() {
        if (statusJob?.isActive == true) return
        statusJob = viewModelScope.launch {
            val domains = listOf("google.com", "wikipedia.org", "microsoft.com", "apple.com", "cloudflare.com", "youtube.com")
            var i = 0
            while (true) {
                val ci = WifiTools.connectionInfo(app)
                conn.value = ci
                ci.rssi?.let { r -> rssiHist.update { (it + r).takeLast(60) } }
                phone.value = readPhone()
                if (i % 3 == 0) dnsMs.value = Net.dnsTime(domains[(i / 3) % domains.size])
                if (i % 20 == 0) Net.ispInfo()?.let { isp.value = it }
                i++
                delay(3000)
            }
        }
    }

    fun refreshIsp() {
        viewModelScope.launch { Net.ispInfo()?.let { isp.value = it } }
    }

    private suspend fun doSpeed(): SpeedState {
        speed.value = SpeedState(running = true, phase = "Testing ping…")
        val pings = (1..4).mapNotNull { Net.ping("1.1.1.1") }
        val pm = if (pings.isEmpty()) null else pings.average()
        speed.value = SpeedState(running = true, phase = "Testing download…", pingMs = pm)
        val d = Net.speedDown { v -> speed.value = speed.value.copy(down = v) }
        speed.value = speed.value.copy(down = d, phase = "Testing upload…")
        val u = Net.speedUp { v -> speed.value = speed.value.copy(up = v) }
        val time = SimpleDateFormat("d MMM yyyy, h:mm a", Locale.US).format(Date())
        val r = SpeedState(running = false, down = d, up = u, pingMs = pm, time = time)
        speed.value = r
        return r
    }

    fun runSpeedTest() {
        if (speed.value.running) return
        viewModelScope.launch { doSpeed() }
    }

    // ---------- live monitoring ----------
    fun startMonitoring() {
        startStatus()
        startPing()
        if (scanJob?.isActive != true) {
            scanJob = viewModelScope.launch {
                while (isActive) {
                    scan()
                    delay(20_000)
                }
            }
        }
    }

    fun stopMonitoring() {
        stopPing()
        statusJob?.cancel()
        statusJob = null
        scanJob?.cancel()
        scanJob = null
    }

    private fun targets(gatewayHost: String?, dnsHost: String?): List<PingStat> {
        val list = mutableListOf(
            PingStat(key = "gateway", label = "Router gateway", host = gatewayHost ?: ""),
            PingStat(key = "dns", label = "DNS server", host = dnsHost ?: "")
        )
        builtIn.forEach { (label, host) -> list += PingStat(key = host, label = label, host = host) }
        custom.value.forEach { host -> list += PingStat(key = host, label = host, host = host, custom = true) }
        return list
    }

    private fun firstDns(ci: ConnInfo): String? = ci.dns.firstOrNull { !it.contains(":") }

    fun startPing() {
        if (pingJob?.isActive == true) return
        pingJob = viewModelScope.launch {
            pinging.value = true
            val ci = WifiTools.connectionInfo(app)
            val list = targets(ci.gateway, firstDns(ci))
            stats.value = list
            list.forEach { t -> launch { pingLoop(t.key) } }
        }
    }

    fun stopPing() {
        pingJob?.cancel()
        pingJob = null
        pinging.value = false
    }

    private fun restartPing() {
        val wasRunning = pinging.value
        stopPing()
        if (wasRunning) startPing()
    }

    fun resetStats() {
        stats.update { l -> l.map { it.reset() } }
    }

    private fun updateStat(key: String, f: (PingStat) -> PingStat) {
        stats.update { l -> l.map { if (it.key == key) f(it) else it } }
    }

    private suspend fun pingLoop(key: String) {
        var i = 0
        while (true) {
            if (i % 5 == 0) {
                if (key == "gateway") {
                    val gw = WifiTools.gateway(app)
                    updateStat(key) { it.copy(host = gw ?: "", note = if (gw == null) "No gateway - not connected" else "") }
                } else if (key == "dns") {
                    val d = firstDns(WifiTools.connectionInfo(app))
                    updateStat(key) { it.copy(host = d ?: "") }
                }
            }
            val host = stats.value.firstOrNull { it.key == key }?.host ?: ""
            if (host.isNotEmpty()) {
                val ms = Net.ping(host)
                updateStat(key) { it.record(ms) }
            }
            i++
            delay(1000)
        }
    }

    // ---------- tracker: app / CDN probes ----------
    private suspend fun probeHost(h: String): ProbeRow {
        val ip = Net.resolve(h) ?: return ProbeRow(h, null, null, null)
        val ms = Net.ping(ip)
        val owner = ownerCache[ip] ?: Net.ispInfo(ip)?.let { it.org.ifEmpty { it.name } }?.also { ownerCache[ip] = it }
        return ProbeRow(h, ip, owner, ms)
    }

    fun runProbe(hosts: List<String>) {
        if (probing.value) return
        viewModelScope.launch {
            probing.value = true
            probes.value = emptyList()
            try {
                hosts.map { h ->
                    async {
                        val r = probeHost(h)
                        probes.update { it + r }
                    }
                }.awaitAll()
            } finally {
                probing.value = false
            }
        }
    }

    // ---------- tracker: route ----------
    fun trace(host: String) {
        val target = host.trim()
        if (target.isEmpty()) return
        traceJob?.cancel()
        traceJob = viewModelScope.launch {
            tracing.value = true
            hops.value = emptyList()
            try {
                val dest = Net.resolve(target) ?: target
                var silent = 0
                for (ttl in 1..20) {
                    val h = Net.hop(dest, ttl)
                    hops.update { it + h }
                    if (h.reached) break
                    if (h.ip == null) {
                        silent++
                        if (silent >= 5) break
                    } else {
                        silent = 0
                    }
                }
            } finally {
                tracing.value = false
            }
        }
    }

    fun stopTrace() {
        traceJob?.cancel()
        tracing.value = false
    }

    // ---------- LAN devices ----------
    fun sweepLan() {
        if (sweeping.value) return
        viewModelScope.launch {
            sweeping.value = true
            devices.value = emptyList()
            try {
                val ci = WifiTools.connectionInfo(app)
                val me = ci.ip
                if (me != null && ci.transport == "Wi-Fi") {
                    devices.value = listOf(Device(me, null, "This phone"))
                    val base = me.substringBeforeLast(".")
                    for (batch in (1..254).chunked(40)) {
                        val found = batch.map { i ->
                            async {
                                val h = "$base.$i"
                                if (h == me) null else Net.pingFast(h)?.let { Device(h, it, if (h == ci.gateway) "Router / Gateway" else "Device") }
                            }
                        }.awaitAll().filterNotNull()
                        devices.update { (it + found).sortedBy { d -> d.ip.substringAfterLast(".").toIntOrNull() ?: 0 } }
                    }
                }
            } finally {
                sweeping.value = false
            }
        }
    }

    // ---------- DNS speed test ----------
    fun runDnsTest() {
        if (dnsTesting.value) return
        viewModelScope.launch {
            dnsTesting.value = true
            try {
                dnsTest.value = listOf("google.com", "facebook.com", "youtube.com", "tiktok.com", "whatsapp.com", "wikipedia.org", "amazon.com", "cloudflare.com")
                    .map { h -> async { h to Net.dnsTime(h) } }.awaitAll()
            } finally {
                dnsTesting.value = false
            }
        }
    }

    // ---------- full diagnosis report ----------
    val fullReport = MutableStateFlow<FullReport?>(null)
    val reportStep = MutableStateFlow(0)

    fun generateReport() {
        if (reportBusy.value) return
        viewModelScope.launch {
            reportBusy.value = true
            fullReport.value = null
            report.value = ""
            reportStep.value = 0
            try {
                // 1. Wi-Fi scan
                val outcome = WifiTools.scan(app)
                if (outcome.list.isNotEmpty()) networks.value = outcome.list
                val ci = WifiTools.connectionInfo(app)
                conn.value = ci
                // 2. ISP
                reportStep.value = 1
                val ispI = Net.ispInfo()
                if (ispI != null) isp.value = ispI
                // 3. DNS
                reportStep.value = 2
                val dnsR = listOf("google.com", "facebook.com", "youtube.com", "tiktok.com", "whatsapp.com", "wikipedia.org")
                    .map { h -> async { h to Net.dnsTime(h) } }.awaitAll()
                // 4. ping
                reportStep.value = 3
                val probesR = targets(ci.gateway, firstDns(ci)).map { t -> async { probe(t) } }.awaitAll()
                // 5. route
                reportStep.value = 4
                val hopsR = mutableListOf<Hop>()
                var silent = 0
                for (ttl in 1..12) {
                    val h = Net.hop("1.1.1.1", ttl)
                    hopsR += h
                    if (h.reached) break
                    if (h.ip == null) {
                        silent++
                        if (silent >= 4) break
                    } else silent = 0
                }
                // 6. speed test
                reportStep.value = 5
                val sp = doSpeed()
                // 7. phone
                reportStep.value = 6
                val ph = readPhone()
                reportStep.value = 7
                val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
                val fr = FullReport(
                    time = time,
                    device = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} (Android ${android.os.Build.VERSION.RELEASE})",
                    conn = ci, isp = isp.value ?: ispI, nets = networks.value, stats = probesR, dns = dnsR,
                    speed = sp, hops = hopsR, phone = ph, ramFreeMb = ramFreeMb.value,
                    findings = ReportBuilder.diagnose(ci, networks.value, probesR, dnsR, sp),
                    score = ReportBuilder.score(ci, networks.value, probesR, dnsR, sp),
                    scanNote = outcome.message
                )
                report.value = ReportBuilder.build(fr)
                fullReport.value = fr
            } finally {
                reportBusy.value = false
            }
        }
    }

    private suspend fun probe(t: PingStat): PingStat {
        if (t.host.isEmpty()) return t.copy(note = "not available")
        var s = t
        repeat(5) {
            s = s.record(Net.ping(s.host))
            delay(250)
        }
        return s
    }

    override fun onCleared() {
        stopMonitoring()
        traceJob?.cancel()
        super.onCleared()
    }
}
