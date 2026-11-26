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
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import java.time.LocalDate

class MainActivity : AppCompatActivity() {

    private lateinit var banner: LinearLayout
    private lateinit var tvBanner: TextView
    private lateinit var tvBannerSub: TextView
    private lateinit var btnBanner: Button
    private lateinit var tvCardLabel: TextView
    private lateinit var tvDate: TextView
    private lateinit var tvShift: TextView
    private lateinit var tvDepart: TextView
    private lateinit var tvMorning: TextView
    private lateinit var tvTurn: TextView
    private lateinit var tvCountdown: TextView
    private lateinit var tvStatus: TextView
    private lateinit var switchMorning: SwitchCompat
    private lateinit var switchTurn: SwitchCompat
    private lateinit var switchAutoStop: SwitchCompat
    private lateinit var btnTest: Button
    private lateinit var btnRefresh: Button
    private lateinit var tvUpdated: TextView
    private lateinit var listContainer: LinearLayout

    private var schedule: ShiftSchedule? = null
    private var nextAlarmMs = 0L
    private var refreshing = false
    private var firstIssueId: String? = null

    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            renderCountdown()
            handler.postDelayed(this, 1000)
        }
    }

    private val notifLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { bindAll() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AlarmService.ensureChannel(this)
        setContentView(R.layout.activity_main)

        banner = findViewById(R.id.banner)
        tvBanner = findViewById(R.id.tvBanner)
        tvBannerSub = findViewById(R.id.tvBannerSub)
        btnBanner = findViewById(R.id.btnBanner)
        tvCardLabel = findViewById(R.id.tvCardLabel)
        tvDate = findViewById(R.id.tvDate)
        tvShift = findViewById(R.id.tvShift)
        tvDepart = findViewById(R.id.tvDepart)
        tvMorning = findViewById(R.id.tvMorning)
        tvTurn = findViewById(R.id.tvTurn)
        tvCountdown = findViewById(R.id.tvCountdown)
        tvStatus = findViewById(R.id.tvStatus)
        switchMorning = findViewById(R.id.switchMorning)
        switchTurn = findViewById(R.id.switchTurn)
        switchAutoStop = findViewById(R.id.switchAutoStop)
        btnTest = findViewById(R.id.btnTest)
        btnRefresh = findViewById(R.id.btnRefresh)
        tvUpdated = findViewById(R.id.tvUpdated)
        listContainer = findViewById(R.id.listContainer)

        switchMorning.setOnCheckedChangeListener { _, checked ->
            AlarmScheduler.prefs(this).edit().putBoolean("morning_on", checked).apply()
            afterToggle()
        }
        switchTurn.setOnCheckedChangeListener { _, checked ->
            AlarmScheduler.prefs(this).edit().putBoolean("turn_on", checked).apply()
            afterToggle()
        }
        switchAutoStop.setOnCheckedChangeListener { _, checked ->
            AlarmScheduler.prefs(this).edit().putBoolean("auto_stop", checked).apply()
            afterToggle()
        }

        btnTest.setOnClickListener {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                Toast.makeText(this, "알림 권한을 허용한 뒤 다시 눌러 주세요", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val ok = AlarmScheduler.scheduleTest(this, 5)
            Toast.makeText(
                this,
                if (ok) "5초 뒤 테스트 알람이 울립니다. 화면을 꺼도 됩니다." else "테스트 예약 실패 — 알람 권한을 확인하세요",
                Toast.LENGTH_LONG
            ).show()
        }

        btnRefresh.setOnClickListener { refreshFromGitHub() }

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

    private fun afterToggle() {
        val res = runCatching { AlarmScheduler.rescheduleAll(this) }.getOrNull()
        renderStatus(res)
        renderCard()
        renderCountdown()
    }

    override fun onResume() {
        super.onResume()
        bindAll()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    private fun bindAll() {
        schedule = runCatching { ScheduleStore.load(this) }.getOrNull()
        switchMorning.isChecked = AlarmScheduler.isMorningOn(this)
        switchTurn.isChecked = AlarmScheduler.isTurnOn(this)
        switchAutoStop.isChecked = AlarmScheduler.isAutoStopOn(this)
        val res = runCatching { AlarmScheduler.rescheduleAll(this) }.getOrNull()
        renderCard()
        renderList()
        renderStatus(res)
        refreshBanner()
        renderCountdown()
        renderUpdated()
    }

    private fun renderUpdated() {
        val s = schedule ?: return
        val duty = s.dutyDays.size
        val hol = s.days.size - duty
        val stamp = s.updatedAt.take(16).replace('T', ' ')
        tvUpdated.text = "승무표 기준 $stamp · 근무 ${duty}일 · 휴무 ${hol}일\n" +
            "출처: GitHub jimkdy531-jimi/n75-alarm-app"
    }

    private fun renderCard() {
        val s = schedule ?: run {
            tvDate.text = "승무표를 읽지 못했습니다"
            return
        }
        val now = System.currentTimeMillis()
        val duties = s.dutyDays
        val next = duties.firstOrNull { it.turnAlarmMs > now } ?: duties.lastOrNull()
        if (next == null) {
            tvDate.text = "승무표에 근무일이 없습니다"
            return
        }
        val departMs = next.departMs
        val today = TimeFmt.now().toLocalDate()
        val departDate = TimeFmt.of(departMs).toLocalDate()
        val isToday = departDate == today || next.date == today.toString()

        tvCardLabel.text = if (isToday) "오늘 근무" else "다음 근무"
        tvDate.text = TimeFmt.dateLong(departMs)
        tvShift.text = "${next.shift}번 · 차번 ${next.bus}"
        tvDepart.text = "출발 ${TimeFmt.hhmm(departMs)}" +
            if (departDate.toString() != next.date) " (다음 날)" else ""
        tvMorning.text = "모닝콜 ${TimeFmt.hhmm(next.morningCallMs)} (출발 2시간 전)" +
            if (!AlarmScheduler.isMorningOn(this)) " · 꺼짐" else ""
        tvTurn.text = "회차출발 ${TimeFmt.hhmm(next.turnMs)} · 알람 ${TimeFmt.hhmmss(next.turnAlarmMs)}" +
            if (!AlarmScheduler.isTurnOn(this)) " · 꺼짐" else ""
    }

    private fun computeNextAlarm(): Long {
        val s = schedule ?: return 0L
        val now = System.currentTimeMillis()
        var best = 0L
        for (d in s.dutyDays) {
            if (AlarmScheduler.isMorningOn(this) && d.morningCallMs > now) {
                if (best == 0L || d.morningCallMs < best) best = d.morningCallMs
            }
            if (AlarmScheduler.isTurnOn(this) && d.turnAlarmMs > now) {
                if (best == 0L || d.turnAlarmMs < best) best = d.turnAlarmMs
            }
        }
        return best
    }

    private fun renderCountdown() {
        nextAlarmMs = computeNextAlarm()
        if (nextAlarmMs <= 0L) {
            tvCountdown.text = "예약된 알람 없음"
            return
        }
        val left = nextAlarmMs - System.currentTimeMillis()
        val when_ = TimeFmt.dateShort(nextAlarmMs) + " " + TimeFmt.hhmm(nextAlarmMs)
        tvCountdown.text = "다음 알람까지 ${TimeFmt.remaining(left)}\n$when_"
    }

    private fun renderStatus(res: AlarmScheduler.Result?) {
        tvStatus.text = res?.message ?: "예약 상태를 확인하지 못했습니다"
    }

    private fun renderList() {
        val s = schedule ?: return
        listContainer.removeAllViews()
        val inflater = LayoutInflater.from(this)
        val today = TimeFmt.now().toLocalDate()
        val density = resources.displayMetrics.density
        for (d in s.days) {
            val v = inflater.inflate(R.layout.item_shift, listContainer, false)
            val tvDay = v.findViewById<TextView>(R.id.tvDay)
            val tvMain = v.findViewById<TextView>(R.id.tvMain)
            val tvSub = v.findViewById<TextView>(R.id.tvSub)
            val tvTag = v.findViewById<TextView>(R.id.tvTag)

            val md = d.date.substring(5).replace('-', '/')
            tvDay.text = "$md(${d.weekday})"

            val isToday = runCatching { LocalDate.parse(d.date) == today }.getOrDefault(false)
            val isPast = runCatching { LocalDate.parse(d.date).isBefore(today) }.getOrDefault(false)

            if (d.duty) {
                tvMain.text = "${d.shift}번 · 차번 ${d.bus}"
                tvSub.text = "출발 ${TimeFmt.hhmm(d.departMs)} · 회차 ${TimeFmt.hhmm(d.turnMs)}"
                tvTag.text = if (isToday) "오늘" else ""
                val mainColor = when {
                    isToday -> getColor(R.color.accent)
                    isPast -> getColor(R.color.text_faint)
                    else -> getColor(R.color.text)
                }
                tvDay.setTextColor(mainColor)
                tvMain.setTextColor(mainColor)
                tvSub.setTextColor(if (isPast) getColor(R.color.text_faint) else getColor(R.color.text_dim))
                tvTag.setTextColor(getColor(R.color.accent))
            } else {
                tvMain.text = "휴무"
                tvSub.text = "쉬는 날"
                tvTag.text = if (isToday) "오늘" else ""
                tvDay.setTextColor(getColor(R.color.holiday))
                tvMain.setTextColor(getColor(R.color.holiday))
                tvSub.setTextColor(getColor(R.color.text_faint))
                tvTag.setTextColor(getColor(R.color.accent))
            }

            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.bottomMargin = (6 * density).toInt()
            v.layoutParams = lp
            listContainer.addView(v)
        }
    }

    private data class Issue(val id: String, val title: String, val sub: String)

    @SuppressLint("BatteryLife")
    private fun currentIssues(): List<Issue> {
        val out = ArrayList<Issue>()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            out.add(Issue("notif", "① 알림 권한이 꺼져 있어요", "알람 화면과 소리를 띄우려면 알림을 허용해야 합니다."))
        }
        if (Build.VERSION.SDK_INT in 31..32 && !AlarmScheduler.exactAlarmsAllowed(this)) {
            out.add(Issue("exact", "② 정확한 알람 권한이 꺼져 있어요", "'알람 및 리마인더'를 허용해야 정시에 울립니다."))
        }
        if (Build.VERSION.SDK_INT >= 34) {
            val nm = getSystemService(NotificationManager::class.java)
            if (nm != null && !nm.canUseFullScreenIntent()) {
                out.add(Issue("fsi", "③ 전체 화면 알림 권한이 꺼져 있어요", "잠금화면 위로 알람 화면을 띄우려면 허용해 주세요."))
            }
        }
        val pm = getSystemService(PowerManager::class.java)
        if (pm != null && !pm.isIgnoringBatteryOptimizations(packageName)) {
            out.add(Issue("battery", "④ 배터리 최적화에서 제외해 주세요", "삼성폰은 절전 대상이면 알람이 늦게 울릴 수 있습니다."))
        }
        return out
    }

    private fun refreshBanner() {
        val issues = currentIssues()
        if (issues.isEmpty()) {
            banner.visibility = View.GONE
            firstIssueId = null
            return
        }
        banner.visibility = View.VISIBLE
        firstIssueId = issues.first().id
        tvBanner.text = if (issues.size == 1) issues.first().title
        else "${issues.first().title}  (외 ${issues.size - 1}건)"
        tvBannerSub.text = issues.first().sub
        btnBanner.text = when (issues.first().id) {
            "notif" -> "알림 허용하기"
            "exact" -> "알람 권한 허용하기"
            "fsi" -> "전체 화면 알림 허용하기"
            else -> "배터리 최적화 해제"
        }
        btnBanner.setOnClickListener { fix(firstIssueId) }
    }

    @SuppressLint("BatteryLife")
    private fun fix(id: String?) {
        try {
            when (id) {
                "notif" -> {
                    if (Build.VERSION.SDK_INT >= 33)
                        notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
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
            Toast.makeText(this, "설정을 직접 열어 허용해 주세요", Toast.LENGTH_LONG).show()
        }
    }

    private fun refreshFromGitHub() {
        if (refreshing) return
        refreshing = true
        btnRefresh.isEnabled = false
        btnRefresh.text = "🔄 받아오는 중…"
        Thread {
            val result = runCatching { ScheduleStore.fetchRemote(this) }
            runOnUiThread {
                refreshing = false
                btnRefresh.isEnabled = true
                btnRefresh.text = "🔄 승무표 새로고침 (GitHub)"
                val err = result.exceptionOrNull()
                if (err == null) {
                    Toast.makeText(this, "승무표를 새로 받았습니다", Toast.LENGTH_SHORT).show()
                    bindAll()
                } else {
                    Toast.makeText(
                        this,
                        "새로고침 실패: ${err.message}\n앱에 저장된 승무표로 계속합니다",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
