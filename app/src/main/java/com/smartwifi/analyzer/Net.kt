package com.smartwifi.analyzer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.ConnectException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

object Net {
    private val timeRegex = Regex("time[=<]\\s*([0-9.]+)")

    private sealed class Icmp {
        data class Ok(val ms: Double) : Icmp()
        object Lost : Icmp()
        object Unavailable : Icmp()
    }

    /** Returns round-trip time in ms, or null when the packet was lost. */
    suspend fun ping(host: String, timeoutSec: Int = 2): Double? = withContext(Dispatchers.IO) {
        when (val r = icmp(host, timeoutSec)) {
            is Icmp.Ok -> r.ms
            Icmp.Lost -> null
            Icmp.Unavailable -> tcpPing(host)
        }
    }

    private fun icmp(host: String, timeoutSec: Int): Icmp {
        var proc: Process? = null
        return try {
            proc = ProcessBuilder("/system/bin/ping", "-c", "1", "-W", timeoutSec.toString(), host)
                .redirectErrorStream(true)
                .start()
            val finished = proc.waitFor((timeoutSec + 2).toLong(), TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                return Icmp.Lost
            }
            val out = proc.inputStream.bufferedReader().readText()
            val m = timeRegex.find(out)
            when {
                m != null -> Icmp.Ok(m.groupValues[1].toDouble())
                proc.exitValue() == 126 || proc.exitValue() == 127 ||
                    out.contains("denied", true) || out.contains("not found", true) -> Icmp.Unavailable
                else -> Icmp.Lost
            }
        } catch (e: Exception) {
            Icmp.Unavailable
        } finally {
            try {
                proc?.destroy()
            } catch (_: Exception) {
            }
        }
    }

    /** Fallback when the system ping binary is not usable: TCP connect timing. */
    private fun tcpPing(host: String): Double? {
        val addr = try {
            InetAddress.getByName(host)
        } catch (e: Exception) {
            return null
        }
        for (port in intArrayOf(443, 80, 53)) {
            val t0 = System.nanoTime()
            try {
                Socket().use { it.connect(InetSocketAddress(addr, port), 1000) }
                return (System.nanoTime() - t0) / 1e6
            } catch (e: ConnectException) {
                // Connection refused still proves the host is reachable.
                if (e.message?.contains("refused", true) == true) return (System.nanoTime() - t0) / 1e6
            } catch (_: Exception) {
            }
        }
        return null
    }

    suspend fun dnsTime(host: String): Double? = withContext(Dispatchers.IO) {
        val t0 = System.nanoTime()
        try {
            InetAddress.getByName(host)
            (System.nanoTime() - t0) / 1e6
        } catch (e: Exception) {
            null
        }
    }
}
