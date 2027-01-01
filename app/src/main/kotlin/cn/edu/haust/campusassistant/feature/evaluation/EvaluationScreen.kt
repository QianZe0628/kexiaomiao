package cn.edu.haust.campusassistant.feature.evaluation

import cn.edu.haust.campusassistant.feature.assistant.KxmCatFeedbackBus
import cn.edu.haust.campusassistant.feature.assistant.KxmCatFeedbackEvent
import cn.edu.haust.campusassistant.feature.assistant.KxmCatReaction

import androidx.activity.compose.PredictiveBackHandler
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.SolidColor
import cn.edu.haust.campusassistant.feature.electives.ElectiveOfficialWebDialog
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.haust.campusassistant.core.designsystem.HapticKind
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.campusassistant.core.designsystem.rememberNativeHaptics
import com.itos.coui.shape.CouiShape
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.round

enum class EvaluationUiStatus {
    IDLE,
    LOADING,
    OK,
    DONE,
    NOT_OPEN,
    AUTH_REQUIRED,
    UNSUPPORTED,
    ERROR,
}

enum class EvaluationPresetUi(val label: String) {
    HIGH_GRADIENT("高分好评梯度"),
    BALANCED_GRADIENT("均衡良好梯度"),
    GENTLE_GRADIENT("稳妥中上梯度"),
}

data class EvaluationRulesUi(
    val minScore: Double = 60.0,
    val maxScore: Double = 100.0,
    val minGap: Double = 0.2,
    val highThreshold: Double = 90.0,
    val maxHighRatio: Double = 0.4,
    val inclusiveHighThreshold: Boolean = false,
) {
    fun toCore(): EvaluationRules = EvaluationRules(
        minScore = minScore,
        maxScore = maxScore,
        minGap = minGap,
        highThreshold = highThreshold,
        maxHighRatio = maxHighRatio,
        inclusiveHighThreshold = inclusiveHighThreshold,
    )

    companion object {
        fun fromCore(rules: EvaluationRules): EvaluationRulesUi = EvaluationRulesUi(
            minScore = rules.minScore,
            maxScore = rules.maxScore,
            minGap = rules.minGap,
            highThreshold = rules.highThreshold,
            maxHighRatio = rules.maxHighRatio,
            inclusiveHighThreshold = rules.inclusiveHighThreshold,
        )
    }
}

data class EvaluationRowUi(
    val index: Int,
    val scoreField: String,
    val contentField: String,
    val courseName: String,
    val teacherName: String,
    val category: String = "",
    val courseNo: String = "",
    val initialScore: String = "",
    val initialComment: String = "",
    val maxCommentLength: Int = 200,
    val teacherId: String = "",
    val lessonId: String = "",
) {
    fun toCore(): EvaluationRow = EvaluationRow(
        index = index,
        courseNo = courseNo,
        courseName = courseName,
        category = category,
        teacherName = teacherName,
        scoreField = scoreField,
        contentField = contentField,
        teacherId = teacherId,
        lessonId = lessonId,
        initialScore = initialScore,
        initialComment = initialComment,
        maxCommentLength = maxCommentLength,
    )

    companion object {
        fun fromCore(row: EvaluationRow): EvaluationRowUi = EvaluationRowUi(
            index = row.index,
            scoreField = row.scoreField,
            contentField = row.contentField,
            courseName = row.courseName,
            teacherName = row.teacherName,
            category = row.category,
            courseNo = row.courseNo,
            initialScore = row.initialScore,
            initialComment = row.initialComment,
            maxCommentLength = row.maxCommentLength,
            teacherId = row.teacherId,
            lessonId = row.lessonId,
        )
    }
}

data class EvaluationBannerUi(
    val isError: Boolean,
    val text: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
)

data class EvaluationValidationUi(
    val totalCount: Int,
    val filledCount: Int,
    val highCount: Int,
    val maxHighCount: Int,
    val highRatio: Double,
    val overHighQuota: Boolean,
    val missingFields: Set<String>,
    val outOfRangeFields: Set<String>,
    val gapConflictFields: Set<String>,
    val issues: List<String>,
    val scoreRangeLabel: String,
) {
    val valid: Boolean get() = totalCount > 0 && issues.isEmpty()
}

data class EvaluationEntryInputUi(
    val scoreField: String,
    val contentField: String,
    val score: String,
    val comment: String,
)

