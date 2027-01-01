package cn.edu.haust.campusassistant.feature.assistant

import cn.edu.haust.campusassistant.data.CampusDirectory
import cn.edu.haust.scraper.campusmap.MapCampusId
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imeNestedScroll
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.IrisIconAction
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.core.designsystem.LiquidSwitch
import cn.edu.haust.campusassistant.core.designsystem.SleepDownMotionSpecs
import cn.edu.haust.campusassistant.core.designsystem.hapticOverscroll
import cn.edu.haust.campusassistant.core.designsystem.irisPress
import cn.edu.haust.campusassistant.core.designsystem.readableInk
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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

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
    selectedCampus: MapCampusId = MapCampusId.KAIYUAN,
) {
    val vm: ChaoxingViewModel = hiltViewModel()
    val study by vm.uiState.collectAsStateWithLifecycle()
    AssistantContent(data, study, today, week, bottomPadding, modifier, selectedCampus)
}

@Composable
internal fun AssistantContent(
    data: CampusSnapshot,
    study: ChaoxingUiState,
    today: LocalDate,
    week: Int?,
    bottomPadding: Dp = 24.dp,
    modifier: Modifier = Modifier,
    selectedCampus: MapCampusId = MapCampusId.KAIYUAN,
) {
    // Dispose the whole session (including its IO scope and opt-in) on an identity boundary.
    key(data.username, data.authExpired, study.authExpired, study.loggingOut, study.dashboard != null) {
        AssistantSession(data, study, today, week, bottomPadding, modifier, selectedCampus)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AssistantSession(
    data: CampusSnapshot,
    study: ChaoxingUiState,
    today: LocalDate,
    week: Int?,
    bottomPadding: Dp,
    modifier: Modifier,
    selectedCampus: MapCampusId,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var draft by remember { mutableStateOf("") }
    val local = remember { AssistantConversation() }
    val online = remember { AssistantConversation() }
    var config by remember { mutableStateOf(ByokAiStore.readConfig(context)) }
    var prompt by remember { mutableStateOf("") }
    var confirmRedaction by remember { mutableStateOf(false) }
    var configOpen by remember { mutableStateOf(false) }
    val chatState = rememberLazyListState()
    val remoteState = rememberLazyListState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var now by remember(today) { mutableLongStateOf(assistantTime(today)) }
    LaunchedEffect(today, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                now = assistantTime(today)
                delay(60_000L - now % 60_000L)
            }
        }
    }
    val term = remember(data.account, data.courses, data.grades) { termAcademics(data) }
    val scheduled = remember(data.exams) { examOccurrences(data.exams.items) }
    val exams = remember(scheduled, now) { scheduled.filter { it.isUpcoming(now) } }
    val tasks = remember(study.dashboard, study.settings.ignoredCourses, study.manualDone, now) {
        localStudyTasks(study, now)
    }
    val pages = remember(data, term, exams, study.error, study.authExpired, tasks, week) {
        reportPages(data, term, exams, study, tasks, week)
    }
    val pagerState = rememberPagerState { pages.size }
    val counts = remember(data.courses, today, week, data.exams, exams, tasks, study.error, study.authExpired) {
        AssistantCounts(
            lessonsToday = if (week == null || !data.courses.isCurrent()) null else data.courses.items.count {
                it.dayOfWeek == today.dayOfWeek.value && (it.weeks.isEmpty() || week in it.weeks)
            },
            nextExams = exams.size.takeIf { data.exams.isCurrent() },
            pending = tasks?.pending?.size?.takeIf { study.error == null && !study.authExpired },
        )
    }
    val preview = remember(counts) { counts.preview() }
    var attach by remember(preview) { mutableStateOf(false) }

    fun submit(question: String) {
        val text = question.trim()
        if (text.isEmpty()) return
        local.answer(text, answerLocally(text, data, term, exams, study, tasks, today, week, now, selectedCampus))
        focus.clearFocus()
    }

    fun sendOnce() {
        val text = prompt.trim()
        if (text.isEmpty() || online.streaming) return
        if (!config.ready) {
            focus.clearFocus()
            configOpen = true
            return // Keep the draft. Saving a model never triggers a send.
        }
        val clean = ByokAiStore.redactForAi(text, data.account?.studentName.orEmpty(), data.username)
        if (clean != text) {
            prompt = clean
            confirmRedaction = true
            return
        }
        val selected = config
        val summary = counts.takeIf { attach && preview.isNotBlank() }
        online.ask(scope, clean) { onSnapshot ->
            ByokAiStore.streamChat(context, selected, clean, summary, onSnapshot)
        }
        attach = false
        prompt = ""
        confirmRedaction = false
        focus.clearFocus()
    }

    LaunchedEffect(tab, local.messages.size) {
        if (tab == 0 && local.messages.isNotEmpty()) chatState.animateScrollToItem(local.messages.size)
    }
    LaunchedEffect(tab, online.messages.size) {
        if (tab == 1 && online.messages.isNotEmpty()) remoteState.animateScrollToItem(online.messages.size)
    }
    Column(modifier.fillMaxSize().imePadding().padding(top = 10.dp)) {
        LiquidSegmentedControl(
            items = assistantTabs,
            selectedIndex = tab,
            onSelect = { focus.clearFocus(); tab = it; attach = false },
            modifier = Modifier.fillMaxWidth().padding(horizontal = IrisDimens.SidePadding),
        )
        when (tab) {
            0 -> {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth().hapticOverscroll().imeNestedScroll(),
                    state = chatState,
                    contentPadding = PaddingValues(horizontal = IrisDimens.SidePadding, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item(key = "questions", contentType = "questions") { QuickQuestions(onQuestion = ::submit) }
                    items(local.messages, key = { it.id }, contentType = { it.isUser }) { message ->
                        ChatBubble(message)
                    }
                }
                AssistantInput(
                    draft = draft,
                    onDraftChange = { draft = it },
                    onSend = { submit(draft); draft = "" },
                    modifier = Modifier.fillMaxWidth().padding(
                        start = IrisDimens.SidePadding, end = IrisDimens.SidePadding, bottom = bottomPadding,
                    ),
                )
            }
            1 -> ByokAiChatPane(
                config, online, remoteState, preview, attach, confirmRedaction, prompt, bottomPadding,
                onDraftChange = { prompt = it; confirmRedaction = false },
                onToggleContext = { attach = !attach },
                onOpenConfig = { focus.clearFocus(); attach = false; configOpen = true },
                onClearChat = { online.clear(); attach = false; confirmRedaction = false; prompt = "" },
                onSend = ::sendOnce,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            else -> TermReportDeck(pages, pagerState, bottomPadding)
        }
    }
    if (configOpen) {
        ByokConfigSheet(
            current = config,
            onDismiss = { configOpen = false },
            onSaved = { saved ->
                if (saved != config) online.clear()
                config = saved
                configOpen = false
            },
        )
    }
}

private fun CampusData<*>.isCurrent(): Boolean =
    trust == DataTrustLevel.TRUSTED_LIVE || trust == DataTrustLevel.TRUSTED_EMPTY

@Composable
private fun QuickQuestions(onQuestion: (String) -> Unit) {
    val iris = IrisKeepsake.palette
    IrisCard(Modifier.fillMaxWidth(), shape = reportShape) {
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
                    Text("只查询本机已同步的记录", style = MaterialTheme.typography.bodySmall, color = iris.grey)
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

@Composable
private fun ChatBubble(message: AssistantMessage) {
    val iris = IrisKeepsake.palette
    val shape = remember { CouiShape(19.dp, 2.5f) }
    val surface = if (message.isUser) lerp(iris.card, iris.iris, 0.12f) else iris.card
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = if (message.isUser) Alignment.TopEnd else Alignment.TopStart) {
        Column(
            Modifier.widthIn(max = maxWidth * 0.93f)
                .background(surface, shape).border(0.5.dp, iris.hairline, shape).padding(14.dp, 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(if (message.isUser) "你" else "科小喵", style = MaterialTheme.typography.labelSmall,
                color = if (message.isUser) iris.iris else iris.grey)
            if (message.text.isNotBlank()) {
                SelectionContainer {
                    Text(message.text, style = MaterialTheme.typography.bodyMedium, color = iris.ink)
                }
            } else if (message.status == null) {
                Text("正在思考…", style = MaterialTheme.typography.bodyMedium, color = iris.grey)
            }
            message.status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = iris.grey) }
        }
    }
}

@Composable
private fun AssistantInput(
    draft: String,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
    hint: String = "问课表、考试、绩点或作业",
    onStop: (() -> Unit)? = null,
) {
    val iris = IrisKeepsake.palette
    val focus = remember { FocusRequester() }
    val canSend = draft.isNotBlank() && onStop == null
    IrisCard(modifier, shape = reportShape) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 15.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicTextField(
                value = draft,
                onValueChange = { if (it.length <= 8000) onDraftChange(it) },
                maxLines = 4,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = iris.ink),
                cursorBrush = SolidColor(iris.iris),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
                modifier = Modifier.weight(1f).focusRequester(focus).semantics { contentDescription = "输入问题" },
                decorationBox = { field ->
                    Box(Modifier.heightIn(min = 42.dp), contentAlignment = Alignment.CenterStart) {
                        if (draft.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyMedium, color = iris.grey)
                        field()
                    }
                },
            )
            val color = when {
                onStop != null -> iris.hueRose
                canSend -> iris.iris
                else -> iris.chip
            }
            IrisIconAction(
                onClick = { when {
                    onStop != null -> onStop()
                    canSend -> onSend()
                    else -> focus.requestFocus()
                } },
                modifier = Modifier.background(color, CircleShape),
            ) {
                Icon(
                    if (onStop != null) Icons.Rounded.Stop else Icons.Rounded.ArrowUpward,
                    when {
                        onStop != null -> "停止生成"
                        canSend -> "发送问题"
                        else -> "开始输入"
                    },
                    tint = if (onStop != null || canSend) color.readableInk() else iris.grey,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ByokAiChatPane(
    config: ByokConfig,
    chat: AssistantConversation,
    listState: LazyListState,
    preview: String,
    attach: Boolean,
    confirm: Boolean,
    draft: String,
    bottomPadding: Dp,
    onDraftChange: (String) -> Unit,
    onToggleContext: () -> Unit,
    onOpenConfig: () -> Unit,
    onClearChat: () -> Unit,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val iris = IrisKeepsake.palette
    val ready = remember(config) { config.ready }
    val host = remember(config) { config.baseUrl.toHttpUrlOrNull()?.host }
    var confirmClear by remember { mutableStateOf(false) }
    val streaming = chat.streaming
    Column(modifier.padding(horizontal = IrisDimens.SidePadding)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(start = 2.dp)) {
                Text(if (ready) config.name else "尚未配置模型", style = MaterialTheme.typography.titleSmall,
                    color = iris.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(if (ready) host.orEmpty() else "不会自动联网", style = MaterialTheme.typography.labelMedium,
                    color = iris.grey, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (chat.messages.isNotEmpty()) IrisIconAction({ confirmClear = true }) {
                Icon(Icons.Rounded.DeleteOutline, "清空对话", Modifier.size(21.dp), tint = iris.grey)
            }
            LiquidButton(
                text = if (ready) "设置" else "配置模型", onClick = onOpenConfig,
                primary = !ready, height = 42.dp, enabled = !streaming,
                contentPadding = PaddingValues(horizontal = 13.dp),
            )
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().hapticOverscroll().imeNestedScroll(),
            state = listState,
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "privacy", contentType = "info") {
                IrisCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(36.dp).background(iris.irisTint, CircleShape), contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Key, null, Modifier.size(18.dp), tint = iris.iris)
                            }
                            Text(
                                if (ready) config.model else "用自己的模型提问",
                                style = MaterialTheme.typography.titleSmall, color = iris.ink,
                            )
                        }
                        Text("默认只发本次问题，不附带聊天记录。密钥加密保存在本机。",
                            style = MaterialTheme.typography.bodyMedium, color = iris.body)
                        Text("查询课表、绩点和作业可直接用离线问答。请勿输入学校密码。",
                            style = MaterialTheme.typography.bodySmall, color = iris.grey)
                    }
                }
            }
            items(chat.messages, key = { it.id }, contentType = { it.isUser }) { message -> ChatBubble(message) }
        }
        if (preview.isNotBlank() && !streaming) {
            Row(Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f).irisPress(onToggleContext).padding(vertical = 6.dp)) {
                    Text("仅本次附带统计", style = MaterialTheme.typography.labelLarge, color = iris.ink)
                    Text(preview, style = MaterialTheme.typography.labelSmall, color = iris.grey)
                }
                LiquidSwitch(attach, { onToggleContext() }, Modifier.semantics { contentDescription = "附带本次统计数据" })
            }
        }
        if (confirm) Text(
            "已隐藏可能的个人信息。请核对后再发送。", Modifier.padding(vertical = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = iris.iris,
        )
        AssistantInput(
            draft, onDraftChange, onSend,
            Modifier.fillMaxWidth().padding(top = 5.dp, bottom = bottomPadding),
            hint = "输入本次问题", onStop = if (streaming) chat::stop else null,
        )
    }
    if (confirmClear) {
        Dialog(onDismissRequest = { confirmClear = false }) {
            IrisCard {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("清空本次对话？", style = MaterialTheme.typography.titleMedium)
                    Text("当前回复会停止，问题、草稿和回答都会移除。", style = MaterialTheme.typography.bodyMedium, color = iris.grey)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidButton("取消", { confirmClear = false }, Modifier.weight(1f), primary = false)
                        LiquidButton("清空", { onClearChat(); confirmClear = false }, Modifier.weight(1f), accentColor = iris.hueRose)
                    }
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

private val campusExpressQuestion = Regex("快递|驿站|取件|菜鸟|顺丰|申通|极兔")
private val campusDiningQuestion = Regex("食堂|餐厅|吃什么|吃啥|小吃|美食")
private val campusBathOrPowerQuestion = Regex("澡堂|浴池|洗澡|浴室|电费|空调|大白")
private val campusBuildingQuestion = Regex("教学楼|片区|地址|在哪|校区")

internal fun answerQuickCampusQuestion(
    question: String,
    data: CampusSnapshot,
    study: ChaoxingUiState,
    selectedCampus: MapCampusId,
    today: LocalDate,
    week: Int?,
    now: Long = System.currentTimeMillis(),
): String {
    val term = termAcademics(data)
    val exams = examOccurrences(data.exams.items).filter { it.isUpcoming(now) }
    val studyTasks = localStudyTasks(study, now)
    return answerLocally(question, data, term, exams, study, studyTasks, today, week, now, selectedCampus)
}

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
    selectedCampus: MapCampusId = MapCampusId.XIYUAN,
): String {
    val query = Normalizer.normalize(question, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
    val targetCampus = when {
        "西苑" in query -> MapCampusId.XIYUAN
        "开元" in query -> MapCampusId.KAIYUAN
        else -> selectedCampus
    }
    val campusProfile = CampusDirectory.profile(targetCampus)
    return when {
        campusExpressQuestion.containsMatchIn(query) -> {
            val stations = campusProfile.expressStations.joinToString("\n") { "• ${it.label}：${it.detail}" }
            "${campusProfile.displayName}常用快递驿站：\n$stations"
        }
        campusDiningQuestion.containsMatchIn(query) -> {
            "${campusProfile.displayName}食堂与美食：${campusProfile.diningSummary}。\n可在首页「今天吃啥」转盘按校区抽签。"
        }
        campusBathOrPowerQuestion.containsMatchIn(query) -> {
            "${campusProfile.displayName}洗浴与用电贴士：\n• 洗浴：${campusProfile.bathSummary}\n• 电费：${campusProfile.electricityTip}"
        }
        campusBuildingQuestion.containsMatchIn(query) -> {
            "${campusProfile.displayName}（${campusProfile.address}）\n• 片区：${campusProfile.zoneSummary}\n• 教学楼：${campusProfile.teachingBuildingsSummary}"
        }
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
        examQuestion.containsMatchIn(query) && !gradeQuestion.containsMatchIn(query) -> {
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
            footnote = term.topVenue?.let { "常用教学地点 · $it" } ?: data.courses.snapshotNote(),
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
    val current = pagerState.currentPage
    fun turn(to: Int) {
        if (pagerState.isScrollInProgress) return
        scope.launch { pagerState.animateScrollToPage(to, animationSpec = SleepDownMotionSpecs.spatialSpring) }
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 18.dp, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxWidth(),
            key = { it },
            contentPadding = PaddingValues(horizontal = IrisDimens.SidePadding),
            pageSpacing = 10.dp,
            beyondViewportPageCount = 1,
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
        Row(
            Modifier.fillMaxWidth().padding(horizontal = IrisDimens.SidePadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LiquidButton("上一张", { turn(current - 1) }, Modifier.weight(1f), enabled = current > 0,
                primary = false, contentPadding = PaddingValues(horizontal = 4.dp))
            Text(
                "${current + 1} / ${pages.size}",
                Modifier.semantics { contentDescription = "第 ${current + 1} 张，共 ${pages.size} 张" },
                style = MaterialTheme.typography.labelLarge, color = iris.grey,
            )
            LiquidButton(
                if (current == pages.lastIndex) "回到开篇" else "下一张",
                { turn(if (current == pages.lastIndex) 0 else current + 1) },
                Modifier.weight(1f), primary = false, contentPadding = PaddingValues(horizontal = 4.dp),
            )
        }
        Text(
            "回顾由本机记录生成。成绩和考试安排以学校公布为准。",
            modifier = Modifier.padding(horizontal = 22.dp), color = iris.grey, style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun TermReportCard(page: ReportPage, modifier: Modifier = Modifier) {
    val iris = IrisKeepsake.palette
    val accent = when (page.tone) {
        ReportTone.IRIS -> iris.iris
        ReportTone.TEAL -> iris.hueTeal
        ReportTone.AMBER -> iris.hueApricot
    }
    IrisCard(modifier, shape = reportShape) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = 312.dp).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(40.dp).background(accent.copy(alpha = 0.12f), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(page.icon, null, Modifier.size(21.dp), tint = accent)
                }
                Text(page.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, color = iris.ink)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(page.value, Modifier.alignByBaseline(), style = MaterialTheme.typography.displayMedium, color = iris.ink)
                if (page.unit.isNotEmpty()) Text(page.unit, Modifier.alignByBaseline(), style = MaterialTheme.typography.labelLarge,
                    color = iris.grey)
            }
            Text(page.detail, style = MaterialTheme.typography.bodyLarge, color = iris.body)
            if (page.periods.isNotEmpty()) WeekdayChart(page.periods, accent)
            page.footnote?.let {
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(iris.hairline))
                Text(it, style = MaterialTheme.typography.bodySmall, color = iris.grey)
            }
        }
    }
}

@Composable
private fun WeekdayChart(periods: List<Int>, accent: Color) {
    val iris = IrisKeepsake.palette
    val busiest = remember(periods) { periods.busiestDay() }
    val max = remember(periods) { periods.maxOrNull()?.coerceAtLeast(1) ?: 1 }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        periods.forEachIndexed { index, count ->
            Column(
                modifier = Modifier.weight(1f).clearAndSetSemantics { contentDescription = "${weekdays[index]} $count 节" },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(count.toString(), color = iris.ink, style = MaterialTheme.typography.labelSmall)
                Box(Modifier.height(52.dp), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.width(14.dp).height(52.dp).background(iris.chip, CircleShape))
                    if (count > 0) Box(Modifier.width(14.dp).height((52f * count / max).dp)
                        .background(accent.copy(alpha = if (index == busiest) 1f else 0.58f), CircleShape))
                }
                Text(weekdays[index].takeLast(1), style = MaterialTheme.typography.labelSmall, color = iris.grey)
            }
        }
    }
}

private fun Double?.number(decimals: Int): String =
    this?.takeIf(Double::isFinite)?.let { String.format(Locale.ROOT, "%.${decimals}f", it) } ?: "—"
