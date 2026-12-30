package com.xlollx.songport.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.platform.Env
import com.xlollx.songport.platform.env
import com.xlollx.songport.shared.CloudLinks
import com.xlollx.songport.shared.CloudState
import com.xlollx.songport.shared.CloudFileTransport
import com.xlollx.songport.shared.CloudWays
import com.xlollx.songport.shared.Invite
import com.xlollx.songport.shared.SharedGroup
import com.xlollx.songport.shared.SharedGroups
import com.xlollx.songport.sync.SafDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The user's cloud as a way to meet, as typed: their file ([Invite.CLOUD]) or a folder's public link ([Invite.DAV]). */
@Stable
class CloudWay(file: String = "", fileName: String = "", link: String = "", folderLink: String = "") {
    /** The file made with the system's "save as" screen. */
    var file by mutableStateOf(file)
    var fileName by mutableStateOf(fileName)
    var link by mutableStateOf(link)
    var folderLink by mutableStateOf(folderLink)
    /** Kept in memory while the form shows, then in the vault. */
    var password by mutableStateOf("")

    private val first = listOf(file, link, folderLink)
    /** Something given here (asked before it is dropped); a file made for another group is not. */
    val typed: Boolean get() = listOf(file, link, folderLink) != first || password.isNotEmpty()

    /** What [transport] still waits for, by the fields' names. */
    @Composable
    fun missing(transport: String): String? = when (transport) {
        Invite.CLOUD -> if (file.isBlank()) stringResource(R.string.shared_cloud_mine) else if (link.isBlank()) stringResource(R.string.shared_cloud_link) else null
        Invite.DAV -> stringResource(R.string.shared_dav_link).takeIf { folderLink.isBlank() }
        else -> null
    }

    /** The address to make the group at, tried first; throws in the user's words. */
    fun ready(env: Env, transport: String): String = CloudWays.ready(env, transport, file, if (transport == Invite.DAV) folderLink else link, password)

    companion object {
        internal val Saver = listSaver<CloudWay, String>({ listOf(it.file, it.fileName, it.link, it.folderLink) }, { CloudWay(it[0], it[1], it[2], it[3]) })
    }
}

/** Starts with the user's file when they made one for another group: one is enough. */
@Composable
fun rememberCloudWay(): CloudWay {
    val ctx = LocalContext.current
    return rememberSaveable(saver = CloudWay.Saver) { CloudWays.mine(ctx.env)?.let { (ref, link) -> CloudWay(ref, SafDocument.name(ctx, Uri.parse(ref)), link) } ?: CloudWay() }
}

/** "A file in your cloud": make it, share it, paste its link. */
@Composable
fun CloudFileInputs(way: CloudWay, busy: Boolean = false) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var making by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val make = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        making = true; error = null
        scope.launch {
            val made = withContext(Dispatchers.IO) {
                runCatching {
                    // Without a right that lasts, the first sync after a restart could not write it.
                    if (!SafDocument.keep(ctx, uri)) throw com.xlollx.songport.model.ProviderException(ctx.getString(R.string.shared_cloud_err_write))
                    CloudWays.prepare(ctx.env, uri.toString())
                    SafDocument.name(ctx, uri)
                }
            }
            making = false
            made.onSuccess { way.file = uri.toString(); way.fileName = it; way.link = "" }.onFailure { error = it.userMessage(ctx) }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.shared_cloud_make_desc), style = MaterialTheme.typography.bodyMedium)
        if (way.file.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.CheckCircle, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
            Text(way.fileName.ifBlank { stringResource(R.string.shared_cloud_mine) }, style = MaterialTheme.typography.bodyMedium)
        }
        OutlinedButton(onClick = { make.launch(FILE_NAME) }, enabled = !busy && !making, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("cloud_make")) {
            if (making) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.AutoMirrored.Filled.NoteAdd, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.shared_cloud_make))
        }
        error?.let { FormError(it) }
        Text(stringResource(R.string.shared_cloud_share), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.shared_cloud_share_desc), style = MaterialTheme.typography.bodyMedium)
        LinkField(way.link, { way.link = it }, stringResource(R.string.shared_cloud_link))
    }
}

/** A Nextcloud's or ownCloud's folder: its public link, and the link's password. */
@Composable
fun CloudFolderInputs(way: CloudWay) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.shared_dav_desc), style = MaterialTheme.typography.bodyMedium)
        LinkField(way.folderLink, { way.folderLink = it }, stringResource(R.string.shared_dav_link))
        OutlinedTextField(
            way.password, { way.password = it.take(100) }, label = { Text(stringResource(R.string.shared_dav_password)) }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun LinkField(value: String, onValue: (String) -> Unit, label: String) {
    val bad = value.isNotBlank() && !CloudLinks.valid(value.trim())
    OutlinedTextField(
        value, { onValue(it.trim().take(CloudLinks.MAX + 1)) }, label = { Text(label) }, singleLine = true, isError = bad,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
        supportingText = if (bad) { { Text(stringResource(R.string.shared_cloud_err_link)) } } else null,
    )
}

/** This member's own file in a group that meets through its members' files: made here, or made again. */
@Composable
internal fun CloudMineDialog(group: SharedGroup, onDismiss: () -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val way = rememberCloudWay()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val missing = way.missing(Invite.CLOUD)
    SheetDialog(
        onDismissRequest = onDismiss, closable = !busy,
        title = { Text(stringResource(R.string.shared_cloud_mine)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CloudFileInputs(way, busy)
                if (busy) CircularProgressIndicator(Modifier.size(24.dp))
                error?.let { FormError(it) }
            }
        },
        confirmButton = {
            MainButton(enabled = !busy && missing == null, onClick = {
                busy = true; error = null
                scope.launch {
                    val res = withContext(Dispatchers.IO) { runCatching { SharedGroups.setCloudFile(ctx.env, group, way.file, way.ready(ctx.env, Invite.CLOUD)) } }
                    busy = false
                    res.onSuccess { onDone() }.onFailure { error = it.userMessage(ctx) }
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { QuietButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The link a friend sent of a file of theirs. */
@Composable
internal fun CloudFriendDialog(group: SharedGroup, onDismiss: () -> Unit, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var link by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    SheetDialog(
        onDismissRequest = onDismiss, closable = !busy,
        title = { Text(stringResource(R.string.shared_cloud_friend)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.shared_cloud_friend_desc), style = MaterialTheme.typography.bodyMedium)
                LinkField(link, { link = it }, stringResource(R.string.shared_cloud_link))
                if (busy) CircularProgressIndicator(Modifier.size(24.dp))
                error?.let { FormError(it) }
            }
        },
        confirmButton = {
            MainButton(enabled = !busy && CloudLinks.valid(link), onClick = {
                busy = true; error = null
                scope.launch {
                    val there = withContext(Dispatchers.IO) { runCatching { SharedGroups.addCloudLink(ctx.env, group, link) } }
                    busy = false
                    if (there.getOrDefault(false)) onDone() else error = there.exceptionOrNull()?.userMessage(ctx) ?: ctx.getString(R.string.shared_cloud_friend_not)
                }
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { QuietButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The services whose file could not be read the last time, for the group's page. */
internal fun cloudTrouble(ctx: Context, group: SharedGroup): String =
    CloudFileTransport.load(ctx.env, group.id).trouble.filterValues { it != CloudState.OLD }.keys.map(CloudLinks::service).distinct().joinToString(", ")

private const val FILE_NAME = "Trackhop.trackhop"
