package cn.edu.haust.campusassistant.feature.study

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cn.edu.haust.campusassistant.core.designsystem.IrisKeepsake
import cn.edu.haust.campusassistant.core.designsystem.LiquidDetailScaffold
import cn.edu.haust.campusassistant.core.designsystem.LiquidGlassCard
import cn.edu.haust.campusassistant.core.designsystem.LiquidSegmentedControl
import cn.edu.haust.campusassistant.data.CampusSnapshot
import cn.edu.haust.campusassistant.feature.academics.AcademicsScreen
import cn.edu.haust.campusassistant.feature.chaoxing.ChaoxingScreen
import cn.edu.haust.campusassistant.feature.schedule.ScheduleScreen
import com.itos.coui.shape.CouiShape
import java.time.LocalDate

internal enum class StudySection(val label: String) {
    SCHEDULE("课表"),
    ACADEMICS("成绩考表"),
    CHAOXING("学习通"),
    MATERIALS("资料"),
}

private val studyLabels = StudySection.entries.map { it.label }

@Composable
internal fun StudyHubScreen(
    data: CampusSnapshot,
    today: LocalDate,
    now: Long,
    termStart: LocalDate?,
    week: Int?,
    busy: Boolean,
    section: StudySection,
    onSectionChange: (StudySection) -> Unit,
    showExams: Boolean,
    onExamsChange: (Boolean) -> Unit,
    bottomPadding: Dp,
    onLogin: () -> Unit,
    onRefresh: () -> Unit,
) {
    val sectionState = rememberSaveableStateHolder()
    val navigation: @Composable ColumnScope.() -> Unit = {
        LiquidSegmentedControl(
            items = studyLabels,
            selectedIndex = section.ordinal,
            onSelect = { onSectionChange(StudySection.entries[it]) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    sectionState.SaveableStateProvider(section.name) {
        when (section) {
            StudySection.SCHEDULE -> ScheduleScreen(
                data = data.courses,
                username = data.username,
                today = today,
                termStart = termStart,
                currentWeek = week,
                busy = busy,
                bottomPadding = bottomPadding,
                onLogin = onLogin,
                onRefresh = onRefresh,
                navigation = navigation,
            )
            StudySection.ACADEMICS -> AcademicsScreen(
                data = data,
                now = now,
                busy = busy,
                showExams = showExams,
                selectExams = onExamsChange,
                bottomPadding = bottomPadding,
                onLogin = onLogin,
                onRefresh = onRefresh,
                navigation = navigation,
            )
            StudySection.CHAOXING -> ChaoxingScreen(
                timetableCourseNames = data.courses.items.map { it.name }.distinct(),
                bottomPadding = bottomPadding,
                navigation = navigation,
            )
            StudySection.MATERIALS -> StudyMaterialsPlaceholder(bottomPadding, navigation)
        }
    }
}

@Composable
private fun StudyMaterialsPlaceholder(bottomPadding: Dp, navigation: @Composable ColumnScope.() -> Unit) {
    val iris = IrisKeepsake.palette
    LiquidDetailScaffold(title = "资料共享", headerExtra = navigation) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                top = insets.calculateTopPadding() + 12.dp,
                end = 20.dp,
                bottom = bottomPadding + 16.dp,
            ),
        ) {
            item {
                LiquidGlassCard(Modifier.fillMaxWidth(), shape = CouiShape(20.dp, 2.5f)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("资料库暂未接入", style = MaterialTheme.typography.titleMedium, color = iris.ink)
                        Text(
                            "课程课件可在「学习通」的资料页查看。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = iris.body,
                        )
                    }
                }
            }
        }
    }
}
