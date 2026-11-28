package com.kimdongyun.n75alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log

/** AlarmManager 가 알람 시각에 깨우는 리시버. 서비스(소리·진동·알림)를 띄우고 다음 알람을 다시 건다. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val kind = intent.getStringExtra(AlarmScheduler.EXTRA_KIND) ?: AlarmScheduler.KIND_MORNING
        val extras = Bundle()
        intent.extras?.let { extras.putAll(it) }
        extras.putString(AlarmScheduler.EXTRA_KIND, kind)
        Log.i("N75Alarm", "alarm fired: kind=$kind")

        // 새 모닝콜이 시작되면 자동 재알림 횟수를 처음부터 센다 (v2.0.2)
        if (kind == AlarmScheduler.KIND_MORNING) AlarmScheduler.clearAutoRepeat(context)

        // 1) 소리·진동·전체화면 알림 (서비스)
        runCatching { AlarmService.start(context, extras) }
            .onFailure { Log.e("N75Alarm", "service start failed", it) }

        // 2) 화면 직접 띄우기 (허용되는 기기에서는 즉시 전체화면)
        runCatching {
            context.startActivity(Intent(context, AlarmActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtras(extras)
            })
        }.onFailure { Log.w("N75Alarm", "activity launch blocked: ${it.message}") }

        // 3) 남은 알람 다시 예약 (테스트/스누즈는 제외)
        if (kind == AlarmScheduler.KIND_MORNING || kind == AlarmScheduler.KIND_TURN) {
            runCatching { AlarmScheduler.rescheduleAll(context) }
        }
    }
}
