package cn.edu.haust.campusassistant.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarToday
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.School
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState

enum class MainTab(val label: String, val icon: ImageVector) {
    HOME("首页", Icons.Outlined.Home),
    SCHEDULE("课表", Icons.Outlined.CalendarToday),
    ACADEMICS("学业", Icons.Outlined.School),
    PROFILE("我的", Icons.Outlined.PersonOutline),
}

@Composable
fun FloatingTabBar(
    hazeState: HazeState,
    selected: MainTab,
    onSelect: (MainTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    HazeGlassCard(hazeState, modifier, shape = CircleShape) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(5.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MainTab.entries.forEach { tab ->
                val active = tab == selected
                val colors = MaterialTheme.colorScheme
                val container = if (active) colors.primaryContainer else Color.Transparent
                val content = if (active) colors.onPrimaryContainer else colors.onSurface
                Column(
                    modifier = Modifier.weight(1f).clip(CircleShape).background(container)
                        .selectable(selected = active, role = Role.Tab, onClick = { onSelect(tab) })
                        .defaultMinSize(minHeight = 54.dp).padding(horizontal = 4.dp, vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(tab.icon, contentDescription = null, tint = content)
                    Text(tab.label, style = MaterialTheme.typography.labelSmall, color = content,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
}
