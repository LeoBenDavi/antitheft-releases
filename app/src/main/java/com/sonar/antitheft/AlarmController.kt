package com.sonar.antitheft

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.PowerManager

object AlarmController {
    private var mediaPlayer: MediaPlayer? = null
    private var wakeLock: PowerManager.WakeLock? = null

    fun enforceMaxVolume(context: Context) {
        try {
            val audioManager = context.applicationContext
                .getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            if (audioManager.getStreamVolume(AudioManager.STREAM_ALARM) < maxVol) {
                audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0)
            }
        } catch (_: Exception) {
        }
    }

    /**
     * Starts the looping alarm at maximum volume using the user's per-app siren audio
     * (falling back to the system default alarm/ringtone if unavailable).
     * Returns true if a new alarm playback started, or false if already playing.
     */
    @Synchronized
    fun startAlarm(context: Context): Boolean {
        val appCtx = context.applicationContext
        enforceMaxVolume(appCtx)

        if (mediaPlayer?.isPlaying == true) return false

        val powerManager = appCtx.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (wakeLock == null) {
            wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AntiTheft::AlarmLock")
        }
        if (wakeLock?.isHeld == false) {
            wakeLock?.acquire(15 * 60 * 1000L)
        }

        val customUri = Prefs.getAlarmSoundUri(appCtx)?.let {
            try {
                Uri.parse(it)
            } catch (_: Exception) {
                null
            }
        }
        val fallbackUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

        val player = createPreparedPlayer(appCtx, customUri)
            ?: createPreparedPlayer(appCtx, fallbackUri)
            ?: return false

        mediaPlayer = player.apply { start() }
        return true
    }

    private fun createPreparedPlayer(context: Context, uri: Uri?): MediaPlayer? {
        if (uri == null) return null
        val player = MediaPlayer()
        return try {
            player.setDataSource(context, uri)
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            player.isLooping = true
            player.prepare()
            player
        } catch (_: Exception) {
            try {
                player.release()
            } catch (_: Exception) {
            }
            null
        }
    }

    @Synchronized
    fun stopAlarm() {
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (_: Exception) {
        } finally {
            mediaPlayer = null
        }
        if (wakeLock?.isHeld == true) {
            try {
                wakeLock?.release()
            } catch (_: Exception) {
            }
        }
    }
}
