package com.smartwifi.analyzer

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

internal val Bg = Color(0xFFF1F4F9)
internal val Blue = Color(0xFF2F6BFF)
internal val Ink = Color(0xFF1B2433)
internal val Muted = Color(0xFF7A8699)
internal val Green = Color(0xFF1E9E5A)
internal val Amber = Color(0xFFE59A00)
internal val Red = Color(0xFFD63B3B)
internal val Line = Color(0xFFE6EAF2)

internal fun qColor(q: Int) = when {
    q >= 60 -> Green
    q >= 40 -> Amber
    else -> Red
}

internal fun dbmColor(dbm: Int) = qColor(qualityPct(dbm))

internal fun pingColor(v: Double?) = when {
    v == null -> Red
    v > 120 -> Red
    v > 60 -> Amber
    else -> Green
}

internal fun ms(v: Double?) = if (v == null) "-" else String.format(Locale.US, "%.0f", v)
internal fun f1(v: Double?) = if (v == null) "-" else String.format(Locale.US, "%.1f", v)

// ------------------------------------------------------------------ icons

private fun icon(name: String, path: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        .addPath(
            PathParser().parsePathString(path).toNodes(),
            pathFillType = PathFillType.EvenOdd,
            fill = SolidColor(Color.Black)
        ).build()

internal object Icons2 {
    val home by lazy { icon("home", "M10,20v-6h4v6h5v-8h3L12,3 2,12h3v8z") }
    val wifi by lazy {
        icon(
            "wifi",
            "M1,9l2,2c4.97,-4.97 13.03,-4.97 18,0l2,-2C16.93,2.93 7.08,2.93 1,9zM9,17l3,3 3,-3c-1.65,-1.66 -4.34,-1.66 -6,0zM5,13l2,2c2.76,-2.76 7.24,-2.76 10,0l2,-2C15.14,9.14 8.87,9.14 5,13z"
        )
    }
    val nearby by lazy {
        icon(
            "nearby",
            "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM12,4c4.41,0 8,3.59 8,8s-3.59,8 -8,8 -8,-3.59 -8,-8 3.59,-8 8,-8zM12,6c-3.31,0 -6,2.69 -6,6s2.69,6 6,6 6,-2.69 6,-6 -2.69,-6 -6,-6zM12,8c2.21,0 4,1.79 4,4s-1.79,4 -4,4 -4,-1.79 -4,-4 1.79,-4 4,-4zM12,10a2,2 0 1,0 0.01,0z"
        )
    }
    val tracker by lazy {
        icon("tracker", "M16,17.01V10h-2v7.01h-3L15,21l4,-3.99h-3zM9,3L5,6.99h3V14h2V6.99h3L9,3z")
    }
    val pin by lazy {
        icon(
            "pin",
            "M12,2C8.13,2 5,5.13 5,9c0,5.25 7,13 7,13s7,-7.75 7,-13c0,-3.87 -3.13,-7 -7,-7zM12,11.5c-1.38,0 -2.5,-1.12 -2.5,-2.5s1.12,-2.5 2.5,-2.5 2.5,1.12 2.5,2.5 -1.12,2.5 -2.5,2.5z"
        )
    }
}

// ------------------------------------------------------------------ layout pieces

@Composable
internal fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(Modifier.padding(14.dp), content = content)
    }
}

@Composable
internal fun BigButton(text: String, enabled: Boolean = true, outlined: Boolean = false, onClick: () -> Unit) {
    val m = Modifier.fillMaxWidth().height(52.dp)
    if (outlined) {
        OutlinedButton(onClick, m, enabled = enabled, shape = RoundedCornerShape(14.dp)) {
            Text(text, fontWeight = FontWeight.SemiBold)
        }
    } else {
        Button(
            onClick, m, enabled = enabled, shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Blue)
        ) { Text(text, fontWeight = FontWeight.SemiBold, fontSize = 16.sp) }
    }
}

@Composable
internal fun Heading(text: String, sub: String? = null) {
    Column(Modifier.padding(top = 8.dp, bottom = 2.dp)) {
        Text(text, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Ink)
        if (sub != null) Text(sub, fontSize = 13.sp, color = Muted)
    }
}

