package com.smartwifi.analyzer

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.random.Random

// ====================================================================== shared state

class Conn(val id: Long, val proto: String, val ip: String, val port: Int, val start: Long) {
    @Volatile var host: String? = null
    @Volatile var app: String = "Unknown"
    @Volatile var pkg: String = ""
    @Volatile var last: Long = start
    @Volatile var closed: Boolean = false
    @Volatile var hidden: Boolean = false
    val up = AtomicLong()
    val down = AtomicLong()
}

data class ConnView(
    val id: Long, val proto: String, val ip: String, val port: Int, val host: String?,
    val app: String, val pkg: String, val up: Long, val down: Long,
    val start: Long, val last: Long, val closed: Boolean
)

data class AppAgg(val pkg: String, val name: String, val conns: Int, val up: Long, val down: Long)

object CaptureState {
    val running = MutableStateFlow(false)
    val conns = MutableStateFlow<List<ConnView>>(emptyList())
    val apps = MutableStateFlow<List<AppAgg>>(emptyList())
    val totalUp = MutableStateFlow(0L)
    val totalDown = MutableStateFlow(0L)
    val total = MutableStateFlow(0)
    val target = MutableStateFlow<String?>(null)
    val error = MutableStateFlow<String?>(null)
    val owners = MutableStateFlow<Map<String, String>>(emptyMap())

    val connMap = ConcurrentHashMap<Long, Conn>()
    val ipHost = ConcurrentHashMap<String, String>()
    val nextId = AtomicLong(1)

    fun publish() {
        val all = connMap.values.filter { !it.hidden }
        conns.value = all.sortedByDescending { it.last }.take(500).map {
            ConnView(
                it.id, it.proto, it.ip, it.port, it.host ?: ipHost[it.ip], it.app, it.pkg,
                it.up.get(), it.down.get(), it.start, it.last, it.closed
            )
        }
        apps.value = all.groupBy { it.pkg.ifEmpty { it.app } }.map { (k, v) ->
            AppAgg(k, v.first().app, v.size, v.sumOf { it.up.get() }, v.sumOf { it.down.get() })
        }.sortedByDescending { it.up + it.down }
        totalUp.value = all.sumOf { it.up.get() }
        totalDown.value = all.sumOf { it.down.get() }
        total.value = all.size
        if (connMap.size > 1500) {
            connMap.values.filter { it.closed }.sortedBy { it.last }.take(connMap.size - 1000).forEach { connMap.remove(it.id) }
        }
    }

    fun clear() {
        connMap.clear()
        publish()
    }

    suspend fun lookupOwner(ip: String) {
        if (owners.value.containsKey(ip)) return
        val info = Net.ispInfo(ip)
        val text = info?.let { (it.org.ifEmpty { it.name }) + (if (it.place.isNotEmpty()) " · " + it.place.substringAfterLast(", ") else "") } ?: "unknown"
        owners.update { it + (ip to text) }
    }

    fun exportText(): String {
        val df = SimpleDateFormat("HH:mm:ss", Locale.US)
        val sb = StringBuilder()
        sb.appendLine("AR Analizer - traffic capture")
        sb.appendLine("Connections: ${total.value}   Up: ${fmtB(totalUp.value)}   Down: ${fmtB(totalDown.value)}")
        sb.appendLine()
        sb.appendLine("APPS")
        apps.value.forEach { sb.appendLine("${it.name}: ${it.conns} conn, up ${fmtB(it.up)}, down ${fmtB(it.down)}") }
        sb.appendLine()
        sb.appendLine("CONNECTIONS (time | app | proto | destination | host | up | down)")
        conns.value.forEach {
            sb.appendLine(
                "${df.format(Date(it.start))} | ${it.app} | ${it.proto} | ${it.ip}:${it.port} | ${it.host ?: "-"} | ${fmtB(it.up)} | ${fmtB(it.down)}"
            )
        }
        return sb.toString()
    }
}

