package com.xlollx.songport.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Message
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.xlollx.songport.R
import com.xlollx.songport.data.Store
import com.xlollx.songport.diy.AppDiy
import com.xlollx.songport.diy.DiyBrowser
import com.xlollx.songport.diy.DiyGuide
import com.xlollx.songport.diy.DiyService
import com.xlollx.songport.diy.DiyServices
import com.xlollx.songport.diy.Finding
import com.xlollx.songport.diy.FoundList
import com.xlollx.songport.diy.GuideStep
import com.xlollx.songport.diy.NotFound
import com.xlollx.songport.diy.RecipeRow
import com.xlollx.songport.diy.RowField
import com.xlollx.songport.ui.DiyGuideModel.Mode
import com.xlollx.songport.ui.DiyGuideModel.Phase
import com.xlollx.songport.ui.DiyGuideModel.Trouble
import com.xlollx.songport.ytmbridge.SafeWebViewClient

/**
 * The do-it-yourself connector's guide (GitHub and F-Droid builds only): the address of a music site, the site itself with a band above it that says what to do,
 * the songs to confirm, the name. What it knows is in [DiyGuideModel]; here is what shows, and the site's page.
 *
 * The site's real address is always in view. While the user signs in, nothing runs in the page and nothing of it is looked at; after "I've signed in" the page's
 * own requests are ([DiyBrowser.script]). Whatever the site asks to be sure of a person, the person answers.
 */
class DiyGuideActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) { super.attachBaseContext(AppLocale.wrap(newBase)) }

    private val model: DiyGuideModel by viewModels()
    private var frame: FrameLayout? = null
    private var web: WebView? = null
    private var popups by mutableStateOf<List<WebView>>(emptyList())
    private var popupAddress by mutableStateOf("")
    private var script: androidx.webkit.ScriptHandler? = null
    private var watched = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (com.xlollx.songport.providers.Providers.diy() == null || model.mode != Mode.NEW && model.service?.recipe == null) { finish(); return }
        setContent {
            val s = remember { Store.get(this).data.settings }
            val mode = ThemeMode.of(s.themeMode)
            val dark = when (mode) { ThemeMode.DARK -> true; ThemeMode.LIGHT -> false; else -> isSystemInDarkTheme() }
            LaunchedEffect(dark) {
                val bars = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
                bars.isAppearanceLightStatusBars = !dark; bars.isAppearanceLightNavigationBars = !dark
            }
            AppTheme(mode = mode, style = s.themeStyle, wallpaperAccents = s.wallpaperAccents, texture = s.themeTexture, fillCards = s.themeFillCards) { Guide() }
        }
    }

    @Composable
    private fun Guide() {
        val m = model
        var leaving by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(m.done) { m.done?.let { over(Intent().putExtra(EXTRA_ID, it)) } }
        // Leaving is asked about once something would be lost; the page's own way back comes first.
        fun leave() { if (m.phase == Phase.ADDRESS || m.mode == Mode.VISIT) over(null) else leaving = true }
        BackHandler {
            val w = popups.lastOrNull() ?: web
            when {
                popups.isNotEmpty() -> if (w!!.canGoBack()) w.goBack() else closePopup(w)
                m.phase.onSite && w?.canGoBack() == true -> w.goBack()
                m.phase == Phase.NAME -> m.backToSongs()
                m.phase == Phase.CHOOSE -> m.backToSite()
                else -> leave()
            }
        }
        Surface(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                if (m.start.isNotEmpty() && m.phase != Phase.ADDRESS) Column(Modifier.fillMaxSize()) {
                    if (m.phase.onSite) Band(::leave)
                    Site(Modifier.weight(1f).fillMaxWidth())
                }
                if (!m.phase.onSite) Surface(Modifier.fillMaxSize()) {
                    Page(::leave) {
                        when (m.phase) {
                            Phase.ADDRESS -> AddressPage()
                            Phase.CHOOSE -> ChoosePage()
                            Phase.READING -> ReadingPage()
                            Phase.SONGS_SHOWN -> SongsPage()
                            Phase.NAME -> NamePage()
                            else -> Unit
                        }
                    }
                }
            }
        }
        if (leaving) FitDialog(
            onDismissRequest = { leaving = false },
            title = { Text(stringResource(R.string.diy_leave_title)) },
            text = { Text(stringResource(R.string.diy_leave_text)) },
            confirmButton = { TextButton(onClick = { leaving = false; over(null) }) { Text(stringResource(R.string.diy_leave)) } },
            dismissButton = { TextButton(onClick = { leaving = false }) { Text(stringResource(R.string.diy_stay)) } },
        )
    }

    /** The guide ends: the page goes first, then what was seen of it (the model's own end). */
    private fun over(result: Intent?) {
        setResult(if (result == null) RESULT_CANCELED else RESULT_OK, result)
        closeSite()
        finish()
    }

    // ------------------------------------------------------------------ the pages around the site

    @Composable
    private fun Page(onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) = Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp)) { IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.ai_done_close)) } }
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 600.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp), content = content,
            )
        }
    }

    @Composable
    private fun Title(text: String) = Text(text, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })

    @Composable
    private fun Quiet(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

    @Composable
    private fun ColumnScope.AddressPage() {
        val m = model
        Title(stringResource(R.string.diy_missing_title))
        Text(stringResource(R.string.diy_address_text))
        OutlinedTextField(
            m.typed, m::type, singleLine = true, modifier = Modifier.fillMaxWidth().testTag(ADDRESS_TAG),
            label = { Text(stringResource(R.string.diy_address_field)) }, placeholder = { Text(stringResource(R.string.diy_address_example)) },
            isError = m.problem == DiyGuide.Address.Wrong,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go), keyboardActions = KeyboardActions(onGo = { m.open() }),
        )
        when (val p = m.problem) {
            DiyGuide.Address.Wrong -> Text(stringResource(R.string.diy_address_wrong), color = MaterialTheme.colorScheme.error)
            is DiyGuide.Address.Known -> m.known(p)?.let { service ->
                Text(stringResource(R.string.diy_known, service.familyName))
                Button(onClick = { over(Intent().putExtra(EXTRA_KNOWN, service.id)) }) { Text(stringResource(R.string.diy_known_connect, service.familyName)) }
            }
            else -> Unit
        }
        if (m.problem !is DiyGuide.Address.Known) Button(onClick = m::open, enabled = m.typed.isNotBlank() && m.room) { Text(stringResource(R.string.diy_open_site)) }
        if (!m.room) Text(stringResource(R.string.diy_too_many, DiyServices.MAX), color = MaterialTheme.colorScheme.error)
        // An old browser engine does not let the guide see what a page asks as it opens: said before the user tries.
        WebViewOldNotice()
        Quiet(stringResource(R.string.diy_address_note))
        Quiet(stringResource(R.string.diy_address_terms))
    }

    @Composable
    private fun ColumnScope.ChoosePage() {
        val m = model
        val lists = m.choices
        val ofPlaylists = m.choosing == GuideStep.PLAYLISTS
        Title(stringResource(
            when {
                lists.size > 1 -> if (ofPlaylists) R.string.diy_choose_playlists else R.string.diy_choose_songs
                else -> if (ofPlaylists) R.string.diy_confirm_playlists else R.string.diy_confirm_songs
            },
        ))
        lists.forEach { l -> ListCard(l, ofPlaylists) { m.choose(l) } }
        OutlinedButton(onClick = { m.backToSite() }) { Text(stringResource(if (lists.size > 1) R.string.diy_neither else R.string.diy_not_this)) }
        if (ofPlaylists) Skip()
    }

    @Composable
    private fun ListCard(l: FoundList, ofPlaylists: Boolean, onChoose: () -> Unit) = Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(pluralStringResource(if (ofPlaylists) R.plurals.diy_n_playlists else R.plurals.diy_n_songs, l.rowsRead, l.rowsRead), style = MaterialTheme.typography.titleMedium)
            l.rows.take(3).forEach { r ->
                val more = if (ofPlaylists) r.count?.let { pluralStringResource(R.plurals.diy_n_songs, it, it) } else r.artists.ifEmpty { null }
                Text(listOfNotNull(r.title, more).joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Button(onClick = onChoose) { Text(stringResource(R.string.diy_choose_this)) }
        }
    }

    @Composable
    private fun ColumnScope.ReadingPage() {
        val m = model
        val t = m.trouble
        if (t == null) {
            Title(stringResource(R.string.diy_reading))
            CircularProgressIndicator()
            return
        }
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
            Text(stringResource(when (t) {
                Trouble.UNREADABLE -> R.string.diy_unreadable
                Trouble.NOT_YOURS -> R.string.diy_err_not_yours
                Trouble.NO_PLAYLISTS -> R.string.diy_err_no_playlists
                Trouble.EMPTY -> R.string.diy_err_empty
                Trouble.SIGN_IN -> R.string.diy_err_sign_in
                Trouble.CHECK -> R.string.diy_err_check
                Trouble.CONNECTION -> R.string.diy_err_connection
                Trouble.NOT_AGAIN -> R.string.diy_err_not_again
                Trouble.TOO_LONG -> R.string.diy_err_too_long
                Trouble.PAUSED -> R.string.diy_err_paused
            }), style = MaterialTheme.typography.titleMedium)
        }
        val site: @Composable () -> Unit = { OutlinedButton(onClick = { m.backToSite(GuideStep.PLAYLIST) }) { Text(stringResource(R.string.diy_back_to_site)) } }
        when (t) {
            Trouble.NO_PLAYLISTS -> Button(onClick = { m.backToSite(GuideStep.PLAYLISTS) }) { Text(stringResource(R.string.diy_back_to_site)) }
            Trouble.SIGN_IN -> Button(onClick = m::signInAgain) { Text(stringResource(R.string.diy_sign_in_now)) }
            Trouble.CONNECTION, Trouble.PAUSED -> { Button(onClick = m::read) { Text(stringResource(R.string.diy_try_again)) }; site() }
            Trouble.UNREADABLE, Trouble.NOT_AGAIN -> { Button(onClick = m::read) { Text(stringResource(R.string.diy_try_again)) }; Desktop(); site() }
            else -> site()
        }
    }

    @Composable
    private fun Skip() = OutlinedButton(onClick = model::skipPlaylists) { Text(stringResource(R.string.diy_skip)) }

    @Composable
    private fun Desktop() { if (!model.desktop) OutlinedButton(onClick = model::useDesktop) { Text(stringResource(R.string.diy_use_desktop)) } }

    @Composable
    private fun ColumnScope.SongsPage() {
        val m = model
        val l = m.listing ?: return
        val right = DiyGuide.countIsRight(l)
        val total = l.total
        Title(stringResource(R.string.diy_songs_title))
        Text(listOfNotNull(
            pluralStringResource(R.plurals.diy_songs_in, l.rows.size, l.rows.size, m.playlistName),
            if (total == null) stringResource(R.string.diy_site_counts_nothing) else if (right) stringResource(R.string.diy_site_counts, total) else null,
        ).joinToString(" "))
        val fields = m.recipe?.let(DiyGuide::columns).orEmpty()
        // What each column can be instead.
        val others = remember(m.recipe) { fields.associateWith { f -> fields.filter { o -> o != f && m.recipe?.let { DiyGuide.swapped(it, f, o) } != null } } }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            fields.forEach { f -> SongColumn(Modifier.weight(1f), f, others[f].orEmpty(), m.rows.take(SHOWN)) { m.swap(f, it) } }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.diy_col_length), Modifier.heightIn(min = 48.dp).padding(vertical = 12.dp), style = MaterialTheme.typography.labelLarge)
                m.rows.take(SHOWN).forEach { Text(length(it), maxLines = 1) }
            }
        }
        if (others.values.any { it.isNotEmpty() }) Quiet(stringResource(R.string.diy_columns_hint))
        if (right) Button(onClick = m::accept) { Text(stringResource(R.string.diy_songs_yes)) }
        else {
            Text(
                if (total != null && total != l.rows.size) stringResource(R.string.diy_count_wrong, l.rows.size, total) else pluralStringResource(R.plurals.diy_not_readable, l.unreadable, l.unreadable),
                color = MaterialTheme.colorScheme.error,
            )
            Button(onClick = m::read) { Text(stringResource(R.string.diy_try_again)) }
            OutlinedButton(onClick = m::accept) { Text(stringResource(R.string.diy_count_fine)) }
        }
        OutlinedButton(onClick = m::another) { Text(stringResource(R.string.diy_songs_no)) }
    }

    /** One column of the songs: a tap on its name says what it is instead. */
    @Composable
    private fun SongColumn(modifier: Modifier, f: RowField, others: List<RowField>, rows: List<RecipeRow>, onSwap: (RowField) -> Unit) {
        var open by remember { mutableStateOf(false) }
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box {
                Text(
                    stringResource(columnName(f)), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(enabled = others.isNotEmpty(), onClickLabel = stringResource(R.string.diy_column_is)) { open = true }.heightIn(min = 48.dp).padding(vertical = 12.dp),
                )
                DropdownMenu(open, { open = false }) {
                    Text(stringResource(R.string.diy_column_is), Modifier.padding(horizontal = 12.dp, vertical = 8.dp), style = MaterialTheme.typography.labelMedium)
                    (listOf(f) + others).forEach { o -> DropdownMenuItem(text = { Text(stringResource(columnName(o))) }, onClick = { open = false; if (o != f) onSwap(o) }) }
                }
            }
            rows.forEach { r -> Text(r.values[f]?.joinToString(", ").orEmpty().ifEmpty { "–" }, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }

    private fun columnName(f: RowField) = when (f) { RowField.TITLE -> R.string.diy_col_title; RowField.ARTISTS -> R.string.diy_col_artist; else -> R.string.diy_col_album }

    private fun length(r: RecipeRow): String {
        r[RowField.DURATION_TEXT]?.takeIf { ':' in it }?.let { return it }
        val s = (r[RowField.DURATION_MS]?.toDoubleOrNull()?.div(1000) ?: r[RowField.DURATION_SEC]?.toDoubleOrNull())?.toLong() ?: return "–"
        return "%d:%02d".format(s / 60, s % 60)
    }

    @Composable
    private fun ColumnScope.NamePage() {
        val m = model
        Title(stringResource(R.string.diy_name_title))
        OutlinedTextField(
            m.name, m::rename, singleLine = true, modifier = Modifier.fillMaxWidth().testTag(NAME_TAG),
            label = { Text(stringResource(R.string.diy_name_field)) }, isError = m.name.isNotEmpty() && !m.nameFits,
            supportingText = if (m.name.isNotEmpty() && !m.nameFits) ({ Text(stringResource(R.string.diy_name_wrong)) }) else null,
        )
        if (m.name.isNotBlank()) Text(stringResource(R.string.diy_name_note, m.name.trim()))
        Button(onClick = m::keep, enabled = m.nameFits) { Text(stringResource(R.string.diy_add)) }
    }

    // ------------------------------------------------------------------ the band above the site

    @Composable
    private fun Band(onClose: () -> Unit) = Surface(tonalElevation = 3.dp, shadowElevation = 4.dp) {
        val m = model
        Column(Modifier.fillMaxWidth().padding(end = 12.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.ai_done_close)) }
                Icon(Icons.Filled.Lock, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                // The whole host, whatever its length: a look-alike hides in what is cut.
                val shown = (if (popups.isEmpty()) m.address else popupAddress).removePrefix("https://")
                Column(Modifier.padding(start = 8.dp).testTag(SITE_ADDRESS_TAG)) {
                    Text(shown.substringBefore('/').substringBefore('?').substringBefore('#'), style = MaterialTheme.typography.titleSmall)
                    shown.substringAfter('/', "").takeIf { it.isNotEmpty() }?.let { Text("/$it", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            Column(Modifier.padding(start = 16.dp).heightIn(max = 260.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) { BandText() }
        }
    }

    @Composable
    private fun BandText() {
        val m = model
        if (m.phase == Phase.SIGN_IN) {
            val answering = m.mode == Mode.VISIT && m.service?.state == DiyService.State.CHECK
            Text(
                when {
                    answering -> stringResource(R.string.diy_answer_step)
                    m.mode == Mode.VISIT -> stringResource(R.string.diy_again_step, m.service?.name.orEmpty())
                    else -> stringResource(R.string.diy_step_1)
                },
                style = MaterialTheme.typography.titleMedium,
            )
            Quiet(stringResource(R.string.diy_step_1_note))
            Button(onClick = m::signedIn) { Text(stringResource(if (answering) R.string.diy_answered else R.string.diy_signed_in)) }
            return
        }
        val playlists = m.phase == Phase.PLAYLISTS
        Text(stringResource(if (playlists) R.string.diy_step_2 else R.string.diy_step_3), style = MaterialTheme.typography.titleMedium)
        val f = m.found
        val list = (f as? Finding.Sure)?.list ?: (f as? Finding.Ask)?.lists?.firstOrNull()
        when {
            list != null -> {
                val green = Color(if (LocalAppDark.current) 0xFF81C784 else 0xFF2E7D32)
                Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.CheckCircle, null, Modifier.size(20.dp), tint = green)
                    Text(
                        pluralStringResource(if (playlists) R.plurals.diy_found_playlists else R.plurals.diy_found_songs, list.rowsRead, list.rowsRead),
                        Modifier.padding(start = 8.dp), color = green, fontWeight = FontWeight.SemiBold,
                    )
                }
                Button(onClick = m::next) { Text(stringResource(R.string.diy_next)) }
            }
            m.stuck -> {
                // A list seen and not to be repeated is another thing than no list.
                val why = (f as? Finding.None)?.why
                Text(stringResource(if (why == null || why == NotFound.NO_LIST || why == NotFound.NOTHING_SEEN) R.string.diy_no_list else R.string.diy_unreadable), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                WebViewOldNotice()
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { m.backToSite(if (playlists) GuideStep.PLAYLISTS else GuideStep.PLAYLIST) }) { Text(stringResource(R.string.diy_try_scrolling)) }
                    Desktop()
                    if (playlists) Skip()
                }
            }
            else -> { Quiet(stringResource(R.string.diy_looking)); LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
    }

    // ------------------------------------------------------------------ the site

    @Composable
    private fun Site(modifier: Modifier) {
        val m = model
        val shown = m.phase.onSite
        AndroidView(factory = { ctx -> FrameLayout(ctx).also { frame = it; openSite(it) } }, modifier = modifier, update = { it.visibility = if (shown) View.VISIBLE else View.INVISIBLE })
        LaunchedEffect(m.reload, m.phase == Phase.SIGN_IN) { again() }
    }

    private var loaded = -1

    /** The page once more, looked at or not as the guide's step wants. */
    private fun again() {
        val w = web ?: return
        val watch = model.phase != Phase.SIGN_IN
        val fresh = loaded < 0
        if (!fresh && loaded == model.reload && watch == watched) return
        loaded = model.reload
        if (watch != watched) {
            watched = watch
            if (watch) { w.addJavascriptInterface(model.sink, SINK); script = DiyBrowser.watch(w, model.start, SINK) }
            else { w.removeJavascriptInterface(SINK); script?.remove(); script = null }
        }
        if (model.desktop) DiyBrowser.wide(w)
        if (fresh) w.loadUrl(model.address.ifEmpty { model.start }) else w.reload()
    }

    /** Without scripts at a page's start (an old WebView): as each page of the site begins, and only there. */
    private fun late(view: WebView, url: String?) {
        if (watched && script == null && DiyGuide.ofSite(url?.let { android.net.Uri.parse(it).host }, model.start)) view.evaluateJavascript(DiyBrowser.script(SINK), null)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun openSite(into: FrameLayout) {
        val w = page()
        w.webViewClient = object : Client() {
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) { url?.let(model::at); late(view, url) }
            override fun onPageFinished(view: WebView, url: String?) { late(view, url) }
            override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) { url?.let(model::at) }
        }
        w.webChromeClient = object : WebChromeClient() {
            // "Continue with…" opens its own window and hands its answer to the page that opened it.
            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                if (!isUserGesture) return false
                val p = page()
                p.webViewClient = object : Client() {
                    override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) { popupAddress = url.orEmpty() }
                    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) { popupAddress = url.orEmpty() }
                }
                p.webChromeClient = object : WebChromeClient() { override fun onCloseWindow(window: WebView) = closePopup(window) }
                into.addView(p, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                popupAddress = ""
                popups = popups + p
                (resultMsg.obj as WebView.WebViewTransport).webView = p
                resultMsg.sendToTarget()
                return true
            }
        }
        into.addView(w, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        web = w
        loaded = -1; watched = false; script = null
    }

    /** A page of the browser in the profile of the sign-in at hand. */
    private fun page(): WebView = WebView(this).also { w ->
        val profiles = AppDiy.transport(this).profiles
        profiles.apply(w, model.profile)
        DiyBrowser.dress(w, model.desktop)
        profiles.cookies(model.profile).apply { setAcceptCookie(true); setAcceptThirdPartyCookies(w, true) }
        w.settings.apply {
            setSupportMultipleWindows(true); javaScriptCanOpenWindowsAutomatically = true
            setSupportZoom(true); builtInZoomControls = true; displayZoomControls = false
        }
    }

    /** Only web pages, only `https`; the log never names the site. */
    private open inner class Client : SafeWebViewClient(quiet = true) {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val u = request.url
            if (u.scheme == "https" || u.scheme == "about" || u.scheme == "blob") return false
            if (u.scheme == "http" && request.isForMainFrame) view.loadUrl(u.buildUpon().scheme("https").build().toString())
            return true
        }
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? = DiyBrowser.site?.invoke(request)
    }

    private fun closePopup(w: WebView) {
        popups = popups - w
        frame?.removeView(w)
        w.destroy()
    }

    private fun closeSite() {
        popups.toList().forEach(::closePopup)
        web?.let { w -> w.stopLoading(); w.removeJavascriptInterface(SINK); frame?.removeView(w); w.destroy() }
        web = null
    }

    override fun onDestroy() {
        // What the site set lives in its jar at once, not only when the browser gets to it.
        if (web != null) runCatching { AppDiy.transport(this).profiles.cookies(model.profile).flush() }
        closeSite()
        super.onDestroy()
    }

    companion object {
        /** In the answer: the id of the service made or mended, or of the service Trackhop has for that site. */
        const val EXTRA_ID = "id"
        const val EXTRA_KNOWN = "known"
        internal const val EXTRA_MODE = "mode"
        internal const val EXTRA_NUMBER = "number"
        private const val SINK = "TrackhopGuide"
        private const val SHOWN = 5
        const val ADDRESS_TAG = "diy-address"
        const val NAME_TAG = "diy-name"
        const val SITE_ADDRESS_TAG = "diy-site-address"

        fun intent(ctx: Context, mode: Mode = Mode.NEW, number: Int = 0): Intent = Intent(ctx, DiyGuideActivity::class.java).putExtra(EXTRA_MODE, mode.name).putExtra(EXTRA_NUMBER, number)
    }
}
