package com.sonar.antitheft

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat

data class SimSnapshot(
    val subId: Int,
    val slotIndex: Int,
    val carrierName: String,
    val mccMnc: String
)

/**
 * Monitors active SIM subscriptions and alerts the configured Emergency Backup Number
 * if an unauthorized SIM is inserted.
 */
object SimMonitor {

    fun detectUnauthorizedSims(
        authorizedSubIds: Set<String>,
        activeSims: List<SimSnapshot>
    ): List<SimSnapshot> {
        if (authorizedSubIds.isEmpty() || activeSims.isEmpty()) return emptyList()
        return activeSims.filter { it.subId.toString() !in authorizedSubIds }
    }

    @SuppressLint("MissingPermission")
    fun readActiveSims(context: Context): List<SimSnapshot> {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return emptyList()
        }
        val subManager = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE)
            as? SubscriptionManager ?: return emptyList()

        val infos = try {
            subManager.activeSubscriptionInfoList
        } catch (_: SecurityException) {
            null
        } ?: return emptyList()

        return infos.map { info ->
            val carrier = info.carrierName?.toString()?.trim().orEmpty()
                .ifEmpty { "Unknown Carrier" }
            val mccMnc = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                "${info.mccString.orEmpty()}/${info.mncString.orEmpty()}".trim('/')
            } else {
                @Suppress("DEPRECATION")
                "${info.mcc}/${info.mnc}"
            }
            SimSnapshot(
                subId = info.subscriptionId,
                slotIndex = info.simSlotIndex,
                carrierName = carrier,
                mccMnc = mccMnc
            )
        }
    }

    fun authorizeCurrentSims(context: Context): List<SimSnapshot> {
        val sims = readActiveSims(context)
        if (sims.isNotEmpty()) {
            Prefs.setAuthorizedSimIds(context, sims.map { it.subId.toString() }.toSet())
        }
        return sims
    }

    fun checkAndHandleSimSwap(context: Context) {
        if (!Prefs.isSimProtectionArmed(context)) return

        val authorized = Prefs.getAuthorizedSimIds(context)
        val active = readActiveSims(context)
        val unauthorized = detectUnauthorizedSims(authorized, active)
        if (unauthorized.isEmpty()) return

        val alreadyAlerted = Prefs.getAlertedSimIds(context)
        val freshUnauthorized = unauthorized.filter { it.subId.toString() !in alreadyAlerted }
        if (freshUnauthorized.isEmpty()) return

        freshUnauthorized.forEach { Prefs.markSimAlerted(context, it.subId.toString()) }

        SmsHelper.enableDataAndLocation(context)
        SmsHelper.lockScreen(context)

        val trustedTargets = Prefs.getTrustedNumbers(context)
        if (trustedTargets.isEmpty()) return

        val primaryNewSim = freshUnauthorized.first()
        val simSummary = freshUnauthorized.joinToString("; ") { sim ->
            "Slot ${sim.slotIndex + 1} (${sim.carrierName}, ${sim.mccMnc})"
        }
        val loc = SmsHelper.getBestLastKnownLocation(context)
        val alertText = SmsHelper.formatLocationAlert(
            context = context,
            prefix = "SIM SWAP DETECTED! [$simSummary]",
            loc = loc
        )

        SmsHelper.sendToTargets(context, trustedTargets, alertText, primaryNewSim.subId)

        // Start ongoing GPS tracking back to all Emergency Backup Numbers
        trustedTargets.forEach { Prefs.addReplyNumber(context, it) }
        Prefs.setTrackingActive(context, true)
        try {
            val trackIntent = Intent(context, TrackingService::class.java).apply {
                putExtra(TrackingService.EXTRA_SUB_ID, primaryNewSim.subId)
            }
            ContextCompat.startForegroundService(context, trackIntent)
        } catch (_: Exception) {
        }
    }
}
