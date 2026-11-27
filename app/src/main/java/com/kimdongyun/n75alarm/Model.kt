package com.kimdongyun.n75alarm

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * 앱의 데이터 모델 (v2 범용 버스 기사 알람).
 *
 *  Route(노선)  ─ 여러 개의 ShiftSlot(번수·근무조)
 *  AppData.roster: "YYYY-MM-DD" → RosterDay(노선 + 번수)  (없으면 휴무)
 *
 * v1(N75 전용)의 schedule.json(schemaVersion 1)은 [AppJson.parseLegacy] 로 그대로 변환된다.
 */

data class ShiftSlot(
    val id: String,
    val name: String,
    val bus: String = "",
    /** "HH:mm" */
    val depart: String = "09:00",
    /** 출발이 날짜 기준 며칠 뒤인지 (심야버스 첫차처럼 자정을 넘겨 출발하면 1) */
    val departDayOffset: Int = 0,
    /** 회차·교대·추가 알림 시각 목록 "HH:mm" / "HH:mm:ss" (0개 이상) */
    val turns: List<String> = emptyList()
)

data class Route(
    val id: String,
    val number: String,
    val name: String = "",
    val memo: String = "",
    /** 출근 모닝콜: 출발 몇 분 전 */
    val morningLeadMin: Int = 120,
    /** 회차 알람: 회차 몇 초 전 */
    val turnLeadSec: Int = 90,
    /** 회차 알람 자동 종료(초). 0 = 자동 종료 없음 */
    val autoStopSec: Int = 15,
    val slots: List<ShiftSlot> = emptyList()
) {
    fun slot(id: String?): ShiftSlot? = slots.firstOrNull { it.id == id }
    fun slotByName(name: String): ShiftSlot? = slots.firstOrNull {
        it.name.equals(name, ignoreCase = true) ||
            it.name.replace("번", "").trim() == name.replace("번", "").trim()
    }
    /** "N75 · 1번 · 7960" 같은 한 줄 표기 */
    fun shortTitle(slotName: String, bus: String): String = buildString {
        append(number)
        if (slotName.isNotBlank()) append(" · ").append(slotName)
        if (bus.isNotBlank()) append(" · 차번 ").append(bus)
    }
}

data class RosterDay(val routeId: String, val slotId: String, val bus: String = "")

class AppData(
    var activeRouteId: String,
    val routes: MutableList<Route>,
    val roster: MutableMap<String, RosterDay>
) {
    fun route(id: String?): Route? = routes.firstOrNull { it.id == id }

    fun activeRoute(): Route? = route(activeRouteId) ?: routes.firstOrNull()

    fun slot(routeId: String?, slotId: String?): ShiftSlot? = route(routeId)?.slot(slotId)

    /** 없는 노선·번수를 가리키는 근무표 항목을 정리한다. */
    fun cleanup() {
        val it = roster.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            val r = route(e.value.routeId)
            if (r == null) {
                it.remove()
            } else if (r.slot(e.value.slotId) == null) {
                it.remove()
            }
        }
        if (route(activeRouteId) == null) activeRouteId = routes.firstOrNull()?.id ?: ""
    }

    /** 근무표를 날짜 순으로 */
    fun duties(): List<Pair<LocalDate, RosterDay>> = roster.entries.mapNotNull { e ->
        val d = runCatching { LocalDate.parse(e.key) }.getOrNull()
        if (d == null) null else d to e.value
    }.sortedBy { it.first }

    /** 특정 날짜의 배정 (휴무면 null) */
    fun assignment(date: LocalDate): Pair<Route, ShiftSlot>? {
        val e = roster[date.toString()] ?: return null
        val r = route(e.routeId) ?: return null
        val s = r.slot(e.slotId) ?: return null
        return r to s
    }

    fun busOf(date: LocalDate): String {
        val e = roster[date.toString()] ?: return ""
        val r = route(e.routeId) ?: return e.bus
        return e.bus.ifBlank { r.slot(e.slotId)?.bus ?: "" }
    }
}

