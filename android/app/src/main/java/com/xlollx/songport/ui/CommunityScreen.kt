package com.xlollx.songport.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xlollx.songport.R
import com.xlollx.songport.community.Community
import com.xlollx.songport.community.CommunityAnswer
import com.xlollx.songport.community.CommunityLinks
import com.xlollx.songport.community.ReportText
import com.xlollx.songport.community.SentReport
import com.xlollx.songport.platform.env
import com.xlollx.songport.plugins.AppPlugins
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

// ---------------------------------------------------------------------------------------------
// Trackhop Community in the app (docs-dev/community-plugin.md): "Report a problem", the code it got, the
// developer's answer, and what is sent. Reached only by taps inside Trackhop, once the plugin is added: no
// notice, no link and no other app opens these pages or puts a word in them (condition 24).
// ---------------------------------------------------------------------------------------------

/** For the UI tests: a line of the text that is sent, the list that holds the page, the note. */
const val COMMUNITY_LINE_TAG = "community-line"
const val COMMUNITY_LIST_TAG = "community-list"
const val COMMUNITY_NOTE_TAG = "community-note"

/** The plugin's pages, as text so that a turn of the phone keeps the one that is open. */
internal object CommunityPage {
    const val WHAT = "what"
    /** [job]: the sync it is opened from; [about]: the report whose question it answers. */
    fun report(job: String? = null, about: String? = null) = "report|${job.orEmpty()}|${about.orEmpty()}"
    fun sent(code: String) = "sent|$code"
    fun answer(code: String) = "answer|$code"
}

/**
 * The text on screen, kept while its page is open: a turn of the phone must not put another one, built a
 * moment later, where the person was reading. Used from the main thread; gone when the page closes.
 */
private object ShownText {
    var choice: ReportText.Choice? = null
    var built: ReportText.Built? = null
    fun clear() { choice = null; built = null }
}

/** One more at every change of the plugin on this phone (added, off, removed): the buttons elsewhere appear and go with it. */
private val changes = mutableIntStateOf(0)
internal fun communityChanged() { changes.intValue++ }

/** Whether "Report a problem" is offered here: the plugin is added and on. */
@Composable
internal fun communityActive(): Boolean {
    val ctx = LocalContext.current
    val n = changes.intValue
    return remember(n) { Community.offered && AppPlugins.community(ctx).active }
}

