package com.smartwifi.analyzer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp

private val hues = listOf(
    Color(0xFFFFD54F), Color(0xFFFF7043), Color(0xFF26C6DA), Color(0xFFB0BEC5), Color(0xFFEC6EDB),
    Color(0xFF7E57C2), Color(0xFFE91E63), Color(0xFF7986CB), Color(0xFF66BB6A), Color(0xFF42A5F5)
)

/** WiFi-analyzer style graph: every network is an arc on the channel axis, so overlaps are visible. */
@Composable
fun ChannelGraph(nets: List<WifiNet>, is24: Boolean, myBssid: String?, modifier: Modifier = Modifier) {
    val list = nets.filter { if (is24) it.band == "2.4 GHz" else it.band == "5 GHz" }
    val grid = Line
    val txt = Muted
    val ink = Ink
    Canvas(modifier.fillMaxWidth().height(260.dp)) {
        val left = 34.dp.toPx()
        val bottom = size.height - 22.dp.toPx()
        val top = 8.dp.toPx()
        val right = size.width - 6.dp.toPx()
        val fMin = if (is24) 2397f else 5160f
        val fMax = if (is24) 2493f else 5840f
        fun x(f: Float) = left + (f - fMin) / (fMax - fMin) * (right - left)
        fun y(dbm: Int) = bottom - ((dbm.coerceIn(-100, -30) + 100) / 70f) * (bottom - top)
        val tp = android.graphics.Paint().apply {
            isAntiAlias = true; textSize = 10.dp.toPx(); color = txt.hashCode()
        }
        tp.color = android.graphics.Color.argb((txt.alpha * 255).toInt(), (txt.red * 255).toInt(), (txt.green * 255).toInt(), (txt.blue * 255).toInt())
        // horizontal grid
        for (d in listOf(-90, -80, -70, -60, -50, -40, -30)) {
            drawLine(grid, Offset(left, y(d)), Offset(right, y(d)), 1f)
            drawIntoCanvas { it.nativeCanvas.drawText("$d", 2.dp.toPx(), y(d) + 4.dp.toPx(), tp) }
        }
        // channel ticks
        val chs = if (is24) (1..14).toList() else listOf(36, 40, 44, 48, 52, 56, 60, 64, 100, 104, 108, 112, 116, 120, 124, 128, 132, 136, 140, 149, 153, 157, 161, 165)
        tp.textAlign = android.graphics.Paint.Align.CENTER
        chs.forEachIndexed { i, ch ->
            val f = if (is24) (if (ch == 14) 2484f else 2407f + 5 * ch) else 5000f + 5 * ch
            if (f < fMin || f > fMax) return@forEachIndexed
            if (is24 || i % 2 == 0) drawIntoCanvas { it.nativeCanvas.drawText("$ch", x(f), size.height - 6.dp.toPx(), tp) }
            drawLine(grid.copy(alpha = 0.5f), Offset(x(f), bottom), Offset(x(f), bottom + 4.dp.toPx()), 1f)
        }
        // arcs, weakest first so strong ones stay on top
        list.sortedBy { it.level }.forEachIndexed { idx, n ->
            val w = (n.width.takeWhile { it.isDigit() }.toIntOrNull() ?: 20).coerceAtLeast(20)
            val half = if (is24) (if (w <= 20) 11f else w / 2f) else w / 2f
            val c = n.freq.toFloat()
            val col = hues[(n.bssid.hashCode() and 0x7fffffff) % hues.size]
            val mine = n.bssid == myBssid
            val x0 = x(c - half); val x1 = x(c + half); val xm = x(c)
            val yt = y(n.level)
            val p = Path().apply {
                moveTo(x0, bottom)
                quadraticBezierTo(xm, yt - (bottom - yt), x1, bottom) // control point doubles the height → apex at yt
            }
            val fill = Path().apply { addPath(p); close() }
            drawPath(fill, col.copy(alpha = if (mine) 0.38f else 0.2f))
            drawPath(p, col, style = Stroke(if (mine) 3.dp.toPx() else 1.6.dp.toPx()))
            val lp = android.graphics.Paint().apply {
                isAntiAlias = true; textSize = 10.dp.toPx(); textAlign = android.graphics.Paint.Align.CENTER
                color = android.graphics.Color.argb(255, (col.red * 255).toInt(), (col.green * 255).toInt(), (col.blue * 255).toInt())
                isFakeBoldText = mine
            }
            val label = (if (mine) "★ " else "") + n.ssid.ifEmpty { "hidden" }.take(14)
            drawIntoCanvas { it.nativeCanvas.drawText(label, xm, yt - 4.dp.toPx() - (idx % 2) * 0f, lp) }
        }
        drawLine(grid, Offset(left, bottom), Offset(right, bottom), 2f)
    }
}

/** Networks that overlap `n` (same or neighbouring channel). */
fun overlapping(n: WifiNet, all: List<WifiNet>): List<WifiNet> {
    val w1 = (n.width.takeWhile { it.isDigit() }.toIntOrNull() ?: 20).coerceAtLeast(20)
    return all.filter {
        it.bssid != n.bssid && it.band == n.band && run {
            val w2 = (it.width.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 20).coerceAtLeast(20)
            val need = if (n.band == "2.4 GHz") maxOf(22f, (w1 + w2) / 2f) else (w1 + w2) / 2f
            kotlin.math.abs(it.freq - n.freq) < need
        }
    }
}
