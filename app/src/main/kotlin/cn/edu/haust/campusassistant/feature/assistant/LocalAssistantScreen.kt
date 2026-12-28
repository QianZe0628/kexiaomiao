package cn.edu.haust.campusassistant.feature.assistant

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidGlassCard
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.core.designsystem.LocalIsDarkTheme
import cn.edu.haust.campusassistant.core.designsystem.hapticOverscroll
import cn.edu.haust.campusassistant.data.CampusData
import cn.edu.haust.campusassistant.data.CampusSnapshot
import cn.edu.haust.campusassistant.data.CampusZone
import cn.edu.haust.campusassistant.feature.academics.ExamOccurrence
import cn.edu.haust.campusassistant.feature.academics.examOccurrences
import cn.edu.haust.campusassistant.feature.academics.historicalGpa
import cn.edu.haust.campusassistant.feature.chaoxing.ChaoxingUiState
import cn.edu.haust.campusassistant.feature.chaoxing.ChaoxingViewModel
import cn.edu.haust.scraper.chaoxing.ChaoxingParser
import cn.edu.haust.scraper.chaoxing.ChaoxingTodo
import cn.edu.haust.scraper.chaoxing.ChaoxingTodoKind
import cn.edu.haust.scraper.chaoxing.ChaoxingWork
import cn.edu.haust.scraper.eams.CourseItem
import cn.edu.haust.scraper.eams.GradeItem
import cn.edu.haust.scraper.eams.PeriodSchedule
import cn.edu.haust.scraper.model.DataTrustLevel
import com.itos.coui.shape.CouiShape
import java.text.Normalizer
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.absoluteValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val quickQuestions = listOf(
    "今天还有什么课",
    "这周哪天最忙",
    "下次考试是什么时候",
    "我的平均绩点",
    "还有哪些未交作业",
)
private val assistantTabs = listOf("离线问答", "AI 对话", "学期回顾")
private val weekdays = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
private val reportShape = CouiShape(24.dp, 2.5f)
private val clockFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

