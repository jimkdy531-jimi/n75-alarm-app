package com.kimdongyun.n75alarm

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.time.ZonedDateTime

/** 하루치 승무 정보. duty=false 이면 휴무. */
data class ShiftDay(
    val date: String,
    val weekday: String,
    val duty: Boolean,
    val shift: Int,
    val bus: String,
    val departAt: ZonedDateTime?,
    val turnAt: ZonedDateTime?,
    val morningCallAt: ZonedDateTime?,
    val turnAlarmAt: ZonedDateTime?
) {
    val departMs: Long get() = departAt?.toInstant()?.toEpochMilli() ?: 0L
    val turnMs: Long get() = turnAt?.toInstant()?.toEpochMilli() ?: 0L
    val morningCallMs: Long get() = morningCallAt?.toInstant()?.toEpochMilli() ?: 0L
    val turnAlarmMs: Long get() = turnAlarmAt?.toInstant()?.toEpochMilli() ?: 0L
}

data class ShiftSchedule(val updatedAt: String, val days: List<ShiftDay>) {
    val dutyDays: List<ShiftDay> get() = days.filter { it.duty }
}

/**
 * 승무표 저장소.
 *  1) GitHub main 브랜치의 schedule.json 을 받아 filesDir 에 캐시
 *  2) 실패/오프라인이면 assets/schedule.json (앱에 내장된 동일 사본) 사용
 */
object ScheduleStore {
    const val REMOTE_URL = "https://raw.githubusercontent.com/jimkdy531-jimi/n75-alarm-app/main/schedule.json"
    private const val FILE_NAME = "schedule.json"
    private const val ASSET_NAME = "schedule.json"

    private fun file(ctx: Context) = File(ctx.filesDir, FILE_NAME)

    fun load(ctx: Context): ShiftSchedule {
        val f = file(ctx)
        if (f.exists()) {
            val cached = runCatching { parse(f.readText()) }.getOrNull()
            if (cached != null) return cached
        }
        return parse(ctx.assets.open(ASSET_NAME).bufferedReader().use { it.readText() })
    }

    fun isUsingCache(ctx: Context): Boolean = file(ctx).exists()

    fun parse(text: String): ShiftSchedule {
        val root = JSONObject(text)
        val arr = root.optJSONArray("days") ?: throw IllegalArgumentException("days 배열이 없습니다")
        val days = ArrayList<ShiftDay>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            days.add(
                ShiftDay(
                    date = o.getString("date"),
                    weekday = o.optString("weekday", ""),
                    duty = o.optBoolean("duty", false),
                    shift = o.optInt("shift", 0),
                    bus = o.optString("bus", ""),
                    departAt = zdt(o.optString("departAt")),
                    turnAt = zdt(o.optString("turnAt")),
                    morningCallAt = zdt(o.optString("morningCallAt")),
                    turnAlarmAt = zdt(o.optString("turnAlarmAt"))
                )
            )
        }
        if (days.isEmpty()) throw IllegalArgumentException("승무표가 비어 있습니다")
        if (days.none { it.duty }) throw IllegalArgumentException("근무일이 한 건도 없습니다")
        return ShiftSchedule(root.optString("updatedAt", ""), days)
    }

    private fun zdt(s: String): ZonedDateTime? =
        if (s.isBlank()) null else runCatching { ZonedDateTime.parse(s) }.getOrNull()

    /** GitHub 에서 최신 승무표를 받아 캐시에 저장. 실패하면 기존 캐시를 그대로 둔다. */
    fun fetchRemote(ctx: Context, timeoutMs: Int = 15000): ShiftSchedule {
        val conn = (URL(REMOTE_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            requestMethod = "GET"
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("User-Agent", "N75Alarm-Android")
        }
        try {
            conn.connect()
            val code = conn.responseCode
            if (code != 200) throw IOException("HTTP $code")
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val parsed = parse(text)
            file(ctx).writeText(text)
            return parsed
        } finally {
            runCatching { conn.disconnect() }
        }
    }
}