fun fmtB(b: Long): String = when {
    b >= 1L shl 30 -> String.format(Locale.US, "%.2f GB", b / (1024.0 * 1024 * 1024))
    b >= 1L shl 20 -> String.format(Locale.US, "%.1f MB", b / (1024.0 * 1024))
    b >= 1024 -> String.format(Locale.US, "%.1f KB", b / 1024.0)
    else -> "$b B"
}

// ====================================================================== packet helpers

object Pkt {
    const val FIN = 0x01
    const val SYN = 0x02
    const val RST = 0x04
    const val PSH = 0x08
    const val ACK = 0x10

    fun u16(b: ByteArray, o: Int) = ((b[o].toInt() and 255) shl 8) or (b[o + 1].toInt() and 255)
    fun u32(b: ByteArray, o: Int) =
        ((b[o].toInt() and 255) shl 24) or ((b[o + 1].toInt() and 255) shl 16) or
            ((b[o + 2].toInt() and 255) shl 8) or (b[o + 3].toInt() and 255)

    fun putU16(b: ByteArray, o: Int, v: Int) {
        b[o] = (v ushr 8).toByte()
        b[o + 1] = v.toByte()
    }

    fun putU32(b: ByteArray, o: Int, v: Int) {
        b[o] = (v ushr 24).toByte()
        b[o + 1] = (v ushr 16).toByte()
        b[o + 2] = (v ushr 8).toByte()
        b[o + 3] = v.toByte()
    }

    fun ipStr(ip: Int) = "${(ip ushr 24) and 255}.${(ip ushr 16) and 255}.${(ip ushr 8) and 255}.${ip and 255}"

    fun checksum(b: ByteArray, off: Int, len: Int, seed: Long): Int {
        var sum = seed
        var i = off
        var l = len
        while (l > 1) {
            sum += (((b[i].toInt() and 255) shl 8) or (b[i + 1].toInt() and 255)).toLong()
            i += 2
            l -= 2
        }
        if (l > 0) sum += ((b[i].toInt() and 255) shl 8).toLong()
        while ((sum ushr 16) != 0L) sum = (sum and 0xffff) + (sum ushr 16)
        return (sum.inv() and 0xffff).toInt()
    }

    private fun pseudo(src: Int, dst: Int, proto: Int, len: Int): Long =
        ((src ushr 16) + (src and 0xffff) + (dst ushr 16) + (dst and 0xffff) + proto + len).toLong()

    private fun ipHeader(b: ByteArray, total: Int, proto: Int, src: Int, dst: Int) {
        b[0] = 0x45
        putU16(b, 2, total)
        putU16(b, 6, 0x4000)
        b[8] = 64
        b[9] = proto.toByte()
        putU32(b, 12, src)
        putU32(b, 16, dst)
        putU16(b, 10, checksum(b, 0, 20, 0))
    }

    fun buildTcp(
        src: Int, dst: Int, sp: Int, dp: Int, seq: Int, ack: Int, flags: Int,
        payload: ByteArray?, plen: Int, mss: Boolean
    ): ByteArray {
        val opt = if (mss) 4 else 0
        val tcpLen = 20 + opt + plen
        val total = 20 + tcpLen
        val b = ByteArray(total)
        ipHeader(b, total, 6, src, dst)
        val o = 20
        putU16(b, o, sp)
        putU16(b, o + 2, dp)
        putU32(b, o + 4, seq)
        putU32(b, o + 8, ack)
        b[o + 12] = (((20 + opt) / 4) shl 4).toByte()
        b[o + 13] = flags.toByte()
        putU16(b, o + 14, 65535)
        if (mss) {
            b[o + 20] = 2
            b[o + 21] = 4
            putU16(b, o + 22, 1360)
        }
        if (payload != null && plen > 0) System.arraycopy(payload, 0, b, o + 20 + opt, plen)
        putU16(b, o + 16, checksum(b, o, tcpLen, pseudo(src, dst, 6, tcpLen)))
        return b
    }

