package cn.edu.haust.campusassistant.feature.assistant

import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOutSine
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.imeNestedScroll
import kotlinx.coroutines.CancellationException
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.KxmPetFrame
import cn.edu.haust.campusassistant.core.designsystem.LocalIsDarkTheme
import cn.edu.haust.campusassistant.core.designsystem.LocalVisualEffectMode
import cn.edu.haust.campusassistant.core.designsystem.VisualEffectMode
import cn.edu.haust.campusassistant.core.designsystem.rememberKxmPetBitmap
import cn.edu.haust.campusassistant.data.CampusSnapshot
import cn.edu.haust.campusassistant.data.CampusZone
import cn.edu.haust.campusassistant.feature.chaoxing.ChaoxingUiState
import cn.edu.haust.campusassistant.feature.chaoxing.TaskTimeline
import cn.edu.haust.scraper.eams.PeriodSchedule
import cn.edu.haust.scraper.campusmap.MapCampusId
import cn.edu.haust.scraper.chaoxing.ChaoxingParser
import cn.edu.haust.scraper.model.DataTrustLevel
import com.itos.coui.shape.CouiShape
import java.time.LocalDate
import java.time.LocalTime
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

/**
 * 科小喵一次性交互表情反应枚举。
 */
enum class KxmCatReaction {
    NONE,
    SUCCESS_NOD,
    FAILURE_DROOP,
    REST_CLASSES_DONE,
    HAPPY_TODOS_DONE,
}

data class KxmCatFeedbackEvent(
    val id: String,
    val reaction: KxmCatReaction,
)

/**
 * 可选外部事件总线：供后续接入教务同步、选课提交、充电桩盯口等真实结果事件。
 * 同一 `id` 在内存去重表内只播放一次，不会因重组/旋转/切 Tab 重复庆祝。
 */
object KxmCatFeedbackBus {
    private val _events = MutableSharedFlow<KxmCatFeedbackEvent>(extraBufferCapacity = 8)
    val events = _events.asSharedFlow()

    fun emit(event: KxmCatFeedbackEvent) {
        _events.tryEmit(event)
    }
}

internal object KxmCatOneShotMemory {
    private val consumedIds = mutableSetOf<String>()

    @Synchronized
    fun tryConsume(key: String): Boolean = consumedIds.add(key)

    @Synchronized
    fun isConsumed(key: String): Boolean = key in consumedIds

    @Synchronized
    fun clearForTest() {
        consumedIds.clear()
    }
}

/**
 * 仅在拥有可信课表数据、当前周次已知、今日至少有一节固定课且已全部下课时返回 `true`。
 */
internal fun shouldTriggerClassesDoneRest(
    data: CampusSnapshot,
    today: LocalDate,
    week: Int?,
    nowTime: LocalTime,
): Boolean {
    if (data.username.isBlank() || data.authExpired || week == null) return false
    if (data.courses.trust != DataTrustLevel.TRUSTED_LIVE && data.courses.trust != DataTrustLevel.TRUSTED_EMPTY) {
        return false
    }
    val todayCourses = data.courses.items.filter {
        it.dayOfWeek == today.dayOfWeek.value && week in it.weeks && it.endPeriod > 0
    }
    if (todayCourses.isEmpty()) return false
    val latestEnd = todayCourses.mapNotNull { PeriodSchedule.timesFor(it.endPeriod, today)?.second }.maxOrNull()
        ?: return false
    return nowTime.isAfter(latestEnd)
}

/**
 * 仅在学习通仪表盘可信且未在加载/报错/过期时返回当前未完成待办数，否则返回 `null`。
 */