object SlotTime {
    private val FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm[:ss]")

    fun parse(s: String?): LocalTime? {
        if (s.isNullOrBlank()) return null
        val t = s.trim()
        return runCatching { LocalTime.parse(t, FMT) }.getOrNull()
            ?: runCatching { LocalTime.parse(if (t.length == 4) "0$t" else t) }.getOrNull()
    }

    fun norm(t: LocalTime): String =
        if (t.second == 0) "%02d:%02d".format(t.hour, t.minute)
        else "%02d:%02d:%02d".format(t.hour, t.minute, t.second)

    fun norm(s: String?): String = parse(s)?.let { norm(it) } ?: (s ?: "").trim()

    /** 그 날짜의 출발 시각 (자정 넘김이면 다음 날) */
    fun departZ(dateIso: String, slot: ShiftSlot): ZonedDateTime? {
        val d = runCatching { LocalDate.parse(dateIso) }.getOrNull() ?: return null
        val t = parse(slot.depart) ?: return null
        return d.plusDays(slot.departDayOffset.toLong()).atTime(t).atZone(TimeFmt.KST)
    }

    /** 회차 시각: 출발 이후로 해석 (출발보다 이른 시계 시각이면 다음 날) */
    fun turnZ(dateIso: String, slot: ShiftSlot, turn: String): ZonedDateTime? {
        val dep = departZ(dateIso, slot) ?: return null
        val t = parse(turn) ?: return null
        var day = dep.toLocalDate()
        if (!t.isAfter(dep.toLocalTime())) day = day.plusDays(1)
        return day.atTime(t).atZone(TimeFmt.KST)
    }

    fun zdt(s: String?): ZonedDateTime? {
        if (s.isNullOrBlank()) return null
        return runCatching { ZonedDateTime.parse(s).withZoneSameInstant(TimeFmt.KST) }.getOrNull()
    }
}

data class LegacyImport(val data: AppData, val dates: List<String>)

object AppJson {
    const val SCHEMA = 2

    fun routeIdFor(number: String): String {
        val safe = number.lowercase().replace(Regex("[^0-9a-z가-힣]"), "")
        return "route-" + safe.ifBlank { "x" }
    }

    fun slotIdFor(name: String): String {
        val safe = name.trim().replace(Regex("[^0-9a-zA-Z가-힣]"), "")
        return "s-" + safe.lowercase().ifBlank { "slot" }
    }

    fun toJson(d: AppData): String {
        val root = JSONObject()
        root.put("schemaVersion", SCHEMA)
        root.put("app", "bus-alarm")
        root.put("exportedAt", TimeFmt.now().toString())
        root.put("activeRouteId", d.activeRouteId)
        val routes = JSONArray()
        for (r in d.routes) {
            val ro = JSONObject()
            ro.put("id", r.id)
            ro.put("number", r.number)
            ro.put("name", r.name)
            if (r.memo.isNotBlank()) ro.put("memo", r.memo)
            ro.put("morningLeadMin", r.morningLeadMin)
            ro.put("turnLeadSec", r.turnLeadSec)
            ro.put("autoStopSec", r.autoStopSec)
            val slots = JSONArray()
            for (s in r.slots) {
                val so = JSONObject()
                so.put("id", s.id)
                so.put("name", s.name)
                if (s.bus.isNotBlank()) so.put("bus", s.bus)
                so.put("depart", s.depart)
                so.put("departDayOffset", s.departDayOffset)
                val turns = JSONArray()
                for (t in s.turns) turns.put(t)
                so.put("turns", turns)
                slots.put(so)
            }
            ro.put("slots", slots)
            routes.put(ro)
        }
        root.put("routes", routes)
        val roster = JSONObject()
        for ((date, e) in d.roster.toSortedMap()) {
            val o = JSONObject()
            o.put("route", e.routeId)
            o.put("slot", e.slotId)
            if (e.bus.isNotBlank()) o.put("bus", e.bus)
            roster.put(date, o)
        }
        root.put("roster", roster)
        return root.toString(2)
    }