@Composable
internal fun CommunityDialog(start: String, onClose: () -> Unit) {
    // Opened anew, not brought back by a turn of the phone: no text from an earlier time is waiting.
    var stack by rememberSaveable { ShownText.clear(); mutableStateOf(start) }
    val pages = stack.split('\n')
    fun close() { ShownText.clear(); onClose() }
    fun back() { if (pages.first().startsWith("report")) ShownText.clear(); if (pages.size > 1) stack = pages.drop(1).joinToString("\n") else close() }
    fun open(page: String) { stack = page + "\n" + stack }
    Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize()) {
            val parts = pages.first().split('|')
            when (parts[0]) {
                "report" -> ReportPage(parts[1].ifEmpty { null }, parts[2].ifEmpty { null }, onBack = ::back, onWhat = { open(CommunityPage.WHAT) }, onUnsure = { stack = CommunityPage.answer(it) }) { stack = CommunityPage.sent(it) }
                "sent" -> SentPage(parts[1], ::close)
                "answer" -> AnswerPage(parts[1], ::back) { ShownText.clear(); stack = CommunityPage.report(about = it) }
                else -> WhatPage(::back) { open(CommunityPage.answer(it)) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Page(title: String, onBack: () -> Unit, closes: Boolean = false, content: @Composable (PaddingValues) -> Unit) {
    ThemedScaffold(topBar = {
        ThemedTopAppBar(
            title = { Text(title) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(if (closes) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
        )
    }) { padding -> Box(Modifier.fillMaxSize().padding(padding).imePadding(), contentAlignment = Alignment.TopCenter) { content(PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp)) } }
}

@Composable
private fun ScrolledPage(title: String, onBack: () -> Unit, closes: Boolean = false, content: @Composable ColumnScope.() -> Unit) = Page(title, onBack, closes) { padding ->
    Column(
        Modifier.widthIn(max = WindowLayout.READABLE_CONTENT).fillMaxSize().verticalScroll(rememberScrollState()).padding(padding),
        verticalArrangement = Arrangement.spacedBy(16.dp), content = content,
    )
}

// ------------------------------------------------------------------ the report

private const val FIRST_LINES = 14
private const val LINES_START = 4

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun ReportPage(job: String?, about: String?, onBack: () -> Unit, onWhat: () -> Unit, onUnsure: (String) -> Unit, onSent: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val community = remember { AppPlugins.community(ctx) }
    var hideNames by rememberSaveable { mutableStateOf(true) }
    var includeLog by rememberSaveable { mutableStateOf(true) }
    var note by rememberSaveable { mutableStateOf("") }
    var whole by rememberSaveable { mutableStateOf(false) }
    var point by rememberSaveable { mutableIntStateOf(-1) }
    var problem by rememberSaveable { mutableStateOf<Int?>(null) }
    var closed by rememberSaveable { mutableStateOf<Int?>(null) }
    var sending by remember { mutableStateOf(false) }
    val choice = ReportText.Choice(hideNames, includeLog, job, about)
    var built by remember { mutableStateOf(ShownText.built.takeIf { ShownText.choice == choice }) }
    val list = rememberLazyListState()

    // Another choice is another text, read from its top; until it is there, there is nothing to approve.
    LaunchedEffect(choice) {
        if (built != null && ShownText.choice == choice) return@LaunchedEffect
        built = null; whole = false; point = -1; problem = null
        var full = false
        val b = withContext(Dispatchers.IO) {
            // Said before the person reads and writes, not after.
            full = community.dayFull
            if (!full && !community.open) community.refreshStatus()
            if (!full && community.open) ReportText.build(ctx.env, AppPlugins.reportSource(ctx), choice) else null
        }
        if (b == null) { closed = if (full) R.string.community_day_full else if (com.xlollx.songport.net.Connectivity.isOffline) R.string.community_offline else R.string.community_unavailable_desc; return@LaunchedEffect }
        closed = null; ShownText.choice = choice; ShownText.built = b; built = b
    }

    closed?.let { why -> return ScrolledPage(stringResource(R.string.community_report), onBack) { Unavailable(why) } }

    val b = built
    val lines = remember(b) { b?.text?.split('\n').orEmpty() }
    val marks = remember(b) { b?.let { linesOf(it) }.orEmpty() }
    fun goTo(i: Int) {
        val at = marks.getOrNull(i) ?: return
        point = i; whole = true
        scope.launch { list.animateScrollToItem(LINES_START + at.line, scrollOffset = -(ctx.resources.displayMetrics.density * 150).toInt()) }
    }

    Page(stringResource(R.string.community_report), onBack) { padding ->
        LazyColumn(Modifier.widthIn(max = WindowLayout.READABLE_CONTENT).fillMaxSize().testTag(COMMUNITY_LIST_TAG), list, padding) {
            item(key = "intro") { Text(stringResource(R.string.community_intro), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 12.dp)) }
            item(key = "choices") {
                PageCard { Column {
                    PrefSwitch(null, stringResource(R.string.community_hide_names), stringResource(R.string.community_hide_names_desc), hideNames, enabled = !sending) { hideNames = it }
                    PrefSwitch(null, stringResource(R.string.community_include_log), stringResource(R.string.community_include_log_desc), includeLog, enabled = !sending) { includeLog = it }
                } }
            }
            item(key = "warning") { PageNote(stringResource(R.string.community_warning), Modifier.padding(vertical = 12.dp), Tone.Warning) }
            stickyHeader(key = "title") {
                // The points stay in reach while the text goes by.
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(vertical = 4.dp)) {
                    Text(stringResource(R.string.community_text_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (b == null) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text(stringResource(R.string.community_building), style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text(stringResource(R.string.community_text_size, b.lines, kb(b.text)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (marks.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                stringResource(R.string.community_points, marks.size) + if (point >= 0) " · ${point + 1}/${marks.size}" else "",
                                style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                            )
                            IconButton(onClick = { goTo(if (point <= 0) marks.size - 1 else point - 1) }) { Icon(Icons.Filled.KeyboardArrowUp, stringResource(R.string.community_point_prev)) }
                            IconButton(onClick = { goTo((point + 1) % marks.size) }) { Icon(Icons.Filled.KeyboardArrowDown, stringResource(R.string.community_point_next)) }
                        }
                    }
                }
            }
            if (b != null) {
                val seen = if (whole || lines.size <= FIRST_LINES + 2) lines.size else FIRST_LINES
                itemsIndexed(lines.subList(0, seen), key = { i, _ -> i }) { i, line ->
                    val here = marks.withIndex().filter { it.value.line == i }
                    val paper = toneBackground(Tone.Warning)
                    val ink = toneContent(Tone.Warning)
                    Text(
                        AnnotatedString(line, here.map { (n, m) -> AnnotatedString.Range(if (n == point) SpanStyle(paper, background = ink, fontWeight = FontWeight.Bold) else SpanStyle(ink, background = paper, fontWeight = FontWeight.Bold), m.from, m.to) }),
                        fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth().clip(when (i) { 0 -> TOP; seen - 1 -> BOTTOM; else -> RectangleShape })
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .padding(start = 12.dp, end = 12.dp, top = if (i == 0) 10.dp else 1.dp, bottom = if (i == seen - 1) 10.dp else 1.dp).testTag(COMMUNITY_LINE_TAG),
                    )
                }
                item(key = "more") {
                    Column {
                        if (seen < lines.size) Text(stringResource(R.string.community_text_more, lines.size - seen), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (lines.size > FIRST_LINES + 2) TextButton(onClick = {
                                whole = !whole
                                if (!whole) { point = -1; scope.launch { list.scrollToItem(LINES_START - 1) } }
                            }) { Text(if (whole) stringResource(R.string.community_read_less) else stringResource(R.string.community_read_all, lines.size)) }
                            CopyButton(b.text)
                        }
                    }
                }
            }
            item(key = "note") {
                Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // The field holds what is sent: a character the report cannot carry never shows in it.
                    OutlinedTextField(
                        note, { note = ReportText.note(it) }, label = { Text(stringResource(R.string.community_note_label)) }, minLines = 2, maxLines = 8, enabled = !sending,
                        prefix = { Text(ReportText.NOTE_LABEL) },
                        supportingText = { Text("${note.length}/${ReportText.MAX_NOTE}") }, modifier = Modifier.fillMaxWidth().testTag(COMMUNITY_NOTE_TAG),
                    )
                    Text(stringResource(R.string.community_note_help), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    problem?.let { PageNote(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, Tone.Error) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), modifier = Modifier.fillMaxWidth()) {
                        TextButton(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) }
                        Button(enabled = b != null && !sending, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                            val text = b ?: return@Button
                            sending = true; problem = null
                            scope.launch {
                                // The very object on screen: nothing is built between the tap and the sending.
                                val said = withContext(Dispatchers.IO) { community.send(text, note) }
                                onMain {
                                    sending = false
                                    when (said) {
                                        is Community.Sent.Ok -> { ShownText.clear(); onSent(said.report.code) }
                                        Community.Sent.Offline -> problem = R.string.community_offline
                                        Community.Sent.Busy -> problem = R.string.community_busy
                                        Community.Sent.NotKept -> problem = R.string.community_not_kept
                                        // Its own page says what is known, and looks for it or withdraws it.
                                        is Community.Sent.Unknown -> { ShownText.clear(); onUnsure(said.report.code) }
                                        Community.Sent.Unavailable -> closed = R.string.community_unavailable_desc
                                        Community.Sent.DayFull -> closed = R.string.community_day_full
                                        Community.Sent.Refused -> closed = R.string.community_refused
                                    }
                                }
                            }
                        }) { Text(stringResource(if (sending) R.string.community_sending else R.string.community_send)) }
                    }
                    TextButton(onClick = onWhat, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.community_what)) }
                }
            }
        }
    }
}