data class EvaluationUiState(
    val status: EvaluationUiStatus = EvaluationUiStatus.IDLE,
    val term: String = "",
    val message: String = "",
    val demoMode: Boolean = false,
    val loggedIn: Boolean = false,
    val loading: Boolean = false,
    val submitting: Boolean = false,
    val rules: EvaluationRulesUi = EvaluationRulesUi(),
    val rows: List<EvaluationRowUi> = emptyList(),
    val banner: EvaluationBannerUi? = null,
)

private fun parseEvalScore(raw: String): Double? = EvaluationEngine.parseScoreInput(raw)

private fun fmtRuleNum(value: Double): String {
    val rounded = round(value * 100.0) / 100.0
    return if (rounded == rounded.toLong().toDouble()) rounded.toLong().toString()
    else String.format(Locale.ROOT, "%.2f", rounded).trimEnd('0')
}

private fun highThresholdLabel(rules: EvaluationRulesUi): String =
    if (rules.inclusiveHighThreshold) "${fmtRuleNum(rules.highThreshold)} 分及以上"
    else "${fmtRuleNum(rules.highThreshold)} 分以上"

private fun formatEvalScore(value: Double): String {
    val rounded = round(value * 100.0) / 100.0
    return if (rounded == rounded.toLong().toDouble()) {
        String.format(Locale.ROOT, "%.1f", rounded)
    } else {
        String.format(Locale.ROOT, "%.2f", rounded).trimEnd('0')
    }
}

private fun isHighScore(score: Double, rules: EvaluationRulesUi): Boolean =
    if (rules.inclusiveHighThreshold) score >= rules.highThreshold else score > rules.highThreshold

fun validateEvaluationUiDraft(
    rows: List<EvaluationRowUi>,
    scores: Map<String, String>,
    rules: EvaluationRulesUi = EvaluationRulesUi(),
): EvaluationValidationUi {
    val coreRows = rows.map(EvaluationRowUi::toCore)
    val result = EvaluationEngine.validateEvaluationDraft(
        rows = coreRows,
        scores = scores,
        rules = rules.toCore(),
    )
    val parsedScores = rows.mapNotNull { parseEvalScore(scores[it.scoreField].orEmpty()) }.sorted()
    val rangeLabel = if (parsedScores.isEmpty()) {
        "—"
    } else {
        "${formatEvalScore(parsedScores.first())} ~ ${formatEvalScore(parsedScores.last())}"
    }
    return EvaluationValidationUi(
        totalCount = result.totalCount,
        filledCount = result.filledCount,
        highCount = result.highCount,
        maxHighCount = result.maxHighCount,
        highRatio = result.highRatio,
        overHighQuota = result.overHighQuota,
        missingFields = result.missingFields.toSet(),
        outOfRangeFields = result.outOfRangeFields.toSet(),
        gapConflictFields = result.gapConflictFields,
        issues = result.issues,
        scoreRangeLabel = rangeLabel,
    )
}

fun generateEvaluationPresetScores(
    rows: List<EvaluationRowUi>,
    preset: EvaluationPresetUi,
    rules: EvaluationRulesUi = EvaluationRulesUi(),
): Map<String, String> {
    val corePreset = when (preset) {
        EvaluationPresetUi.HIGH_GRADIENT -> EvaluationPreset.HIGH_GRADIENT
        EvaluationPresetUi.BALANCED_GRADIENT -> EvaluationPreset.BALANCED_GRADIENT
        EvaluationPresetUi.GENTLE_GRADIENT -> EvaluationPreset.GENTLE_GRADIENT
    }
    return EvaluationEngine.generateCompliantScores(
        rows = rows.map(EvaluationRowUi::toCore),
        preset = corePreset,
        rules = rules.toCore(),
    )
}

fun generateDefaultEvaluationComments(rows: List<EvaluationRowUi>): Map<String, String> =
    EvaluationEngine.generateDefaultComments(rows.map(EvaluationRowUi::toCore))

