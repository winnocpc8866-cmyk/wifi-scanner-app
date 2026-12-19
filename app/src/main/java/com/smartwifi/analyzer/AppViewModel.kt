package com.smartwifi.analyzer

import android.app.Application
import android.app.ActivityManager
import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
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

class AppViewModel(private val app: Application) : AndroidViewModel(app) {

    val scanning = MutableStateFlow(false)
    val networks = MutableStateFlow<List<WifiNet>>(emptyList())
    val conn = MutableStateFlow<ConnInfo?>(null)
    val scanMsg = MutableStateFlow<String?>(null)

    val stats = MutableStateFlow<List<PingStat>>(emptyList())
    val pinging = MutableStateFlow(false)
    val custom = MutableStateFlow(loadCustom())

    val report = MutableStateFlow("")
    val reportBusy = MutableStateFlow(false)

    val isp = MutableStateFlow<Pair<String, String>?>(null)
    val dnsMs = MutableStateFlow<Double?>(null)
    val ram = MutableStateFlow<Pair<Int, Long>?>(null) // used %, free MB
    val speed = MutableStateFlow(SpeedState())

    private var statusJob: Job? = null
    private var pingJob: Job? = null
    private var scanJob: Job? = null

    private val builtIn = listOf(
        "Google DNS" to "8.8.8.8",
        "Cloudflare DNS" to "1.1.1.1",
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

    // ---------- live monitoring ----------
    private fun readRam(): Pair<Int, Long> {
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        val used = if (mi.totalMem > 0) (100 - mi.availMem * 100 / mi.totalMem).toInt() else 0
        return used to (mi.availMem / (1024 * 1024))
    }

    private fun startStatus() {
        if (statusJob?.isActive == true) return
        statusJob = viewModelScope.launch {
            val domains = listOf("google.com", "wikipedia.org", "microsoft.com", "apple.com", "cloudflare.com", "youtube.com")
            var i = 0
            while (true) {
                conn.value = WifiTools.connectionInfo(app)
                ram.value = readRam()
                if (i % 3 == 0) dnsMs.value = Net.dnsTime(domains[(i / 3) % domains.size])
                if (i % 20 == 0) Net.ispInfo()?.let { isp.value = it }
                i++
                delay(3000)
            }
        }
    }

    fun runSpeedTest() {
        if (speed.value.running) return
        viewModelScope.launch {
            speed.value = SpeedState(running = true, phase = "Testing ping…")
            val pings = (1..4).mapNotNull { Net.ping("1.1.1.1") }
            val pm = if (pings.isEmpty()) null else pings.average()
            speed.value = SpeedState(running = true, phase = "Testing download…", pingMs = pm)
            val d = Net.speedDown { v -> speed.value = speed.value.copy(down = v) }
            speed.value = speed.value.copy(down = d, phase = "Testing upload…")
            val u = Net.speedUp { v -> speed.value = speed.value.copy(up = v) }
            val time = SimpleDateFormat("d MMM yyyy, h:mm a", Locale.US).format(Date())
            speed.value = SpeedState(running = false, down = d, up = u, pingMs = pm, time = time)
        }
    }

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

    private fun targets(gatewayHost: String?): List<PingStat> {
        val list = mutableListOf(
            PingStat(key = "gateway", label = "Router (Default Gateway)", host = gatewayHost ?: "")
        )
        builtIn.forEach { (label, host) -> list += PingStat(key = host, label = label, host = host) }
        custom.value.forEach { host -> list += PingStat(key = host, label = "Custom", host = host, custom = true) }
        return list
    }

    fun startPing() {
        if (pingJob?.isActive == true) return
        pingJob = viewModelScope.launch {
            pinging.value = true
            val list = targets(WifiTools.gateway(app))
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
            if (key == "gateway" && i % 5 == 0) {
                val gw = WifiTools.gateway(app)
                updateStat(key) { it.copy(host = gw ?: "", note = if (gw == null) "No gateway - not connected" else "") }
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

    // ---------- full diagnosis report ----------
    fun generateReport() {
        if (reportBusy.value) return
        viewModelScope.launch {
            reportBusy.value = true
            try {
                val outcome = WifiTools.scan(app)
                if (outcome.list.isNotEmpty()) networks.value = outcome.list
                val ci = WifiTools.connectionInfo(app)
                conn.value = ci
                val probes = targets(ci.gateway).map { t -> async { probe(t) } }.awaitAll()
                val dns = listOf("google.com", "facebook.com", "youtube.com")
                    .map { h -> async { h to Net.dnsTime(h) } }.awaitAll()
                report.value = ReportBuilder.build(ci, networks.value, probes, dns, outcome.message)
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
        super.onCleared()
    }
}
