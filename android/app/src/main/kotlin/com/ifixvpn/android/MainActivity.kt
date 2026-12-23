package com.ifixvpn.android

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ifixvpn.android.core.IfixVpnService
import com.ifixvpn.android.core.Phase
import com.ifixvpn.android.core.VpnState
import com.ifixvpn.android.ui.AppViewModel
import com.ifixvpn.android.ui.HomeScreen
import com.ifixvpn.android.ui.IfixTheme
import com.ifixvpn.android.ui.Ix
import com.ifixvpn.android.ui.LicenseScreen
import com.ifixvpn.android.ui.ServersScreen
import com.ifixvpn.android.ui.SettingsScreen
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()
    private var pendingLink: String? = null
    private var autoTried = false

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setContent {
            val ui by vm.ui.collectAsStateWithLifecycle()
            IfixTheme(ui.themeMode) {
                Surface(Modifier.fillMaxSize().statusBarsPadding(), color = Ix.c.bg) { Root() }
            }
        }
    }

    private fun open(url: String) {
        val ok = listOf("https://", "http://", "tg://", "mailto:").any { url.startsWith(it) }
        if (!ok) return
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: ActivityNotFoundException) { }
    }

    @Composable
    private fun Root() {
        val ui by vm.ui.collectAsStateWithLifecycle()
        val vpn by VpnState.status.collectAsStateWithLifecycle()
        val traffic by VpnState.traffic.collectAsStateWithLifecycle()
        val scope = rememberCoroutineScope()
        var tab by rememberSaveable { mutableIntStateOf(0) }

        val vpnPermission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
            val link = pendingLink
            if (r.resultCode == RESULT_OK && link != null) IfixVpnService.start(this, link)
            else VpnState.set(Phase.IDLE)
        }
        val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

        fun connect() {
            if (Build.VERSION.SDK_INT >= 33) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            VpnState.set(Phase.CONNECTING)
            scope.launch {
                val link = vm.prepareConnect()
                if (link == null) { VpnState.set(Phase.IDLE); return@launch }
                pendingLink = link
                val intent: Intent? = VpnService.prepare(this@MainActivity)
                if (intent != null) vpnPermission.launch(intent) else IfixVpnService.start(this@MainActivity, link)
            }
        }

        // toast messages from the view model
        LaunchedEffect(ui.notice) {
            if (ui.notice.isNotEmpty()) { Toast.makeText(this@MainActivity, ui.notice, Toast.LENGTH_SHORT).show(); vm.clearNotice() }
        }

        // optional auto-connect once per app start, after the license is confirmed and servers are loaded
        LaunchedEffect(ui.licensed, ui.servers.isNotEmpty(), ui.autoConnect, ui.update?.mandatory) {
            if (!autoTried && ui.autoConnect && ui.licensed && ui.servers.isNotEmpty() && ui.update?.mandatory != true) {
                autoTried = true
                if (vpn.phase == Phase.IDLE) connect()
            }
        }

        BackHandler(enabled = tab != 0 && ui.licensed) { tab = 0 }

        if (!ui.licensed) {
            LicenseScreen(ui, onActivate = { vm.activate(it) }, onTrial = { vm.claimTrial() }, onBuy = { open(ui.storeUrl) })
            return
        }

        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                when (tab) {
                    0 -> HomeScreen(
                        state = ui, vpn = vpn, traffic = traffic,
                        trafficStyle = ui.trafficStyle,
                        animSpeed = ui.animSpeed,
                        onToggle = { if (vpn.phase == Phase.CONNECTED) IfixVpnService.stop(this@MainActivity) else connect() },
                        onForceStop = { IfixVpnService.stop(this@MainActivity) },
                        onOpenServers = { tab = 1 },
                        onSupport = { if (ui.supportUrl.isNotBlank()) open(ui.supportUrl) else tab = 2 },
                        onRenew = { open(ui.storeUrl) },
                        onUpdate = { open(it) },
                        onRefreshServers = { vm.refreshServers() },
                    )
                    1 -> ServersScreen(
                        state = ui, phase = vpn.phase,
                        onSelect = { vm.select(it); tab = 0 },
                        onFavorite = { vm.toggleFavorite(it) },
                        onPingAll = { vm.pingAll() },
                        onAutoBest = { vm.autoSelectBest() },
                    )
                    else -> SettingsScreen(
                        state = ui,
                        onRenew = { open(ui.storeUrl) },
                        onSupport = { open(ui.supportUrl) },
                        onTheme = { vm.setTheme(it) },
                        onTrafficStyle = { vm.setTrafficStyle(it) },
                        onAnimSpeed = { vm.setAnimSpeed(it) },
                        onKillSwitch = { vm.setKillSwitch(it) },
                        onAutoConnect = { vm.setAutoConnect(it) },
                        onAutoReconnect = { vm.setAutoReconnect(it) },
                        onSplitApps = { vm.setSplitApps(it) },
                        onLogout = { IfixVpnService.stop(this@MainActivity); vm.logout(); tab = 0 },
                    )
                }
            }
            BottomBar(tab) { tab = it }
        }
    }

    @Composable
    private fun BottomBar(selected: Int, onSelect: (Int) -> Unit) {
        val items: List<Pair<String, ImageVector>> = listOf("خانه" to Icons.Rounded.Home, "سرورها" to Icons.Rounded.Dns, "تنظیمات" to Icons.Rounded.Settings)
        Row(
            Modifier.fillMaxWidth().background(Ix.c.surface).border(1.dp, Ix.c.border).navigationBarsPadding().padding(vertical = 6.dp),
        ) {
            items.forEachIndexed { i, (label, icon) ->
                val on = i == selected
                val tint = if (on) Ix.c.primary else Ix.c.muted
                Column(
                    Modifier.weight(1f).clickable { onSelect(i) }.padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(icon, label, tint = tint, modifier = Modifier.size(24.dp))
                    Text(label, color = tint, fontSize = 11.sp)
                }
            }
        }
    }
}
