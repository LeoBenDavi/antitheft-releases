package com.sonar.antitheft

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

class AntiTheftDeviceAdmin : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        Toast.makeText(context, "Anti-Theft Lock Enabled", Toast.LENGTH_SHORT).show()
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        SmsHelper.lockScreen(context)
        sendAdminTamperAlert(context, "TAMPER ALERT - Device Admin disable attempted")
        return "AntiTheft Guard is active. Deactivating Device Admin will alert your emergency contacts."
    }

    override fun onDisabled(context: Context, intent: Intent) {
        sendAdminTamperAlert(context, "CRITICAL - Device Admin was deactivated")
    }

    private fun sendAdminTamperAlert(context: Context, prefix: String) {
        val trustedTargets = Prefs.getTrustedNumbers(context)
        if (trustedTargets.isEmpty()) return

        val loc = SmsHelper.getBestLastKnownLocation(context)
        val msg = SmsHelper.formatLocationAlert(
            context = context,
            prefix = prefix,
            loc = loc
        )
        SmsHelper.sendToTargets(context, trustedTargets, msg)
    }
}
