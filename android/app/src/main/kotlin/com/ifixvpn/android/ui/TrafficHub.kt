package com.ifixvpn.android.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ifixvpn.android.core.Traffic
import kotlin.math.min

/**
 * LIVE traffic monitor card with selectable visual styles (0..7).
 * style 0 classic · 1 neon gauge · 2 bars · 3 dual ring · 4 chips · 5 big nums · 6 glass · 7 pulse
 */
@Composable
fun TrafficHub(
    traffic: Traffic,
    style: Int,
    animSpeed: Float,
    connected: Boolean,
    onRefreshServers: (() -> Unit)? = null,
) {
    val c = Ix.c
    if (!connected) return
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    val duration = (900 / animSpeed.coerceIn(0.4f, 2.5f)).toInt().coerceIn(350, 2200)
    val pulse by rememberInfiniteTransition(label = "th").animateFloat(
        0f, 1f,
        infiniteRepeatable(tween(duration, easing = LinearEasing), RepeatMode.Restart),
        label = "p",
    )

    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                when (style) {
                    1, 3, 7 -> Brush.linearGradient(listOf(c.surface, c.surface2.copy(alpha = 0.9f)))
                    6 -> Brush.verticalGradient(listOf(c.surface.copy(alpha = 0.85f), c.surface2.copy(alpha = 0.7f)))
                    else -> Brush.verticalGradient(listOf(c.surface, c.surface))
                }
            )
            .border(1.dp, if (style == 1 || style == 7) c.primary.copy(alpha = 0.35f) else c.border, shape)
            .padding(14.dp)
    ) {
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Speed, null, tint = c.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Traffic Hub", color = c.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Spacer(Modifier.weight(1f))
                Text("زنده", color = c.success, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Box {
                    IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Rounded.MoreVert, "گزینه‌ها", tint = c.muted)
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(
                            text = { Text("تازه‌سازی سرورها") },
                            onClick = { menu = false; onRefreshServers?.invoke() },
                            enabled = onRefreshServers != null,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            when (style.coerceIn(0, 7)) {
                1 -> NeonGauges(traffic, pulse)
                2 -> BarStyle(traffic, pulse)
                3 -> DualRing(traffic, pulse)
                4 -> ChipStyle(traffic)
                5 -> BigNums(traffic)
                6 -> GlassStyle(traffic)
                7 -> PulseBars(traffic, pulse)
                else -> ClassicStyle(traffic)
            }
        }
    }
}

@Composable
private fun ClassicStyle(t: Traffic) {
    val c = Ix.c
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Stat(Modifier.weight(1f), "دانلود", formatSpeed(t.downBps), formatBytes(t.downTotal), c.success, Icons.Rounded.ArrowDownward)
        Stat(Modifier.weight(1f), "آپلود", formatSpeed(t.upBps), formatBytes(t.upTotal), c.primary, Icons.Rounded.ArrowUpward)
    }
}

@Composable
private fun Stat(mod: Modifier, title: String, speed: String, total: String, color: androidx.compose.ui.graphics.Color, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val c = Ix.c
    Column(
        mod.clip(RoundedCornerShape(14.dp)).background(c.surface2).border(1.dp, c.border, RoundedCornerShape(14.dp)).padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = color, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(title, color = c.muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text(speed, color = c.text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(total, color = c.muted, fontSize = 11.sp)
    }
}

@Composable
private fun NeonGauges(t: Traffic, pulse: Float) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        Gauge("↓", formatSpeed(t.downBps), t.downBps, Ix.c.success, pulse)
        Gauge("↑", formatSpeed(t.upBps), t.upBps, Ix.c.primary, pulse)
    }
    Spacer(Modifier.height(8.dp))
    Text("مجموع نشست: ${formatBytes(t.downTotal + t.upTotal)}", color = Ix.c.muted, fontSize = 11.sp)
}

@Composable
private fun Gauge(label: String, value: String, bps: Long, color: androidx.compose.ui.graphics.Color, pulse: Float) {
    val frac = min(1f, bps / 5_000_000f) // scale ~5 MBps full
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(88.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(88.dp)) {
                val stroke = 8.dp.toPx()
                val arc = Size(size.minDimension - stroke, size.minDimension - stroke)
                val topLeft = Offset(stroke / 2, stroke / 2)
                drawArc(color.copy(alpha = 0.15f), 135f, 270f, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Round))
                drawArc(color.copy(alpha = 0.85f + 0.15f * pulse), 135f, 270f * frac, false, topLeft, arc, style = Stroke(stroke, cap = StrokeCap.Round))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(label, color = color, fontSize = 12.sp)
                Text(value, color = Ix.c.text, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun BarStyle(t: Traffic, pulse: Float) {
    val c = Ix.c
    fun bar(v: Long) = min(1f, v / 4_000_000f)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("دانلود ${formatSpeed(t.downBps)} · ${formatBytes(t.downTotal)}", color = c.text, fontSize = 12.sp)
        Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(c.surface2)) {
            Box(Modifier.fillMaxWidth(bar(t.downBps) * (0.85f + 0.15f * pulse)).height(8.dp).background(c.success, CircleShape))
        }
        Text("آپلود ${formatSpeed(t.upBps)} · ${formatBytes(t.upTotal)}", color = c.text, fontSize = 12.sp)
        Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(c.surface2)) {
            Box(Modifier.fillMaxWidth(bar(t.upBps) * (0.85f + 0.15f * pulse)).height(8.dp).background(c.primary, CircleShape))
        }
    }
}

@Composable
private fun DualRing(t: Traffic, pulse: Float) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        Gauge("↓ DL", formatSpeed(t.downBps), t.downBps, Ix.c.success, pulse)
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(formatBytes(t.downTotal + t.upTotal), color = Ix.c.text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text("حجم نشست", color = Ix.c.muted, fontSize = 11.sp)
        }
        Gauge("↑ UL", formatSpeed(t.upBps), t.upBps, Ix.c.primary, pulse)
    }
}

@Composable
private fun ChipStyle(t: Traffic) {
    val c = Ix.c
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(
            "↓ ${formatSpeed(t.downBps)}" to c.success,
            "↑ ${formatSpeed(t.upBps)}" to c.primary,
            formatBytes(t.downTotal + t.upTotal) to c.muted,
        ).forEach { (label, color) ->
            Text(
                label,
                color = color,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(c.surface2)
                    .border(1.dp, c.border, RoundedCornerShape(999.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun BigNums(t: Traffic) {
    val c = Ix.c
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(formatSpeed(t.downBps), color = c.success, fontWeight = FontWeight.Black, fontSize = 22.sp)
            Text("دانلود", color = c.muted, fontSize = 12.sp)
            Text(formatBytes(t.downTotal), color = c.muted, fontSize = 11.sp)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(formatSpeed(t.upBps), color = c.primary, fontWeight = FontWeight.Black, fontSize = 22.sp)
            Text("آپلود", color = c.muted, fontSize = 12.sp)
            Text(formatBytes(t.upTotal), color = c.muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun GlassStyle(t: Traffic) {
    ClassicStyle(t)
}

@Composable
private fun PulseBars(t: Traffic, pulse: Float) {
    BarStyle(t, pulse)
}
