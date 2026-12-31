package cn.edu.haust.campusassistant.feature.focus

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DoNotDisturbOn
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import cn.edu.haust.campusassistant.R
import cn.edu.haust.campusassistant.core.designsystem.HapticKind
import cn.edu.haust.campusassistant.core.designsystem.IosDivider
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.core.designsystem.LocalIsDarkTheme
import cn.edu.haust.campusassistant.core.designsystem.WinterFilterPill
import cn.edu.haust.campusassistant.core.designsystem.WinterPanel
import cn.edu.haust.campusassistant.core.designsystem.rememberNativeHaptics
import cn.edu.haust.campusassistant.core.designsystem.rememberWinterColors
import cn.edu.haust.campusassistant.core.push.PushContract
import cn.edu.haust.campusassistant.core.push.PushNotifications
import cn.edu.haust.campusassistant.data.CampusZone
import com.itos.coui.shape.CouiShape
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.delay

private val FOCUS_PRESETS_MIN = listOf(25, 45, 60)
private val FOCUS_TAGS = listOf("期末复习", "高数刷题", "英语四六级", "编程实验", "论文阅读")

private fun formatClock(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val h = safe / 3600
    val m = (safe % 3600) / 60
    val s = safe % 60
    return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.ROOT, "%02d:%02d", m, s)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FocusModeScreen(
    username: String,
    bottomPadding: Dp,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val iris = IrisKeepsake.palette
    val colors = rememberWinterColors()
    val dark = LocalIsDarkTheme.current
    val haptics = rememberNativeHaptics()

    var modeIndex by rememberSaveable { mutableIntStateOf(0) } // 0 = 番茄钟, 1 = 正计时
    var presetMinutes by rememberSaveable { mutableIntStateOf(25) }
    var selectedTag by rememberSaveable { mutableStateOf(FOCUS_TAGS.first()) }
    var running by rememberSaveable { mutableStateOf(false) }
    var paused by rememberSaveable { mutableStateOf(false) }
    var elapsedSeconds by rememberSaveable { mutableIntStateOf(0) }
    var accumulatedMs by rememberSaveable { mutableStateOf(0L) }
    var startedAtMs by rememberSaveable { mutableStateOf(0L) }
    var autoDnd by rememberSaveable { mutableStateOf(false) }
    var noiseKind by rememberSaveable { mutableStateOf(AmbientNoiseKind.OFF) }
    var noiseVolume by rememberSaveable { mutableFloatStateOf(0.45f) }

    var summary by remember(username) { mutableStateOf(FocusSessionStore.readSummary(context, username)) }
    val noisePlayer = remember { AmbientNoisePlayer() }
    val notifications = remember(context) { PushNotifications(context.applicationContext) }
    val notificationManager = remember(context) { context.getSystemService(NotificationManager::class.java) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasDndPerm by remember {
        mutableStateOf(notificationManager?.isNotificationPolicyAccessGranted == true)
    }
    DisposableEffect(lifecycleOwner, notificationManager) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasDndPerm = notificationManager?.isNotificationPolicyAccessGranted == true
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var ownedDndPrevFilter by remember { mutableStateOf<Int?>(null) }

    fun applyFocusDnd(enable: Boolean) {
        val mgr = notificationManager ?: return
        if (!mgr.isNotificationPolicyAccessGranted) return
        if (enable && ownedDndPrevFilter == null) {
            val prev = mgr.currentInterruptionFilter
            if (runCatching { mgr.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY) }.isSuccess) {
                ownedDndPrevFilter = prev
            }
        } else if (!enable && ownedDndPrevFilter != null) {
            val prev = ownedDndPrevFilter!!
            ownedDndPrevFilter = null
            runCatching {
                if (Build.VERSION.SDK_INT >= 35) {
                    mgr.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
                } else {
                    mgr.setInterruptionFilter(prev)
                }
            }
        }
    }

    fun updateLiveNotification(active: Boolean, displayClock: String) {
        if (!active) {
            notifications.cancel(PushContract.FOCUS_NOTIFICATION_ID)
            return
        }
        notifications.ensureChannels()
        if (!notifications.canPost(PushContract.CHANNEL_FOCUS)) return
        val modeWord = if (modeIndex == 0) "番茄倒计时" else "自由专注"
        val builder = NotificationCompat.Builder(context, PushContract.CHANNEL_FOCUS)
            .setSmallIcon(R.drawable.ic_stat_kexiaomiao)
            .setColor(0xFF007AFF.toInt())
            .setContentTitle("$selectedTag · $displayClock")
            .setContentText(if (paused) "已暂停 · 点击返回自习专注" else "$modeWord 进行中 · 保持专注")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setContentIntent(PushNotifications.launchPendingIntent(context, PushContract.FOCUS_NOTIFICATION_ID, "focus"))
        notifications.postBuilt(PushContract.FOCUS_NOTIFICATION_ID, builder.build())
    }

    fun completeSession(completedFull: Boolean) {
        val recordedMins = when {
            completedFull && modeIndex == 0 -> presetMinutes
            elapsedSeconds >= 60 -> (elapsedSeconds / 60).coerceAtLeast(1)
            else -> 0
        }
        running = false
        paused = false
        elapsedSeconds = 0
        noisePlayer.stop()
        applyFocusDnd(false)
        updateLiveNotification(false, "")

        if (recordedMins > 0) {
            summary = FocusSessionStore.recordCompleted(
                context = context,
                username = username,
                durationMinutes = recordedMins,
                tag = selectedTag,
                mode = if (modeIndex == 0) "pomodoro" else "stopwatch",
            )
            haptics.perform(HapticKind.CONFIRM)
            Toast.makeText(context, "已完成 $recordedMins 分钟「$selectedTag」专注，已计入学习足迹", Toast.LENGTH_SHORT).show()
            if (completedFull) {
                notifications.post(
                    id = PushContract.FOCUS_NOTIFICATION_ID + 1,
                    channel = PushContract.CHANNEL_COURSE,
                    title = "专注完成 · $selectedTag（${recordedMins} 分钟）",
                    body = "休息 5 分钟活动一下吧，今日累计已专注 ${summary.todayMinutes} 分钟。",
                    route = "focus",
                )
            }
        } else {
            Toast.makeText(context, "专注不足 1 分钟，未计入统计", Toast.LENGTH_SHORT).show()
        }
    }

    val totalTargetSeconds = presetMinutes * 60
    val displaySeconds = if (modeIndex == 0) (totalTargetSeconds - elapsedSeconds).coerceAtLeast(0) else elapsedSeconds
    val progressFraction = if (modeIndex == 0) {
        (elapsedSeconds.toFloat() / totalTargetSeconds.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    } else {
        ((elapsedSeconds % 3600).toFloat() / 3600f).coerceIn(0f, 1f)
    }

    LaunchedEffect(running, paused, modeIndex, presetMinutes) {
        if (!running || paused) return@LaunchedEffect
        while (running && !paused) {
            val elapsed = activeFocusMillis(accumulatedMs, startedAtMs, android.os.SystemClock.elapsedRealtime())
            val previousSeconds = elapsedSeconds
            elapsedSeconds = (elapsed / 1000L).toInt()
            if (modeIndex == 0 && elapsedSeconds >= totalTargetSeconds) {
                completeSession(completedFull = true)
                break
            } else if (elapsedSeconds / 15 != previousSeconds / 15 || elapsedSeconds == 1) {
                val clock = formatClock(if (modeIndex == 0) (totalTargetSeconds - elapsedSeconds).coerceAtLeast(0) else elapsedSeconds)
                updateLiveNotification(true, clock)
            }
            delay(1000L - elapsed % 1000L)
        }
    }

    LaunchedEffect(running, paused, noiseKind) {
        if (running && !paused && noiseKind != AmbientNoiseKind.OFF) {
            noisePlayer.start(noiseKind, noiseVolume)
        } else {
            noisePlayer.stop()
        }
    }

    LaunchedEffect(noiseVolume) {
        noisePlayer.setVolume(noiseVolume)
    }

    DisposableEffect(Unit) {
        onDispose {
            noisePlayer.stop()
            applyFocusDnd(false)
            notifications.cancel(PushContract.FOCUS_NOTIFICATION_ID)
        }
    }

    val timeFmt = remember { DateTimeFormatter.ofPattern("M/d HH:mm", Locale.CHINA).withZone(CampusZone) }

    LiquidDetailScaffold(
        title = "自习专注",
        subtitle = if (running) (if (paused) "已暂停" else "专注进行中") else "番茄钟 · 勿扰联动 · 合成白噪音",
        onBack = {
            noisePlayer.stop()
            applyFocusDnd(false)
            notifications.cancel(PushContract.FOCUS_NOTIFICATION_ID)
            onBack()
        },
        modifier = Modifier.background(iris.ground),
    ) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().navigationBarsPadding(),
            contentPadding = PaddingValues(
                start = IrisDimens.SidePadding,
                top = insets.calculateTopPadding() + 8.dp,
                end = IrisDimens.SidePadding,
                bottom = bottomPadding + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "focus_mode_switch") {
                LiquidSegmentedControl(
                    items = listOf("番茄专注", "自由正计时"),
                    selectedIndex = modeIndex,
                    onSelect = { idx ->
                        if (!running) {
                            modeIndex = idx
                            elapsedSeconds = 0
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // 核心圆环计时器卡片
            item(key = "focus_ring_hero") {
                IrisCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = CouiShape(24.dp, 2.5f),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Box(
                            modifier = Modifier.size(204.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            val trackColor = if (dark) Color(0xFF22304D) else iris.chip
                            val ringColor = if (paused) colors.amber else colors.blue
                            Canvas(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                                val stroke = Stroke(width = 11.dp.toPx(), cap = StrokeCap.Round)
                                drawArc(
                                    color = trackColor,
                                    startAngle = -90f,
                                    sweepAngle = 360f,
                                    useCenter = false,
                                    style = stroke,
                                )
                                val sweep = if (running) (progressFraction * 360f).coerceAtLeast(4f) else 0f
                                if (sweep > 0f) {
                                    drawArc(
                                        color = ringColor,
                                        startAngle = -90f,
                                        sweepAngle = sweep,
                                        useCenter = false,
                                        style = stroke,
                                    )
                                }
                            }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = colors.blue.copy(alpha = 0.14f),
                                ) {
                                    Text(
                                        text = selectedTag,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.blue,
                                    )
                                }
                                Text(
                                    text = formatClock(displaySeconds),
                                    style = MaterialTheme.typography.displayMedium.copy(
                                        fontSize = 42.sp,
                                        fontFeatureSettings = "tnum",
                                        letterSpacing = (-1).sp,
                                    ),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = iris.ink,
                                )
                                Text(
                                    text = when {
                                        !running -> if (modeIndex == 0) "目标 $presetMinutes 分钟" else "点击下方开始正计时"
                                        paused -> "已暂停"
                                        modeIndex == 0 -> "已专注 ${elapsedSeconds / 60} 分钟"
                                        else -> "保持心流状态"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = iris.grey,
                                )
                            }
                        }

                        if (!running && modeIndex == 0) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                FOCUS_PRESETS_MIN.forEach { mins ->
                                    WinterFilterPill(
                                        label = "$mins 分钟",
                                        selected = presetMinutes == mins,
                                        onClick = {
                                            haptics.perform(HapticKind.TICK)
                                            presetMinutes = mins
                                            elapsedSeconds = 0
                                        accumulatedMs = 0L
                                        startedAtMs = android.os.SystemClock.elapsedRealtime()
                                        },
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (!running) {
                                LiquidButton(
                                    text = "开始专注",
                                    leadingIcon = Icons.Outlined.PlayArrow,
                                    onClick = {
                                        haptics.perform(HapticKind.CONFIRM)
                                        running = true
                                        paused = false
                                        elapsedSeconds = 0
                                        accumulatedMs = 0L
                                        startedAtMs = android.os.SystemClock.elapsedRealtime()
                                        if (autoDnd) applyFocusDnd(true)
                                        updateLiveNotification(true, formatClock(displaySeconds))
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                LiquidButton(
                                    text = if (paused) "继续" else "暂停",
                                    leadingIcon = if (paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                    onClick = {
                                        haptics.perform(HapticKind.CLICK)
                                        val nowMs = android.os.SystemClock.elapsedRealtime()
                                        if (paused) {
                                            startedAtMs = nowMs
                                        } else {
                                            accumulatedMs = activeFocusMillis(accumulatedMs, startedAtMs, nowMs)
                                            elapsedSeconds = (accumulatedMs / 1000L).toInt()
                                        }
                                        paused = !paused
                                        updateLiveNotification(true, formatClock(displaySeconds))
                                    },
                                    primary = paused,
                                    modifier = Modifier.weight(1f),
                                )
                                LiquidButton(
                                    text = "结束并记录",
                                    leadingIcon = Icons.Outlined.Stop,
                                    onClick = { completeSession(completedFull = false) },
                                    primary = false,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }

            // 专注主题标签
            item(key = "focus_tags") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "专注主题",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = iris.ink,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FOCUS_TAGS.forEach { tag ->
                            WinterFilterPill(
                                label = tag,
                                selected = selectedTag == tag,
                                onClick = { selectedTag = tag },
                            )
                        }
                    }
                }
            }

            // 白噪音与勿扰联动面板
            item(key = "focus_audio_dnd") {
                WinterPanel(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(15.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.GraphicEq, null, tint = colors.blue, modifier = Modifier.size(18.dp))
                            Text(
                                text = "本地合成白噪音（零流量）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = iris.ink,
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AmbientNoiseKind.entries.forEach { kind ->
                                WinterFilterPill(
                                    label = kind.label,
                                    selected = noiseKind == kind,
                                    onClick = {
                                        haptics.perform(HapticKind.TICK)
                                        noiseKind = kind
                                    },
                                )
                            }
                        }
                        if (noiseKind != AmbientNoiseKind.OFF) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    text = "音量 ${(noiseVolume * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = iris.grey,
                                )
                                Slider(
                                    value = noiseVolume,
                                    onValueChange = { noiseVolume = it },
                                    valueRange = 0.08f..1f,
                                    modifier = Modifier.weight(1f),
                                    colors = SliderDefaults.colors(
                                        thumbColor = colors.blue,
                                        activeTrackColor = colors.blue,
                                    ),
                                )
                            }
                        }
                    }

                    IosDivider(startIndent = 16.dp, endIndent = 0.dp)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Switch) {
                                if (!hasDndPerm) {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                    Toast.makeText(context, "请授予勿扰权限后返回开启联动", Toast.LENGTH_SHORT).show()
                                } else {
                                    autoDnd = !autoDnd
                                    if (running) applyFocusDnd(autoDnd)
                                }
                            }
                            .padding(horizontal = 15.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(Icons.Outlined.DoNotDisturbOn, null, tint = colors.lilac, modifier = Modifier.size(19.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "专注时自动开启系统勿扰",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = iris.ink,
                            )
                            Text(
                                text = if (hasDndPerm) "专注开始自动静音打扰，结束后自动恢复" else "未授权系统勿扰权限 · 点击前往授权",
                                style = MaterialTheme.typography.labelSmall,
                                color = iris.grey,
                            )
                        }
                        Switch(
                            checked = autoDnd && hasDndPerm,
                            onCheckedChange = { want ->
                                if (!hasDndPerm) {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                } else {
                                    autoDnd = want
                                    if (running) applyFocusDnd(want)
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = colors.blue,
                            ),
                        )
                    }
                }
            }

            // 今日与累计专注成就
            item(key = "focus_stats") {
                IrisCard(Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(15.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Timer, null, tint = colors.mint, modifier = Modifier.size(17.dp))
                            Text(
                                text = "本机自习专注成就（同步至学期回顾）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = iris.ink,
                            )
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FocusStatTile("今日专注", "${summary.todayMinutes} 分钟", Modifier.weight(1f))
                            FocusStatTile("累计时长", "${summary.totalMinutes} 分钟", Modifier.weight(1f))
                            FocusStatTile("连续天数", "${summary.streakDays} 天", Modifier.weight(1f))
                        }
                        if (summary.recentSessions.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                summary.recentSessions.take(4).forEach { rec ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "${rec.tag} · ${rec.durationMinutes} 分钟",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = iris.ink,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = timeFmt.format(Instant.ofEpochMilli(rec.endedAtMs)),
                                            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                            color = iris.grey,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FocusStatTile(label: String, value: String, modifier: Modifier = Modifier) {
    val iris = IrisKeepsake.palette
    val dark = LocalIsDarkTheme.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (dark) Color(0xFF1A253E) else iris.ground)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp), color = iris.grey, maxLines = 1)
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = iris.ink,
            maxLines = 1,
        )
    }
}


// Use monotonic time so delayed frames and device sleep do not shorten a session.
internal fun activeFocusMillis(accumulatedMs: Long, startedAtMs: Long, nowMs: Long): Long =
    accumulatedMs + (nowMs - startedAtMs).coerceAtLeast(0L)