internal fun resolveTrustedPendingTodoCount(
    study: ChaoxingUiState,
    nowMs: Long,
): Int? {
    val dash = study.dashboard ?: return null
    if (study.loading || study.authExpired || study.error != null || study.loggingOut) return null
    val ignored = study.settings.ignoredCourses
    val works = ChaoxingParser.filterByIgnoredCourses(dash.works, ignored) { listOf(it.course) }
    val exams = ChaoxingParser.filterByIgnoredCourses(dash.exams, ignored) { listOf(it.course) }
    val activities = ChaoxingParser.filterByIgnoredCourses(study.activities, ignored) { listOf(it.courseName) }
    val fetchedAt = dash.fetchedAtEpochMs.takeIf { it > 0 } ?: nowMs
    val timeline = TaskTimeline(works, exams, activities, fetchedAt)
    val allTodos = ChaoxingParser.buildTodos(works, exams, activities, hideNonTaskActivities = false, now = fetchedAt)
        .distinctBy { it.key }
    val active = timeline.active(allTodos, nowMs)
    val nonTaskKeys = if (!study.settings.hideNonTaskActivities) emptySet()
    else activities.filter(ChaoxingParser::isNonTaskActivity).mapTo(hashSetOf(), ChaoxingParser::getActivityKey)
    return active.count { it.key !in study.manualDone.keys && it.key !in nonTaskKeys }
}

private enum class KxmPetPhase { IDLE, THINKING, TALKING }

private data class FloatingChatTurn(
    val id: Long,
    val fromUser: Boolean,
    val text: String,
    val tag: String = "",
)

