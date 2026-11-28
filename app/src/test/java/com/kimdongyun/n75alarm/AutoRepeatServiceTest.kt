package com.kimdongyun.n75alarm

import android.app.AlarmManager
import android.app.Activity
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import java.time.Duration

/**
 * v2.0.2 모닝콜 자동 재알림 — 실제 서비스 타임아웃·알람 예약·직접 끄기를 확인한다.
 *
 *  - 모닝콜이 5분 타임아웃으로 끝나면 출발 전이면 스누즈 알람이 예약된다
 *  - 출발 시각을 넘기면 예약하지 않는다
 *  - 사용자가 '끄기'(ACTION_STOP)를 누르면 예약된 스누즈가 취소된다
 *  - 회차 알람·테스트 알람은 타임아웃 뒤 예약이 없다
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutoRepeatServiceTest {

    private lateinit var ctx: Context
    private val minute = 60_000L

    @Before
    fun requireRobolectricRuntime() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 서비스 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
        ctx = ApplicationProvider.getApplicationContext()
        ctx.getSharedPreferences("bus_alarm_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        alarms().cancelAll(ctx)
    }

    private fun alarms(): AlarmScheduler = AlarmScheduler

    private fun shadowAlarms() =
        shadowOf(ctx.getSystemService(AlarmManager::class.java)).scheduledAlarms

    private fun extras(kind: String, departMs: Long, autoStopMs: Long = 0L) = Intent().apply {
        putExtra(AlarmScheduler.EXTRA_KIND, kind)
        putExtra(AlarmScheduler.EXTRA_ROUTE, "N75")
        putExtra(AlarmScheduler.EXTRA_SLOT, "1번")
        putExtra(AlarmScheduler.EXTRA_BUS, "7960")
        putExtra(AlarmScheduler.EXTRA_DATE, "2026-11-28")
        putExtra(AlarmScheduler.EXTRA_DEPART_MS, departMs)
        putExtra(AlarmScheduler.EXTRA_TURN_MS, 0L)
        putExtra(AlarmScheduler.EXTRA_LABEL, "")
        putExtra(AlarmScheduler.EXTRA_AUTO_STOP_MS, autoStopMs)
    }

    private fun startService(intent: Intent): ServiceController<AlarmService> =
        Robolectric.buildService(AlarmService::class.java, intent).create().startCommand(0, 0)

    private fun ring(kind: String, departMs: Long, autoStopMs: Long = 0L) =
        startService(Intent(ctx, AlarmService::class.java).apply {
            action = AlarmService.ACTION_START
            putExtras(extras(kind, departMs, autoStopMs))
        })

    private fun idleRingWindow() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(5))
    }

    @Test
    fun morningTimeoutSchedulesNextRepeat() {
        val depart = System.currentTimeMillis() + 120 * minute
        val startAt = System.currentTimeMillis()
        ring(AlarmScheduler.KIND_MORNING, depart)
        assertTrue("알람이 울리는 동안에는 재알림 예약이 없습니다", shadowAlarms().isEmpty())

        idleRingWindow()

        val scheduled = shadowAlarms()
        assertEquals("5분 타임아웃 뒤 한 건이 예약돼야 합니다", 1, scheduled.size)
        val at = scheduled[0].triggerAtTime
        assertTrue(
            "재알림은 약 5분 뒤여야 합니다 (실제 ${(at - startAt) / 1000}초)",
            at >= startAt + 5 * minute - 30_000L && at <= startAt + 5 * minute + 30_000L
        )
        assertEquals("재알림 횟수가 1로 기록됩니다", 1, AlarmScheduler.autoRepeatCount(ctx))
    }

    @Test
    fun repeatChainKeepsGoingAndStopsBeforeDeparture() {
        val depart = System.currentTimeMillis() + 20 * minute
        ring(AlarmScheduler.KIND_MORNING, depart)
        idleRingWindow()
        assertEquals(1, shadowAlarms().size)

        // 예약된 스누즈가 울린 상황을 재현
        val snooze = startService(Intent(ctx, AlarmService::class.java).apply {
            action = AlarmService.ACTION_START
            putExtras(extras(AlarmScheduler.KIND_SNOOZE, depart))
        })
        idleRingWindow()
        assertEquals("스누즈도 5분 뒤 다시 예약합니다", 1, shadowAlarms().size)
        assertEquals(2, AlarmScheduler.autoRepeatCount(ctx))
        snooze.destroy()
    }

    @Test
    fun noRepeatWhenDepartureIsNear() {
        val depart = System.currentTimeMillis() + 2 * minute
        ring(AlarmScheduler.KIND_MORNING, depart)
        idleRingWindow()
        assertTrue("출발 시각을 넘기면 재알림하지 않습니다", shadowAlarms().isEmpty())
        assertEquals(0, AlarmScheduler.autoRepeatCount(ctx))
    }

    @Test
    fun userStopCancelsPendingRepeat() {
        val depart = System.currentTimeMillis() + 120 * minute
        // 5분 타임아웃으로 걸려 있던 자동 재알림
        ring(AlarmScheduler.KIND_MORNING, depart)
        idleRingWindow()
        assertEquals(1, shadowAlarms().size)

        // 사용자가 '끄기'를 직접 누름
        val stop = startService(
            Intent(ctx, AlarmService::class.java).setAction(AlarmService.ACTION_STOP)
        )

        assertTrue("직접 끄면 예약된 재알림이 모두 취소됩니다", shadowAlarms().isEmpty())
        assertEquals("재알림 횟수도 초기화됩니다", 0, AlarmScheduler.autoRepeatCount(ctx))
        assertNotNull(stop.get())
        stop.destroy()
    }

    @Test
    fun scheduleRebuildKeepsPendingRepeat() {
        // 5분 타임아웃으로 걸린 자동 재알림은 근무표를 다시 걸어도(취소+재예약) 살아 있어야 한다
        val depart = System.currentTimeMillis() + 120 * minute
        ring(AlarmScheduler.KIND_MORNING, depart)
        idleRingWindow()
        assertEquals(1, shadowAlarms().size)

        AlarmScheduler.cancelAll(ctx)
        assertEquals("근무표 재예약은 예약된 자동 재알림을 건드리지 않습니다", 1, shadowAlarms().size)
    }

    @Test
    fun turningMorningOffCancelsPendingRepeat() {
        val depart = System.currentTimeMillis() + 120 * minute
        ring(AlarmScheduler.KIND_MORNING, depart)
        idleRingWindow()
        assertEquals(1, shadowAlarms().size)

        AlarmScheduler.setMorningOn(ctx, false)
        assertTrue("모닝콜을 끄면 자동 재알림도 멈춥니다", shadowAlarms().isEmpty())
        assertEquals(0, AlarmScheduler.autoRepeatCount(ctx))
        AlarmScheduler.setMorningOn(ctx, true)
    }

    @Test
    fun turnAlarmNeverRepeats() {
        ring(AlarmScheduler.KIND_TURN, System.currentTimeMillis() + 120 * minute, autoStopMs = 15_000L)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(20))
        assertTrue("회차 알람은 재알림하지 않습니다", shadowAlarms().isEmpty())
    }

    @Test
    fun testAlarmNeverRepeats() {
        ring(AlarmScheduler.KIND_TEST, System.currentTimeMillis() + 3_600_000L)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(25))
        assertTrue("테스트 알람은 재알림하지 않습니다", shadowAlarms().isEmpty())
    }

    @Test
    fun notificationAndAlarmScreenAnnounceRepeat() {
        // 알림 문구
        val b = android.os.Bundle()
        extras(AlarmScheduler.KIND_MORNING, System.currentTimeMillis() + 3_600_000L)
            .extras!!.let { b.putAll(it) }
        val body = AlarmText.body(b, AlarmScheduler.snoozeMinutes(ctx))
        assertTrue("알림에 자동 재알림 안내: $body", body.contains("끄기 전까지 5분 간격 자동 재알림"))

        // 회차 알람 문구에는 넣지 않는다
        val turnBody = AlarmText.body(b, 0)
        assertTrue(!turnBody.contains("자동 재알림"))

        // 알람 화면
        val intent = Intent(ctx, AlarmActivity::class.java).apply {
            putExtras(extras(AlarmScheduler.KIND_MORNING, System.currentTimeMillis() + 3_600_000L))
        }
        val controller = Robolectric.buildActivity(AlarmActivity::class.java, intent).setup()
        val texts = texts(controller.get())
        assertTrue(
            "알람 화면에 자동 재알림 안내: $texts",
            texts.any { it.contains("끄기 전까지 5분 간격 자동 재알림") }
        )
        controller.pause().stop().destroy()
    }

    @Test
    fun turnAlarmScreenStillShowsAutoStopOnly() {
        val intent = Intent(ctx, AlarmActivity::class.java).apply {
            putExtras(
                extras(
                    AlarmScheduler.KIND_TURN, System.currentTimeMillis() + 3_600_000L,
                    autoStopMs = 15_000L
                )
            )
        }
        val controller = Robolectric.buildActivity(AlarmActivity::class.java, intent).setup()
        val texts = texts(controller.get())
        assertTrue(texts.any { it.contains("자동으로 꺼집니다") })
        assertTrue("회차 알람 화면에는 재알림 안내가 없습니다: $texts", texts.none { it.contains("자동 재알림") })
        controller.pause().stop().destroy()
    }

    private fun texts(root: Activity): List<String> {
        val out = ArrayList<String>()
        val content = root.findViewById<android.view.View>(android.R.id.content) ?: return out
        fun walk(v: android.view.View) {
            if (v is android.widget.TextView) v.text?.toString()?.let { out.add(it) }
            if (v is android.view.ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(content)
        return out
    }
}
