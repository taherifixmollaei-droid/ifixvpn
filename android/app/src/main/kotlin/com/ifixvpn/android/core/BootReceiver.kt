package com.ifixvpn.android.core

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.ifixvpn.android.IfixApp

/**
 * Connects the VPN after the phone finishes booting (opt-in from settings).
 *
 * The server list is never cached on disk (design rule), so the service itself
 * waits for network, re-validates the license and pulls a fresh list from the
 * backend — exactly the same rules as an in-app connect. The VPN consent
 * survives reboots, so a headless connect is possible; if consent was revoked
 * we silently skip.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, ACTION_QUICKBOOT -> Unit
            else -> return
        }
        val app = context.applicationContext as? IfixApp ?: return
        val prefs = app.repo.prefs
        if (!prefs.connectOnBoot || !app.repo.hasLicense) return
        // VPN permission must already be granted; we cannot show a dialog from boot.
        if (android.net.VpnService.prepare(context) != null) return
        IfixVpnService.startFromBoot(context)
    }

    companion object {
        private const val ACTION_QUICKBOOT = "android.intent.action.QUICKBOOT_POWERON"
    }
}
