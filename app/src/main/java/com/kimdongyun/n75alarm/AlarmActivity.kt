package com.kimdongyun.n75alarm

import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/** 잠금화면 위로 전체 화면으로 뜨는 알람 화면. 큰 글씨 · 큰 끄기 버튼. */
class AlarmActivity : AppCompatActivity() {

    private lateinit var tvKind: TextView
    private lateinit var tvClock: TextView
    private lateinit var tvShift: TextView
    private lateinit var tvDepart: TextView
    private lateinit var tvTurn: TextView
    private lateinit var tvAuto: TextView
    private lateinit var btnStop: Button
    private lateinit var btnSnooze: Button

    private var kind = AlarmScheduler.KIND_MORNING
    private var extras: Bundle = Bundle()
    private var autoStopAt = 0L
    private var autoStopMs = 0L
    private val handler = Handler(Looper.getMainLooper())

    private val ticker = object : Runnable {
        override fun run() {
            render()
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_alarm)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            runCatching { setTurnScreenOn(true) }
        }

        tvKind = findViewById(R.id.tvKind)
        tvClock = findViewById(R.id.tvClock)
        tvShift = findViewById(R.id.tvShift)
        tvDepart = findViewById(R.id.tvDepart)
        tvTurn = findViewById(R.id.tvTurn)
        tvAuto = findViewById(R.id.tvAuto)
        btnStop = findViewById(R.id.btnStop)
        btnSnooze = findViewById(R.id.btnSnooze)

        btnStop.setOnClickListener {
            // 직접 끄기 → 예약된 스누즈·자동 재알림까지 모두 취소 (v2.0.2)
            runCatching { AlarmScheduler.cancelSnooze(this) }
            runCatching { AlarmScheduler.clearAutoRepeat(this) }
            AlarmService.sendAction(this, AlarmService.ACTION_STOP)
            finish()
        }
        btnSnooze.setOnClickListener {
            AlarmService.sendAction(this, AlarmService.ACTION_SNOOZE, extras)
            finish()
        }

        readIntent(intent)
        // 리시버가 아니라 알림에서 열린 경우에도 소리가 나도록(이미 울리는 중이면 그대로 둔다)
        runCatching { AlarmService.start(this, extras) }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
        runCatching { AlarmService.start(this, extras) }
    }

    private fun readIntent(intent: android.content.Intent?) {
        val b = Bundle()
        intent?.extras?.let { b.putAll(it) }
        extras = b
        kind = b.getString(AlarmScheduler.EXTRA_KIND) ?: AlarmScheduler.KIND_MORNING
        autoStopMs = when (kind) {
            AlarmScheduler.KIND_TURN -> b.getLong(AlarmScheduler.EXTRA_AUTO_STOP_MS, 15_000L)
                .takeIf { it > 0 } ?: 0L
            AlarmScheduler.KIND_TEST -> 20_000L
            // 모닝콜·스누즈: 한 번에 5분 울리고, 화면도 그때 닫힌다(자동 재알림은 서비스가 예약).
            else -> AlarmService.MAX_RING_MS
        }
        autoStopAt = if (autoStopMs > 0) System.currentTimeMillis() + autoStopMs else 0L
        render()
    }

    private fun render() {
        tvKind.text = AlarmText.title(kind)
        tvClock.text = TimeFmt.hhmmss(System.currentTimeMillis())
        tvShift.text = AlarmText.routeLine(extras).ifBlank { "버스 알람" }

        val departText = AlarmText.departLine(extras)
        tvDepart.visibility = if (departText.isNotBlank()) View.VISIBLE else View.GONE
        tvDepart.text = departText

        val turnText = AlarmText.turnLine(extras)
        tvTurn.visibility = if (turnText.isNotBlank()) View.VISIBLE else View.GONE
        tvTurn.text = turnText

        btnSnooze.visibility =
            if (kind == AlarmScheduler.KIND_MORNING || kind == AlarmScheduler.KIND_SNOOZE) View.VISIBLE else View.GONE

        val repeatMinutes =
            if (AutoRepeat.appliesTo(kind)) AlarmScheduler.snoozeMinutes(this) else 0
        if (autoStopAt > 0) {
            val left = ((autoStopAt - System.currentTimeMillis()) / 1000).coerceAtLeast(0)
            tvAuto.visibility = View.VISIBLE
            tvAuto.text = if (repeatMinutes > 0) {
                "${AlarmText.repeatNote(repeatMinutes)}\n(이 화면은 ${left}초 뒤 닫힘)"
            } else {
                "자동으로 꺼집니다 (${left}초)"
            }
            if (left <= 0L) {
                handler.post { finish() }
            }
        } else if (repeatMinutes > 0) {
            tvAuto.visibility = View.VISIBLE
            tvAuto.text = AlarmText.repeatNote(repeatMinutes)
        } else {
            tvAuto.visibility = View.GONE
        }
    }

    override fun onResume() {
        super.onResume()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
