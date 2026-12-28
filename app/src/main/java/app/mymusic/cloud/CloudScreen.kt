package app.mymusic.cloud

import android.content.ClipData
import android.content.ClipboardManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.mymusic.R
import app.mymusic.library.Folder
import app.mymusic.library.Song

/** Picks a folder in OneDrive or Google Drive, signing in first if needed. */
@Composable
fun CloudScreen(state: CloudState, viewModel: CloudViewModel, onAdd: (Folder) -> Unit, onPlay: (List<Song>, Int) -> Unit, modifier: Modifier = Modifier) {
    val google = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { viewModel.onGoogleAnswer(it.data) }
    LaunchedEffect(state.question) {
        state.question?.let {
            viewModel.onQuestionShown()
            google.launch(IntentSenderRequest.Builder(it.intentSender).build())
        }
    }
    BackHandler(onBack = viewModel::back)
    val cloud = state.cloud
    val title = when {
        cloud == null -> stringResource(R.string.cloud_add)
        state.settingUp -> stringResource(R.string.cloud_setup_title, cloud.label)
        state.path.size > 1 -> state.path.last().name
        else -> cloud.label
    }
    Column(modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = viewModel::back) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) }
            Text(title, Modifier.weight(1f).padding(horizontal = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
            if (state.signedIn && !state.settingUp) TextButton(onClick = viewModel::signOut) { Text(stringResource(R.string.cloud_sign_out)) }
        }
        Box(Modifier.fillMaxWidth().height(4.dp)) { if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth()) }
        when {
            cloud == null -> Column {
                Cloud.entries.forEach {
                    Line(R.drawable.ic_cloud, it.label, stringResource(if (viewModel.isSignedIn(it)) R.string.cloud_signed_in else R.string.cloud_signed_out)) {
                        viewModel.choose(it)
                    }
                }
            }
            state.settingUp -> Setup(cloud, viewModel)
            !state.signedIn -> SignIn(cloud, state, viewModel)
            else -> Browse(cloud, state, viewModel, onAdd, onPlay)
        }
    }
}

@Composable
private fun SignIn(cloud: Cloud, state: CloudState, viewModel: CloudViewModel) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.cloud_sign_in_hint, cloud.label))
        state.problem?.let { CloudProblemText(it, cloud, state.problemDetail) }
        Button(onClick = viewModel::signIn, enabled = !state.loading) { Text(stringResource(R.string.cloud_sign_in)) }
        TextButton(onClick = { viewModel.showSetup(true) }) { Text(stringResource(R.string.cloud_show_setup)) }
    }
}

@Composable
private fun Browse(cloud: Cloud, state: CloudState, viewModel: CloudViewModel, onAdd: (Folder) -> Unit, onPlay: (List<Song>, Int) -> Unit) {
    val folder = state.path.lastOrNull() ?: return
    val contents = state.contents
    LazyColumn(Modifier.fillMaxSize()) {
        state.problem?.let {
            item {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    CloudProblemText(it, cloud, state.problemDetail)
                    Button(onClick = viewModel::retry) { Text(stringResource(R.string.try_again)) }
                }
            }
        }
        if (contents == null) return@LazyColumn
        item {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (state.path.size > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = { onAdd(folder) }) { Text(stringResource(R.string.cloud_add_folder)) }
                        if (contents.songs.isNotEmpty()) OutlinedButton(onClick = { onPlay(contents.songs, 0) }) { Text(stringResource(R.string.play_all)) }
                    }
                }
                val hint = when {
                    contents.folders.isEmpty() && contents.songs.isEmpty() -> R.string.folder_empty
                    state.path.size > 1 -> R.string.cloud_add_hint
                    else -> R.string.cloud_open_hint
                }
                Text(stringResource(hint), style = MaterialTheme.typography.bodyMedium)
            }
        }
        items(contents.folders, key = { it.id }) { Line(R.drawable.ic_folder, it.name, null) { viewModel.openFolder(it) } }
        itemsIndexed(contents.songs, key = { _, song -> song.uri.toString() }) { index, song ->
            Line(R.drawable.ic_music, song.title, null) { onPlay(contents.songs, index) }
        }
    }
}

