package com.lifetrack.app.notifications

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * Rings an alarm the way the Clock app does: a foreground service that plays the alarm sound on the
 * ALARM audio stream (so it isn't silenced by notification/ringer mute or a muted notification
 * channel), vibrates, and holds a wake lock so the phone can't fall back asleep mid-alarm. It shows
 * the alarm notification with a full-screen intent, which turns the screen on and opens the alarm
 * screen over the lock screen. It stops when the user answers, or after [MAX_RING_MS].
 *
 * Starting it is allowed from the background because it is started from an alarm broadcast
 * (setAlarmClock / exact alarm), which Android exempts from background-start limits.
 */
class AlarmRingService : Service() {

    companion object {
        const val MAX_RING_MS = 10 * 60_000L
        private const val EXTRA_NID = "nid"
        private const val EXTRA_KIND = "kind"
        private const val EXTRA_ITEM = "item"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_TEXT = "text"
        private const val EXTRA_DAY = "day"
        private const val ACTION_STOP = "com.lifetrack.app.ALARM_STOP"

        @Volatile var ringingNid: Int? = null
            private set

        /** Starts ringing. Returns false if Android refused to start the service (caller falls back). */
        fun start(context: Context, spec: AlarmSpec): Boolean {
            val i = Intent(context, AlarmRingService::class.java).apply {
                putExtra(EXTRA_NID, spec.nid); putExtra(EXTRA_KIND, spec.kind); putExtra(EXTRA_ITEM, spec.itemId)
                putExtra(EXTRA_TITLE, spec.title); putExtra(EXTRA_TEXT, spec.detail); spec.epochDay?.let { putExtra(EXTRA_DAY, it) }
            }
            return try {
                ContextCompat.startForegroundService(context, i); true
            } catch (_: Exception) {
                false // e.g. ForegroundServiceStartNotAllowedException
            }
        }

        /** Stops the ringing (if [nid] is given, only when that alarm is the one ringing). */
        fun stop(context: Context, nid: Int? = null) {
            if (nid != null && ringingNid != null && ringingNid != nid) return
            runCatching { context.startService(Intent(context, AlarmRingService::class.java).setAction(ACTION_STOP)) }
        }
    }

    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var spec: AlarmSpec? = null
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable {
        spec?.let { NotificationHelper(this).showUnansweredAlarm(it) }
        stopRinging()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null || intent.action == ACTION_STOP) {
            stopRinging(); return START_NOT_STICKY
        }
        val s = AlarmSpec(
            intent.getIntExtra(EXTRA_NID, 0), intent.getStringExtra(EXTRA_KIND) ?: AlarmActivity.KIND_TEST,
            intent.getLongExtra(EXTRA_ITEM, 0), intent.getStringExtra(EXTRA_TITLE) ?: "Alarm", intent.getStringExtra(EXTRA_TEXT) ?: "",
            if (intent.hasExtra(EXTRA_DAY)) intent.getLongExtra(EXTRA_DAY, 0) else null
        )
        // A new alarm while one is ringing: the old one stays as a normal "missed" notification.
        spec?.takeIf { it.nid != s.nid }?.let { NotificationHelper(this).showUnansweredAlarm(it) }
        spec = s
        ringingNid = s.nid
        val notification = NotificationHelper(this).alarmNotification(s)
        try {
            ServiceCompat.startForeground(
                this, s.nid, notification,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
            )
        } catch (_: Exception) {
            // Couldn't go foreground: show the sounding notification instead and stop.
            NotificationHelper(this).let { h ->
                val n = h.alarmNotification(s, NotificationHelper.CHANNEL_ALARMS)
                n.flags = n.flags or android.app.Notification.FLAG_INSISTENT
                val allowed = Build.VERSION.SDK_INT < 33 || checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
                if (allowed) runCatching { androidx.core.app.NotificationManagerCompat.from(this).notify(s.nid, n) }
            }
            stopRinging(); return START_NOT_STICKY
        }
        acquireWakeLock()
        startSound()
        startVibration()
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, MAX_RING_MS)
        return START_NOT_STICKY
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        wakeLock = getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LifeTrack:alarm")
            ?.apply { setReferenceCounted(false); acquire(MAX_RING_MS + 60_000L) }
    }

    private fun startSound() {
        if (player != null) return
        val uri = RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: return
        player = runCatching {
            MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(this@AlarmRingService, uri)
                isLooping = true
                prepare()
                start()
            }
        }.getOrNull()
    }

    private fun startVibration() {
        val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
        vibrator = v
        val pattern = longArrayOf(0, 800, 400, 800, 400, 800, 1200)
        runCatching {
            if (Build.VERSION.SDK_INT >= 33)
                v?.vibrate(VibrationEffect.createWaveform(pattern, 0), android.os.VibrationAttributes.createForUsage(android.os.VibrationAttributes.USAGE_ALARM))
            else @Suppress("DEPRECATION")
                v?.vibrate(VibrationEffect.createWaveform(pattern, 0), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        }
    }

    private fun stopRinging() {
        handler.removeCallbacks(timeout)
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        runCatching { vibrator?.cancel() }
        vibrator = null
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
        spec = null
        ringingNid = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(timeout)
        runCatching { player?.release() }
        runCatching { vibrator?.cancel() }
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        ringingNid = null
        super.onDestroy()
    }
}
