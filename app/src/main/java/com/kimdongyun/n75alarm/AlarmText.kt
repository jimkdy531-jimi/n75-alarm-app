package com.kimdongyun.n75alarm

import android.os.Bundle

/** 알람 화면·알림 문구를 한 곳에서 만든다 (v1 extras 도 계속 읽는다). */
object AlarmText {

    fun title(kind: String): String = when (kind) {
        AlarmScheduler.KIND_TURN -> "🚌 회차출발"
        AlarmScheduler.KIND_TEST -> "🔔 테스트 알람"
        AlarmScheduler.KIND_SNOOZE -> "⏰ 출근 모닝콜 (다시)"
        else -> "⏰ 출근 모닝콜"
    }

    /** "N75 · 1번 · 차번 7960" */
    fun routeLine(b: Bundle): String {
        val route = b.getString(AlarmScheduler.EXTRA_ROUTE, "").orEmpty()
        val slot = b.getString(AlarmScheduler.EXTRA_SLOT, "").orEmpty()
        val bus = b.getString(AlarmScheduler.EXTRA_BUS, "").orEmpty()
        val legacyShift = b.getInt(AlarmScheduler.LEGACY_EXTRA_SHIFT, 0)
        val parts = ArrayList<String>()
        if (route.isNotBlank()) parts.add(route)
        val slotText = if (slot.isNotBlank()) slot else if (legacyShift > 0) "${legacyShift}번" else ""
        if (slotText.isNotBlank()) parts.add(slotText)
        if (bus.isNotBlank()) parts.add("차번 $bus")
        return parts.joinToString(" · ")
    }

    fun departLine(b: Bundle): String {
        val ms = b.getLong(AlarmScheduler.EXTRA_DEPART_MS, 0L)
        return if (ms > 0) "출발 ${TimeFmt.hhmm(ms)}" else ""
    }

    fun turnLine(b: Bundle): String {
        val ms = b.getLong(AlarmScheduler.EXTRA_TURN_MS, 0L)
        if (ms <= 0) return ""
        val label = b.getString(AlarmScheduler.EXTRA_LABEL, "").orEmpty()
        return "회차출발 ${TimeFmt.hhmm(ms)}" + if (label.isNotBlank()) " · $label" else ""
    }

    /** 모닝콜 자동 재알림 안내 문구 (v2.0.2) */
    fun repeatNote(minutes: Int): String = "끄기 전까지 ${minutes}분 간격 자동 재알림"

    /** @param repeatMinutes 0보다 크면 모닝콜이므로 자동 재알림 안내를 덧붙인다. */
    fun body(b: Bundle, repeatMinutes: Int = 0): String {
        val line = routeLine(b)
        val dep = departLine(b)
        val turn = turnLine(b)
        val text = listOf(line, dep, turn).filter { it.isNotBlank() }.joinToString(" · ")
        val base = text.ifBlank { "일정을 확인하세요" }
        return if (repeatMinutes > 0) "$base · ${repeatNote(repeatMinutes)}" else base
    }
}
