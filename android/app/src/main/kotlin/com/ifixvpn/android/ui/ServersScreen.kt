package com.ifixvpn.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ifixvpn.android.core.Phase

@Composable
fun ServersScreen(
    state: UiState,
    phase: Phase,
    onSelect: (Int) -> Unit,
    onFavorite: (Int) -> Unit,
    onPingAll: () -> Unit,
    onAutoBest: () -> Unit,
    onAddCustom: (String) -> Unit,
    onRemoveCustom: () -> Unit,
) {
    val c = Ix.c
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableIntStateOf(0) }   // 0 all, 1 fastest, 2 favorites
    val idle = phase == Phase.IDLE || phase == Phase.ERROR

    LaunchedEffect(state.servers.size) { if (state.servers.isNotEmpty() && state.pings.isEmpty()) onPingAll() }

    val shown = state.servers
        .filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }
        .filter { filter != 2 || it.id in state.favorites }
        .let { list ->
            if (filter == 1) list.filter { (state.pings[it.id] ?: -1) > 0 }.sortedBy { state.pings[it.id] }
            else list.sortedWith(compareByDescending<com.ifixvpn.android.data.ServerItem> { it.id in state.favorites }.thenBy { it.name })
        }

    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("سرورها", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = c.text, modifier = Modifier.weight(1f))
            IconButton(onClick = onPingAll, enabled = !state.pinging) { Icon(Icons.Rounded.Refresh, "سنجش دوباره", tint = c.muted) }
        }
        Spacer(Modifier.height(8.dp))

        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("جستجوی سرور") }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = c.primary, unfocusedBorderColor = c.border,
                focusedContainerColor = c.surface, unfocusedContainerColor = c.surface,
                focusedTextColor = c.text, unfocusedTextColor = c.text, cursorColor = c.primary,
                focusedLeadingIconColor = c.muted, unfocusedLeadingIconColor = c.muted,
                focusedPlaceholderColor = c.muted, unfocusedPlaceholderColor = c.muted,
            ),
        )
        Spacer(Modifier.height(10.dp))
        SegmentedChoice(listOf("همه", "سریع‌ترین", "مورد علاقه"), filter) { filter = it }
        Spacer(Modifier.height(10.dp))
        IxButton(
            if (state.pinging) "در حال سنجش…" else "انتخاب خودکار بهترین سرور",
            onClick = onAutoBest, enabled = idle && state.servers.isNotEmpty(), busy = false, icon = Icons.Rounded.Bolt,
        )
        if (!idle) Text("برای تغییر سرور ابتدا اتصال را قطع کنید", color = c.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))

        // Custom single share-link
        var customDraft by rememberSaveable { mutableStateOf("") }
        Spacer(Modifier.height(12.dp))
        Text("کانفیگ سفارشی (تکی)", color = c.muted, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        OutlinedTextField(
            value = customDraft,
            onValueChange = { customDraft = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            enabled = idle,
            label = { Text("vless:// یا vmess:// یا trojan://") },
            shape = RoundedCornerShape(14.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = c.primary, unfocusedBorderColor = c.border,
                focusedContainerColor = c.surface, unfocusedContainerColor = c.surface,
                focusedTextColor = c.text, unfocusedTextColor = c.text,
                focusedLabelColor = c.primary, unfocusedLabelColor = c.muted,
                cursorColor = c.primary,
            ),
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            IxButton("افزودن لینک", onClick = { onAddCustom(customDraft); customDraft = "" }, busy = false, modifier = Modifier.weight(1f))
            if (state.servers.any { it.id == -100 }) {
                IxGhostButton("حذف سفارشی", onClick = onRemoveCustom)
            }
        }

        if (shown.isEmpty()) {
            Box(Modifier.fillMaxWidth().padding(top = 40.dp), contentAlignment = Alignment.Center) {
                Text(
                    if (state.servers.isEmpty()) (if (state.busy) "در حال دریافت سرورها…" else "سروری موجود نیست") else "موردی پیدا نشد",
                    color = c.muted,
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(shown, key = { it.id }) { s ->
                    val on = s.id == state.selectedId
                    val shape = RoundedCornerShape(14.dp)
                    Row(
                        Modifier.fillMaxWidth().clip(shape)
                            .background(if (on) c.primary.copy(alpha = 0.10f) else c.surface)
                            .border(1.dp, if (on) c.primary else c.border, shape)
                            .clickable(enabled = idle) { onSelect(s.id) }
                            .padding(start = 4.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { onFavorite(s.id) }) {
                            val fav = s.id in state.favorites
                            Icon(if (fav) Icons.Rounded.Star else Icons.Rounded.StarBorder, if (fav) "حذف از مورد علاقه" else "افزودن به مورد علاقه", tint = if (fav) c.warn else c.muted)
                        }
                        Text(s.name, color = c.text, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        PingPill(state.pings[s.id])
                        if (on) { Spacer(Modifier.width(8.dp)); Icon(Icons.Rounded.Check, "انتخاب‌شده", tint = c.primary, modifier = Modifier.size(20.dp)) }
                    }
                }
            }
        }
    }
}
