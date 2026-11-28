package com.kimdongyun.n75alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * 알람 소리·진동·전체화면 알림을 담당하는 포그라운드 서비스.
 * USAGE_ALARM 으로 재생하므로 미디어 볼륨과 무관하게 "알람 음량"으로 크게 울린다.
 */
class AlarmService : Service() {

    companion object {
        private const val TAG = "N75Alarm"
        const val ACTION_START = "com.kimdongyun.n75alarm.action.START"
        const val ACTION_STOP = "com.kimdongyun.n75alarm.action.STOP"
        const val ACTION_SNOOZE = "com.kimdongyun.n75alarm.action.SNOOZE"
        const val CHANNEL_ID = "n75_alarm_v1"
        const val NOTIF_ID = 7501

        /** 모닝콜이 한 번에 울리는 시간. 이 시간이 지나면 자동으로 멈추고(자동 재알림), 회차·테스트 알람은 그냥 끝난다. */
        const val MAX_RING_MS = 5 * 60_000L

        fun ensureChannel(ctx: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
                val ch = NotificationChannel(CHANNEL_ID, "버스 알람", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "출근 모닝콜과 회차출발 알람"
                    setSound(null, null)          // 소리는 서비스가 직접 USAGE_ALARM 으로 재생
                    enableVibration(false)         // 진동도 서비스가 직접
                    enableLights(true)
                    lightColor = Color.YELLOW
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setBypassDnd(true)
                }
                nm.createNotificationChannel(ch)
            }
        }

        fun start(ctx: Context, extras: Bundle) {
            ensureChannel(ctx)
            val i = Intent(ctx, AlarmService::class.java).setAction(ACTION_START).putExtras(extras)
            ContextCompat.startForegroundService(ctx, i)
        }

        fun sendAction(ctx: Context, action: String, extras: Bundle? = null) {
            val i = Intent(ctx, AlarmService::class.java).setAction(action)
            extras?.let { i.putExtras(it) }
            runCatching { ctx.startService(i) }
                .onFailure { runCatching { ctx.stopService(Intent(ctx, AlarmService::class.java)) } }
        }

