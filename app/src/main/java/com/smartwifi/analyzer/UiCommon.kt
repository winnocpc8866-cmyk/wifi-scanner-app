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

internal val Bg: Color get() = if (Palette.dark) Color(0xFF070B14) else Color(0xFFF1F5FD)
internal val CardBg: Color get() = if (Palette.dark) Color(0xFF0F1624) else Color(0xFFFFFFFF)
internal val Chip: Color get() = if (Palette.dark) Color(0xFF18223A) else Color(0xFFE6EDFB)
internal val Blue: Color get() = if (Palette.dark) Color(0xFF4C8DFF) else Color(0xFF1E6BFF)
internal val Violet: Color get() = if (Palette.dark) Color(0xFF3DD5F3) else Color(0xFF00B4D8)
internal val Ink: Color get() = if (Palette.dark) Color(0xFFE8EDF5) else Color(0xFF0A1330)
internal val Muted: Color get() = if (Palette.dark) Color(0xFF93A0B4) else Color(0xFF64748B)
internal val Green: Color get() = if (Palette.dark) Color(0xFF3DD68C) else Color(0xFF16A265)
internal val Amber: Color get() = if (Palette.dark) Color(0xFFFFB84D) else Color(0xFFE59A00)
internal val Red: Color get() = if (Palette.dark) Color(0xFFFF6B6B) else Color(0xFFD63B3B)
internal val Line: Color get() = if (Palette.dark) Color(0xFF243044) else Color(0xFFE2E8F0)
internal val Accent: Color get() = if (Palette.dark) Color(0xFFFF9340) else Color(0xFFFF7A1A)
internal val Tint: Color get() = if (Palette.dark) Color(0xFF16284D) else Color(0xFFE3EDFF)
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
    val wifi by lazy { icon("wifi", "M3,20h3.5v-5H3v5zM8.25,20h3.5v-9h-3.5v9zM13.5,20h3.5V7h-3.5v13zM18.75,20h3.5V3h-3.5v17z") }
    val nearby by lazy { icon("nearby", "M7.76,16.24C6.67,15.16 6,13.66 6,12s0.67,-3.16 1.76,-4.24l1.42,1.42C8.45,9.9 8,10.9 8,12c0,1.1 0.45,2.1 1.17,2.83L7.76,16.24zM16.24,16.24l-1.42,-1.42C15.55,14.1 16,13.1 16,12c0,-1.1 -0.45,-2.1 -1.17,-2.83l1.42,-1.42C17.33,8.84 18,10.34 18,12S17.33,15.16 16.24,16.24zM12,10c-1.1,0 -2,0.9 -2,2s0.9,2 2,2 2,-0.9 2,-2S13.1,10 12,10zM20,12c0,2.21 -0.9,4.21 -2.35,5.65l1.42,1.42C20.88,17.26 22,14.76 22,12s-1.12,-5.26 -2.93,-7.07l-1.42,1.42C19.1,7.79 20,9.79 20,12zM6.35,6.35L4.93,4.93C3.12,6.74 2,9.24 2,12s1.12,5.26 2.93,7.07l1.42,-1.42C4.9,16.21 4,14.21 4,12S4.9,7.79 6.35,6.35z") }
    val tracker by lazy { icon("tracker", "M16,17.01V10h-2v7.01h-3L15,21l4,-3.99h-3zM9,3L5,6.99h3V14h2V6.99h3L9,3z") }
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
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = CardBg),
        border = BorderStroke(1.dp, Line),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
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
        Text(text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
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
    Row(
        modifier.fillMaxWidth().background(CardBg).padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        navItems.forEachIndexed { i, label ->
            val on = sel == i
            Row(
                Modifier.clip(RoundedCornerShape(22.dp))
                    .background(if (on) Grad else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent)))
                    .clickable { onSel(i) }
                    .padding(horizontal = if (on) 14.dp else 10.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icons[i], label, tint = if (on) Color.White else Muted, modifier = Modifier.size(22.dp))
                if (on) Text("  $label", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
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
