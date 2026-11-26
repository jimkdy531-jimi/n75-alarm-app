package com.kimdongyun.n75alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/** 재부팅·앱 업데이트·시간 변경 뒤 알람을 자동으로 다시 건다. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.i("N75Alarm", "boot/time event: ${intent.action}")
        runCatching { AlarmScheduler.rescheduleAll(context) }
    }
}