private val TOP = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp)
private val BOTTOM = RoundedCornerShape(bottomStart = 14.dp, bottomEnd = 14.dp)

/** A place to look at, as its line and the characters in it. */
private class Mark(val line: Int, val from: Int, val to: Int)

private fun linesOf(b: ReportText.Built): List<Mark> = b.points.map { p ->
    val start = b.text.lastIndexOf('\n', p.first) + 1
    Mark(b.text.substring(0, start).count { it == '\n' }, p.first - start, p.last + 1 - start)
}

private fun kb(text: String) = maxOf(1, (text.toByteArray(Charsets.UTF_8).size + 512) / 1024)

@Composable
private fun CopyButton(text: String) {
    val ctx = LocalContext.current
    var copied by remember(text) { mutableStateOf(false) }
    TextButton(onClick = {
        copied = runCatching { ctx.getSystemService(ClipboardManager::class.java)!!.setPrimaryClip(ClipData.newPlainText("Trackhop", text)) }.isSuccess
    }, modifier = Modifier.heightIn(min = 48.dp)) {
        Icon(if (copied) Icons.Filled.Check else Icons.Filled.ContentCopy, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
        Text(stringResource(if (copied) R.string.community_copied else R.string.community_copy))
    }
}

/** The database is paused, slow or shut, or refused the text: one line, and the two ways there have always been. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Unavailable(why: Int) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var exportOpen by rememberSaveable { mutableStateOf(false) }
    if (exportOpen) ExportLogDialog(onDismiss = { exportOpen = false }, onPick = { span -> exportOpen = false; scope.launch { exportLog(ctx, span) } })
    PageCard {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.community_unavailable), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(why), style = MaterialTheme.typography.bodyMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                LogAction(Icons.Filled.BugReport, stringResource(R.string.report_issue)) { scope.launch { reportOnGitHub(ctx) } }
                LogAction(Icons.Filled.SaveAlt, stringResource(R.string.diag_export)) { exportOpen = true }
            }
        }
    }
}

// ------------------------------------------------------------------ the code, the answer

@Composable
private fun SentPage(code: String, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val community = remember { AppPlugins.community(ctx) }
    val r = remember { community.report(code) }
    var over by rememberSaveable { mutableStateOf<Int?>(null) }
    ScrolledPage(stringResource(if (r == null || over != null) R.string.community_report else R.string.community_sent_title), onDone, closes = true) {
        over?.let { PageNote(stringResource(it), tone = Tone.Ok) }
        if (r != null && over == null) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                StatusMark(Icons.Filled.MarkEmailRead, Tone.Ok)
                Text(stringResource(R.string.community_your_code), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 12.dp))
                Text(r.shown, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                CopyButton(r.shown)
            }
            PageNote(stringResource(if (r.identical) R.string.community_identical else R.string.community_not_identical), tone = if (r.identical) Tone.Ok else Tone.Error)
            Text(stringResource(R.string.community_code_desc), style = MaterialTheme.typography.bodyMedium)
            PageCard {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.community_expires, day(ctx, r.expires)), style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(R.string.community_expires_desc), style = MaterialTheme.typography.bodyMedium)
                    DeleteButton(code) { over = it }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { Button(onClick = onDone, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.plugins24_done)) } }
    }
}

@Composable
private fun AnswerPage(opened: String, onBack: () -> Unit, onReply: (String) -> Unit) {
    // Another one once a report nobody knew the code of is found.
    var code by rememberSaveable { mutableStateOf(opened) }
    val ctx = LocalContext.current
    val community = remember { AppPlugins.community(ctx) }
    var read by remember { mutableStateOf(community.report(code)?.let { Community.Read(it, true) }) }
    var looking by remember { mutableStateOf(true) }
    var over by rememberSaveable { mutableStateOf<Int?>(null) }
    // The person opened this report: only then its answer is asked for.
    LaunchedEffect(Unit) {
        val now = if (read?.report?.pending == true) null else withContext(Dispatchers.IO) { community.answer(code) }
        onMain { read = now ?: read; looking = false }
    }
    val r = read?.report
    if (r != null && r.pending && over == null) { PendingPage(r, onBack, onFound = { read = it; code = it.report.code }) { over = it }; return }
    // The name of one that was withdrawn before it was found is nobody's code: it is not shown.
    ScrolledPage(if (r?.pending == true) stringResource(R.string.community_report) else SentReport.shown(code), onBack) {
        if (r == null || over != null) { PageNote(stringResource(over ?: R.string.community_gone)); return@ScrolledPage }
        Text(stringResource(R.string.community_sent_on, day(ctx, r.sentAt), kb(r.text), day(ctx, r.expires)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PageCard {
            Column(Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.community_answer_title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val a = r.answer
                when {
                    r.gone -> Text(stringResource(R.string.community_gone))
                    a != null -> {
                        Text(stateText(ctx, a), style = MaterialTheme.typography.titleMedium)
                        questionText(ctx, a)?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                        a.on?.let { Text(stringResource(R.string.community_answer_on, day(ctx, it)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    looking -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    read?.fresh == true -> Text(stringResource(R.string.community_answer_none))
                }
                if (!looking && read?.fresh == false) Text(stringResource(R.string.community_answer_stale), style = MaterialTheme.typography.bodySmall)
                if (a?.state == CommunityAnswer.State.NEED_INFO && !r.gone && community.active) Button(onClick = { onReply(code) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.community_answer_reply)) }
            }
        }
        PageNote(stringResource(R.string.community_answer_safety))
        SentText(r)
        if (!r.gone) DeleteButton(code) { over = it }
    }
}

/** A report whose answer never came: nobody here knows whether it arrived. It is looked for when the person says so, and can be withdrawn as any other. */
@Composable
private fun PendingPage(opened: SentReport, onBack: () -> Unit, onFound: (Community.Read) -> Unit, onDeleted: (Int) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var r by remember { mutableStateOf(opened) }
    var said by rememberSaveable { mutableStateOf<Int?>(null) }
    var looking by remember { mutableStateOf(false) }
    ScrolledPage(stringResource(if (r.gone) R.string.community_not_arrived else R.string.community_pending), onBack) {
        Text(day(ctx, r.sentAt) + " · ${kb(r.text)} KB", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PageNote(stringResource(if (r.gone) R.string.community_never_arrived else said ?: R.string.community_unknown_outcome), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, if (r.gone) Tone.Neutral else Tone.Warning)
        if (!r.gone) Button(enabled = !looking, modifier = Modifier.heightIn(min = 48.dp), onClick = {
            looking = true
            scope.launch {
                val read = withContext(Dispatchers.IO) { AppPlugins.community(ctx).answer(r.code) }
                onMain {
                    looking = false
                    when {
                        read == null -> onDeleted(R.string.community_gone)
                        !read.report.pending -> onFound(read)
                        else -> { r = read.report; said = if (read.fresh) R.string.community_not_there_yet else R.string.community_not_looked }
                    }
                }
            }
        }) { Text(stringResource(R.string.community_look)) }
        SentText(r)
        if (!r.gone) DeleteButton(r.code) { onDeleted(it) }
    }
}

/** The text that left, and the note, folded. */
@Composable
private fun SentText(r: SentReport) {
    var textOpen by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { textOpen = !textOpen }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(if (textOpen) R.string.community_read_less else R.string.community_see_text)) }
    if (textOpen) {
        r.note?.let { Text(stringResource(R.string.community_note_label), style = MaterialTheme.typography.labelLarge); Text(it, style = MaterialTheme.typography.bodyMedium) }
        Text(r.text, fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(12.dp))
    }
}

