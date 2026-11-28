package com.kimdongyun.n75alarm

import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.core.widget.TextViewCompat

/**
 * 큰 글씨·고대비 화면을 코드로 만들기 위한 도우미.
 * 노안이 있는 사용자를 위해 본문 17sp 이상, 주요 숫자 24sp 이상을 쓴다.
 */
object Ui {

    fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

    fun lp(
        width: Int = ViewGroup.LayoutParams.MATCH_PARENT,
        height: Int = ViewGroup.LayoutParams.WRAP_CONTENT,
        weight: Float = 0f,
        top: Int = 0,
        bottom: Int = 0
    ): LinearLayout.LayoutParams = LinearLayout.LayoutParams(width, height, weight).apply {
        topMargin = top
        bottomMargin = bottom
    }

    fun mp(top: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = top }

    fun text(
        ctx: Context,
        t: CharSequence,
        sizeSp: Float,
        color: Int = R.color.text,
        bold: Boolean = false,
        gravity: Int = Gravity.START
    ): TextView = TextView(ctx).apply {
        text = t
        textSize = sizeSp
        setTextColor(ContextCompat.getColor(ctx, color))
        if (bold) setTypeface(typeface, Typeface.BOLD)
        this.gravity = gravity
        includeFontPadding = true
    }

    fun mono(ctx: Context, t: CharSequence, sizeSp: Float, color: Int = R.color.text_dim): TextView =
        text(ctx, t, sizeSp, color).apply {
            setTypeface(Typeface.MONOSPACE)
        }

    /**
     * 한 줄 안에 꼭 들어가야 하는 글자(시계·제목·달력 숫자)를 폭에 맞춰 줄인다.
     * 시스템 글꼴을 크게 키워도 잘리거나 세로로 찌그러지지 않게 한다.
     */
    fun fitOneLine(tv: TextView, maxSp: Float, minSp: Float = 12f) {
        tv.maxLines = 1
        tv.ellipsize = null
        tv.includeFontPadding = true
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
            tv, minSp.toInt().coerceAtLeast(6), maxSp.toInt(), 1, TypedValue.COMPLEX_UNIT_SP
        )
    }

    /**
     * 여러 줄로 넘어가도 되는 글자(노선 배지·긴 설명)를 정해진 줄 수 안에서 자른다.
     * 폭이 좁으면 말줄임(…)으로 끝나고, 글자가 잘려 보이지 않는다.
     */
    fun wrapLines(tv: TextView, maxLines: Int) {
        tv.maxLines = maxLines
        tv.ellipsize = TextUtils.TruncateAt.END
        tv.isSingleLine = false
    }

    fun edit(ctx: Context, hint: String, type: Int = InputType.TYPE_CLASS_TEXT, value: String = ""): EditText =
        EditText(ctx).apply {
            this.hint = hint
            setText(value)
            textSize = 20f
            setTextColor(ContextCompat.getColor(ctx, R.color.text))
            setHintTextColor(ContextCompat.getColor(ctx, R.color.text_faint))
            inputType = type
            setPadding(dp(ctx, 12f), dp(ctx, 10f), dp(ctx, 12f), dp(ctx, 10f))
            background = ContextCompat.getDrawable(ctx, R.drawable.bg_chip)
        }

    fun button(
        ctx: Context,
        label: String,
        primary: Boolean = true,
        danger: Boolean = false,
        sizeSp: Float = 20f,
        onClick: () -> Unit
    ): Button = Button(ctx).apply {
        text = label
        textSize = sizeSp
        isAllCaps = false
        // 좁은 폭·큰 글씨에서는 두 줄로 넘어가게 하고, 잘라내지 않는다.
        maxLines = 3
        ellipsize = null
        includeFontPadding = true
        setPadding(dp(ctx, 10f), dp(ctx, 12f), dp(ctx, 10f), dp(ctx, 12f))
        setTypeface(typeface, if (primary || danger) Typeface.BOLD else Typeface.NORMAL)
        minHeight = dp(ctx, 58f)
        backgroundTintList = ContextCompat.getColorStateList(
            ctx,
            when {
                danger -> R.color.danger
                primary -> R.color.accent
                else -> R.color.card2
            }
        )
        setTextColor(ContextCompat.getColor(ctx, if (danger) android.R.color.white else if (primary) R.color.bg else R.color.text))
        setOnClickListener { onClick() }
        stateListAnimator = null
    }

    fun card(ctx: Context): LinearLayout = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        background = ContextCompat.getDrawable(ctx, R.drawable.bg_card)
        setPadding(dp(ctx, 16f), dp(ctx, 14f), dp(ctx, 16f), dp(ctx, 16f))
    }

    /** 버튼들을 한 줄에 너무 많이 넣지 않고 [perRow]개씩 나눠 담는다(큰 글씨에서 글자 잘림 방지). */
    fun buttonGrid(ctx: Context, perRow: Int, items: List<Pair<String, () -> Unit>>): LinearLayout {
        val col = column(ctx)
        var i = 0
        while (i < items.size) {
            val row = row(ctx)
            for (j in 0 until perRow) {
                val idx = i + j
                if (idx >= items.size) break
                if (j > 0) row.addView(View(ctx), LinearLayout.LayoutParams(dp(ctx, 6f), 1))
                row.addView(
                    button(ctx, items[idx].first, primary = false, sizeSp = 16f) { items[idx].second() },
                    lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f)
                )
            }
            if (i > 0) col.addView(row, mp(dp(ctx, 6f))) else col.addView(row)
            i += perRow
        }
        return col
    }

    fun row(ctx: Context, gravity: Int = Gravity.CENTER_VERTICAL): LinearLayout =
        LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            this.gravity = gravity
        }

    fun column(ctx: Context): LinearLayout = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

    fun switchRow(ctx: Context, label: String, checked: Boolean, onChange: (Boolean) -> Unit): Pair<LinearLayout, SwitchCompat> {
        val row = row(ctx)
        row.setPadding(0, dp(ctx, 6f), 0, dp(ctx, 6f))
        val tv = text(ctx, label, 20f, R.color.text, bold = true)
        row.addView(tv, lp(height = ViewGroup.LayoutParams.WRAP_CONTENT, weight = 1f))
        val sw = SwitchCompat(ctx).apply {
            isChecked = checked
            setOnCheckedChangeListener { _, v -> onChange(v) }
        }
        row.addView(sw)
        return row to sw
    }

    fun divider(ctx: Context): View = View(ctx).apply {
        setBackgroundColor(ContextCompat.getColor(ctx, R.color.card2))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 1f)).apply {
            topMargin = dp(ctx, 10f)
            bottomMargin = dp(ctx, 10f)
        }
    }

    fun gap(ctx: Context, heightDp: Float): View = View(ctx).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, heightDp))
    }

    /** 스크롤 본문을 만들고 (스크롤뷰, 본문 컨테이너)를 돌려준다. */
    fun scrolling(ctx: Context): Pair<android.widget.ScrollView, LinearLayout> {
        val sv = android.widget.ScrollView(ctx).apply {
            setBackgroundColor(ContextCompat.getColor(ctx, R.color.bg))
            isFillViewport = true
        }
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 18f), dp(ctx, 20f), dp(ctx, 18f), dp(ctx, 40f))
        }
        sv.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return sv to box
    }

    fun toast(ctx: Context, msg: String) {
        android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show()
    }

    fun alert(ctx: Context, title: String, message: String) {
        android.app.AlertDialog.Builder(ctx)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("확인", null)
            .show()
    }
}
