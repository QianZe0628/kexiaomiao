package cn.edu.haust.campusassistant.feature.food

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidGlassCard
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import androidx.compose.ui.Alignment
import cn.edu.haust.scraper.campusmap.MapCampusId
import com.itos.coui.shape.CouiShape
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FoodSubmissionSheet(
    defaultCampus: MapCampusId = MapCampusId.XIYUAN,
    onClose: () -> Unit,
    onStore: suspend (FoodSpot) -> Unit,
    onDone: (String) -> Unit,
) {
    val iris = IrisKeepsake.palette
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val id = rememberSaveable { "custom-${UUID.randomUUID()}" }
    val defaultCanteenArea = if (defaultCampus == MapCampusId.XIYUAN) "西苑食堂" else canteenAreas.first()
    var localOnly by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("canteen") }
    var area by rememberSaveable { mutableStateOf(defaultCanteenArea) }
    var price by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var menu by rememberSaveable { mutableStateOf("") }
    var spicy by rememberSaveable { mutableStateOf("optional") }
    var nickname by rememberSaveable { mutableStateOf("") }
    var avatar by rememberSaveable { mutableStateOf(foodAvatars.first()) }
    var photo by remember { mutableStateOf<String?>(null) }
    var preparingPhoto by remember { mutableStateOf(false) }
    var publishing by remember { mutableStateOf(false) }
    var status by rememberSaveable { mutableStateOf("") }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            preparingPhoto = true
            scope.launch {
                photo = prepareFoodPhoto(context.contentResolver, uri)
                status = if (photo == null) "图片无法读取，请换一张照片。" else ""
                preparingPhoto = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!publishing) onClose() },
        shape = CouiShape(IrisDimens.RadiusSheet, 2.5f),
        containerColor = iris.card,
        contentColor = iris.ink,
        dragHandle = {
            Box(
                Modifier.padding(top = 12.dp, bottom = 16.dp)
                    .size(32.dp, 4.dp).background(iris.outline, CircleShape),
            )
        },
        modifier = Modifier.imePadding(),
    ) {
        LazyColumn(contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("分享校园美食", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    LiquidSegmentedControl(
                        items = listOf("我要投稿", "本机私藏"),
                        selectedIndex = if (localOnly) 1 else 0,
                        onSelect = { if (!publishing) { localOnly = it == 1; status = "" } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        if (localOnly) "将窗口加入本机的抽签和榜单。"
                        else "投稿审核通过后会公开展示。署名请用昵称，勿填姓名、学号、联系方式或上传含个人信息的照片。",
                        style = MaterialTheme.typography.bodySmall, color = iris.body,
                    )
                }
            }
            item { FoodField(name, { name = it.take(80) }, "菜名、店名或窗口名", publishing) }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    FoodChoices("美食分类", foodCategories, category, publishing) { key ->
                        if (category != key) {
                            category = key
                            area = if (key == "canteen") defaultCanteenArea else ""
                        }
                    }
                    if (category == "canteen") {
                        FoodChoices("食堂", canteenAreas.associateWith { it }, area, publishing) { area = it }
                    } else {
                        FoodField(area, { area = it.take(100) }, "区域 / 地址", publishing)
                    }
                }
            }
            item { FoodField(price, { price = it.take(32) }, "参考价格（可选）", publishing) }
            item { FoodField(menu, { menu = it.take(200) }, "菜单（可选，用逗号分隔）", publishing) }
            item { FoodField(note, { note = it.take(300) }, "推荐理由 / 备注（可选）", publishing, singleLine = false) }
            item {
                FoodChoices("辣度", mapOf("mild" to "不辣", "optional" to "可选辣度", "spicy" to "偏辣"), spicy, publishing) {
                    spicy = it
                }
            }
            item {
                LiquidGlassCard(Modifier.fillMaxWidth(), shape = CouiShape(20.dp, 2.5f)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("美食照片（可选）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                        photo?.let {
                            FoodPhoto(it, "投稿照片", Modifier.fillMaxWidth().height(128.dp).clip(CouiShape(14.dp, 2.5f)))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            LiquidButton(
                                text = if (preparingPhoto) "正在处理照片…" else if (photo == null) "选择照片" else "更换照片",
                                onClick = { pickPhoto.launch("image/*") }, enabled = !publishing, loading = preparingPhoto,
                                primary = false, leadingIcon = Icons.Outlined.AddPhotoAlternate,
                            )
                            if (photo != null) LiquidButton(
                                text = "移除", onClick = { photo = null }, enabled = !publishing && !preparingPhoto,
                                primary = false, contentPadding = PaddingValues(horizontal = 12.dp),
                            )
                        }
                    }
                }
            }
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    FoodField(nickname, { nickname = it.take(24) }, "贡献者昵称（可选）", publishing)
                    FoodChoices("头像", foodAvatars.associateWith { it }, avatar, publishing) {
                        avatar = it
                    }
                }
            }
            item {
                if (status.isNotBlank()) Text(status, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LiquidButton(text = "取消", onClick = onClose, enabled = !publishing, primary = false, modifier = Modifier.weight(1f))
                LiquidButton(
                    text = if (publishing) "正在处理…" else if (localOnly) "保存到私藏" else "提交审核",
                    modifier = Modifier.weight(1f), enabled = !preparingPhoto, loading = publishing,
                    onClick = {
                        if (name.isBlank()) {
                            status = "请填写菜名、店名或窗口名。"
                        } else {
                            status = ""
                            publishing = true
                            val areaClean = area.trim()
                            val inferredCampus = when {
                                "西苑" in areaClean || "北苑" in areaClean || "南院" in areaClean || "涧西" in areaClean -> "xiyuan"
                                "开元" in areaClean || "嘉园" in areaClean || "菁园" in areaClean || "乾园" in areaClean -> "kaiyuan"
                                category == "canteen" -> defaultCampus.id
                                else -> ""
                            }
                            val dish = FoodSpot(
                                id, name.trim(), areaClean.ifBlank { foodCategories.getValue(category) }, category,
                                priceHint = price.trim(), note = note.trim(), address = areaClean, spicy = spicy,
                                menu = menu.split(',', '，', '、', '\n').map(String::trim).filter(String::isNotBlank).take(12),
                                photos = listOfNotNull(photo), contributor = nickname.trim(), avatar = avatar,
                                campus = inferredCampus,
                            )
                            scope.launch {
                                try {
                                    onStore(dish)
                                    if (localOnly) onDone("已将「${dish.name}」存入本机私藏")
                                    else {
                                        val result = submitFood(dish)
                                        if (result.ok) onDone(result.message)
                                        else status = "${result.message} 已保存到本机私藏。"
                                    }
                                } finally {
                                    publishing = false
                                }
                            }
                        }
                    },
                )
                }
            }
        }
    }
}

@Composable
private fun FoodField(value: String, change: (String) -> Unit, label: String, busy: Boolean, singleLine: Boolean = true) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = IrisKeepsake.palette.body)
        OutlinedTextField(
            value = value, onValueChange = change,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
            enabled = !busy, singleLine = singleLine, minLines = if (singleLine) 1 else 2,
            shape = CouiShape(14.dp, 2.5f),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FoodChoices(
    label: String,
    options: Map<String, String>,
    selected: String,
    busy: Boolean,
    onSelect: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = IrisKeepsake.palette.body)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (value, text) ->
                LiquidChip(text = text, selected = selected == value, onClick = { if (!busy) onSelect(value) })
            }
        }
    }
}