@Composable
fun LocalAssistantScreen(
    data: CampusSnapshot,
    today: LocalDate,
    week: Int?,
    bottomPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val studyViewModel: ChaoxingViewModel = hiltViewModel()
    val study by studyViewModel.uiState.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var draft by remember(data.username) { mutableStateOf("") }
    val messages = remember(data.username, study.authExpired, study.loggingOut) {
        mutableStateListOf<AssistantMessage>()
    }
    var byokConfig by remember { mutableStateOf(ByokAiStore.readConfig(context)) }
    var byokDraft by remember { mutableStateOf("") }
    var byokAttachContext by rememberSaveable { mutableStateOf(false) }
    var byokConfigOpen by rememberSaveable { mutableStateOf(false) }
    var byokStreamingJob by remember { mutableStateOf<Job?>(null) }
    val byokMessages = remember(data.username) { mutableStateListOf<AssistantMessage>() }
    val chatState = rememberLazyListState()
    val byokListState = rememberLazyListState()
    var now by remember(today) { mutableLongStateOf(assistantTime(today)) }
    LaunchedEffect(today) {
        while (true) {
            delay(30_000L)
            now = assistantTime(today)
        }
    }
    val term = remember(data.account, data.courses, data.grades) { termAcademics(data) }
    val exams = remember(data.exams, now) { examOccurrences(data.exams.items).filter { it.isUpcoming(now) } }
    val studyTasks = remember(study.dashboard, study.settings.ignoredCourses, study.manualDone, now) {
        localStudyTasks(study, now)
    }
    val pages = remember(data, term, exams, study, studyTasks, week) {
        reportPages(data, term, exams, study, studyTasks, week)
    }
    val pagerState = rememberPagerState { pages.size }

    fun submit(question: String) {
        val text = question.trim()
        if (text.isEmpty()) return
        messages.add(AssistantMessage(true, text))
        messages.add(AssistantMessage(false, answerLocally(text, data, term, exams, study, studyTasks, today, week, now)))
    }

    fun submitByok(prompt: String) {
        val text = prompt.trim()
        if (text.isEmpty() || byokStreamingJob != null) return
        val cfg = ByokAiStore.readConfig(context)
        byokConfig = cfg
        if (!cfg.hasApiKey && !cfg.baseUrl.startsWith("http://")) {
            byokConfigOpen = true
            return
        }
        byokMessages.add(AssistantMessage(true, text))
        val answerIndex = byokMessages.size
        byokMessages.add(AssistantMessage(false, "思考中…"))
        val redactedCtx = if (byokAttachContext) {
            val rawCtx = buildString {
                appendLine("今日课表摘要：${answerLocally("今天还有什么课", data, term, exams, study, studyTasks, today, week, now)}")
                appendLine("近期考试摘要：${answerLocally("下次考试是什么时候", data, term, exams, study, studyTasks, today, week, now)}")
                appendLine("作业摘要：${answerLocally("还有哪些未交作业", data, term, exams, study, studyTasks, today, week, now)}")
            }
            ByokAiStore.redactForAi(rawCtx, data.account?.studentName.orEmpty())
        } else null
        byokStreamingJob = scope.launch {
            val buf = StringBuilder()
            val result = ByokAiStore.streamChat(
                context = context,
                userPrompt = text,
                redactedCampusContext = redactedCtx,
            ) { delta ->
                buf.append(delta)
                val snapshot = buf.toString()
                scope.launch(Dispatchers.Main.immediate) {
                    if (answerIndex < byokMessages.size) {
                        byokMessages[answerIndex] = AssistantMessage(false, snapshot)
                    }
                }
            }
            result.onSuccess { full ->
                if (answerIndex < byokMessages.size) {
                    byokMessages[answerIndex] = AssistantMessage(false, full)
                }
            }.onFailure { err ->
                if (answerIndex < byokMessages.size) {
                    val partial = buf.toString().trim()
                    val msg = err.message ?: "请求失败，请检查接口地址与 API Key"
                    byokMessages[answerIndex] = AssistantMessage(
                        false,
                        if (partial.isNotEmpty()) "$partial\n\n（已中断：$msg）" else "调用失败：$msg",
                    )
                }
            }
            byokStreamingJob = null
        }
    }

    LaunchedEffect(tab, messages.size) {
        if (tab == 0 && messages.isNotEmpty()) chatState.animateScrollToItem(messages.size)
    }
    LaunchedEffect(tab, byokMessages.size) {
        if (tab == 1 && byokMessages.isNotEmpty()) byokListState.animateScrollToItem(byokMessages.size)
    }

    Column(modifier.fillMaxSize().imePadding().padding(top = 10.dp)) {
        LiquidSegmentedControl(
            items = assistantTabs,
            selectedIndex = tab,
            onSelect = { tab = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = IrisDimens.SidePadding),
        )
        when (tab) {
            0 -> {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth().hapticOverscroll(),
                    state = chatState,
                    contentPadding = PaddingValues(horizontal = IrisDimens.SidePadding, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item { QuickQuestions(onQuestion = ::submit) }
                    items(messages) { message -> ChatBubble(message) }
                }
                AssistantInput(
                    draft = draft,
                    onDraftChange = { draft = it },
                    onSend = {
                        submit(draft)
                        draft = ""
                    },
                    modifier = Modifier.fillMaxWidth().padding(
                        start = IrisDimens.SidePadding,
                        end = IrisDimens.SidePadding,
                        bottom = bottomPadding,
                    ),
                )
            }
            1 -> {
                ByokAiChatPane(
                    config = byokConfig,
                    messages = byokMessages,
                    listState = byokListState,
                    attachContext = byokAttachContext,
                    streaming = byokStreamingJob != null,
                    draft = byokDraft,
                    bottomPadding = bottomPadding,
                    onDraftChange = { byokDraft = it },
                    onToggleContext = { byokAttachContext = !byokAttachContext },
                    onOpenConfig = { byokConfigOpen = true },
                    onClearChat = {
                        byokStreamingJob?.cancel()
                        byokStreamingJob = null
                        byokMessages.clear()
                    },
                    onStop = {
                        byokStreamingJob?.cancel()
                        byokStreamingJob = null
                    },
                    onSend = {
                        val q = byokDraft
                        byokDraft = ""
                        submitByok(q)
                    },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
            else -> {
                TermReportDeck(
                    pages = pages,
                    pagerState = pagerState,
                    bottomPadding = bottomPadding,
                )
            }
        }
    }

    if (byokConfigOpen) {
        ByokConfigSheet(
            current = byokConfig,
            onDismiss = { byokConfigOpen = false },
            onSave = { presetId, name, url, model, apiKey ->
                ByokAiStore.saveConfig(context, presetId, name, url, model, apiKey).onSuccess { saved ->
                    byokConfig = saved
                    byokConfigOpen = false
                }
            },
            onClearKey = {
                ByokAiStore.clearApiKey(context)
                byokConfig = ByokAiStore.readConfig(context)
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickQuestions(onQuestion: (String) -> Unit) {
    val iris = IrisKeepsake.palette
    LiquidGlassCard(Modifier.fillMaxWidth(), shape = reportShape) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.size(38.dp).background(iris.irisTint, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(19.dp), tint = iris.iris)
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("想查点什么？", style = MaterialTheme.typography.titleMedium, color = iris.ink)
                    Text("使用本机已同步的数据", style = MaterialTheme.typography.bodySmall, color = iris.slate)
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                quickQuestions.forEach { question ->
                    LiquidChip(text = question, selected = false, onClick = { onQuestion(question) })
                }
            }
        }
    }
}

private data class AssistantMessage(val isUser: Boolean, val text: String)

@Composable
private fun ChatBubble(message: AssistantMessage) {
    val iris = IrisKeepsake.palette
    val shape = CouiShape(19.dp, 2.5f)
    val surface = if (message.isUser) lerp(iris.card, iris.iris, 0.13f) else iris.card
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.isUser) Alignment.End else Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = if (message.isUser) "你" else "科小喵",
            modifier = Modifier.padding(horizontal = 8.dp),
            style = MaterialTheme.typography.labelSmall,
            color = if (message.isUser) iris.iris else iris.slate,
        )
        Box(
            Modifier.fillMaxWidth(0.9f).background(surface, shape)
                .border(Dp.Hairline, if (message.isUser) iris.iris.copy(alpha = 0.26f) else iris.hairline, shape)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Text(text = message.text, style = MaterialTheme.typography.bodyMedium, color = iris.body)
        }
    }
}

