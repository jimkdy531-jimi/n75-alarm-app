package com.kimdongyun.n75alarm

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import java.time.LocalDate

/** 메인 화면: 지금/다음 근무와 알람 상태, 스위치, 테스트, 근무표 목록. */
class MainActivity : AppCompatActivity() {

    private var data: AppData? = null
    private var suppress = false
    private var tvStatus: TextView? = null

    private lateinit var tvRouteBadge: TextView
    private lateinit var tvSubtitle: TextView
    private lateinit var bannerHost: LinearLayout
    private lateinit var cardHost: LinearLayout
    private lateinit var listHost: LinearLayout
    private lateinit var tvFooter: TextView
    private lateinit var switchMorning: SwitchCompat
    private lateinit var switchTurn: SwitchCompat
    private lateinit var switchAutoStop: SwitchCompat
    private var tvCountdown: TextView? = null

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            tickCountdown()
            handler.postDelayed(this, 1000)
        }
    }

    private val notifLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { bind() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AlarmService.ensureChannel(this)

        val (sv, box) = Ui.scrolling(this)
        setContentView(sv)

        // 상단: 제목과 노선 선택을 위아래로 나눈다. (큰 글씨에서도 서로 폭을 잡아먹지 않게)
        val header = Ui.column(this)
        header.addView(Ui.text(this, "버스 알람", 32f, R.color.text, bold = true))
        tvRouteBadge = Ui.text(this, "", 19f, R.color.accent, bold = true).apply {
            background = ContextCompat.getDrawable(this@MainActivity, R.drawable.bg_chip)
            setPadding(
                Ui.dp(this@MainActivity, 14f), Ui.dp(this@MainActivity, 12f),
                Ui.dp(this@MainActivity, 14f), Ui.dp(this@MainActivity, 12f)
            )
            gravity = android.view.Gravity.CENTER_VERTICAL
            // 노선 이름이 길거나 글씨가 커도 두 줄까지 보여 주고, 넘치면 말줄임(…).
            Ui.wrapLines(this, 2)
            setOnClickListener { open(RouteListActivity::class.java) }
        }
        header.addView(tvRouteBadge, Ui.mp(Ui.dp(this, 8f)))
        box.addView(header)

        tvSubtitle = Ui.text(this, "", 16f, R.color.text_dim)
        box.addView(tvSubtitle, Ui.mp(Ui.dp(this, 6f)))

        bannerHost = Ui.column(this)
        box.addView(bannerHost, Ui.mp(Ui.dp(this, 12f)))

        cardHost = Ui.column(this)
        box.addView(cardHost, Ui.mp(Ui.dp(this, 12f)))

        val swCard = Ui.card(this)
        val (row1, sw1) = Ui.switchRow(this, "⏰ 출근 모닝콜", AlarmScheduler.isMorningOn(this)) { v ->
            if (!suppress) {
                AlarmScheduler.setMorningOn(this, v)
                afterToggle()
            }
        }
        val (row2, sw2) = Ui.switchRow(this, "🚌 회차 알람", AlarmScheduler.isTurnOn(this)) { v ->
            if (!suppress) {
                AlarmScheduler.setTurnOn(this, v)
                afterToggle()
            }
        }
        val (row3, sw3) = Ui.switchRow(this, "⏱ 회차 알람 자동 끄기", AlarmScheduler.isAutoStopOn(this)) { v ->
            if (!suppress) {
                AlarmScheduler.setAutoStopOn(this, v)
                afterToggle()
            }
        }
        switchMorning = sw1
        switchTurn = sw2
        switchAutoStop = sw3
        swCard.addView(row1)
        swCard.addView(Ui.divider(this))
        swCard.addView(row2)
        swCard.addView(Ui.divider(this))
        swCard.addView(row3)
        box.addView(swCard, Ui.mp(Ui.dp(this, 12f)))

        // v2.0.2: 모닝콜 자동 재알림 안내
        box.addView(
            Ui.text(
                this,
                "⏰ 출근 모닝콜은 직접 끄기 전까지 ${AlarmScheduler.snoozeMinutes(this)}분 간격으로 다시 울립니다.\n" +
                    "회차·테스트 알람은 잠시 뒤 저절로 꺼집니다.",
                15f, R.color.text_dim
            ),
            Ui.mp(Ui.dp(this, 8f))
        )

        box.addView(
            Ui.button(this, "🔔 5초 뒤 테스트 알람 울리기") { testAlarm() },
            Ui.mp(Ui.dp(this, 12f))
        )

        val actions = Ui.row(this)
        actions.addView(
            Ui.button(this, "📅 근무표 편집", primary = false) { open(RosterActivity::class.java) },
            Ui.lp(height = ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f)
        )
        val gap = View(this)
        actions.addView(gap, LinearLayout.LayoutParams(Ui.dp(this, 10f), 1))
        actions.addView(
            Ui.button(this, "🚌 노선 설정", primary = false) { open(RouteListActivity::class.java) },
            Ui.lp(height = ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f)
        )
        box.addView(actions, Ui.mp(Ui.dp(this, 8f)))

        box.addView(
            Ui.text(this, "앞으로 14일", 20f, R.color.text, bold = true),
            Ui.mp(Ui.dp(this, 22f))
        )
        listHost = Ui.column(this)
        box.addView(listHost, Ui.mp(Ui.dp(this, 8f)))

        box.addView(
            Ui.button(this, "🔄 N75 승무표 새로고침 (GitHub)", primary = false, sizeSp = 17f) { refreshN75() },
            Ui.mp(Ui.dp(this, 16f))
        )

        tvFooter = Ui.text(this, "", 14f, R.color.text_faint)
        box.addView(tvFooter, Ui.mp(Ui.dp(this, 14f)))

        // 첫 실행에만 알림 권한을 한 번 물어본다.
        if (Build.VERSION.SDK_INT >= 33) {
            val asked = AlarmScheduler.prefs(this).getBoolean("asked_notif", false)
            if (!asked && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                AlarmScheduler.prefs(this).edit().putBoolean("asked_notif", true).apply()
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun open(cls: Class<*>) {
        startActivity(Intent(this, cls))
    }

    override fun onResume() {
        super.onResume()
        bind()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private fun bind() {
        data = runCatching { Store.load(this) }.getOrNull()
        val route = data?.activeRoute()
        tvRouteBadge.text = if (route != null) {
            "🚌 ${route.number}" + (if (route.name.isNotBlank()) " · ${route.name}" else "") + "  ▾"
        } else "노선 추가  ＋"

        tvSubtitle.text = if (route != null) {
            "출근 모닝콜 = 출발 ${route.morningLeadMin}분 전 · 회차 알람 = 회차 ${route.turnLeadSec}초 전"
        } else "노선과 근무표를 먼저 등록하세요"

        suppress = true
        switchMorning.isChecked = AlarmScheduler.isMorningOn(this)
        switchTurn.isChecked = AlarmScheduler.isTurnOn(this)
        switchAutoStop.isChecked = AlarmScheduler.isAutoStopOn(this)
        suppress = false

        val res = runCatching { AlarmScheduler.rescheduleAll(this) }.getOrNull()
        renderBanner()
        renderCard()
        renderList()
        renderUpdated()
        tvStatus?.text = res?.message ?: ""
        tickCountdown()
    }

    private fun afterToggle() {
        val res = runCatching { AlarmScheduler.rescheduleAll(this) }.getOrNull()
        tvStatus?.text = res?.message ?: ""
        renderCard()
        tvStatus?.text = res?.message ?: ""
        tickCountdown()
    }

    private data class DutyView(
        val date: LocalDate,
        val route: Route,
        val slot: ShiftSlot,
        val bus: String,
        val departMs: Long,
        val turnMsList: List<Long>
    ) {
        val endMs: Long get() = (turnMsList.maxOrNull() ?: departMs) + 30 * 60_000L
        val morningMs: Long get() = departMs - route.morningLeadMin * 60_000L
    }

    private fun dutyOf(date: LocalDate): DutyView? {
        val d = data ?: return null
        val pair = d.assignment(date) ?: return null
        val route = pair.first
        val slot = pair.second
        val dateIso = date.toString()
        val depZ = SlotTime.departZ(dateIso, slot) ?: return null
        val turns = slot.turns.mapNotNull { t ->
            SlotTime.turnZ(dateIso, slot, t)?.toInstant()?.toEpochMilli()
        }.sorted()
        return DutyView(date, route, slot, d.busOf(date), depZ.toInstant().toEpochMilli(), turns)
    }

    private fun renderCard() {
        cardHost.removeAllViews()
        tvCountdown = null
        tvStatus = null
        val now = System.currentTimeMillis()
        val today = TimeFmt.now().toLocalDate()
        val todayDuty = dutyOf(today)
        val future = (data?.duties() ?: emptyList())
            .mapNotNull { (d, _) -> dutyOf(d) }
            .filter { it.endMs > now - 60_000L }
            .sortedBy { it.date }
        val current = todayDuty?.takeIf { it.endMs > now - 60_000L }
        val shown = current ?: future.firstOrNull()

        val card = Ui.card(this)
        if (shown == null) {
            card.addView(Ui.text(this, if (todayDuty == null) "오늘은 휴무" else "오늘 근무 종료", 24f, R.color.text, bold = true))
            card.addView(
                Ui.text(this, "등록된 다음 근무가 없습니다.\n[📅 근무표 편집]에서 근무를 등록하거나 순번 자동 배정을 써 보세요.", 17f, R.color.text_dim),
                Ui.mp(Ui.dp(this, 8f))
            )
            cardHost.addView(card)
            return
        }

        val label = when {
            current != null -> "오늘 근무"
            shown.date == today.plusDays(1) -> "내일 근무"
            else -> "다음 근무"
        }
        card.addView(Ui.text(this, label, 17f, R.color.text_dim))
        card.addView(Ui.text(this, TimeFmt.dateLong(shown.date.toString()), 30f, R.color.text, bold = true), Ui.mp(Ui.dp(this, 4f)))
        card.addView(
            Ui.text(this, shown.route.shortTitle(shown.slot.name, shown.bus), 26f, R.color.accent, bold = true),
            Ui.mp(Ui.dp(this, 4f))
        )

        val depDate = TimeFmt.of(shown.departMs).toLocalDate()
        card.addView(
            Ui.text(
                this,
                "출발 ${TimeFmt.hhmm(shown.departMs)}" + if (depDate != shown.date) " (다음 날)" else "",
                24f, R.color.text
            ),
            Ui.mp(Ui.dp(this, 10f))
        )
        card.addView(
            Ui.text(
                this,
                "출근 모닝콜 ${TimeFmt.hhmm(shown.morningMs)} (출발 ${shown.route.morningLeadMin}분 전)" +
                    if (!AlarmScheduler.isMorningOn(this)) " · 꺼짐" else "",
                19f, R.color.text_dim
            ),
            Ui.mp(Ui.dp(this, 6f))
        )
        if (shown.turnMsList.isNotEmpty()) {
            val firstAlarm = shown.turnMsList.first() - shown.route.turnLeadSec * 1000L
            val times = shown.turnMsList.joinToString(", ") { TimeFmt.hhmm(it) }
            card.addView(
                Ui.text(
                    this,
                    "회차출발 $times\n회차 알람 ${TimeFmt.hhmmss(firstAlarm)} (${shown.route.turnLeadSec}초 전)" +
                        if (shown.turnMsList.size > 1) " 외 ${shown.turnMsList.size - 1}건" else "" +
                        if (!AlarmScheduler.isTurnOn(this)) " · 꺼짐" else "",
                    19f, R.color.text_dim
                ),
                Ui.mp(Ui.dp(this, 6f))
            )
        }

        val cd = Ui.text(this, "", 26f, R.color.accent, bold = true)
        card.addView(cd, Ui.mp(Ui.dp(this, 14f)))
        tvCountdown = cd

        val status = Ui.text(this, "", 16f, R.color.text_dim)
        card.addView(status, Ui.mp(Ui.dp(this, 4f)))
        tvStatus = status

        cardHost.addView(card)
    }

    private fun nextAlarm(): Pair<Long, String> {
        val d = data ?: return 0L to ""
        val now = System.currentTimeMillis()
        val morningOn = AlarmScheduler.isMorningOn(this)
        val turnOn = AlarmScheduler.isTurnOn(this)
        var best = 0L
        var label = ""
        for ((date, _) in d.duties()) {
            val duty = dutyOf(date) ?: continue
            if (morningOn) {
                val at = duty.morningMs
                if (at > now && (best == 0L || at < best)) {
                    best = at
                    label = "${duty.route.number} ${duty.slot.name} · 출근 모닝콜"
                }
            }
            if (turnOn) {
                for ((i, turnMs) in duty.turnMsList.withIndex()) {
                    val at = turnMs - duty.route.turnLeadSec * 1000L
                    if (at > now && (best == 0L || at < best)) {
                        best = at
                        label = "${duty.route.number} ${duty.slot.name} · 회차출발" +
                            if (duty.turnMsList.size > 1) " ${i + 1}번째" else ""
                    }
                }
            }
        }
        return best to label
    }

    private fun tickCountdown() {
        val tv = tvCountdown ?: return
        val (ms, label) = nextAlarm()
        if (ms <= 0L) {
            tv.text = "예약된 알람 없음"
            return
        }
        val left = ms - System.currentTimeMillis()
        tv.text = "다음 알람까지 ${TimeFmt.remaining(left)}\n" +
            "${TimeFmt.dateShort(ms)} ${TimeFmt.hhmmss(ms)} · $label"
    }

    private fun renderList() {
        listHost.removeAllViews()
        val d = data ?: return
        val inflater = LayoutInflater.from(this)
        val today = TimeFmt.now().toLocalDate()
        for (i in 0 until 14) {
            val date = today.plusDays(i.toLong())
            val v = inflater.inflate(R.layout.item_shift, listHost, false)
            val tvDay = v.findViewById<TextView>(R.id.tvDay)
            val tvMain = v.findViewById<TextView>(R.id.tvMain)
            val tvSub = v.findViewById<TextView>(R.id.tvSub)
            val tvTag = v.findViewById<TextView>(R.id.tvTag)

            tvDay.text = TimeFmt.dateShort(date.toString())
            val duty = dutyOf(date)
            if (duty != null) {
                tvMain.text = duty.route.shortTitle(duty.slot.name, duty.bus)
                val turns = if (duty.turnMsList.isEmpty()) "" else
                    " · 회차 " + duty.turnMsList.joinToString(", ") { TimeFmt.hhmm(it) }
                tvSub.text = "출발 ${TimeFmt.hhmm(duty.departMs)}$turns"
                tvTag.text = if (i == 0) "오늘" else ""
                val color = if (i == 0) R.color.accent else R.color.text
                tvDay.setTextColor(ContextCompat.getColor(this, color))
                tvMain.setTextColor(ContextCompat.getColor(this, color))
                tvSub.setTextColor(ContextCompat.getColor(this, R.color.text_dim))
            } else {
                tvMain.text = "휴무"
                tvSub.text = "쉬는 날"
                tvTag.text = if (i == 0) "오늘" else ""
                tvDay.setTextColor(ContextCompat.getColor(this, R.color.holiday))
                tvMain.setTextColor(ContextCompat.getColor(this, R.color.holiday))
                tvSub.setTextColor(ContextCompat.getColor(this, R.color.text_faint))
            }
            tvTag.setTextColor(ContextCompat.getColor(this, R.color.accent))
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.bottomMargin = Ui.dp(this, 6f)
            v.layoutParams = lp
            listHost.addView(v)
            if (d.roster.isEmpty() && i == 0) break
        }
    }

    private fun renderUpdated() {
        val d = data ?: return
        val route = d.activeRoute()
        tvFooter.text = buildString {
            append("노선 ${d.routes.size}개 · 근무 ${d.roster.size}일 등록")
            if (route != null) append(" · 사용 중: ${route.number}")
            append("\nN75 승무표 출처: GitHub jimkdy531-jimi/n75-alarm-app")
        }
    }

    private fun testAlarm() {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            Ui.toast(this, "알림 권한을 허용한 뒤 다시 눌러 주세요")
            return
        }
        val ok = AlarmScheduler.scheduleTest(this, 5)
        Ui.toast(
            this,
            if (ok) "5초 뒤 테스트 알람이 울립니다. 화면을 꺼 두고 확인해 보세요."
            else "테스트 예약 실패 — 알람 권한을 확인하세요"
        )
    }

    private fun refreshN75() {
        Ui.toast(this, "N75 승무표를 받아오는 중…")
        Thread {
            val result = runCatching { Store.fetchLegacy(this, Store.N75_REMOTE_URL) }
            runOnUiThread {
                val err = result.exceptionOrNull()
                if (err == null) {
                    Ui.toast(this, "N75 승무표를 새로 받았습니다")
                    bind()
                } else {
                    Ui.alert(this, "새로고침 실패", "${err.message}\n저장된 근무표로 계속합니다.")
                }
            }
        }.start()
    }

    private data class Issue(val id: String, val title: String, val sub: String, val action: String)

    private fun currentIssues(): List<Issue> {
        val out = ArrayList<Issue>()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            out.add(Issue("notif", "① 알림 권한이 꺼져 있어요", "알람 화면과 소리를 띄우려면 알림을 허용해야 합니다.", "알림 허용하기"))
        }
        if (Build.VERSION.SDK_INT in 31..32 && !AlarmScheduler.exactAlarmsAllowed(this)) {
            out.add(Issue("exact", "② 정확한 알람 권한이 꺼져 있어요", "'알람 및 리마인더'를 허용해야 정시에 울립니다.", "알람 권한 허용하기"))
        }
        if (Build.VERSION.SDK_INT >= 34) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm != null && !nm.canUseFullScreenIntent()) {
                out.add(Issue("fsi", "③ 전체 화면 알림 권한이 꺼져 있어요", "잠금화면 위로 알람 화면을 띄우려면 허용해 주세요.", "전체 화면 알림 허용"))
            }
        }
        val pm = getSystemService(PowerManager::class.java)
        if (pm != null && !pm.isIgnoringBatteryOptimizations(packageName)) {
            out.add(Issue("battery", "④ 배터리 최적화에서 제외해 주세요", "삼성폰은 절전 대상이면 알람이 늦게 울릴 수 있습니다.", "배터리 최적화 해제"))
        }
        return out
    }

    private fun renderBanner() {
        bannerHost.removeAllViews()
        val issues = currentIssues()
        if (issues.isEmpty()) return
        val card = Ui.card(this)
        card.background = ContextCompat.getDrawable(this, R.drawable.bg_chip)
        card.addView(
            Ui.text(
                this,
                if (issues.size == 1) issues[0].title else "${issues[0].title} (외 ${issues.size - 1}건)",
                18f, R.color.accent, bold = true
            )
        )
        for (i in issues) {
            card.addView(Ui.text(this, "· ${i.title.removePrefix("① ").removePrefix("② ").removePrefix("③ ").removePrefix("④ ")}\n  ${i.sub}", 16f, R.color.text_dim), Ui.mp(Ui.dp(this, 4f)))
        }
        card.addView(
            Ui.button(this, issues[0].action, primary = true, sizeSp = 19f) { fix(issues[0].id) },
            Ui.mp(Ui.dp(this, 10f))
        )
        bannerHost.addView(card)
    }

    @SuppressLint("BatteryLife")
    private fun fix(id: String) {
        try {
            when (id) {
                "notif" -> if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                "exact" -> startActivity(
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))
                )
                "fsi" -> startActivity(
                    Intent("android.settings.MANAGE_APP_USE_FULL_SCREEN_INTENT", Uri.parse("package:$packageName"))
                )
                "battery" -> startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))
                )
            }
        } catch (e: Exception) {
            runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) }
            Ui.toast(this, "설정을 직접 열어 허용해 주세요")
        }
    }
}