    fun buildUdp(src: Int, dst: Int, sp: Int, dp: Int, payload: ByteArray, off: Int, len: Int): ByteArray {
        val udpLen = 8 + len
        val total = 20 + udpLen
        val b = ByteArray(total)
        ipHeader(b, total, 17, src, dst)
        val o = 20
        putU16(b, o, sp)
        putU16(b, o + 2, dp)
        putU16(b, o + 4, udpLen)
        System.arraycopy(payload, off, b, o + 8, len)
        var c = checksum(b, o, udpLen, pseudo(src, dst, 17, udpLen))
        if (c == 0) c = 0xffff
        putU16(b, o + 6, c)
        return b
    }

    /** Extracts TLS SNI from a ClientHello, or null. */
    fun parseSni(b: ByteArray, len: Int): String? {
        try {
            if (len < 45 || b[0].toInt() != 0x16 || b[5].toInt() != 0x01) return null
            var p = 5 + 4 + 2 + 32
            p += 1 + (b[p].toInt() and 255)
            p += 2 + u16(b, p)
            p += 1 + (b[p].toInt() and 255)
            val extTotal = u16(b, p)
            p += 2
            val end = minOf(p + extTotal, len)
            while (p + 4 <= end) {
                val t = u16(b, p)
                val l = u16(b, p + 2)
                p += 4
                if (t == 0) {
                    val nl = u16(b, p + 3)
                    return String(b, p + 5, nl, Charsets.US_ASCII)
                }
                p += l
            }
        } catch (_: Exception) {
        }
        return null
    }

    fun parseHttpHost(b: ByteArray, len: Int): String? {
        try {
            val s = String(b, 0, minOf(len, 1024), Charsets.ISO_8859_1)
            if (!(s.startsWith("GET ") || s.startsWith("POST ") || s.startsWith("HEAD ") ||
                    s.startsWith("PUT ") || s.startsWith("CONNECT ") || s.startsWith("OPTIONS "))
            ) return null
            val i = s.indexOf("\r\nHost:", ignoreCase = true)
            if (i < 0) return null
            val e = s.indexOf("\r\n", i + 2 + 5)
            return s.substring(i + 7, if (e < 0) s.length else e).trim().substringBefore(":")
        } catch (_: Exception) {
        }
        return null
    }

    private fun readName(b: ByteArray, base: Int, start: Int): Pair<String, Int> {
        var p = start
        var end = -1
        var jumped = false
        val sb = StringBuilder()
        var guard = 0
        while (guard++ < 64) {
            val l = b[p].toInt() and 255
            if (l == 0) {
                p++
                break
            }
            if ((l and 0xC0) == 0xC0) {
                val ptr = ((l and 0x3f) shl 8) or (b[p + 1].toInt() and 255)
                if (!jumped) {
                    end = p + 2
                    jumped = true
                }
                p = base + ptr
                continue
            }
            sb.append(String(b, p + 1, l, Charsets.US_ASCII)).append('.')
            p += 1 + l
        }
        return sb.toString().trimEnd('.') to (if (jumped) end else p)
    }

    /** Learns IP -> hostname from DNS responses. */
    fun parseDns(b: ByteArray, off: Int, len: Int) {
        try {
            if (len < 12) return
            val qd = u16(b, off + 4)
            val an = u16(b, off + 6)
            var p = off + 12
            var qname = ""
            for (i in 0 until qd) {
                val (name, np) = readName(b, off, p)
                if (i == 0) qname = name
                p = np + 4
            }
            for (i in 0 until an) {
                val (_, np) = readName(b, off, p)
                p = np
                val type = u16(b, p)
                val rdl = u16(b, p + 8)
                p += 10
                if (type == 1 && rdl == 4 && qname.isNotEmpty()) CaptureState.ipHost[ipStr(u32(b, p))] = qname
                p += rdl
            }
        } catch (_: Exception) {
        }
    }
}

// ====================================================================== the VPN service

class CaptureService : VpnService() {