@Composable
private fun AssistantInput(draft: String, onDraftChange: (String) -> Unit, onSend: () -> Unit, modifier: Modifier = Modifier) {
    val iris = IrisKeepsake.palette
    val focus = remember { FocusRequester() }
    val canSend = draft.isNotBlank()
    LiquidGlassCard(modifier, shape = reportShape) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 15.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicTextField(
                value = draft,
                onValueChange = onDraftChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = iris.ink),
                cursorBrush = SolidColor(iris.iris),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
                modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "输入问题" },
                decorationBox = { field ->
                    Box(Modifier.heightIn(min = 38.dp), contentAlignment = Alignment.CenterStart) {
                        if (draft.isEmpty()) {
                            Text("问课表、考试、绩点或作业", style = MaterialTheme.typography.bodyMedium, color = iris.slate)
                        }
                        field()
                    }
                },
            )
            LiquidCircleButton(
                onClick = { if (canSend) onSend() else focus.requestFocus() },
                size = 42.dp,
                contentDescription = if (canSend) "发送问题" else "开始输入",
            ) {
                Icon(
                    Icons.Rounded.ArrowUpward,
                    null,
                    Modifier.align(Alignment.Center).size(22.dp),
                    tint = if (canSend) iris.iris else iris.grey,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ByokAiChatPane(
    config: ByokConfig,
    messages: List<AssistantMessage>,
    listState: androidx.compose.foundation.lazy.LazyListState,
    attachContext: Boolean,
    streaming: Boolean,
    draft: String,
    bottomPadding: Dp,
    onDraftChange: (String) -> Unit,
    onToggleContext: () -> Unit,
    onOpenConfig: () -> Unit,
    onClearChat: () -> Unit,
    onStop: () -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val iris = IrisKeepsake.palette
    Column(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = IrisDimens.SidePadding, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LiquidChip(
                text = if (config.hasApiKey) "${config.name} · ${config.model}" else "配置模型 Key",
                selected = config.hasApiKey,
                onClick = onOpenConfig,
            )
            LiquidChip(
                text = if (attachContext) "已附带脱敏上下文" else "仅发本次输入",
                selected = attachContext,
                onClick = onToggleContext,
            )
            if (messages.isNotEmpty()) {
                LiquidCircleButton(onClick = onClearChat, size = 34.dp, contentDescription = "清空对话") {
                    Icon(Icons.Rounded.DeleteOutline, null, Modifier.align(Alignment.Center).size(17.dp), tint = iris.grey)
                }
            }
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().hapticOverscroll(),
            state = listState,
            contentPadding = PaddingValues(horizontal = IrisDimens.SidePadding, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                LiquidGlassCard(Modifier.fillMaxWidth(), shape = reportShape) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(36.dp).background(iris.irisTint, CircleShape), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Key, null, Modifier.size(18.dp), tint = iris.iris)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("自配 AI 模型（BYOK）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = iris.ink)
                                Text(
                                    "Key 使用 AndroidKeyStore 本机加密直连，默认仅发送本次输入，不经过任何中转服务器。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = iris.slate,
                                )
                            }
                        }
                        if (!config.hasApiKey) {
                            LiquidButton(
                                text = "立即配置 API Key（支持 DeepSeek / 硅基流动 / 通义等）",
                                onClick = onOpenConfig,
                                modifier = Modifier.fillMaxWidth(),
                                height = 40.dp,
                                leadingIcon = Icons.Rounded.Settings,
                            )
                        }
                    }
                }
            }
            items(messages) { message -> ChatBubble(message) }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = IrisDimens.SidePadding, end = IrisDimens.SidePadding, bottom = bottomPadding),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AssistantInput(
                draft = draft,
                onDraftChange = onDraftChange,
                onSend = { if (!streaming) onSend() },
                modifier = Modifier.weight(1f),
            )
            if (streaming) {
                LiquidCircleButton(onClick = onStop, size = 46.dp, contentDescription = "停止生成") {
                    Icon(Icons.Rounded.Stop, null, Modifier.align(Alignment.Center).size(20.dp), tint = iris.hueRose)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ByokConfigSheet(
    current: ByokConfig,
    onDismiss: () -> Unit,
    onSave: (presetId: String, name: String, url: String, model: String, apiKey: String?) -> Result<ByokConfig>,
    onClearKey: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    var presetId by remember { mutableStateOf(current.presetId) }
    var name by remember { mutableStateOf(current.name) }
    var baseUrl by remember { mutableStateOf(current.baseUrl) }
    var model by remember { mutableStateOf(current.model) }
    var apiKey by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        shape = CouiShape(30.dp, 2.5f),
        containerColor = iris.card,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("配置自配 AI 模型", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = iris.ink)
            Text(
                "支持任意 OpenAI 兼容接口。API Key 仅以 AndroidKeyStore AES-GCM 加密保存在本机。",
                style = MaterialTheme.typography.bodySmall,
                color = iris.slate,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                byokPresets.forEach { preset ->
                    LiquidChip(
                        text = preset.name,
                        selected = presetId == preset.id,
                        onClick = {
                            presetId = preset.id
                            name = preset.name
                            if (preset.baseUrl.isNotEmpty()) baseUrl = preset.baseUrl
                            if (preset.defaultModel.isNotEmpty()) model = preset.defaultModel
                            error = null
                        },
                    )
                }
            }
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it; error = null },
                label = { Text("接口 Base URL（HTTPS）") },
                placeholder = { Text("https://api.deepseek.com/v1") },
                singleLine = true,
                shape = CouiShape(14.dp, 2.5f),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = model,
                onValueChange = { model = it; error = null },
                label = { Text("模型名称") },
                placeholder = { Text("deepseek-chat / qwen-plus / gpt-4.1-mini") },
                singleLine = true,
                shape = CouiShape(14.dp, 2.5f),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = apiKey,
                onValueChange = { apiKey = it; error = null },
                label = { Text(if (current.hasApiKey) "API Key（已加密保存，留空保持不变）" else "API Key") },
                placeholder = { Text("sk-...") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                shape = CouiShape(14.dp, 2.5f),
                modifier = Modifier.fillMaxWidth(),
            )
            error?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiquidButton(
                    text = "保存配置",
                    onClick = {
                        onSave(presetId, name, baseUrl, model, apiKey.takeIf { it.isNotBlank() }).onFailure {
                            error = it.message ?: "保存失败"
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                if (current.hasApiKey) {
                    LiquidButton(
                        text = "清除 Key",
                        onClick = onClearKey,
                        primary = false,
                        accentColor = MaterialTheme.colorScheme.error,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

private data class TermAcademics(
    val courses: Int?,
    val credits: Double?,
    val weekdayPeriods: List<Int>,
    val topVenue: String?,
    val grades: GradeMetrics,
    val cumulative: GradeMetrics,
)

private data class GradeMetrics(val gpa: Double?, val average: Double?) {
    val hasMetrics: Boolean get() = gpa != null || average != null
}

private data class StudyTasks(
    val pending: List<ChaoxingTodo>,
    val overdueWorks: List<ChaoxingWork>,
    val submitted: Int,
)

private fun termAcademics(data: CampusSnapshot): TermAcademics {
    val courses = data.courses.items
    val unique = courses.groupBy { it.id.ifBlank { it.name } }
    val knownCredits = unique.values.mapNotNull { slots ->
        slots.mapNotNull(CourseItem::credits).filter { it.isFinite() && it >= 0 }.maxOrNull()
    }
    val venueCounts = courses.mapNotNull { slot ->
        val room = slot.room.trim()
        room.replace(roomNumber, "").trim().ifBlank { room }.takeIf(String::isNotEmpty)
    }.groupBy { it }.mapValues { it.value.size }
    val term = data.account?.semesterName.orEmpty().semesterKey()
    val grades = data.grades.items
    return TermAcademics(
        courses = unique.size.takeIf { data.courses.unavailable("课表") == null },
        credits = when {
            knownCredits.isNotEmpty() -> knownCredits.sum()
            courses.isEmpty() && data.courses.unavailable("课表") == null -> 0.0
            else -> null
        },
        weekdayPeriods = weekdayPeriods(courses),
        topVenue = venueCounts.maxByOrNull { it.value }?.key,
        grades = gradeMetrics(grades.filter { term.isNotEmpty() && it.semester.semesterKey() == term }),
        cumulative = gradeMetrics(grades),
    )
}

private val roomNumber = Regex("""[-－—]\d.*$|\d{3,}$""")
private fun String.semesterKey(): String = Normalizer.normalize(this, Normalizer.Form.NFKC)
    .filterNot(Char::isWhitespace)
    .replace('—', '-').replace('–', '-')
    .replace("第一学期", "1学期").replace("第二学期", "2学期")
    .replace("第1学期", "1学期").replace("第2学期", "2学期")
    .replace("一学期", "1学期").replace("二学期", "2学期")

private fun gradeMetrics(grades: List<GradeItem>): GradeMetrics {
    val scored = grades.filter { it.credits.isFinite() && it.credits > 0 && it.numericScore?.isFinite() == true }
    val credits = scored.sumOf(GradeItem::credits)
    return GradeMetrics(
        gpa = historicalGpa(grades).gpa,
        average = if (credits > 0) scored.sumOf { it.credits * checkNotNull(it.numericScore) } / credits else null,
    )
}

private fun localStudyTasks(study: ChaoxingUiState, now: Long): StudyTasks? {
    val dashboard = study.dashboard ?: return null
    val ignored = study.settings.ignoredCourses
    val works = ChaoxingParser.filterByIgnoredCourses(dashboard.works, ignored) { listOf(it.course) }
    val exams = ChaoxingParser.filterByIgnoredCourses(dashboard.exams, ignored) { listOf(it.course) }
    val done = study.manualDone
    return StudyTasks(
        pending = ChaoxingParser.buildTodos(works, exams, now = now, zone = CampusZone).filter { it.key !in done },
        overdueWorks = works.filter {
            it.uncommitted && ChaoxingParser.isWorkExpired(it) && ChaoxingParser.getWorkKey(it) !in done
        },
        submitted = works.count { !it.uncommitted } + exams.count { it.finished },
    )
}

private fun weekdayPeriods(courses: List<CourseItem>): List<Int> = weekdays.indices.map { index ->
    courses.filter { it.dayOfWeek == index + 1 }.sumOf { (it.endPeriod - it.startPeriod + 1).coerceAtLeast(0) }
}

private fun List<Int>.busiestDay(): Int? = indices.maxByOrNull { this[it] }?.takeIf { this[it] > 0 }

private fun assistantTime(today: LocalDate): Long {
    val now = Instant.now()
    return if (now.atZone(CampusZone).toLocalDate() == today) now.toEpochMilli()
    else today.atStartOfDay(CampusZone).toInstant().toEpochMilli()
}

private fun CampusData<*>.unavailable(label: String): String? = when {
    items.isNotEmpty() || hasSnapshot || trust == DataTrustLevel.TRUSTED_EMPTY || trust == DataTrustLevel.TRUSTED_LIVE -> null
    trust == DataTrustLevel.AUTH_EXPIRED -> "教务登录已过期，暂无法查看$label。"
    trust == DataTrustLevel.NETWORK_OR_PARSE_ERROR -> "${label}读取失败，本机暂无可用记录。"
    trust == DataTrustLevel.NOT_INTEGRATED -> "${label}暂未接入。"
    else -> "${label}尚未同步。"
}

private fun CampusData<*>.snapshotNote(): String? = when (trust) {
    DataTrustLevel.STALE_CACHE, DataTrustLevel.NETWORK_OR_PARSE_ERROR -> "来自上次同步的本机记录"
    DataTrustLevel.AUTH_EXPIRED -> "教务登录已过期 · 显示本机记录"
    else -> null
}

private fun ChaoxingUiState.studyNote(): String? = when {
    authExpired -> if (dashboard == null) "学习通登录已过期" else "学习通登录已过期 · 显示本机记录"
    error != null -> if (dashboard == null) "上次同步失败 · 暂无本机记录" else "来自上次同步的本机记录"
    dashboard == null -> "学习通尚未同步"
    else -> null
}

private fun withSnapshotNote(answer: String, note: String?): String =
    if (note == null) answer else "$answer\n\n$note。"

private fun answerLocally(
    question: String,
    data: CampusSnapshot,
    term: TermAcademics,
    exams: List<ExamOccurrence>,
    study: ChaoxingUiState,
    studyTasks: StudyTasks?,
    today: LocalDate,
    week: Int?,
    now: Long,
): String {
    val query = Normalizer.normalize(question, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
    return when {
        workQuestion.containsMatchIn(query) -> {
            val note = study.studyNote()
            if (studyTasks == null) "${note ?: "学习通尚未同步"}。"
            else {
                val workOnly = "作业" in query || "未交" in query
                val pending = studyTasks.pending.filter { !workOnly || it.kind == ChaoxingTodoKind.WORK }
                val overdue = studyTasks.overdueWorks
                val response = if (pending.isEmpty() && overdue.isEmpty()) {
                    if (workOnly) "已同步的学习通记录里没有未交作业。" else "已同步的学习通记录里没有待办。"
                } else buildString {
                    append(if (workOnly) "待提交作业" else "学习通待办").append(" ${pending.size} 项")
                    if (overdue.isNotEmpty()) append("，另有逾期未交作业 ${overdue.size} 项")
                    val rows = pending.map { listOf(it.title, it.course, it.rawTimeText).filter(String::isNotBlank).joinToString(" · ") } +
                        overdue.map { listOf(it.title, it.course, "已逾期").filter(String::isNotBlank).joinToString(" · ") }
                    rows.take(6).forEach { append("\n• ").append(it) }
                    if (rows.size > 6) append("\n其余 ${rows.size - 6} 项可在学习通页查看。")
                }
                withSnapshotNote(response, note)
            }
        }
        examQuestion.containsMatchIn(query) -> {
            data.exams.unavailable("考表")?.let { return it }
            val next = exams.firstOrNull()
            val answer = when {
                next == null && data.exams.items.isEmpty() -> "已同步的教务考表暂无考试安排。"
                next == null -> "已同步的教务考表暂无可确认时间的待考安排。"
                "下次" in query || "下一" in query || "什么时候" in query ->
                    "下一场是「${next.exam.courseName}」。\n${next.context}"
                else -> "还有 ${exams.size} 场考试：\n" + exams.take(5).joinToString("\n") { "• ${it.exam.courseName} · ${it.context}" }
            }
            withSnapshotNote(answer, data.exams.snapshotNote())
        }
        gradeQuestion.containsMatchIn(query) -> {
            data.grades.unavailable("成绩")?.let { return it }
            val semester = "本学期" in query || "这学期" in query
            val grades = if (semester) term.grades else term.cumulative
            val answer = if (grades.hasMetrics) {
                val scope = if (semester) "本学期" else "累计"
                "$scope GPA ${grades.gpa.number(2)}，加权均分 ${grades.average.number(2)}。"
            } else if (semester) "本学期暂无可用于计算绩点或均分的成绩。"
            else "已同步的成绩中暂无可用于计算绩点或均分的记录。"
            withSnapshotNote(answer, data.grades.snapshotNote())
        }
        courseQuestion.containsMatchIn(query) -> {
            data.courses.unavailable("课表")?.let { return it }
            val courses = data.courses.items
            val currentCourses = courses.filter { week == null || it.weeks.isEmpty() || week in it.weeks }
            val answer = when {
                "今天" in query || "今日" in query || "下节" in query || "下一节" in query ->
                    coursesForToday(currentCourses, today, week, now, remaining = "还有" in query || "下节" in query || "下一节" in query)
                "最忙" in query || "最满" in query || "本周" in query || "这周" in query -> {
                    val periods = weekdayPeriods(currentCourses)
                    val busiest = periods.busiestDay()
                    val scope = if (week == null) "课表中" else "这周"
                    if (busiest == null) "${scope}没有排课。"
                    else "${scope}${weekdays[busiest]}最忙，共 ${periods[busiest]} 节课。${scope}合计 ${periods.sum()} 节。"
                }
                else -> "本学期共有 ${term.courses ?: 0} 门课程。" +
                    (term.credits?.let { "修读 ${it.number(1)} 学分。" } ?: "课表里暂无可统计的学分。")
            }
            withSnapshotNote(answer, data.courses.snapshotNote())
        }
        else -> "可以问我今天剩下的课程、这周最忙的一天、下次考试、平均绩点或学习通未交作业。"
    }
}

private val workQuestion = Regex("待办|作业|学习通|任务|截止|未交|ddl")
private val examQuestion = Regex("考")
private val gradeQuestion = Regex("绩点|成绩|均分|平均分|gpa")
private val courseQuestion = Regex("课|学分|哪天最忙|哪天最满|(?:本|这)周")

private fun coursesForToday(courses: List<CourseItem>, today: LocalDate, week: Int?, now: Long, remaining: Boolean): String {
    val time = Instant.ofEpochMilli(now).atZone(CampusZone).toLocalTime()
    val day = today.dayOfWeek.value
    val schedule = courses.filter {
        it.dayOfWeek == day && (!remaining || PeriodSchedule.timesFor(it.endPeriod, today)?.second?.isAfter(time) != false)
    }.sortedBy(CourseItem::startPeriod)
    val scope = if (week == null) "周次未知，按${weekdays[day - 1]}的课表统计。" else ""
    if (schedule.isEmpty()) return scope + if (remaining) "今天没有剩余课程。" else "今天没有排课。"
    val header = if (remaining) "今天还有 ${schedule.size} 次课：" else "今天有 ${schedule.size} 次课："
    return scope + header + "\n" + schedule.joinToString("\n") { course ->
        val start = PeriodSchedule.timesFor(course.startPeriod, today)?.first?.format(clockFormat)
        val end = PeriodSchedule.timesFor(course.endPeriod, today)?.second?.format(clockFormat)
        val timeText = if (start != null && end != null) "$start–$end" else "第 ${course.startPeriod}–${course.endPeriod} 节"
        "• ${course.name} · $timeText · ${course.room.ifBlank { "地点待定" }}"
    }
}

private enum class ReportTone { IRIS, TEAL, AMBER }

private data class ReportPage(
    val title: String,
    val icon: ImageVector,
    val tone: ReportTone,
    val value: String,
    val unit: String,
    val detail: String,
    val footnote: String? = null,
    val periods: List<Int> = emptyList(),
)

private fun reportPages(
    data: CampusSnapshot,
    term: TermAcademics,
    upcoming: List<ExamOccurrence>,
    study: ChaoxingUiState,
    tasks: StudyTasks?,
    week: Int?,
): List<ReportPage> {
    val busiest = term.weekdayPeriods.busiestDay()
    val examData = data.exams.unavailable("考表")
    val courseData = data.courses.unavailable("课表")
    val useTermGrades = term.grades.hasMetrics
    val grades = if (useTermGrades) term.grades else term.cumulative
    val nextExam = upcoming.firstOrNull()
    val termTitle = data.account?.semesterName.orEmpty().ifBlank { "本学期" }
    val overview = listOfNotNull(
        termTitle,
        week?.let { "第 $it 周" },
        data.account?.studentName?.takeIf(String::isNotBlank),
    ).joinToString(" · ")
    return listOf(
        ReportPage(
            title = "我的学期课表",
            icon = Icons.Outlined.School,
            tone = ReportTone.IRIS,
            value = term.courses?.toString() ?: "—",
            unit = "门课程",
            detail = courseData ?: (term.credits?.let { "修读 ${it.number(1)} 学分" } ?: "课表暂无学分记录"),
            footnote = listOfNotNull(overview, data.courses.snapshotNote()).joinToString("\n"),
        ),
        ReportPage(
            title = "一周的节奏",
            icon = Icons.Outlined.CalendarToday,
            tone = ReportTone.TEAL,
            value = busiest?.let { weekdays[it] } ?: "—",
            unit = if (busiest == null) "" else "最忙",
            detail = courseData ?: if (busiest == null) "课表暂无固定排课" else "课表按星期统计，共 ${term.weekdayPeriods.sum()} 节",
            footnote = term.topVenue?.let { "最常打卡 · $it" } ?: data.courses.snapshotNote(),
            periods = term.weekdayPeriods.takeIf { busiest != null }.orEmpty(),
        ),
        ReportPage(
            title = if (useTermGrades) "本学期成绩" else "累计成绩",
            icon = Icons.Rounded.Star,
            tone = ReportTone.AMBER,
            value = grades.gpa.number(2),
            unit = "GPA",
            detail = if (grades.hasMetrics) "加权均分 ${grades.average.number(2)}"
                else data.grades.unavailable("成绩") ?: "暂无可统计的成绩",
            footnote = data.grades.snapshotNote(),
        ),
        ReportPage(
            title = "考试进度",
            icon = Icons.Outlined.CalendarToday,
            tone = ReportTone.IRIS,
            value = upcoming.size.toString().takeIf { examData == null } ?: "—",
            unit = "场待考",
            detail = examData ?: nextExam?.let { "下一场 · ${it.exam.courseName}" }
                ?: if (data.exams.items.isEmpty()) "已同步的教务考表暂无考试安排" else "暂无可确认时间的待考安排",
            footnote = listOfNotNull(
                nextExam?.context?.takeIf(String::isNotBlank),
                data.exams.snapshotNote(),
            ).joinToString("\n").ifBlank { null },
        ),
        ReportPage(
            title = "学习通足迹",
            icon = Icons.Rounded.CheckCircle,
            tone = ReportTone.TEAL,
            value = tasks?.pending?.size?.toString() ?: "—",
            unit = "项待办",
            detail = tasks?.let { "已交 ${it.submitted} 项 · 逾期未交作业 ${it.overdueWorks.size} 项" }
                ?: study.studyNote().orEmpty(),
            footnote = if (tasks != null) study.studyNote() else null,
        ),
    )
}

@Composable
private fun TermReportDeck(pages: List<ReportPage>, pagerState: PagerState, bottomPadding: Dp) {
    val iris = IrisKeepsake.palette
    val scope = rememberCoroutineScope()
    val currentPage = pagerState.currentPage
    LazyColumn(
        modifier = Modifier.fillMaxSize().hapticOverscroll(),
        contentPadding = PaddingValues(top = 15.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 22.dp),
                pageSpacing = 12.dp,
            ) { index ->
                TermReportCard(
                    page = pages[index],
                    modifier = Modifier.fillMaxWidth().graphicsLayer {
                        val distance = ((pagerState.currentPage - index) + pagerState.currentPageOffsetFraction)
                            .absoluteValue.coerceIn(0f, 1f)
                        scaleX = 1f - distance * 0.035f
                        scaleY = scaleX
                        alpha = 1f - distance * 0.14f
                    },
                )
            }
        }
        item {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = IrisDimens.SidePadding),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.semantics { contentDescription = "第 ${currentPage + 1} 张，共 ${pages.size} 张" },
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    pages.indices.forEach { index ->
                        val selected = currentPage == index
                        val width by animateDpAsState(if (selected) 20.dp else 6.dp, label = "Report indicator")
                        Box(Modifier.size(width, 6.dp).background(if (selected) iris.iris else iris.outline, CircleShape))
                    }
                }
                LiquidButton(
                    text = if (currentPage == pages.lastIndex) "回到开篇" else "下一张",
                    onClick = {
                        scope.launch {
                            pagerState.animateScrollToPage(if (currentPage == pages.lastIndex) 0 else currentPage + 1)
                        }
                    },
                    primary = false,
                    height = 38.dp,
                )
                if (currentPage == pages.lastIndex) {
                    Text(
                        "愿新的一年，作业零逾期，考场全会写。",
                        color = iris.slate,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun TermReportCard(page: ReportPage, modifier: Modifier = Modifier) {
    val iris = IrisKeepsake.palette
    val dark = LocalIsDarkTheme.current
    val colors = when (page.tone) {
        ReportTone.IRIS -> listOf(iris.washTop, iris.washBottom, if (dark) Color(0xFF302450) else Color(0xFF4436A1))
        ReportTone.TEAL -> if (dark) listOf(iris.powerFrom, Color(0xFF17686D), Color(0xFF153843))
            else listOf(Color(0xFF205A69), Color(0xFF12767B), Color(0xFF20505F))
        ReportTone.AMBER -> if (dark) listOf(Color(0xFF714011), Color(0xFF8D4B16), Color(0xFF4B2C20))
            else listOf(Color(0xFF864623), Color(0xFFA1501D), Color(0xFF6F3B28))
    }
    val subtext = Color.White.copy(alpha = 0.9f)
    Box(
        modifier.heightIn(min = 274.dp).clip(reportShape)
            .background(Brush.linearGradient(colors))
            .border(Dp.Hairline, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.56f), Color.White.copy(alpha = 0.12f))), reportShape),
    ) {
        Canvas(Modifier.matchParentSize()) {
            val glow = Offset(size.width * 0.23f, 0f)
            val radius = size.maxDimension * 0.68f
            drawCircle(
                brush = Brush.radialGradient(listOf(Color.White.copy(alpha = 0.19f), Color.Transparent), glow, radius),
                radius = radius,
                center = glow,
            )
            val center = Offset(size.width * 0.97f, size.height * 0.82f)
            for (ring in 1..4) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.15f - ring * 0.022f),
                    radius = size.width * (0.14f + ring * 0.09f),
                    center = center,
                    style = Stroke(1.dp.toPx()),
                )
            }
        }
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Box(
                    Modifier.size(36.dp).background(Color.White.copy(alpha = 0.15f), CircleShape)
                        .border(Dp.Hairline, Color.White.copy(alpha = 0.32f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(page.icon, null, Modifier.size(19.dp), tint = Color.White)
                }
                Text(
                    page.title,
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
            }
            Row(
                modifier = Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Text(
                    page.value,
                    style = MaterialTheme.typography.displayMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                )
                if (page.unit.isNotEmpty()) {
                    Text(page.unit, Modifier.padding(bottom = 7.dp), style = MaterialTheme.typography.labelLarge, color = subtext)
                }
            }
            Text(
                page.detail,
                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
            )
            if (page.periods.isNotEmpty()) WeekdayChart(page.periods)
            page.footnote?.let {
                Text(it, style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = subtext)
            }
        }
    }
}

@Composable
private fun WeekdayChart(periods: List<Int>) {
    val busiest = periods.busiestDay()
    val max = periods.maxOrNull()?.coerceAtLeast(1) ?: 1
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        periods.forEachIndexed { index, count ->
            Column(
                modifier = Modifier.weight(1f).semantics(mergeDescendants = true) {
                    contentDescription = "${weekdays[index]} $count 节"
                },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Box(Modifier.height(34.dp), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier.width(12.dp).height((3f + 31f * count / max).dp)
                            .background(Color.White.copy(alpha = if (index == busiest) 0.96f else 0.44f), CircleShape),
                    )
                }
                Text(weekdays[index].takeLast(1), style = MaterialTheme.typography.labelSmall, color = Color.White)
            }
        }
    }
}

private fun Double?.number(decimals: Int): String =
    this?.takeIf(Double::isFinite)?.let { String.format(Locale.ROOT, "%.${decimals}f", it) } ?: "—"