/** Deletes the report at once, from here: it stays, and says so, when the database cannot be asked. */
@Composable
private fun DeleteButton(code: String, onDeleted: (Int) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ask by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf<Int?>(null) }
    failed?.let { PageNote(stringResource(it), Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, Tone.Error) }
    OutlinedButton(onClick = { ask = true }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.community_delete_mine), color = MaterialTheme.colorScheme.error) }
    if (ask) FitDialog(
        onDismissRequest = { ask = false },
        text = { Text(stringResource(R.string.community_delete_confirm)) },
        confirmButton = {
            TextButton(onClick = {
                ask = false; busy = true; failed = null
                scope.launch {
                    val d = withContext(Dispatchers.IO) { AppPlugins.community(ctx).delete(code) }
                    onMain {
                        busy = false
                        when (d) {
                            Community.Deleted.DONE -> onDeleted(R.string.community_deleted)
                            Community.Deleted.GONE -> onDeleted(R.string.community_gone)
                            Community.Deleted.OFFLINE -> failed = R.string.community_delete_offline
                            Community.Deleted.FAILED -> failed = R.string.community_delete_failed
                            Community.Deleted.NOT_YET -> failed = R.string.community_not_there_yet
                            Community.Deleted.NEVER_ARRIVED -> onDeleted(R.string.community_never_arrived)
                        }
                    }
                }
            }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { ask = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun stateText(ctx: Context, a: CommunityAnswer): String = when (a.state) {
    CommunityAnswer.State.RECEIVED -> ctx.getString(R.string.community_state_received)
    CommunityAnswer.State.LOOKING -> ctx.getString(R.string.community_state_looking)
    CommunityAnswer.State.NEED_INFO -> ctx.getString(R.string.community_state_need_info)
    CommunityAnswer.State.FIXED -> ctx.getString(R.string.community_state_fixed, a.fixedIn ?: "…")
    CommunityAnswer.State.KNOWN -> ctx.getString(R.string.community_state_known)
    CommunityAnswer.State.NOT_A_BUG -> ctx.getString(R.string.community_state_not_a_bug)
    CommunityAnswer.State.CLOSED -> ctx.getString(R.string.community_state_closed)
    CommunityAnswer.State.NEWER -> ctx.getString(R.string.community_state_newer)
}

private val QUESTIONS = listOf(
    R.string.community_question_1, R.string.community_question_2, R.string.community_question_3, R.string.community_question_4,
    R.string.community_question_5, R.string.community_question_6, R.string.community_question_7, R.string.community_question_8,
)

/** The question in this app's own words; one that only a newer Trackhop knows says to update. */
private fun questionText(ctx: Context, a: CommunityAnswer): String? = a.question?.let { QUESTIONS.getOrNull(it - 1) }?.let(ctx::getString)
    ?: ctx.getString(R.string.community_state_newer).takeIf { a.unknownQuestion && a.state != CommunityAnswer.State.NEWER }

private fun day(ctx: Context, iso: String): String =
    runCatching { LocalDate.parse(iso).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(ctx.resources.configuration.locales[0])) }.getOrDefault(iso)

private fun day(ctx: Context, epoch: Long): String = day(ctx, Instant.ofEpochMilli(epoch).atZone(ZoneId.systemDefault()).toLocalDate().toString())

// ------------------------------------------------------------------ what is sent

@Composable
private fun WhatPage(onBack: () -> Unit, onReport: (String) -> Unit) {
    val ctx = LocalContext.current
    val community = remember { AppPlugins.community(ctx) }
    val sent = community.sent()
    ScrolledPage(stringResource(R.string.community_what), onBack) {
        PrefSection(stringResource(R.string.community_already_sent), accent = JobColor.PINK) {
            if (sent.isEmpty()) PrefBlock(indent = false) { Text(stringResource(R.string.community_sent_none), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 8.dp)) }
            sent.forEach { r ->
                val title = if (r.pending) stringResource(if (r.gone) R.string.community_not_arrived else R.string.community_pending) else r.shown
                PrefRow(Icons.Filled.Forum, title, listOfNotNull(day(ctx, r.sentAt), "${kb(r.text)} KB", r.answer?.let { stateText(ctx, it) }).joinToString(" · ")) { onReport(r.code) }
            }
        }
        Points(R.string.community_leaves, R.string.community_leaves_1, R.string.community_leaves_2, R.string.community_leaves_3, R.string.community_leaves_4, R.string.community_leaves_5, R.string.community_leaves_6, R.string.community_leaves_7)
        Points(R.string.community_never, R.string.community_never_1, R.string.community_never_2, R.string.community_never_3, R.string.community_never_4, yes = false)
        Words(R.string.community_where, R.string.community_where_1, R.string.community_where_2)
        Words(R.string.community_how_long, R.string.community_how_long_1, R.string.community_how_long_2)
        Words(R.string.community_ip, R.string.community_ip_1)
        PrefSection(stringResource(R.string.community_check)) {
            PrefRow(null, stringResource(R.string.community_check_text), trailing = { ExternalMark() }) { openUrl(ctx, CommunityLinks.TEXT) }
            PrefRow(null, stringResource(R.string.community_check_database), trailing = { ExternalMark() }) { openUrl(ctx, CommunityLinks.DATABASE) }
        }
    }
}

@Composable
private fun Points(title: Int, vararg texts: Int, yes: Boolean = true) = PrefSection(stringResource(title)) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { texts.forEach { Bullet(it, yes) } }
}

@Composable
private fun Bullet(text: Int, yes: Boolean) = Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Icon(if (yes) Icons.Filled.Check else Icons.Filled.Close, null, Modifier.padding(top = 2.dp).size(18.dp), tint = if (yes) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
    Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Words(title: Int, vararg texts: Int) = PrefSection(stringResource(title)) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { texts.forEach { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) } }
}

