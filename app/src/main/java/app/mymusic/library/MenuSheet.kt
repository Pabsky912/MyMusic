package app.mymusic.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** One line in a [MenuSheet]. */
class Choice(val icon: Int, val label: Int, /** Marked in the queue's yellow. */ val yellow: Boolean = false, val danger: Boolean = false, val action: () -> Unit)

/** What the three dots open: a sheet from the bottom, saying what it's about and what you can do with it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MenuSheet(title: String, details: String?, choices: List<Choice>, onClose: () -> Unit, picture: @Composable () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            picture()
            Column {
                Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                details?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        HorizontalDivider()
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            choices.forEach { choice ->
                Row(
                    Modifier.fillMaxWidth().clickable(role = Role.Button) {
                        onClose()
                        choice.action()
                    }.heightIn(min = 56.dp).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val color = if (choice.danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                    Box(Modifier.size(36.dp).background(if (choice.yellow) QueueYellow else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(painterResource(choice.icon), null, tint = if (choice.yellow) Color.Black else if (choice.danger) color else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(stringResource(choice.label), color = color, style = MaterialTheme.typography.bodyLarge)
                }
            }
        }
    }
}
