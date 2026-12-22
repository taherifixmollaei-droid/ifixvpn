package com.ifixvpn.android.ui

import android.content.Intent
import android.provider.Settings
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.Logout
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.ifixvpn.android.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class AppEntry(val pkg: String, val label: String)

@Composable
fun SettingsScreen(
    state: UiState,
    onRenew: () -> Unit,
    onSupport: () -> Unit,
    onTheme: (ThemeMode) -> Unit,
    onTrafficStyle: (Int) -> Unit,
    onAnimSpeed: (Float) -> Unit,
    onKillSwitch: (Boolean) -> Unit,
    onAutoConnect: (Boolean) -> Unit,
    onAutoReconnect: (Boolean) -> Unit,
    onSplitApps: (Set<String>) -> Unit,
    onLogout: () -> Unit,
) {
    val c = Ix.c
    var confirmLogout by remember { mutableStateOf(false) }
    var showApps by remember { mutableStateOf(false) }
    val ctx = LocalContext.current

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 12.dp)) {
        Text("تنظیمات", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = c.text)

        SectionTitle("لایسنس")
        IxCard {
            Text(state.maskedKey.ifEmpty { "—" }, color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Spacer(Modifier.height(10.dp))
            InfoRow("انقضا", if (state.expiresAt.isBlank()) "بدون انقضا" else Expiry.jalali(state.expiresAt).ifEmpty { state.expiresAt.take(10) })
            InfoRow("روز باقی‌مانده", state.daysLeft?.let { "${it.fa()} روز" } ?: "—")
            InfoRow("دستگاه‌ها", if (state.maxDevices > 0) "${state.devicesUsed.fa()} از ${state.maxDevices.fa()}" else "—")
            Spacer(Modifier.height(12.dp))
            IxButton("تمدید لایسنس", onClick = onRenew, icon = Icons.Rounded.ShoppingCart)
        }

        SectionTitle("اتصال")
        IxCard {
            SwitchRow("قطع‌کن اضطراری (Kill Switch)", "اگر اتصال ناگهان قطع شد، اینترنت مسدود بماند تا IP واقعی شما فاش نشود", state.killSwitch, onKillSwitch)
            SwitchRow("اتصال خودکار", "هنگام باز کردن برنامه و روشن شدن گوشی، به سرور انتخابی وصل شود", state.autoConnect, onAutoConnect)
            SwitchRow("اتصال مجدد خودکار", "در صورت قطع ناگهانی، خودکار دوباره وصل شود و اگر سرور پاسخ نداد به سرور بعدی برود", state.autoReconnect, onAutoReconnect)
            Row(Modifier.fillMaxWidth().clickable { showApps = true }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("برنامه‌های خارج از VPN", color = c.text, fontWeight = FontWeight.Medium, fontSize = 15.sp)
                    Text(
                        if (state.splitApps.isEmpty()) "همه برنامه‌ها از VPN عبور می‌کنند" else "${state.splitApps.size.fa()} برنامه مستقیم متصل می‌شوند (از اتصال بعدی اعمال می‌شود)",
                        color = c.muted, fontSize = 12.sp, lineHeight = 18.sp,
                    )
                }
                Icon(Icons.Rounded.ChevronLeft, null, tint = c.muted)
            }
        }

        SectionTitle("ظاهر")
        SegmentedChoice(listOf("سیستم", "روشن", "تیره"), ThemeMode.entries.indexOf(state.themeMode)) { onTheme(ThemeMode.entries[it]) }

        SectionTitle("حفاظت پیشرفته")
        IxCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Security, null, tint = c.primary)
                Spacer(Modifier.width(10.dp))
                Text("VPN همیشه فعال (Always-on)", color = c.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "برای حفاظت کامل حتی وقتی برنامه بسته می‌شود یا گوشی ری‌استارت می‌شود، در تنظیمات اندروید گزینه «VPN همیشه فعال» و «مسدودسازی اتصال بدون VPN» را روشن کنید.",
                color = c.muted, fontSize = 12.sp, lineHeight = 18.sp,
            )
            Spacer(Modifier.height(12.dp))
            IxGhostButton(
                "باز کردن تنظیمات VPN اندروید",
                onClick = { try { ctx.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) } catch (_: Exception) { } },
                icon = Icons.Rounded.Security,
            )
        }

        SectionTitle("پشتیبانی و درباره")
        IxCard {
            if (state.supportUrl.isNotBlank()) {
                IxGhostButton("ارتباط با پشتیبانی", onClick = onSupport, icon = Icons.Rounded.SupportAgent)
                Spacer(Modifier.height(12.dp))
            }
            InfoRow("نسخه برنامه", BuildConfig.VERSION_NAME.fa())
        }
        Spacer(Modifier.height(16.dp))
        Spacer(Modifier.height(12.dp))
        IxCard {
            Text("استایل کارت ترافیک", color = Ix.c.text, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            Text("۸ حالت نمایش سرعت و حجم", color = Ix.c.muted, fontSize = 12.sp)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (i in 0..7) {
                    val on = state.trafficStyle == i
                    Text(
                        "${i + 1}",
                        color = if (on) Ix.c.onPrimary else Ix.c.text,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (on) Ix.c.primary else Ix.c.surface2)
                            .clickable { onTrafficStyle(i) }
                            .padding(vertical = 10.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("سرعت انیمیشن", color = Ix.c.text, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0.7f to "آرام", 1f to "عادی", 1.6f to "سریع").forEach { (sp, label) ->
                    val on = kotlin.math.abs(state.animSpeed - sp) < 0.05f
                    Text(
                        label,
                        color = if (on) Ix.c.onPrimary else Ix.c.text,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (on) Ix.c.primary else Ix.c.surface2)
                            .clickable { onAnimSpeed(sp) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        IxGhostButton("خروج از لایسنس", onClick = { confirmLogout = true }, icon = Icons.Rounded.Logout, danger = true)
        Spacer(Modifier.height(24.dp))
    }

    if (confirmLogout) {
        AlertDialog(
            onDismissRequest = { confirmLogout = false },
            containerColor = c.surface, titleContentColor = c.text, textContentColor = c.muted,
            title = { Text("خروج از لایسنس؟") },
            text = { Text("اتصال قطع می‌شود و برای استفاده دوباره باید کد لایسنس را وارد کنید.") },
            confirmButton = { TextButton(onClick = { confirmLogout = false; onLogout() }) { Text("خروج", color = c.error) } },
            dismissButton = { TextButton(onClick = { confirmLogout = false }) { Text("انصراف", color = c.muted) } },
        )
    }
    if (showApps) SplitDialog(state.splitApps, onDismiss = { showApps = false }, onSave = { onSplitApps(it); showApps = false })
}

@Composable
private fun InfoRow(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(k, color = Ix.c.muted, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(v, color = Ix.c.text, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Suppress("DEPRECATION")
@Composable
private fun SplitDialog(initial: Set<String>, onDismiss: () -> Unit, onSave: (Set<String>) -> Unit) {
    val c = Ix.c
    val ctx = LocalContext.current
    var apps by remember { mutableStateOf<List<AppEntry>?>(null) }
    var chosen by remember { mutableStateOf(initial) }
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.Default) {
            val pm = ctx.packageManager
            val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            pm.queryIntentActivities(i, 0)
                .map { AppEntry(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
                .filter { it.pkg != ctx.packageName }
                .distinctBy { it.pkg }
                .sortedBy { it.label.lowercase() }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().clip16().padding(16.dp)) {
            Text("برنامه‌های خارج از VPN", color = c.text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text("برنامه‌های انتخاب‌شده مستقیم و بدون VPN به اینترنت وصل می‌شوند.", color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp))
            OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), placeholder = { Text("جستجو") })
            Spacer(Modifier.height(8.dp))
            val list = apps
            if (list == null) {
                Box(Modifier.fillMaxWidth().height(120.dp), contentAlignment = Alignment.Center) { Text("در حال بارگذاری…", color = c.muted) }
            } else {
                LazyColumn(Modifier.heightIn(max = 380.dp)) {
                    items(list.filter { query.isBlank() || it.label.contains(query.trim(), true) }, key = { it.pkg }) { a ->
                        Row(
                            Modifier.fillMaxWidth().clickable { chosen = if (a.pkg in chosen) chosen - a.pkg else chosen + a.pkg },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = a.pkg in chosen, onCheckedChange = { chosen = if (it) chosen + a.pkg else chosen - a.pkg },
                                colors = CheckboxDefaults.colors(checkedColor = c.primary, uncheckedColor = c.muted, checkmarkColor = c.onPrimary),
                            )
                            Text(a.label, color = c.text, fontSize = 14.sp, maxLines = 1)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("انصراف", color = c.muted) }
                TextButton(onClick = { onSave(chosen) }) { Text("ذخیره", color = c.primary) }
            }
        }
    }
}

@Composable
private fun Modifier.clip16(): Modifier =
    this.clip(RoundedCornerShape(18.dp)).background(Ix.c.surface)