// ------------------------------------------------------------------ on the plugins page

/** Its section in Settings › Web plugins: a line of the catalogue until it is added, then its switch and its pages. */
@Composable
internal fun CommunitySection(version: Any?, offered: Boolean, onAdd: () -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { AppPlugins.store(ctx) }
    val scope = rememberCoroutineScope()
    fun changed() { communityChanged(); onChanged() }
    val installed = remember(version) { store.get(Community.ID) }
    if (!Community.offered || installed == null && !offered) return
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    var removeOpen by rememberSaveable { mutableStateOf(false) }
    page?.let { CommunityDialog(it) { page = null } }
    if (removeOpen) RemoveDialog({ removeOpen = false }, ::changed)
    PrefSection("Trackhop Community", description = stringResource(R.string.community_official) + " · " + stringResource(R.string.community_desc), accent = JobColor.PINK) {
        if (installed == null) PrefRow(Icons.Filled.Extension, stringResource(R.string.plugins24_add), onClick = onAdd)
        else {
            PrefSwitch(Icons.Filled.Extension, "Trackhop Community", if (installed.delisted) stringResource(R.string.plugins24_delisted) else null, installed.enabled && !installed.delisted, enabled = !installed.delisted) { on ->
                scope.launch { withContext(Dispatchers.IO) { runCatching { store.setEnabled(Community.ID, on) } }; changed() }
            }
            if (communityActive()) PrefRow(Icons.Filled.BugReport, stringResource(R.string.community_report)) { page = CommunityPage.report() }
        }
        PrefRow(Icons.Filled.Forum, stringResource(R.string.community_what), if (installed != null) stringResource(R.string.community_already_sent) else null) { page = CommunityPage.WHAT }
        if (installed != null) PrefRow(null, stringResource(R.string.plugins24_remove), danger = true, chevron = false) { removeOpen = true }
    }
}