        fun stop(ctx: Context) = sendAction(ctx, ACTION_STOP)
    }

    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private var ringing = false
    private var currentExtras: Bundle = Bundle()

    private val autoStop = Runnable { onRingTimeout() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                // 사용자가 직접 '끄기' → 예약된 스누즈·자동 재알림까지 모두 취소
                cancelPendingRepeats()
                stopEverything()
                return START_NOT_STICKY
            }
            ACTION_SNOOZE -> {
                val extras = Bundle()
                intent.extras?.let { extras.putAll(it) }
                val minutes = AlarmScheduler.snoozeMinutes(this)
                runCatching { AlarmScheduler.scheduleSnooze(this, minutes, extras) }
                    .onFailure { Log.e(TAG, "snooze failed", it) }
                stopEverything()
                return START_NOT_STICKY
            }
            else -> {
                val extras = Bundle()
                intent?.extras?.let { extras.putAll(it) }
                currentExtras = extras
                begin(extras)
                return START_NOT_STICKY
            }
        }
    }

    /** 알람 종류와 무관하게 남아 있는 스누즈·자동 재알림 예약을 지운다. */
    private fun cancelPendingRepeats() {
        runCatching { AlarmScheduler.cancelSnooze(this) }
            .onFailure { Log.w(TAG, "cancel snooze failed", it) }
        AlarmScheduler.clearAutoRepeat(this)
    }

    /**
     * 5분 자동 종료. 사용자가 직접 끄지 않았으므로 모닝콜(또는 모닝콜에서 이어진 스누즈)이면
     * 출발 시각 전까지 [AlarmScheduler.snoozeMinutes] 간격으로 다시 울리게 예약한다.
     * 회차·테스트 알람은 예약 없이 조용히 끝난다.
     */
    private fun onRingTimeout() {
        val extras = Bundle()
        extras.putAll(currentExtras)
        val kind = extras.getString(AlarmScheduler.EXTRA_KIND) ?: AlarmScheduler.KIND_MORNING
        val departMs = extras.getLong(AlarmScheduler.EXTRA_DEPART_MS, 0L)
        val minutes = AlarmScheduler.snoozeMinutes(this)
        val repeatsDone = AlarmScheduler.autoRepeatCount(this)
        val nextAt = AutoRepeat.nextRepeatAtMs(
            kind = kind,
            departMs = departMs,
            nowMs = TimeFmt.nowMs(),
            snoozeMinutes = minutes,
            repeatsDone = repeatsDone
        )
        Log.i(TAG, "ring timeout: kind=$kind nextAt=$nextAt repeats=$repeatsDone")
        if (nextAt != null) {
            AlarmScheduler.setAutoRepeatCount(this, repeatsDone + 1)
            runCatching { AlarmScheduler.scheduleSnooze(this, minutes, extras, atMs = nextAt, autoRepeat = true) }
                .onFailure { Log.e(TAG, "auto repeat failed", it) }
        }
        stopEverything()
    }

    private fun begin(extras: Bundle) {
        ensureChannel(this)
        val kind = extras.getString(AlarmScheduler.EXTRA_KIND) ?: AlarmScheduler.KIND_MORNING

        val notif = buildNotification(kind, extras, fullScreen = true)
        try {
            ServiceCompat.startForeground(
                this, NOTIF_ID, notif,
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
            )
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed", e)
            runCatching { startForeground(NOTIF_ID, notif) }
        }

        if (!ringing) {
            acquireWakeLock()
            startSound()
            startVibration()
            ringing = true
        }

        handler.removeCallbacks(autoStop)
        val autoMs = when (kind) {
            AlarmScheduler.KIND_TURN -> extras.getLong(AlarmScheduler.EXTRA_AUTO_STOP_MS, 15_000L)
                .takeIf { it > 0 } ?: 0L
            AlarmScheduler.KIND_TEST -> 20_000L
            else -> MAX_RING_MS
        }
        if (autoMs > 0) handler.postDelayed(autoStop, autoMs)
    }

    /** 알람 음량이 0(무음)이면 들리지 않으므로 알람 스트림만 살짝 올린다. */
    private fun ensureAlarmAudible() {
        runCatching {
            val am = getSystemService(AudioManager::class.java) ?: return@runCatching
            if (am.getStreamVolume(AudioManager.STREAM_ALARM) == 0) {
                val target = (am.getStreamMaxVolume(AudioManager.STREAM_ALARM) * 0.8f).toInt()
                am.setStreamVolume(AudioManager.STREAM_ALARM, target, 0)
                Log.i(TAG, "alarm stream was silent -> raised to $target")
            }
        }
    }

    private fun startSound() {
        ensureAlarmAudible()
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
        try {
            val mp = MediaPlayer()
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            mp.setDataSource(this, uri)
            mp.isLooping = true
            mp.prepare()
            mp.start()
            player = mp
            Log.i(TAG, "alarm sound started: $uri")
        } catch (e: Exception) {
            Log.e(TAG, "sound start failed", e)
        }
    }

    @Suppress("DEPRECATION")
    private fun getVibrator(): Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (getSystemService(VibratorManager::class.java))?.defaultVibrator
    } else {
        getSystemService(Vibrator::class.java)
    }

    private fun startVibration() {
        val v = getVibrator() ?: return
        if (!v.hasVibrator()) return
        vibrator = v
        runCatching {
            v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 500), 0))
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java) ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "N75Alarm::ring").apply {
            setReferenceCounted(false)
            acquire(10 * 60_000L)
        }
    }

    private fun buildNotification(kind: String, extras: Bundle, fullScreen: Boolean): Notification {
        val title = AlarmText.title(kind)
        val repeatMinutes = if (AutoRepeat.appliesTo(kind)) AlarmScheduler.snoozeMinutes(this) else 0
        val body = AlarmText.body(extras, repeatMinutes)

        val contentPi = PendingIntent.getActivity(
            this, 101,
            Intent(this, AlarmActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtras(extras)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getService(
            this, 102,
            Intent(this, AlarmService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_alarm)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPi)
            .addAction(0, "알람 끄기", stopPi)

        if (repeatMinutes > 0) {
            val snoozePi = PendingIntent.getService(
                this, 103,
                Intent(this, AlarmService::class.java).setAction(ACTION_SNOOZE).putExtras(extras),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            b.addAction(0, "${repeatMinutes}분 후 다시", snoozePi)
        }
        if (fullScreen) b.setFullScreenIntent(contentPi, true)
        return b.build()
    }

    private fun stopEverything() {
        handler.removeCallbacks(autoStop)
        ringing = false
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
        runCatching { vibrator?.cancel() }
        vibrator = null
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoStop)
        runCatching { player?.release() }
        player = null
        runCatching { vibrator?.cancel() }
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        super.onDestroy()
    }
}
