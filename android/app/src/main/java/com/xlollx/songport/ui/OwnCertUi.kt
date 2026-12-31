package com.xlollx.songport.ui

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.net.OwnCerts
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.CredentialsProvider
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

const val CERT_FINGERPRINT_TAG = "cert-fingerprint"

private fun day(ctx: Context, ms: Long): String = DateFormat.getDateInstance(DateFormat.MEDIUM, discoverLocale(ctx)).format(Date(ms))

/** The certificate on screen, kept through a rotation: the yes is for what was shown. */
internal val SeenCertSaver: Saver<OwnCerts.Seen?, Any> = listSaver(
    save = { s -> if (s == null) emptyList() else listOf(s.host, s.port, s.kind.name, s.sha256, s.name, s.issuer, s.from, s.until, s.matches, s.before?.let { b -> listOf(b.sha256, b.name, b.from, b.until, b.at).joinToString("|") }) },
    restore = { l ->
        if (l.isEmpty()) null else {
            val host = l[0] as String; val port = l[1] as Int
            // "sha|name|from|until|at": the name may not hold a "|" ([OwnCerts] takes it out).
            val b = (l[9] as String?)?.split('|')?.let { OwnCerts.Trust(host, port, it[0], it[1], it[2].toLong(), it[3].toLong(), it[4].toLong()) }
            OwnCerts.Seen(host, port, OwnCerts.Kind.valueOf(l[2] as String), l[3] as String, l[4] as String, l[5] as String?, l[6] as Long, l[7] as Long, l[8] as Boolean, b)
        }
    },
)

/**
 * "Trust this server's certificate?": what it says of itself, its fingerprint to compare, and what a yes means.
 * Going back is the main button, but for a certificate the system accepts by itself.
 */
@Composable
internal fun OwnCertSheet(seen: OwnCerts.Seen, onDismiss: () -> Unit, onTrusted: () -> Unit) {
    val ctx = LocalContext.current
    val good = seen.kind == OwnCerts.Kind.NOW_GOOD
    val yes = { if (OwnCerts.trust(seen)) onTrusted() else onDismiss() }
    SheetDialog(
        onDismissRequest = onDismiss, card = false,
        title = { Text(stringResource(when (seen.kind) { OwnCerts.Kind.NEW -> R.string.cert_title; OwnCerts.Kind.CHANGED -> R.string.cert_changed_title; OwnCerts.Kind.NOW_GOOD -> R.string.cert_good_title })) },
        intro = if (seen.kind == OwnCerts.Kind.CHANGED) null else stringResource(if (good) R.string.cert_good_body else R.string.cert_new_body, seen.address),
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (seen.kind == OwnCerts.Kind.CHANGED) PageNote(stringResource(R.string.cert_changed_body, seen.address), tone = Tone.Error)
                if (!good && seen.away) PageNote(stringResource(R.string.cert_away, seen.host), tone = Tone.Warning)
                if (seen.expired) PageNote(stringResource(R.string.cert_expired, day(ctx, seen.until)), tone = Tone.Warning)
                if (!seen.matches) PageNote(stringResource(R.string.cert_other_name, seen.host), tone = Tone.Warning)
                SheetCard {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Said(R.string.cert_fingerprint, OwnCerts.shown(seen.sha256), code = true, tag = CERT_FINGERPRINT_TAG)
                        seen.before?.let { Said(R.string.cert_before, OwnCerts.shown(it.sha256), code = true) }
                        Said(R.string.cert_name, seen.name)
                        Said(R.string.cert_issuer, seen.issuer ?: stringResource(R.string.cert_self))
                        Said(R.string.cert_valid, stringResource(R.string.cert_dates, day(ctx, seen.from), day(ctx, seen.until)))
                    }
                }
                if (!good) {
                    Text(stringResource(R.string.cert_compare), style = MaterialTheme.typography.bodyMedium)
                    Text(stringResource(R.string.cert_scope, seen.address), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            if (good) MainButton(onClick = yes) { Text(stringResource(R.string.cert_continue)) }
            else MainButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
        dismissButton = {
            if (good) QuietButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
            else QuietButton(onClick = yes, danger = seen.kind == OwnCerts.Kind.CHANGED) { Text(stringResource(R.string.cert_trust)) }
        },
    )
}

@Composable
private fun Said(label: Int, value: String, code: Boolean = false, tag: String? = null) = Column {
    Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    SelectionContainer {
        Text(
            value, style = if (code) MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace) else MaterialTheme.typography.bodyMedium,
            modifier = if (tag == null) Modifier else Modifier.testTag(tag),
        )
    }
}

/**
 * In an account's details: the certificates trusted for its server, each to take away, and a look at the one the server
 * shows now, offered when there is one or when the newest run through the account failed.
 */
@Composable
internal fun OwnCertSection(p: CredentialsProvider, trouble: Boolean, onMessage: (String) -> Unit) {
    val ctx = LocalContext.current
    val urls = remember(p.id) { runCatching { listOf(ctx.env.tokens.get(p.id)?.extra?.get("url"), p.awayAddress(ctx.env)) }.getOrDefault(emptyList()) }
    OwnCertSection(p.id, urls, trouble, onMessage)
}

/** The same for the server at [urls], whatever it is. */
@Composable
internal fun OwnCertSection(id: String, urls: List<String?>, trouble: Boolean, onMessage: (String) -> Unit) {
    val ctx = LocalContext.current
    if (urls.none { it?.startsWith("https://", true) == true }) return
    var trusted by remember(id, urls) { mutableStateOf(OwnCerts.of(urls)) }
    if (trusted.isEmpty() && !trouble) return
    var seen by rememberSaveable(id, stateSaver = SeenCertSaver) { mutableStateOf<OwnCerts.Seen?>(null) }
    var looking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Spacer(Modifier.height(6.dp))
    trusted.forEach { t ->
        val address = OwnCerts.address(t.host, t.port)
        PageNote(
            if (t.expired) stringResource(R.string.cert_expired, day(ctx, t.until)) + " " + address else stringResource(R.string.cert_trusted_row, address, day(ctx, t.until)),
            tone = if (t.expired) Tone.Warning else Tone.Neutral, modifier = Modifier.fillMaxWidth(),
            trailing = {
                TextButton(onClick = {
                    OwnCerts.forget(t.host, t.port); trusted = OwnCerts.of(urls)
                    onMessage(ctx.getString(R.string.cert_forgotten, address))
                }) { Text(stringResource(R.string.cert_forget)) }
            },
        )
    }
    TextButton(enabled = !looking, onClick = {
        looking = true
        scope.launch {
            val s = urls.firstNotNullOfOrNull { u -> u?.let { OwnCerts.look(it) } }
            if (s == null) onMessage(ctx.getString(R.string.cert_fine)) else seen = s
            looking = false
        }
    }) { Text(stringResource(R.string.cert_look)) }
    seen?.let { s ->
        OwnCertSheet(s, onDismiss = { seen = null }) {
            seen = null; trusted = OwnCerts.of(urls)
            onMessage(ctx.getString(R.string.cert_trusted_done, s.address))
        }
    }
}
