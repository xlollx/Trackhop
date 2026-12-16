package com.xlollx.songport.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.xlollx.songport.R
import com.xlollx.songport.providers.brand
import com.xlollx.songport.providers.linkProvider
import com.xlollx.songport.sync.PlaylistLinks
import com.xlollx.songport.sync.WrongSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// A link pasted where another service's was meant (#163): a SoundCloud set where a Spotify playlist
// goes, a Spotify playlist while the source is YouTube Music. Said at once, under the field, in plain
// words: pick that service as the source, or this version of Trackhop cannot read its links. Which
// service a link belongs to, and what to call it, is core's WrongSource (the server's web page says
// the same with it); what this build can read is [linkProvider]'s answer.

/**
 * What the link in [text], pasted for a source of the connector [current] (null: none chosen), says: null when
 * it is no other service's link. [offered] gives the name this build has for a service's connector, null
 * where it has none. A connector answers to its links' id ("ytm" to "youtube", "spotify_bridge" to "spotify").
 */
internal fun sourceLinkHint(text: String, current: String?, offered: (serviceId: String) -> String?): WrongSource.Hint? =
    WrongSource.hint(text, current?.let { WrongSource.linkId(it) }, offered)

/**
 * What to call the service of the link in [text] where this build cannot read its links ("this version of
 * Trackhop can't read SoundCloud links"), else null. [resolved] is what the link turned out to be once
 * short links were followed, null when it did not turn out to be anything: then the text itself says.
 */
internal fun unreadableLinkName(text: String, resolved: PlaylistLinks.Ref?, offered: (serviceId: String) -> String?): String? {
    val id = resolved?.providerId ?: WrongSource.serviceIn(text) ?: return null
    return if (offered(id) == null) WrongSource.fallbackName(id) else null
}

/** The name this build gives the connector that reads the links of a service: null where it has none (a plugin-only service without its plugin). */
internal fun offeredLinkName(ctx: Context): (String) -> String? = { id -> linkProvider(ctx, id)?.brand }

/**
 * The sentence for a link that this build cannot read: what [text] is when it was looked up, [resolved] being
 * what it turned out to be. Null when it can ([linkProvider] has a connector for its service) or it is no link of
 * a known service. May ask a plugin: off the main thread.
 */
internal suspend fun unreadableLinkSentence(ctx: Context, text: String, resolved: PlaylistLinks.Ref?): String? {
    val name = withContext(Dispatchers.IO) { unreadableLinkName(text, resolved, offeredLinkName(ctx)) } ?: return null
    return ctx.getString(R.string.wrong_source_unreadable, name)
}

/** What this build calls the connector of [serviceId]'s links; [name] null where it has none. */
private class LinkOffer(val serviceId: String, val name: String?)

/**
 * [serviceId]'s connector in this build, looked up once per service as text is typed, not per key: whether a
 * build can read a service's links may ask a plugin, which is not for the main thread. Null until it is known.
 */
@Composable
private fun rememberOffer(serviceId: String?): LinkOffer? {
    val ctx = LocalContext.current
    val offer by produceState<LinkOffer?>(null, serviceId) {
        value = serviceId?.let { LinkOffer(it, withContext(Dispatchers.IO) { offeredLinkName(ctx)(it) }) }
    }
    return offer?.takeIf { it.serviceId == serviceId }
}

/**
 * What the link typed or pasted as [text] says about a source of the connector [current] (#163), as it is
 * typed: null while it is no other service's link. Never in the way of typing: the sentence follows the text.
 */
@Composable
internal fun rememberLinkHint(text: String, current: String?): WrongSource.Hint? {
    val offer = rememberOffer(remember(text) { WrongSource.serviceIn(text) }) ?: return null
    return sourceLinkHint(text, current) { offer.name }
}

/** The sentence for a link typed or pasted as [text] that this build cannot read, as it is typed; null otherwise. */
@Composable
internal fun rememberUnreadableLink(text: String): String? {
    val offer = rememberOffer(remember(text) { WrongSource.serviceIn(text) }) ?: return null
    val name = unreadableLinkName(text, null) { offer.name } ?: return null
    return stringResource(R.string.wrong_source_unreadable, name)
}

/**
 * The sentence under a field that holds another service's link, in the style of the field's other errors:
 * "pick it as the source" with, if [onUse] is given, the button that does, or "this version can't read it".
 */
@Composable
internal fun PastedLinkHint(hint: WrongSource.Hint, modifier: Modifier = Modifier, onUse: (() -> Unit)? = null) {
    Column(modifier.fillMaxWidth()) {
        Text(
            stringResource(if (hint.available) R.string.wrong_source_pick else R.string.wrong_source_unreadable, hint.name),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (hint.available && onUse != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = onUse) { Text(stringResource(R.string.wrong_source_use, hint.name)) }
        }
    }
}
