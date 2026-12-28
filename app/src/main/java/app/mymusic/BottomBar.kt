package app.mymusic

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

enum class Tab(val label: Int, val icon: Int) {
    LIBRARY(R.string.library, R.drawable.ic_music),
    SONGS(R.string.songs, R.drawable.ic_songs),
    CONVERT(R.string.convert, R.drawable.ic_download),
}

/** A low, slightly see-through bar that the lists scroll behind. */
@Composable
fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit) {
    val paper = MaterialTheme.colorScheme.surface
    Row(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(paper.copy(alpha = 0.88f), paper.copy(alpha = 0.97f))))
            .navigationBarsPadding().height(52.dp).selectableGroup(),
    ) {
        Tab.entries.forEach { tab ->
            val color = if (tab == selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            Column(
                Modifier.weight(1f).fillMaxHeight().selectable(tab == selected, role = Role.Tab) { onSelect(tab) },
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(painterResource(tab.icon), null, Modifier.size(30.dp), tint = color)
                Text(stringResource(tab.label), color = color, maxLines = 1, style = MaterialTheme.typography.labelSmall, fontWeight = if (tab == selected) FontWeight.Bold else null)
            }
        }
    }
}
