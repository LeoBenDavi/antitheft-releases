package com.sonar.antitheft

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.ServiceState
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat

data class SimSnapshot(
    val subId: Int,
    val slotIndex: Int,
    val carrierName: String,
    val mccMnc: String
)

data class SimAlertCandidate(
    val subId: Int,
    val slotIndex: Int,
    val isFallback: Boolean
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

    fun buildOrderedCandidateSubIds(
        primarySubId: Int,
        activeSims: List<SimSnapshot>
    ): List<Int> {
        val activeBySlot = activeSims
            .sortedBy { it.slotIndex }
            .map { it.subId }
            .filter { it != SubscriptionManager.INVALID_SUBSCRIPTION_ID }
            .distinct()
        if (primarySubId == SubscriptionManager.INVALID_SUBSCRIPTION_ID || primarySubId !in activeBySlot) {
            return activeBySlot
        }
        return listOf(primarySubId) + activeBySlot.filter { it != primarySubId }
    }

    fun selectSimAlertCandidate(
        primarySubId: Int,
        activeSims: List<SimSnapshot>,
        failedPrimaryAttempts: Int,
        elapsedSinceDetectedMs: Long,
        readyCheck: (Int) -> Boolean,
        primaryFallbackDelayMs: Long = PRIMARY_FALLBACK_DELAY_MS,
        maxPrimaryFailuresBeforeFallback: Int = MAX_PRIMARY_FAILURES_BEFORE_FALLBACK
    ): SimAlertCandidate? {
        if (activeSims.isEmpty()) return null
        val sortedActive = activeSims.sortedBy { it.slotIndex }
        val primarySim = sortedActive.firstOrNull { it.subId == primarySubId }
        val fallbackSim = sortedActive.firstOrNull { it.subId != primarySubId }

        val primaryExhausted = primarySim == null ||
            failedPrimaryAttempts >= maxPrimaryFailuresBeforeFallback ||
            elapsedSinceDetectedMs >= primaryFallbackDelayMs

        if (primarySim != null && !primaryExhausted && readyCheck(primarySim.subId)) {
            return SimAlertCandidate(
                subId = primarySim.subId,
                slotIndex = primarySim.slotIndex,
                isFallback = false
            )
        }

        if (fallbackSim == null) {
            if (primarySim == null) return null
            return if (readyCheck(primarySim.subId) || elapsedSinceDetectedMs >= primaryFallbackDelayMs) {
                SimAlertCandidate(
                    subId = primarySim.subId,
                    slotIndex = primarySim.slotIndex,
                    isFallback = false
                )
            } else {
                null
            }
        }

        if (primaryExhausted) {
            if (readyCheck(fallbackSim.subId) || elapsedSinceDetectedMs >= primaryFallbackDelayMs) {
                return SimAlertCandidate(
                    subId = fallbackSim.subId,
                    slotIndex = fallbackSim.slotIndex,
                    isFallback = true
                )
            }
            if (primarySim != null && readyCheck(primarySim.subId)) {
                return SimAlertCandidate(
                    subId = primarySim.subId,
                    slotIndex = primarySim.slotIndex,
                    isFallback = false
                )
            }
        }

        return null
    }

    @SuppressLint("MissingPermission")
    fun isSimReadyForSms(context: Context, subId: Int): Boolean {
        if (subId == SubscriptionManager.INVALID_SUBSCRIPTION_ID) return false
        val tm = (context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager)
            ?.createForSubscriptionId(subId) ?: return false
        if (tm.simState != TelephonyManager.SIM_STATE_READY) return false

        val serviceState = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                tm.serviceState
            } else {
                null
            }
        } catch (_: SecurityException) {
            null
        }
        return serviceState == null || serviceState.state == ServiceState.STATE_IN_SERVICE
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

        SmsHelper.enableDataAndLocation(context)
        SmsHelper.lockScreen(context)

        val trustedTargets = Prefs.getTrustedNumbers(context)
        if (trustedTargets.isEmpty()) return

        val primaryNewSim = freshUnauthorized.first()
        val simSummary = freshUnauthorized.joinToString("; ") { sim ->
            "Slot ${sim.slotIndex + 1} (${sim.carrierName}, ${sim.mccMnc})"
        }
        val prefix = "SIM SWAP DETECTED! [$simSummary]"

        // Start ongoing GPS tracking back to all Emergency Backup Numbers and persist preferred SIM
        trustedTargets.forEach { Prefs.addReplyNumber(context, it) }
        Prefs.setTrackingActive(context, true)
        Prefs.setPreferredSubId(context, primaryNewSim.subId)
        Prefs.setPendingSimAlert(
            context = context,
            simIds = freshUnauthorized.map { it.subId.toString() },
            prefix = prefix
        )

        val now = System.currentTimeMillis()
        val attemptInFlight = now - Prefs.getLastSimAlertAttemptMs(context) < SIM_ALERT_DEBOUNCE_MS
        if (!attemptInFlight && isSimReadyForSms(context, primaryNewSim.subId)) {
            dispatchSimSwapAlert(
                context = context,
                alertSubId = primaryNewSim.subId,
                candidate = SimAlertCandidate(
                    subId = primaryNewSim.subId,
                    slotIndex = primaryNewSim.slotIndex,
                    isFallback = false
                ),
                prefix = prefix,
                targets = trustedTargets
            )
        }

        try {
            val trackIntent = Intent(context, TrackingService::class.java).apply {
                action = TrackingService.ACTION_PROCESS_SIM_SWAP_ALERT
                putExtra(TrackingService.EXTRA_SUB_ID, primaryNewSim.subId)
            }
            ContextCompat.startForegroundService(context, trackIntent)
        } catch (_: Exception) {
        }
    }

    fun dispatchSimSwapAlert(
        context: Context,
        alertSubId: Int,
        candidate: SimAlertCandidate,
        prefix: String,
        targets: Collection<String>
    ): Boolean {
        if (targets.isEmpty()) return false
        Prefs.setLastSimAlertAttemptMs(context, System.currentTimeMillis())

        val loc = SmsHelper.getBestLastKnownLocation(context)
        val effectivePrefix = if (candidate.isFallback) {
            "$prefix [Sent via SIM Slot ${candidate.slotIndex + 1}]"
        } else {
            prefix
        }
        val alertText = SmsHelper.formatLocationAlert(
            context = context,
            prefix = effectivePrefix,
            loc = loc
        )

        val sentCount = SmsHelper.sendToTargets(
            context = context,
            targets = targets,
            message = alertText,
            subId = candidate.subId,
            strictSubId = true
        ) { index ->
            val sentIntent = Intent(context, SystemEventReceiver::class.java).apply {
                action = SystemEventReceiver.ACTION_SIM_ALERT_SENT
                putExtra(SystemEventReceiver.EXTRA_ALERT_SUB_ID, alertSubId)
                putExtra(SystemEventReceiver.EXTRA_USED_SUB_ID, candidate.subId)
                putExtra(SystemEventReceiver.EXTRA_IS_FALLBACK, candidate.isFallback)
            }
            val requestCode = (candidate.subId.coerceAtLeast(0) * 100) + index
            PendingIntent.getBroadcast(
                context,
                requestCode,
                sentIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        return sentCount > 0
    }

    const val PRIMARY_FALLBACK_DELAY_MS = 20_000L
    const val MAX_PRIMARY_FAILURES_BEFORE_FALLBACK = 2
    private const val SIM_ALERT_DEBOUNCE_MS = 8_000L
}
