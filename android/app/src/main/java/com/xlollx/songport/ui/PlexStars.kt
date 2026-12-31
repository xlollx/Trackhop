package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.data.StoreData
import com.xlollx.songport.model.SyncJob
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.providers.RatingWriter
import com.xlollx.songport.providers.label
import com.xlollx.songport.sync.BulkEdit

const val STARS_REPLACE_TAG = "stars_replace"

/** Five stars are a like on [target]: said wherever copying them is turned on. */
@Composable
fun StarsLovedNote(target: MusicProvider) = Text(
    stringResource(R.string.stars_loved_note, target.label(LocalContext.current)), modifier = Modifier.padding(vertical = 4.dp),
    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
)

/** The accounts [jobs] copy, or could copy, stars to that keep those given there. */
fun starKeepers(jobs: List<SyncJob>): List<MusicProvider> =
    jobs.filter { BulkEdit.takesRatings(it) }.map { it.target.provider }.distinct().mapNotNull { Providers.byId(it) }.filter { RatingWriter.of(it)?.keepsStars == true }

/**
 * Under "Copy star ratings", for a service with its own player where songs are rated ([RatingWriter.keepsStars], Plex):
 * that five stars are a like there, and whether the stars the user gave may change ([replace], off until they say so).
 * Turned on here, it says which syncs besides [mine] it reaches. Nothing for the other services.
 */
@Composable
fun StarsKept(d: StoreData, target: MusicProvider?, mine: Set<String>, replace: Boolean, onReplace: (Boolean) -> Unit) {
    if (target == null || RatingWriter.of(target)?.keepsStars != true) return
    val name = target.label(LocalContext.current)
    Column {
        StarsLovedNote(target)
        SwitchRow(stringResource(R.string.stars_replace, name), stringResource(R.string.stars_replace_desc, name), replace, modifier = Modifier.testTag(STARS_REPLACE_TAG), onChange = onReplace)
        val others = if (replace && !RatingWriter.replaces(d, target)) RatingWriter.others(d, target, mine) else emptyList()
        if (others.isNotEmpty()) Text(
            pluralStringResource(R.plurals.stars_replace_others, others.size, others.size, name, syncNames(others)), modifier = Modifier.padding(vertical = 4.dp).testTag("stars_replace_others"),
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error,
        )
    }
}
