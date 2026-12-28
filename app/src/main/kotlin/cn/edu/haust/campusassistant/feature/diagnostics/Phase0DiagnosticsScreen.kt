package cn.edu.haust.campusassistant.feature.diagnostics

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import cn.edu.haust.campusassistant.BuildConfig
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.network.CampusService
import cn.edu.haust.campusassistant.core.network.CredentialState
import cn.edu.haust.campusassistant.core.network.RedactedCredentialStatus
import cn.edu.haust.campusassistant.core.network.RouteMode
import cn.edu.haust.campusassistant.core.network.SchoolAuthWebViewDialog
import cn.edu.haust.campusassistant.core.push.PushSettings
import cn.edu.haust.campusassistant.data.CampusZone
import cn.edu.haust.scraper.model.ScraperRegistry
import com.itos.coui.shape.CouiShape
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val DiagnosticReportTitle = "科小喵脱敏诊断报告"
private val DiagnosticClock = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Phase0DiagnosticsScreen(
    modifier: Modifier = Modifier,
    viewModel: Phase0DiagnosticsViewModel = hiltViewModel(),
    headerInset: Dp? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val iris = IrisKeepsake.palette
    var copyStatus by remember { mutableStateOf<String?>(null) }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) {
        viewModel.refresh()
    }

    if (state.showAuthWebView) {
        val casUrl = remember { viewModel.router.resolveUrl(CampusService.CAS, "/cas/login", RouteMode.DIRECT) }
        SchoolAuthWebViewDialog(
            controller = viewModel.authWebViewController,
            startUrl = casUrl,
            onResult = viewModel::onAuthWebViewResult,
            isCompletionUrl = { url -> url.contains("i.haust.edu.cn") || url.contains("jwgl") },
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().then(if (headerInset == null) Modifier.statusBarsPadding() else Modifier),
        contentPadding = PaddingValues(
            start = 16.dp,
            top = (headerInset ?: 0.dp) + 16.dp,
            end = 16.dp,
            bottom = 20.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "report") {
            DiagnosticCard(
                title = "脱敏诊断报告",
                lines = listOf("包含构建环境、凭据可用性与推送状态，供排查问题时分享。"),
            ) {
                LiquidButton(
                    text = "复制脱敏诊断报告",
                    leadingIcon = Icons.Outlined.ContentCopy,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        val now = ZonedDateTime.now(CampusZone)
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        copyStatus = if (clipboard != null) {
                            val clip = ClipData.newPlainText(DiagnosticReportTitle, redactedReport(state, now))
                            clip.description.extras = PersistableBundle().apply {
                                putBoolean("android.content.extra.IS_SENSITIVE", true)
                            }
                            clipboard.setPrimaryClip(clip)
                            "已复制 · ${now.format(DiagnosticClock)}"
                        } else {
                            "系统剪贴板不可用"
                        }
                    },
                )
                copyStatus?.let {
                    Text(
                        it,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                        color = iris.iris,
                    )
                }
            }
        }

        item(key = "environment") {
            DiagnosticCard(title = "构建与环境基线", lines = environmentChecks())
        }

        item(key = "credentials") {
            val creds = state.credentials
            DiagnosticCard(
                title = "老版凭据无感继承",
                lines = listOf(
                    "教务记住密码（haust_school_credentials）：${formatCredStatus(creds?.school, showMaskedUsername = true)}",
                    "学习通 v2（haust_chaoxing_credentials_v2）：${formatCredStatus(creds?.chaoxingV2, showMaskedUsername = true)}",
                    "学习通 v1 回退（haust_chaoxing_credentials）：${formatCredStatus(creds?.chaoxingV1, showMaskedUsername = true)}",
                ),
            ) {
                LiquidChip(
                    text = "刷新自检状态",
                    selected = false,
                    leadingIcon = Icons.Outlined.Refresh,
                    onClick = viewModel::refresh,
                )
            }
        }

        item(key = "push") {
            val push = state.pushStatus
            DiagnosticCard(
                title = "原生推送与实况窗引擎",
                lines = pushChecks(state) + "最近操作：${state.lastActionMessage}",
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && push?.notificationPermissionGranted != true) {
                        LiquidButton(text = "申请通知权限", primary = false, onClick = {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        })
                    }
                    LiquidButton(text = "10 秒定时实测", primary = false, onClick = viewModel::scheduleDelayedAlarmTest)
                    LiquidButton(text = "启动实况预览", primary = false, onClick = viewModel::startLivePreview)
                    LiquidChip(
                        text = if (push?.hideFromRecents == true) "关闭隐藏最近任务" else "开启隐藏最近任务",
                        selected = push?.hideFromRecents == true,
                        onClick = viewModel::toggleHideFromRecents,
                    )
                    LiquidChip(text = "电池白名单", selected = false, onClick = { viewModel.openSettings(PushSettings.BATTERY) })
                    LiquidChip(text = "精确闹钟设置", selected = false, onClick = { viewModel.openSettings(PushSettings.EXACT_ALARM) })
                    LiquidChip(text = "勿扰权限设置", selected = false, onClick = { viewModel.openSettings(PushSettings.DND) })
                }
            }
        }

        item(key = "network") {
            DiagnosticCard(
                title = "校内网络与 AuthWebView 探针",
                lines = listOf(
                    "自动路由探测（教务处直连/WebVPN）：${state.httpProbeMessage}",
                    "按需 AuthWebView 状态：${state.authProbeMessage}",
                ),
            ) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LiquidButton(text = "探测校内路由", primary = false, onClick = viewModel::probeCampusNetwork)
                    LiquidChip(text = "打开 AuthWebView 探针", selected = false, onClick = viewModel::openAuthWebViewProbe)
                }
            }
        }
    }
}

