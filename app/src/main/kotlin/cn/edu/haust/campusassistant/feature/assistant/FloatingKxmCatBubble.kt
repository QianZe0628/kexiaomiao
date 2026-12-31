package cn.edu.haust.campusassistant.feature.assistant

import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.EaseInOutSine
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import cn.edu.haust.campusassistant.feature.chaoxing.ChaoxingUiState
import cn.edu.haust.scraper.campusmap.MapCampusId
import com.itos.coui.shape.CouiShape
import java.time.LocalDate
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
    var nextId by remember { mutableStateOf(1L) }
    val turns = remember(data.username, selectedCampus) { mutableStateListOf<FloatingChatTurn>() }
    val listState = rememberLazyListState()

    LaunchedEffect(opened) {
        if (opened) {
            byokConfig = ByokAiStore.readConfig(context)
        }
    }
    LaunchedEffect(turns.size, opened) {
        if (opened && turns.isNotEmpty()) {
            listState.scrollToItem(turns.lastIndex)
        }
    }

    BackHandler(enabled = opened) {
        onOpenedChange(false)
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
            }.onFailure { err ->
                val partial = turns.getOrNull(answerIdx)?.takeIf { it.id == answerId }?.text.orEmpty().takeUnless { it == "正在思考…" }.orEmpty()
                val msg = err.message ?: "请求失败，请检查模型配置与网络"
                if (answerIdx < turns.size && turns[answerIdx].id == answerId) {
                    turns[answerIdx] = turns[answerIdx].copy(
                        text = if (partial.isNotEmpty()) "$partial\n\n（已中断：$msg）" else "调用失败：$msg",
                    )
                }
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
                .fillMaxWidth(),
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
                                .heightIn(min = 64.dp, max = 230.dp),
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
        KxmPetLauncher(
            phase = phase,
            opened = opened,
            dark = dark,
            modifier = Modifier
                .offset { IntOffset(currentX.roundToInt(), currentY.roundToInt()) }
                .pointerInput(maxX, minY, maxY) {
                    detectDragGestures(
                        onDragStart = {
                            if (!placed) {
                                offsetX = currentX
                                offsetY = currentY
                                placed = true
                            }
                        },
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
    opened: Boolean,
    dark: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    // Natural blink & talk frame cycling
    var blinkOn by remember { mutableStateOf(false) }
    var talkToggle by remember { mutableStateOf(false) }

    LaunchedEffect(phase) {
        if (phase == KxmPetPhase.IDLE) {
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

    val activeFrame = when (phase) {
        KxmPetPhase.IDLE -> if (blinkOn) KxmPetFrame.BLINK else KxmPetFrame.IDLE
        KxmPetPhase.THINKING -> KxmPetFrame.THINKING
        KxmPetPhase.TALKING -> if (talkToggle) KxmPetFrame.TALKING else KxmPetFrame.IDLE
    }
    val spriteBitmap = rememberKxmPetBitmap(activeFrame)

    val lowPower = LocalVisualEffectMode.current == VisualEffectMode.LOW_POWER
    val bobDp: Float
    val tiltDeg: Float
    if (lowPower && phase == KxmPetPhase.IDLE) {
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

    Column(
        modifier = modifier
            .width(68.dp)
            .semantics {
                contentDescription = if (opened) "收起悬浮科小喵" else "与悬浮科小喵对话"
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(66.dp)
                .graphicsLayer {
                    translationY = bobDp.dp.toPx()
                    rotationZ = tiltDeg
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
