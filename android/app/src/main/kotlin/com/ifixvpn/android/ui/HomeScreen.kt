package com.ifixvpn.android.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ifixvpn.android.core.Phase
import com.ifixvpn.android.core.Traffic
import com.ifixvpn.android.core.VpnStatus
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    state: UiState,
    vpn: VpnStatus,
    traffic: Traffic,
    trafficStyle: Int = 1,
    animSpeed: Float = 1f,
    onToggle: () -> Unit,
    onForceStop: () -> Unit,
    onOpenServers: () -> Unit,
    onSupport: () -> Unit,
    onRenew: () -> Unit,
    onUpdate: (String) -> Unit,
    onRefreshServers: () -> Unit = {},
) {
    val selected = state.servers.firstOrNull { it.id == state.selectedId }
    val c = Ix.c
    val accent = when (vpn.phase) {
        Phase.CONNECTED -> c.success          // green — connected
        Phase.CONNECTING -> c.primary         // electric blue + pulse
        Phase.ERROR -> c.error
        Phase.IDLE -> c.error.copy(alpha = 0.85f)  // soft red ring when off
    }
    val label = when (vpn.phase) {
        Phase.CONNECTED -> "متصل است"
        Phase.CONNECTING -> "در حال اتصال…"
        Phase.ERROR -> vpn.message.ifEmpty { "اتصال ناموفق بود" }
        Phase.IDLE -> "قطع است"
    }
    val locked = state.update?.mandatory == true

    // one tick per second drives the connection timer
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(vpn.phase) { while (vpn.phase == Phase.CONNECTED) { now = System.currentTimeMillis(); delay(1000) } }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Shield, null, tint = c.primary, modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(8.dp))
            Text("IFIXVPN", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.text, modifier = Modifier.weight(1f))
            IconButton(onClick = onSupport) { Icon(Icons.Rounded.SupportAgent, "پشتیبانی", tint = c.muted) }
        }

        Spacer(Modifier.height(8.dp))
        LicenseCard(state, onRenew)

        state.update?.let { u ->
            Spacer(Modifier.height(10.dp))
            IxCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        (if (u.mandatory) "به‌روزرسانی اجباری " else "نسخه جدید ") + u.version.fa(),
                        color = if (u.mandatory) c.error else c.primary, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(onClick = { onUpdate(u.downloadUrl) }) { Text("دانلود") }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        PowerButton(vpn.phase, accent, enabled = vpn.phase != Phase.CONNECTING && selected != null && !locked, onClick = onToggle)
        Spacer(Modifier.height(18.dp))
        Text(label, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = accent, textAlign = TextAlign.Center)
        Spacer(Modifier.height(4.dp))
        Text(
            if (vpn.phase == Phase.CONNECTED) formatDuration(now - vpn.since) else if (locked) "برای ادامه، برنامه را به‌روزرسانی کنید" else if (selected == null && !state.busy) "سروری موجود نیست" else "",
            color = c.text, fontSize = 22.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, modifier = Modifier.height(32.dp),
        )
        if (vpn.phase == Phase.ERROR) {
            OutlinedButton(onClick = onForceStop) { Text("قطع کامل و آزاد کردن اینترنت", color = c.muted, fontSize = 12.sp) }
        }

        Spacer(Modifier.height(16.dp))
        val connected = vpn.phase == Phase.CONNECTED
        if (connected) {
            TrafficHub(
                traffic = traffic,
                style = trafficStyle,
                animSpeed = animSpeed,
                connected = true,
                onRefreshServers = onRefreshServers,
            )
            Spacer(Modifier.height(10.dp))
            val ping = state.pings[state.selectedId]?.takeIf { it > 0 }
            if (ping != null) {
                Text("تأخیر سرور: ${ping.fa()} ms", color = c.muted, fontSize = 12.sp)
                Spacer(Modifier.height(8.dp))
            }
        }

        Spacer(Modifier.height(4.dp))
        IxCard(onClick = onOpenServers) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(c.surface2), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Dns, null, tint = c.primary)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("سرور انتخابی", color = c.muted, fontSize = 12.sp)
                    Text(selected?.name ?: if (state.busy) "در حال دریافت سرورها…" else "—", color = c.text, fontWeight = FontWeight.Medium)
                }
                Icon(Icons.Rounded.ChevronLeft, null, tint = c.muted)
            }
        }

        if (state.error.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(state.error, color = c.error, textAlign = TextAlign.Center, fontSize = 13.sp)
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun LicenseCard(state: UiState, onRenew: () -> Unit) {
    val c = Ix.c
    val left = state.daysLeft
    val expired = left != null && left < 0
    val low = left != null && left in 0..5
    val title = when {
        expired -> "اشتراک منقضی"
        low -> "اعتبار رو به اتمام"
        else -> "اشتراک فعال"
    }
    val daysText = when {
        left == null -> "بدون انقضا"
        expired -> "${(-left!!).fa()} روز پیش تمام شده"
        else -> "${left.fa()} روز مانده"
    }
    val total = state.totalDays.coerceAtLeast(1)
    val progress = when {
        left == null -> 1f
        expired -> 0f
        else -> (left.toFloat() / total).coerceIn(0f, 1f)
    }
    IxCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(
                when {
                    expired -> c.error
                    low -> c.warn
                    else -> c.success
                },
            )
            Spacer(Modifier.width(8.dp))
            Text(title, color = c.text, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(
                daysText,
                color = when {
                    expired -> c.error
                    low -> c.warn
                    else -> c.muted
                },
                fontSize = 13.sp,
            )
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(7.dp).clip(CircleShape),
            color = when {
                expired -> c.error
                low -> c.warn
                else -> c.primary
            },
            trackColor = c.surface2,
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("حجم: نامحدود", color = c.muted, fontSize = 12.sp)
            val devices = if (state.maxDevices > 0)
                "دستگاه ${state.devicesUsed.fa()}/${state.maxDevices.fa()}"
            else "دستگاه —"
            Text(devices, color = c.muted, fontSize = 12.sp)
        }
        if (low || expired) {
            Spacer(Modifier.height(10.dp))
            Text(
                if (expired) "برای ادامه استفاده تمدید کنید" else "به‌زودی تمام می‌شود — تمدید",
                color = c.primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.clickable(onClick = onRenew),
            )
        }
    }
}


