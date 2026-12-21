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
import androidx.compose.ui.draw.clip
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
import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush

internal object Palette {
    var mode by mutableIntStateOf(0) // 0 system, 1 light, 2 dark
    var sysDark by mutableStateOf(false)
    val dark: Boolean get() = if (mode == 0) sysDark else mode == 2

    fun load(ctx: Context) {
        mode = ctx.getSharedPreferences("smartwifi", Context.MODE_PRIVATE).getInt("theme", 0)
    }

    fun set(ctx: Context, m: Int) {
        mode = m
        ctx.getSharedPreferences("smartwifi", Context.MODE_PRIVATE).edit().putInt("theme", m).apply()
    }
}

internal val Bg: Color get() = if (Palette.dark) Color(0xFF0B0F17) else Color(0xFFF4F6FB)
internal val CardBg: Color get() = if (Palette.dark) Color(0xFF151B26) else Color(0xFFFFFFFF)
internal val Chip: Color get() = if (Palette.dark) Color(0xFF1E2735) else Color(0xFFEAEFF7)
internal val Blue: Color get() = if (Palette.dark) Color(0xFF6C8CFF) else Color(0xFF4F7CFF)
internal val Violet: Color get() = if (Palette.dark) Color(0xFF9B82FF) else Color(0xFF7C5CFF)
internal val Ink: Color get() = if (Palette.dark) Color(0xFFE8EDF5) else Color(0xFF0F172A)
internal val Muted: Color get() = if (Palette.dark) Color(0xFF93A0B4) else Color(0xFF64748B)
internal val Green: Color get() = if (Palette.dark) Color(0xFF3DD68C) else Color(0xFF16A265)
internal val Amber: Color get() = if (Palette.dark) Color(0xFFFFB84D) else Color(0xFFE59A00)
internal val Red: Color get() = if (Palette.dark) Color(0xFFFF6B6B) else Color(0xFFD63B3B)
internal val Line: Color get() = if (Palette.dark) Color(0xFF243044) else Color(0xFFE2E8F0)
internal val Tint: Color get() = if (Palette.dark) Color(0xFF1B2540) else Color(0xFFEAF0FF)
internal val Grad: Brush get() = Brush.horizontalGradient(listOf(Blue, Violet))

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
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = CardBg),
        border = BorderStroke(1.dp, Line),
        elevation = CardDefaults.cardElevation(defaultElevation = if (Palette.dark) 0.dp else 2.dp)
    ) {
        Column(Modifier.padding(16.dp), content = content)
    }
}

@Composable
internal fun BigButton(text: String, enabled: Boolean = true, outlined: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val m = Modifier.fillMaxWidth().height(54.dp)
    if (outlined) {
        OutlinedButton(
            onClick, m, enabled = enabled, shape = shape,
            border = BorderStroke(1.dp, Line),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Ink)
        ) { Text(text, fontWeight = FontWeight.SemiBold) }
    } else {
        Box(
            m.clip(shape)
                .background(if (enabled) Grad else Brush.horizontalGradient(listOf(Chip, Chip)))
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Text(text, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = if (enabled) Color.White else Muted)
        }
    }
}

@Composable
internal fun Heading(text: String, sub: String? = null) {
    Column(Modifier.padding(top = 8.dp, bottom = 2.dp)) {
        Text(text, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
        if (sub != null) Text(sub, fontSize = 13.sp, color = Muted)
    }
}

@Composable
internal fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .background(if (selected) Blue else Chip, RoundedCornerShape(22.dp))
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
        Box(Modifier.size(64.dp).background(Chip, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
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
        shape = RoundedCornerShape(32.dp),
        colors = CardDefaults.cardColors(containerColor = CardBg),
        border = BorderStroke(1.dp, Line),
        elevation = CardDefaults.cardElevation(defaultElevation = if (Palette.dark) 0.dp else 12.dp)
    ) {
        Row(Modifier.padding(horizontal = 6.dp, vertical = 8.dp)) {
            navItems.forEachIndexed { i, label ->
                val on = sel == i
                val c = if (on) Blue else Muted
                Column(
                    Modifier.weight(1f).clickable { onSel(i) }.padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier.clip(RoundedCornerShape(16.dp))
                            .background(if (on) Tint else Color.Transparent)
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                    ) { Icon(icons[i], label, tint = c, modifier = Modifier.size(22.dp)) }
                    Text(label, fontSize = 10.sp, color = c, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
                }
            }
        }
    }
}

// ------------------------------------------------------------------ charts

@Composable
internal fun Gauge(pct: Int, color: Color, label: String, modifier: Modifier = Modifier, diameter: Int = 68, fontSp: Int = 15) {
    val anim by animateFloatAsState(pct.coerceIn(0, 100) / 100f, tween(700), label = "g")
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(diameter.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val sw = (diameter / 10f).dp.toPx()
                val inset = sw / 2
                val arc = Size(size.width - sw, size.height - sw)
                drawArc(Line, -90f, 360f, false, Offset(inset, inset), arc, style = Stroke(sw))
                drawArc(color, -90f, 360f * anim, false, Offset(inset, inset), arc, style = Stroke(sw, cap = StrokeCap.Round))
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