@Composable
private fun Line(icon: Int, title: String, note: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.primary)
        Column {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
private fun Setup(cloud: Cloud, viewModel: CloudViewModel) {
    val identity = viewModel.identity
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.cloud_setup_why, if (cloud == Cloud.ONEDRIVE) "Microsoft" else "Google"))
        if (cloud == Cloud.ONEDRIVE) {
            Text(stringResource(R.string.setup_microsoft_1))
            CopyLine(stringResource(R.string.setup_link), "https://portal.azure.com", isLink = true)
            Text(stringResource(R.string.setup_microsoft_cost), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.setup_microsoft_2))
            Text(stringResource(R.string.setup_microsoft_3))
            CopyLine(stringResource(R.string.setup_package), identity.packageName)
            CopyLine(stringResource(R.string.setup_hash), identity.signatureHash)
            Text(stringResource(R.string.setup_microsoft_4))
            var text by remember { mutableStateOf(viewModel.appId.orEmpty()) }
            var wrong by remember { mutableStateOf(false) }
            OutlinedTextField(
                text,
                {
                    text = it
                    wrong = false
                },
                Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.setup_app_id)) },
                isError = wrong,
                supportingText = if (wrong) ({ Text(stringResource(R.string.setup_app_id_wrong)) }) else null,
                singleLine = true,
            )
            Button(onClick = { wrong = !viewModel.saveAppId(text) }) { Text(stringResource(R.string.save)) }
        } else {
            Text(stringResource(R.string.setup_google_1))
            CopyLine(stringResource(R.string.setup_link), "https://console.cloud.google.com/auth/overview/personal", isLink = true)
            Text(stringResource(R.string.setup_google_2))
            Text(stringResource(R.string.setup_google_3))
            CopyLine(stringResource(R.string.setup_package), identity.packageName)
            CopyLine(stringResource(R.string.setup_fingerprint), identity.fingerprint)
            Text(stringResource(R.string.setup_google_4))
            Button(onClick = { viewModel.showSetup(false) }) { Text(stringResource(R.string.setup_done)) }
        }
    }
}

@Composable
private fun CopyLine(label: String, value: String, isLink: Boolean = false) {
    val context = LocalContext.current
    val browser = LocalUriHandler.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        // Without a browser the address can still be copied.
        Column(Modifier.weight(1f).then(if (isLink) Modifier.clickable { runCatching { browser.openUri(value) } } else Modifier)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (isLink) Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)
            else SelectionContainer { Text(value, style = MaterialTheme.typography.bodyMedium) }
        }
        TextButton(onClick = {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, value))
        }) { Text(stringResource(R.string.copy)) }
    }
}

@Composable
fun CloudProblemText(problem: CloudProblem, cloud: Cloud, detail: String? = null) {
    val message = when (problem) {
        CloudProblem.SIGN_IN -> stringResource(R.string.cloud_error_sign_in, cloud.label)
        CloudProblem.NETWORK -> stringResource(R.string.error_network)
        CloudProblem.GONE -> stringResource(R.string.cloud_error_gone, cloud.label)
        CloudProblem.SETUP -> stringResource(R.string.cloud_error_setup)
        CloudProblem.GOOGLE_API_OFF -> stringResource(R.string.cloud_error_api_off)
        CloudProblem.OTHER -> stringResource(R.string.cloud_error_other, cloud.label)
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(message, color = MaterialTheme.colorScheme.error)
        if (detail != null && problem in setOf(CloudProblem.SETUP, CloudProblem.OTHER)) Text(detail, style = MaterialTheme.typography.bodySmall)
    }
}