    companion object {
        const val ACTION_START = "com.smartwifi.analyzer.CAPTURE_START"
        const val ACTION_STOP = "com.smartwifi.analyzer.CAPTURE_STOP"
        const val EXTRA_PKG = "pkg"
        private const val MSS = 1360

        fun start(ctx: Context, pkgs: List<String>) {
            ctx.startService(
                Intent(ctx, CaptureService::class.java).setAction(ACTION_START).putStringArrayListExtra(EXTRA_PKG, ArrayList(pkgs))
            )
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, CaptureService::class.java).setAction(ACTION_STOP))
        }
    }

    private var tun: ParcelFileDescriptor? = null
    private var tunOut: FileOutputStream? = null
    private val outLock = Any()

    @Volatile private var running = false
    private var targetPkg: String? = null
    private var pool: ExecutorService = Executors.newCachedThreadPool()
    private var ticker: ScheduledExecutorService? = null
    private val tcp = ConcurrentHashMap<Long, TcpFlow>()
    private val udp = ConcurrentHashMap<Long, UdpFlow>()
    private val names = ConcurrentHashMap<Int, Pair<String, String>>()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            stopSelf()
        } else if (intent?.action == ACTION_START) {
            startCapture(intent.getStringArrayListExtra(EXTRA_PKG) ?: arrayListOf())
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        stopCapture()
        super.onRevoke()
    }

    override fun onDestroy() {
        stopCapture()
        super.onDestroy()
    }

    private fun startCapture(pkgs: List<String>) {
        if (running) return
        val pkg: String? = pkgs.singleOrNull()
        try {
            CaptureState.connMap.clear()
            CaptureState.ipHost.clear()
            CaptureState.error.value = null
            CaptureState.target.value = pkg
            targetPkg = pkg
            pool = Executors.newCachedThreadPool()
            val dns = WifiTools.connectionInfo(this).dns.firstOrNull { !it.contains(":") } ?: "8.8.8.8"
            val b = Builder()
                .setSession("AR Analizer Capture")
                .setMtu(1500)
                .setBlocking(true)
                .addAddress("10.215.173.2", 32)
                .addRoute("0.0.0.0", 0)
                .addDnsServer(dns)
            if (pkgs.isNotEmpty()) pkgs.forEach { try { b.addAllowedApplication(it) } catch (_: Exception) { } }
            else b.addDisallowedApplication(packageName)
            val pfd = b.establish()
            if (pfd == null) {
                CaptureState.error.value = "VPN permission was not granted."
                return
            }
            tun = pfd
            tunOut = FileOutputStream(pfd.fileDescriptor)
            running = true
            CaptureState.running.value = true
            val input = FileInputStream(pfd.fileDescriptor)
            pool.execute { readLoop(input) }
            val t = Executors.newSingleThreadScheduledExecutor()
            ticker = t
            var tick = 0
            t.scheduleAtFixedRate({
                CaptureState.publish()
                if (++tick % 30 == 0) reap()
            }, 1, 1, TimeUnit.SECONDS)
        } catch (e: Exception) {
            CaptureState.error.value = "Could not start capture: ${e.message}"
            stopCapture()
        }
    }

    @Synchronized
    private fun stopCapture() {
        val was = running
        running = false
        ticker?.shutdownNow()
        ticker = null
        tcp.values.toList().forEach { it.close() }
        udp.values.toList().forEach { it.close() }
        tcp.clear()
        udp.clear()
        try {
            tun?.close()
        } catch (_: Exception) {
        }
        tun = null
        tunOut = null
        pool.shutdownNow()
        CaptureState.running.value = false
        if (was) CaptureState.publish()
    }

    private fun reap() {
        val now = System.currentTimeMillis()
        tcp.values.forEach { if (now - it.conn.last > 300_000) it.close() }
        udp.values.forEach { if (now - it.conn.last > 60_000) it.close() }
    }

    private fun writeTun(p: ByteArray) {
        try {
            synchronized(outLock) { tunOut?.write(p) }
        } catch (_: IOException) {
        }
    }

    private fun label(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) {
        pkg
    }

    private fun resolveApp(c: Conn, proto: Int, clientIp: Int, srcPort: Int, dstIp: Int, dstPort: Int) {
        val t = targetPkg
        if (t != null) {
            c.pkg = t
            c.app = names.getOrPut(-t.hashCode() - 2) { t to label(t) }.second
            return
        }
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                val uid = cm.getConnectionOwnerUid(
                    proto,
                    InetSocketAddress(Pkt.ipStr(clientIp), srcPort),
                    InetSocketAddress(Pkt.ipStr(dstIp), dstPort)
                )
                if (uid >= 0) {
                    val n = names.getOrPut(uid) {
                        val p = packageManager.getPackagesForUid(uid)?.firstOrNull()
                        if (p != null) p to label(p) else "uid$uid" to "UID $uid"
                    }
                    c.pkg = n.first
                    c.app = n.second
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun newConn(proto: String, dstIp: Int, dstPort: Int): Conn {
        val c = Conn(CaptureState.nextId.getAndIncrement(), proto, Pkt.ipStr(dstIp), dstPort, System.currentTimeMillis())
        CaptureState.connMap[c.id] = c
        return c
    }

    // ---------------------------------------------------------------- TUN read loop

    private fun readLoop(input: FileInputStream) {
        val buf = ByteArray(32767)
        try {
            while (running) {
                val n = input.read(buf)
                if (n <= 0) continue
                if ((buf[0].toInt() ushr 4) != 4) continue
                val ihl = (buf[0].toInt() and 0x0f) * 4
                if (n < ihl + 8) continue
                val proto = buf[9].toInt() and 255
                val src = Pkt.u32(buf, 12)
                val dst = Pkt.u32(buf, 16)
                when (proto) {
                    6 -> handleTcp(buf, n, ihl, src, dst)
                    17 -> handleUdp(buf, n, ihl, src, dst)
                }
            }
        } catch (_: Exception) {
        }
        if (running) {
            stopCapture()
        }
    }

    private fun key(srcPort: Int, dstIp: Int, dstPort: Int): Long =
        (srcPort.toLong() shl 48) or ((dstIp.toLong() and 0xffffffffL) shl 16) or dstPort.toLong()

    private fun handleTcp(buf: ByteArray, n: Int, ihl: Int, src: Int, dst: Int) {
        if (n < ihl + 20) return
        val sp = Pkt.u16(buf, ihl)
        val dp = Pkt.u16(buf, ihl + 2)
        val seq = Pkt.u32(buf, ihl + 4)
        val ack = Pkt.u32(buf, ihl + 8)
        val doff = ((buf[ihl + 12].toInt() and 255) ushr 4) * 4
        val flags = buf[ihl + 13].toInt() and 255
        val wnd = Pkt.u16(buf, ihl + 14)
        val total = minOf(Pkt.u16(buf, 2), n)
        val pOff = ihl + doff
        val pLen = (total - pOff).coerceAtLeast(0)
        val k = key(sp, dst, dp)
        val f = tcp[k]
        if (f == null) {
            if ((flags and Pkt.SYN) != 0 && (flags and Pkt.ACK) == 0) {
                val nf = TcpFlow(k, src, sp, dst, dp, newConn("TCP", dst, dp))
                tcp[k] = nf
                nf.start(seq, wnd)
            } else if ((flags and Pkt.RST) == 0) {
                val rst = if ((flags and Pkt.ACK) != 0)
                    Pkt.buildTcp(dst, src, dp, sp, ack, 0, Pkt.RST, null, 0, false)
                else
                    Pkt.buildTcp(dst, src, dp, sp, 0, seq + pLen, Pkt.RST or Pkt.ACK, null, 0, false)
                writeTun(rst)
            }
            return
        }
        f.onPacket(flags, seq, ack, wnd, buf, pOff, pLen)
    }

    private fun handleUdp(buf: ByteArray, n: Int, ihl: Int, src: Int, dst: Int) {
        val sp = Pkt.u16(buf, ihl)
        val dp = Pkt.u16(buf, ihl + 2)
        val ulen = Pkt.u16(buf, ihl + 4)
        val total = minOf(Pkt.u16(buf, 2), n)
        val pOff = ihl + 8
        val pLen = minOf(ulen - 8, total - pOff)
        if (pLen < 0) return
        val k = key(sp, dst, dp)
        var f = udp[k]
        if (f == null) {
            val c = newConn("UDP", dst, dp)
            c.hidden = dp == 53
            f = UdpFlow(k, src, sp, dst, dp, c)
            if (!f.open()) {
                c.closed = true
                return
            }
            udp[k] = f
        }
        f.send(buf.copyOfRange(pOff, pOff + pLen))
    }

    // ---------------------------------------------------------------- TCP

    private inner class TcpFlow(
        val key: Long, val clientIp: Int, val srcPort: Int, val dstIp: Int, val dstPort: Int, val conn: Conn
    ) {
        @Volatile var sock: Socket? = null
        @Volatile var rcvNxt = 0
        @Volatile var mySeq = 0
        @Volatile var sndUna = 0
        @Volatile var peerWnd = 65535
        @Volatile var closed = false
        @Volatile var finSent = false
        @Volatile var finRcvd = false
        private val lk = ReentrantLock()
        private val cond = lk.newCondition()
        private val upQueue = LinkedBlockingQueue<ByteArray>()
        private var inspected = 0
        private val firstBytes = java.io.ByteArrayOutputStream()

        private fun sendTcp(flags: Int, seq: Int, ack: Int, payload: ByteArray?, len: Int, mss: Boolean = false) {
            writeTun(Pkt.buildTcp(dstIp, clientIp, dstPort, srcPort, seq, ack, flags, payload, len, mss))
        }

        fun start(synSeq: Int, wnd: Int) {
            rcvNxt = synSeq + 1
            peerWnd = wnd
            val iss = Random.nextInt()
            mySeq = iss
            sndUna = iss
            pool.execute {
                try {
                    resolveApp(conn, 6, clientIp, srcPort, dstIp, dstPort)
                    val s = Socket()
                    protect(s)
                    s.tcpNoDelay = true
                    s.connect(InetSocketAddress(Pkt.ipStr(dstIp), dstPort), 10_000)
                    if (closed) {
                        s.close()
                        return@execute
                    }
                    sock = s
                    mySeq = iss + 1
                    sendTcp(Pkt.SYN or Pkt.ACK, iss, rcvNxt, null, 0, true)
                    pool.execute { writerLoop(s) }
                    readerLoop(s)
                } catch (e: Exception) {
                    if (!closed) {
                        sendTcp(Pkt.RST or Pkt.ACK, 0, rcvNxt, null, 0)
                        close()
                    }
                }
            }
        }

        fun onPacket(flags: Int, seq: Int, ack: Int, wnd: Int, b: ByteArray, pOff: Int, pLen: Int) {
            if (closed) return
            if ((flags and Pkt.SYN) != 0) return
            conn.last = System.currentTimeMillis()
            if ((flags and Pkt.RST) != 0) {
                close()
                return
            }
            if ((flags and Pkt.ACK) != 0) {
                if (ack - sndUna > 0 && ack - mySeq <= 0) sndUna = ack
                peerWnd = wnd
                lk.withLock { cond.signalAll() }
            }
            if (pLen > 0) {
                if (seq == rcvNxt) {
                    val d = b.copyOfRange(pOff, pOff + pLen)
                    rcvNxt += pLen
                    conn.up.addAndGet(pLen.toLong())
                    inspect(d)
                    upQueue.offer(d)
                }
                sendTcp(Pkt.ACK, mySeq, rcvNxt, null, 0)
            }
            if ((flags and Pkt.FIN) != 0 && !finRcvd && seq + pLen == rcvNxt) {
                finRcvd = true
                rcvNxt += 1
                sendTcp(Pkt.ACK, mySeq, rcvNxt, null, 0)
                upQueue.offer(ByteArray(0))
            }
            if (finSent && finRcvd && sndUna == mySeq) close()
        }

        private fun inspect(d: ByteArray) {
            if (conn.host != null || inspected >= 3) return
            inspected++
            firstBytes.write(d)
            val all = firstBytes.toByteArray()
            conn.host = Pkt.parseSni(all, all.size) ?: Pkt.parseHttpHost(all, all.size)
        }

        private fun writerLoop(s: Socket) {
            try {
                val out = s.getOutputStream()
                while (!closed) {
                    val d = upQueue.poll(1, TimeUnit.SECONDS) ?: continue
                    if (d.isEmpty()) {
                        try {
                            s.shutdownOutput()
                        } catch (_: Exception) {
                        }
                        break
                    }
                    out.write(d)
                }
            } catch (e: Exception) {
                if (!closed) {
                    sendTcp(Pkt.RST or Pkt.ACK, mySeq, rcvNxt, null, 0)
                    close()
                }
            }
        }

        private fun readerLoop(s: Socket) {
            val buf = ByteArray(MSS)
            try {
                val ins = s.getInputStream()
                while (!closed) {
                    var avail = 0
                    lk.withLock {
                        while (!closed) {
                            avail = peerWnd - (mySeq - sndUna)
                            if (avail > 0) break
                            cond.await(100, TimeUnit.MILLISECONDS)
                        }
                    }
                    if (closed) break
                    val n = ins.read(buf, 0, minOf(avail, MSS))
                    if (n < 0) {
                        val seq = mySeq
                        mySeq = seq + 1
                        finSent = true
                        sendTcp(Pkt.FIN or Pkt.ACK, seq, rcvNxt, null, 0)
                        break
                    }
                    if (n > 0) {
                        val seq = mySeq
                        mySeq = seq + n
                        conn.down.addAndGet(n.toLong())
                        conn.last = System.currentTimeMillis()
                        sendTcp(Pkt.PSH or Pkt.ACK, seq, rcvNxt, buf, n)
                    }
                }
            } catch (e: Exception) {
                if (!closed) {
                    sendTcp(Pkt.RST or Pkt.ACK, mySeq, rcvNxt, null, 0)
                    close()
                }
            }
        }

        fun close() {
            if (closed) return
            closed = true
            try {
                sock?.close()
            } catch (_: Exception) {
            }
            tcp.remove(key)
            conn.closed = true
            conn.last = System.currentTimeMillis()
            lk.withLock { cond.signalAll() }
        }
    }

    // ---------------------------------------------------------------- UDP

    private inner class UdpFlow(
        val key: Long, val clientIp: Int, val srcPort: Int, val dstIp: Int, val dstPort: Int, val conn: Conn
    ) {
        @Volatile var sock: DatagramSocket? = null
        @Volatile var closed = false

        fun open(): Boolean = try {
            val s = DatagramSocket()
            protect(s)
            s.connect(InetAddress.getByName(Pkt.ipStr(dstIp)), dstPort)
            s.soTimeout = if (dstPort == 53) 6000 else 45_000
            sock = s
            pool.execute { recvLoop(s) }
            true
        } catch (_: Exception) {
            false
        }

        fun send(d: ByteArray) {
            try {
                sock?.send(DatagramPacket(d, d.size))
                conn.up.addAndGet(d.size.toLong())
                conn.last = System.currentTimeMillis()
            } catch (_: Exception) {
                close()
            }
        }

        private fun recvLoop(s: DatagramSocket) {
            if (!conn.hidden) resolveApp(conn, 17, clientIp, srcPort, dstIp, dstPort)
            val rb = ByteArray(65535)
            val p = DatagramPacket(rb, rb.size)
            try {
                while (!closed) {
                    p.length = rb.size
                    s.receive(p)
                    val n = p.length
                    conn.down.addAndGet(n.toLong())
                    conn.last = System.currentTimeMillis()
                    if (dstPort == 53) Pkt.parseDns(rb, 0, n)
                    writeTun(Pkt.buildUdp(dstIp, clientIp, dstPort, srcPort, rb, 0, n))
                }
            } catch (_: Exception) {
            }
            close()
        }

        fun close() {
            if (closed) return
            closed = true
            try {
                sock?.close()
            } catch (_: Exception) {
            }
            udp.remove(key)
            conn.closed = true
        }
    }
}
