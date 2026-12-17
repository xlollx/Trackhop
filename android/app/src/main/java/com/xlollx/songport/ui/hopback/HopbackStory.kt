package com.xlollx.songport.ui.hopback

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.CropSquare
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.xlollx.songport.R
import com.xlollx.songport.sync.HopbackDeck
import com.xlollx.songport.sync.HopbackDeck.Card
import com.xlollx.songport.sync.Wrapped
import com.xlollx.songport.ui.Cards
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** The width of the sheet the cards are laid out on; the story scales it to the screen. */
internal const val SHEET_W = 360f
internal const val SHEET_H = 640f

/** Every picture a Hopback's cards can show: its covers, its top artists' and top songs'. */
internal fun storyImages(w: Wrapped.Saved): List<String> =
    (w.covers + w.topArtists.mapNotNull { it.cover } + w.topTracks.map { it.cover }).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

/**
 * The Hopback as a story, over the whole screen: one 9:16 card at a time, fitted to the screen, the
 * progress on top (its record dot hops to the next card). Tap the right of a card for the next one, the
 * left for the one before, swipe either way; hold to pause the animations. Below the card: close, and
 * share this card (the label also as a square). Closing goes back to the Hopback's page.
 */
@Composable
internal fun HopbackStoryDialog(w: Wrapped.Saved, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        HopbackStory(w, onClose)
    }
}

