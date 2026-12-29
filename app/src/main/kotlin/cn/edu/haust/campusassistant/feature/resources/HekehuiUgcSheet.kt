package cn.edu.haust.campusassistant.feature.resources

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import cn.edu.haust.campusassistant.core.designsystem.IrisIconAction
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.IrisPanelTransition
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.data.HekehuiUgcReceipt
import cn.edu.haust.campusassistant.data.HekehuiUgcSubmission
import cn.edu.haust.campusassistant.data.LocalUgcRecord
import cn.edu.haust.scraper.resources.HekehuiParser
import cn.edu.haust.scraper.resources.ResourceItem
import com.itos.coui.shape.CouiShape
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.encodeToJsonElement

private val materialTypes = listOf("期末复习", "刷题码", "课程笔记", "重点整理", "历年真题", "习题解答", "课程课件")
private val shareLink = Regex("""https?://[^\s]+""", RegexOption.IGNORE_CASE)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HekehuiUgcSheet(
    requestCourse: String?,
    savedContributor: String = "",
    mySubmissions: List<LocalUgcRecord> = emptyList(),
    onSubmit: suspend (HekehuiUgcSubmission) -> Result<HekehuiUgcReceipt>,
    onEditPublished: suspend (resourceId: String, editToken: String, title: String, summary: String, contributor: String, aliases: List<String>) -> Result<ResourceItem?> = { _, _, _, _, _, _ ->
        Result.failure(IllegalStateException("编辑服务暂不可用"))
    },
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val iris = IrisKeepsake.palette
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val defaultTerm = remember {
        val now = LocalDate.now(ZoneId.of("Asia/Shanghai"))
        val year = now.year
        if (now.monthValue >= 8) "$year-${year + 1}-1" else "${year - 1}-$year-2"
    }
    var request by rememberSaveable { mutableStateOf(requestCourse != null) }
    var course by rememberSaveable { mutableStateOf(requestCourse.orEmpty()) }
    var courseCode by rememberSaveable { mutableStateOf("") }
    var discipline by rememberSaveable { mutableStateOf(HekehuiParser.STUDY_DISCIPLINES.first()) }
    var term by rememberSaveable { mutableStateOf(defaultTerm) }
    var type by rememberSaveable { mutableStateOf(materialTypes.first()) }
    var title by rememberSaveable { mutableStateOf("") }
    var link by rememberSaveable { mutableStateOf("") }
    var extractCode by rememberSaveable { mutableStateOf("") }
    var contributor by rememberSaveable { mutableStateOf(savedContributor) }
    var aliases by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }
    var agreed by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }
    var showRecords by rememberSaveable { mutableStateOf(false) }
    var editingRecord by remember { mutableStateOf<LocalUgcRecord?>(null) }

    fun validatedPayload(): HekehuiUgcSubmission? {
        val cleanCourse = course.trim()
        val cleanLink = link.trim()
        error = when {
            cleanCourse.isEmpty() -> "请填写课程名称"
            !agreed -> "请先确认版权与禁传合规声明"
            !request && cleanLink.isEmpty() -> "请填写网盘分享链接"
            !request && !shareLink.containsMatchIn(cleanLink) ->
                "分享链接格式无效，请粘贴完整的 http:// 或 https:// 链接"
            else -> null
        }
        if (error != null) return null
        return HekehuiUgcSubmission(
            kind = if (request) "request" else "submit",
            course = cleanCourse,
            courseCode = courseCode.trim().ifEmpty { null },
            discipline = discipline,
            termYear = term.trim().ifEmpty { defaultTerm },
            materialType = type,
            title = title.trim().ifEmpty { "$cleanCourse $type" },
            resourceLink = cleanLink.takeIf { !request },
            extractCode = extractCode.trim().takeIf { !request && it.isNotEmpty() },
            aliases = aliases.split('|', ',', '，', '、').map(String::trim).filter(String::isNotEmpty)
                .takeIf { it.isNotEmpty() },
            summary = notes.trim().ifEmpty { null },
            contributor = contributor.trim().ifEmpty { null },
        )
    }

    ModalBottomSheet(
        onDismissRequest = { if (!submitting) onDismiss() },
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true,
            confirmValueChange = { !submitting || it != SheetValue.Hidden },
        ),
        shape = CouiShape(28.dp, 2.5f),
        containerColor = iris.card,
        contentColor = iris.ink,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().imePadding().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (request) "求复习资料" else "投稿资料",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                )
                IrisIconAction(onDismiss, enabled = !submitting) {
                    Icon(Icons.Outlined.Close, "关闭投稿", Modifier.size(20.dp), tint = iris.ink)
                }
            }
            LiquidSegmentedControl(
                items = listOf("贡献资料", "求资料"),
                selectedIndex = if (request) 1 else 0,
                onSelect = { if (!submitting) { request = it == 1; error = null; agreed = false } },
                modifier = Modifier.fillMaxWidth(),
            )
            Column(
                Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (mySubmissions.isNotEmpty()) {
                    LiquidChip(
                        text = if (showRecords) "收起投稿记录 (${mySubmissions.size})" else "我的投稿记录 (${mySubmissions.size})",
                        selected = showRecords,
                        onClick = { showRecords = !showRecords },
                    )
                    IrisPanelTransition(visible = showRecords) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            mySubmissions.forEach { rec ->
                                Surface(
                                    shape = CouiShape(14.dp, 2.5f),
                                    color = iris.ground,
                                    border = BorderStroke(0.5.dp, iris.hairline),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(rec.title.ifBlank { rec.course }, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = iris.ink)
                                            Text(
                                                listOf(rec.course, rec.materialType, if (rec.status == "published") "已上架" else "待审核")
                                                    .filter(String::isNotBlank).joinToString(" · "),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = iris.grey,
                                            )
                                        }
                                        if (rec.resourceId.isNotBlank() && rec.editToken.isNotBlank()) {
                                            LiquidChip(
                                                text = "编辑",
                                                selected = false,
                                                onClick = { editingRecord = rec },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                UgcField("课程名称", course, { course = it }, !submitting)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UgcField("课程代码", courseCode, { courseCode = it }, !submitting, Modifier.weight(1f))
                    UgcField("学期", term, { term = it }, !submitting, Modifier.weight(1f))
                }
                Text("学科分类", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HekehuiParser.STUDY_DISCIPLINES.forEach { label ->
                        LiquidChip(label, discipline == label, { if (!submitting) discipline = label })
                    }
                }
                Text("资料类型", style = MaterialTheme.typography.labelLarge)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    materialTypes.forEach { label ->
                        LiquidChip(label, type == label, { if (!submitting) type = label })
                    }
                }
                UgcField("资料标题", title, { title = it }, !submitting)
                if (!request) {
                    UgcField("网盘分享链接", link, { link = it }, !submitting, keyboardType = KeyboardType.Uri)
                    UgcField("提取码（可选）", extractCode, { extractCode = it }, !submitting)
                }
                UgcField("贡献者署名（留空匿名）", contributor, { contributor = it }, !submitting)
                UgcField("课程别名（逗号分隔）", aliases, { aliases = it }, !submitting)
                UgcField("简介 / 备注（可选）", notes, { notes = it }, !submitting, singleLine = false)
                Row(
                    Modifier.fillMaxWidth().toggleable(
                        value = agreed,
                        enabled = !submitting,
                        role = Role.Checkbox,
                        onValueChange = { agreed = it },
                    ).padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = agreed,
                        onCheckedChange = null,
                        enabled = !submitting,
                        colors = CheckboxDefaults.colors(checkedColor = iris.iris),
                    )
                    Text(
                        "我确认内容为本人整理笔记或合规分享资料，不含整本侵权教材扫描件、考试泄题或涉密信息。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            error?.let { Text(it, color = iris.hueRose, style = MaterialTheme.typography.bodySmall) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiquidButton(
                    text = "复制发群审核",
                    onClick = copy@{
                        val payload = validatedPayload() ?: return@copy
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        if (clipboard == null) {
                            error = "无法访问系统剪贴板"
                        } else {
                            val clip = ClipData.newPlainText("河科汇", payload.reviewText())
                            if (!payload.extractCode.isNullOrEmpty()) {
                                clip.description.extras = PersistableBundle().apply {
                                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                                }
                            }
                            clipboard.setPrimaryClip(clip)
                            onMessage("已复制，可粘贴到群内提交审核")
                        }
                    },
                    modifier = Modifier.weight(1f),
                    primary = false,
                    enabled = !submitting,
                    contentPadding = PaddingValues(horizontal = 4.dp),
                )
                LiquidButton(
                    text = if (request) "提交求资料" else "提交审核",
                    onClick = submit@{
                        val payload = validatedPayload() ?: return@submit
                        submitting = true
                        scope.launch {
                            try {
                                onSubmit(payload).onSuccess { receipt ->
                                    if (receipt.status == "rejected") {
                                        error = receipt.reason?.takeIf(String::isNotBlank) ?: "投稿未通过审核"
                                    } else {
                                        onMessage(if (receipt.status == "published") "资料已上架" else "已提交，等待审核")
                                        onDismiss()
                                    }
                            }.onFailure { error = "提交失败，请重试或复制发群审核" }
                            } finally {
                                submitting = false
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    enabled = !submitting,
                    loading = submitting,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                )
            }
        }
    }

    editingRecord?.let { rec ->
        var editTitle by remember(rec.submissionId) { mutableStateOf(rec.title) }
        var editContributor by remember(rec.submissionId) { mutableStateOf(rec.contributor) }
        var editAliases by remember(rec.submissionId) { mutableStateOf(rec.aliases.joinToString(", ")) }
        var editSummary by remember(rec.submissionId) { mutableStateOf(rec.summary) }
        var editBusy by remember(rec.submissionId) { mutableStateOf(false) }
        var editErr by remember(rec.submissionId) { mutableStateOf<String?>(null) }
        Dialog(onDismissRequest = { if (!editBusy) editingRecord = null }) {
            Surface(
                shape = CouiShape(24.dp, 2.5f),
                color = iris.card,
                border = BorderStroke(0.5.dp, iris.outline),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("编辑资料", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = iris.ink)
                    UgcField("资料标题", editTitle, { editTitle = it }, !editBusy)
                    UgcField("贡献者署名（留空匿名）", editContributor, { editContributor = it }, !editBusy)
                    UgcField("课程别名（逗号分隔）", editAliases, { editAliases = it }, !editBusy)
                    UgcField("简介 / 备注", editSummary, { editSummary = it }, !editBusy, singleLine = false)
                    editErr?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LiquidButton("取消", { editingRecord = null }, Modifier.weight(1f), primary = false, enabled = !editBusy)
                        LiquidButton(
                            text = if (editBusy) "保存中…" else "保存修改",
                            onClick = {
                                if (editTitle.trim().isEmpty()) {
                                    editErr = "标题不能为空"
                                    return@LiquidButton
                                }
                                editBusy = true
                                editErr = null
                                scope.launch {
                                    try {
                                        val aliasList = editAliases.split('|', ',', '，', '、').map(String::trim).filter(String::isNotEmpty)
                                        onEditPublished(rec.resourceId, rec.editToken, editTitle.trim(), editSummary.trim(), editContributor.trim(), aliasList)
                                            .onSuccess {
                                                onMessage("资料信息已更新")
                                                editingRecord = null
                                            }
                                            .onFailure { editErr = "保存失败，请稍后重试" }
                                    } finally {
                                        editBusy = false
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                            enabled = !editBusy,
                            loading = editBusy,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UgcField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
) {
    val iris = IrisKeepsake.palette
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(label) },
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 2,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        shape = CouiShape(12.dp, 2.5f),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = iris.iris, unfocusedBorderColor = iris.outline),
    )
}

private fun HekehuiUgcSubmission.reviewText(): String {
    val heading = if (kind == "request") "缺课求资料" else "UGC 复习资料投稿"
    val name = contributor ?: "热心同学"
    val source = resourceLink?.let { it + (extractCode?.let { code -> "（提取码：$code）" } ?: "") }
        ?: "（暂无链接 / 求资料登记）"
    val json = Json { prettyPrint = true }
    val fields = (json.encodeToJsonElement(this) as JsonObject).toMutableMap()
    fields["contributor"] = JsonPrimitive(name)
    fields["sourceType"] = JsonPrimitive("ugc")
    return buildString {
        appendLine("【河科汇 · $heading】")
        appendLine("课程名称：$course" + (courseCode?.let { " ($it)" } ?: ""))
        appendLine("学科分类：$discipline")
        appendLine("学期/年份：$termYear")
        appendLine("资料类型：$materialType")
        appendLine("资料标题：$title")
        appendLine("资料来源：$source")
        appendLine("贡献者署名：" + (contributor ?: "热心同学（匿名）"))
        summary?.let { appendLine("简介备注：$it") }
        appendLine()
        appendLine("```json")
        appendLine(json.encodeToString(JsonObject(fields)))
        append("```")
    }
}
