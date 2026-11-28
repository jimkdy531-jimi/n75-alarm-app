package com.kimdongyun.n75alarm

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 시스템 글꼴을 크게 키운(노안 설정) 좁은 화면에서 글자가 잘리거나 찌그러지지 않는지 확인한다.
 *
 * - 기준 기기: Galaxy A16 (360dp 폭, xhdpi=2.0)
 * - 글꼴 배율 1.3(사용자 현재 설정)과 1.6(최대에 가까운 설정) 두 가지로 모든 화면을 그린다.
 * - 각 화면의 글자 칸(위치·폭·줄 수·글자 크기)을 계산해 잘리거나 찌그러진 곳이 없는지 검사하고,
 *   결과를 build/large-font-screens 폴더의 txt 파일로 남긴다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-xhdpi")
class LargeFontLayoutTest {

    private val outDir = File("build/large-font-screens").apply { mkdirs() }

    @Before
    fun requireRobolectricRuntime() {
        Assume.assumeTrue(
            "ROBOLECTRIC_JAR_DIR 가 없어 큰 글씨 레이아웃 테스트를 건너뜁니다",
            !System.getenv("ROBOLECTRIC_JAR_DIR").isNullOrBlank()
        )
    }

    private fun fontScale(scale: Float) {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val dm = ctx.resources.displayMetrics
        dm.scaledDensity = dm.density * scale
        val cfg = ctx.resources.configuration
        cfg.fontScale = scale
        @Suppress("DEPRECATION")
        ctx.resources.updateConfiguration(cfg, dm)
    }

