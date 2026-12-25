package com.xlollx.songport.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.Diagnostics
import com.xlollx.songport.model.Playlist
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.LocalFilesProvider
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.sync.Covers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Whether the editor says that [dst] takes no picture and offers [from]'s to save: the playlist has one, and [dst] is a service with playlists of its own. */
internal fun pictureToSave(from: Playlist?, dst: MusicProvider, targetId: String?): Boolean =
    from != null && !from.imageUrl.isNullOrBlank() && !MusicProvider.isLibrary(from.id) && !dst.canSetCover &&
        dst.serviceId != LocalFilesProvider.serviceId && targetId?.let(MusicProvider::isLibrary) != true

/** In the sync's editor, where "Copy the cover" cannot be ([MusicProvider.canSetCover]): said, with the source's picture to save and put there by hand (#32). */
@Composable
internal fun PictureToSave(src: MusicProvider?, from: Playlist?, dst: MusicProvider, targetId: String?) {
    if (src == null || from == null || !pictureToSave(from, dst, targetId)) return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        saving = true
        scope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching {
                    val jpeg = Covers.toSave(ctx.env, src, from.id) ?: error("no picture")
                    ctx.contentResolver.openOutputStream(uri)?.use { it.write(jpeg) } ?: error("the file cannot be written")
                }.onFailure {
                    Diagnostics.log(ctx, "covers", "picture of ${src.id} not saved: ${it.message?.take(120)}")
                    // The empty file the picker made is not left behind.
                    runCatching { android.provider.DocumentsContract.deleteDocument(ctx.contentResolver, uri) }
                }.isSuccess
            }
            saving = false
            Toast.makeText(ctx, ctx.getString(if (done) R.string.web_lidarr_saved else R.string.editor_cover_none), Toast.LENGTH_LONG).show()
        }
    }
    Column {
        Text(stringResource(R.string.editor_cover_by_hand, dst.label(ctx.env)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(enabled = !saving, onClick = { runCatching { save.launch(Covers.fileName(from.name)) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.editor_cover_save)) }
    }
}