@Composable
fun EvaluationRouteScreen(
    loggedIn: Boolean,
    bottomPadding: Dp = 24.dp,
    authSessionVersion: Int = 0,
    onBack: () -> Unit,
    onLogin: () -> Unit,
    onOpenElectives: (() -> Unit)? = null,
) {
    // 严格仅保存在内存；禁止写入 SharedPreferences / DataStore / Room / 文件
    val scope = rememberCoroutineScope()
    var activeForm by remember { mutableStateOf<EvaluationFormResult?>(null) }
    var uiState by remember { mutableStateOf(EvaluationUiState(loggedIn = loggedIn)) }
    var officialPortalUrl by remember { mutableStateOf<String?>(null) }

    fun loadForm() {
        if (!loggedIn) {
            activeForm = null
            uiState = EvaluationUiState(status = EvaluationUiStatus.IDLE, loggedIn = false)
            return
        }
        uiState = uiState.copy(status = EvaluationUiStatus.LOADING, loggedIn = true, loading = true, banner = null)
        scope.launch {
            val res = EamsEvaluationClient.fetchEvaluationForm()
            activeForm = res.takeIf { it.status == EvaluationStatus.OK }
            uiState = EvaluationUiState(
                status = when (res.status) {
                    EvaluationStatus.OK -> EvaluationUiStatus.OK
                    EvaluationStatus.DONE -> EvaluationUiStatus.DONE
                    EvaluationStatus.NOT_OPEN -> EvaluationUiStatus.NOT_OPEN
                    EvaluationStatus.AUTH_REQUIRED -> EvaluationUiStatus.AUTH_REQUIRED
                    EvaluationStatus.UNSUPPORTED -> EvaluationUiStatus.UNSUPPORTED
                    else -> EvaluationUiStatus.ERROR
                },
                term = res.term.orEmpty(),
                message = res.message,
                loggedIn = loggedIn,
                loading = false,
                rules = EvaluationRulesUi.fromCore(res.rules),
                rows = res.rows.map(EvaluationRowUi::fromCore),
            )
        }
    }

    LaunchedEffect(loggedIn) {
        loadForm()
    }

    var handledAuthVersion by remember { mutableIntStateOf(authSessionVersion) }
    LaunchedEffect(authSessionVersion) {
        if (authSessionVersion != handledAuthVersion) {
            handledAuthVersion = authSessionVersion
            if (loggedIn) loadForm()
        }
    }

    EvaluationScreen(
        state = uiState,
        bottomPadding = bottomPadding,
        onBack = onBack,
        onRefresh = ::loadForm,
        onLogin = onLogin,
        onOpenPortal = { officialPortalUrl = activeForm?.portalUrl ?: EVALUATION_LIST_URL },
        onOpenElectives = onOpenElectives,
        onSubmit = { entries ->
            val form = activeForm ?: return@EvaluationScreen
            if (uiState.submitting) return@EvaluationScreen
            uiState = uiState.copy(submitting = true, banner = null)
            scope.launch {
                val res = EamsEvaluationClient.submitEvaluationForm(
                    EvaluationSubmitPayload(
                        token = form.token,
                        actionPath = form.actionPath,
                        entries = entries.map {
                            EvaluationSubmitEntry(it.scoreField, it.contentField, it.score, it.comment)
                        },
                        hiddenFields = form.hiddenFields,
                        rules = form.rules,
                    ),
                )
                if (res.ok) {
                    KxmCatFeedbackBus.emit(KxmCatFeedbackEvent("eval_ok:${System.currentTimeMillis()}", KxmCatReaction.SUCCESS_NOD))
                    activeForm = null
                    uiState = uiState.copy(
                        status = EvaluationUiStatus.DONE,
                        message = res.message,
                        submitting = false,
                        banner = null,
                    )
                } else {
                    val banner = when (res.status) {
                        EvaluationStatus.AUTH_REQUIRED -> EvaluationBannerUi(
                            isError = true,
                            text = res.message,
                            actionLabel = "重新登录",
                            onAction = onLogin,
                        )
                        EvaluationStatus.RATE_LIMITED -> EvaluationBannerUi(
                            isError = false,
                            text = res.message,
                        )
                        EvaluationStatus.REJECTED -> EvaluationBannerUi(
                            isError = true,
                            text = res.message,
                            actionLabel = "打开官方原页",
                            onAction = { officialPortalUrl = res.portalUrl },
                        )
                        else -> EvaluationBannerUi(
                            isError = false,
                            text = res.message.ifBlank { "未能确认提交结果，请先刷新核对是否已完成评教。" },
                            actionLabel = "刷新状态",
                            onAction = ::loadForm,
                        )
                    }
                    uiState = uiState.copy(submitting = false, banner = banner)
                }
            }
        },
    )

    officialPortalUrl?.let { url ->
        ElectiveOfficialWebDialog(
            url = url,
            title = "终结性评教官方原页",
            onDismiss = { officialPortalUrl = null },
        )
    }
}

private fun clampEvaluationStep(raw: String, delta: Double, rules: EvaluationRulesUi): String {
    val current = parseEvalScore(raw) ?: 88.0
    val next = (current + delta).coerceIn(rules.minScore, rules.maxScore)
    return formatEvalScore(next)
}

