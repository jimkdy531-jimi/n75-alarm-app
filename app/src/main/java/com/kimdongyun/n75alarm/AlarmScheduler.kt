package com.kimdongyun.n75alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log

/**
 * 알람 예약 담당 (v2 범용).
 *
 *  - 노선별 설정: 출근 모닝콜 = 출발 N분 전, 회차 알람 = 회차 N초 전, 자동 종료 N초
 *  - AlarmManager.setAlarmClock 사용 → 화면 꺼짐·절전(도즈)에서도 정시에 울린다.
 *  - 앞으로의 알람을 시각 순으로 최대 [MAX_ALARMS]개 미리 걸어 두고,
 *    하나가 울릴 때마다 다시 계산해 채운다.
 */
object AlarmScheduler {
    private const val TAG = "BusAlarm"

    const val ACTION_FIRE = "com.kimdongyun.n75alarm.action.FIRE"

    const val KIND_MORNING = "morning"
    const val KIND_TURN = "turn"
    const val KIND_TEST = "test"
    const val KIND_SNOOZE = "snooze"

    const val EXTRA_KIND = "kind"
    const val EXTRA_ROUTE = "route"
    const val EXTRA_SLOT = "slot"
    const val EXTRA_BUS = "bus"
    const val EXTRA_DATE = "date"
    const val EXTRA_DEPART_MS = "depart_ms"
    const val EXTRA_TURN_MS = "turn_ms"
    const val EXTRA_LABEL = "label"
    const val EXTRA_AUTO_STOP_MS = "auto_stop_ms"

    // v1(전용 앱) 알람을 취소할 때 쓰는 예전 키
    const val LEGACY_EXTRA_SHIFT = "shift"

    private const val MAX_ALARMS = 24
    private const val SLOT_COUNT = 200
    private const val IDX_TEST = 198
    private const val IDX_SNOOZE = 199

    private const val PREFS = "bus_alarm_prefs"
    private const val V1_PREFS = "n75_prefs"

    /** 자동 재알림을 몇 번 했는지 (출발 시각을 모를 때의 상한 계산용) */
    private const val PREF_AUTO_REPEAT = "auto_repeat_count"

    data class AlarmItem(
        val atMs: Long,
        val kind: String,
        val date: String,
        val routeNumber: String,
        val slotName: String,
        val bus: String,
        val departMs: Long,
        val turnMs: Long,
        val label: String,
        val autoStopMs: Long
    )

    data class Result(
        val morningCount: Int,
        val turnCount: Int,
        val nextMs: Long,
        val nextLabel: String,
        val exactAllowed: Boolean,
        val message: String
    )

