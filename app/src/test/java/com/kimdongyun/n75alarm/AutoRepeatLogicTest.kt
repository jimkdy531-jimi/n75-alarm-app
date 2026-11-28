package com.kimdongyun.n75alarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 자동 재알림 규칙(v2.0.2) 단위 테스트 — 안드로이드 없이 계산만 검증한다.
 *
 * 규칙: 모닝콜(또는 모닝콜에서 이어진 스누즈)이 5분 타임아웃으로 끝나면, 사용자가 직접 끄지 않은 한
 * 출발 시각 전까지 '지금 + 스누즈 간격'에 다시 울린다. 회차·테스트 알람은 재알림하지 않는다.
 */
class AutoRepeatLogicTest {

    private val minute = 60_000L
    private val t0 = 1_800_000_000_000L // 기준 시각

    @Test
    fun morningTimeoutRepeatsBeforeDeparture() {
        val depart = t0 + 120 * minute
        val next = AutoRepeat.nextRepeatAtMs(
            AlarmScheduler.KIND_MORNING, depart, t0, snoozeMinutes = 5, repeatsDone = 0
        )
        assertEquals("타임아웃 5분 뒤에 다시 울려야 합니다", t0 + 5 * minute, next)
    }

    @Test
    fun snoozeFromMorningKeepsRepeating() {
        val depart = t0 + 120 * minute
        val next = AutoRepeat.nextRepeatAtMs(
            AlarmScheduler.KIND_SNOOZE, depart, t0, snoozeMinutes = 5, repeatsDone = 3
        )
        assertEquals(t0 + 5 * minute, next)
    }

    @Test
    fun stopsWhenNextRepeatWouldReachDeparture() {
        // 3분 뒤 출발 → 5분 뒤 재알림은 출발 이후이므로 예약하지 않는다
        assertNull(
            AutoRepeat.nextRepeatAtMs(AlarmScheduler.KIND_MORNING, t0 + 3 * minute, t0, 5, 0)
        )
        // 5분 뒤가 정확히 출발 시각이어도 울리지 않는다(출발 전까지)
        assertNull(
            AutoRepeat.nextRepeatAtMs(AlarmScheduler.KIND_MORNING, t0 + 5 * minute, t0, 5, 0)
        )
        // 6분 뒤 출발이면 5분 뒤 한 번은 울린다
        assertNotNull(
            AutoRepeat.nextRepeatAtMs(AlarmScheduler.KIND_MORNING, t0 + 6 * minute, t0, 5, 0)
        )
    }

    @Test
    fun turnAndTestAlarmsNeverRepeat() {
        assertFalse(AutoRepeat.appliesTo(AlarmScheduler.KIND_TURN))
        assertFalse(AutoRepeat.appliesTo(AlarmScheduler.KIND_TEST))
        assertTrue(AutoRepeat.appliesTo(AlarmScheduler.KIND_MORNING))
        assertTrue(AutoRepeat.appliesTo(AlarmScheduler.KIND_SNOOZE))
        assertNull(
            AutoRepeat.nextRepeatAtMs(AlarmScheduler.KIND_TURN, t0 + 120 * minute, t0, 5, 0)
        )
        assertNull(
            AutoRepeat.nextRepeatAtMs(AlarmScheduler.KIND_TEST, t0 + 120 * minute, t0, 5, 0)
        )
    }

    @Test
    fun unknownDepartureStopsAfterTwelveRepeats() {
        val last = AutoRepeat.nextRepeatAtMs(
            AlarmScheduler.KIND_MORNING, departMs = 0L, nowMs = t0,
            snoozeMinutes = 5, repeatsDone = AutoRepeat.MAX_REPEATS - 1
        )
        assertNotNull("12번째 재알림까지는 울립니다", last)
        assertNull(
            "출발 시각을 모를 때 12회(1시간)를 넘기면 멈춥니다",
            AutoRepeat.nextRepeatAtMs(
                AlarmScheduler.KIND_MORNING, departMs = 0L, nowMs = t0,
                snoozeMinutes = 5, repeatsDone = AutoRepeat.MAX_REPEATS
            )
        )
        // 음수(알 수 없음)도 같은 상한
        assertNull(
            AutoRepeat.nextRepeatAtMs(
                AlarmScheduler.KIND_SNOOZE, departMs = -1L, nowMs = t0,
                snoozeMinutes = 5, repeatsDone = AutoRepeat.MAX_REPEATS
            )
        )
    }

    @Test
    fun intervalFollowsSnoozeSetting() {
        val depart = t0 + 120 * minute
        assertEquals(
            "스누즈 간격을 바꾸면 재알림 간격도 바뀝니다",
            t0 + 10 * minute,
            AutoRepeat.nextRepeatAtMs(AlarmScheduler.KIND_MORNING, depart, t0, 10, 0)
        )
    }

    @Test
    fun wholeMorningChainStaysBeforeDeparture() {
        // 출발 2시간 전 모닝콜 → 5분 울리고 5분 쉬기를 반복하다 출발 전에 멈춘다
        val depart = t0 + 120 * minute
        var now = t0
        var repeats = 0
        while (true) {
            val next = AutoRepeat.nextRepeatAtMs(
                AlarmScheduler.KIND_MORNING, depart, now, 5, repeats
            ) ?: break
            assertTrue("재알림은 출발 전이어야 합니다", next < depart)
            now = next
            repeats++
            assertTrue("무한 반복 방지", repeats <= 24)
        }
        assertEquals("2시간 동안 5분 간격 → 23회", 23, repeats)
        assertEquals(t0 + 115 * minute, now)
    }
}
