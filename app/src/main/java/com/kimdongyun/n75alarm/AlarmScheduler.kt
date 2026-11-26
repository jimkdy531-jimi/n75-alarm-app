package com.kimdongyun.n75alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log

/**
 * 알람 예약 담당.
 *  - 출근 모닝콜: 출발 2시간 전 (초=0)
 *  - 회차 알람: 회차출발 90초 전 (초 단위까지 정확)
 * AlarmManager.setAlarmClock 을 쓴다 → 화면 꺼짐/절전에서도 도즈 예외로 정시에 울리고,
 * 상태바에 시스템 알람 아이콘으로 표시된다.
 */
object AlarmScheduler {
    private const val TAG = "N75Alarm"

    const val ACTION_FIRE = "com.kimdongyun.n75alarm.action.FIRE"
    const val KIND_MORNING = "morning"
    const val KIND_TURN = "turn"
    const val KIND_TEST = "test"
    const val KIND_SNOOZE = "snooze"

    const val EXTRA_KIND = "kind"
    const val EXTRA_SHIFT = "shift"
    const val EXTRA_BUS = "bus"
    const val EXTRA_DATE = "date"
    const val EXTRA_DEPART_MS = "depart_ms"
    const val EXTRA_TURN_MS = "turn_ms"
    const val EXTRA_AUTO_STOP_MS = "auto_stop_ms"

    /** 한 번에 미리 걸어 두는 근무일 수 (앞으로 3일치 = 알람 6개) */
    private const val MAX_SLOTS = 3
    private const val REQ_MORNING = 1000
    private const val REQ_TURN = 2000
    private const val REQ_TEST = 9000
    private const val REQ_SNOOZE = 9100

    data class Result(
        val morningCount: Int,
        val turnCount: Int,
        val nextMs: Long,
        val nextLabel: String,
        val exactAllowed: Boolean,
        val message: String
    )

    fun prefs(ctx: Context) = ctx.getSharedPreferences("n75_prefs", Context.MODE_PRIVATE)
    fun isMorningOn(ctx: Context) = prefs(ctx).getBoolean("morning_on", true)
    fun isTurnOn(ctx: Context) = prefs(ctx).getBoolean("turn_on", true)
    fun isAutoStopOn(ctx: Context) = prefs(ctx).getBoolean("auto_stop", true)

    private fun requestCode(kind: String, idx: Int) = when (kind) {
        KIND_MORNING -> REQ_MORNING + idx
        KIND_TURN -> REQ_TURN + idx
        KIND_SNOOZE -> REQ_SNOOZE + idx
        else -> REQ_TEST + idx
    }

    /** extras 없이 리시버를 가리키는 기본 인텐트(취소·비교용) */
    private fun baseIntent(ctx: Context, kind: String, idx: Int): Intent =
        Intent(ctx, AlarmReceiver::class.java).apply {
            action = ACTION_FIRE
            data = Uri.parse("n75alarm://fire/$kind/$idx")
        }

    fun exactAlarmsAllowed(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return false
        return am.canScheduleExactAlarms()
    }

    fun cancelAll(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        for (i in 0 until MAX_SLOTS) {
            for (kind in arrayOf(KIND_MORNING, KIND_TURN)) {
                val pi = PendingIntent.getBroadcast(
                    ctx, requestCode(kind, i), baseIntent(ctx, kind, i),
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
                )
                if (pi != null) {
                    runCatching { am.cancel(pi) }
                    pi.cancel()
                }
            }
        }
        for (i in 0 until 8) {
            val pi = PendingIntent.getBroadcast(
                ctx, requestCode(KIND_SNOOZE, i), baseIntent(ctx, KIND_SNOOZE, i),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                runCatching { am.cancel(pi) }
                pi.cancel()
            }
        }
    }

    private fun extrasOf(day: ShiftDay, kind: String, autoStopMs: Long): Bundle = Bundle().apply {
        putString(EXTRA_KIND, kind)
        putInt(EXTRA_SHIFT, day.shift)
        putString(EXTRA_BUS, day.bus)
        putString(EXTRA_DATE, day.date)
        putLong(EXTRA_DEPART_MS, day.departMs)
        putLong(EXTRA_TURN_MS, day.turnMs)
        putLong(EXTRA_AUTO_STOP_MS, autoStopMs)
    }

    private fun pendingIntent(ctx: Context, kind: String, idx: Int, extras: Bundle): PendingIntent {
        val i = baseIntent(ctx, kind, idx).apply { putExtras(extras) }
        return PendingIntent.getBroadcast(
            ctx, requestCode(kind, idx), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun showIntent(ctx: Context, kind: String, idx: Int): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("from_alarm", true)
        return PendingIntent.getActivity(
            ctx, 7000 + requestCode(kind, idx), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun set(ctx: Context, kind: String, idx: Int, extras: Bundle, atMs: Long): Boolean {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return false
        val pi = pendingIntent(ctx, kind, idx, extras)
        return try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(atMs, showIntent(ctx, kind, idx)), pi)
            true
        } catch (e: SecurityException) {
            // 정확한 알람 권한이 없을 때: 최소한 근처 시각에라도 울리도록 대체 예약
            Log.w(TAG, "exact alarm denied, fallback: ${e.message}")
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
                else am.set(AlarmManager.RTC_WAKEUP, atMs, pi)
            }.isSuccess
        } catch (e: Exception) {
            Log.e(TAG, "setAlarmClock failed", e)
            false
        }
    }

