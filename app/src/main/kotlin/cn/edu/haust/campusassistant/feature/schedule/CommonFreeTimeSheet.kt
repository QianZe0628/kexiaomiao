package cn.edu.haust.campusassistant.feature.schedule

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.edu.haust.campusassistant.core.designsystem.HapticKind
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LocalIsDarkTheme
import cn.edu.haust.campusassistant.core.designsystem.WinterCircleIconButton
import cn.edu.haust.campusassistant.core.designsystem.WinterFilterPill
import cn.edu.haust.campusassistant.core.designsystem.rememberNativeHaptics
import cn.edu.haust.campusassistant.core.designsystem.rememberWinterColors
import cn.edu.haust.scraper.eams.CourseItem
import com.itos.coui.shape.CouiShape

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun CommonFreeTimeSheet(
    courses: List<CourseItem>,
    week: Int,
    includeWeekendDefault: Boolean = true,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val iris = IrisKeepsake.palette
    val colors = rememberWinterColors()
    val dark = LocalIsDarkTheme.current
    val haptics = rememberNativeHaptics()

    val myBusyBits = remember(courses, week) { FreeSlotMatcher.buildBusyMask(courses, week) }
    val myCode = remember(courses, week) { FreeSlotMatcher.encodeWeekMask(courses, week) }
    var friends by remember { mutableStateOf<List<DecodedScheduleMask>>(emptyList()) }
    var pasteInput by rememberSaveable { mutableStateOf("") }
    var friendLabel by rememberSaveable { mutableStateOf("") }
    var parseError by remember { mutableStateOf<String?>(null) }
    var includeWeekend by rememberSaveable { mutableStateOf(includeWeekendDefault) }

    val commonResult = remember(myBusyBits, friends, includeWeekend) {
        FreeSlotMatcher.computeCommonFree(
            masks = listOf(myBusyBits) + friends.map { it.busyBits },
            includeWeekend = includeWeekend,
        )
    }

    fun copyMyCode() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(
            ClipData.newPlainText("科小喵第${week}周空闲码", "我第 $week 周的科小喵脱敏空闲码：$myCode"),
        )
        haptics.perform(HapticKind.CONFIRM)
        Toast.makeText(context, "已复制第 $week 周脱敏空闲码，发给好友即可拼课表", Toast.LENGTH_SHORT).show()
    }

    fun addFriendCode() {
        parseError = null
        val fallbackName = "好友 ${friends.size + 1}"
        val decoded = FreeSlotMatcher.decodeWeekMask(pasteInput, friendLabel.ifBlank { fallbackName })
        if (decoded == null) {
            haptics.perform(HapticKind.REJECT)
            parseError = "未识别到有效的科小喵空闲码（形如 KXM1-W18-...），可直接粘贴好友整条微信消息。"
            return
        }
        if (friends.size >= 7) {
            parseError = "最多同时对比 8 人（含自己），可先移除一位好友再添加。"
            return
        }
        val adjusted = if (friends.any { it.code == decoded.code && it.label == decoded.label }) {
            decoded.copy(label = "${decoded.label}#${friends.size + 1}")
        } else decoded
        friends = friends + adjusted
        pasteInput = ""
        friendLabel = ""
        haptics.perform(HapticKind.CONFIRM)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (dark) Color(0xFF11192A) else iris.ground,
        contentColor = iris.ink,
        shape = CouiShape(26.dp, 2.5f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "本地拼课表 · 第 $week 周",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = iris.ink,
                    )
                    Text(
                        text = "约饭 / 社团开会 / 自习一键查全员共同空闲",
                        style = MaterialTheme.typography.labelSmall,
                        color = iris.grey,
                    )
                }
                WinterCircleIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "关闭",
                    onClick = onDismiss,
                    size = 34.dp,
                )
            }

            // 隐私承诺与我的脱敏空闲码
            IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(18.dp, 2.5f)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.Shield, null, tint = colors.mint, modifier = Modifier.size(15.dp))
                        Text(
                            text = "零云端 · 仅编码 7×12 忙闲位图，绝不含学号/课名/教室",
                            style = MaterialTheme.typography.labelSmall,
                            color = iris.grey,
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (dark) Color(0xFF1A253E) else iris.ground)
                            .clickable(role = Role.Button, onClick = ::copyMyCode)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "我的第 $week 周空闲码",
                                style = MaterialTheme.typography.labelSmall,
                                color = iris.grey,
                            )
                            Text(
                                text = myCode,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                fontWeight = FontWeight.Bold,
                                color = iris.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = colors.blue.copy(alpha = 0.14f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Outlined.ContentCopy, null, tint = colors.blue, modifier = Modifier.size(14.dp))
                                Text("复制", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = colors.blue)
                            }
                        }
                    }
                }
            }

            // 添加好友空闲码
            IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(18.dp, 2.5f)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "添加好友空闲码（当前共 ${commonResult.participantCount} 人参与）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = iris.ink,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (dark) Color(0xFF1A253E) else iris.ground,
                            border = BorderStroke(0.75.dp, iris.hairline),
                            modifier = Modifier.weight(0.36f).height(42.dp),
                        ) {
                            Box(Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                                BasicTextField(
                                    value = friendLabel,
                                    onValueChange = { friendLabel = it.take(10) },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(color = iris.ink),
                                    cursorBrush = SolidColor(iris.iris),
                                    decorationBox = { inner ->
                                        if (friendLabel.isEmpty()) Text("昵称（选填）", style = MaterialTheme.typography.bodySmall, color = iris.grey)
                                        inner()
                                    },
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (dark) Color(0xFF1A253E) else iris.ground,
                            border = BorderStroke(0.75.dp, iris.hairline),
                            modifier = Modifier.weight(0.64f).height(42.dp),
                        ) {
                            Box(Modifier.padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
                                BasicTextField(
                                    value = pasteInput,
                                    onValueChange = { pasteInput = it; parseError = null },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(color = iris.ink),
                                    cursorBrush = SolidColor(iris.iris),
                                    decorationBox = { inner ->
                                        if (pasteInput.isEmpty()) Text("粘贴好友的 KXM1-... 空闲码", style = MaterialTheme.typography.bodySmall, color = iris.grey)
                                        inner()
                                    },
                                )
                            }
                        }
                    }
                    parseError?.let { err ->
                        Text(err, style = MaterialTheme.typography.labelSmall, color = colors.coral)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        LiquidButton(
                            text = "加入对比",
                            onClick = ::addFriendCode,
                            enabled = pasteInput.isNotBlank(),
                            height = 38.dp,
                            modifier = Modifier.weight(1f),
                        )
                        WinterFilterPill(
                            label = if (includeWeekend) "含周末" else "仅工作日",
                            selected = !includeWeekend,
                            onClick = { includeWeekend = !includeWeekend },
                        )
                    }
                    if (friends.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            WinterFilterPill(label = "我 · 第${week}周", selected = true, onClick = {})
                            friends.forEachIndexed { idx, friend ->
                                val diffWeek = if (friend.week != week) "(第${friend.week}周)" else ""
                                WinterFilterPill(
                                    label = "${friend.label}$diffWeek ×",
                                    selected = false,
                                    onClick = {
                                        friends = friends.filterIndexed { i, _ -> i != idx }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // 共同空闲可视化热力网格
            IrisCard(Modifier.fillMaxWidth(), shape = CouiShape(18.dp, 2.5f)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = if (friends.isEmpty()) "我的本周空闲分布" else "${commonResult.participantCount} 人共同空闲分布",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = iris.ink,
                        )
                        Text(
                            text = "绿格 = 全员空闲",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.mint,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    val days = if (includeWeekend) 7 else 5
                    val dayHeaders = listOf("一", "二", "三", "四", "五", "六", "日").take(days)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(Modifier.size(width = 22.dp, height = 18.dp))
                        dayHeaders.forEach { d ->
                            Text(
                                text = d,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.labelSmall,
                                color = iris.grey,
                                textAlign = TextAlign.Center,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        for (period in 1..12) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = period.toString(),
                                    modifier = Modifier.size(width = 22.dp, height = 15.dp),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, fontFeatureSettings = "tnum"),
                                    color = iris.grey,
                                    textAlign = TextAlign.Center,
                                )
                                for (day in 1..days) {
                                    val allFree = commonResult.isAllFree(day, period)
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(14.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(
                                                if (allFree) colors.mint.copy(alpha = if (dark) 0.52f else 0.42f)
                                                else if (dark) Color(0xFF1F2B44) else iris.chip,
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 推荐连续共同空档汇总
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "推荐连堂共同空闲（≥2 节）",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = iris.ink,
                )
                if (commonResult.blocks.isEmpty()) {
                    IrisCard(Modifier.fillMaxWidth()) {
                        Text(
                            text = "当前参与者在本周暂无连续 2 节以上的共同空档，可尝试勾选「含周末」查看。",
                            modifier = Modifier.padding(14.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = iris.grey,
                        )
                    }
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        commonResult.blocks.take(16).forEach { block ->
                            Surface(
                                shape = RoundedCornerShape(11.dp),
                                color = colors.mint.copy(alpha = 0.14f),
                                border = BorderStroke(0.6.dp, colors.mint.copy(alpha = 0.32f)),
                            ) {
                                Text(
                                    text = block.summary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (dark) colors.mint else Color(0xFF13795B),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
