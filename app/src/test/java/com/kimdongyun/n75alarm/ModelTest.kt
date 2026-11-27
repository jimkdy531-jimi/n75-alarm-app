package com.kimdongyun.n75alarm

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate
import java.time.ZonedDateTime

/**
 * v1 N75 승무표(schedule.json, 44일)를 v2 범용 모델로 옮겼을 때
 * 알람 시각이 1초도 틀어지지 않는지 검증한다.
 */
class ModelTest {

    private fun scheduleText(): String {
        val candidates = listOf(
            File("src/main/assets/schedule.json"),
            File("app/src/main/assets/schedule.json")
        )
        val f = candidates.firstOrNull { it.exists() } ?: error("schedule.json 을 찾을 수 없습니다")
        return f.readText()
    }

    @Test
    fun legacyConversionKeepsEveryAlarm() {
        val text = scheduleText()
        val imp = AppJson.parseLegacy(text)
        val data = imp.data
        val route = data.routes.first()

        assertEquals(44, imp.dates.size)
        assertEquals("N75", route.number)
        assertEquals(6, route.slots.size)
        assertEquals(120, route.morningLeadMin)
        assertEquals(90, route.turnLeadSec)
        assertEquals(15, route.autoStopSec)
        assertEquals(33, data.roster.size)

        val root = JSONObject(text)
        val days = root.getJSONArray("days")
        var checked = 0
        for (i in 0 until days.length()) {
            val o = days.getJSONObject(i)
            if (!o.optBoolean("duty")) continue
            val date = o.getString("date")
            val entry = data.roster[date]
            assertNotNull("roster missing $date", entry)
            val slot = route.slot(entry!!.slotId)
            assertNotNull("slot missing $date", slot)

            val depZ = SlotTime.departZ(date, slot!!)
            val turnZ = SlotTime.turnZ(date, slot, slot.turns.first())
            assertNotNull("depart $date", depZ)
            assertNotNull("turn $date", turnZ)

            assertEquals(
                "depart $date",
                ZonedDateTime.parse(o.getString("departAt")).toInstant().toEpochMilli(),
                depZ!!.toInstant().toEpochMilli()
            )
            assertEquals(
                "turn $date",
                ZonedDateTime.parse(o.getString("turnAt")).toInstant().toEpochMilli(),
                turnZ!!.toInstant().toEpochMilli()
            )
            assertEquals(
                "morningCall $date",
                ZonedDateTime.parse(o.getString("morningCallAt")).toInstant().toEpochMilli(),
                depZ.toInstant().toEpochMilli() - route.morningLeadMin * 60_000L
            )
            assertEquals(
                "turnAlarm $date",
                ZonedDateTime.parse(o.getString("turnAlarmAt")).toInstant().toEpochMilli(),
                turnZ.toInstant().toEpochMilli() - route.turnLeadSec * 1000L
            )
            checked++
        }
        assertEquals(33, checked)

        // 휴무일은 근무표에 없어야 한다 (12월 휴무 8일 포함)
        for (off in listOf("2026-11-21", "2026-11-27", "2026-12-02", "2026-12-08", "2026-12-29")) {
            assertTrue("$off 는 휴무여야 합니다", data.roster[off] == null)
        }
    }

    @Test
    fun jsonRoundTripKeepsRoutesAndRoster() {
        val data = AppJson.parseLegacy(scheduleText()).data
        data.routes[0] = data.routes[0].copy(
            name = "한남버스 심야",
            memo = "만리동 차고지",
            morningLeadMin = 100,
            turnLeadSec = 60,
            autoStopSec = 20
        )
        val json = AppJson.toJson(data)
        val back = AppJson.parse(json)
        assertEquals(1, back.routes.size)
        val r = back.routes.first()
        assertEquals("N75", r.number)
        assertEquals("한남버스 심야", r.name)
        assertEquals("만리동 차고지", r.memo)
        assertEquals(100, r.morningLeadMin)
        assertEquals(60, r.turnLeadSec)
        assertEquals(20, r.autoStopSec)
        assertEquals(6, r.slots.size)
        assertEquals(data.roster.size, back.roster.size)
        assertEquals(data.roster["2026-11-26"], back.roster["2026-11-26"])
        assertEquals("1번", r.slot(back.roster["2026-11-26"]!!.slotId)!!.name)
        assertEquals("23:00", r.slot(back.roster["2026-11-26"]!!.slotId)!!.depart)
        assertEquals(listOf("01:35"), r.slot(back.roster["2026-11-26"]!!.slotId)!!.turns)
    }

    @Test
    fun multipleTurnTimesAndMidnightCrossing() {
        val slot = ShiftSlot(
            id = "s-x", name = "오후조", bus = "1234",
            depart = "14:00", departDayOffset = 0,
            turns = listOf("09:30", "17:45")
        )
        val date = "2026-12-01"
        val dep = SlotTime.departZ(date, slot)!!
        assertEquals("2026-12-01T14:00", dep.toLocalDateTime().toString())

        // 09:30 은 출발보다 이르므로 다음 날
        val t1 = SlotTime.turnZ(date, slot, "09:30")!!
        assertEquals("2026-12-02T09:30", t1.toLocalDateTime().toString())
        // 17:45 은 같은 날
        val t2 = SlotTime.turnZ(date, slot, "17:45")!!
        assertEquals("2026-12-01T17:45", t2.toLocalDateTime().toString())
        // 초 단위도 보존
        val t3 = SlotTime.turnZ(date, slot, "22:15:30")!!
        assertEquals("2026-12-01T22:15:30", t3.toLocalDateTime().toString())
        assertEquals("22:15:30", SlotTime.norm("22:15:30"))
        assertEquals("22:15", SlotTime.norm("22:15:00"))
    }