    /** 승무표를 읽어 앞으로의 알람을 모두 다시 건다. */
    fun rescheduleAll(ctx: Context): Result {
        cancelAll(ctx)
        val now = TimeFmt.nowMs()
        val sched = runCatching { ScheduleStore.load(ctx) }.getOrNull()
            ?: return Result(0, 0, 0, "", exactAlarmsAllowed(ctx), "승무표를 읽을 수 없습니다")

        val morningOn = isMorningOn(ctx)
        val turnOn = isTurnOn(ctx)
        val autoStop = isAutoStopOn(ctx)

        val upcoming = sched.dutyDays
            .filter { it.turnAlarmMs > now + 3_000L }
            .sortedBy { it.departMs }
            .take(MAX_SLOTS)

        var morning = 0
        var turn = 0
        var nextMs = Long.MAX_VALUE
        var nextLabel = ""

        upcoming.forEachIndexed { idx, day ->
            if (morningOn) {
                val at = day.morningCallMs
                if (at > now + 3_000L) {
                    val extras = extrasOf(day, KIND_MORNING, 0L)
                    if (set(ctx, KIND_MORNING, idx, extras, at)) {
                        morning++
                        if (at < nextMs) {
                            nextMs = at
                            nextLabel = "출근 모닝콜 · ${day.shift}번"
                        }
                    }
                }
            }
            if (turnOn) {
                val at = day.turnAlarmMs
                if (at > now + 3_000L) {
                    val extras = extrasOf(day, KIND_TURN, if (autoStop) 15_000L else 0L)
                    if (set(ctx, KIND_TURN, idx, extras, at)) {
                        turn++
                        if (at < nextMs) {
                            nextMs = at
                            nextLabel = "회차 90초 전 · ${day.shift}번"
                        }
                    }
                }
            }
        }

        if (nextMs == Long.MAX_VALUE) nextMs = 0
        val exact = exactAlarmsAllowed(ctx)
        val message = when {
            !exact -> "⚠️ 정확한 알람 권한이 없어 예약이 부정확할 수 있습니다"
            morning + turn == 0 -> "예약된 알람이 없습니다 (승무표나 스위치를 확인하세요)"
            else -> "✅ 예약됨 · 모닝콜 ${morning}건 · 회차 ${turn}건"
        }
        prefs(ctx).edit()
            .putInt("last_morning_count", morning)
            .putInt("last_turn_count", turn)
            .putLong("last_next_ms", nextMs)
            .putString("last_next_label", nextLabel)
            .apply()
        return Result(morning, turn, nextMs, nextLabel, exact, message)
    }

    /** 설치 직후 확인용: N초 뒤 한 번 울리는 테스트 알람 */
    fun scheduleTest(ctx: Context, seconds: Int = 5): Boolean {
        val day = ShiftDay(
            date = TimeFmt.of(TimeFmt.nowMs()).toLocalDate().toString(),
            weekday = "",
            duty = true,
            shift = 1,
            bus = "7960",
            departAt = null,
            turnAt = null,
            morningCallAt = null,
            turnAlarmAt = null
        )
        val extras = extrasOf(day, KIND_TEST, 20_000L).apply {
            putInt(EXTRA_SHIFT, 0)
            putString(EXTRA_BUS, "")
            putLong(EXTRA_DEPART_MS, TimeFmt.nowMs() + 3600_000L)
        }
        return set(ctx, KIND_TEST, 0, extras, TimeFmt.nowMs() + seconds * 1000L)
    }

    /** 모닝콜 5분 뒤 다시 */
    fun scheduleSnooze(ctx: Context, minutes: Int, origin: Bundle): Boolean {
        val extras = Bundle(origin)
        extras.putString(EXTRA_KIND, KIND_MORNING)
        extras.putLong(EXTRA_AUTO_STOP_MS, 0L)
        val at = TimeFmt.nowMs() + minutes * 60_000L
        cancelSnooze(ctx)
        return set(ctx, KIND_SNOOZE, 0, extras, at)
    }

    private fun cancelSnooze(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        for (i in 0 until 8) {
            val pi = PendingIntent.getBroadcast(
                ctx, requestCode(KIND_SNOOZE, i), baseIntent(ctx, KIND_SNOOZE, i),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                runCatching { am.cancel(pi) }
                pi.cancel()
            }
        }
    }
}