/**
 * 原生悬浮 AI 科小喵精灵与磨砂气泡对话框（1:1 复刻原版 `KexiaomiaoBubble.tsx` 体验并原生化）：
 * - 使用原版 2×2 `kxm_pet_sprites` 精灵图，带自然眨眼、思考歪头、回复跳跃动画；
 * - 支持全屏自由拖动与边缘安全吸附，点击弹出气泡对话，不遮挡主界面交互；
 * - 支持「本机快答」（课表/考试/绩点/作业 + 西苑/开元双校区食堂/驿站/澡堂电费）与「AI 模型」双引擎（复用 Android Keystore 加密的 BYOK 配置）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FloatingKxmCatOverlay(
    visible: Boolean,
    opened: Boolean,
    onOpenedChange: (Boolean) -> Unit,
    onHidePet: () -> Unit,
    onOpenFullAssistant: () -> Unit,
    data: CampusSnapshot,
    study: ChaoxingUiState,
    selectedCampus: MapCampusId,
    today: LocalDate,
    week: Int?,
    bottomPadding: Dp,
    extraBottomClearance: Dp = 0.dp,
    modifier: Modifier = Modifier,
    externalEvent: KxmCatFeedbackEvent? = null,
    currentTimeProvider: () -> LocalTime = { LocalTime.now(CampusZone) },
) {
    if (!visible) return

    val context = LocalContext.current
    val view = LocalView.current
    val density = LocalDensity.current
    val iris = IrisKeepsake.palette
    val dark = LocalIsDarkTheme.current
    val scope = rememberCoroutineScope()

    var useRemoteAi by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf("") }
    var byokConfig by remember { mutableStateOf(ByokAiStore.readConfig(context)) }
    var streamingJob by remember { mutableStateOf<Job?>(null) }
    var talking by remember { mutableStateOf(false) }
    var talkTimerJob by remember { mutableStateOf<Job?>(null) }
    var isDragging by remember { mutableStateOf(false) }
    var activeReaction by remember { mutableStateOf(KxmCatReaction.NONE) }
    var reactionNonce by remember { mutableIntStateOf(0) }
    var reactionClearJob by remember { mutableStateOf<Job?>(null) }
    var nextId by remember { mutableStateOf(1L) }
    val turns = remember(data.username, selectedCampus) { mutableStateListOf<FloatingChatTurn>() }
    val listState = rememberLazyListState()

    fun cancelReaction() {
        reactionClearJob?.cancel()
        reactionClearJob = null
        activeReaction = KxmCatReaction.NONE
    }

    fun playReactionOnce(key: String, reaction: KxmCatReaction, durationMs: Long) {
        if (reaction == KxmCatReaction.NONE) return
        if (!KxmCatOneShotMemory.tryConsume(key)) return
        // Chat and dragging strictly preempt passive celebration reactions
        if (isDragging || streamingJob != null) return
        reactionClearJob?.cancel()
        activeReaction = reaction
        reactionNonce++
        reactionClearJob = scope.launch {
            delay(durationMs)
            activeReaction = KxmCatReaction.NONE
        }
    }

    LaunchedEffect(opened) {
        if (opened) {
            cancelReaction()
            byokConfig = ByokAiStore.readConfig(context)
        }
    }
    LaunchedEffect(isDragging) {
        if (isDragging) cancelReaction()
    }
    LaunchedEffect(Unit) {
        KxmCatFeedbackBus.events.collect { event ->
            val dur = when (event.reaction) {
                KxmCatReaction.SUCCESS_NOD -> 640L
                KxmCatReaction.FAILURE_DROOP -> 700L
                KxmCatReaction.REST_CLASSES_DONE -> 780L
                KxmCatReaction.HAPPY_TODOS_DONE -> 740L
                KxmCatReaction.NONE -> 0L
            }
            if (dur > 0L) playReactionOnce(event.id, event.reaction, dur)
        }
    }
    LaunchedEffect(externalEvent?.id) {
        val event = externalEvent ?: return@LaunchedEffect
        val dur = when (event.reaction) {
            KxmCatReaction.SUCCESS_NOD -> 640L
            KxmCatReaction.FAILURE_DROOP -> 700L
            KxmCatReaction.REST_CLASSES_DONE -> 780L
            KxmCatReaction.HAPPY_TODOS_DONE -> 740L
            KxmCatReaction.NONE -> 0L
        }
        if (dur > 0L) playReactionOnce(event.id, event.reaction, dur)
    }
    LaunchedEffect(data.username, data.authExpired, data.courses.trust, data.courses.items, today, week) {
        if (shouldTriggerClassesDoneRest(data, today, week, currentTimeProvider())) {
            playReactionOnce("rest:${data.username}:$today", KxmCatReaction.REST_CLASSES_DONE, 780L)
        }
    }
    var prevPendingTodos by remember(data.username, study.dashboard?.fetchedAtEpochMs) { mutableStateOf<Int?>(null) }
    LaunchedEffect(data.username, study.dashboard?.fetchedAtEpochMs, study.manualDone, study.loading, study.error, study.authExpired) {
        val pending = resolveTrustedPendingTodoCount(study, System.currentTimeMillis())
        val prev = prevPendingTodos
        prevPendingTodos = pending
        if (prev != null && prev > 0 && pending == 0) {
            val stamp = study.dashboard?.fetchedAtEpochMs ?: 0L
            playReactionOnce("todos_done:${data.username}:$today:$stamp", KxmCatReaction.HAPPY_TODOS_DONE, 740L)
        }
    }
    LaunchedEffect(turns.size, opened) {
        if (opened && turns.isNotEmpty()) {
            listState.scrollToItem(turns.lastIndex)
        }
    }

    val bubbleBackProgress = remember { Animatable(0f) }
    LaunchedEffect(opened) {
        if (opened) bubbleBackProgress.snapTo(0f)
    }
    PredictiveBackHandler(enabled = opened) { progressFlow ->
        try {
            progressFlow.collect { event ->
                bubbleBackProgress.snapTo(event.progress.coerceIn(0f, 1f))
            }
            onOpenedChange(false)
        } catch (_: CancellationException) {
            scope.launch {
                bubbleBackProgress.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 560f))
            }
        }
    }

    val phase = when {
        streamingJob != null -> KxmPetPhase.THINKING
        talking -> KxmPetPhase.TALKING
        else -> KxmPetPhase.IDLE
    }

    fun triggerTalking(replyLen: Int) {
        talkTimerJob?.cancel()
        talking = true
        talkTimerJob = scope.launch {
            delay((1600L + replyLen * 20L).coerceAtMost(4800L))
            talking = false
        }
    }

    fun sendQuestion(raw: String, forceLocal: Boolean = false) {
        val text = raw.trim()
        if (text.isEmpty() || streamingJob != null) return
        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        draft = ""

        val runLocal = forceLocal || !useRemoteAi
        if (runLocal) {
            turns.add(FloatingChatTurn(nextId++, true, text))
            val reply = answerQuickCampusQuestion(
                question = text,
                data = data,
                study = study,
                selectedCampus = selectedCampus,
                today = today,
                week = week,
            )
            turns.add(FloatingChatTurn(nextId++, false, reply, tag = "本机问答 · ${selectedCampus.shortLabel}"))
            triggerTalking(reply.length)
            playReactionOnce("chat_ok_local:${nextId - 1}", KxmCatReaction.SUCCESS_NOD, 640L)
            return
        }

        val cfg = ByokAiStore.readConfig(context)
        byokConfig = cfg
        if (!cfg.hasApiKey && !cfg.baseUrl.startsWith("http://")) {
            turns.add(
                FloatingChatTurn(
                    nextId++,
                    false,
                    "尚未配置 AI 模型密钥。点击右上角展开图标前往「AI 对话」填写 API Key，或先切回「本机问答」免密钥查询课表、作业与${selectedCampus.shortLabel}生活信息。",
                    tag = "未配置密钥",
                ),
            )
            playReactionOnce("chat_err_key:${nextId - 1}", KxmCatReaction.FAILURE_DROOP, 700L)
            return
        }

        turns.add(FloatingChatTurn(nextId++, true, text))
        val answerIdx = turns.size
        val answerId = nextId++
        turns.add(FloatingChatTurn(answerId, false, "正在思考…", tag = cfg.model))

        streamingJob = scope.launch {
            val result = ByokAiStore.streamChat(
                context = context,
                config = cfg,
                userPrompt = text,
                counts = null,
            ) { snapshot ->
                scope.launch(Dispatchers.Main.immediate) {
                    if (answerIdx < turns.size && turns[answerIdx].id == answerId) {
                        turns[answerIdx] = turns[answerIdx].copy(text = snapshot)
                    }
                }
            }
            result.onSuccess { full ->
                if (answerIdx < turns.size && turns[answerIdx].id == answerId) {
                    turns[answerIdx] = turns[answerIdx].copy(text = full)
                }
                triggerTalking(full.length)
                playReactionOnce("chat_ok_ai:$answerId", KxmCatReaction.SUCCESS_NOD, 640L)
            }.onFailure { err ->
                val partial = turns.getOrNull(answerIdx)?.takeIf { it.id == answerId }?.text.orEmpty().takeUnless { it == "正在思考…" }.orEmpty()
                val msg = err.message ?: "请求失败，请检查模型配置与网络"
                if (answerIdx < turns.size && turns[answerIdx].id == answerId) {
                    turns[answerIdx] = turns[answerIdx].copy(
                        text = if (partial.isNotEmpty()) "$partial\n\n（已中断：$msg）" else "调用失败：$msg",
                    )
                }
                playReactionOnce("chat_err_ai:$answerId", KxmCatReaction.FAILURE_DROOP, 700L)
            }
            streamingJob = null
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding(),
    ) {
        val petWidthPx = with(density) { 68.dp.toPx() }
        val petHeightPx = with(density) { 78.dp.toPx() }
        val edgeMarginPx = with(density) { 10.dp.toPx() }
        val bottomGuardPx = with(density) { (bottomPadding + 14.dp + extraBottomClearance).toPx() }
        val maxX = (constraints.maxWidth - petWidthPx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
        val minY = edgeMarginPx
        val maxY = (constraints.maxHeight - petHeightPx - bottomGuardPx).coerceAtLeast(minY)

        var placed by rememberSaveable { mutableStateOf(false) }
        var offsetX by rememberSaveable { mutableFloatStateOf(0f) }
        var offsetY by rememberSaveable { mutableFloatStateOf(0f) }

        val currentX = (if (placed) offsetX else maxX).coerceIn(edgeMarginPx, maxX)
        val currentY = (if (placed) offsetY else maxY).coerceIn(minY, maxY)
        val petInUpperHalf = currentY < constraints.maxHeight * 0.42f

        // Outside tap scrim only while chat bubble is open
        if (opened) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onOpenedChange(false) },
                    ),
            )
        }

        // Frosted floating chat card
        AnimatedVisibility(
            visible = opened,
            enter = fadeIn(tween(150)) + scaleIn(tween(180), initialScale = 0.94f, transformOrigin = TransformOrigin(0.85f, 0.9f)),
            exit = fadeOut(tween(120)) + scaleOut(tween(140), targetScale = 0.94f, transformOrigin = TransformOrigin(0.85f, 0.9f)),
            modifier = Modifier
                .align(if (petInUpperHalf) Alignment.BottomCenter else Alignment.BottomCenter)
                .padding(horizontal = 14.dp)
                .padding(bottom = bottomPadding + 92.dp)
                .widthIn(max = 380.dp)
                .fillMaxWidth()
                .graphicsLayer {
                    val p = bubbleBackProgress.value.coerceIn(0f, 1f)
                    if (p > 0.001f) {
                        val s = 1f - p * 0.12f
                        scaleX = s
                        scaleY = s
                        translationY = p * 24.dp.toPx()
                        alpha = 1f - p * 0.35f
                        transformOrigin = TransformOrigin(0.85f, 0.9f)
                    }
                },
        ) {
            val bubbleBg = if (dark) Color(0xF0171D30) else Color(0xF5F8F8FF)
            val bubbleBorder = if (dark) Color(0x38B9D3FF) else Color(0x246748BA)
            val lilacAccent = if (dark) Color(0xFFC4B5FF) else Color(0xFF6748BA)
            val quickPrompts = remember(selectedCampus) {
                listOf(
                    "今天还有什么课",
                    "${selectedCampus.shortLabel}食堂吃什么",
                    "${selectedCampus.shortLabel}快递驿站在哪",
                    "还有哪些未交作业",
                    "下次考试是什么时候",
                    "${selectedCampus.shortLabel}澡堂和电费",
                    "我的平均绩点",
                )
            }

            Surface(
                shape = CouiShape(22.dp, 2.5f),
                color = bubbleBg,
                border = BorderStroke(0.9.dp, bubbleBorder),
                shadowElevation = 14.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "科小喵 · ${selectedCampus.shortLabel}校区",
                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                                fontWeight = FontWeight.Bold,
                                color = iris.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (useRemoteAi) {
                                    if (byokConfig.hasApiKey) "AI 模型 · ${byokConfig.model}" else "AI 模型 · 待配置密钥"
                                } else "本机离线快答 · 课表/作业/校区服务",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                color = iris.grey,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        // Mode toggle chip: 本机 / AI
                        Surface(
                            shape = CircleShape,
                            color = lilacAccent.copy(alpha = if (dark) 0.18f else 0.12f),
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(role = Role.Button) {
                                    useRemoteAi = !useRemoteAi
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AutoAwesome,
                                    contentDescription = null,
                                    tint = lilacAccent,
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = if (useRemoteAi) "AI 模式" else "本机问答",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = lilacAccent,
                                )
                            }
                        }

                        if (turns.isNotEmpty() && streamingJob == null) {
                            BubbleActionIcon(
                                icon = Icons.Outlined.DeleteOutline,
                                contentDescription = "清空气泡对话",
                                tint = iris.grey,
                                onClick = { turns.clear() },
                            )
                        }
                        BubbleActionIcon(
                            icon = Icons.Outlined.OpenInFull,
                            contentDescription = "打开完整 AI 对话页",
                            tint = iris.grey,
                            onClick = {
                                onOpenedChange(false)
                                onOpenFullAssistant()
                            },
                        )
                        BubbleActionIcon(
                            icon = Icons.Outlined.VisibilityOff,
                            contentDescription = "隐藏悬浮科小喵",
                            tint = iris.grey,
                            onClick = {
                                onOpenedChange(false)
                                onHidePet()
                                Toast.makeText(context, "已隐藏悬浮科小喵，可在「AI 对话」或「我的」随时找回", Toast.LENGTH_SHORT).show()
                            },
                        )
                        BubbleActionIcon(
                            icon = Icons.Outlined.Close,
                            contentDescription = "收起科小喵气泡",
                            tint = iris.grey,
                            onClick = { onOpenedChange(false) },
                        )
                    }

                    // Conversation history
                    if (turns.isNotEmpty()) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 64.dp, max = 230.dp)
                                .imeNestedScroll(),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            contentPadding = PaddingValues(vertical = 2.dp),
                        ) {
                            items(turns, key = { it.id }) { turn ->
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalAlignment = if (turn.fromUser) Alignment.End else Alignment.Start,
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(
                                            topStart = 14.dp,
                                            topEnd = 14.dp,
                                            bottomStart = if (turn.fromUser) 14.dp else 4.dp,
                                            bottomEnd = if (turn.fromUser) 4.dp else 14.dp,
                                        ),
                                        color = if (turn.fromUser) {
                                            lilacAccent.copy(alpha = if (dark) 0.28f else 0.16f)
                                        } else {
                                            if (dark) Color(0xFF212A42) else Color.White
                                        },
                                        border = BorderStroke(
                                            0.5.dp,
                                            if (turn.fromUser) lilacAccent.copy(alpha = 0.25f) else iris.hairline,
                                        ),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            Text(
                                                text = turn.text,
                                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.8.sp, lineHeight = 18.sp),
                                                color = iris.ink,
                                            )
                                            if (turn.tag.isNotBlank()) {
                                                Text(
                                                    text = turn.tag,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                                    color = iris.grey,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Campus-aware quick question chips
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        quickPrompts.forEach { q ->
                            Surface(
                                shape = CircleShape,
                                color = if (dark) Color(0xFF222B42) else Color.White,
                                border = BorderStroke(0.6.dp, iris.hairline),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable(enabled = streamingJob == null, role = Role.Button) {
                                        sendQuestion(q, forceLocal = !useRemoteAi)
                                    },
                            ) {
                                Text(
                                    text = q,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                    color = iris.ink,
                                    maxLines = 1,
                                )
                            }
                        }
                    }

                    // Composer row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (dark) Color(0xFF1E263B) else Color.White)
                            .padding(start = 11.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it.take(1200) },
                            modifier = Modifier.weight(1f),
                            textStyle = MaterialTheme.typography.bodySmall.copy(
                                fontSize = 13.5.sp,
                                color = iris.ink,
                            ),
                            singleLine = true,
                            cursorBrush = SolidColor(lilacAccent),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { sendQuestion(draft) }),
                            decorationBox = { inner ->
                                Box {
                                    if (draft.isEmpty()) {
                                        Text(
                                            text = if (useRemoteAi) "问 AI 科小喵…" else "问科小喵（课表、作业、${selectedCampus.shortLabel}生活）…",
                                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                            color = iris.grey,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    inner()
                                }
                            },
                        )

                        if (streamingJob != null) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(iris.hueRose.copy(alpha = 0.18f))
                                    .clickable(role = Role.Button) {
                                        streamingJob?.cancel()
                                        streamingJob = null
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Stop, "停止生成", tint = iris.hueRose, modifier = Modifier.size(16.dp))
                            }
                        } else {
                            val canSend = draft.isNotBlank()
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (canSend) Brush.linearGradient(listOf(Color(0xFF8666E0), Color(0xFF5B4BC4)))
                                        else Brush.linearGradient(listOf(iris.chip, iris.chip)),
                                    )
                                    .clickable(enabled = canSend, role = Role.Button) { sendQuestion(draft) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ArrowUpward,
                                    contentDescription = "发送给科小喵",
                                    tint = if (canSend) Color.White else iris.grey,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Draggable Floating Cat Pet Launcher
        val displayedReaction = if (isDragging || phase == KxmPetPhase.THINKING || phase == KxmPetPhase.TALKING || opened) {
            KxmCatReaction.NONE
        } else {
            activeReaction
        }
        KxmPetLauncher(
            phase = phase,
            reaction = displayedReaction,
            reactionNonce = reactionNonce,
            isDragging = isDragging,
            opened = opened,
            dark = dark,
            modifier = Modifier
                .offset { IntOffset(currentX.roundToInt(), currentY.roundToInt()) }
                .pointerInput(maxX, minY, maxY) {
                    detectDragGestures(
                        onDragStart = {
                            isDragging = true
                            cancelReaction()
                            if (!placed) {
                                offsetX = currentX
                                offsetY = currentY
                                placed = true
                            }
                        },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            offsetX = (offsetX + dragAmount.x).coerceIn(edgeMarginPx, maxX)
                            offsetY = (offsetY + dragAmount.y).coerceIn(minY, maxY)
                        },
                    )
                },
            onClick = {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onOpenedChange(!opened)
            },
        )
    }
}

@Composable
private fun KxmPetLauncher(
    phase: KxmPetPhase,
    reaction: KxmCatReaction = KxmCatReaction.NONE,
    reactionNonce: Int = 0,
    isDragging: Boolean = false,
    opened: Boolean,
    dark: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    // Natural blink & talk frame cycling
    var blinkOn by remember { mutableStateOf(false) }
    var talkToggle by remember { mutableStateOf(false) }
    val reactionAnim = remember { Animatable(0f) }

    LaunchedEffect(reaction, reactionNonce) {
        if (reaction == KxmCatReaction.NONE) {
            reactionAnim.snapTo(0f)
            return@LaunchedEffect
        }
        val scale = coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
        if (scale <= 0f) {
            reactionAnim.snapTo(1f)
            return@LaunchedEffect
        }
        reactionAnim.snapTo(0f)
        val duration = when (reaction) {
            KxmCatReaction.SUCCESS_NOD -> 620
            KxmCatReaction.FAILURE_DROOP -> 680
            KxmCatReaction.REST_CLASSES_DONE -> 760
            KxmCatReaction.HAPPY_TODOS_DONE -> 720
            KxmCatReaction.NONE -> 0
        }
        reactionAnim.animateTo(1f, tween(durationMillis = duration))
    }

    LaunchedEffect(phase, reaction) {
        if (phase == KxmPetPhase.IDLE && reaction == KxmCatReaction.NONE) {
            while (true) {
                delay(3_900L)
                blinkOn = true
                delay(180L)
                blinkOn = false
                delay(240L)
                blinkOn = true
                delay(160L)
                blinkOn = false
            }
        } else {
            blinkOn = false
        }
    }

    LaunchedEffect(phase) {
        if (phase == KxmPetPhase.TALKING) {
            while (true) {
                talkToggle = !talkToggle
                delay(280L)
            }
        } else {
            talkToggle = false
        }
    }

    val activeFrame = when {
        reaction == KxmCatReaction.REST_CLASSES_DONE -> KxmPetFrame.BLINK
        reaction == KxmCatReaction.FAILURE_DROOP -> KxmPetFrame.BLINK
        reaction == KxmCatReaction.HAPPY_TODOS_DONE -> KxmPetFrame.TALKING
        phase == KxmPetPhase.IDLE -> if (blinkOn) KxmPetFrame.BLINK else KxmPetFrame.IDLE
        phase == KxmPetPhase.THINKING -> KxmPetFrame.THINKING
        phase == KxmPetPhase.TALKING -> if (talkToggle) KxmPetFrame.TALKING else KxmPetFrame.IDLE
        else -> KxmPetFrame.IDLE
    }
    val spriteBitmap = rememberKxmPetBitmap(activeFrame)

    val lowPower = LocalVisualEffectMode.current == VisualEffectMode.LOW_POWER
    val bobDp: Float
    val tiltDeg: Float
    if (isDragging || (lowPower && phase == KxmPetPhase.IDLE && reaction == KxmCatReaction.NONE)) {
        bobDp = 0f
        tiltDeg = 0f
    } else {
        val infinite = rememberInfiniteTransition(label = "kxmPetMotion")
        val animatedBob by infinite.animateFloat(
            initialValue = 0f,
            targetValue = when (phase) {
                KxmPetPhase.THINKING -> -3f
                KxmPetPhase.TALKING -> -4.5f
                KxmPetPhase.IDLE -> -3.2f
            },
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = when (phase) {
                        KxmPetPhase.TALKING -> 340
                        KxmPetPhase.THINKING -> 950
                        KxmPetPhase.IDLE -> 1800
                    },
                    easing = EaseInOutSine,
                ),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "kxmPetBob",
        )
        val animatedTilt by infinite.animateFloat(
            initialValue = if (phase == KxmPetPhase.THINKING) -2f else -1f,
            targetValue = if (phase == KxmPetPhase.THINKING) -8f else 2f,
            animationSpec = infiniteRepeatable(
                animation = tween(if (phase == KxmPetPhase.THINKING) 1100 else 2200, easing = EaseInOutSine),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "kxmPetTilt",
        )
        bobDp = animatedBob
        tiltDeg = animatedTilt
    }

    val badgeText = when (reaction) {
        KxmCatReaction.SUCCESS_NOD -> "✓"
        KxmCatReaction.FAILURE_DROOP -> "…"
        KxmCatReaction.REST_CLASSES_DONE -> "Zzz"
        KxmCatReaction.HAPPY_TODOS_DONE -> "★"
        KxmCatReaction.NONE -> null
    }
    val reactionSemantic = when (reaction) {
        KxmCatReaction.SUCCESS_NOD -> "，科小喵开心点头"
        KxmCatReaction.FAILURE_DROOP -> "，科小喵有点遗憾垂耳"
        KxmCatReaction.REST_CLASSES_DONE -> "，今日课程已结束休息中"
        KxmCatReaction.HAPPY_TODOS_DONE -> "，待办全部完成庆祝中"
        KxmCatReaction.NONE -> ""
    }

    Column(
        modifier = modifier
            .width(68.dp)
            .semantics {
                contentDescription = (if (opened) "收起悬浮科小喵" else "与悬浮科小喵对话") + reactionSemantic
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(modifier = Modifier.size(66.dp), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val r = reactionAnim.value
                        val env = sin(r * PI).toFloat()
                        var txY = bobDp.dp.toPx()
                        var rot = tiltDeg
                        var sx = 1f
                        var sy = 1f
                        when (reaction) {
                            KxmCatReaction.SUCCESS_NOD -> {
                                val nod = sin(r * PI * 4.0).toFloat() * (1f - r * 0.35f)
                                txY += nod * 4.dp.toPx()
                                rot += nod * 10f
                            }
                            KxmCatReaction.FAILURE_DROOP -> {
                                txY += 5.dp.toPx() * env
                                rot += -9f * env
                                sy = 1f - 0.06f * env
                                sx = 1f + 0.04f * env
                            }
                            KxmCatReaction.REST_CLASSES_DONE -> {
                                txY += 2.dp.toPx() * env
                                rot += 7f * sin(r * PI * 2.0).toFloat() * (1f - r * 0.2f)
                            }
                            KxmCatReaction.HAPPY_TODOS_DONE -> {
                                val hop = kotlin.math.abs(sin(r * PI * 2.0)).toFloat()
                                txY -= hop * 12.dp.toPx()
                                sy = 1f + (hop - 0.45f) * 0.14f
                                sx = 1f - (hop - 0.45f) * 0.10f
                                rot += sin(r * PI * 4.0).toFloat() * 6f
                            }
                            KxmCatReaction.NONE -> Unit
                        }
                        if (isDragging) {
                            sx = 1.06f
                            sy = 1.06f
                        }
                        transformOrigin = TransformOrigin(0.5f, 0.85f)
                        translationY = txY
                        rotationZ = rot
                        scaleX = sx
                        scaleY = sy
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (spriteBitmap != null) {
                    Image(
                        bitmap = spriteBitmap,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Surface(
                        shape = CircleShape,
                        color = if (dark) Color(0xFF28314B) else Color(0xFFECE6FF),
                        modifier = Modifier.size(54.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("🐱", fontSize = 26.sp)
                        }
                    }
                }
            }
            if (badgeText != null) {
                val badgeBg = when (reaction) {
                    KxmCatReaction.SUCCESS_NOD -> Color(0xFF1F9A80)
                    KxmCatReaction.FAILURE_DROOP -> Color(0xFFD65A6D)
                    KxmCatReaction.REST_CLASSES_DONE -> Color(0xFF5B6B9B)
                    KxmCatReaction.HAPPY_TODOS_DONE -> Color(0xFFE6A23C)
                    KxmCatReaction.NONE -> Color.Transparent
                }
                Surface(
                    shape = CircleShape,
                    color = badgeBg,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .graphicsLayer {
                            val r = reactionAnim.value
                            val env = sin(r * PI).toFloat()
                            translationY = -8.dp.toPx() * r
                            alpha = env.coerceIn(0f, 1f)
                            scaleX = 0.72f + 0.34f * env
                            scaleY = scaleX
                        },
                ) {
                    Text(
                        text = badgeText,
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
        }
        Surface(
            modifier = Modifier
                .offset(y = (-9).dp)
                .shadow(4.dp, CircleShape, ambientColor = Color(0x4449356B), spotColor = Color(0x4449356B)),
            shape = CircleShape,
            color = if (dark) Color(0xF0202234) else Color(0xF5FAF8FF),
            border = BorderStroke(0.7.dp, if (dark) Color(0x28FFFFFF) else Color(0x246748BA)),
        ) {
            Text(
                text = "科小喵",
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 1.5.dp),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                ),
                color = if (dark) Color(0xFFE4DBFF) else Color(0xFF56407A),
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun BubbleActionIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(16.dp),
        )
    }
}
