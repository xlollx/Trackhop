package com.xlollx.songport.auth

import com.xlollx.songport.ui.QuietButton
import com.xlollx.songport.ui.SheetDialog
import com.xlollx.songport.ui.userMessage
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import com.xlollx.songport.providers.*
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.xlollx.songport.MainActivity
import com.xlollx.songport.R
import com.xlollx.songport.net.OwnCerts
import com.xlollx.songport.providers.CredentialsProvider
import com.xlollx.songport.providers.Providers
import com.xlollx.songport.ui.AppTheme
import kotlinx.coroutines.launch

/**
 * Accesso ai servizi "a credenziali": server personali (indirizzo + utente + password o token)
 * e sorgenti che chiedono solo il nome utente. Le credenziali vengono verificate con una
 * chiamata reale prima di essere salvate, cifrate, nel telefono.
 */
class ServerLoginActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(com.xlollx.songport.ui.AppLocale.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val provider = intent.getStringExtra(EXTRA_PROVIDER)?.let { Providers.byId(it) as? CredentialsProvider }
        if (provider == null) { finish(); return }
        setContent { AppTheme { LoginForm(provider) { message -> finishWith(message) } } }
    }

    private fun finishWith(message: String) {
        // Signed in to a server that counts plays: its first copy is taken now, not at the next start of the app.
        if (message.isNotBlank()) applicationContext.let { app ->
            AuthScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { com.xlollx.songport.sync.Scheduler.run { applyPlayHistory(app); playHistoryNow(app) } } }
        }
        startActivity(
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
                // Back without signing in says nothing (an empty message showed as an empty banner).
                if (message.isNotBlank()) MainActivity.withMessage(this, message)
                putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_ACCOUNTS)
            }
        )
        finish()
    }

    companion object { const val EXTRA_PROVIDER = "provider" }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LoginForm(provider: CredentialsProvider, onDone: (String) -> Unit) {
    val form = provider.loginForm
    val scope = rememberCoroutineScope()
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // What was typed survives a rotation; the password in memory only, never in the saved state.
    // A sign-in again (the server ended the session): the address and user it had, to fill in only the password.
    val known = remember { runCatching { com.xlollx.songport.platform.AndroidEnv.of(ctx).tokens.get(provider.id) }.getOrNull() }
    var url by rememberSaveable { mutableStateOf(known?.extra?.get("url").orEmpty()) }
    // A second address, used when the first does not answer (2.2): home and away from home.
    var away by rememberSaveable { mutableStateOf(runCatching { provider.awayAddress(com.xlollx.songport.platform.AndroidEnv.of(ctx)) }.getOrNull().orEmpty()) }
    var user by rememberSaveable { mutableStateOf(known?.userName.orEmpty()) }
    var secret by com.xlollx.songport.ui.rememberUnsavedSecret("login:" + provider.id) { "" }
    // Extra headers for a server behind an authenticating proxy (#135): secret like the password, never in the saved state.
    val offersHeaders = form.needsUrl && provider.offersExtraHeaders
    var extraHeaders by com.xlollx.songport.ui.rememberUnsavedSecret("login-headers:" + provider.id) {
        if (offersHeaders) runCatching { provider.extraHeaders(com.xlollx.songport.platform.AndroidEnv.of(ctx)) }.getOrNull().orEmpty() else ""
    }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // Jellyfin Quick Connect (#45): the code to approve on a signed-in device, while waiting.
    var qcCode by remember { mutableStateOf<String?>(null) }
    var qcJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val jellyfin = (provider as? JellyfinProvider)?.takeIf { it.supportsQuickConnect }
    // Last.fm with the password needs a key and its shared secret: asked here when the build has none.
    val lastfm = provider.serviceId == LastFmProvider.SERVICE
    val keyMissing = remember { lastfm && !com.xlollx.songport.ui.LastFmKey.complete(ctx) }
    var lfKey by rememberSaveable { mutableStateOf(if (lastfm) com.xlollx.songport.ui.LastFmKey.savedKey(ctx) else "") }
    var lfSecret by com.xlollx.songport.ui.rememberUnsavedSecret("login-lastfm:" + provider.id) { if (lastfm) com.xlollx.songport.ui.LastFmKey.savedSecret(ctx) else "" }
    val askKey = keyMissing && secret.isNotBlank()
    // Last.fm without an API key (#134, GitHub and F-Droid builds): last.fm's own sign-in page, whose session loves tracks.
    val webSignIn = remember { if (lastfm) com.xlollx.songport.providers.BuiltIn.lastFmWebSignIn(ctx, provider.id) else null }
    val webLauncher = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK) onDone(r.data?.getStringExtra("message") ?: ctx.getString(R.string.auth_done, provider.displayName))
    }
    // OpenSubsonic: an API key in place of the user and password, when the user picks it.
    var apiKeyMode by rememberSaveable { mutableStateOf(false) }
    val byKey = form.offersApiKey && apiKeyMode
    // Plex: "Sign in with Plex" first, a pasted token (and the address) as the advanced way.
    val plex = provider as? PlexProvider
    var plexToken by rememberSaveable { mutableStateOf(false) }

    val offersAway = form.needsUrl && provider.offersSecondAddress
    // A server with a certificate of its own: looked at before anything is sent, and the sign-in goes on after a yes.
    var cert by rememberSaveable(stateSaver = com.xlollx.songport.ui.SeenCertSaver) { mutableStateOf<OwnCerts.Seen?>(null) }
    /** What a yes goes on with: 0 the sign-in, 1 the code, 2 nothing: it is signed in and this is its away address. */
    var certFor by rememberSaveable { mutableStateOf(0) }

    suspend fun failed(e: Exception, byCode: Boolean) {
        val seen = if (form.needsUrl) OwnCerts.ask(e, listOf(url, away.takeIf { offersAway })) else null
        if (seen == null) error = e.userMessage(ctx) else { certFor = if (byCode) 1 else 0; cert = seen }
        busy = false
    }

    /** Signed in. The away address is not used now: its certificate is asked about while the person is here. */
    suspend fun done() {
        if (offersAway && away.trim().startsWith("https://", true)) OwnCerts.look(away.trim())?.let { certFor = 2; cert = it; busy = false; return }
        onDone(ctx.getString(R.string.auth_done, provider.displayName))
    }

    fun signIn() {
        busy = true; error = null
        scope.launch {
            try {
                if (askKey) com.xlollx.songport.ui.LastFmKey.save(ctx, lfKey, lfSecret)
                if (offersAway)
                    provider.loginWithAddresses(com.xlollx.songport.platform.AndroidEnv.of(ctx), url, away, user, secret, apiKey = if (byKey) secret else null,
                        headers = if (offersHeaders) extraHeaders else null)
                else if (byKey) provider.loginWithApiKey(com.xlollx.songport.platform.AndroidEnv.of(ctx), url, secret)
                else provider.login(ctx, url, user, secret)
                done()
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { failed(e, byCode = false) }
        }
    }

    fun quickConnect() {
        val jf = jellyfin ?: return
        busy = true; error = null
        qcJob = scope.launch {
            try {
                val qc = jf.quickConnectStart(com.xlollx.songport.platform.AndroidEnv.of(ctx), url, if (offersHeaders) extraHeaders else null)
                qcCode = qc.code
                // Up to 5 minutes, every 3 s: the server forgets the code after a while anyway.
                var ok = false
                var failures = 0
                for (i in 0 until 100) {
                    kotlinx.coroutines.delay(3000)
                    // A network hiccup while waiting keeps the code; a few in a row, or the server's own refusal, end the wait.
                    val approved = try {
                        jf.quickConnectPoll(com.xlollx.songport.platform.AndroidEnv.of(ctx), qc).also { failures = 0 }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                        if (!com.xlollx.songport.net.NetError.isNetwork(e) || ++failures >= 5) throw e
                        false
                    }
                    if (approved) { ok = true; break }
                }
                qcCode = null
                // The away address on the form is kept with the sign-in, as the password's way keeps it.
                if (ok && form.needsUrl && provider.offersSecondAddress) runCatching { provider.setAwayAddress(com.xlollx.songport.platform.AndroidEnv.of(ctx), away) }
                if (ok) done()
                else { error = ctx.getString(R.string.jellyfin_qc_expired); busy = false }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                qcCode = null
                failed(e, byCode = true)
                busy = false
            }
        }
    }

    Scaffold(
        // The form ends above the keyboard, so the field being typed in scrolls into view (a phone on its side above all).
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.login_title, provider.displayName)) },
                navigationIcon = { IconButton(onClick = { onDone("") }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
            )
        },
    ) { padding ->
        if (plex != null && !plexToken) {
            // "Sign in with Plex" first; the pasted token is the way for those who prefer it.
            Column(Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PlexSignInPanel(plex, onUseToken = { plexToken = true }, onDone = onDone, headers = extraHeaders, onHeaders = { extraHeaders = it })
            }
            return@Scaffold
        }
        Column(Modifier.padding(padding).padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (plex != null) androidx.compose.material3.TextButton(onClick = { plexToken = false; error = null }) { Text(stringResource(R.string.plex_signin_instead)) }
            Text(stringResource(form.hintRes), style = MaterialTheme.typography.bodyMedium)
            // Only where an address is asked for: with no server of the user's (a name, a token, a key) there is none to talk to.
            if (form.needsUrl) Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Lock, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.login_trust_server), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (form.offersApiKey) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = !apiKeyMode, enabled = !busy, onClick = { apiKeyMode = false; error = null },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                    ) { Text(stringResource(R.string.login_password), maxLines = 1) }
                    SegmentedButton(
                        selected = apiKeyMode, enabled = !busy, onClick = { apiKeyMode = true; error = null },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                    ) { Text(stringResource(R.string.login_apikey), maxLines = 1) }
                }
                if (apiKeyMode) Text(stringResource(R.string.login_apikey_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (form.needsUrl) OutlinedTextField(
                value = url, onValueChange = { url = it; error = null }, singleLine = true, enabled = !busy,
                label = { Text(stringResource(R.string.login_url)) }, placeholder = { Text("https://…") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
            )
            if (form.needsUrl && provider.offersSecondAddress) OutlinedTextField(
                value = away, onValueChange = { away = it; error = null }, singleLine = true, enabled = !busy,
                label = { Text(stringResource(R.string.login_url_away)) }, placeholder = { Text("https://…") },
                supportingText = { Text(stringResource(R.string.login_url_away_hint)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth(),
            )
            if (form.needsUser && !byKey) OutlinedTextField(
                value = user, onValueChange = { user = it; error = null }, singleLine = true, enabled = !busy,
                label = { Text(stringResource(R.string.login_user)) }, modifier = Modifier.fillMaxWidth(),
            )
            if (form.needsSecret) OutlinedTextField(
                value = secret, onValueChange = { secret = it; error = null }, singleLine = true, enabled = !busy,
                label = { Text(if (byKey) stringResource(R.string.login_apikey) else stringResource(form.secretLabelRes)) },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth(),
            )
            if (offersHeaders) ExtraHeadersField(extraHeaders, { extraHeaders = it; error = null }, enabled = !busy)
            if (askKey) com.xlollx.songport.ui.LastFmKeyCard(lfKey, { lfKey = it; error = null }, lfSecret, { lfSecret = it; error = null }, enabled = !busy)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Button(
                enabled = !busy && (!form.needsUrl || url.isNotBlank()) && (byKey || !form.needsUser || form.userOptional || user.isNotBlank()) && (!form.needsSecret || (form.secretOptional && !byKey) || secret.isNotBlank()) &&
                    (!askKey || (lfKey.isNotBlank() && lfSecret.isNotBlank())),
                onClick = { signIn() },
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (busy) { CircularProgressIndicator(Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(stringResource(R.string.login_checking)) }
                else Text(stringResource(R.string.login_submit))
            }
            if (webSignIn != null) {
                androidx.compose.material3.OutlinedButton(enabled = !busy, onClick = { webLauncher.launch(webSignIn) }, modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.lastfm_web_signin))
                }
                Text(stringResource(R.string.lastfm_web_signin_desc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (jellyfin != null) {
                androidx.compose.material3.OutlinedButton(
                    enabled = !busy && url.isNotBlank(),
                    onClick = { quickConnect() },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.login_qc_button)) }
                Text(stringResource(R.string.login_qc_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    cert?.let { seen ->
        com.xlollx.songport.ui.OwnCertSheet(
            seen,
            onDismiss = { cert = null; if (certFor == 2) onDone(ctx.getString(R.string.auth_done, provider.displayName)) else error = ctx.getString(R.string.cert_refused_here, seen.address) },
        ) { cert = null; when (certFor) { 0 -> signIn(); 1 -> quickConnect(); else -> onDone(ctx.getString(R.string.auth_done, provider.displayName)) } }
    }
    qcCode?.let { code ->
        SheetDialog(
            onDismissRequest = {}, closable = false,
            title = { Text(stringResource(R.string.login_qc_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.login_qc_body))
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(code, style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.align(Alignment.CenterHorizontally))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.login_qc_waiting), style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                QuietButton(onClick = { qcJob?.cancel(); qcCode = null; busy = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            },
        )
    }
}

/** The extra headers of a server behind an authenticating proxy (#135), one per line. */
@Composable
internal fun ExtraHeadersField(value: String, onChange: (String) -> Unit, enabled: Boolean) = OutlinedTextField(
    value = value, onValueChange = onChange, enabled = enabled, minLines = 2,
    label = { Text(stringResource(R.string.login_headers)) }, placeholder = { Text("CF-Access-Client-Id: …") },
    supportingText = { Text(stringResource(R.string.login_headers_hint)) },
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii), modifier = Modifier.fillMaxWidth(),
)