    private fun freshData(): AppData {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        Store.file(ctx).delete()
        ctx.getSharedPreferences("bus_alarm_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        return Store.load(ctx)
    }

    /** 화면을 기기 폭 그대로 배치하고, 글자마다 실제 칸 크기·줄 수·글자 크기를 기록한다. */
    private fun layoutAndDump(activity: Activity, name: String) {
        val dm = activity.resources.displayMetrics
        val w = (360 * dm.density).toInt()
        val h = (780 * dm.density).toInt()
        val decor = activity.window.decorView
        decor.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        decor.layout(0, 0, w, h)
        val sb = StringBuilder("screen=$name width=${w}px height=${h}px density=${dm.density} fontScale=${dm.scaledDensity / dm.density}\n")
        for (tv in textViews(decor)) {
            val txt = tv.text?.toString()?.replace("\n", "\\n") ?: continue
            if (txt.isBlank() || tv.visibility != View.VISIBLE) continue
            sb.append(
                "y=${tv.top} x=${tv.left} w=${tv.width} h=${tv.height} lines=${tv.layout?.lineCount} " +
                    "textPx=${String.format("%.0f", tv.textSize)} '${txt}'\n"
            )
        }
        File(outDir, "$name.txt").writeText(sb.toString())
    }

    private fun textViews(root: View): List<TextView> {
        val out = ArrayList<TextView>()
        fun walk(v: View) {
            if (v is TextView) out.add(v)
            if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
        }
        walk(root)
        return out
    }

    private fun find(root: View, text: String): TextView =
        textViews(root).first { it.text.toString().contains(text) && it.visibility == View.VISIBLE }

    /** 글자 칸보다 글이 길어 잘리거나, 폭이 한 글자만큼도 안 되는 칸이 있는지 본다. */
    private fun assertNothingClipped(activity: Activity, label: String) {
        val problems = ArrayList<String>()
        for (tv in textViews(activity.window.decorView)) {
            val txt = tv.text?.toString() ?: continue
            if (txt.isBlank() || tv.visibility != View.VISIBLE) continue
            val l = tv.layout
            if (l == null) {
                problems.add("$label: 레이아웃 없음 '$txt'")
                continue
            }
            val contentH = tv.height - tv.compoundPaddingTop - tv.compoundPaddingBottom
            if (l.height > contentH + 2) {
                problems.add("$label: 세로 잘림 '$txt' (글자 ${l.height}px > 칸 ${contentH}px)")
            }
            val contentW = tv.width - tv.compoundPaddingLeft - tv.compoundPaddingRight
            for (i in 0 until l.lineCount) {
                if (l.getLineWidth(i) > contentW + 2) {
                    problems.add("$label: 가로 잘림 '$txt' ${l.getLineWidth(i)}px > ${contentW}px")
                }
            }
            // 폭이 거의 0 인 칸 (예전 상단 '버스 알람' 이 옆 칸에 밀려 찌그러지던 증상)
            if (tv.width < Ui.dp(tv.context, 12f)) {
                problems.add("$label: 폭이 0에 가까움 '$txt' (${tv.width}px)")
            }
            // 부모 밖으로 넘치는 칸
            if (tv.parent is View && (tv.right > (tv.parent as View).width + 2)) {
                problems.add("$label: 부모 폭 초과 '$txt'")
            }
        }
        assertTrue("$label — ${problems.joinToString(" / ")}", problems.isEmpty())
    }

    @Test
    fun mainScreenAtFontScale13() {
        fontScale(1.3f)
        assertEquals("N75", freshData().activeRoute()!!.number)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        layoutAndDump(activity, "1-main-130")

        val title = find(activity.window.decorView, "버스 알람")
        assertEquals("상단 제목은 한 줄이어야 합니다", 1, title.layout.lineCount)
        assertTrue(
            "상단 제목은 화면 폭 전체를 써야 합니다(옆 칸에 밀리지 않게)",
            title.width >= activity.window.decorView.width - Ui.dp(activity, 40f)
        )
        val badge = find(activity.window.decorView, "🚌")
        assertTrue("노선 선택은 제목 아래에 있어야 합니다", badge.top >= title.bottom)
        assertTrue("노선 선택은 두 줄까지", badge.layout.lineCount <= 2)
        assertNothingClipped(activity, "메인(1.3배)")
        controller.pause().stop().destroy()
    }

    @Test
    fun mainScreenAtFontScale16() {
        fontScale(1.6f)
        freshData()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        layoutAndDump(activity, "2-main-160")
        val title = find(activity.window.decorView, "버스 알람")
        assertEquals("상단 제목은 한 줄이어야 합니다", 1, title.layout.lineCount)
        assertTrue("상단 제목은 화면 폭 전체를 써야 합니다", title.width >= activity.window.decorView.width - Ui.dp(activity, 40f))
        assertNothingClipped(activity, "메인(1.6배)")
        controller.pause().stop().destroy()
    }

    @Test
    fun rosterCalendarAtFontScale13() {
        fontScale(1.3f)
        freshData()
        val controller = Robolectric.buildActivity(RosterActivity::class.java).setup()
        val activity = controller.get()
        layoutAndDump(activity, "3-roster-130")
        assertNothingClipped(activity, "근무표(1.3배)")
        controller.pause().stop().destroy()
    }

    @Test
    fun routeListAndEditAtFontScale13() {
        fontScale(1.3f)
        val data = freshData()
        val routeId = data.activeRoute()!!.id

        val list = Robolectric.buildActivity(RouteListActivity::class.java).setup()
        layoutAndDump(list.get(), "4-routelist-130")
        assertNothingClipped(list.get(), "노선 목록(1.3배)")
        list.pause().stop().destroy()

        val intent = android.content.Intent(
            ApplicationProvider.getApplicationContext(), RouteEditActivity::class.java
        ).putExtra(RouteEditActivity.EXTRA_ROUTE_ID, routeId)
        val edit = Robolectric.buildActivity(RouteEditActivity::class.java, intent).setup()
        layoutAndDump(edit.get(), "5-rouceedit-130")
        assertNothingClipped(edit.get(), "노선 설정(1.3배)")
        edit.pause().stop().destroy()
    }

    @Test
    fun alarmScreenAtFontScale13() {
        fontScale(1.3f)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val intent = android.content.Intent(ctx, AlarmActivity::class.java).apply {
            putExtra(AlarmScheduler.EXTRA_KIND, AlarmScheduler.KIND_MORNING)
            putExtra(AlarmScheduler.EXTRA_ROUTE, "N75")
            putExtra(AlarmScheduler.EXTRA_SLOT, "1번")
            putExtra(AlarmScheduler.EXTRA_BUS, "7958")
            putExtra(AlarmScheduler.EXTRA_DEPART_MS, System.currentTimeMillis() + 7_200_000L)
            putExtra(AlarmScheduler.EXTRA_TURN_MS, System.currentTimeMillis() + 9_000_000L)
        }
        val controller = Robolectric.buildActivity(AlarmActivity::class.java, intent).setup()
        val activity = controller.get()
        layoutAndDump(activity, "6-alarm-130")
        assertNothingClipped(activity, "알람 화면(1.3배)")
        controller.pause().stop().destroy()
    }
}
