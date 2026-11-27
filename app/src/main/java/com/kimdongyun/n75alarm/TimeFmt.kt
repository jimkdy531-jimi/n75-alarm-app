package com.kimdongyun.n75alarm

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** 앱 전체가 한국 시간(Asia/Seoul) 기준으로 계산한다. */
object TimeFmt {
    val KST: ZoneId = ZoneId.of("Asia/Seoul")
    private val HHMM = DateTimeFormatter.ofPattern("HH:mm")
    private val HHMMSS = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val WEEKDAYS = arrayOf("월", "화", "수", "목", "금", "토", "일")

    fun of(ms: Long): ZonedDateTime = Instant.ofEpochMilli(ms).atZone(KST)
    fun now(): ZonedDateTime = ZonedDateTime.now(KST)
    fun nowMs(): Long = System.currentTimeMillis()

    fun hhmm(ms: Long): String = HHMM.format(of(ms))
    fun hhmmss(ms: Long): String = HHMMSS.format(of(ms))
    fun hhmm(s: String?): String = s ?: "--:--"

    fun weekdayOf(z: ZonedDateTime): String = WEEKDAYS[z.dayOfWeek.value - 1]

    /** 11월 26일 (목) */
    fun dateLong(ms: Long): String {
        val z = of(ms)
        return "${z.monthValue}월 ${z.dayOfMonth}일 (${weekdayOf(z)})"
    }

    /** "2026-11-26" → 11월 26일 (목) */
    fun dateLong(dateIso: String): String {
        val d = runCatching { java.time.LocalDate.parse(dateIso) }.getOrNull() ?: return dateIso
        return "${d.monthValue}월 ${d.dayOfMonth}일 (${WEEKDAYS[d.dayOfWeek.value - 1]})"
    }

    /** "2026-11-26" → 11/26(목) */
    fun dateShort(dateIso: String): String {
        val d = runCatching { java.time.LocalDate.parse(dateIso) }.getOrNull() ?: return dateIso
        return "%d/%02d(%s)".format(d.monthValue, d.dayOfMonth, WEEKDAYS[d.dayOfWeek.value - 1])
    }

    fun weekdayOf(dateIso: String): String {
        val d = runCatching { java.time.LocalDate.parse(dateIso) }.getOrNull() ?: return ""
        return WEEKDAYS[d.dayOfWeek.value - 1]
    }

    fun weekdayShort(date: java.time.LocalDate): String = WEEKDAYS[date.dayOfWeek.value - 1]

    /** 11/26(목) */
    fun dateShort(ms: Long): String {
        val z = of(ms)
        return "%d/%02d(%s)".format(z.monthValue, z.dayOfMonth, weekdayOf(z))
    }

    fun isSameDay(a: Long, b: Long): Boolean {
        val x = of(a); val y = of(b)
        return x.year == y.year && x.monthValue == y.monthValue && x.dayOfMonth == y.dayOfMonth
    }

    /** 남은 시간: 2시간 13분 / 42초 / 3일 4시간 */
    fun remaining(ms: Long): String {
        if (ms <= 0) return "0초"
        val totalSec = ms / 1000
        val d = totalSec / 86400
        val h = (totalSec % 86400) / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return when {
            d > 0 -> "${d}일 ${h}시간"
            h > 0 -> "${h}시간 ${m}분"
            m > 0 -> "${m}분 ${s}초"
            else -> "${s}초"
        }
    }
}
