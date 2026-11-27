package com.kimdongyun.n75alarm

import android.app.AlertDialog
import android.content.DialogInterface
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

/** 노선 하나의 설정: 번호·이름·메모, 알림 시점, 번수(근무조) 목록. */
class RouteEditActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_ROUTE_ID = "route_id"
    }

    private var data: AppData? = null
    private var routeIndex = -1
    private var route: Route? = null
    private var slots: MutableList<ShiftSlot> = ArrayList()

    private lateinit var edNumber: EditText
    private lateinit var edName: EditText
    private lateinit var edMemo: EditText
    private lateinit var edMorning: EditText
    private lateinit var edTurnLead: EditText
    private lateinit var edAutoStop: EditText
    private lateinit var slotsHost: LinearLayout
    private lateinit var tvSummary: android.widget.TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val d = runCatching { Store.load(this) }.getOrNull()
        val id = intent.getStringExtra(EXTRA_ROUTE_ID)
        val idx = d?.routes?.indexOfFirst { it.id == id } ?: -1
        if (d == null || idx < 0) {
            Ui.toast(this, "노선을 찾을 수 없습니다")
            finish()
            return
        }
        data = d
        routeIndex = idx
        route = d.routes[idx]
        slots = d.routes[idx].slots.toMutableList()

        val (sv, box) = Ui.scrolling(this)
        setContentView(sv)
        val r = route!!

        val top = Ui.row(this)
        top.addView(
            Ui.button(this, "← 뒤로", primary = false, sizeSp = 17f) { finish() },
            Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        top.addView(
            Ui.text(this, "  ${r.number} 설정", 28f, R.color.text, bold = true),
            Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f)
        )
        box.addView(top)

        val info = Ui.card(this)
        info.addView(Ui.text(this, "노선 번호", 17f, R.color.text_dim))
        edNumber = Ui.edit(this, "예: 701, N75", value = r.number)
        info.addView(edNumber)
        info.addView(Ui.text(this, "노선 이름 (선택)", 17f, R.color.text_dim), Ui.mp(Ui.dp(this, 10f)))
        edName = Ui.edit(this, "예: 한남버스 심야", value = r.name)
        info.addView(edName)
        info.addView(Ui.text(this, "메모 (회사·차고지 등)", 17f, R.color.text_dim), Ui.mp(Ui.dp(this, 10f)))
        edMemo = Ui.edit(this, "예: 한남버스 만리동 차고지", value = r.memo)
        info.addView(edMemo)
        box.addView(info, Ui.mp(Ui.dp(this, 12f)))

        val alarm = Ui.card(this)
        alarm.addView(Ui.text(this, "알림 시점", 22f, R.color.text, bold = true))
        alarm.addView(Ui.text(this, "출근 모닝콜 (출발 몇 분 전)", 17f, R.color.text_dim), Ui.mp(Ui.dp(this, 10f)))
        edMorning = Ui.edit(this, "120", InputType.TYPE_CLASS_NUMBER, r.morningLeadMin.toString())
        alarm.addView(edMorning)
        alarm.addView(
            presetRow(edMorning, listOf("30" to "30분", "60" to "1시간", "90" to "90분", "120" to "2시간")),
            Ui.mp(Ui.dp(this, 6f))
        )
        alarm.addView(Ui.text(this, "회차 알람 (회차 몇 초 전)", 17f, R.color.text_dim), Ui.mp(Ui.dp(this, 12f)))
        edTurnLead = Ui.edit(this, "90", InputType.TYPE_CLASS_NUMBER, r.turnLeadSec.toString())
        alarm.addView(edTurnLead)
        alarm.addView(
            presetRow(edTurnLead, listOf("30" to "30초", "60" to "60초", "90" to "90초", "180" to "3분", "300" to "5분")),
            Ui.mp(Ui.dp(this, 6f))
        )
        alarm.addView(Ui.text(this, "회차 알람 자동 종료 (초 · 0이면 안 끔)", 17f, R.color.text_dim), Ui.mp(Ui.dp(this, 12f)))
        edAutoStop = Ui.edit(this, "15", InputType.TYPE_CLASS_NUMBER, r.autoStopSec.toString())
        alarm.addView(edAutoStop)
        alarm.addView(
            presetRow(edAutoStop, listOf("0" to "안 끔", "10" to "10초", "15" to "15초", "30" to "30초")),
            Ui.mp(Ui.dp(this, 6f))
        )
        box.addView(alarm, Ui.mp(Ui.dp(this, 12f)))

        box.addView(
            Ui.text(this, "번수 (근무조)", 22f, R.color.text, bold = true),
            Ui.mp(Ui.dp(this, 18f))
        )
        box.addView(
            Ui.text(this, "번수마다 출발 시각과 회차·교대 시각을 여러 개 넣을 수 있습니다.", 16f, R.color.text_dim),
            Ui.mp(Ui.dp(this, 4f))
        )
        slotsHost = Ui.column(this)
        box.addView(slotsHost, Ui.mp(Ui.dp(this, 8f)))

        box.addView(
            Ui.button(this, "＋ 번수 추가", primary = false, sizeSp = 19f) { editSlot(null) },
            Ui.mp(Ui.dp(this, 6f))
        )

        tvSummary = Ui.text(this, "", 16f, R.color.text_dim)
        box.addView(tvSummary, Ui.mp(Ui.dp(this, 12f)))

        box.addView(
            Ui.button(this, "💾 저장하고 닫기", sizeSp = 21f) { persist(finishAfter = true) },
            Ui.mp(Ui.dp(this, 14f))
        )

        renderSlots()
    }

    private fun presetRow(edit: EditText, values: List<Pair<String, String>>): LinearLayout {
        val row = Ui.row(this)
        for ((v, label) in values) {
            row.addView(
                Ui.button(this, label, primary = false, sizeSp = 15f) { edit.setText(v) },
                Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f)
            )
            row.addView(View(this), LinearLayout.LayoutParams(Ui.dp(this, 4f), 1))
        }
        return row
    }

    private fun renderSlots() {
        slotsHost.removeAllViews()
        if (slots.isEmpty()) {
            slotsHost.addView(
                Ui.text(this, "아직 번수가 없습니다. [＋ 번수 추가]를 눌러 주세요.", 17f, R.color.text_dim)
            )
        }
        for ((i, s) in slots.withIndex()) {
            val card = Ui.card(this)
            card.background = ContextCompat.getDrawable(this, R.drawable.bg_chip)
            val row = Ui.row(this)
            val col = Ui.column(this)
            col.addView(Ui.text(this, s.name, 22f, R.color.accent, bold = true))
            col.addView(
                Ui.text(
                    this,
                    (if (s.bus.isNotBlank()) "차번 ${s.bus} · " else "") +
                        "출발 ${s.depart}" + (if (s.departDayOffset > 0) " (다음 날)" else ""),
                    17f, R.color.text
                ),
                Ui.mp(Ui.dp(this, 2f))
            )
            col.addView(
                Ui.text(
                    this,
                    if (s.turns.isEmpty()) "회차 시각 없음" else "회차 " + s.turns.joinToString(", "),
                    16f, R.color.text_dim
                ),
                Ui.mp(Ui.dp(this, 2f))
            )
            row.addView(col, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f))
            val btns = Ui.column(this)
            btns.addView(Ui.button(this, "수정", primary = false, sizeSp = 15f) { editSlot(i) })
            btns.addView(Ui.button(this, "삭제", danger = true, sizeSp = 15f) { confirmDeleteSlot(i) }, Ui.mp(Ui.dp(this, 6f)))
            row.addView(btns, Ui.lp(Ui.dp(this, 78f), ViewGroup.LayoutParams.WRAP_CONTENT))
            card.addView(row)
            slotsHost.addView(card, Ui.mp(Ui.dp(this, 8f)))
        }

        val d = data
        val used = d?.roster?.count { it.value.routeId == route?.id } ?: 0
        tvSummary.text = "이 노선으로 등록된 근무 ${used}일 · 번수 ${slots.size}개"
    }

    private fun uniqueSlotId(name: String): String {
        val base = AppJson.slotIdFor(name)
        if (slots.none { it.id == base }) return base
        var n = 2
        while (slots.any { it.id == "$base-$n" }) n++
        return "$base-$n"
    }

    private fun editSlot(index: Int?) {
        val base = if (index != null) slots[index] else ShiftSlot(id = "", name = "", depart = "09:00")
        val turns = ArrayList(base.turns)
        var nextDay = base.departDayOffset > 0

        val box = Ui.column(this)
        box.setPadding(Ui.dp(this, 18f), Ui.dp(this, 8f), Ui.dp(this, 18f), Ui.dp(this, 8f))

        box.addView(Ui.text(this, "번수 이름", 17f, R.color.text_dim))
        val edName = Ui.edit(this, "예: 1번, 오전조", value = if (index != null) base.name else "${slots.size + 1}번")
        box.addView(edName)
        box.addView(Ui.text(this, "차번 (선택)", 17f, R.color.text_dim), Ui.mp(Ui.dp(this, 10f)))
        val edBus = Ui.edit(this, "예: 7960", value = base.bus)
        box.addView(edBus)
        box.addView(Ui.text(this, "출발 시각", 17f, R.color.text_dim), Ui.mp(Ui.dp(this, 10f)))
        val edDepart = Ui.edit(this, "예: 23:00", value = base.depart)
        box.addView(edDepart)
        val (swRow, sw) = Ui.switchRow(this, "자정 넘겨 출발 (다음 날)", nextDay) { v -> nextDay = v }
        box.addView(swRow)

        box.addView(Ui.text(this, "회차·교대 시각 (0개 이상)", 17f, R.color.text_dim), Ui.mp(Ui.dp(this, 10f)))
        val turnHost = Ui.column(this)
        box.addView(turnHost)

        fun renderTurns() {
            turnHost.removeAllViews()
            if (turns.isEmpty()) {
                turnHost.addView(Ui.text(this, "아직 없습니다 (아래에서 추가)", 16f, R.color.text_faint))
            }
            for (i in turns.indices) {
                val row = Ui.row(this)
                row.addView(
                    Ui.text(this, "회차 ${i + 1} · ${turns[i]}", 19f, R.color.text),
                    Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f)
                )
                row.addView(
                    Ui.button(this, "✕", primary = false, sizeSp = 16f) {
                        turns.removeAt(i)
                        renderTurns()
                    },
                    Ui.lp(Ui.dp(this, 56f), ViewGroup.LayoutParams.WRAP_CONTENT)
                )
                turnHost.addView(row, Ui.mp(Ui.dp(this, 4f)))
            }
        }
        renderTurns()

        val addRow = Ui.row(this)
        val edTurn = Ui.edit(this, "예: 01:35 또는 14:30:30")
        addRow.addView(edTurn, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f))
        addRow.addView(
            Ui.button(this, "추가", primary = false, sizeSp = 16f) {
                val t = SlotTime.parse(edTurn.text.toString())
                if (t == null) {
                    Ui.toast(this, "시각을 01:35 형식으로 적어 주세요")
                } else {
                    turns.add(SlotTime.norm(t))
                    edTurn.setText("")
                    renderTurns()
                }
            },
            Ui.lp(Ui.dp(this, 76f), ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        box.addView(addRow, Ui.mp(Ui.dp(this, 6f)))

        val dlg = AlertDialog.Builder(this)
            .setTitle(if (index != null) "번수 수정" else "번수 추가")
            .setView(box)
            .setNegativeButton("취소", null)
            .setPositiveButton("저장", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val name = edName.text.toString().trim().ifBlank { "${slots.size + 1}번" }
                val depart = SlotTime.norm(edDepart.text.toString())
                if (SlotTime.parse(depart) == null) {
                    Ui.toast(this, "출발 시각을 23:00 형식으로 적어 주세요")
                    return@setOnClickListener
                }
                val slot = ShiftSlot(
                    id = if (index != null) slots[index].id else uniqueSlotId(name),
                    name = name,
                    bus = edBus.text.toString().trim(),
                    depart = depart,
                    departDayOffset = if (nextDay) 1 else 0,
                    turns = turns.sortedBy { SlotTime.parse(it)?.toSecondOfDay() ?: 0 }
                )
                if (index != null) slots[index] = slot else slots.add(slot)
                dlg.dismiss()
                persist()
            }
        }
        dlg.show()
    }

    private fun confirmDeleteSlot(index: Int) {
        val slot = slots[index]
        val d = data ?: return
        val used = d.roster.count { it.value.routeId == route?.id && it.value.slotId == slot.id }
        AlertDialog.Builder(this)
            .setTitle("${slot.name} 삭제")
            .setMessage(
                if (used > 0) "이 번수로 등록된 근무 ${used}일이 휴무로 바뀝니다."
                else "이 번수를 목록에서 지웁니다."
            )
            .setPositiveButton("삭제") { _, _ ->
                slots.removeAt(index)
                persist()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun buildRoute(): Route? {
        val r = route ?: return null
        val number = edNumber.text.toString().trim().ifBlank { r.number }
        return Route(
            id = r.id,
            number = number,
            name = edName.text.toString().trim(),
            memo = edMemo.text.toString().trim(),
            morningLeadMin = (edMorning.text.toString().trim().toIntOrNull() ?: r.morningLeadMin).coerceIn(0, 600),
            turnLeadSec = (edTurnLead.text.toString().trim().toIntOrNull() ?: r.turnLeadSec).coerceIn(0, 3600),
            autoStopSec = (edAutoStop.text.toString().trim().toIntOrNull() ?: r.autoStopSec).coerceIn(0, 3600),
            slots = slots.toList()
        )
    }

    private fun persist(finishAfter: Boolean = false) {
        val d = data ?: return
        val updated = buildRoute() ?: return
        d.routes[routeIndex] = updated
        route = updated
        d.cleanup()
        Store.save(this, d)
        runCatching { AlarmScheduler.rescheduleAll(this) }
        renderSlots()
        if (finishAfter) {
            Ui.toast(this, "저장했습니다")
            finish()
        }
    }
}
