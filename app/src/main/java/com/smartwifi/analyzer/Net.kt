package com.smartwifi.analyzer

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.URL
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

    /** Returns (ISP name, public IP) or null. */
    suspend fun ispInfo(): Pair<String, String>? = withContext(Dispatchers.IO) {
        var c: HttpURLConnection? = null
        try {
            c = URL("https://ipwho.is/").openConnection() as HttpURLConnection
            c.connectTimeout = 4000
            c.readTimeout = 4000
            val j = JSONObject(c.inputStream.bufferedReader().readText())
            val ip = j.optString("ip")
            val isp = j.optJSONObject("connection")?.optString("isp").orEmpty().ifEmpty { "Internet" }
            if (ip.isEmpty()) null else isp to ip
        } catch (e: Exception) {
            null
        } finally {
            c?.disconnect()
        }
    }

    /** Download speed in Mbps (runs up to 8 seconds). */
    suspend fun speedDown(onProgress: (Double) -> Unit): Double? = withContext(Dispatchers.IO) {
        var c: HttpURLConnection? = null
        var result: Double? = null
        try {
            c = URL("https://speed.cloudflare.com/__down?bytes=40000000").openConnection() as HttpURLConnection
            c.connectTimeout = 5000
            c.readTimeout = 8000
            val ins = c.inputStream
            val buf = ByteArray(65536)
            var total = 0L
            val t0 = System.nanoTime()
            var lastReport = t0
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                total += n
                val now = System.nanoTime()
                val el = (now - t0) / 1e9
                if (now - lastReport > 300_000_000L) {
                    onProgress(total * 8 / el / 1e6)
                    lastReport = now
                }
                if (el >= 8.0) break
            }
            val el = (System.nanoTime() - t0) / 1e9
            if (total > 0 && el > 0) result = total * 8 / el / 1e6
        } catch (e: Exception) {
            // keep result
        } finally {
            c?.disconnect()
        }
        result
    }

    /** Upload speed in Mbps (up to ~8 seconds). */
    suspend fun speedUp(onProgress: (Double) -> Unit): Double? = withContext(Dispatchers.IO) {
        var c: HttpURLConnection? = null
        var total = 0L
        val t0 = System.nanoTime()
        try {
            val size = 12_000_000L
            c = URL("https://speed.cloudflare.com/__up").openConnection() as HttpURLConnection
            c.connectTimeout = 5000
            c.readTimeout = 8000
            c.requestMethod = "POST"
            c.doOutput = true
            c.setFixedLengthStreamingMode(size)
            val out = c.outputStream
            val chunk = ByteArray(65536)
            var lastReport = t0
            while (total < size) {
                val n = minOf(chunk.size.toLong(), size - total).toInt()
                out.write(chunk, 0, n)
                total += n
                val now = System.nanoTime()
                val el = (now - t0) / 1e9
                if (now - lastReport > 300_000_000L) {
                    onProgress(total * 8 / el / 1e6)
                    lastReport = now
                }
                if (el >= 8.0) break
            }
            out.flush()
        } catch (e: Exception) {
            // use bytes sent so far
        } finally {
            try {
                c?.disconnect()
            } catch (_: Exception) {
            }
        }
        val el = (System.nanoTime() - t0) / 1e9
        if (total > 0 && el > 0) total * 8 / el / 1e6 else null
    }
}