    fun parse(text: String): AppData {
        val root = JSONObject(text.trim().trimStart('\uFEFF'))
        return if (root.has("routes")) parseV2(root) else parseLegacy(root).data
    }

    fun parseV2(root: JSONObject): AppData {
        val routes = ArrayList<Route>()
        val arr = root.optJSONArray("routes") ?: JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val number = o.optString("number", "").trim().ifBlank { "노선" }
            val slots = ArrayList<ShiftSlot>()
            val sa = o.optJSONArray("slots") ?: JSONArray()
            for (j in 0 until sa.length()) {
                val s = sa.getJSONObject(j)
                val name = s.optString("name", "${j + 1}번").trim()
                val turns = ArrayList<String>()
                val ta = s.optJSONArray("turns") ?: JSONArray()
                for (k in 0 until ta.length()) {
                    SlotTime.parse(ta.getString(k))?.let { turns.add(SlotTime.norm(it)) }
                }
                slots.add(
                    ShiftSlot(
                        id = s.optString("id", "").ifBlank { slotIdFor(name) + "-" + (j + 1) },
                        name = name,
                        bus = s.optString("bus", "").trim(),
                        depart = SlotTime.norm(s.optString("depart", "09:00")),
                        departDayOffset = s.optInt("departDayOffset", 0).coerceIn(0, 1),
                        turns = turns.sortedBy { SlotTime.parse(it) }
                    )
                )
            }
            routes.add(
                Route(
                    id = o.optString("id", "").ifBlank { routeIdFor(number) },
                    number = number,
                    name = o.optString("name", "").trim(),
                    memo = o.optString("memo", "").trim(),
                    morningLeadMin = o.optInt("morningLeadMin", 120).coerceIn(0, 600),
                    turnLeadSec = o.optInt("turnLeadSec", 90).coerceIn(0, 3600),
                    autoStopSec = o.optInt("autoStopSec", 15).coerceIn(0, 3600),
                    slots = slots
                )
            )
        }
        val roster = LinkedHashMap<String, RosterDay>()
        val ro = root.optJSONObject("roster")
        if (ro != null) {
            val keys = ro.keys()
            while (keys.hasNext()) {
                val date = keys.next()
                if (runCatching { LocalDate.parse(date) }.getOrNull() == null) continue
                val e = ro.optJSONObject(date) ?: continue
                val route = e.optString("route", "")
                val slot = e.optString("slot", "")
                if (route.isBlank() || slot.isBlank()) continue
                roster[date] = RosterDay(route, slot, e.optString("bus", "").trim())
            }
        }
        val active = root.optString("activeRouteId", "")
        return AppData(
            activeRouteId = if (routes.any { it.id == active }) active else routes.firstOrNull()?.id ?: "",
            routes = routes,
            roster = roster
        )
    }

    /**
     * v1 N75 전용 schedule.json → 범용 모델.
     *  shiftTable 이 있으면 그 표를, 없으면 days 의 실제 시각을 모아 번수를 만든다.
     */
    fun parseLegacy(text: String): LegacyImport = parseLegacy(JSONObject(text.trim().trimStart('\uFEFF')))

    fun parseLegacy(root: JSONObject): LegacyImport {
        val number = root.optString("route", "N75").trim().ifBlank { "N75" }
        val routeName = root.optString("routeName", "").trim()
        val rule = root.optJSONObject("rule")
        val morningLead = rule?.optInt("morningCallMinutesBefore", 120) ?: 120
        val turnLead = rule?.optInt("turnAlarmSecondsBefore", 90) ?: 90
        val autoStop = rule?.optInt("turnAutoStopSeconds", 15) ?: 15
        val routeId = routeIdFor(number)

        val dates = ArrayList<String>()
        val roster = LinkedHashMap<String, RosterDay>()
        // 번수별로 출발 시각·자정 넘김·회차 시각을 모은다.
        val departByIdx = LinkedHashMap<Int, Pair<String, Int>>()
        val turnsByIdx = LinkedHashMap<Int, LinkedHashSet<String>>()
        val busByIdx = LinkedHashMap<Int, String>()

        val days = root.optJSONArray("days") ?: JSONArray()
        for (i in 0 until days.length()) {
            val o = days.optJSONObject(i) ?: continue
            val date = o.optString("date", "").trim()
            if (runCatching { LocalDate.parse(date) }.getOrNull() == null) continue
            dates.add(date)
            val shiftIdx = o.optInt("shift", 0)
            val duty = o.optBoolean("duty", false)
            val bus = o.optString("bus", "").trim()
            val depZ = SlotTime.zdt(o.optString("departAt", ""))
            val turnZ = SlotTime.zdt(o.optString("turnAt", ""))
            if (!duty || shiftIdx <= 0) continue
            if (depZ != null && !departByIdx.containsKey(shiftIdx)) {
                val offset = ChronoUnit.DAYS.between(LocalDate.parse(date), depZ.toLocalDate()).toInt()
                departByIdx[shiftIdx] = SlotTime.norm(depZ.toLocalTime()) to offset.coerceIn(0, 1)
            }
            if (turnZ != null) {
                turnsByIdx.getOrPut(shiftIdx) { LinkedHashSet() }.add(SlotTime.norm(turnZ.toLocalTime()))
            }
            if (bus.isNotBlank()) busByIdx[shiftIdx] = bus
            roster[date] = RosterDay(routeId, slotIdFor("${shiftIdx}번"), bus)
        }

        // shiftTable 이 있으면 우선 사용 (번수 이름과 출발 시각의 기준)
        val table = root.optJSONObject("shiftTable")
        if (table != null) {
            val keys = table.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val idx = key.toIntOrNull() ?: continue
                val o = table.optJSONObject(key) ?: continue
                val dep = SlotTime.parse(o.optString("depart", ""))
                if (dep != null) {
                    departByIdx[idx] = SlotTime.norm(dep) to o.optInt("departDayOffset", 0).coerceIn(0, 1)
                }
                val turn = o.optString("turn", "")
                if (turn.isNotBlank()) {
                    val set = turnsByIdx.getOrPut(idx) { LinkedHashSet() }
                    SlotTime.parse(turn)?.let { set.add(SlotTime.norm(it)) }
                }
            }
        }

        val slots = ArrayList<ShiftSlot>()
        for (idx in departByIdx.keys.sorted()) {
            val (dep, off) = departByIdx[idx]!!
            val turns = (turnsByIdx[idx]?.toList() ?: emptyList()).sortedBy { SlotTime.parse(it) }
            slots.add(
                ShiftSlot(
                    id = slotIdFor("${idx}번"),
                    name = "${idx}번",
                    bus = busByIdx[idx] ?: "",
                    depart = dep,
                    departDayOffset = off,
                    turns = turns
                )
            )
        }
        // shiftTable 만 있고 days 가 비어 있는 경우의 안전장치
        for (idx in turnsByIdx.keys) {
            if (slots.none { it.id == slotIdFor("${idx}번") }) {
                slots.add(ShiftSlot(id = slotIdFor("${idx}번"), name = "${idx}번", turns = turnsByIdx[idx]!!.toList()))
            }
        }

        val valid = roster.filterKeys { d ->
            val e = roster[d] ?: return@filterKeys false
            slots.any { it.id == e.slotId }
        }
        val route = Route(
            id = routeId,
            number = number,
            name = routeName.ifBlank { "${number} 노선" },
            memo = "",
            morningLeadMin = morningLead.coerceIn(0, 600),
            turnLeadSec = turnLead.coerceIn(0, 3600),
            autoStopSec = autoStop.coerceIn(0, 3600),
            slots = slots
        )
        val data = AppData(routeId, mutableListOf(route), LinkedHashMap(valid))
        return LegacyImport(data, dates)
    }
}

