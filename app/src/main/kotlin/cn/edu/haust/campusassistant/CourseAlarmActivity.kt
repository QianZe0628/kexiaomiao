package cn.edu.haust.campusassistant

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import cn.edu.haust.campusassistant.core.push.PushContract
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 科小喵 · 每日课表自动闹钟全屏锁屏响铃界面。
 * exported="false"，仅由 CourseAlarmService 在到点响铃时拉起。
 */
class CourseAlarmActivity : ComponentActivity() {
    private val clockHandler = Handler(Looper.getMainLooper())
    private var clockView: TextView? = null
    private var dateView: TextView? = null

    private var alarmTitle = "课表闹钟 · 该起床啦"
    private var alarmBody = "即将开课，请及时起床准备"
    private var audioSourceLabel = "闹钟通道响铃中"
    private var snoozeMinutes = 5

    private val clockTicker = object : Runnable {
        override fun run() {
            updateClockTexts()
            clockHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_ALARM
        applyLockScreenFlags()
        readExtras(intent)
        CourseAlarmService.registerActiveActivity(this)
        setContentView(buildAlarmView())
        updateClockTexts()
        clockHandler.postDelayed(clockTicker, 1000L)
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    CourseAlarmService.snooze(this@CourseAlarmActivity)
                    finishSafely()
                }
            },
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readExtras(intent)
        setContentView(buildAlarmView())
        updateClockTexts()
    }

    override fun onDestroy() {
        clockHandler.removeCallbacksAndMessages(null)
        CourseAlarmService.unregisterActiveActivity(this)
        super.onDestroy()
    }

    fun finishSafely() {
        if (!isFinishing) finish()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            CourseAlarmService.snooze(this)
            finishSafely()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun applyLockScreenFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_ALLOW_LOCK_WHILE_SCREEN_ON,
        )
    }

    private fun readExtras(intent: Intent?) {
        if (intent == null) return
        intent.getStringExtra(PushContract.EXTRA_TITLE)?.trim()?.takeIf { it.isNotEmpty() }?.let { alarmTitle = it }
        intent.getStringExtra(PushContract.EXTRA_BODY)?.trim()?.takeIf { it.isNotEmpty() }?.let { alarmBody = it }
        intent.getStringExtra(CourseAlarmService.EXTRA_AUDIO_SOURCE_LABEL)?.trim()?.takeIf { it.isNotEmpty() }?.let {
            audioSourceLabel = it
        } ?: run {
            audioSourceLabel = CourseAlarmService.activeAudioSourceLabel
        }
        snoozeMinutes = intent.getIntExtra(PushContract.EXTRA_SNOOZE_MINUTES, 5).coerceIn(3, 30)
    }

    private fun updateClockTexts() {
        val now = Date()
        clockView?.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
        dateView?.text = SimpleDateFormat("M月d日 EEEE", Locale.CHINA).format(now)
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).roundToInt()

    private fun buildAlarmView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(68), dp(24), dp(46))
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.parseColor("#0B162C"),
                    Color.parseColor("#112140"),
                    Color.parseColor("#0A101E"),
                ),
            )
        }

        val pill = TextView(this).apply {
            text = "⏰ 科小喵 · 课表自动闹钟"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#A5CEFF"))
            setPadding(dp(14), dp(6), dp(14), dp(6))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2454A8FF"))
                cornerRadius = dp(999).toFloat()
                setStroke(dp(1), Color.parseColor("#4454A8FF"))
            }
        }
        root.addView(pill)

        clockView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 66f)
            typeface = Typeface.create("sans-serif-light", Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(24) }
        }
        root.addView(clockView)

        dateView = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(Color.parseColor("#B8C8E6"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(4) }
        }
        root.addView(dateView)

        val infoCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#24FFFFFF"))
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.parseColor("#2FFFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(32) }
        }

        infoCard.addView(
            TextView(this).apply {
                text = alarmTitle
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            },
        )
        infoCard.addView(
            TextView(this).apply {
                text = alarmBody
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                setTextColor(Color.parseColor("#D5E3FA"))
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(8) }
            },
        )
        infoCard.addView(
            TextView(this).apply {
                text = "🔊 $audioSourceLabel"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTextColor(Color.parseColor("#8AC4FF"))
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(10) }
            },
        )
        root.addView(infoCard)

        root.addView(
            View(this).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            },
        )

        val dismissBtn = TextView(this).apply {
            text = "起床啦 · 关闭闹钟"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(16), dp(20), dp(16))
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#007AFF"), Color.parseColor("#3295FF")),
            ).apply { cornerRadius = dp(999).toFloat() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
            setOnClickListener {
                CourseAlarmService.dismiss(this@CourseAlarmActivity)
                finishSafely()
            }
        }
        root.addView(dismissBtn)

        val snoozeBtn = TextView(this).apply {
            text = "再睡 $snoozeMinutes 分钟（按音量键也可延后）"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#E2ECFF"))
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(14), dp(20), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#24FFFFFF"))
                cornerRadius = dp(999).toFloat()
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
            setOnClickListener {
                CourseAlarmService.snooze(this@CourseAlarmActivity)
                finishSafely()
            }
        }
        root.addView(snoozeBtn)

        return root
    }
}