private fun environmentChecks(): List<String> = listOf(
    "包名：${BuildConfig.APPLICATION_ID}",
    "版本：v${BuildConfig.VERSION_NAME} (versionCode ${BuildConfig.VERSION_CODE})",
    "系统：Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
    "架构：${Build.SUPPORTED_ABIS.joinToString()}",
    "正式签名模式：${if (BuildConfig.SIGNED_WITH_RELEASE_KEY) "已启用（可覆盖 v0.3.4）" else "Debug 签名"}",
    "Haze 硬件模糊：${if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) "支持 RenderEffect" else "半透明降级模式"}",
    "解析模块注册域：${ScraperRegistry.domains.size} 个",
)

private fun pushChecks(state: Phase0DiagnosticsUiState): List<String> {
    val push = state.pushStatus ?: return listOf("读取中…")
    val notifications = if (push.notificationsEnabled) "已开启" else "未开启"
    val permission = if (push.notificationPermissionGranted) "已授权" else "待申请"
    val alarms = if (push.exactAlarmsAllowed) "已授权" else "未授权"
    val battery = if (push.ignoringBatteryOptimizations) "已豁免" else "受限"
    val live = if (push.live.enabled) "开启" else "关闭"
    val promoted = if (push.live.promotedUpdatesAllowed) "允许" else "常规"
    val reminders = if (push.schedulesReadable) "${push.scheduledReminderCount} 条" else "读取失败"
    val digest = if (push.digestEnabled) "开启 (${push.digestTime})" else "关闭"
    val recents = if (push.hideFromRecents) "已开启" else "关闭"
    return listOf(
        "通知权限：$notifications（运行时授权：$permission）",
        "精确闹钟：$alarms · 电池白名单：$battery",
        "实况窗开关：$live（已排程课程 ${push.live.sessionCount} 节 · Android 16 实况权限：$promoted）",
        "普通提醒排程：$reminders · 午报：$digest",
        "隐藏最近任务卡片：$recents",
    )
}

private fun formatCredStatus(status: RedactedCredentialStatus?, showMaskedUsername: Boolean = false): String = when (status?.state) {
    null -> "读取中…"
    CredentialState.ABSENT -> "未保存"
    CredentialState.AVAILABLE -> if (showMaskedUsername) "已无感继承（${status.maskedUsername ?: "••••"}）" else "已无感继承"
    CredentialState.UNREADABLE -> "密文存在但密钥不可用"
}

private fun redactedReport(state: Phase0DiagnosticsUiState, createdAt: ZonedDateTime): String = buildString {
    // Export an allowlist. Probe messages may contain raw exceptions, URLs or server details.
    appendLine(DiagnosticReportTitle)
    appendLine("生成时间：${createdAt.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)}")
    appendLine()
    environmentChecks().forEach { appendLine(it) }
    appendLine()
    appendLine("教务记住密码：${formatCredStatus(state.credentials?.school)}")
    appendLine("学习通 v2：${formatCredStatus(state.credentials?.chaoxingV2)}")
    appendLine("学习通 v1 回退：${formatCredStatus(state.credentials?.chaoxingV1)}")
    appendLine()
    pushChecks(state).forEach { appendLine(it) }
}

@Composable
private fun DiagnosticCard(
    title: String,
    lines: List<String>,
    actions: (@Composable () -> Unit)? = null,
) {
    val iris = IrisKeepsake.palette
    IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(20.dp, 2.5f)) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                lines.forEach { line ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("•", color = iris.iris, style = MaterialTheme.typography.bodySmall)
                        Text(
                            text = line,
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = iris.body,
                        )
                    }
                }
            }
            actions?.invoke()
        }
    }
}
