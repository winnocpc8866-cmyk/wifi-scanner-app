package com.smartwifi.analyzer

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.net.Inet4Address

object WifiTools {
    data class ScanOutcome(val list: List<WifiNet>, val message: String?)

    fun hasLocationPermission(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    fun locationEnabled(ctx: Context): Boolean {
        val lm = ctx.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return if (Build.VERSION.SDK_INT >= 28) lm.isLocationEnabled else true
    }

    private fun widthStr(w: Int) = when (w) {
        0 -> "20 MHz"
        1 -> "40 MHz"
        2 -> "80 MHz"
        3 -> "160 MHz"
        4 -> "80+80 MHz"
        5 -> "320 MHz"
        else -> "?"
    }

    private fun security(c: String): String = when {
        c.contains("SAE") -> if (c.contains("PSK")) "WPA2/WPA3" else "WPA3"
        c.contains("WPA2") || c.contains("RSN") -> "WPA2"
        c.contains("WPA") -> "WPA"
        c.contains("WEP") -> "WEP"
        else -> "Open"
    }

    @Suppress("DEPRECATION")
    suspend fun scan(ctx: Context): ScanOutcome {
        val app = ctx.applicationContext
        val wm = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
        if (!hasLocationPermission(app)) {
            return ScanOutcome(emptyList(), "Location permission is required to scan Wi-Fi. Please allow it.")
        }
        if (!wm.isWifiEnabled) {
            return ScanOutcome(emptyList(), "Wi-Fi is turned off. Turn it on to scan.")
        }
        var msg: String? = null
        if (!locationEnabled(app)) {
            msg = "Turn ON Location (GPS) - Android does not return Wi-Fi scan results when it is off."
        }
        val received = CompletableDeferred<Unit>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                received.complete(Unit)
            }
        }
        ContextCompat.registerReceiver(
            app, receiver, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION),
            ContextCompat.RECEIVER_EXPORTED
        )
        try {
            if (wm.startScan()) {
                withTimeoutOrNull(8000) { received.await() }
            } else {
                msg = (msg ?: "") + " Scan was throttled by Android; showing latest cached results."
            }
        } catch (e: SecurityException) {
            return ScanOutcome(emptyList(), "Permission denied while scanning.")
        } finally {
            try {
                app.unregisterReceiver(receiver)
            } catch (_: Exception) {
            }
        }
        val results: List<ScanResult> = try {
            wm.scanResults ?: emptyList()
        } catch (e: SecurityException) {
            emptyList()
        }
        val list = results.map { r ->
            val name = r.SSID
            WifiNet(
                ssid = if (name.isNullOrEmpty()) "<Hidden network>" else name,
                bssid = r.BSSID ?: "",
                level = r.level,
                freq = r.frequency,
                channel = freqToChannel(r.frequency),
                band = freqToBand(r.frequency),
                width = widthStr(r.channelWidth),
                security = security(r.capabilities ?: "")
            )
        }.sortedByDescending { it.level }
        if (list.isEmpty() && msg == null) msg = "No networks found."
        return ScanOutcome(list, msg?.trim())
    }

    fun gateway(ctx: Context): String? {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return null
        val lp = cm.getLinkProperties(net) ?: return null
        val routes = lp.routes.filter { it.isDefaultRoute && it.hasGateway() }
        val r = routes.firstOrNull { it.gateway is Inet4Address } ?: routes.firstOrNull()
        return r?.gateway?.hostAddress
    }

    @Suppress("DEPRECATION")
    fun connectionInfo(ctx: Context): ConnInfo {
        val app = ctx.applicationContext
        val cm = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork
        val caps = net?.let { cm.getNetworkCapabilities(it) }
        val lp = net?.let { cm.getLinkProperties(it) }
        val transport = when {
            caps == null -> "None"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Other"
        }
        val ip = lp?.linkAddresses?.firstOrNull { it.address is Inet4Address }?.address?.hostAddress
        val dns = lp?.dnsServers?.mapNotNull { it.hostAddress } ?: emptyList()
        val gw = gateway(app)
        if (transport != "Wi-Fi") {
            return ConnInfo(transport = transport, ip = ip, gateway = gw, dns = dns)
        }
        val wm = app.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val wi = try {
            wm.connectionInfo
        } catch (e: Exception) {
            null
        }
        val rawSsid = wi?.ssid?.trim('"')
        val ssid = if (rawSsid == null || rawSsid == "<unknown ssid>") "Unknown (allow location permission)" else rawSsid
        val freq = wi?.frequency?.takeIf { it > 0 }
        val rssi = wi?.rssi?.takeIf { it > -127 }
        return ConnInfo(
            transport = transport,
            ssid = ssid,
            bssid = wi?.bssid,
            rssi = rssi,
            linkSpeed = wi?.linkSpeed?.takeIf { it > 0 },
            freq = freq,
            channel = freq?.let { freqToChannel(it) },
            band = freq?.let { freqToBand(it) },
            ip = ip,
            gateway = gw,
            dns = dns
        )
    }
}
