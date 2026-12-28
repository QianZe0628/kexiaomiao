package cn.edu.haust.campusassistant

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.app.NotificationManagerCompat
import cn.edu.haust.campusassistant.core.push.PushAlarms
import cn.edu.haust.campusassistant.core.push.PushContract
import cn.edu.haust.campusassistant.core.push.PushNotifications
import kotlin.math.roundToInt

/**
 * 作业/章节测验截止前 3 小时/1 小时原生强制弹窗（支持锁屏亮屏弹出与桌面上层悬浮弹出）。
 * exported="false"，仅由 DdlAlertReceiver / 应用内试弹触发。
 */
class DdlAlertActivity : ComponentActivity() {
    private var alertTitle = "距离截止不足 3 小时！"
    private var alertBody = "检测到学习通作业或章节测验临近截止，请立即前往提交。"
    private var leadLabel = "截止前 3 小时"
    private var alertId = PushContract.DDL_NOTIFICATION_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        applyLockScreenFlags()
        setFinishOnTouchOutside(false)
        readExtras(intent)
        setContentView(buildAlertView())
        triggerUrgentVibration()
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    snoozeAndFinish()
                }
            },
        )
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readExtras(intent)
        setContentView(buildAlertView())
        triggerUrgentVibration()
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
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
        )
    }

    private fun readExtras(intent: Intent?) {
        if (intent == null) return
        alertId = intent.getIntExtra(PushContract.EXTRA_ID, PushContract.DDL_NOTIFICATION_ID)
        intent.getStringExtra(PushContract.EXTRA_TITLE)?.trim()?.takeIf { it.isNotEmpty() }?.let { alertTitle = it }
        intent.getStringExtra(PushContract.EXTRA_BODY)?.trim()?.takeIf { it.isNotEmpty() }?.let { alertBody = it }
        intent.getStringExtra(PushContract.EXTRA_LEAD_LABEL)?.trim()?.takeIf { it.isNotEmpty() }?.let { leadLabel = it }
    }

    private fun triggerUrgentVibration() {
        runCatching {
            val pattern = longArrayOf(0L, 200L, 90L, 240L, 90L, 280L)
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(Vibrator::class.java)
            }
            if (vib?.hasVibrator() == true) {
                vib.vibrate(VibrationEffect.createWaveform(pattern, -1))
            }
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).roundToInt()

    private fun buildAlertView(): View {
        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val cardBg = Color.parseColor(if (dark) "#1C1015" else "#FFF9F8")
        val cardStroke = Color.parseColor(if (dark) "#66FF453A" else "#44FF3B30")
        val innerBg = Color.parseColor(if (dark) "#18FFFFFF" else "#FFFFFFFF")
        val inkPrimary = Color.parseColor(if (dark) "#F5F7FC" else "#14192B")
        val inkSecondary = Color.parseColor(if (dark) "#CBD5E1" else "#475569")
        val badgeBg = Color.parseColor(if (dark) "#38FF453A" else "#20FF3B30")
        val badgeFg = Color.parseColor(if (dark) "#FF8A80" else "#D9261C")
        val secBtnBg = Color.parseColor(if (dark) "#22FFFFFF" else "#120F172A")

        val root = FrameLayout(this).apply { setPadding(dp(18), dp(24), dp(18), dp(24)) }
        val scroll = ScrollView(this).apply { isFillViewport = false }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(22), dp(20), dp(18))
            elevation = dp(18).toFloat()
            background = GradientDrawable().apply {
                setColor(cardBg)
                cornerRadius = dp(28).toFloat()
                setStroke(dp(1), cardStroke)
            }
        }

        card.addView(
            TextView(this).apply {
                text = "🚨 学习通作业${leadLabel}强制提醒"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                setTypeface(null, Typeface.BOLD)
                setTextColor(badgeFg)
                setPadding(dp(12), dp(5), dp(12), dp(5))
                background = GradientDrawable().apply {
                    setColor(badgeBg)
                    cornerRadius = dp(999).toFloat()
                }
            },
        )

        card.addView(
            TextView(this).apply {
                text = alertTitle
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
                setTypeface(null, Typeface.BOLD)
                setTextColor(inkPrimary)
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(12) }
            },
        )

        val detailBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(innerBg)
                cornerRadius = dp(18).toFloat()
                setStroke(dp(1), cardStroke)
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(14) }
        }
        detailBox.addView(
            TextView(this).apply {
                text = alertBody
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
                setLineSpacing(dp(4).toFloat(), 1f)
                setTextColor(inkPrimary)
            },
        )
        detailBox.addView(
            TextView(this).apply {
                text = "点击下方按钮直达科小喵 → 学习通提交页，避免临近截止忘交作业。"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(inkSecondary)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(8) }
            },
        )
        card.addView(detailBox)

        card.addView(
            TextView(this).apply {
                text = "立即打开科小喵去交作业  ›"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                minHeight = dp(48)
                setPadding(dp(16), dp(12), dp(16), dp(12))
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(Color.parseColor("#FF564D"), Color.parseColor("#E61C12")),
                ).apply { cornerRadius = dp(16).toFloat() }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = dp(16) }
                setOnClickListener { openAppRescue() }
            },
        )

        val subRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10) }
        }
        subRow.addView(
            TextView(this).apply {
                text = "30 分钟后再弹"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setTypeface(null, Typeface.BOLD)
                setTextColor(inkPrimary)
                gravity = Gravity.CENTER
                minHeight = dp(42)
                background = GradientDrawable().apply {
                    setColor(secBtnBg)
                    cornerRadius = dp(14).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    rightMargin = dp(8)
                }
                setOnClickListener { snoozeAndFinish() }
            },
        )
        subRow.addView(
            TextView(this).apply {
                text = "知道了"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setTypeface(null, Typeface.BOLD)
                setTextColor(inkSecondary)
                gravity = Gravity.CENTER
                minHeight = dp(42)
                background = GradientDrawable().apply {
                    setColor(secBtnBg)
                    cornerRadius = dp(14).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener {
                    runCatching { NotificationManagerCompat.from(this@DdlAlertActivity).cancel(alertId) }
                    finish()
                }
            },
        )
        card.addView(subRow)

        scroll.addView(card)
        root.addView(
            scroll,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )
        return root
    }

    private fun openAppRescue() {
        runCatching { NotificationManagerCompat.from(this).cancel(alertId) }
        val launch = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            putExtra(PushContract.EXTRA_ROUTE, "chaoxing")
        }
        val km = getSystemService(KeyguardManager::class.java)
        if (km != null && km.isKeyguardLocked) {
            km.requestDismissKeyguard(
                this,
                object : KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        startActivity(launch)
                        finish()
                    }

                    override fun onDismissCancelled() {
                        startActivity(launch)
                        finish()
                    }
                },
            )
            return
        }
        startActivity(launch)
        finish()
    }

    private fun snoozeAndFinish() {
        runCatching { NotificationManagerCompat.from(this).cancel(alertId) }
        val am = getSystemService(AlarmManager::class.java)
        if (am != null) {
            val triggerAt = System.currentTimeMillis() + SNOOZE_MS
            val intent = Intent(this, DdlAlertReceiver::class.java).apply {
                action = PushContract.ACTION_DDL_ALERT_FIRE
                putExtra(PushContract.EXTRA_ID, alertId)
                putExtra(PushContract.EXTRA_TITLE, alertTitle)
                putExtra(PushContract.EXTRA_BODY, alertBody)
                putExtra(PushContract.EXTRA_LEAD_LABEL, leadLabel)
            }
            val pi = PendingIntent.getBroadcast(this, alertId, intent, PushAlarms.UPDATE_FLAGS)
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            if (canExact) {
                runCatching {
                    val show = PushNotifications.launchPendingIntent(this, PushContract.ALARM_CLOCK_SHOW_REQ, "chaoxing")
                    am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAt, show), pi)
                }.onFailure { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi) }
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        }
        Toast.makeText(this, "已延后 30 分钟后再次弹窗提醒", Toast.LENGTH_SHORT).show()
        finish()
    }

    companion object {
        private const val SNOOZE_MS = 30 * 60_000L
    }
}