@Composable
private fun StatCell(title: String, value: String, icon: ImageVector, modifier: Modifier) {
    val c = Ix.c
    IxCard(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = c.muted, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(title, color = c.muted, fontSize = 11.sp)
        }
        Spacer(Modifier.height(4.dp))
        Text(value, color = c.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun PowerButton(phase: Phase, accent: androidx.compose.ui.graphics.Color, enabled: Boolean, onClick: () -> Unit) {
    val c = Ix.c
    val t = rememberInfiniteTransition(label = "pulse")
    val pulse by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = LinearEasing), RepeatMode.Restart), label = "p")
    val animate = phase == Phase.CONNECTING
    Box(Modifier.size(220.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2, size.height / 2)
            val base = size.minDimension / 2
            val k = if (animate) pulse else 0f
            drawCircle(accent.copy(alpha = if (animate) 0.25f * (1 - k) else 0.18f), radius = base * (0.78f + 0.22f * k), center = center, style = Stroke(2.dp.toPx()))
            drawCircle(accent.copy(alpha = if (animate) 0.12f else 0.10f), radius = base * 0.9f, center = center, style = Stroke(1.dp.toPx()))
        }
        Box(
            Modifier.size(148.dp).clip(CircleShape).background(accent.copy(alpha = if (c.dark) 0.14f else 0.10f))
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) { drawCircle(accent, radius = size.minDimension / 2 - 2.dp.toPx(), style = Stroke(3.dp.toPx())) }
            Icon(Icons.Rounded.PowerSettingsNew, "اتصال", tint = accent, modifier = Modifier.size(60.dp))
        }
    }
}
