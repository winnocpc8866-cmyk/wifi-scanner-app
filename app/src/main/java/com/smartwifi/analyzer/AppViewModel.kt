package com.smartwifi.analyzer

import android.app.Application
import android.content.Context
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
    fun startMonitoring() {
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
