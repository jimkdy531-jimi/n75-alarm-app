package com.kimdongyun.n75alarm

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/** 노선 목록: 추가·수정·삭제, 사용할 노선 선택. */
class RouteListActivity : AppCompatActivity() {

    private var data: AppData? = null
    private lateinit var listHost: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (sv, box) = Ui.scrolling(this)
        setContentView(sv)

        val top = Ui.row(this)
        top.addView(
            Ui.button(this, "← 뒤로", primary = false, sizeSp = 17f) { finish() },
            Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        top.addView(
            Ui.text(this, "  노선", 30f, R.color.text, bold = true),
            Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f)
        )
        box.addView(top)
        box.addView(
            Ui.text(this, "노선을 추가하고 번수·출발/회차 시각·알림 시점을 정합니다.", 16f, R.color.text_dim),
            Ui.mp(Ui.dp(this, 6f))
        )

        box.addView(
            Ui.button(this, "＋ 새 노선 추가", sizeSp = 20f) { newRouteDialog() },
            Ui.mp(Ui.dp(this, 16f))
        )

        listHost = Ui.column(this)
        box.addView(listHost, Ui.mp(Ui.dp(this, 12f)))
    }

    override fun onResume() {
        super.onResume()
        data = runCatching { Store.load(this) }.getOrNull()
        render()
    }

    private fun render() {
        val d = data ?: return
        listHost.removeAllViews()
        if (d.routes.isEmpty()) {
            val card = Ui.card(this)
            card.addView(Ui.text(this, "등록된 노선이 없습니다", 22f, R.color.text, bold = true))
            card.addView(Ui.text(this, "[＋ 새 노선 추가]를 눌러 노선 번호와 번수를 등록하세요.", 17f, R.color.text_dim), Ui.mp(Ui.dp(this, 6f)))
            listHost.addView(card)
            return
        }
        for ((idx, route) in d.routes.withIndex()) {
            val card = Ui.card(this)
            val head = Ui.row(this)
            head.addView(
                Ui.text(this, route.number, 26f, R.color.accent, bold = true),
                Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f)
            )
            if (route.id == d.activeRouteId) {
                head.addView(
                    Ui.text(this, "사용 중", 16f, R.color.ok, bold = true).apply {
                        background = ContextCompat.getDrawable(this@RouteListActivity, R.drawable.bg_chip)
                        setPadding(Ui.dp(this@RouteListActivity, 10f), Ui.dp(this@RouteListActivity, 6f), Ui.dp(this@RouteListActivity, 10f), Ui.dp(this@RouteListActivity, 6f))
                    }
                )
            }
            card.addView(head)
            if (route.name.isNotBlank()) card.addView(Ui.text(this, route.name, 19f, R.color.text), Ui.mp(Ui.dp(this, 2f)))
            if (route.memo.isNotBlank()) card.addView(Ui.text(this, route.memo, 16f, R.color.text_dim), Ui.mp(Ui.dp(this, 4f)))
            card.addView(
                Ui.text(
                    this,
                    "번수 ${route.slots.size}개 · 모닝콜 출발 ${route.morningLeadMin}분 전 · 회차 ${route.turnLeadSec}초 전 · 자동 종료 ${route.autoStopSec}초",
                    16f, R.color.text_dim
                ),
                Ui.mp(Ui.dp(this, 6f))
            )
            val first = route.slots.firstOrNull()
            if (first != null) {
                card.addView(
                    Ui.text(
                        this,
                        "예) ${first.name} 출발 ${first.depart}" +
                            (if (first.turns.isNotEmpty()) " · 회차 " + first.turns.joinToString(", ") else ""),
                        16f, R.color.text_faint
                    ),
                    Ui.mp(Ui.dp(this, 2f))
                )
            }

            val actions = Ui.row(this)
            if (route.id != d.activeRouteId) {
                actions.addView(
                    Ui.button(this, "이 노선 사용", sizeSp = 17f) {
                        d.activeRouteId = route.id
                        Store.save(this, d)
                        runCatching { AlarmScheduler.rescheduleAll(this) }
                        render()
                    },
                    Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f)
                )
                actions.addView(View(this), LinearLayout.LayoutParams(Ui.dp(this, 8f), 1))
            }
            actions.addView(
                Ui.button(this, "수정", primary = false, sizeSp = 17f) { openEditor(route.id) },
                Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f)
            )
            actions.addView(View(this), LinearLayout.LayoutParams(Ui.dp(this, 8f), 1))
            actions.addView(
                Ui.button(this, "삭제", danger = true, sizeSp = 17f) { confirmDelete(route) },
                Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f)
            )
            card.addView(actions, Ui.mp(Ui.dp(this, 12f)))
            listHost.addView(card, Ui.mp(Ui.dp(this, 10f)))
        }
    }

    private fun openEditor(routeId: String) {
        startActivity(
            Intent(this, RouteEditActivity::class.java).putExtra(RouteEditActivity.EXTRA_ROUTE_ID, routeId)
        )
    }

    private fun newRouteDialog() {
        val d = data ?: return
        val box = Ui.column(this)
        box.setPadding(Ui.dp(this, 18f), Ui.dp(this, 10f), Ui.dp(this, 18f), Ui.dp(this, 10f))
        box.addView(Ui.text(this, "노선 번호", 17f, R.color.text_dim))
        val edNumber = Ui.edit(this, "예: 701, 143, M7111, N75")
        box.addView(edNumber)
        box.addView(Ui.text(this, "노선 이름 (선택)", 17f, R.color.text_dim), Ui.mp(Ui.dp(this, 10f)))
        val edName = Ui.edit(this, "예: 한남버스 심야")
        box.addView(edName)

        val dlg = AlertDialog.Builder(this)
            .setTitle("새 노선 추가")
            .setView(box)
            .setNegativeButton("취소", null)
            .setPositiveButton("추가", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val number = edNumber.text.toString().trim()
                if (number.isBlank()) {
                    Ui.toast(this, "노선 번호를 적어 주세요")
                    return@setOnClickListener
                }
                var id = AppJson.routeIdFor(number)
                if (d.routes.any { it.id == id }) id = "$id-${System.currentTimeMillis() % 10000}"
                val route = Route(
                    id = id,
                    number = number,
                    name = edName.text.toString().trim(),
                    slots = listOf(ShiftSlot(id = AppJson.slotIdFor("1번"), name = "1번", depart = "09:00"))
                )
                d.routes.add(route)
                d.activeRouteId = route.id
                Store.save(this, d)
                runCatching { AlarmScheduler.rescheduleAll(this) }
                dlg.dismiss()
                render()
                openEditor(route.id)
            }
        }
        dlg.show()
    }

    private fun confirmDelete(route: Route) {
        val d = data ?: return
        val used = d.roster.count { it.value.routeId == route.id }
        AlertDialog.Builder(this)
            .setTitle("${route.number} 노선 삭제")
            .setMessage("노선과 번수 설정이 지워집니다.\n이 노선으로 등록된 근무 ${used}일도 함께 지워집니다.")
            .setPositiveButton("삭제") { _, _ ->
                d.routes.removeAll { it.id == route.id }
                val it = d.roster.entries.iterator()
                while (it.hasNext()) if (it.next().value.routeId == route.id) it.remove()
                if (d.activeRouteId == route.id) d.activeRouteId = d.routes.firstOrNull()?.id ?: ""
                Store.save(this, d)
                runCatching { AlarmScheduler.rescheduleAll(this) }
                render()
            }
            .setNegativeButton("취소", null)
            .show()
    }
}