object Store {
    private const val FILE_NAME = "appdata.json"
    private const val ASSET_NAME = "schedule.json"

    fun file(ctx: Context) = File(ctx.filesDir, FILE_NAME)

    fun load(ctx: Context): AppData {
        val f = file(ctx)
        if (f.exists()) {
            val parsed = runCatching { AppJson.parse(f.readText()) }.getOrNull()
            if (parsed != null) {
                parsed.cleanup()
                return parsed
            }
            // 읽을 수 없으면 원본을 백업해 두고 기본값으로 다시 시작한다.
            runCatching { f.copyTo(File(ctx.filesDir, "appdata.bad.json"), overwrite = true) }
        }
        val seeded = runCatching { AppJson.parseLegacy(seedText(ctx)).data }
            .getOrElse { AppData("", mutableListOf(), LinkedHashMap()) }
        seeded.cleanup()
        save(ctx, seeded)
        return seeded
    }

    fun save(ctx: Context, data: AppData) {
        runCatching { file(ctx).writeText(AppJson.toJson(data)) }
    }

    fun exportJson(ctx: Context): String = AppJson.toJson(load(ctx))

    private fun seedText(ctx: Context): String {
        val cached = File(ctx.filesDir, "schedule.json")
        if (cached.exists()) {
            runCatching { return cached.readText() }
        }
        return ctx.assets.open(ASSET_NAME).bufferedReader().use { it.readText() }
    }

