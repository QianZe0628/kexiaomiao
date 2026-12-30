package cn.edu.haust.campusassistant.feature.mentors

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.MailOutline
import androidx.compose.material.icons.outlined.PersonSearch
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.edu.haust.campusassistant.core.designsystem.IrisCard
import cn.edu.haust.campusassistant.core.designsystem.IrisDimens
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidChip
import cn.edu.haust.campusassistant.core.designsystem.LiquidCircleButton
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.campusassistant.core.designsystem.LiquidPill
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.core.designsystem.WinterFilterPill
import cn.edu.haust.campusassistant.core.designsystem.WinterPanel
import cn.edu.haust.campusassistant.core.designsystem.WinterSearchBar
import cn.edu.haust.campusassistant.core.designsystem.hapticOverscroll
import com.itos.coui.shape.CouiShape

@Composable
fun MentorsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var loadedMeta by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    LiquidDetailScaffold(
        title = "导师查询",
        subtitle = loadedMeta?.let { "${it.first} 学院 · ${it.second} 位离线导师" } ?: "离线全校导师名录",
        onBack = onBack,
        modifier = modifier,
    ) { insets ->
        MentorsEmbeddedContent(
            bottomPadding = insets.calculateBottomPadding() + 20.dp,
            topPadding = insets.calculateTopPadding() + 8.dp,
            onDatasetLoaded = { ds -> loadedMeta = ds.colleges.size to ds.mentors.size },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MentorsEmbeddedContent(
    bottomPadding: Dp,
    topPadding: Dp = 4.dp,
    onDatasetLoaded: (MentorDataset) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val iris = IrisKeepsake.palette
    var dataset by remember { mutableStateOf<MentorDataset?>(null) }
    var mode by rememberSaveable { mutableIntStateOf(0) } // 0 = 导师名录, 1 = 按学院浏览
    var query by rememberSaveable { mutableStateOf("") }
    var collegeFilter by rememberSaveable { mutableStateOf("all") }
    var degreeFilter by rememberSaveable { mutableStateOf("all") } // all / 博导 / 硕导 / fav
    var visibleLimit by rememberSaveable { mutableIntStateOf(60) }
    var favMentors by remember { mutableStateOf(MentorsRepository.readFavMentors(context)) }
    var favColleges by remember { mutableStateOf(MentorsRepository.readFavColleges(context)) }

    LaunchedEffect(context) {
        val loaded = MentorsRepository.load(context)
        dataset = loaded
        onDatasetLoaded(loaded)
    }

    val loaded = dataset
    if (loaded == null) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = iris.iris)
        }
        return
    }

    val countByCollege = remember(loaded) {
        loaded.mentors.groupBy { it.collegeId }.mapValues { it.value.size }
    }
    val phdCount = remember(loaded) { loaded.mentors.count { it.degreeType == "博导" } }
    val masterCount = remember(loaded) { loaded.mentors.count { it.degreeType == "硕导" } }

    val filteredMentors = remember(loaded, query, collegeFilter, degreeFilter, favMentors) {
        val q = query.trim().lowercase()
        loaded.mentors.filter { m ->
            if (collegeFilter != "all" && m.collegeId != collegeFilter) return@filter false
            when (degreeFilter) {
                "fav" -> if (m.id !in favMentors) return@filter false
                "博导", "硕导" -> if (m.degreeType != degreeFilter) return@filter false
            }
            if (q.isEmpty()) return@filter true
            val hay = buildString {
                append(m.name).append(' ')
                append(m.collegeName).append(' ')
                append(m.collegeShort).append(' ')
                append(m.title).append(' ')
                append(m.degreeType).append(' ')
                append(m.email).append(' ')
                m.directions.forEach { append(it).append(' ') }
            }.lowercase()
            hay.contains(q)
        }
    }

    val filteredColleges = remember(loaded, query, favColleges) {
        val q = query.trim().lowercase()
        loaded.colleges.filter { c ->
            if (q.isEmpty()) true
            else "${c.name} ${c.shortName} ${c.group}".lowercase().contains(q)
        }.sortedWith(
            compareByDescending<MentorCollege> { it.id in favColleges }
                .thenByDescending { countByCollege[it.id] ?: 0 },
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().hapticOverscroll(),
        contentPadding = PaddingValues(
            start = 18.dp,
            end = 18.dp,
            top = topPadding,
            bottom = bottomPadding + 20.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "mentor_search") {
            WinterSearchBar(
                query = query,
                onQueryChange = {
                    query = it
                    visibleLimit = 60
                },
                placeholder = if (mode == 0) "搜姓名、研究方向、学院或邮箱…" else "搜索学院名称或学科类别…",
            )
        }

        item(key = "stats") {
            WinterPanel(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MentorKpi(
                        value = "${loaded.mentors.size}",
                        label = "全校导师",
                        color = iris.ink,
                        modifier = Modifier.weight(1f).clip(CouiShape(12.dp)).clickable {
                            mode = 0; degreeFilter = "all"; collegeFilter = "all"; visibleLimit = 60
                        }.padding(vertical = 2.dp),
                    )
                    MentorKpi(
                        value = "$phdCount",
                        label = "博导",
                        color = iris.iris,
                        modifier = Modifier.weight(1f).clip(CouiShape(12.dp)).clickable {
                            mode = 0; degreeFilter = "博导"; visibleLimit = 60
                        }.padding(vertical = 2.dp),
                    )
                    MentorKpi(
                        value = "$masterCount",
                        label = "硕导",
                        color = iris.hueTeal,
                        modifier = Modifier.weight(1f).clip(CouiShape(12.dp)).clickable {
                            mode = 0; degreeFilter = "硕导"; visibleLimit = 60
                        }.padding(vertical = 2.dp),
                    )
                    MentorKpi(
                        value = "${favMentors.size}",
                        label = "已收藏",
                        color = iris.hueRose,
                        modifier = Modifier.weight(1f).clip(CouiShape(12.dp)).clickable {
                            mode = 0; degreeFilter = "fav"; visibleLimit = 60
                        }.padding(vertical = 2.dp),
                    )
                }
            }
        }

        item(key = "controls") {
            LiquidSegmentedControl(
                items = listOf("导师名录", "按学院浏览 (${loaded.colleges.size})"),
                selectedIndex = mode,
                onSelect = { mode = it },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (mode == 0) {
            item(key = "filters") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(
                            "all" to "全部",
                            "博导" to "博导",
                            "硕导" to "硕导",
                            "fav" to "已收藏",
                        ).forEach { (key, label) ->
                            WinterFilterPill(
                                label = label,
                                selected = degreeFilter == key,
                                onClick = {
                                    degreeFilter = key
                                    visibleLimit = 60
                                },
                                badge = if (key == "fav" && favMentors.isNotEmpty()) favMentors.size.toString() else null,
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        WinterFilterPill(
                            label = "全部学院",
                            selected = collegeFilter == "all",
                            onClick = {
                                collegeFilter = "all"
                                visibleLimit = 60
                            },
                        )
                        loaded.colleges.forEach { college ->
                            val count = countByCollege[college.id] ?: 0
                            if (count > 0) {
                                WinterFilterPill(
                                    label = college.shortName.ifBlank { college.name },
                                    selected = collegeFilter == college.id,
                                    onClick = {
                                        collegeFilter = college.id
                                        visibleLimit = 60
                                    },
                                    badge = count.toString(),
                                )
                            }
                        }
                    }
                    Text(
                        text = "匹配 ${filteredMentors.size} 位导师 · 离线数据更新于 ${loaded.updatedAt.ifBlank { "最新" }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = iris.grey,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }

            if (filteredMentors.isEmpty()) {
                item(key = "empty_mentors") {
                    WinterPanel(Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Outlined.PersonSearch, null, tint = iris.grey, modifier = Modifier.size(30.dp))
                            Text("没有找到符合条件的导师", style = MaterialTheme.typography.titleSmall, color = iris.ink)
                            Text("试试清空关键词或切换学院 / 类别筛选", style = MaterialTheme.typography.bodySmall, color = iris.grey)
                        }
                    }
                }
            } else {
                val shown = filteredMentors.take(visibleLimit)
                items(shown, key = { it.id }) { mentor ->
                    MentorCard(
                        mentor = mentor,
                        favorited = mentor.id in favMentors,
                        onToggleFav = { favMentors = MentorsRepository.toggleFavMentor(context, mentor.id) },
                        onCopyEmail = { copyEmail(context, mentor.email) },
                        onOpenHomepage = { openExternalUrl(context, mentor.homepageUrl) },
                    )
                }
                if (filteredMentors.size > visibleLimit) {
                    item(key = "load_more") {
                        LiquidButton(
                            text = "加载更多（已显示 ${shown.size} / ${filteredMentors.size}）",
                            onClick = { visibleLimit += 60 },
                            primary = false,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        } else {
            items(filteredColleges, key = { it.id }) { college ->
                val count = countByCollege[college.id] ?: 0
                val isFav = college.id in favColleges
                WinterPanel(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) {
                                if (count > 0) {
                                    collegeFilter = college.id
                                    degreeFilter = "all"
                                    query = ""
                                    visibleLimit = 60
                                    mode = 0
                                } else {
                                    openExternalUrl(context, college.listUrl)
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = college.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = iris.ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (college.group.isNotBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(iris.irisTint)
                                            .padding(horizontal = 7.dp, vertical = 2.dp),
                                    ) {
                                        Text(college.group, style = MaterialTheme.typography.labelSmall, color = iris.iris)
                                    }
                                }
                            }
                            Text(
                                text = if (count > 0) "已收录 $count 位导师 · 点击查看离线卡片" else "点击前往学院官网师资名录",
                                style = MaterialTheme.typography.bodySmall,
                                color = iris.grey,
                            )
                        }
                        if (college.listUrl.isNotBlank()) {
                            LiquidCircleButton(
                                onClick = { openExternalUrl(context, college.listUrl) },
                                size = 34.dp,
                                contentDescription = "打开${college.shortName}官网",
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Outlined.OpenInNew,
                                    null,
                                    modifier = Modifier.align(Alignment.Center).size(16.dp),
                                    tint = iris.ink,
                                )
                            }
                        }
                        LiquidCircleButton(
                            onClick = { favColleges = MentorsRepository.toggleFavCollege(context, college.id) },
                            size = 34.dp,
                            contentDescription = if (isFav) "取消置顶学院" else "置顶学院",
                        ) {
                            Icon(
                                if (isFav) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                                null,
                                modifier = Modifier.align(Alignment.Center).size(16.dp),
                                tint = if (isFav) iris.hueRose else iris.ink,
                            )
                        }
                        Icon(Icons.Rounded.ChevronRight, null, tint = iris.faint, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MentorCard(
    mentor: MentorItem,
    favorited: Boolean,
    onToggleFav: () -> Unit,
    onCopyEmail: () -> Unit,
    onOpenHomepage: () -> Unit,
) {
    val iris = IrisKeepsake.palette
    val shape = CouiShape(20.dp, 2.5f)
    IrisCard(
        modifier = Modifier.fillMaxWidth().border(0.75.dp, iris.outline, shape),
        shape = shape,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = mentor.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = iris.ink,
                        )
                        if (mentor.degreeType.isNotBlank()) {
                            val accent = if (mentor.degreeType == "博导") iris.iris else iris.hueTeal
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(accent.copy(alpha = 0.14f))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = mentor.degreeType,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accent,
                                )
                            }
                        }
                        if (mentor.title.isNotBlank()) {
                            Text(
                                text = mentor.title,
                                style = MaterialTheme.typography.labelMedium,
                                color = iris.grey,
                            )
                        }
                    }
                    Text(
                        text = mentor.collegeName.ifBlank { mentor.collegeShort },
                        style = MaterialTheme.typography.bodySmall,
                        color = iris.grey,
                    )
                }
                LiquidCircleButton(
                    onClick = onToggleFav,
                    size = 36.dp,
                    contentDescription = if (favorited) "取消收藏导师" else "收藏导师",
                ) {
                    Icon(
                        if (favorited) Icons.Rounded.Favorite else Icons.Outlined.FavoriteBorder,
                        null,
                        modifier = Modifier.align(Alignment.Center).size(17.dp),
                        tint = if (favorited) iris.hueRose else iris.ink,
                    )
                }
            }

            if (mentor.directions.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    mentor.directions.take(5).forEach { dir ->
                        Box(
                            modifier = Modifier
                                .clip(CouiShape(10.dp))
                                .background(iris.chip)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = dir,
                                style = MaterialTheme.typography.labelSmall,
                                color = iris.body,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (mentor.email.isNotBlank()) {
                    LiquidButton(
                        text = "复制邮箱",
                        onClick = onCopyEmail,
                        leadingIcon = Icons.Outlined.ContentCopy,
                        primary = false,
                        height = 36.dp,
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.weight(1f),
                    )
                }
                if (mentor.homepageUrl.isNotBlank()) {
                    LiquidButton(
                        text = if (mentor.hasProfile) "导师官方主页" else "学院导师名录",
                        onClick = onOpenHomepage,
                        leadingIcon = Icons.AutoMirrored.Outlined.OpenInNew,
                        primary = mentor.email.isBlank(),
                        height = 36.dp,
                        contentPadding = PaddingValues(horizontal = 10.dp),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            if (mentor.email.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.clickable(onClick = onCopyEmail),
                ) {
                    Icon(Icons.Outlined.MailOutline, null, tint = iris.grey, modifier = Modifier.size(13.dp))
                    Text(
                        text = mentor.email,
                        style = MaterialTheme.typography.labelSmall,
                        color = iris.grey,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun MentorKpi(value: String, label: String, color: Color, modifier: Modifier = Modifier) {
    val iris = IrisKeepsake.palette
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Bold,
            color = color,
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = iris.grey)
    }
}

@Composable
private fun MentorSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
) {
    val iris = IrisKeepsake.palette
    val focus = LocalFocusManager.current
    LiquidPill(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 13.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Outlined.Search, null, modifier = Modifier.size(18.dp), tint = iris.grey)
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f).semantics { contentDescription = "搜索导师或学院" },
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = iris.ink),
                singleLine = true,
                cursorBrush = SolidColor(iris.iris),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                decorationBox = { input ->
                    Box {
                        if (query.isEmpty()) {
                            Text(
                                placeholder,
                                style = MaterialTheme.typography.bodyMedium,
                                color = iris.grey,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        input()
                    }
                },
            )
            if (query.isNotEmpty()) {
                LiquidCircleButton(onClick = { onQueryChange("") }, size = 34.dp, contentDescription = "清空搜索") {
                    Icon(Icons.Outlined.Close, null, modifier = Modifier.align(Alignment.Center).size(16.dp), tint = iris.ink)
                }
            }
        }
    }
}

private fun copyEmail(context: Context, email: String) {
    if (email.isBlank()) return
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm?.setPrimaryClip(ClipData.newPlainText("mentor_email", email))
    Toast.makeText(context, "已复制邮箱：$email", Toast.LENGTH_SHORT).show()
}

private fun openExternalUrl(context: Context, url: String) {
    val safe = url.trim()
    if (!safe.startsWith("https://") && !safe.startsWith("http://")) return
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safe)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure {
        Toast.makeText(context, "未能打开外部链接", Toast.LENGTH_SHORT).show()
    }
}
