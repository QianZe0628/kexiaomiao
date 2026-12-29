package cn.edu.haust.campusassistant.feature.fitness

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.itos.coui.shape.CouiShape
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.IrisFocusWashCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.campusassistant.core.designsystem.LiquidGlassCard
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.core.designsystem.hapticOverscroll
import cn.edu.haust.campusassistant.core.fitness.CampusRunMode
import cn.edu.haust.campusassistant.core.fitness.FitnessCalcInput
import cn.edu.haust.campusassistant.core.fitness.FitnessGender
import cn.edu.haust.campusassistant.core.fitness.FitnessGradeGroup
import cn.edu.haust.campusassistant.core.fitness.FitnessItemScore
import cn.edu.haust.campusassistant.core.fitness.FitnessRecords
import cn.edu.haust.campusassistant.core.fitness.FitnessStandardCalculator
import cn.edu.haust.campusassistant.data.CampusZone
import cn.edu.haust.campusassistant.feature.profile.LocalProfileServices
import cn.edu.haust.campusassistant.feature.profile.ProfileDiagnosticLog
import cn.edu.haust.campusassistant.feature.schedule.SchoolLocalStorage
import java.time.Instant
import java.time.format.DateTimeFormatter

private val scoreTimestamp = DateTimeFormatter.ofPattern("M月d日 HH:mm").withZone(CampusZone)
private val decimalEntry = Regex("""-?\d*(?:\.\d*)?""")
private val scheduleRows = listOf(
    listOf("第一年度", "—", "大一上（室内外）", "大二评优评先"),
    listOf("第二年度", "大一下（室内外）", "大二上", "大三评优评先"),
    listOf("第三年度", "大二下（室内外）", "—", "大四评优评先"),
    listOf("第四年度", "大三下（室内）", "大四上（室外）", "毕业体测"),
)