    /** 내보낸 v2 JSON 으로 전체를 교체한다. */
    fun replaceFromJson(ctx: Context, text: String): AppData {
        val d = AppJson.parse(text)
        d.cleanup()
        require(d.routes.isNotEmpty()) { "노선이 하나도 없습니다" }
        save(ctx, d)
        return d
    }

    /** v1 형식(N75 schedule.json)을 현재 설정에 병합한다. 다른 노선은 그대로 둔다. */
    fun importLegacy(ctx: Context, text: String): AppData {
        val cur = load(ctx)
        val imp = AppJson.parseLegacy(text)
        val inc = imp.data.routes.firstOrNull() ?: throw IllegalArgumentException("노선 정보가 없습니다")
        val idx = cur.routes.indexOfFirst { it.number.equals(inc.number, true) }
        val routeId: String
        if (idx >= 0) {
            val old = cur.routes[idx]
            routeId = old.id
            cur.routes[idx] = inc.copy(
                id = old.id,
                memo = old.memo.ifBlank { inc.memo },
                morningLeadMin = old.morningLeadMin,
                turnLeadSec = old.turnLeadSec,
                autoStopSec = old.autoStopSec
            )
        } else {
            routeId = inc.id
            cur.routes.add(inc)
        }
        for (d in imp.dates) cur.roster.remove(d)
        for ((d, e) in imp.data.roster) cur.roster[d] = RosterDay(routeId, e.slotId, e.bus)
        if (cur.activeRouteId.isBlank()) cur.activeRouteId = routeId
        cur.cleanup()
        save(ctx, cur)
        return cur
    }

    const val N75_REMOTE_URL =
        "https://raw.githubusercontent.com/jimkdy531-jimi/n75-alarm-app/main/schedule.json"

    /** v1 승무표(N75) URL 을 받아 병합. */
    fun fetchLegacy(ctx: Context, url: String, timeoutMs: Int = 15000): AppData {
        val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            requestMethod = "GET"
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("User-Agent", "BusAlarm-Android")
        }
        try {
            conn.connect()
            val code = conn.responseCode
            if (code != 200) throw java.io.IOException("HTTP $code")
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val data = importLegacy(ctx, text)
            runCatching { File(ctx.filesDir, "schedule.json").writeText(text) }
            return data
        } finally {
            runCatching { conn.disconnect() }
        }
    }
}
