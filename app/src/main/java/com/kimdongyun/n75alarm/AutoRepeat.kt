package com.kimdongyun.n75alarm

/**
 * 출근 모닝콜 자동 재알림 규칙 (v2.0.2).
 *
 * 모닝콜이 5분 자동 종료([AlarmService.MAX_RING_MS])로 끝났을 때, 사용자가 직접 '끄기'를 누른 것이
 * 아니면 출발 시각 전까지 [AlarmScheduler.snoozeMinutes] 간격으로 계속 다시 울린다.
 *
 *  - 회차 알람([AlarmScheduler.KIND_TURN])·테스트 알람([AlarmScheduler.KIND_TEST])은 운전 중 방해가
 *    되지 않도록 재알림하지 않는다.
 *  - 출발 시각을 알 수 없는 경우(depart_ms <= 0)에는 무한 반복을 막기 위해 최대 [MAX_REPEATS]회.
 */
object AutoRepeat {

    /** 출발 시각을 모를 때의 최대 재알림 횟수 (5분 × 12 = 1시간). */
    const val MAX_REPEATS = 12

    /** 이 종류의 알람이 자동 재알림 대상인지. */
    fun appliesTo(kind: String): Boolean =
        kind == AlarmScheduler.KIND_MORNING || kind == AlarmScheduler.KIND_SNOOZE

    /**
     * 다음 자동 재알림 시각(ms). 재알림하지 않으면 null.
     *
     * @param departMs 버스 출발 시각(모르면 0 이하)
     * @param nowMs    지금 시각(알람이 자동 종료된 시각)
     * @param repeatsDone 지금까지 자동 재알림한 횟수
     */
    fun nextRepeatAtMs(
        kind: String,
        departMs: Long,
        nowMs: Long,
        snoozeMinutes: Int,
        repeatsDone: Int
    ): Long? {
        if (!appliesTo(kind)) return null
        val minutes = snoozeMinutes.coerceAtLeast(1)
        val next = nowMs + minutes * 60_000L
        return if (departMs > 0L) {
            // 출발 시각 '이전'에 울릴 때만. 출발 시각과 같거나 지나면 멈춘다.
            if (next < departMs) next else null
        } else {
            if (repeatsDone < MAX_REPEATS) next else null
        }
    }
}