@Composable
internal fun FitnessScreen(
    onBack: () -> Unit,
    diagnostics: ProfileDiagnosticLog? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val iris = IrisKeepsake.palette
    val store = remember(context) { SchoolLocalStorage.from(context) }
    val owner = store?.owner?.collectAsState()?.value
    var saved by remember(owner) {
        mutableStateOf(FitnessRecords.load(store, owner))
    }
    var portalUrl by remember(owner) { mutableStateOf<String?>(null) }
    var syncing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val diag = diagnostics ?: LocalProfileServices.current.diagnostics

    fun triggerSync() {
        if (syncing) return
        if (owner == null) {
            diag.recordNote("fitness", "sync skipped: owner=null")
            Toast.makeText(context, "请先在「我的」登录教务账号后再同步体测成绩", Toast.LENGTH_SHORT).show()
            return
        }
        syncing = true
        diag.recordNote("fitness", "sync start")
        scope.launch {
            val fetched = trySyncFitnessHttp { note -> diag.recordNote("fitness", note) }
            syncing = false
            if (!fetched.isNullOrEmpty()) {
                val merged = (fetched + saved?.records.orEmpty()).distinctBy { it.year }.sortedByDescending { it.year }
                val updated = FitnessRecords(System.currentTimeMillis(), merged)
                if (updated.save(store, owner)) saved = updated
                Toast.makeText(context, "已同步 ${fetched.size} 条体测记录", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "正在打开体测网自动抓取成绩…", Toast.LENGTH_SHORT).show()
                portalUrl = fitnessHome
            }
        }
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var gender by rememberSaveable { mutableIntStateOf(0) }
    var group by rememberSaveable { mutableIntStateOf(0) }
    var height by rememberSaveable { mutableStateOf("") }
    var weight by rememberSaveable { mutableStateOf("") }
    var vital by rememberSaveable { mutableStateOf("") }
    var run50 by rememberSaveable { mutableStateOf("") }
    var reach by rememberSaveable { mutableStateOf("") }
    var jump by rememberSaveable { mutableStateOf("") }
    var strength by rememberSaveable { mutableStateOf("") }
    var endurance by rememberSaveable { mutableStateOf("") }
    var modeIndex by rememberSaveable { mutableIntStateOf(1) }
    var runCount by rememberSaveable { mutableStateOf("") }
    var applyRun by rememberSaveable { mutableStateOf(true) }
    var y1 by rememberSaveable { mutableStateOf("") }
    var y2 by rememberSaveable { mutableStateOf("") }
    var y3 by rememberSaveable { mutableStateOf("") }
    var y4 by rememberSaveable { mutableStateOf("") }

    val mode = if (modeIndex == 0) CampusRunMode.FRESHMAN else CampusRunMode.REGULAR
    val bonus = FitnessStandardCalculator.calcCampusRunBonus(runCount.toIntOrNull() ?: 0, mode)
    val calc = FitnessStandardCalculator.calculate(
        FitnessCalcInput(
            gender = FitnessGender.entries[gender],
            gradeGroup = FitnessGradeGroup.entries[group],
            heightCm = height.toDoubleOrNull()?.let { if (it in 1.0..2.5) it * 100 else it },
            weightKg = weight.toDoubleOrNull(),
            vitalMl = vital.toDoubleOrNull(),
            run50Sec = run50.toDoubleOrNull(),
            sitReachCm = reach.toDoubleOrNull(),
            jumpCm = jump.toDoubleOrNull()?.let { if (it in 0.8..3.5) it * 100 else it },
            strengthReps = strength.toDoubleOrNull(),
            enduranceSec = FitnessStandardCalculator.parseEnduranceToSec(endurance),
            campusRunBonus = if (applyRun) bonus else 0,
        ),
    )
    val graduation = FitnessStandardCalculator.calcGraduationScore(y1.toDoubleOrNull(), y2.toDoubleOrNull(), y3.toDoubleOrNull(), y4.toDoubleOrNull())

    val lastUpdated = saved?.let { scoreTimestamp.format(Instant.ofEpochMilli(it.capturedAt)) }
    Box(modifier.fillMaxSize()) {
    LiquidDetailScaffold(
        title = "体质测试",
        subtitle = lastUpdated?.let { "本地成绩 · 更新于 $it" } ?: "成绩、国标与校园跑",
        onBack = onBack,
        modifier = Modifier.fillMaxSize(),
        actions = {
            if (owner != null) {
                LiquidCircleButton(onClick = ::triggerSync, contentDescription = "刷新体测成绩") {
                    Icon(Icons.Outlined.Refresh, null, Modifier.align(Alignment.Center).size(20.dp))
                }
            }
        },
        headerExtra = {
            LiquidSegmentedControl(
                items = listOf("体测成绩", "标准计算器", "校园跑与安排"),
                selectedIndex = tab,
                onSelect = { tab = it },
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "体质测试页面" },
            )
        },
    ) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().hapticOverscroll(),
            contentPadding = PaddingValues(
                start = IrisDimens.SidePadding,
                top = insets.calculateTopPadding() + 8.dp,
                end = IrisDimens.SidePadding,
                bottom = 20.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        item {
            LiquidGlassCard(Modifier.fillMaxWidth(), shape = CouiShape(20.dp, 2.5f)) {
                Row(
                    Modifier.fillMaxWidth().background(iris.irisTint).padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Outlined.Security, null, Modifier.size(19.dp), tint = iris.iris)
                    Text(
                        "体测成绩通过学校 WebVPN 直连，在本机解析和保存。退出账号后清除。",
                        style = MaterialTheme.typography.bodySmall,
                        color = iris.body,
                    )
                }
            }
        }
        if (tab == 0) {
            item {
                FitnessPanel("河南科技大学官方体测网") {
                    Text(
                        if (owner == null) "登录科小喵的教务账号后即可保存体测成绩。"
                        else "通过 WebVPN 打开体测网，登录后进入成绩页即可自动生成本地卡片。",
                        style = MaterialTheme.typography.bodySmall, color = iris.body,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidButton(
                            text = "打开体测网", onClick = { portalUrl = fitnessHome },
                            enabled = owner != null, modifier = Modifier.weight(1f),
                            leadingIcon = Icons.AutoMirrored.Outlined.OpenInNew, contentPadding = PaddingValues(horizontal = 8.dp),
                        )
                        LiquidButton(
                            text = if (syncing) "同步中…" else "同步成绩", onClick = ::triggerSync,
                            loading = syncing, enabled = owner != null && !syncing, modifier = Modifier.weight(1f), primary = false,
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        )
                    }
                }
            }
            val records = saved?.records.orEmpty()
            if (records.isEmpty()) item { FitnessPanel("暂未同步到本地体测卡片") { Text("进入官方成绩页完成首次读取。", color = iris.grey, style = MaterialTheme.typography.bodySmall) } }
            items(records, key = { it.year }) { FitnessScoreCard(it) }
        }
        if (tab == 1) {
            item {
                IrisFocusWashCard(Modifier.fillMaxWidth(), shape = CouiShape(20.dp, 2.5f)) {
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("预计体测总分", color = Color.White, style = MaterialTheme.typography.titleMedium)
                            val applied = if (applyRun) bonus else 0
                            Text("标准分 ${calc.standardScore} · 国标附加 +${(calc.bonusScore - applied).toInt()} · 校园跑 +$applied",
                                color = Color.White, style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"))
                            Text("2014 年国家学生体质健康标准 · 已填 ${calc.filledCount}/7 项",
                                color = Color.White.copy(alpha = .88f), style = MaterialTheme.typography.bodySmall)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            FitnessScoreRing(calc.totalScore.takeIf { calc.filledCount > 0 }, Color.White)
                            if (calc.filledCount > 0) {
                            Text(calc.level, color = Color.White, modifier = Modifier.clip(CircleShape)
                                    .background(Color.White.copy(alpha = .18f)).padding(horizontal = 10.dp, vertical = 3.dp),
                                    style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
            item {
                FitnessPanel("国家学生体质健康标准") {
                    LiquidSegmentedControl(FitnessGender.entries.map { it.label }, gender, { gender = it }, Modifier.fillMaxWidth())
                    LiquidSegmentedControl(FitnessGradeGroup.entries.map { it.label }, group, { group = it }, Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FitInput("身高（cm）", height, { height = it }, Modifier.weight(1f))
                        FitInput("体重（kg）", weight, { weight = it }, Modifier.weight(1f))
                    }
                    FitnessItemBadge(calc.items[0])
                    val inputs = listOf(
                        Triple("肺活量（ml）", vital, { value: String -> vital = value }),
                        Triple("50 米跑（秒）", run50, { value: String -> run50 = value }),
                        Triple("坐位体前屈（cm）", reach, { value: String -> reach = value }),
                        Triple("立定跳远（cm）", jump, { value: String -> jump = value }),
                        Triple(if (gender == 0) "引体向上（次）" else "仰卧起坐（次）", strength, { value: String -> strength = value }),
                        Triple(if (gender == 0) "1000 米跑" else "800 米跑", endurance, { value: String -> endurance = value }),
                    )
                    inputs.chunked(2).forEachIndexed { row, pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            pair.forEachIndexed { col, (label, value, change) ->
                                val index = row * 2 + col
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    FitInput(label, value, change, Modifier.fillMaxWidth(), if (index == 5) KeyboardType.Text else KeyboardType.Decimal,
                                        placeholder = if (index == 5) "如 3:55 或 235" else null)
                                    FitnessItemBadge(calc.items[index + 1])
                                }
                            }
                        }
                    }
                }
            }
        }
        if (tab < 2) item {
            FitnessPanel("毕业体测总分测算") {
                Text("前 3 年平均分 × 50% + 第 4 年成绩 × 50%", style = MaterialTheme.typography.bodySmall, color = iris.grey)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FitInput("第一年度", y1, { y1 = it }, Modifier.weight(1f))
                    FitInput("第二年度", y2, { y2 = it }, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FitInput("第三年度", y3, { y3 = it }, Modifier.weight(1f))
                    FitInput("第四年度", y4, { y4 = it }, Modifier.weight(1f))
                }
                Text(graduation?.let { "$it 分 · ${if (it >= 50) "达标" else "未达毕业线"}" } ?: "毕业线 ≥ 50 分",
                    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = iris.iris)
            }
        }
        if (tab != 0) item {
            FitnessPanel("河科大校园跑体测加分") {
                LiquidSegmentedControl(listOf("大一 · 学期", "大二至大四 · 年度"), modeIndex, { modeIndex = it }, Modifier.fillMaxWidth())
                val ranges = if (mode == CampusRunMode.FRESHMAN) listOf(50, 61, 71, 81, 91) else listOf(100, 121, 141, 161, 181)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FitInput("有效跑步次数", runCount, { runCount = it }, Modifier.weight(1f), KeyboardType.Number,
                        placeholder = "如 ${ranges[1] + 4}")
                    Column(
                        Modifier.clip(CouiShape(14.dp, 2.5f)).background(iris.hueTeal.copy(alpha = 0.12f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("预计加分", style = MaterialTheme.typography.labelSmall, color = iris.body)
                        Text("+$bonus 分", color = iris.ink, style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold)
                    }
                }
                Text(ranges.getOrNull(bonus)?.let { "再跑 ${it - (runCount.toIntOrNull() ?: 0)} 次可升至 +${bonus + 1} 分" } ?: "已达校园跑最高档 +5 分",
                    style = MaterialTheme.typography.bodySmall, color = iris.grey)
                ranges.forEachIndexed { index, first ->
                    val range = ranges.getOrNull(index + 1)?.let { "$first – ${it - 1} 次" } ?: "≥ $first 次"
                    val active = bonus == index + 1
                    Row(Modifier.fillMaxWidth().clip(CouiShape(12.dp, 2.5f)).background(if (active) iris.irisTint else iris.chipGround)
                        .padding(horizontal = 12.dp, vertical = 9.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(range, style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"), color = iris.body)
                        Text("+${index + 1} 分", style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            color = if (active) iris.iris else iris.ink, fontWeight = FontWeight.Bold)
                    }
                }
                LiquidChip(text = if (applyRun) "已计入估算总分 (+$bonus)" else "计入估算总分", selected = applyRun, onClick = { applyRun = !applyRun })
                Text("男生每次至少 2 公里，女生每次至少 1.5 公里。活动通常从开学至 12 月底，具体以体育老师通知为准。",
                    style = MaterialTheme.typography.bodySmall, color = iris.body)
                Text("校园跑在体育课成绩中占 12 分，体测占 16%。", style = MaterialTheme.typography.bodySmall, color = iris.body)
            }
        }
        if (tab == 2) {
            item {
                FitnessPanel("河科大体测年度安排") {
                    (listOf(listOf("年度", "3–6 月", "9–11 月", "用途")) + scheduleRows).forEachIndexed { index, columns ->
                        if (index > 0) HorizontalDivider(color = iris.hairline)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            columns.forEachIndexed { column, text ->
                                Text(text, Modifier.weight(if (column == 1 || column == 2) 1.16f else 1f),
                                    style = MaterialTheme.typography.labelMedium, color = if (column == 3 && index > 0) iris.iris else iris.body,
                                    fontWeight = if (column == 0 || index == 0) FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                    Text("大一下与大二上取各单项最好成绩，计为第二年度。", style = MaterialTheme.typography.bodySmall, color = iris.grey)
                }
            }
            item {
                FitnessPanel("评优、毕业与测试项目") {
                    Text("奖学金评定通常要求上一年度体测达到良好（≥ 80 分）。毕业体测总分须达到 50 分。", style = MaterialTheme.typography.bodySmall)
                    Text("室内为身高、体重、肺活量和坐位体前屈。室外为立定跳远、力量、50 米及耐力跑。", style = MaterialTheme.typography.bodySmall)
                    Text("因身体状况需申请免测或保健课的学生，以校医院、体育学院通知为准。", style = MaterialTheme.typography.bodySmall, color = iris.grey)
                }
            }
        }
        }
    }
    portalUrl?.let { url ->
        FitnessPortal(
            startUrl = url,
            diagnostics = diag,
            onCapture = { captured ->
                val merged = (captured + saved?.records.orEmpty()).distinctBy { it.year }.sortedByDescending { it.year }
                if (merged != saved?.records) {
                    val updated = FitnessRecords(System.currentTimeMillis(), merged)
                    if (updated.save(store, owner)) saved = updated
                }
            },
            onClose = { portalUrl = null },
        )
    }
    }
}

@Composable
private fun FitnessPanel(title: String, content: @Composable ColumnScope.() -> Unit) {
    IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(20.dp, 2.5f)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun FitnessItemBadge(item: FitnessItemScore) {
    val iris = IrisKeepsake.palette
    val score = item.score
    val detail = if (score == null) "权重 ${item.weightPct}%" else buildString {
        if (item.name.startsWith("BMI")) append(item.display + " · ")
        append("${score.toInt()} 分")
        if (item.bonus > 0) append(" +${item.bonus.toInt()}")
        append(" · " + when {
            score >= 90 -> "优秀"
            score >= 80 -> "良好"
            score >= 60 -> "及格"
            else -> "不及格"
        })
    }
    Text(detail, color = when {
        score == null -> iris.grey
        score < 60 -> iris.hueRose
        score >= 80 -> iris.hueTeal
        else -> iris.iris
    }, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun FitInput(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Decimal, placeholder: String? = null,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val iris = IrisKeepsake.palette
        Text(label, style = MaterialTheme.typography.labelMedium, color = iris.body)
        OutlinedTextField(value, {
        when (keyboardType) {
            KeyboardType.Number -> if (it.length <= 6 && it.all { char -> char in '0'..'9' }) onChange(it.trimStart('0').ifEmpty { if (it.isEmpty()) "" else "0" })
            KeyboardType.Decimal -> if (it.length <= 8 && decimalEntry.matches(it)) onChange(it)
            else -> if (it.length <= 12) onChange(it)
        }
        }, modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            placeholder = placeholder?.let { hint -> { Text(hint, maxLines = 1) } },
            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"), singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType), shape = CouiShape(14.dp, 2.5f))
    }
}