/** The yes, once: what adding it does and does not do. It only turns the button on. */
@Composable
internal fun CommunityConsent(onDismiss: () -> Unit, onAdd: () -> Unit) = FitDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.community_sheet_title)) },
    text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.community_sheet_by), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.community_can), style = MaterialTheme.typography.titleSmall)
            Bullet(R.string.community_can_1, true); Bullet(R.string.community_can_2, true)
            Text(stringResource(R.string.community_cannot), style = MaterialTheme.typography.titleSmall)
            Bullet(R.string.community_cannot_1, false); Bullet(R.string.community_cannot_2, false); Bullet(R.string.community_cannot_3, false)
            Text(stringResource(R.string.community_sheet_where), style = MaterialTheme.typography.bodyMedium)
        }
    },
    confirmButton = { Button(onClick = onAdd) { Text(stringResource(R.string.plugins24_add)) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
)

/** Removing it: what happens to the reports sent is chosen first. One that could not be deleted keeps the plugin, so that it can still be. */
@Composable
private fun RemoveDialog(onDismiss: () -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val community = remember { AppPlugins.community(ctx) }
    var n by remember { mutableIntStateOf(community.sent().size) }
    var reports by rememberSaveable { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var left by rememberSaveable { mutableIntStateOf(0) }
    FitDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.plugins24_remove) + " · Trackhop Community") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (n > 0) {
                    CheckRow(stringResource(R.string.community_remove_sent, n), reports, !busy) { reports = it }
                    Text(stringResource(R.string.community_remove_keep), style = MaterialTheme.typography.bodySmall)
                }
                if (left > 0) PageNote(stringResource(R.string.community_remove_partial, left), Modifier.semantics { liveRegion = LiveRegionMode.Assertive }, Tone.Error)
            }
        },
        confirmButton = {
            TextButton(enabled = !busy, onClick = {
                busy = true
                scope.launch {
                    val kept = withContext(Dispatchers.IO) {
                        val failed = if (reports) community.deleteAll() else 0
                        if (failed == 0) { AppPlugins.store(ctx).remove(Community.ID); com.xlollx.songport.sync.Scheduler.applyPluginList(ctx) }
                        failed
                    }
                    onMain {
                        left = kept; busy = false
                        if (left == 0) { onDismiss(); onChanged() } else n = community.sent().size
                    }
                }
            }) { Text(stringResource(R.string.plugins24_remove), color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun CheckRow(text: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, enabled, Role.Checkbox, onChange), verticalAlignment = Alignment.CenterVertically,
) { Checkbox(checked, null, enabled = enabled); Spacer(Modifier.width(10.dp)); Text(text, style = MaterialTheme.typography.bodyMedium) }
