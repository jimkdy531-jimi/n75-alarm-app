package com.kimdongyun.n75alarm

import android.app.Activity
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * 화면이 실제로 만들어지는지(크래시 없이 onCreate·bind 가 도는지) 확인하는 스모크 테스트.
 * 앱 첫 실행 상태(내장 N75 승무표)에서 모든 화면을 연다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiSmokeTest {

    /** Robolectric 실행 jar 가 준비된 환경에서만 UI 스모크 테스트를 돌린다. */
    @Before
    fun requireRobolectricRuntime() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 UI 스모크 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
    }

    private fun freshData(): AppData {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        Store.file(ctx).delete()
        ctx.getSharedPreferences("bus_alarm_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        return Store.load(ctx)
    }

    @Test
    fun mainActivityRendersWithN75Preset() {
        val data = freshData()
        assertEquals("N75", data.activeRoute()!!.number)
        assertEquals(33, data.roster.size)

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity: Activity = controller.get()
        assertNotNull(activity)
        controller.pause().resume() // onResume 흐름도 한 번 더

        // 화면에 오늘/다음 근무와 다음 알람 문구가 그려졌는지
        val texts = collectTexts(activity)
        assertTrue(texts.any { it.contains("다음 알람까지") || it.contains("예약된 알람 없음") })
        assertTrue(texts.any { it.contains("버스 알람") })
        assertTrue(texts.any { it.contains("N75") })
        controller.pause().stop().destroy()
    }

    @Test
    fun rosterActivityRendersCalendar() {
        freshData()
        val controller = Robolectric.buildActivity(RosterActivity::class.java).setup()
        val activity = controller.get()
        val texts = collectTexts(activity)
        assertTrue(texts.any { it.contains("년") && it.contains("월") })
        assertTrue(texts.any { it.contains("근무") })
        controller.pause().stop().destroy()
    }

    @Test
    fun routeListAndEditActivitiesRender() {
        val data = freshData()
        val routeId = data.activeRoute()!!.id

        val list = Robolectric.buildActivity(RouteListActivity::class.java).setup()
        val listTexts = collectTexts(list.get())
        assertTrue(listTexts.any { it.contains("N75") })
        assertTrue(listTexts.any { it.contains("사용 중") })
        list.pause().stop().destroy()

        val intent = android.content.Intent(
            ApplicationProvider.getApplicationContext(),
            RouteEditActivity::class.java
        ).putExtra(RouteEditActivity.EXTRA_ROUTE_ID, routeId)
        val edit = Robolectric.buildActivity(RouteEditActivity::class.java, intent).setup()
        val editTexts = collectTexts(edit.get())
        assertTrue(editTexts.any { it.contains("1번") })
        assertTrue(editTexts.any { it.contains("120") })
        edit.pause().stop().destroy()
    }

    @Test
    fun routeWithoutSlotsStillSaves() {
        val data = freshData()
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        data.routes.add(Route(id = "route-701", number = "701", name = "테스트", slots = emptyList()))
        Store.save(ctx, data)

        val intent = android.content.Intent(ctx, RouteEditActivity::class.java)
            .putExtra(RouteEditActivity.EXTRA_ROUTE_ID, "route-701")
        val edit = Robolectric.buildActivity(RouteEditActivity::class.java, intent).setup()
        val texts = collectTexts(edit.get())
        assertTrue(texts.any { it.contains("아직 번수가 없습니다") })
        edit.pause().stop().destroy()
    }

    @Test
    fun alarmActivityShowsGenericFields() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val intent = android.content.Intent(ctx, AlarmActivity::class.java).apply {
            putExtra(AlarmScheduler.EXTRA_KIND, AlarmScheduler.KIND_TURN)
            putExtra(AlarmScheduler.EXTRA_ROUTE, "143")
            putExtra(AlarmScheduler.EXTRA_SLOT, "오후조")
            putExtra(AlarmScheduler.EXTRA_BUS, "1234")
            putExtra(AlarmScheduler.EXTRA_DEPART_MS, System.currentTimeMillis() + 3_600_000L)
            putExtra(AlarmScheduler.EXTRA_TURN_MS, System.currentTimeMillis() + 7_200_000L)
            putExtra(AlarmScheduler.EXTRA_LABEL, "회차출발 · 60초 전")
            putExtra(AlarmScheduler.EXTRA_AUTO_STOP_MS, 15_000L)
        }
        val controller = Robolectric.buildActivity(AlarmActivity::class.java, intent).setup()
        val texts = collectTexts(controller.get())
        assertTrue(texts.any { it.contains("회차출발") })
        assertTrue(texts.any { it.contains("143") && it.contains("오후조") && it.contains("1234") })
        controller.pause().stop().destroy()
    }

    @Test
    fun v1ExtrasStillRenderInAlarmScreen() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val intent = android.content.Intent(ctx, AlarmActivity::class.java).apply {
            putExtra(AlarmScheduler.EXTRA_KIND, AlarmScheduler.KIND_MORNING)
            putExtra(AlarmScheduler.LEGACY_EXTRA_SHIFT, 2)
            putExtra(AlarmScheduler.EXTRA_BUS, "7958")
            putExtra(AlarmScheduler.EXTRA_DEPART_MS, System.currentTimeMillis() + 7_200_000L)
        }
        val controller = Robolectric.buildActivity(AlarmActivity::class.java, intent).setup()
        val texts = collectTexts(controller.get())
        assertTrue(texts.any { it.contains("2번") && it.contains("7958") })
        controller.pause().stop().destroy()
    }

    private fun collectTexts(root: Activity): List<String> {
        val out = ArrayList<String>()
        val content = root.findViewById<android.view.View>(android.R.id.content) ?: return out
        fun walk(v: android.view.View) {
            if (v is android.widget.TextView) v.text?.toString()?.let { out.add(it) }
            if (v is android.widget.EditText) v.text?.toString()?.let { out.add(it) }
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(content)
        return out
    }

    @Test
    fun rosterMarksTodayDutyFromPreset() {
        val data = freshData()
        // 2026-11-26 은 1번 근무 (내장 승무표)
        val duty = data.assignment(LocalDate.parse("2026-11-26"))
        assertNotNull(duty)
        assertEquals("1번", duty!!.second.name)
        assertEquals("7960", data.busOf(LocalDate.parse("2026-11-26")))
    }
}