@Composable
internal fun HopbackStory(saved: Wrapped.Saved, onClose: () -> Unit) {
    val ctx = LocalContext.current
    // Its songs and artists as the cards say them: a video's title made plain ("Artist - "Song" (Official Video)").
    val w = remember(saved) { HopbackDeck.tidy(saved) }
    // The label's look, the user's: kept with the settings, so the page's share and the next story use it too.
    val store = remember { com.xlollx.songport.data.Store.get(ctx) }
    val data by store.state.collectAsState()
    val look = labelLook(data.settings)
    val locale = remember { ctx.resources.configuration.locales[0] }
    val cards = remember(w) { HopbackDeck.cards(w) }
    var images by remember(w.id) { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }
    LaunchedEffect(w.id) {
        kotlinx.coroutines.coroutineScope {
            storyImages(w).map { url -> async { url to Cards.bitmap(url, 400) } }.forEach { d ->
                val (url, b) = d.await()
                if (b != null) images = images + (url to b.asImageBitmap())
            }
        }
    }
    val guess = rememberSaveable(w.id) { mutableStateOf<Int?>(null) }
    val story = StoryScope(w, cards, images, locale, guess)
    val label = remember(w, locale) { HopbackLabel.content(ctx, w, locale) }
    val pager = rememberPagerState { cards.size }
    val scope = rememberCoroutineScope()
    var paused by remember { mutableStateOf(false) }
    val motion = !reducedMotion()
    val layers = remember { HashMap<Int, GraphicsLayer>() }
    var sharing by remember { mutableStateOf(false) }
    // The card being shared, held at its last frame while its picture is taken.
    val ended = remember { mutableStateOf(-1) }
    fun go(to: Int) {
        if (to in cards.indices) scope.launch { if (motion) pager.animateScrollToPage(to) else pager.scrollToPage(to) }
        else if (to >= cards.size) onClose()
    }
    // The label as a video: made off the main thread, its progress shown in place of the buttons, cancellable.
    var video by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val videoDone = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    fun makeVideo() {
        if (sharing || video != null) return
        videoDone.floatValue = 0f
        video = scope.launch {
            val dir = Cards.shareDir(ctx)
            val out = java.io.File(dir, VideoPlan.fileName(w.year, tape = look.tape(label) != null))
            val part = java.io.File(dir, "making-" + out.name)
            try {
                withContext(Dispatchers.Default) { HopbackVideo.make(ctx, label, look, part) { videoDone.floatValue = it } }
                out.delete()
                if (!part.renameTo(out)) throw HopbackVideo.Failed("rename")
                Cards.shareFile(ctx, out, VideoPlan.MIME)
            } catch (e: kotlinx.coroutines.CancellationException) {
                part.delete(); throw e
            } catch (e: Exception) {
                // No video on this phone: said, and the picture shared in its place.
                part.delete()
                android.util.Log.w("HopbackVideo", "video failed", e)
                android.widget.Toast.makeText(ctx, R.string.hopback_card_video_failed, android.widget.Toast.LENGTH_LONG).show()
                val bmp = withContext(Dispatchers.Default) { HopbackLabel.story(ctx, label, look) }
                Cards.share(ctx, bmp, "trackhop-hopback-label")
            } finally { video = null }
        }
    }
    fun share(square: Boolean = false) {
        if (sharing) return
        sharing = true
        val page = pager.currentPage
        scope.launch {
            try {
                val bmp = if (cards[page] == Card.LABEL) withContext(Dispatchers.Default) {
                    if (square) HopbackLabel.square(ctx, label, look) else HopbackLabel.story(ctx, label, look)
                } else layers[page]?.let { layer ->
                    // Its last frame, not one in the middle of a roll or a flip: drawn again before it is taken.
                    ended.value = page
                    androidx.compose.runtime.withFrameNanos { }
                    androidx.compose.runtime.withFrameNanos { }
                    picture(layer)
                }
                if (bmp != null) Cards.share(ctx, bmp, "trackhop-hopback-" + cards[page].name.lowercase() + if (square) "-square" else "")
            } finally { sharing = false; ended.value = -1 }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 8.dp)) {
            val bar = 56.dp
            val cardW = min(maxWidth, (maxHeight - bar - 8.dp) * (SHEET_W / SHEET_H))
            val cardH = cardW * (SHEET_H / SHEET_W)
            val k = cardW.value / SHEET_W
            val barW = maxOf(cardW, minOf(maxWidth, 344.dp))
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(cardW, cardH).clip(RoundedCornerShape(28.dp * k))) {
                    HorizontalPager(pager, Modifier.fillMaxSize(), key = { cards[it] }) { page ->
                        val atEnd = remember(page) { androidx.compose.runtime.derivedStateOf { ended.value == page } }
                        val clock = rememberCardClock(active = pager.settledPage == page, paused = paused, motion = motion, ended = atEnd)
                        val layer = rememberGraphicsLayer()
                        layers[page] = layer
                        Box(
                            Modifier.fillMaxSize()
                                .drawWithContent { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) }
                                .pointerInput(page, cards.size) {
                                    detectTapGestures(
                                        onPress = {
                                            // Held: the animations stop until it is let go.
                                            val hold = scope.launch { delay(220); paused = true }
                                            tryAwaitRelease()
                                            hold.cancel(); paused = false
                                        },
                                        onLongPress = { },
                                        onTap = { o -> go(if (o.x < size.width * 0.3f) page - 1 else page + 1) },
                                    )
                                },
                        ) {
                            Sheet(cardW) {
                                HopbackCard(cards[page], story, clock, label, look, onLook = { l ->
                                    store.updateSettings { it.copy(hopbackLabelDark = l.dark, hopbackLabelInk = l.ink, hopbackLabelSongs = l.songs, hopbackLabelTape = l.tape) }
                                }, onSkip = { go(page + 1) })
                            }
                        }
                    }
                    Sheet(cardW) { Progress(pager, cards.size, motion) }
                }
                // The bar under the card; under the label at least 344 wide (a 360 screen's), so its three actions fit.
                val wide = cards.getOrNull(pager.currentPage) == Card.LABEL || video != null
                Row(Modifier.width(if (wide) barW else cardW).height(bar).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, stringResource(R.string.hopback_card_close), tint = Color.White) }
                    val making = video
                    if (making != null) {
                        // Making the video: how far, and a way out.
                        Column(Modifier.weight(1f).padding(start = 4.dp, end = 8.dp)) {
                            Text(stringResource(R.string.hopback_card_video_making), color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(progress = { videoDone.floatValue }, modifier = Modifier.fillMaxWidth(), color = Color.White, trackColor = Color.White.copy(alpha = 0.25f))
                        }
                        TextButton(onClick = { making.cancel() }) { Text(stringResource(R.string.cancel), color = Color.White) }
                    } else {
                        Spacer(Modifier.weight(1f))
                        if (cards.getOrNull(pager.currentPage) == Card.LABEL) {
                            BarAction(Icons.Outlined.CropSquare, stringResource(R.string.hopback_card_share_square), enabled = !sharing) { share(square = true) }
                            BarAction(Icons.Outlined.Videocam, stringResource(R.string.hopback_card_video), enabled = !sharing) { makeVideo() }
                            Spacer(Modifier.width(6.dp))
                        }
                        FilledTonalButton(onClick = { share() }, enabled = !sharing, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                            Icon(Icons.Filled.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.hopback_card_share), maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/** A small action of the bar: a line icon over its name, 72 wide (the label's Square and Video beside Share). */
@Composable
private fun BarAction(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, enabled: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.width(72.dp).height(48.dp).clip(RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        val tint = Color.White.copy(alpha = if (enabled) 1f else 0.5f)
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(2.dp))
        Text(text, color = tint, fontSize = 11.5.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** [content] laid out on the 360 × 640 sheet, scaled to [width]. */
@Composable
private fun Sheet(width: Dp, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    val k = width.value / SHEET_W
    CompositionLocalProvider(LocalDensity provides Density(d.density * k, fontScale = 1f)) {
        Box(Modifier.size(SHEET_W.dp, SHEET_H.dp)) { content() }
    }
}

/** What the layer of a card holds, as a 1080 × 1920 picture to share. */
private suspend fun picture(layer: GraphicsLayer): Bitmap? = runCatching {
    val img = layer.toImageBitmap().asAndroidBitmap()
    val soft = if (img.config == Bitmap.Config.HARDWARE) img.copy(Bitmap.Config.ARGB_8888, false) else img
    withContext(Dispatchers.Default) { Bitmap.createScaledBitmap(soft, 1080, 1920, true) }
}.getOrNull()

/**
 * The story's progress: a thin segment per card (lit up to the one on show) and, at the end of the lit
 * ones, a small record raised like the wordmark's o, which hops in an arc onto the next segment as the
 * card changes.
 */
@Composable
private fun Progress(pager: PagerState, count: Int, motion: Boolean) {
    val at = remember { Animatable(pager.currentPage.toFloat()) }
    var from by remember { mutableStateOf(pager.currentPage.toFloat()) }
    LaunchedEffect(pager.currentPage) {
        from = at.value
        if (motion) at.animateTo(pager.currentPage.toFloat(), tween(700, delayMillis = 150, easing = EaseHop)) else at.snapTo(pager.currentPage.toFloat())
    }
    val desc = stringResource(R.string.hopback_card_progress, pager.currentPage + 1, count)
    Canvas(Modifier.fillMaxWidth().height(30.dp).semantics { contentDescription = desc }) {
        val u = density
        val left = 16 * u
        val gap = 4 * u
        val seg = (size.width - 2 * left - gap * (count - 1)) / count
        val y = 14 * u
        for (i in 0 until count) {
            val x = left + i * (seg + gap)
            drawRoundRect(Color.White.copy(alpha = if (i <= pager.currentPage) 0.9f else 0.26f), Offset(x, y), Size(seg, 3 * u), CornerRadius(2 * u))
        }
        // The dot: at the end of the current segment, hopping between them.
        val v = at.value
        val span = abs(pager.currentPage - from).coerceAtLeast(0.0001f)
        val f = (abs(v - from) / span).coerceIn(0f, 1f)
        val lift = if (motion) -11 * u * sin(PI.toFloat() * f) else 0f
        val c = Offset(left + v * (seg + gap) + seg, y + 1.5f * u + lift)
        drawCircle(Color.Black.copy(alpha = 0.35f), 7.5f * u, c + Offset(0f, 2 * u))
        drawCircle(Color.White.copy(alpha = 0.92f), 7.9f * u, c)
        drawCircle(Color(0xFF141416), 6.5f * u, c)
        drawCircle(Color(0xFF2C2C31), 4.9f * u, c, style = Stroke(0.4f * u))
        drawCircle(Color(0xFFC23552), 3.4f * u, c)
        drawCircle(Color(0xFF0A0A0B), 1.1f * u, c)
    }
}

/**
 * The label's look the user chose ([com.xlollx.songport.data.Settings]): dark or light, its colour, and whether the
 * picture is the cassette of the top songs (in which style) or the record.
 */
internal fun labelLook(s: com.xlollx.songport.data.Settings): HopbackLabel.Look =
    HopbackLabel.Look(
        s.hopbackLabelDark, HopbackLabel.INKS.firstOrNull { it.key == s.hopbackLabelInk }?.key ?: HopbackLabel.INKS.first().key,
        songs = s.hopbackLabelSongs, tape = Tape.Style.of(s.hopbackLabelTape).key,
    )

/** The picture shared from the Hopback's page: the label (or the cassette, as chosen on the story), 9:16 and 1:1, in the [look] chosen there. */
internal suspend fun labelPictures(ctx: Context, w: Wrapped.Saved, look: HopbackLabel.Look = HopbackLabel.Look()): Map<Cards.Format, Bitmap> = withContext(Dispatchers.Default) {
    val k = HopbackLabel.content(ctx, HopbackDeck.tidy(w))
    mapOf(Cards.Format.STORY to HopbackLabel.story(ctx, k, look), Cards.Format.SQUARE to HopbackLabel.square(ctx, k, look))
}