@Composable
internal fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .background(if (selected) Blue else Color(0xFFE3E8F1), RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (selected) Color.White else Ink)
    }
}

@Composable
internal fun UnderTabs(titles: List<String>, sel: Int, onSel: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        titles.forEachIndexed { i, t ->
            Column(
                Modifier.weight(1f).clickable { onSel(i) },
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    t,
                    fontWeight = if (sel == i) FontWeight.Bold else FontWeight.Medium,
                    color = if (sel == i) Ink else Muted,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
                Box(Modifier.fillMaxWidth().height(2.dp).background(if (sel == i) Ink else Line))
            }
        }
    }
}

@Composable
internal fun EmptyState(title: String, text: String) {
    Column(
        Modifier.fillMaxWidth().padding(top = 60.dp, start = 24.dp, end = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.size(64.dp).background(Color(0xFFE6EAF2), RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
            Icon(Icons2.nearby, null, tint = Muted, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ink)
        Spacer(Modifier.height(6.dp))
        Text(text, fontSize = 14.sp, color = Muted, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

private val navItems = listOf("Home", "Wi-Fi", "NearBy", "Tracker", "ISP")

@Composable
internal fun FloatingNav(sel: Int, onSel: (Int) -> Unit, modifier: Modifier = Modifier) {
    val icons = listOf(Icons2.home, Icons2.wifi, Icons2.nearby, Icons2.tracker, Icons2.pin)
    Card(
        modifier.padding(horizontal = 16.dp, vertical = 10.dp).fillMaxWidth(),
        shape = RoundedCornerShape(30.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 10.dp)
    ) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) {
            navItems.forEachIndexed { i, label ->
                val c = if (sel == i) Blue else Muted
                Column(
                    Modifier.weight(1f).clickable { onSel(i) }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(icons[i], label, tint = c, modifier = Modifier.size(24.dp))
                    Text(label, fontSize = 10.sp, color = c, fontWeight = if (sel == i) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ charts

@Composable
internal fun Gauge(pct: Int, color: Color, label: String, modifier: Modifier = Modifier, diameter: Int = 68, fontSp: Int = 15) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(diameter.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val sw = (diameter / 10f).dp.toPx()
                val inset = sw / 2
                val arc = Size(size.width - sw, size.height - sw)
                drawArc(Line, -90f, 360f, false, Offset(inset, inset), arc, style = Stroke(sw))
                drawArc(color, -90f, 360f * pct / 100f, false, Offset(inset, inset), arc, style = Stroke(sw, cap = StrokeCap.Round))
            }
            Text("$pct%", fontWeight = FontWeight.Bold, fontSize = fontSp.sp, color = Ink)
        }
        Text(label, fontSize = 12.sp, color = Muted)
    }
}

@Composable
internal fun MiniSpark(h: List<Double?>, modifier: Modifier = Modifier, color: Color = Green) {
    Canvas(modifier) {
        val vals = h.filterNotNull()
        if (vals.isEmpty()) return@Canvas
        val mx = vals.max()
        val mn = vals.min()
        val span = (mx - mn).coerceAtLeast(5.0)
        val step = size.width / 39f
        val off = 40 - h.size
        var px = 0f
        var py = 0f
        var has = false
        h.forEachIndexed { i, v ->
            val x = (off + i) * step
            if (v == null) {
                drawCircle(Red, 2.dp.toPx(), Offset(x, size.height - 3.dp.toPx()))
                has = false
            } else {
                val y = size.height - ((v - mn) / span).toFloat() * size.height * 0.7f - size.height * 0.15f
                if (has) drawLine(color, Offset(px, py), Offset(x, y), 1.8.dp.toPx())
                px = x
                py = y
                has = true
            }
        }
    }
}

@Composable
internal fun Dot(color: Color, size: Int = 8) {
    Box(Modifier.size(size.dp).background(color, CircleShape))
}

@Composable
internal fun HSpace(w: Int) {
    Spacer(Modifier.width(w.dp))
}

internal fun Modifier.dividerBelow(): Modifier = this