private fun sanitizeScoreInput(raw: String): String {
    val cleaned = buildString {
        var seenDot = false
        for (ch in raw) {
            if (ch in '0'..'9') {
                append(ch)
            } else if (ch == '.' && !seenDot) {
                seenDot = true
                append(ch)
            }
        }
    }
    return cleaned.take(6)
}

@Composable
fun EvaluationScreen(
    state: EvaluationUiState,
    bottomPadding: Dp = 16.dp,
    onBack: () -> Unit = {},
    onRefresh: () -> Unit = {},
    onLogin: () -> Unit = {},
    onOpenPortal: () -> Unit = {},
    onOpenElectives: (() -> Unit)? = null,
    onSubmit: (List<EvaluationEntryInputUi>) -> Unit = {},
) {
    // 严格仅保存在内存；禁止写入 SharedPreferences / DataStore / Room / 文件
    var scores by remember(state.rows) {
        mutableStateOf(state.rows.associate { it.scoreField to it.initialScore })
    }
    var comments by remember(state.rows) {
        mutableStateOf(state.rows.associate { it.contentField to it.initialComment })
    }
    var activePreset by remember(state.rows) { mutableStateOf<EvaluationPresetUi?>(null) }
    var confirmOpen by remember { mutableStateOf(false) }
    val haptics = rememberNativeHaptics()

    PredictiveBackHandler(enabled = confirmOpen) { progressFlow ->
        try {
            progressFlow.collect { }
            haptics.perform(HapticKind.TICK)
            confirmOpen = false
        } catch (_: CancellationException) {
            // keep dialog open
        }
    }

    val subtitle = state.term.ifBlank {
        if (state.demoMode) "演示模式 · 模拟数据" else "直连教务 · 合规辅助"
    }

    LiquidDetailScaffold(
        title = "终结性评教",
        subtitle = subtitle,
        onBack = onBack,
        modifier = Modifier.background(IrisKeepsake.palette.ground),
        actions = {
            val iris = IrisKeepsake.palette
            Surface(
                shape = CircleShape,
                color = iris.card,
                border = BorderStroke(0.75.dp, iris.hairline),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { onOpenPortal() },
            ) {
                Text(
                    text = "官方原页",
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                    fontWeight = FontWeight.Bold,
                    color = iris.iris,
                    maxLines = 1,
                    softWrap = false,
                )
            }
            LiquidCircleButton(
                onClick = onRefresh,
                contentDescription = "刷新评教表",
                size = 38.dp,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = null,
                    tint = iris.ink,
                    modifier = Modifier.align(Alignment.Center).size(18.dp),
                )
            }
        },
    ) { insets ->
        EvaluationContent(
            state = state,
            scores = scores,
            comments = comments,
            activePreset = activePreset,
            contentPadding = PaddingValues(
                start = IrisDimens.SidePadding,
                end = IrisDimens.SidePadding,
                top = insets.calculateTopPadding() + 8.dp,
                bottom = bottomPadding + 20.dp,
            ),
            onScoreChange = { field, raw ->
                scores = scores + (field to sanitizeScoreInput(raw))
                activePreset = null
            },
            onCommentChange = { field, value ->
                comments = comments + (field to value)
            },
            onApplyPreset = { preset ->
                haptics.perform(HapticKind.CLICK)
                scores = generateEvaluationPresetScores(state.rows, preset, state.rules)
                activePreset = preset
            },
            onFillComments = {
                haptics.perform(HapticKind.CLICK)
                comments = generateDefaultEvaluationComments(state.rows)
            },
            onClearComments = {
                haptics.perform(HapticKind.TICK)
                comments = state.rows.associate { it.contentField to "" }
            },
            onLogin = onLogin,
            onRefresh = onRefresh,
            onOpenPortal = onOpenPortal,
            onOpenElectives = onOpenElectives,
            onRequestSubmit = {
                val check = validateEvaluationUiDraft(state.rows, scores, state.rules)
                haptics.perform(if (check.valid) HapticKind.CLICK else HapticKind.REJECT)
                confirmOpen = true
            },
        )
    }

    if (confirmOpen) {
        val validation = validateEvaluationUiDraft(state.rows, scores, state.rules)
        val iris = IrisKeepsake.palette
        AlertDialog(
            onDismissRequest = { confirmOpen = false },
            containerColor = iris.card,
            titleContentColor = iris.ink,
            textContentColor = iris.body,
            title = { Text("确认提交终结性评教？", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "将直接向河科大教务系统提交以下打分结果。评教提交后通常不可再修改，请核对无误后确认。",
                        style = MaterialTheme.typography.bodySmall,
                        lineHeight = 19.sp,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ConfirmStatBox("评教项数", "${validation.totalCount} 位教师", Modifier.weight(1f))
                        ConfirmStatBox("分数范围", validation.scoreRangeLabel, Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ConfirmStatBox(
                            highThresholdLabel(state.rules),
                            "${validation.highCount} / ${validation.maxHighCount} (${Math.round(validation.highRatio * 100)}%)",
                            Modifier.weight(1f),
                        )
                        ConfirmStatBox("最小分差校验", "≥ ${state.rules.minGap} ✓", Modifier.weight(1f))
                    }
                }
            },
            dismissButton = {
                LiquidButton(
                    text = "返回修改",
                    onClick = { confirmOpen = false },
                    primary = false,
                    height = 38.dp,
                )
            },
            confirmButton = {
                LiquidButton(
                    text = if (state.submitting) "正在提交…" else "确认提交",
                    onClick = {
                        haptics.perform(HapticKind.CONFIRM)
                        confirmOpen = false
                        val entries = state.rows.map { row ->
                            EvaluationEntryInputUi(
                                scoreField = row.scoreField,
                                contentField = row.contentField,
                                score = scores[row.scoreField].orEmpty().trim(),
                                comment = comments[row.contentField].orEmpty().trim(),
                            )
                        }
                        onSubmit(entries)
                    },
                    enabled = !state.submitting && validation.valid,
                    height = 38.dp,
                )
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EvaluationContent(
    state: EvaluationUiState,
    scores: Map<String, String>,
    comments: Map<String, String>,
    activePreset: EvaluationPresetUi?,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    onScoreChange: (String, String) -> Unit = { _, _ -> },
    onCommentChange: (String, String) -> Unit = { _, _ -> },
    onApplyPreset: (EvaluationPresetUi) -> Unit = {},
    onFillComments: () -> Unit = {},
    onClearComments: () -> Unit = {},
    onLogin: () -> Unit = {},
    onRefresh: () -> Unit = {},
    onOpenPortal: () -> Unit = {},
    onOpenElectives: (() -> Unit)? = null,
    onRequestSubmit: () -> Unit = {},
) {
    val iris = IrisKeepsake.palette
    val evalHaptics = rememberNativeHaptics()
    val isDark = iris.ground.red < 0.2f && iris.ground.green < 0.2f && iris.ground.blue < 0.2f
    val okColor = if (isDark) Color(0xFF34D399) else Color(0xFF16A34A)
    val errColor = if (isDark) Color(0xFFFB7185) else Color(0xFFC2354A)
    val warnColor = if (isDark) Color(0xFFFBBF24) else Color(0xFFD97706)

    val validation = remember(state.rows, scores, state.rules) {
        validateEvaluationUiDraft(state.rows, scores, state.rules)
    }
    val showSubmitBar = state.status == EvaluationUiStatus.OK &&
        state.rows.isNotEmpty() &&
        (state.demoMode || state.loggedIn)
    val layoutDirection = LocalLayoutDirection.current
    val listPadding = if (showSubmitBar) {
        PaddingValues(
            start = contentPadding.calculateStartPadding(layoutDirection),
            top = contentPadding.calculateTopPadding(),
            end = contentPadding.calculateEndPadding(layoutDirection),
            bottom = contentPadding.calculateBottomPadding() + 88.dp,
        )
    } else {
        contentPadding
    }

    Box(modifier = Modifier.fillMaxSize().imePadding()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = listPadding,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        item(key = "ev_privacy") {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.Shield, null, tint = okColor, modifier = Modifier.size(14.dp))
                Text(
                    text = "直连教务 · 仅内存计算 · 零信息存储",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    color = iris.grey,
                    modifier = Modifier.weight(1f),
                )
                if (state.rows.isNotEmpty()) {
                    Text(
                        text = "共 ${state.rows.size} 位教师",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontFeatureSettings = "tnum"),
                        color = iris.grey,
                    )
                }
            }
        }

        when {
            !state.demoMode && !state.loggedIn -> {
                item(key = "ev_login") {
                    EvaluationStateCard(
                        icon = Icons.Outlined.Shield,
                        accent = iris.iris,
                        title = "登录教务后使用学生评教",
                        message = "本功能直接连接学校教务系统读取评教表，所有分数与评语仅在内存处理，不会保存或上传。",
                        primaryLabel = "登录教务账号",
                        onPrimary = onLogin,
                        secondaryLabel = "打开官方评教页",
                        onSecondary = onOpenPortal,
                    )
                }
            }

            state.status == EvaluationUiStatus.DONE -> {
                item(key = "ev_done") {
                    EvaluationStateCard(
                        icon = Icons.Outlined.CheckCircle,
                        accent = okColor,
                        title = "本学期评教已完成",
                        message = state.message.ifBlank { "你已完成本学期终结性评教，现在可以进入选课中心进行选课。" },
                        primaryLabel = if (onOpenElectives != null) "立即前往选课中心" else "重新检查",
                        onPrimary = { onOpenElectives?.invoke() ?: onRefresh() },
                        secondaryLabel = if (onOpenElectives != null) "重新检查" else "打开官方原页",
                        onSecondary = { if (onOpenElectives != null) onRefresh() else onOpenPortal() },
                    )
                }
            }

            state.status == EvaluationUiStatus.NOT_OPEN ||
                state.status == EvaluationUiStatus.AUTH_REQUIRED ||
                state.status == EvaluationUiStatus.UNSUPPORTED ||
                state.status == EvaluationUiStatus.ERROR -> {
                val (icon, title, primaryLabel, primaryAction) = when (state.status) {
                    EvaluationUiStatus.NOT_OPEN -> Quad(Icons.Outlined.Schedule, "当前不在评教开放时间", "重新检查", onRefresh)
                    EvaluationUiStatus.AUTH_REQUIRED -> Quad(Icons.Outlined.Shield, "教务登录已失效", "重新登录教务", onLogin)
                    EvaluationUiStatus.UNSUPPORTED -> Quad(Icons.Outlined.Info, "当前环境不支持内嵌评教", "重新检查", onRefresh)
                    else -> Quad(Icons.Outlined.Info, "暂时无法读取评教表", "重新检查", onRefresh)
                }
                item(key = "ev_state") {
                    EvaluationStateCard(
                        icon = icon,
                        accent = if (state.status == EvaluationUiStatus.AUTH_REQUIRED) errColor else iris.iris,
                        title = title,
                        message = state.message.ifBlank { "可点击下方按钮重试或前往官方评教原页完成。" },
                        primaryLabel = primaryLabel,
                        onPrimary = primaryAction,
                        secondaryLabel = "打开官方原页",
                        onSecondary = onOpenPortal,
                    )
                }
            }

            (state.loading || state.status == EvaluationUiStatus.LOADING) && state.rows.isEmpty() -> {
                item(key = "ev_loading") {
                    EvaluationStateCard(
                        icon = Icons.Outlined.Schedule,
                        accent = iris.iris,
                        title = "正在读取评教列表…",
                        message = "正在直连河科大教务系统加载本学期课程与教师。",
                        primaryLabel = "打开官方原页",
                        onPrimary = onOpenPortal,
                    )
                }
            }

            else -> {
                state.banner?.let { banner ->
                    item(key = "ev_banner") {
                        val accent = if (banner.isError) errColor else warnColor
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = accent.copy(alpha = 0.14f),
                            border = BorderStroke(0.75.dp, accent.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = banner.text,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = accent,
                                    modifier = Modifier.weight(1f),
                                )
                                if (banner.actionLabel != null && banner.onAction != null) {
                                    Text(
                                        text = banner.actionLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = accent,
                                        modifier = Modifier
                                            .padding(start = 8.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .clickable { banner.onAction.invoke() }
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "ev_rules") {
                    IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(18.dp, 2.5f)) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(Icons.Outlined.Info, null, tint = iris.iris, modifier = Modifier.size(18.dp).padding(top = 2.dp))
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "河科大终结性评教规则",
                                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.5.sp),
                                        fontWeight = FontWeight.Bold,
                                        color = iris.ink,
                                    )
                                    val highPhrase = if (state.rules.inclusiveHighThreshold) "及以上" else "以上"
                                    Text(
                                        text = "打分区间 ${fmtRuleNum(state.rules.minScore)}–${fmtRuleNum(state.rules.maxScore)} 分 · 任意两人分差 ≥ ${fmtRuleNum(state.rules.minGap)} · ${fmtRuleNum(state.rules.highThreshold)} 分${highPhrase}占比 ≤ ${Math.round(state.rules.maxHighRatio * 100)}%（最多 ${validation.maxHighCount} 人）",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, lineHeight = 16.sp),
                                        color = iris.slate,
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                RulePill(
                                    value = "${validation.filledCount}/${validation.totalCount}",
                                    label = "已填 (${fmtRuleNum(state.rules.minScore)}-${fmtRuleNum(state.rules.maxScore)})",
                                    accent = if (validation.missingFields.isEmpty() && validation.outOfRangeFields.isEmpty()) okColor else iris.grey,
                                    modifier = Modifier.weight(1f),
                                )
                                RulePill(
                                    value = if (validation.gapConflictFields.isEmpty()) "达标" else "${validation.gapConflictFields.size} 项冲突",
                                    label = "分差 ≥ ${fmtRuleNum(state.rules.minGap)}",
                                    accent = when {
                                        validation.gapConflictFields.isNotEmpty() -> errColor
                                        validation.filledCount > 1 -> okColor
                                        else -> iris.grey
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                                RulePill(
                                    value = "${validation.highCount}/${validation.maxHighCount}",
                                    label = highThresholdLabel(state.rules),
                                    accent = when {
                                        validation.overHighQuota -> errColor
                                        validation.filledCount > 0 -> okColor
                                        else -> iris.grey
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }

                            if (validation.issues.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    validation.issues.forEach { issue ->
                                        Text(
                                            text = "• $issue",
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                            color = errColor,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "ev_presets") {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        EvaluationPresetUi.entries.forEach { preset ->
                            val selected = activePreset == preset
                            Surface(
                                shape = CircleShape,
                                color = if (selected) iris.iris else iris.card,
                                border = BorderStroke(0.75.dp, if (selected) iris.iris else iris.hairline),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { onApplyPreset(preset) },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (preset == EvaluationPresetUi.HIGH_GRADIENT) {
                                        Icon(
                                            Icons.Outlined.AutoAwesome,
                                            null,
                                            tint = if (selected) Color.White else iris.iris,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (selected) Color.White else iris.ink,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        ActionPill("一键填简评", onFillComments)
                        ActionPill("清空评语", onClearComments)
                    }
                }

                items(state.rows, key = { it.scoreField }) { row ->
                    val rawScore = scores[row.scoreField].orEmpty()
                    val numScore = parseEvalScore(rawScore)
                    val isHigh = numScore != null && isHighScore(numScore, state.rules)
                    val isConflict = row.scoreField in validation.gapConflictFields
                    val isOutOfRange = row.scoreField in validation.outOfRangeFields
                    val isMissing = row.scoreField in validation.missingFields
                    val badgeText = when {
                        isConflict -> "分差不足"
                        isOutOfRange -> "超出区间"
                        isHigh -> "${fmtRuleNum(state.rules.highThreshold)}+"
                        else -> null
                    }
                    val badgeColor = if (isConflict || isOutOfRange) errColor else iris.iris

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = CouiShape(16.dp, 2.5f),
                        color = iris.card,
                        border = if (isConflict || isOutOfRange) {
                            BorderStroke(1.dp, errColor.copy(alpha = 0.55f))
                        } else {
                            BorderStroke(0.75.dp, iris.hairline)
                        },
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(13.dp),
                            verticalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top,
                            ) {
                                Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "${row.index}. ${row.courseName}",
                                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                                        fontWeight = FontWeight.Bold,
                                        color = iris.ink,
                                    )
                                    val meta = listOf(row.teacherName, row.category, row.courseNo)
                                        .filter(String::isNotBlank)
                                        .joinToString(" · ")
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                                        color = iris.grey,
                                    )
                                }
                                if (badgeText != null) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(badgeColor.copy(alpha = 0.14f))
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                    ) {
                                        Text(
                                            text = badgeText,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                            fontWeight = FontWeight.Bold,
                                            color = badgeColor,
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                StepButton("-0.5") {
                                    evalHaptics.perform(HapticKind.TICK)
                                    onScoreChange(row.scoreField, clampEvaluationStep(rawScore, -0.5, state.rules))
                                }
                                Surface(
                                    modifier = Modifier.weight(1f).height(36.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    color = iris.chip,
                                    border = BorderStroke(
                                        width = 1.dp,
                                        color = if (isConflict || isOutOfRange) errColor else iris.hairline,
                                    ),
                                ) {
                                    Box(
                                        modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        BasicTextField(
                                            value = rawScore,
                                            onValueChange = { onScoreChange(row.scoreField, it) },
                                            singleLine = true,
                                            textStyle = MaterialTheme.typography.titleSmall.copy(
                                                fontSize = 15.sp,
                                                color = iris.ink,
                                                textAlign = TextAlign.Center,
                                                fontWeight = FontWeight.Bold,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            cursorBrush = SolidColor(iris.iris),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                            modifier = Modifier.fillMaxWidth(),
                                            decorationBox = { inner ->
                                                Box(contentAlignment = Alignment.Center) {
                                                    if (rawScore.isEmpty()) {
                                                        Text(
                                                            "${fmtRuleNum(state.rules.minScore)}-${fmtRuleNum(state.rules.maxScore)}",
                                                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 13.sp),
                                                            color = iris.grey,
                                                        )
                                                    }
                                                    inner()
                                                }
                                            },
                                        )
                                    }
                                }
                                StepButton("+0.5") {
                                    evalHaptics.perform(HapticKind.TICK)
                                    onScoreChange(row.scoreField, clampEvaluationStep(rawScore, 0.5, state.rules))
                                }
                            }

                            Surface(
                                modifier = Modifier.fillMaxWidth().height(34.dp),
                                shape = RoundedCornerShape(10.dp),
                                color = Color.Transparent,
                                border = BorderStroke(0.75.dp, iris.hairline),
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize().padding(horizontal = 10.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    val commentVal = comments[row.contentField].orEmpty()
                                    BasicTextField(
                                        value = commentVal,
                                        onValueChange = { next ->
                                            onCommentChange(row.contentField, next.take(row.maxCommentLength))
                                        },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = 12.5.sp,
                                            color = iris.ink,
                                        ),
                                        cursorBrush = SolidColor(iris.iris),
                                        modifier = Modifier.fillMaxWidth(),
                                        decorationBox = { inner ->
                                            Box {
                                                if (commentVal.isEmpty()) {
                                                    Text(
                                                        if (isMissing) "先填写分数，评语选填（最多${row.maxCommentLength}字）"
                                                        else "评语选填（最多${row.maxCommentLength}字）",
                                                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                                                        color = iris.grey,
                                                    )
                                                }
                                                inner()
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        }

        if (showSubmitBar) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(iris.ground.copy(alpha = 0.96f))
                    .navigationBarsPadding(),
            ) {
                HorizontalDivider(thickness = 0.6.dp, color = iris.hairline)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = IrisDimens.SidePadding, vertical = 10.dp),
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = CouiShape(18.dp, 2.5f),
                        color = iris.card,
                        border = BorderStroke(0.75.dp, iris.hairline),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = if (validation.valid) "全部规则已通过，可提交" else "尚有 ${validation.issues.size} 项待处理",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (validation.valid) okColor else iris.ink,
                                )
                                Text(
                                    text = "分数区间 ${validation.scoreRangeLabel} · ${formatEvalScore(state.rules.highThreshold)}+ 占 ${validation.highCount}/${validation.maxHighCount}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                    color = iris.grey,
                                )
                            }
                            LiquidButton(
                                text = if (state.submitting) "提交中…" else "确认提交评教",
                                onClick = onRequestSubmit,
                                enabled = validation.valid && !state.submitting,
                                height = 40.dp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RulePill(value: String, label: String, accent: Color, modifier: Modifier = Modifier) {
    val iris = IrisKeepsake.palette
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = 0.11f))
            .padding(horizontal = 8.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.ExtraBold,
            color = if (accent == iris.grey) iris.ink else accent,
            maxLines = 1,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = iris.slate,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ActionPill(text: String, onClick: () -> Unit) {
    val iris = IrisKeepsake.palette
    Surface(
        shape = CircleShape,
        color = iris.card,
        border = BorderStroke(0.75.dp, iris.hairline),
        modifier = Modifier
            .clip(CircleShape)
            .clickable { onClick() },
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
            fontWeight = FontWeight.Medium,
            color = iris.body,
        )
    }
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    val iris = IrisKeepsake.palette
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = iris.chip,
        border = BorderStroke(0.75.dp, iris.hairline),
        modifier = Modifier
            .height(36.dp)
            .width(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() },
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = iris.ink,
            )
        }
    }
}

@Composable
private fun ConfirmStatBox(label: String, value: String, modifier: Modifier = Modifier) {
    val iris = IrisKeepsake.palette
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(iris.ground)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp), color = iris.grey)
        Text(
            value,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp, fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = iris.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun EvaluationStateCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    title: String,
    message: String,
    primaryLabel: String,
    onPrimary: () -> Unit,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    val iris = IrisKeepsake.palette
    IrisCard(Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = accent, modifier = Modifier.size(24.dp))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = iris.ink,
                textAlign = TextAlign.Center,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = iris.grey,
                textAlign = TextAlign.Center,
                lineHeight = 19.sp,
            )
            Spacer(Modifier.height(2.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (secondaryLabel != null && onSecondary != null) {
                    LiquidButton(
                        text = secondaryLabel,
                        onClick = onSecondary,
                        primary = false,
                        height = 40.dp,
                        modifier = Modifier.weight(1f),
                    )
                }
                LiquidButton(
                    text = primaryLabel,
                    onClick = onPrimary,
                    primary = true,
                    height = 40.dp,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
