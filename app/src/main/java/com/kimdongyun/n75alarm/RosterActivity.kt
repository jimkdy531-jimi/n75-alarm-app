package com.kimdongyun.n75alarm

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.net.Uri as AndroidUri
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.json.JSONObject
import java.time.LocalDate
import java.time.YearMonth

/**
 * 근무표 편집 화면.
 *  - 달력에서 날짜를 눌러 [휴무] 또는 노선의 [번수]를 지정
 *  - 순번(로테이션) 자동 배정 마법사
 *  - JSON 내보내기(복사·공유) / 가져오기(텍스트·파일·주소)
 */
class RosterActivity : AppCompatActivity() {

    private var data: AppData? = null
    private var month: YearMonth = YearMonth.now(TimeFmt.KST)

    private lateinit var tvMonth: TextView
    private lateinit var gridHost: LinearLayout
    private lateinit var tvCount: TextView

    private var pendingDialog: DialogInterface? = null

    private val filePicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: AndroidUri? ->
            if (uri == null) return@registerForActivityResult
            val text = runCatching {
                contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (text.isNullOrBlank()) {
                Ui.alert(this, "파일을 읽지 못했습니다", "다른 파일을 선택해 주세요.")
            } else {
                applyImport(text)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val (sv, box) = Ui.scrolling(this)
        setContentView(sv)

        val top = Ui.row(this)
        top.addView(
            Ui.button(this, "← 뒤로", primary = false, sizeSp = 17f) { finish() },
            Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        val tvTitle = Ui.text(this, "근무표", 30f, R.color.text, bold = true)
        top.addView(tvTitle, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f))
        Ui.fitOneLine(tvTitle, 30f, 18f)
        box.addView(top)

        box.addView(
            Ui.text(this, "날짜를 누르면 그날의 근무·휴무를 바꿀 수 있습니다.\n길게 누르면 그날 차번을 바꿉니다.", 16f, R.color.text_dim),
            Ui.mp(Ui.dp(this, 6f))
        )

        val nav = Ui.row(this)
        nav.addView(
            Ui.button(this, "◀", primary = false, sizeSp = 22f) {
                month = month.minusMonths(1)
                renderCalendar()
            },
            Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        tvMonth = Ui.text(this, "", 24f, R.color.text, bold = true, gravity = android.view.Gravity.CENTER)
        Ui.fitOneLine(tvMonth, 24f, 15f)
        nav.addView(tvMonth, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f))
        nav.addView(
            Ui.button(this, "▶", primary = false, sizeSp = 22f) {
                month = month.plusMonths(1)
                renderCalendar()
            },
            Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        )
        box.addView(nav, Ui.mp(Ui.dp(this, 14f)))

        val todayBtn = Ui.button(this, "오늘로", primary = false, sizeSp = 17f) {
            month = YearMonth.now(TimeFmt.KST)
            renderCalendar()
        }
        box.addView(todayBtn, Ui.mp(Ui.dp(this, 6f)))

        val weekHeader = Ui.row(this)
        for (w in arrayOf("월", "화", "수", "목", "금", "토", "일")) {
            val color = if (w == "일") R.color.danger else if (w == "토") R.color.accent else R.color.text_dim
            val tv = Ui.text(this, w, 17f, color, bold = true, gravity = android.view.Gravity.CENTER)
            Ui.fitOneLine(tv, 17f, 11f)
            weekHeader.addView(tv, Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f))
        }
        box.addView(weekHeader, Ui.mp(Ui.dp(this, 10f)))

        gridHost = Ui.column(this)
        box.addView(gridHost, Ui.mp(Ui.dp(this, 4f)))

        tvCount = Ui.text(this, "", 16f, R.color.text_dim)
        box.addView(tvCount, Ui.mp(Ui.dp(this, 8f)))

        box.addView(
            Ui.button(this, "✨ 순번 자동 배정", sizeSp = 20f) { rotationDialog() },
            Ui.mp(Ui.dp(this, 18f))
        )

        val row = Ui.row(this)
        row.addView(
            Ui.button(this, "📤 내보내기", primary = false, sizeSp = 18f) { exportDialog() },
            Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f)
        )
        row.addView(View(this), LinearLayout.LayoutParams(Ui.dp(this, 8f), 1))
        row.addView(
            Ui.button(this, "📥 가져오기", primary = false, sizeSp = 18f) { importDialog() },
            Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f)
        )
        box.addView(row, Ui.mp(Ui.dp(this, 8f)))

        box.addView(
            Ui.button(this, "🔄 N75 승무표 받기 (GitHub)", primary = false, sizeSp = 17f) { refreshN75() },
            Ui.mp(Ui.dp(this, 8f))
        )
    }

    override fun onResume() {
        super.onResume()
        data = runCatching { Store.load(this) }.getOrNull()
        renderCalendar()
    }

    private fun renderCalendar() {
        val d = data ?: return
        tvMonth.text = "${month.year}년 ${month.monthValue}월"
        gridHost.removeAllViews()
        val first = month.atDay(1)
        val offset = first.dayOfWeek.value - 1 // 월요일 = 0
        val days = month.lengthOfMonth()
        val rows = ((offset + days) + 6) / 7
        val today = LocalDate.now(TimeFmt.KST)

        for (r in 0 until rows) {
            val rowView = Ui.row(this)
            for (c in 0 until 7) {
                val dayNum = r * 7 + c - offset + 1
                if (dayNum in 1..days) {
                    val date = month.atDay(dayNum)
                    rowView.addView(cell(d, date, date == today), Ui.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f))
                } else {
                    rowView.addView(View(this), Ui.lp(0, Ui.dp(this, 58f), weight = 1f))
                }
            }
            gridHost.addView(rowView, Ui.mp(Ui.dp(this, 3f)))
        }

        val inMonth = d.roster.keys.count { it.startsWith("%04d-%02d".format(month.year, month.monthValue)) }
        tvCount.text = "${month.monthValue}월 근무 ${inMonth}일 · 전체 등록 ${d.roster.size}일"
    }

    private fun cell(d: AppData, date: LocalDate, isToday: Boolean): View {
        val v = Ui.column(this)
        v.gravity = android.view.Gravity.CENTER_HORIZONTAL
        v.minimumHeight = Ui.dp(this, 58f)
        v.setPadding(Ui.dp(this, 2f), Ui.dp(this, 5f), Ui.dp(this, 2f), Ui.dp(this, 5f))
        v.background = ContextCompat.getDrawable(
            this,
            if (isToday) R.drawable.bg_chip else R.drawable.bg_card
        )
        v.isClickable = true
        v.setOnClickListener { showAssignDialog(date) }
        v.setOnLongClickListener {
            busDialog(date)
            true
        }

        val pair = d.assignment(date)
        val dayColor = when {
            isToday -> R.color.accent
            pair != null -> R.color.text
            else -> R.color.text_faint
        }
        v.addView(
            Ui.text(this, "${date.dayOfMonth}", 19f, dayColor, bold = isToday, gravity = android.view.Gravity.CENTER).apply {
                // 달력 한 칸은 7로 나눈 좁은 폭 — 두 자리 날짜도 한 줄에 들어가게 줄인다.
                Ui.fitOneLine(this, 19f, 12f)
            }
        )
        if (pair != null) {
            val name = pair.second.name.replace("번", "")
            v.addView(
                Ui.text(
                    this, name, 15f, if (isToday) R.color.accent else R.color.ok,
                    bold = true, gravity = android.view.Gravity.CENTER
                ).apply { Ui.fitOneLine(this, 15f, 10f) }
            )
        } else {
            v.addView(Ui.text(this, "휴", 14f, R.color.holiday, gravity = android.view.Gravity.CENTER))
        }
        return v
    }

    private fun showAssignDialog(date: LocalDate) {
        val d = data ?: return
        val labels = ArrayList<String>()
        labels.add("휴무 (쉬는 날)")
        val targets = ArrayList<Pair<Route, ShiftSlot>?>()
        targets.add(null)
        for (r in d.routes) {
            for (s in r.slots) {
                labels.add("${r.number} · ${s.name} (출발 ${s.depart})")
                targets.add(r to s)
            }
        }
        AlertDialog.Builder(this)
            .setTitle(TimeFmt.dateLong(date.toString()))
            .setItems(labels.toTypedArray()) { _, which ->
                val t = targets[which]
                if (t == null) d.roster.remove(date.toString())
                else d.roster[date.toString()] = com.kimdongyun.n75alarm.RosterDay(t.first.id, t.second.id, "")
                Store.save(this, d)
                runCatching { AlarmScheduler.rescheduleAll(this) }
                renderCalendar()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    /** 그날만 차번 바꾸기 (달력에서 길게 누르기) */
    private fun busDialog(date: LocalDate) {
        val d = data ?: return
        val entry = d.roster[date.toString()]
        if (entry == null) {
            Ui.toast(this, "먼저 근무를 지정해 주세요")
            return
        }
        val route = d.route(entry.routeId)
        val slot = route?.slot(entry.slotId)
        val box = Ui.column(this)
        box.setPadding(Ui.dp(this, 18f), Ui.dp(this, 10f), Ui.dp(this, 18f), Ui.dp(this, 10f))
        box.addView(Ui.text(this, "${route?.number ?: ""} · ${slot?.name ?: ""}", 19f, R.color.accent, bold = true))
        box.addView(Ui.text(this, "이 날만 다른 차번이면 여기에 적으세요.", 16f, R.color.text_dim), Ui.mp(Ui.dp(this, 4f)))
        val ed = Ui.edit(this, "예: 7960", value = entry.bus.ifBlank { slot?.bus ?: "" })
        box.addView(ed, Ui.mp(Ui.dp(this, 8f)))
        AlertDialog.Builder(this)
            .setTitle(TimeFmt.dateLong(date.toString()) + " 차번")
            .setView(box)
            .setPositiveButton("저장") { _, _ ->
                d.roster[date.toString()] = entry.copy(bus = ed.text.toString().trim())
                Store.save(this, d)
                runCatching { AlarmScheduler.rescheduleAll(this) }
                renderCalendar()
            }
            .setNegativeButton("취소", null)
            .show()
    }

    // ─────────────────────────── 순번 자동 배정 ───────────────────────────
    private fun rotationDialog() {
        val d = data ?: return
        val route = d.activeRoute()
        if (route == null) {
            Ui.alert(this, "순번 자동 배정", "먼저 [🚌 노선 설정]에서 노선과 번수를 추가해 주세요.")
            return
        }
        val box = Ui.column(this)
        box.setPadding(Ui.dp(this, 18f), Ui.dp(this, 10f), Ui.dp(this, 18f), Ui.dp(this, 10f))
        box.addView(Ui.text(this, "노선: ${route.number} ${route.name}", 19f, R.color.accent, bold = true))
        box.addView(Ui.text(this, "시작일", 17f, R.color.text_dim), Ui.mp(Ui.dp(this, 10f)))
        val edStart = Ui.edit(this, "2026-12-01", value = LocalDate.now(TimeFmt.KST).toString())
        box.addView(edStart)
        box.addView(Ui.text(this, "반복 순서", 17f, R.color.text_dim), Ui.mp(Ui.dp(this, 10f)))
        val defaultPattern = route.slots.joinToString(",") { it.name } + ",휴무"
        val edPattern = Ui.edit(this, "1번,2번,3번,휴무 / 5일 근무 1일 휴무", value = defaultPattern)
        box.addView(edPattern)
        box.addView(
            Ui.text(this, "예) 1번,2번,3번,휴무  또는  5일 근무 1일 휴무", 15f, R.color.text_faint),
            Ui.mp(Ui.dp(this, 6f))
        )
        box.addView(Ui.text(this, "적용 일수", 17f, R.color.text_dim), Ui.mp(Ui.dp(this, 10f)))
        val edDays = Ui.edit(this, "60", InputType.TYPE_CLASS_NUMBER, "60")
        box.addView(edDays)

        val dlg = AlertDialog.Builder(this)
            .setTitle("순번 자동 배정")
            .setView(box)
            .setNegativeButton("취소", null)
            .setPositiveButton("배정", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                applyRotation(route, edStart.text.toString(), edPattern.text.toString(), edDays.text.toString(), dlg)
            }
        }
        dlg.show()
    }

    private fun parseDate(text: String): LocalDate? {
        val t = text.trim().replace('.', '-').replace('/', '-')
        if (t.isBlank()) return null
        runCatching { return LocalDate.parse(t) }
        runCatching { return LocalDate.parse("${LocalDate.now(TimeFmt.KST).year}-$t") }
        return null
    }

    /** null = 해석 실패, 빈 목록 = 순서 없음 */
    private fun buildPattern(route: Route, text: String): List<ShiftSlot?>? {
        val t = text.trim()
        if (t.isBlank()) return null
        val m = Regex("(\\d+)\\s*일?\\s*근무\\s*(\\d+)\\s*일?\\s*휴무").find(t)
        if (m != null) {
            val work = m.groupValues[1].toIntOrNull() ?: 0
            val off = m.groupValues[2].toIntOrNull() ?: 0
            if (route.slots.isEmpty()) return null
            val out = ArrayList<ShiftSlot?>()
            for (i in 0 until work) out.add(route.slots[i % route.slots.size])
            for (i in 0 until off) out.add(null)
            return out.ifEmpty { null }
        }
        val tokens = t.split(Regex("[,>→·\\s]+")).filter { it.isNotBlank() }
        val out = ArrayList<ShiftSlot?>()
        for (tok in tokens) {
            if (tok in listOf("휴무", "휴", "쉼", "쉬는날", "off", "OFF", "-")) {
                out.add(null)
                continue
            }
            val slot = route.slotByName(tok)
            if (slot == null) return null
            out.add(slot)
        }
        return out.ifEmpty { null }
    }

    private fun applyRotation(route: Route, startText: String, patternText: String, daysText: String, dlg: DialogInterface) {
        val d = data ?: return
        val start = parseDate(startText)
        if (start == null) {
            Ui.toast(this, "시작일을 2026-12-01 형식으로 적어 주세요")
            return
        }
        val pattern = buildPattern(route, patternText)
        if (pattern == null || pattern.isEmpty()) {
            Ui.toast(this, "반복 순서를 확인해 주세요. 예) 1번,2번,3번,휴무")
            return
        }
        val n = daysText.trim().toIntOrNull() ?: 0
        if (n <= 0 || n > 400) {
            Ui.toast(this, "적용 일수는 1~400 사이로 적어 주세요")
            return
        }
        for (i in 0 until n) {
            val date = start.plusDays(i.toLong()).toString()
            val slot = pattern[i % pattern.size]
            if (slot == null) d.roster.remove(date)
            else d.roster[date] = com.kimdongyun.n75alarm.RosterDay(route.id, slot.id, "")
        }
        Store.save(this, d)
        runCatching { AlarmScheduler.rescheduleAll(this) }
        dlg.dismiss()
        month = YearMonth.from(start)
        renderCalendar()
        Ui.toast(this, "${route.number} · ${n}일 근무표를 만들었습니다")
    }

    // ─────────────────────────── 내보내기 / 가져오기 ───────────────────────────

    private fun exportDialog() {
        val json = runCatching { Store.exportJson(this) }.getOrElse {
            Ui.alert(this, "내보내기 실패", it.message ?: "")
            return
        }
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(Ui.dp(this, 14f), Ui.dp(this, 8f), Ui.dp(this, 14f), Ui.dp(this, 8f))
        val tv = Ui.mono(this, json, 11f)
        val sv = ScrollView(this)
        sv.addView(tv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        box.addView(sv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 360f)))
        val share = Ui.button(this, "공유하기", primary = false, sizeSp = 18f) {
            val i = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "버스 알람 설정")
                putExtra(Intent.EXTRA_TEXT, json)
            }
            startActivity(Intent.createChooser(i, "설정 공유"))
        }
        box.addView(share, Ui.mp(Ui.dp(this, 8f)))

        AlertDialog.Builder(this)
            .setTitle("내보내기 (JSON)")
            .setView(box)
            .setPositiveButton("복사") { _, _ -> copy(json) }
            .setNegativeButton("닫기", null)
            .show()
    }

    private fun copy(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("버스 알람 설정", text))
        Ui.toast(this, "설정을 복사했습니다. 동료 기사님께 붙여넣기로 보내세요")
    }

    private fun importDialog() {
        val box = Ui.column(this)
        box.setPadding(Ui.dp(this, 18f), Ui.dp(this, 10f), Ui.dp(this, 18f), Ui.dp(this, 10f))
        box.addView(Ui.text(this, "내보낸 JSON을 붙여넣거나 파일·주소에서 가져옵니다.", 16f, R.color.text_dim))
        val edText = Ui.edit(this, "여기에 JSON을 붙여넣으세요")
        edText.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        edText.minLines = 4
        box.addView(edText, Ui.mp(Ui.dp(this, 8f)))
        box.addView(
            Ui.button(this, "📋 붙여넣은 JSON 가져오기", primary = false, sizeSp = 18f) {
                pendingDialog?.dismiss()
                applyImport(edText.text.toString())
            },
            Ui.mp(Ui.dp(this, 8f))
        )
        val edUrl = Ui.edit(this, "https://… (JSON 주소)")
        edUrl.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        box.addView(edUrl, Ui.mp(Ui.dp(this, 10f)))
        box.addView(
            Ui.button(this, "🌐 주소에서 가져오기", primary = false, sizeSp = 18f) {
                fetchUrl(edUrl.text.toString())
            },
            Ui.mp(Ui.dp(this, 6f))
        )
        box.addView(
            Ui.button(this, "📂 파일에서 가져오기", primary = false, sizeSp = 18f) {
                runCatching { filePicker.launch(arrayOf("application/json", "text/plain", "*/*")) }
                    .onFailure { Ui.toast(this, "파일 선택을 열 수 없습니다") }
            },
            Ui.mp(Ui.dp(this, 6f))
        )
        val dlg = AlertDialog.Builder(this)
            .setTitle("가져오기 (JSON)")
            .setView(box)
            .setPositiveButton("닫기", null)
            .create()
        pendingDialog = dlg
        dlg.show()
    }

    private fun fetchUrl(url: String) {
        val u = url.trim()
        if (u.isBlank()) {
            Ui.toast(this, "주소를 적어 주세요")
            return
        }
        Ui.toast(this, "가져오는 중…")
        Thread {
            val result = runCatching { readUrl(u) }
            runOnUiThread {
                val text = result.getOrNull()
                if (text.isNullOrBlank()) {
                    Ui.alert(this, "가져오기 실패", result.exceptionOrNull()?.message ?: "내용이 비어 있습니다")
                } else {
                    applyImport(text)
                }
            }
        }.start()
    }

    private fun readUrl(url: String): String {
        val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 15000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "BusAlarm-Android")
            instanceFollowRedirects = true
        }
        try {
            conn.connect()
            val code = conn.responseCode
            if (code !in 200..299) throw java.io.IOException("HTTP $code")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    private fun applyImport(text: String) {
        val t = text.trim()
        if (t.isBlank()) {
            Ui.toast(this, "내용이 비어 있습니다")
            return
        }
        val isFullBackup = runCatching { JSONObject(t).has("routes") }.getOrDefault(false)
        if (!isFullBackup) {
            val r = runCatching { Store.importLegacy(this, t) }
            if (r.isSuccess) {
                pendingDialog?.dismiss()
                data = r.getOrNull()
                runCatching { AlarmScheduler.rescheduleAll(this) }
                renderCalendar()
                Ui.toast(this, "승무표를 반영했습니다")
            } else {
                Ui.alert(this, "가져오기 실패", r.exceptionOrNull()?.message ?: "형식을 확인해 주세요")
            }
            return
        }
        AlertDialog.Builder(this)
            .setTitle("설정 전체를 바꿉니다")
            .setMessage("지금 등록된 노선과 근무표를 가져온 내용으로 바꿉니다.\n계속할까요?")
            .setPositiveButton("바꾸기") { _, _ ->
                val r = runCatching { Store.replaceFromJson(this, t) }
                if (r.isSuccess) {
                    pendingDialog?.dismiss()
                    data = r.getOrNull()
                    runCatching { AlarmScheduler.rescheduleAll(this) }
                    renderCalendar()
                    Ui.toast(this, "가져온 설정으로 바꿨습니다")
                } else {
                    Ui.alert(this, "가져오기 실패", r.exceptionOrNull()?.message ?: "형식을 확인해 주세요")
                }
            }
            .setNegativeButton("취소", null)
            .show()
    }

    private fun refreshN75() {
        Ui.toast(this, "N75 승무표를 받아오는 중…")
        Thread {
            val result = runCatching { Store.fetchLegacy(this, Store.N75_REMOTE_URL) }
            runOnUiThread {
                val err = result.exceptionOrNull()
                if (err == null) {
                    data = result.getOrNull()
                    renderCalendar()
                    Ui.toast(this, "N75 승무표를 새로 받았습니다")
                } else {
                    Ui.alert(this, "받기 실패", "${err.message}\n저장된 근무표로 계속합니다.")
                }
            }
        }.start()
    }
}
