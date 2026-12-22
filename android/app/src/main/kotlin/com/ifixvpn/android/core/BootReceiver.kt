package com.ifixvpn.android.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.ifixvpn.android.IfixApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Auto-connect after the device boots (or the app is updated) when the user enabled
 * "اتصال خودکار". The full server list is fetched fresh from the backend — nothing is
 * read from a stale on-disk roster; the encrypted last-link is only a fallback when the
 * backend is temporarily unreachable.
 *
 * VPN permission cannot be requested from the background: if the user never granted it,
 * boot auto-connect is skipped silently.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val app = context.applicationContext as? IfixApp ?: return
        val prefs = app.repo.prefs
        if (!prefs.autoConnect || !app.repo.hasLicense) return

        val result = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // Permission must have been granted before (we cannot prompt from background).
                if (VpnService.prepare(context) != null) return@launch

                // Right after boot the network may not be up yet — a few patient tries.
                var synced = false
                for (i in 1..5) {
                    try {
                        app.repo.refresh()
                        app.repo.loadServers()
                        synced = true
                        break
                    } catch (_: Exception) {
                        delay(4_000)
                    }
                }

                val link = if (synced) app.repo.selected()?.link ?: prefs.lastLink else prefs.lastLink
                if (link.isNotBlank()) IfixVpnService.start(context, link)
            } catch (_: Exception) {
                // Best effort only — never crash the boot path.
            } finally {
                result.finish()
            }
        }
    }
}