    @Test
    fun nextDayDepartRoute() {
        // shift 4 처럼 자정을 넘겨 출발하는 번수: 근무일 12/01 → 출발 12/02 00:20, 회차 12/02 02:55
        val slot = ShiftSlot(
            id = "s-4", name = "4번", depart = "00:20",
            departDayOffset = 1, turns = listOf("02:55")
        )
        val dep = SlotTime.departZ("2026-12-01", slot)!!
        val turn = SlotTime.turnZ("2026-12-01", slot, "02:55")!!
        assertEquals("2026-12-02T00:20", dep.toLocalDateTime().toString())
        assertEquals("2026-12-02T02:55", turn.toLocalDateTime().toString())
    }

    @Test
    fun upcomingAlarmsMatchV1Behaviour() {
        val data = AppJson.parseLegacy(scheduleText()).data
        val now = ZonedDateTime.of(2026, 11, 26, 21, 30, 0, 0, TimeFmt.KST).toInstant().toEpochMilli()
        val items = AlarmScheduler.buildUpcoming(data, now, morningOn = true, turnOn = true, autoStop = true)
        assertTrue(items.isNotEmpty())
        val first = items.first()
        assertEquals(AlarmScheduler.KIND_TURN, first.kind)
        assertEquals("2026-11-27T01:33:30", TimeFmt.of(first.atMs).toLocalDateTime().toString())
        assertEquals("N75", first.routeNumber)
        assertEquals("1번", first.slotName)
        assertEquals("7960", first.bus)
        assertEquals(15_000L, first.autoStopMs)
        assertTrue(first.label.contains("90초 전"))

        val firstMorning = items.first { it.kind == AlarmScheduler.KIND_MORNING }
        assertEquals("2026-11-28T22:50", TimeFmt.of(firstMorning.atMs).toLocalDateTime().toString())
        assertEquals(0L, firstMorning.autoStopMs)
    }

    @Test
    fun alarmListIsCompleteAndSorted() {
        val data = AppJson.parseLegacy(scheduleText()).data
        val now = ZonedDateTime.of(2026, 11, 27, 12, 0, 0, 0, TimeFmt.KST).toInstant().toEpochMilli()
        val items = AlarmScheduler.buildUpcoming(data, now, true, true, true)
        val dutyAfter = data.roster.keys.filter { LocalDate.parse(it) > LocalDate.parse("2026-11-27") }
        assertEquals(dutyAfter.size * 2, items.size) // 번수마다 모닝콜 1 + 회차 1
        assertTrue(items.all { it.atMs > now })
        assertTrue(items.zipWithNext().all { (a, b) -> a.atMs <= b.atMs })

        val noMorning = AlarmScheduler.buildUpcoming(data, now, morningOn = false, turnOn = true, autoStop = true)
        assertTrue(noMorning.none { it.kind == AlarmScheduler.KIND_MORNING })
        assertEquals(dutyAfter.size, noMorning.size)

        val noTurn = AlarmScheduler.buildUpcoming(data, now, morningOn = true, turnOn = false, autoStop = true)
        assertTrue(noTurn.none { it.kind == AlarmScheduler.KIND_TURN })

        val noAutoStop = AlarmScheduler.buildUpcoming(data, now, morningOn = true, turnOn = true, autoStop = false)
        assertTrue(noAutoStop.filter { it.kind == AlarmScheduler.KIND_TURN }.all { it.autoStopMs == 0L })
    }

    @Test
    fun genericRouteWithSeveralTurns() {
        val route = Route(
            id = "route-701", number = "701", name = "일반 시내버스",
            morningLeadMin = 90, turnLeadSec = 60, autoStopSec = 20,
            slots = listOf(
                ShiftSlot(
                    id = "s-1", name = "오전조", bus = "1234", depart = "06:00",
                    turns = listOf("10:30", "15:10", "19:40")
                )
            )
        )
        val data = AppData(
            activeRouteId = route.id,
            routes = mutableListOf(route),
            roster = linkedMapOf("2026-12-01" to RosterDay(route.id, "s-1", ""))
        )
        val now = ZonedDateTime.of(2026, 11, 30, 12, 0, 0, 0, TimeFmt.KST).toInstant().toEpochMilli()
        val items = AlarmScheduler.buildUpcoming(data, now, true, true, true)
        assertEquals(4, items.size)
        assertEquals("2026-12-01T04:30", TimeFmt.of(items[0].atMs).toLocalDateTime().toString())
        assertEquals(AlarmScheduler.KIND_MORNING, items[0].kind)
        assertEquals("2026-12-01T10:29", TimeFmt.of(items[1].atMs).toLocalDateTime().toString())
        assertEquals(20_000L, items[1].autoStopMs)
        assertEquals("2026-12-01T15:09", TimeFmt.of(items[2].atMs).toLocalDateTime().toString())
        assertEquals("회차출발 3번째", items[3].label.substringBefore(" ·"))
    }

    @Test
    fun rosterAssignmentFindsRouteAndSlot() {
        val data = AppJson.parseLegacy(scheduleText()).data
        val duty = data.assignment(LocalDate.parse("2026-11-26"))
        assertNotNull(duty)
        assertEquals("N75", duty!!.first.number)
        assertEquals("1번", duty.second.name)
        assertEquals("7960", data.busOf(LocalDate.parse("2026-11-26")))
        assertEquals(null, data.assignment(LocalDate.parse("2026-11-27")))
    }
}