    fun prefs(ctx: Context): SharedPreferences {
        val p = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!p.getBoolean("migrated_v1", false)) {
            val v1 = ctx.getSharedPreferences(V1_PREFS, Context.MODE_PRIVATE)
            val e = p.edit().putBoolean("migrated_v1", true)
            if (v1.contains("morning_on")) e.putBoolean("morning_on", v1.getBoolean("morning_on", true))
            if (v1.contains("turn_on")) e.putBoolean("turn_on", v1.getBoolean("turn_on", true))
            if (v1.contains("auto_stop")) e.putBoolean("auto_stop", v1.getBoolean("auto_stop", true))
            if (v1.contains("snooze_minutes")) e.putInt("snooze_minutes", v1.getInt("snooze_minutes", 5))
            if (v1.contains("asked_notif")) e.putBoolean("asked_notif", v1.getBoolean("asked_notif", false))
            e.apply()
        }
        return p
    }

    fun isMorningOn(ctx: Context) = prefs(ctx).getBoolean("morning_on", true)
    fun isTurnOn(ctx: Context) = prefs(ctx).getBoolean("turn_on", true)
    fun isAutoStopOn(ctx: Context) = prefs(ctx).getBoolean("auto_stop", true)
    fun snoozeMinutes(ctx: Context) = prefs(ctx).getInt("snooze_minutes", 5)

    fun autoRepeatCount(ctx: Context) = prefs(ctx).getInt(PREF_AUTO_REPEAT, 0)

    fun setAutoRepeatCount(ctx: Context, count: Int) =
        prefs(ctx).edit().putInt(PREF_AUTO_REPEAT, count).apply()

    fun clearAutoRepeat(ctx: Context) = setAutoRepeatCount(ctx, 0)

    fun setMorningOn(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean("morning_on", on).apply()
        // 모닝콜을 끄면 진행 중인 자동 재알림도 함께 멈춘다.
        if (!on) {
            runCatching { cancelSnooze(ctx) }
            clearAutoRepeat(ctx)
        }
    }
    fun setTurnOn(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("turn_on", on).apply()
    fun setAutoStopOn(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("auto_stop", on).apply()

    fun exactAlarmsAllowed(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return false
        return am.canScheduleExactAlarms()
    }

    private fun baseIntent(ctx: Context, idx: Int): Intent =
        Intent(ctx, AlarmReceiver::class.java).apply {
            action = ACTION_FIRE
            data = Uri.parse("busalarm://fire/$idx")
        }

    private fun extrasOf(item: AlarmItem): Bundle = Bundle().apply {
        putString(EXTRA_KIND, item.kind)
        putString(EXTRA_ROUTE, item.routeNumber)
        putString(EXTRA_SLOT, item.slotName)
        putString(EXTRA_BUS, item.bus)
        putString(EXTRA_DATE, item.date)
        putLong(EXTRA_DEPART_MS, item.departMs)
        putLong(EXTRA_TURN_MS, item.turnMs)
        putString(EXTRA_LABEL, item.label)
        putLong(EXTRA_AUTO_STOP_MS, item.autoStopMs)
    }

    private fun showIntent(ctx: Context, idx: Int): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("from_alarm", true)
        return PendingIntent.getActivity(
            ctx, 7000 + idx, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun set(ctx: Context, idx: Int, item: AlarmItem): Boolean {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return false
        val i = baseIntent(ctx, idx).apply { putExtras(extrasOf(item)) }
        val pi = PendingIntent.getBroadcast(
            ctx, idx, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(item.atMs, showIntent(ctx, idx)), pi)
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "exact alarm denied, fallback: ${e.message}")
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.atMs, pi)
                else am.set(AlarmManager.RTC_WAKEUP, item.atMs, pi)
            }.isSuccess
        } catch (e: Exception) {
            Log.e(TAG, "setAlarmClock failed", e)
            false
        }
    }

    fun cancelAll(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        for (idx in 0 until SLOT_COUNT) {
            // 스누즈·자동 재알림(IDX_SNOOZE)은 근무표에서 계산하는 알람이 아니므로
            // 근무표를 다시 걸어도(=rescheduleAll) 건드리지 않는다.
            if (idx == IDX_SNOOZE) continue
            val pi = PendingIntent.getBroadcast(
                ctx, idx, baseIntent(ctx, idx),
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                runCatching { am.cancel(pi) }
                pi.cancel()
            }
        }
        cancelLegacyV1(ctx)
    }

    /** v1.0.0(N75 전용)에서 걸어 둔 알람이 업데이트 뒤에 남아 있으면 지운다. */
    private fun cancelLegacyV1(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val legacy = ArrayList<Pair<Int, String>>()
        for (i in 0 until 4) {
            legacy.add(1000 + i to "n75alarm://fire/morning/$i")
            legacy.add(2000 + i to "n75alarm://fire/turn/$i")
        }
        legacy.add(9000 to "n75alarm://fire/test/0")
        for (i in 0 until 8) legacy.add(9100 + i to "n75alarm://fire/snooze/$i")
        for ((code, uri) in legacy) {
            val i = Intent(ctx, AlarmReceiver::class.java).apply {
                action = ACTION_FIRE
                data = Uri.parse(uri)
            }
            val pi = PendingIntent.getBroadcast(
                ctx, code, i,
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) {
                runCatching { am.cancel(pi) }
                pi.cancel()
            }
        }
    }

    /** 근무표를 풀어서 앞으로의 알람 후보를 시각 순으로 만든다. */
    fun buildUpcoming(ctx: Context, data: AppData, now: Long = System.currentTimeMillis()): List<AlarmItem> =
        buildUpcoming(
            data = data,
            now = now,
            morningOn = isMorningOn(ctx),
            turnOn = isTurnOn(ctx),
            autoStop = isAutoStopOn(ctx)
        )

    /** 화면·설정과 무관하게 계산만 하는 버전(테스트용). */
    fun buildUpcoming(
        data: AppData,
        now: Long,
        morningOn: Boolean,
        turnOn: Boolean,
        autoStop: Boolean
    ): List<AlarmItem> {
        val today = TimeFmt.of(now).toLocalDate()
        val out = ArrayList<AlarmItem>()
        for ((date, entry) in data.roster) {
            val ld = runCatching { java.time.LocalDate.parse(date) }.getOrNull() ?: continue
            if (ld.isBefore(today.minusDays(2)) || ld.isAfter(today.plusDays(70))) continue
            val route = data.route(entry.routeId) ?: continue
            val slot = route.slot(entry.slotId) ?: continue
            val depZ = SlotTime.departZ(date, slot) ?: continue
            val depMs = depZ.toInstant().toEpochMilli()
            val bus = entry.bus.ifBlank { slot.bus }

            if (morningOn) {
                val at = depMs - route.morningLeadMin * 60_000L
                if (at > now + 2_000L) {
                    out.add(
                        AlarmItem(
                            atMs = at, kind = KIND_MORNING, date = date,
                            routeNumber = route.number, slotName = slot.name, bus = bus,
                            departMs = depMs, turnMs = 0L,
                            label = "출근 모닝콜 · 출발 ${route.morningLeadMin}분 전",
                            autoStopMs = 0L
                        )
                    )
                }
            }
            if (turnOn) {
                slot.turns.forEachIndexed { idx, t ->
                    val tz = SlotTime.turnZ(date, slot, t) ?: return@forEachIndexed
                    val turnMs = tz.toInstant().toEpochMilli()
                    val at = turnMs - route.turnLeadSec * 1000L
                    if (at > now + 2_000L) {
                        val name = if (slot.turns.size > 1) "회차출발 ${idx + 1}번째" else "회차출발"
                        out.add(
                            AlarmItem(
                                atMs = at, kind = KIND_TURN, date = date,
                                routeNumber = route.number, slotName = slot.name, bus = bus,
                                departMs = depMs, turnMs = turnMs,
                                label = "$name · ${route.turnLeadSec}초 전",
                                autoStopMs = if (autoStop) route.autoStopSec * 1000L else 0L
                            )
                        )
                    }
                }
            }
        }
        out.sortBy { it.atMs }
        return out
    }

    fun rescheduleAll(ctx: Context): Result {
        cancelAll(ctx)
        val data = runCatching { Store.load(ctx) }.getOrNull()
            ?: return Result(0, 0, 0L, "", exactAlarmsAllowed(ctx), "설정을 읽을 수 없습니다")

        val items = buildUpcoming(ctx, data).take(MAX_ALARMS)
        var morning = 0
        var turn = 0
        var nextMs = Long.MAX_VALUE
        var nextLabel = ""

        items.forEachIndexed { idx, item ->
            if (set(ctx, idx, item)) {
                if (item.kind == KIND_MORNING) morning++ else turn++
                if (item.atMs < nextMs) {
                    nextMs = item.atMs
                    nextLabel = "${item.routeNumber} ${item.slotName} · " +
                        if (item.kind == KIND_MORNING) "출근 모닝콜" else "회차출발"
                }
            }
        }
        if (nextMs == Long.MAX_VALUE) nextMs = 0L

        val exact = exactAlarmsAllowed(ctx)
        val message = when {
            !exact -> "⚠️ 정확한 알람 권한이 없어 예약이 부정확할 수 있습니다"
            morning + turn == 0 -> "예약된 알람이 없습니다 (근무표나 스위치를 확인하세요)"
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
        val data = runCatching { Store.load(ctx) }.getOrNull()
        val route = data?.activeRoute()
        val now = TimeFmt.nowMs()
        val item = AlarmItem(
            atMs = now + seconds * 1000L,
            kind = KIND_TEST,
            date = TimeFmt.now().toLocalDate().toString(),
            routeNumber = route?.number ?: "테스트",
            slotName = "테스트 알람",
            bus = "",
            departMs = now + 3600_000L,
            turnMs = 0L,
            label = "테스트 알람 · ${seconds}초 뒤",
            autoStopMs = 20_000L
        )
        return set(ctx, IDX_TEST, item)
    }

    /** 모닝콜 "N분 뒤 다시" — [atMs]를 주면 자동 재알림처럼 그 시각에 울린다. */
    fun scheduleSnooze(
        ctx: Context,
        minutes: Int,
        origin: Bundle,
        atMs: Long = TimeFmt.nowMs() + minutes * 60_000L,
        autoRepeat: Boolean = false
    ): Boolean {
        val item = AlarmItem(
            atMs = atMs,
            kind = KIND_SNOOZE,
            date = origin.getString(EXTRA_DATE, "").orEmpty(),
            routeNumber = origin.getString(EXTRA_ROUTE, "").orEmpty(),
            slotName = origin.getString(EXTRA_SLOT, "").orEmpty(),
            bus = origin.getString(EXTRA_BUS, "").orEmpty(),
            departMs = origin.getLong(EXTRA_DEPART_MS, 0L),
            turnMs = origin.getLong(EXTRA_TURN_MS, 0L),
            label = if (autoRepeat) "자동 재알림" else "${minutes}분 뒤 다시",
            autoStopMs = 0L
        )
        cancelSnooze(ctx)
        return set(ctx, IDX_SNOOZE, item)
    }

    /** 걸려 있는 스누즈·자동 재알림을 취소한다(사용자가 '끄기'를 직접 눌렀을 때). */
    fun cancelSnooze(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            ctx, IDX_SNOOZE, baseIntent(ctx, IDX_SNOOZE),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            runCatching { am.cancel(pi) }
            pi.cancel()
        }
    }
}
