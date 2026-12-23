package com.xlollx.songport.ui.hopback

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.xlollx.songport.R
import com.xlollx.songport.sync.CoverArt
import com.xlollx.songport.sync.HopbackDeck
import com.xlollx.songport.sync.HopbackDeck.Card
import com.xlollx.songport.sync.Listening
import com.xlollx.songport.sync.Wrapped
import com.xlollx.songport.ui.ArtistAvatar
import com.xlollx.songport.ui.ServiceLogo
import com.xlollx.songport.ui.periodLabel
import com.xlollx.songport.ui.wrappedSourceLine
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * What every card of a Hopback's story reads: the Hopback, its cards, the pictures loaded so far (by
 * address), the guess of "Drop the needle" (the index of the record picked, kept across the cards).
 * Cards are laid out on a 360 × 640 sheet (the story scales it to the screen).
 */
internal class StoryScope(
    val w: Wrapped.Saved,
    val cards: List<Card>,
    val images: Map<String, ImageBitmap>,
    val locale: Locale,
    val guess: MutableState<Int?>,
) {
    val count: Int get() = cards.size
    fun number(c: Card): Int = cards.indexOf(c) + 1
    fun image(url: String?): ImageBitmap? = url?.takeIf { it.isNotBlank() }?.let { images[it] }
    val covers: List<ImageBitmap> get() = w.covers.mapNotNull { images[it] }
    /** The [i]th cover kept (wrapping round), for a card's ground; null with none loaded. */
    fun cover(i: Int): ImageBitmap? = covers.takeIf { it.isNotEmpty() }?.let { it[i % it.size] }
    fun format(n: Number): String = NumberFormat.getIntegerInstance(locale).format(n)
    val service: Wrapped.Service? get() = w.services.firstOrNull()
}

// ---------------------------------------------------------------------------------------- type

private fun disp(size: TextUnit, weight: FontWeight = FontWeight.SemiBold, lineHeight: TextUnit = TextUnit.Unspecified, spacing: TextUnit = TextUnit.Unspecified) =
    TextStyle(fontFamily = Outfit, fontWeight = weight, fontSize = size, lineHeight = lineHeight, letterSpacing = spacing)

private fun body(size: TextUnit, lineHeight: TextUnit = TextUnit.Unspecified, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = FontFamily.Default, fontWeight = weight, fontSize = size, lineHeight = lineHeight)

internal val TitleStyle = disp(30.sp, FontWeight.Bold, 32.4.sp, (-0.015).em)

/** [text] with [part] (where it is in it) in [color] and semi-bold: the figure a sentence is about. */
internal fun accented(text: String, part: String, color: Color): AnnotatedString = buildAnnotatedString {
    val i = if (part.isEmpty()) -1 else text.indexOf(part)
    if (i < 0) { append(text); return@buildAnnotatedString }
    append(text.substring(0, i))
    withStyle(SpanStyle(color = color, fontWeight = FontWeight.SemiBold)) { append(part) }
    append(text.substring(i + part.length))
}

/** The tones of a card from [cover] (else from [name]), computed once per picture. */
@Composable
internal fun rememberTones(cover: ImageBitmap?, name: String): CardTones =
    remember(cover, name) { CardTones.of(cover?.asAndroidBitmap(), name) }

// ---------------------------------------------------------------------------------------- pieces

/** A card's ground and its inner sheet (the mockup's padding: 42 at the top, under the progress, 24 around). */
@Composable
internal fun CardSheet(ground: Brush, glow: (androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(ground).drawBehind { glow?.invoke(this) }) {
        Column(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 42.dp, bottom = 24.dp), content = content)
    }
}

@Composable
internal fun Eyebrow(text: String, color: Color, service: Wrapped.Service? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (service != null) { ServiceLogo(service.serviceId, service.color.takeIf { it != 0L }, service.name, 16.dp); Spacer(Modifier.width(8.dp)) }
        Text(text, style = disp(13.sp, FontWeight.Medium, 15.6.sp), color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun CardTitle(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(text, style = TitleStyle, color = color, modifier = modifier.padding(top = 10.dp, bottom = 6.dp).semantics { heading() }, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun CardSub(text: String, color: Color) {
    Text(text, style = body(14.5.sp, 21.sp), color = color)
}

/** Where Hopback lives, by its wordmark on every card: a card shared on its own still says whose it is (the site's SITE). */
internal const val HOPBACK_SITE = "trackhop.org/hopback"

/** The site alone, where [HOPBACK_SITE] does not fit (a record's rim, a cassette's print). */
internal const val HOPBACK_SITE_SHORT = "trackhop.org"

/** [HOPBACK_SITE] in small type, on one line. */
@Composable
internal fun SiteText(color: Color, size: TextUnit = 12.sp, modifier: Modifier = Modifier) {
    Text(HOPBACK_SITE, style = disp(size, FontWeight.Medium, spacing = 0.01.em), color = color, maxLines = 1, softWrap = false, modifier = modifier)
}

/**
 * The foot of a card: the small wordmark and [HOPBACK_SITE] on the left, "n / N" on the right. With [start] in the
 * wordmark's place the site goes by the counter, unless [site] is false (the card shows it by its big wordmark).
 * The site and the counter keep their width; [start] has what is left.
 */
@Composable
internal fun ColumnScope.CardFoot(s: StoryScope, card: Card, ink: Color, muted: Color, site: Boolean = true, start: (@Composable () -> Unit)? = null) {
    Spacer(Modifier.weight(1f))
    FootRow(s, card, ink, muted, site = site, start = start)
}

/** [CardFoot]'s row, for a card that places it itself. */
@Composable
internal fun FootRow(s: StoryScope, card: Card, ink: Color, muted: Color, modifier: Modifier = Modifier, site: Boolean = true, start: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            if (start != null) start() else Row(verticalAlignment = Alignment.CenterVertically) {
                HopWordmark(13.dp, ink.copy(alpha = 0.9f))
                Spacer(Modifier.width(8.dp))
                SiteText(muted)
            }
        }
        Spacer(Modifier.width(12.dp))
        if (start != null && site) { SiteText(muted); Spacer(Modifier.width(10.dp)) }
        Text("${s.number(card)} / ${s.count}", style = disp(12.sp, FontWeight.Medium), color = muted, maxLines = 1, softWrap = false, modifier = Modifier.clearAndSetSemantics { })
    }
}

/** A square cover with a soft edge; a plain tile of [fallback] while there is none. */
@Composable
internal fun CoverTile(image: ImageBitmap?, fallback: Color, size: androidx.compose.ui.unit.Dp, radius: androidx.compose.ui.unit.Dp = 6.dp, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(radius)
    Box(modifier.size(size).clip(shape).background(fallback).border(1.dp, Color.White.copy(alpha = 0.08f), shape)) {
        if (image != null) Image(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/** The colours a missing cover is drawn in: the name's own palette ([CoverArt.namePalette]). */
internal fun nameColour(name: String, i: Int = 0): Color = Color(CoverArt.namePalette(name).let { it[i % it.size] })

/** A thin bar of [fraction], as the lists' share of the first. */
@Composable
internal fun ShareBar(fraction: Float, color: Color, track: Color) {
    Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(track)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0.04f, 1f)).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(color))
    }
}

/** A row coming in with [index] (90 ms apart, from 250 ms): faded and raised by 10 until its time. */
internal fun Modifier.staggered(clock: CardClock, index: Int, start: Long = 250): Modifier = shownAt(clock, start + index * 90L, 550)

/** Faded and raised by [rise] until [at] ms, then in over [duration]. */
internal fun Modifier.shownAt(clock: CardClock, at: Long, duration: Long, rise: Float = 10f): Modifier = graphicsLayer {
    val p = EaseOutQuick.transform(clock.progress(at, duration))
    alpha = p; translationY = (1 - p) * rise * density
}

/**
 * The lists' countdown (the site's countdown()): when each of [rows] rows comes in, ms from the card's start (0: the
 * No. 1). The last first, 650 ms apart, the No. 1 after a longer pause; without motion the clock is at its end, all shown.
 */
internal fun listReveal(rows: Int): List<Long> = List(rows) { k -> 300L + (rows - 1 - k) * 650L + if (k == 0 && rows > 1) 350L else 0L }

// ---------------------------------------------------------------------------------------- 01 Rewind

@Composable
internal fun RewindCard(s: StoryScope, clock: CardClock) {
    val ctx = LocalContext.current
    val w = s.w
    val first = s.cover(0)
    val a = rememberTones(first, w.topArtist ?: w.id)
    val b = rememberTones(s.cover(1), (w.topArtists.getOrNull(1)?.name ?: w.id) + "b")
    val c = rememberTones(s.cover(2), (w.topArtists.getOrNull(2)?.name ?: w.id) + "c")
    val ground = Brush.verticalGradient(listOf(a.top, mix(b.top, a.bottom, 0.5f), c.bottom))
    CardSheet(ground, glow = {
        drawCircle(Brush.radialGradient(listOf(c.top.copy(alpha = 0.55f), Color.Transparent), center = Offset(size.width * 0.85f, size.height * 0.08f), radius = size.width * 0.9f),
            radius = size.width * 0.9f, center = Offset(size.width * 0.85f, size.height * 0.08f))
    }) {
        Eyebrow(wrappedSourceLine(ctx, w), a.muted, s.service)
        Box(Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 6.dp).height(236.dp).clearAndSetSemantics { }) {
            // The record slides out of the sleeve, spinning at 33⅓.
            val slide = EaseOutQuick.transform(clock.progress(300, 1400))
            Canvas(Modifier.offset(x = 112.dp, y = 22.dp).size(188.dp).graphicsLayer { translationX = -(1 - slide) * 90 * density }) {
                record(center, size.minDimension / 2, clock.turn(33.3f), Vinyl.crimson, labelFraction = 0.38f)
            }
            Sleeve(s, Modifier.offset(x = 4.dp, y = 18.dp).size(196.dp).graphicsLayer { rotationZ = -5f })
        }
        Column(Modifier.padding(top = 4.dp), horizontalAlignment = Alignment.End) {
            HopWordmark(78.dp, a.ink, clock = clock)
            SiteText(a.muted, 13.sp, Modifier.padding(top = 6.dp))
        }
        val allTime = stringResource(R.string.discover_wrapped_period_all)
        Text(
            accented(HopbackLabel.heading(w, stringResource(R.string.hopback_subtitle), allTime), HopbackLabel.span(w, allTime), a.accent),
            style = disp(21.sp, FontWeight.Medium, 25.sp), color = a.ink, modifier = Modifier.padding(top = 14.dp, bottom = 10.dp),
        )
        val source = s.service?.name.orEmpty()
        CardSub(when {
            w.listening -> stringResource(R.string.hopback_card_rewind_lead_listening, source)
            w.services.size == 1 -> stringResource(R.string.hopback_card_rewind_lead_library, source)
            else -> stringResource(R.string.hopback_card_rewind_lead_playlists)
        }, a.muted)
        CardFoot(s, Card.REWIND, a.ink, a.muted, site = false) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.hopback_card_rewind_next), style = disp(13.sp), color = a.ink)
                Spacer(Modifier.width(8.dp))
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = a.ink, modifier = Modifier.size(18.dp))
            }
        }
    }
}

private fun mix(x: Color, y: Color, t: Float) = Color(x.red + (y.red - x.red) * t, x.green + (y.green - x.green) * t, x.blue + (y.blue - x.blue) * t, 1f)

/** The sleeve: the Hopback's covers, three by three (the name's colours where there are fewer). */
@Composable
private fun Sleeve(s: StoryScope, modifier: Modifier) {
    val covers = s.covers
    Column(modifier.clip(RoundedCornerShape(6.dp)).border(1.dp, Color.White.copy(alpha = 0.1f), RoundedCornerShape(6.dp))) {
        for (r in 0 until 3) Row(Modifier.weight(1f)) {
            for (c in 0 until 3) {
                val i = r * 3 + c
                val img = if (covers.isEmpty()) null else covers[i % covers.size]
                Box(Modifier.weight(1f).fillMaxHeight().background(nameColour(s.w.topArtists.getOrNull(i % 5)?.name ?: s.w.id, i))) {
                    if (img != null) Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------- 02 Drop the needle

@Composable
internal fun NeedleCard(s: StoryScope, clock: CardClock, onSkip: () -> Unit) {
    val t = CardTones.neutral
    val picks = remember(s.w.id) { HopbackDeck.needlePicks(s.w) }
    val answer = s.w.topArtists.first()
    val picked = s.guess.value?.let { picks.getOrNull(it) }
    val view = LocalView.current
    // The time of the pick on this card's clock: the record drops, the arm swings in after it.
    val pickedAt = remember(s.guess.value) { if (s.guess.value == null) -1L else clock.now }
    val dropped = picked != null && (!clock.motion || clock.now - pickedAt >= 900)
    LaunchedEffect(pickedAt) {
        if (pickedAt >= 0 && clock.motion) {
            kotlinx.coroutines.delay(900)
            // The needle lands: one firm thud.
            view.performHapticFeedback(if (android.os.Build.VERSION.SDK_INT >= 30) android.view.HapticFeedbackConstants.CONFIRM else android.view.HapticFeedbackConstants.LONG_PRESS)
        }
    }
    CardSheet(Brush.verticalGradient(listOf(Color(0xFF151517), Color(0xFF09090A))), glow = {
        drawCircle(Brush.radialGradient(listOf(Color(0xFF1F1D18), Color.Transparent), Offset(size.width / 2, size.height * 0.3f), size.width * 0.7f), size.width * 0.7f, Offset(size.width / 2, size.height * 0.3f))
    }) {
        Eyebrow(stringResource(R.string.hopback_card_needle_eyebrow), t.muted)
        CardTitle(stringResource(R.string.hopback_card_needle_title), Vinyl.gold)
        CardSub(stringResource(if (s.w.listening) R.string.hopback_card_needle_sub_listening else R.string.hopback_card_needle_sub_library), t.muted)
        // The plinth: the mat with its spindle, the record dropped on it once picked, the arm.
        // It gives way on short screens (scaled down, never cut), so the foot below always has its room.
        BoxWithConstraints(Modifier.padding(top = 18.dp, start = 4.dp, end = 4.dp).fillMaxWidth().weight(20f), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.fillMaxWidth().height(minOf(208.dp, maxHeight)).clip(RoundedCornerShape(18.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF1E1E22), Color(0xFF141417)))).clearAndSetSemantics { }) {
            val land = if (picked == null) 0f else if (!clock.motion) 1f else EaseOutQuick.transform(((clock.now - pickedAt) / 400f).coerceIn(0f, 1f))
            val arm = if (picked == null) 0f else if (!clock.motion) 1f else EaseArm.transform(((clock.now - pickedAt - 150) / 900f).coerceIn(0f, 1f))
            val pickedImage = picked?.let { s.image(it.cover) }
            Canvas(Modifier.fillMaxSize()) {
                val u = size.height / 208f
                val mc = Offset(22 * u + 88 * u, 16 * u + 88 * u)
                drawCircle(Color(0xFF0E0E10), 94 * u, mc)
                for (i in 0 until 8) drawCircle(if (i % 2 == 0) Color(0xFF202024) else Color(0xFF1B1B1F), 88 * u - i * 11 * u, mc)
                drawCircle(Color(0xFF2C2C31), 88 * u, mc, style = Stroke(2 * u))
                if (picked != null) {
                    val r = 88 * u * (0.92f + 0.08f * land)
                    val spin = if (dropped) clock.turn(33.3f, pickedAt + 900) else 0f
                    record(mc, r, spin, nameColour(picked.name), pickedImage, null, labelFraction = 0.4f)
                    if (land < 1f) drawCircle(Color(0xFF151517).copy(alpha = 1 - land), r + 1, mc)
                }
                drawCircle(Brush.radialGradient(listOf(Color(0xFFD9D6CF), Color(0xFF6F6C66)), mc, 5 * u), 5 * u, mc)
                // The arm: lifted off to the right until a record is picked, then down on its outer grooves.
                tonearm(needleArm(u, arm))
            }
        }
        }
        Row(Modifier.fillMaxWidth().padding(top = 22.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            picks.forEachIndexed { i, a ->
                val chosen = s.guess.value == i
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                        .clickable(enabled = s.guess.value == null, onClickLabel = a.name) { s.guess.value = i }
                        .padding(vertical = 4.dp).semantics(mergeDescendants = true) { },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    MiniRecord(
                        88.dp, nameColour(a.name), s.image(a.cover), rotation = clock.turn(6f),
                        modifier = Modifier.graphicsLayer { alpha = if (chosen) 0.25f else 1f; translationY = if (chosen) -4 * density else 0f },
                    )
                    Text(a.name, style = disp(13.5.sp, lineHeight = 17.sp), color = t.ink, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
                }
            }
        }
        val reveal = when {
            picked == null -> stringResource(R.string.hopback_card_needle_hint)
            !dropped -> ""
            picked == answer -> stringResource(R.string.hopback_card_needle_right, answer.name)
            else -> stringResource(R.string.hopback_card_needle_wrong, answer.name)
        }
        Text(
            accented(reveal, if (dropped) answer.name else "", Vinyl.gold), style = body(14.sp, 19.6.sp, FontWeight.Medium), color = t.muted,
            modifier = Modifier.padding(top = 16.dp).heightIn(min = 40.dp).semantics { liveRegionPolite() },
        )
        // Skip until the guess, the site by the counter; then the wordmark and the site.
        if (s.guess.value == null) CardFoot(s, Card.NEEDLE, t.ink, t.muted) {
            Text(
                stringResource(R.string.hopback_card_needle_skip), style = disp(12.sp, FontWeight.Medium), color = t.ink,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onSkip() }.padding(vertical = 8.dp, horizontal = 2.dp),
            )
        } else CardFoot(s, Card.NEEDLE, t.ink, t.muted)
    }
}

/**
 * "Drop the needle"'s arm, in the plinth's own units ([u] a unit): pivot at its top right, the stylus on the
 * record's outer grooves (0.86 of its radius, a little below the right) when [down] is 1, lifted 22° off it at 0.
 */
internal fun needleArm(u: Float, down: Float): ArmPose =
    ArmPose.of(Offset(266 * u, 30 * u), NEEDLE_CENTER * u + Offset(cos(NEEDLE_AT), sin(NEEDLE_AT)) * (0.86f * NEEDLE_R * u), -22f * (1 - down))

/** The record on "Drop the needle"'s plinth: its centre and radius in the plinth's units, where the stylus lands on it (radians). */
internal val NEEDLE_CENTER = Offset(110f, 104f)
internal const val NEEDLE_R = 88f
private const val NEEDLE_AT = 0.49f

private fun SemanticsPropertyReceiver.liveRegionPolite() {
    liveRegion = LiveRegionMode.Polite
}

// ---------------------------------------------------------------------------------------- 03 Heavy rotation

@Composable
internal fun RotationCard(s: StoryScope, clock: CardClock) {
    val w = s.w
    val top = w.topArtists.first()
    val cover = s.image(top.cover) ?: s.cover(0)
    val t = rememberTones(cover, top.name)
    val accent = Color(0xFFF2B39E).let { if (cover != null) t.accent else it }
    val res = LocalContext.current.resources
    CardSheet(t.ground, glow = {
        val c = Offset(size.width * 0.48f, size.height * 0.34f)
        drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.32f), Color.Transparent), c, size.width * 0.7f), size.width * 0.7f, c)
    }) {
        Eyebrow(stringResource(R.string.hopback_card_rotation_eyebrow), t.muted, s.service)
        // The figure on the label: the plays, the songs (a library), or "No. 1" (a ranking without counts).
        val (figure, unit) = when {
            top.plays > 0 -> s.format(top.plays) to pluralStringResource(R.plurals.hopback_card_unit_plays, top.plays)
            !w.listening && top.tracks > 0 -> s.format(top.tracks) to pluralStringResource(R.plurals.hopback_card_unit_songs, top.tracks)
            else -> stringResource(R.string.hopback_card_no1) to ""
        }
        Box(Modifier.fillMaxWidth().padding(top = 8.dp).height(300.dp).clearAndSetSemantics { }) {
            // The record spins up backwards and slows to a stop, upright; the arm lands first.
            val spin = if (!clock.motion) 0f else -1080f * (1 - EaseSpinStop.transform(clock.progress(500, 3400)))
            val arm = if (!clock.motion) 0f else -22f * (1 - EaseArm.transform(clock.progress(200, 1100)))
            val shown = if (!clock.motion) 1f else clock.progress(3600, 500)
            Canvas(Modifier.offset(x = 8.dp, y = 14.dp).size(280.dp)) {
                record(center, size.minDimension / 2, spin, accent, cover, duotone(t.bottom, mix(accent, Color.White, 0.2f)), labelFraction = 0.48f)
                // The sticker on the label, its number fading in once the record stops.
                val u = density
                drawCircle(t.bottom, 50 * u, center)
                drawCircle(accent, 45 * u, center, style = Stroke(2 * u))
                drawCircle(t.ink.copy(alpha = 0.6f * shown), 5 * u, center, style = Stroke(1.5f * u))
            }
            // The figure above the spindle hole, its unit under it: each centred on the label, clear of the hole.
            Box(Modifier.offset(x = 8.dp, y = 14.dp).size(280.dp).graphicsLayer { alpha = shown }) {
                Text(
                    figure, style = disp(if (figure.length > 5) 20.sp else 26.sp, FontWeight.Bold, lineHeight = 28.sp), color = t.ink, textAlign = TextAlign.Center, maxLines = 1,
                    modifier = Modifier.align(Alignment.Center).offset(y = (-21).dp),
                )
                if (unit.isNotEmpty()) Text(
                    unit.uppercase(s.locale), style = disp(8.5.sp, FontWeight.SemiBold, lineHeight = 11.sp, spacing = 0.16.em), color = accent, textAlign = TextAlign.Center, maxLines = 1,
                    modifier = Modifier.align(Alignment.Center).offset(y = 18.dp),
                )
            }
            Canvas(Modifier.fillMaxSize()) {
                tonearm(rotationArm(density, arm))
            }
        }
        Text(top.name, style = disp(34.sp, FontWeight.Bold, 35.7.sp, (-0.02).em), color = t.ink, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
        val line = when {
            top.plays > 0 -> {
                val plays = res.getQuantityString(R.plurals.hopback_card_n_plays, top.plays, s.format(top.plays))
                val n = HopbackDeck.oneIn(w, top)
                accented(if (n != null) stringResource(R.string.hopback_card_rotation_one_in, plays, s.format(n)) else plays, plays, accent)
            }
            !w.listening && top.tracks > 0 -> {
                val songs = res.getQuantityString(R.plurals.hopback_card_n_songs, top.tracks, s.format(top.tracks))
                accented(stringResource(R.string.hopback_card_rotation_library, songs), songs, accent)
            }
            else -> AnnotatedString(stringResource(R.string.hopback_card_rotation_ranked, s.service?.name.orEmpty()))
        }
        Text(line, style = body(15.sp, 21.75.sp), color = t.muted)
        // The No. 1's own song played most, once the record has stopped; none when the ranking names no song of
        // theirs (the song played most of all has its own card: under the No. 1 it would read as theirs).
        val songShown = if (!clock.motion) 1f else clock.progress(3700, 500)
        HopbackDeck.topSongOf(w, top)?.let { song ->
            Row(
                Modifier.padding(top = 18.dp).graphicsLayer { alpha = songShown; translationY = (1 - songShown) * 10 * density }.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.22f))
                    .border(1.dp, t.ink.copy(alpha = 0.1f), RoundedCornerShape(14.dp)).padding(start = 10.dp, top = 10.dp, bottom = 10.dp, end = 14.dp)
                    .semantics(mergeDescendants = true) { },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverTile(s.image(song.cover), nameColour(song.title), 44.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.hopback_card_rotation_song), style = body(12.sp, 15.6.sp), color = t.muted)
                    Text(song.title, style = disp(16.sp, lineHeight = 20.sp), color = t.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (song.plays > 0) Text(
                    accented(res.getQuantityString(R.plurals.hopback_card_n_plays, song.plays, s.format(song.plays)), s.format(song.plays), t.ink),
                    style = body(12.sp), color = t.muted, modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
        CardFoot(s, Card.ROTATION, t.ink, t.muted)
    }
}

/**
 * Heavy rotation's arm, in its stage's units ([u] a unit; the record 280 wide at (8, 14)): the stylus on the
 * outer grooves, lower right, at [lift] 0; swung in from -22° as the card comes.
 */
internal fun rotationArm(u: Float, lift: Float): ArmPose =
    ArmPose.of(Offset(288 * u, 34 * u), ROTATION_CENTER * u + Offset(cos(0.61f), sin(0.61f)) * (0.84f * ROTATION_R * u), lift)

internal val ROTATION_CENTER = Offset(148f, 154f)
internal const val ROTATION_R = 140f

// ---------------------------------------------------------------------------------------- 04 lists

@Composable
internal fun TopSongsCard(s: StoryScope, clock: CardClock) {
    val ctx = LocalContext.current
    val w = s.w
    val songs = w.topTracks.take(Wrapped.TOP_TRACKS)
    val cover = s.image(songs.firstOrNull()?.cover) ?: s.cover(0)
    val t = rememberTones(cover, songs.firstOrNull()?.title ?: w.id)
    val bar = mix(t.accent, Color(0xFF9DB6F5), 0.35f)
    val max = songs.maxOf { it.plays }.coerceAtLeast(1)
    CardSheet(t.ground) {
        Eyebrow(listOfNotNull(s.service?.name, Listening.Period.of(w.period)?.let { periodLabel(ctx, it).lowercase(s.locale) }).joinToString(" · "), t.muted, s.service)
        CardTitle(stringResource(R.string.hopback_card_top_songs_title), t.ink)
        CardSub(stringResource(R.string.hopback_card_top_songs_sub), t.muted)
        val reveal = listReveal(songs.size)
        Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            songs.forEachIndexed { i, song ->
                ListRow(
                    i, reveal[i], clock, t,
                    art = {
                        // A sleeve with its record peeking out.
                        Box(Modifier.width(62.dp).height(52.dp)) {
                            MiniRecord(48.dp, nameColour(song.title), null, modifier = Modifier.offset(x = 14.dp, y = 2.dp))
                            CoverTile(s.image(song.cover), nameColour(song.title, 1), 52.dp, 4.dp)
                        }
                    },
                    title = song.title, sub = song.artist,
                    fraction = if (song.plays > 0) song.plays / max.toFloat() else null, bar = bar,
                    count = song.plays.takeIf { it > 0 }?.let { s.format(it) to pluralStringResource(R.plurals.hopback_card_unit_plays, it) },
                )
            }
        }
        CardFoot(s, Card.TOP_SONGS, t.ink, t.muted)
    }
}

@Composable
internal fun TopArtistsCard(s: StoryScope, clock: CardClock) {
    val ctx = LocalContext.current
    val w = s.w
    val artists = w.topArtists.take(Wrapped.TOP_ARTISTS)
    val first = artists.first()
    val cover = s.image(first.cover) ?: s.cover(0)
    val t = rememberTones(cover, first.name)
    val bySongs = HopbackDeck.artistsBySongs(w)
    val value = { a: Wrapped.Artist -> if (bySongs) a.tracks else a.plays }
    val max = artists.maxOf(value).coerceAtLeast(1)
    CardSheet(t.ground) {
        Eyebrow(wrappedSourceLine(ctx, w), t.muted, s.service)
        CardTitle(stringResource(if (bySongs) R.string.hopback_card_top_artists_present else R.string.hopback_card_top_artists_played), t.ink)
        CardSub(stringResource(if (bySongs) R.string.hopback_card_top_artists_present_sub else R.string.hopback_card_top_artists_played_sub), t.muted)
        val reveal = listReveal(artists.size)
        Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            artists.forEachIndexed { i, a ->
                val n = value(a)
                ListRow(
                    i, reveal[i], clock, t,
                    art = {
                        val img = s.image(a.cover)
                        if (img != null) Box(Modifier.size(52.dp).clip(CircleShape).border(2.dp, Color.White.copy(alpha = 0.12f), CircleShape)) {
                            Image(img, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        } else ArtistAvatar(a.name, 52.dp)
                    },
                    title = a.name, sub = null,
                    fraction = if (n > 0) n / max.toFloat() else null, bar = Color(0xFFF0C97C).let { if (cover != null) t.accent else it },
                    count = n.takeIf { it > 0 }?.let {
                        s.format(it) to pluralStringResource(if (bySongs) R.plurals.hopback_card_unit_songs else R.plurals.hopback_card_unit_plays, it)
                    },
                )
            }
        }
        CardFoot(s, Card.TOP_ARTISTS, t.ink, t.muted)
    }
}

@Composable
private fun ListRow(
    i: Int, at: Long, clock: CardClock, t: CardTones, art: @Composable () -> Unit, title: String, sub: String?,
    fraction: Float?, bar: Color, count: Pair<String, String>?,
) {
    // In at [at] (the countdown: the No. 1 last), its bar filling once it is there.
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).shownAt(clock, at, 600).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
        Text("${i + 1}", style = disp(15.sp), color = t.muted, textAlign = TextAlign.Center, modifier = Modifier.width(18.dp))
        Spacer(Modifier.width(12.dp))
        art()
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = disp(16.sp, lineHeight = 20.sp), color = t.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!sub.isNullOrBlank()) Text(sub, style = body(13.sp, 17.5.sp), color = t.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (fraction != null) ShareBar(fraction * EaseOutQuick.transform(clock.progress(at + 150, 700)), bar, t.ink.copy(alpha = 0.14f))
        }
        if (count != null) {
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(count.first, style = disp(17.sp, lineHeight = 18.7.sp), color = t.ink)
                Text(count.second, style = body(11.5.sp, 15.sp), color = t.muted)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------- 05 The counter

@Composable
internal fun CounterCard(s: StoryScope, clock: CardClock) {
    val ctx = LocalContext.current
    val w = s.w
    val t = rememberTones(s.cover(1), (w.topArtists.getOrNull(1)?.name ?: w.id) + "counter")
    val view = LocalView.current
    val res = ctx.resources
    // The rows: the plays (the biggest, first), the different songs and artists (only when counted: never a ranking's
    // length, HopbackDeck.countsReal); a library's hours of music.
    class Line(val value: Long, val unit: String, val note: String?)
    val hours = w.durationMs / 3_600_000
    val counted = HopbackDeck.countsReal(w)
    val lines = buildList {
        if (w.plays > 0) add(Line(w.plays.toLong(), res.getQuantityString(R.plurals.hopback_card_unit_plays, w.plays), null))
        if (counted && w.trackCount > 0) add(Line(w.trackCount.toLong(), res.getQuantityString(R.plurals.hopback_card_unit_songs, w.trackCount), null))
        if (counted && w.artistCount > 0) add(Line(w.artistCount.toLong(), res.getQuantityString(R.plurals.hopback_card_unit_artists, w.artistCount), null))
        if (!w.listening && hours >= 1) add(Line(hours, res.getQuantityString(R.plurals.hopback_card_unit_hours, hours.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()),
            ctx.getString(R.string.hopback_card_counter_hours_note)))
    }.take(3)
    CardSheet(Brush.verticalGradient(listOf(t.top, t.bottom))) {
        Eyebrow(listOfNotNull(s.service?.name, Listening.Period.of(w.period)?.let { periodLabel(ctx, it).lowercase(s.locale) }).joinToString(" · "), t.muted, s.service)
        CardTitle(stringResource(R.string.hopback_card_counter_title), t.ink)
        CardSub(stringResource(if (w.listening) R.string.hopback_card_counter_sub else R.string.hopback_card_counter_sub_library), t.muted)
        var start = 300L
        lines.forEachIndexed { i, line ->
            val big = i == 0
            Row(Modifier.padding(top = if (big) 34.dp else 24.dp).semantics(mergeDescendants = true) { }, verticalAlignment = Alignment.CenterVertically) {
                Odometer(s.format(line.value), clock, start, big, onSettle = { view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK) })
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(line.unit, style = disp(if (big) 22.sp else 18.sp, lineHeight = 21.sp), color = t.ink)
                    if (line.note != null) Text(line.note, style = body(13.sp, 17.5.sp), color = t.muted, modifier = Modifier.padding(top = 2.dp))
                }
            }
            start += 600
        }
        HopbackDeck.perDay(w)?.let { n ->
            val part = res.getQuantityString(R.plurals.hopback_card_n_plays, n, s.format(n))
            Text(
                accented(stringResource(R.string.hopback_card_counter_per_day, part), part, mix(t.accent, Color(0xFFE9B8DF), 0.3f)),
                style = body(14.5.sp, 21.75.sp), color = t.muted, modifier = Modifier.padding(top = 34.dp),
            )
        }
        CardFoot(s, Card.COUNTER, t.ink, t.muted)
    }
}

/**
 * A tape counter showing [text] (digits and the locale's separators): each wheel rolls into place, the
 * last one three turns, the others two, one after the other from [start]; [onSettle] as each one stops.
 */
@Composable
private fun Odometer(text: String, clock: CardClock, start: Long, big: Boolean, onSettle: () -> Unit) {
    val digits = text.count { it.isDigit() }
    val h = if (big) 58.dp else 44.dp
    val dw = if (big) 42.dp else 32.dp
    val fs = if (big) 46.sp else 34.sp
    val shape = RoundedCornerShape(12.dp)
    // Each wheel's end time, for the tick as it settles.
    val ends = remember(text, start) { (0 until digits).map { j -> start + j * 120L + 1300L + j * 160L } }
    LaunchedEffect(text, clock.motion) {
        if (!clock.motion) return@LaunchedEffect
        var told = 0
        while (told < ends.size) {
            val now = clock.now
            // Held at its end to be shared: the wheels stop without a tick each.
            while (told < ends.size && now >= ends[told]) { if (!clock.forced) onSettle(); told++ }
            kotlinx.coroutines.delay(16)
        }
    }
    Row(
        Modifier.clip(shape).background(Color(0xFF0A0A0B)).border(1.dp, Color.White.copy(alpha = 0.1f), shape).padding(6.dp)
            .semantics { contentDescription = text },
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        var j = 0
        for (ch in text) {
            if (!ch.isDigit()) {
                Box(Modifier.width(6.dp).height(h), contentAlignment = Alignment.BottomCenter) {
                    Text(ch.toString(), style = disp(18.sp, FontWeight.Bold), color = Vinyl.ink, modifier = Modifier.padding(bottom = 3.dp))
                }
                continue
            }
            val d = wheelDigit(ch)
            val turns = if (j == digits - 1) 3 else 2
            val travel = turns * 10 + d
            val p = if (!clock.motion) 1f else EaseRoll.transform(clock.progress(start + j * 120L, 1300L + j * 160L))
            val pos = travel * p
            Wheel(pos, dw, h, fs)
            j++
        }
    }
}

/** The digit a wheel stops on: the years are written in the phone's own digits (Arabic, Persian, Hindi), not only 0-9. */
internal fun wheelDigit(ch: Char): Int = Character.digit(ch, 10).coerceAtLeast(0)

@Composable
private fun Wheel(pos: Float, width: androidx.compose.ui.unit.Dp, height: androidx.compose.ui.unit.Dp, size: TextUnit) {
    val base = floor(pos).toInt()
    val frac = pos - base
    Box(Modifier.width(width).height(height).clip(RoundedCornerShape(4.dp)).background(Color(0xFFF4F0E8)).clearAndSetSemantics { }) {
        for (k in 0..1) {
            val digit = (base + k) % 10
            Box(Modifier.fillMaxSize().graphicsLayer { translationY = (k - frac) * height.toPx() }, contentAlignment = Alignment.Center) {
                Text("$digit", style = disp(size, FontWeight.SemiBold, size), color = Color(0xFF151417))
            }
        }
        // The drum's shade, top and bottom.
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.42f), 0.26f to Color.Transparent, 0.74f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.42f))))
    }
}

// ---------------------------------------------------------------------------------------- 06 Your decades

/** The decades' blocks by rank (0: the top decade, in gold), then muted: one warm ramp. The others' block is [DecadeOther]. */
internal val DecadeRamp = listOf(Color(0xFFE9C27A), Color(0xFFBFAE86), Color(0xFF8E8571), Color(0xFF736C5B), Color(0xFF6B6454))
internal val DecadeOther = Color(0xFF5A5446)

/** The dark ink of a block's figure (the light one is [Vinyl.ink]). */
internal val DecadeInkDark = Color(0xFF17150F)

internal fun decadeColour(b: HopbackDeck.DecadeBlock): Color = if (b.other) DecadeOther else DecadeRamp[b.rank.coerceIn(0, DecadeRamp.lastIndex)]

/** WCAG contrast of two opaque colours. */
internal fun contrast(a: Color, b: Color): Float {
    val x = a.luminance(); val y = b.luminance()
    return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
}

/** The ink of the figure on a block of [colour]: the dark one or the light one, whichever reads better. */
internal fun decadeInk(colour: Color): Color = if (contrast(colour, DecadeInkDark) >= contrast(colour, Vinyl.ink)) DecadeInkDark else Vinyl.ink

/**
 * "Your decades": the share of the top decade in big gold figures; under it a bar, one block per decade in the order
 * of time (as wide as its share, the top one gold, the others more muted; the small ones together at the left), each
 * with its share on it where it fits; the legend; one plain sentence.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun GroovesCard(s: StoryScope, clock: CardClock) {
    val ctx = LocalContext.current
    val w = s.w
    val t = rememberTones(s.cover(2), (w.topArtists.getOrNull(2)?.name ?: w.id) + "grooves")
    val bar = remember(w) { HopbackDeck.decadeBar(w) }
    val total = HopbackDeck.decadeTotal(bar)
    val top = w.decades.first()
    val pf = remember(s.locale) { NumberFormat.getPercentInstance(s.locale) }
    val percent = { p: Int -> pf.format(p / 100.0) }
    val label = { d: Int -> ctx.getString(R.string.discover_wrapped_decade_label, d) }
    val name = { b: HopbackDeck.DecadeBlock -> if (b.other) ctx.getString(R.string.hopback_card_grooves_other, percent(b.percent)) else label(b.decade) }
    // "The 90s" in a sentence; Turkish says its decades whole ("1990 yılları"), its suffixes follow the number's sound.
    val said = label(if (s.locale.language == "tr") top.decade else HopbackDeck.decadeShort(top.decade))
    val sentence = when {
        HopbackDeck.decadeIsNow(w) -> stringResource(if (w.listening) R.string.hopback_card_grooves_now else R.string.hopback_card_grooves_now_library)
        else -> stringResource(if (w.listening) R.string.hopback_card_grooves_mostly else R.string.hopback_card_grooves_mostly_library, said)
    }
    val measurer = androidx.compose.ui.text.rememberTextMeasurer()
    val figure = disp(16.sp, FontWeight.Bold)
    CardSheet(t.ground) {
        Eyebrow(stringResource(R.string.hopback_card_grooves_eyebrow), t.muted, s.service)
        CardTitle(stringResource(R.string.hopback_card_grooves_title), t.ink)
        CardSub(stringResource(if (w.listening) R.string.hopback_card_grooves_sub else R.string.hopback_card_grooves_sub_library), t.muted)
        // The top decade: its share in gold, its name beside it (under it where both do not fit: "100 %", "années 2020").
        val heroFigure = disp(76.sp, FontWeight.Bold, 76.sp, (-0.03).em)
        val heroName = disp(26.sp, FontWeight.Bold, 28.sp)
        BoxWithConstraints(Modifier.padding(top = 22.dp).fillMaxWidth().semantics(mergeDescendants = true) { }) {
            val density = androidx.compose.ui.platform.LocalDensity.current
            val side = with(density) { measurer.measure(percent(top.percent), heroFigure).size.width + measurer.measure(label(top.decade), heroName).size.width + 12.dp.roundToPx() <= maxWidth.roundToPx() }
            if (side) Row {
                Text(percent(top.percent), style = heroFigure, color = Vinyl.gold, maxLines = 1, modifier = Modifier.alignByBaseline())
                Spacer(Modifier.width(12.dp))
                Text(label(top.decade), style = heroName, color = t.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.alignByBaseline())
            } else Column {
                Text(percent(top.percent), style = heroFigure, color = Vinyl.gold, maxLines = 1)
                Text(label(top.decade), style = heroName, color = t.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            }
        }
        // The bar: a block per decade, the figure on it where it fits.
        val described = bar.joinToString(", ") { b -> if (b.other) name(b) else label(b.decade) + " " + percent(b.percent) }
        BoxWithConstraints(Modifier.padding(top = 20.dp).fillMaxWidth().height(120.dp).semantics { contentDescription = described }) {
            val gap = 3.dp
            // As wide as its share, but never a sliver: a block under 6 takes 6, the others share what is left.
            val minW = 6.dp
            val full = maxWidth - gap * (bar.size - 1).coerceAtLeast(0)
            val thin = bar.filter { full * (it.percent.toFloat() / total) < minW }
            val room = full - minW * thin.size
            val rest = (total - thin.sumOf { it.percent }).coerceAtLeast(1)
            val density = androidx.compose.ui.platform.LocalDensity.current
            Row(Modifier.fillMaxSize().clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(gap)) {
                bar.forEachIndexed { i, b ->
                    val colour = decadeColour(b)
                    val width = if (b in thin) minW else room * (b.percent.toFloat() / rest)
                    val text = percent(b.percent)
                    val fits = with(density) { measurer.measure(text, figure).size.width + 18.dp.roundToPx() <= width.roundToPx() }
                    Box(
                        Modifier.width(width).fillMaxHeight().graphicsLayer {
                            val p = EaseOutQuick.transform(clock.progress(300L + i * 110L, 700))
                            scaleY = p; alpha = p.coerceAtLeast(0.001f)
                            transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)
                        }.clip(RoundedCornerShape(10.dp)).background(colour),
                        contentAlignment = Alignment.BottomStart,
                    ) {
                        if (fits) Text(text, style = figure, color = decadeInk(colour), maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 9.dp, bottom = 9.dp))
                    }
                }
            }
        }
        // The legend: a swatch and the decade, the others last.
        androidx.compose.foundation.layout.FlowRow(
            Modifier.padding(top = 14.dp).fillMaxWidth().clearAndSetSemantics { },
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            (bar.filterNot { it.other } + bar.filter { it.other }).forEach { b ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(11.dp).clip(RoundedCornerShape(3.dp)).background(decadeColour(b)))
                    Spacer(Modifier.width(7.dp))
                    Text(name(b), style = disp(14.sp, FontWeight.Medium), color = t.ink, maxLines = 1)
                }
            }
        }
        Text(sentence, style = body(16.sp, 22.sp), color = t.ink, modifier = Modifier.padding(top = 20.dp))
        CardFoot(s, Card.GROOVES, t.ink, t.muted)
    }
}

// ---------------------------------------------------------------------------------------- 07 Record speed

@Composable
internal fun SpeedCard(s: StoryScope, clock: CardClock) {
    val ctx = LocalContext.current
    val w = s.w
    val t = rememberTones(s.cover(3), (w.topArtists.getOrNull(3)?.name ?: w.id) + "speed")
    val age = w.age
    val speed = age?.let { HopbackDeck.speed(it) }
    Box(Modifier.fillMaxSize().background(t.ground)) {
        // The platter at the foot, its strobe dots turning.
        Canvas(Modifier.fillMaxSize().clearAndSetSemantics { }) {
            val u = density
            val c = Offset(size.width / 2, 438 * u + 280 * u)
            drawCircle(Color(0xFF232229), 280 * u, c)
            drawCircle(Color(0xFF1B1B20), 280 * u * 0.72f, c)
            drawCircle(Color.White.copy(alpha = 0.12f), 280 * u, c, style = Stroke(1 * u))
            val turn = clock.turn(60f / 22f)
            for (ring in 0 until 4) {
                val rr = 280 * u * (0.96f - ring * 0.05f)
                val n = 120 - ring * 8
                for (k in 0 until n) {
                    val a = (k * 360f / n + turn * (if (ring % 2 == 0) 1 else -1)) * PI.toFloat() / 180f
                    val lit = (k + ring) % 4 == 0
                    drawCircle(if (lit) Vinyl.gold.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.28f), 1.6f * u, Offset(c.x + rr * cos(a), c.y + rr * sin(a)))
                }
            }
        }
        Column(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 42.dp, bottom = 24.dp)) {
            Eyebrow(stringResource(R.string.hopback_card_speed_eyebrow), t.muted, s.service)
            CardTitle(stringResource(R.string.hopback_card_speed_title), t.ink)
            // The three speed keys, the one of this age lit and pressed.
            val pressed = if (!clock.motion) 1f else EaseOutQuick.transform(clock.progress(600, 300))
            Row(Modifier.padding(top = 20.dp).clearAndSetSemantics { }, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HopbackDeck.Speed.entries.forEach { key ->
                    val on = key == speed && pressed > 0.5f
                    val shape = RoundedCornerShape(12.dp)
                    Row(
                        Modifier.weight(1f).height(46.dp).offset { IntOffset(0, if (key == speed) (2 * density * pressed).roundToInt() else 0) }.clip(shape)
                            .background(if (on) Brush.verticalGradient(listOf(Color(0xFFF6D891), Color(0xFFE2B867))) else Brush.verticalGradient(listOf(Color(0xFF26252D), Color(0xFF1A1A20)))),
                        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (on) { Box(Modifier.size(7.dp).clip(CircleShape).background(Vinyl.crimson)); Spacer(Modifier.width(8.dp)) }
                        Text(key.label, style = disp(17.sp), color = if (on) Color(0xFF16151A) else t.muted)
                    }
                }
            }
            if (age != null && speed != null) {
                Row(Modifier.padding(top = 22.dp), verticalAlignment = Alignment.Bottom) {
                    Text(speed.label, style = disp(92.sp, FontWeight.Bold, 83.sp, (-0.04).em), color = Vinyl.gold)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.hopback_card_speed_rpm), style = disp(22.sp), color = t.ink, modifier = Modifier.padding(bottom = 6.dp))
                }
                Text(stringResource(R.string.hopback_card_speed_age, age), style = disp(22.sp, lineHeight = 26.sp), color = t.ink, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
                w.bornIn?.let { Text(stringResource(R.string.hopback_card_speed_born, it), style = body(14.5.sp, 20.sp), color = t.muted) }
                // What the speed says, in a line.
                Text(
                    stringResource(when (speed) { HopbackDeck.Speed.RPM_78 -> R.string.hopback_card_speed_78; HopbackDeck.Speed.RPM_45 -> R.string.hopback_card_speed_45; HopbackDeck.Speed.RPM_33 -> R.string.hopback_card_speed_33 }),
                    style = body(14.5.sp, 20.sp), color = t.ink, modifier = Modifier.padding(top = 12.dp),
                )
            } else {
                // No musical age: the decade most of the songs are from.
                w.decades.firstOrNull()?.let { d ->
                    Text(ctx.getString(R.string.discover_wrapped_decade_label, d.decade), style = disp(72.sp, FontWeight.Bold, 72.sp, (-0.03).em), color = Vinyl.gold, modifier = Modifier.padding(top = 22.dp))
                    Text(stringResource(R.string.hopback_card_speed_decade, "${d.percent}%"), style = disp(20.sp, lineHeight = 24.sp), color = t.ink, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                }
                Text(stringResource(R.string.discover_wrapped_no_age), style = body(13.sp, 18.sp), color = t.muted, modifier = Modifier.padding(top = 6.dp))
            }
            Spacer(Modifier.weight(1f))
            FootRow(s, Card.SPEED, t.ink, t.muted)
        }
    }
}

// ---------------------------------------------------------------------------------------- 08 Side A / Side B

@Composable
internal fun SidesCard(s: StoryScope, clock: CardClock) {
    val ctx = LocalContext.current
    val res = ctx.resources
    val w = s.w
    val a = rememberTones(s.image(w.topArtists.first().cover) ?: s.cover(0), w.topArtists.first().name)
    val bName = w.allDiscoveries.firstOrNull() ?: w.oldest?.artist ?: (w.id + "b")
    val b = rememberTones(s.cover(4), bName)
    val side = HopbackDeck.sideB(w)
    val split = if (side == HopbackDeck.SideB.NONE) 640 else 322
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(split.dp).background(Brush.verticalGradient(listOf(a.top, mix(a.top, a.bottom, 0.3f)))))
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 42.dp)) {
            Eyebrow(wrappedSourceLine(ctx, w), a.muted, s.service)
            SideHead("A", stringResource(R.string.hopback_card_sides_a), Vinyl.crimson, Vinyl.cream, a.ink)
            Text(stringResource(if (w.listening) R.string.hopback_card_sides_a_sub else R.string.hopback_card_sides_a_sub_library), style = body(14.5.sp, 21.sp), color = a.muted)
            Column(Modifier.padding(top = 12.dp)) {
                w.topArtists.take(Wrapped.TOP_ARTISTS).forEachIndexed { i, ar ->
                    val v = when {
                        ar.plays > 0 -> res.getQuantityString(R.plurals.hopback_card_n_plays, ar.plays, s.format(ar.plays))
                        !w.listening && ar.tracks > 0 -> res.getQuantityString(R.plurals.hopback_card_n_songs, ar.tracks, s.format(ar.tracks))
                        else -> ""
                    }
                    SideRow("A${i + 1}", ar.name, v, a, last = i == minOf(w.topArtists.size, Wrapped.TOP_ARTISTS) - 1, modifier = Modifier.staggered(clock, i))
                }
            }
        }
        if (side != HopbackDeck.SideB.NONE) {
            // Side B flips in under the seam.
            val flip = if (!clock.motion) 1f else EaseOutQuick.transform(clock.progress(500, 900))
            Box(
                Modifier.fillMaxWidth().fillMaxHeight().offset(y = split.dp).graphicsLayer {
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
                    rotationX = -80f * (1 - flip); alpha = 0.2f + 0.8f * flip; cameraDistance = 12 * density
                }.background(b.ground),
            ) {
                Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 18.dp)) {
                    SideHead("B", stringResource(R.string.hopback_card_sides_b), Color(0xFFE7A6B9), Color(0xFF3A0B19), b.ink)
                    when (side) {
                        HopbackDeck.SideB.DISCOVERIES -> {
                            Text(stringResource(R.string.hopback_card_sides_b_new), style = body(14.5.sp, 21.sp), color = b.muted)
                            Column(Modifier.padding(top = 12.dp)) {
                                val list = w.allDiscoveries.take(Wrapped.TOP_DISCOVERIES)
                                list.forEachIndexed { i, name ->
                                    SideRow("B${i + 1}", name, if (i == 0) stringResource(R.string.hopback_card_sides_discovery) else "", b, last = i == list.size - 1, modifier = Modifier.staggered(clock, i, 900))
                                }
                            }
                        }
                        else -> {
                            Text(stringResource(if (w.listening) R.string.hopback_card_sides_b_played else R.string.hopback_card_sides_b_ends), style = body(14.5.sp, 21.sp), color = b.muted)
                            Column(Modifier.padding(top = 12.dp)) {
                                // Each song with what makes it one of the ends: added last, or out the longest ("released in 2011").
                                val rows = buildList {
                                    if (!w.listening) w.newest?.takeIf { n -> w.oldest?.let { it.title == n.title && it.artist == n.artist } != true }
                                        ?.let { add(it to ctx.getString(R.string.hopback_card_sides_added_last)) }
                                    w.oldest?.let { add(it to (if (it.year > 0) ctx.getString(R.string.hopback_card_sides_released, it.year) else "")) }
                                }
                                rows.forEachIndexed { i, (song, why) ->
                                    SongRow("B${i + 1}", song, why, b, last = i == rows.size - 1, modifier = Modifier.staggered(clock, i, 900))
                                }
                            }
                        }
                    }
                }
            }
            // The seam between the sides, and the flip button on it.
            Canvas(Modifier.fillMaxWidth().height(16.dp).offset(y = (split - 8).dp).clearAndSetSemantics { }) {
                drawRect(Color(0xFF0B0B0D))
                var y = 1f
                while (y < size.height) { drawLine(Color(0xFF19191C), Offset(0f, y), Offset(size.width, y), 1.5f * density / 2); y += 2.5f * density }
            }
            Box(
                Modifier.offset(x = (360 - 22 - 44).dp, y = (split - 22).dp).size(44.dp).clip(CircleShape).background(Color(0xFF0D0D0F))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), CircleShape).clearAndSetSemantics { },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Autorenew, null, tint = Vinyl.ink, modifier = Modifier.size(22.dp)) }
        }
        val foot = if (side == HopbackDeck.SideB.NONE) a else b
        FootRow(s, Card.SIDES, foot.ink, foot.muted, Modifier.align(Alignment.BottomCenter).padding(start = 24.dp, end = 24.dp, bottom = 24.dp))
    }
}

@Composable
private fun SideHead(letter: String, title: String, badge: Color, badgeInk: Color, ink: Color) {
    Row(Modifier.padding(top = 8.dp, bottom = 4.dp).semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(30.dp).clip(CircleShape).background(badge).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
            Text(letter, style = disp(14.sp, FontWeight.Bold), color = badgeInk)
        }
        Spacer(Modifier.width(10.dp))
        Text(title, style = disp(26.sp, FontWeight.Bold, 26.sp, (-0.01).em), color = ink)
    }
}

@Composable
private fun SideRow(key: String, name: String, value: String, t: CardTones, last: Boolean, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) { }) {
        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(key, style = disp(12.sp, spacing = 0.04.em), color = t.muted, modifier = Modifier.width(30.dp))
            Text(name, style = disp(15.5.sp, FontWeight.Medium, 19.sp), color = t.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (value.isNotEmpty()) Text(value, style = body(13.sp), color = t.muted, modifier = Modifier.padding(start = 8.dp).widthIn(max = 140.dp), maxLines = 1)
        }
        if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(t.ink.copy(alpha = 0.1f)))
    }
}

@Composable
private fun SongRow(key: String, song: Wrapped.Song, why: String, t: CardTones, last: Boolean, modifier: Modifier = Modifier) {
    Column(modifier.semantics(mergeDescendants = true) { }) {
        Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(key, style = disp(12.sp, spacing = 0.04.em), color = t.muted, modifier = Modifier.width(30.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, style = disp(15.5.sp, FontWeight.Medium, 19.sp), color = t.ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val by = listOfNotNull(song.artist.takeIf { it.isNotBlank() }, why.takeIf { it.isNotBlank() }).joinToString(" · ")
                if (by.isNotEmpty()) Text(by, style = body(13.sp, 17.sp), color = t.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (!last) Box(Modifier.fillMaxWidth().height(1.dp).background(t.ink.copy(alpha = 0.1f)))
    }
}

// ---------------------------------------------------------------------------------------- 09 The label

/**
 * The label card on screen: the share picture's own drawing ([HopbackLabel]) in the user's [look], its record turning
 * slowly, or the top songs' cassette ([HopbackCassette]), its reels turning; under it, in the space a story app keeps
 * for its own bars, the controls: the record (Artists) or the cassette (Songs, with three top songs or more) and the
 * cassette's style, then light or dark and the label's colour. They are not on the picture shared.
 */
@Composable
internal fun LabelCard(s: StoryScope, clock: CardClock, label: HopbackLabel.Content, look: HopbackLabel.Look, onLook: (HopbackLabel.Look) -> Unit) {
    val ctx = LocalContext.current
    val title = stringResource(R.string.hopback_card_label_title)
    val ink = if (look.dark) Vinyl.ink else Vinyl.paperInk
    val muted = if (look.dark) Vinyl.muted else Vinyl.paperMuted
    val tape = look.tape(label)
    Box(Modifier.fillMaxSize().background(if (look.dark) Vinyl.night else Vinyl.paper)) {
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = title + ". " + if (tape != null) label.describeTape() else label.describe(ctx) }) {
            drawContext.canvas.nativeCanvas.let { c: android.graphics.Canvas ->
                val k = size.width / HopbackLabel.STORY_W
                c.save(); c.scale(k, k)
                if (tape != null) HopbackCassette.drawStory(ctx, c, label, tape, look, if (clock.motion) Tape.reelsAt(clock.now) else 0f to 0f)
                else HopbackLabel.drawStory(ctx, c, label, clock.turn(60f / 6f), look)
                c.restore()
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (label.songs.size >= com.xlollx.songport.sync.HopbackDeck.TAPE_MIN) {
            TapePicker(look, ink, onLook)
            Spacer(Modifier.height(4.dp))
        }
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Light or dark: one outlined button that says what it turns the label to.
            val themeLabel = stringResource(if (look.dark) R.string.hopback_card_label_light else R.string.hopback_card_label_dark)
            Box(
                Modifier.size(36.dp).clip(CircleShape).border(1.dp, ink.copy(alpha = 0.35f), CircleShape)
                    .clickable(onClickLabel = themeLabel) { onLook(look.copy(dark = !look.dark)) }
                    .semantics { contentDescription = themeLabel },
                contentAlignment = Alignment.Center,
            ) { Icon(if (look.dark) Icons.Outlined.LightMode else Icons.Outlined.DarkMode, null, tint = ink, modifier = Modifier.size(18.dp)) }
            Spacer(Modifier.width(10.dp))
            HopbackLabel.INKS.forEachIndexed { i, c ->
                val on = c.key == look.ink
                val desc = stringResource(R.string.hopback_card_label_colour, i + 1, HopbackLabel.INKS.size)
                Box(
                    Modifier.size(36.dp).clip(CircleShape)
                        .selectable(selected = on, role = androidx.compose.ui.semantics.Role.RadioButton) { onLook(look.copy(ink = c.key)) }
                        .semantics { contentDescription = desc },
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.size(if (on) 26.dp else 22.dp).border(if (on) 2.dp else 1.dp, if (on) ink else ink.copy(alpha = 0.25f), CircleShape).padding(if (on) 3.dp else 0.dp).clip(CircleShape).background(Color(c.color)))
                }
            }
            Spacer(Modifier.weight(1f))
            Text("${s.number(Card.LABEL)} / ${s.count}", style = disp(12.sp, FontWeight.Medium), color = muted, modifier = Modifier.clearAndSetSemantics { })
        }
        }
    }
}

/**
 * The record (Artists) or the cassette (Songs): two halves of one outlined pill, each with its line icon; with Songs,
 * the cassette's three styles under it. Kept with the look ([HopbackLabel.Look.songs], [HopbackLabel.Look.tape]).
 */
@Composable
private fun TapePicker(look: HopbackLabel.Look, ink: Color, onLook: (HopbackLabel.Look) -> Unit) {
    val pill = RoundedCornerShape(15.dp)
    val group = stringResource(R.string.hopback_card_pick_label)
    Row(
        Modifier.height(30.dp).clip(pill).border(1.dp, ink.copy(alpha = 0.35f), pill)
            .semantics { contentDescription = group }.selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        listOf(false, true).forEachIndexed { i, songs ->
            val on = look.songs == songs
            if (i > 0) Box(Modifier.width(1.dp).fillMaxHeight().background(ink.copy(alpha = 0.35f)))
            Row(
                Modifier.fillMaxHeight().background(if (on) Vinyl.gold.copy(alpha = 0.22f) else Color.Transparent)
                    .selectable(selected = on, role = androidx.compose.ui.semantics.Role.RadioButton) { onLook(look.copy(songs = songs)) }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PickIcon(songs, ink)
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(if (songs) R.string.hopback_card_pick_songs else R.string.hopback_card_pick_artists),
                    style = disp(13.sp, if (on) FontWeight.SemiBold else FontWeight.Medium), color = ink, maxLines = 1,
                )
            }
        }
    }
    if (look.songs) {
        Spacer(Modifier.height(4.dp))
        val styles = stringResource(R.string.hopback_card_tape_styles)
        Row(Modifier.height(24.dp).semantics { contentDescription = styles }.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Tape.Style.entries.forEach { st ->
                val on = Tape.Style.of(look.tape) == st
                val name = stringResource(
                    when (st) {
                        Tape.Style.CASSETTE -> R.string.hopback_card_tape_cassette
                        Tape.Style.CASE -> R.string.hopback_card_tape_case
                        Tape.Style.PLAYER -> R.string.hopback_card_tape_player
                    },
                )
                Box(
                    Modifier.fillMaxHeight().clip(RoundedCornerShape(12.dp))
                        .border(1.dp, if (on) ink else Color.Transparent, RoundedCornerShape(12.dp))
                        .selectable(selected = on, role = androidx.compose.ui.semantics.Role.RadioButton) { onLook(look.copy(songs = true, tape = st.key)) }
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(name, style = disp(12.sp, if (on) FontWeight.SemiBold else FontWeight.Medium), color = if (on) ink else ink.copy(alpha = 0.8f), maxLines = 1)
                }
            }
        }
    }
}

/** The picker's line icons, 16 wide: a record (Artists), a cassette (Songs). */
@Composable
private fun PickIcon(tape: Boolean, ink: Color) {
    Canvas(Modifier.size(16.dp)) {
        val u = size.width / 24f
        val line = Stroke(1.8f * u, cap = androidx.compose.ui.graphics.StrokeCap.Round, join = androidx.compose.ui.graphics.StrokeJoin.Round)
        if (!tape) {
            drawCircle(ink, 9f * u, Offset(12f * u, 12f * u), style = line)
            drawCircle(ink, 3f * u, Offset(12f * u, 12f * u), style = line)
            drawArc(ink, -90f, 60f, false, Offset(6.2f * u, 6.2f * u), Size(11.6f * u, 11.6f * u), style = line)
        } else {
            drawRoundRect(ink, Offset(2.5f * u, 5f * u), Size(19f * u, 14f * u), androidx.compose.ui.geometry.CornerRadius(2f * u), style = line)
            drawCircle(ink, 2f * u, Offset(8.5f * u, 11f * u), style = line)
            drawCircle(ink, 2f * u, Offset(15.5f * u, 11f * u), style = line)
            drawLine(ink, Offset(10.5f * u, 11f * u), Offset(13.5f * u, 11f * u), 1.8f * u)
            val p = androidx.compose.ui.graphics.Path().apply { moveTo(7f * u, 19f * u); lineTo(8.5f * u, 16f * u); lineTo(15.5f * u, 16f * u); lineTo(17f * u, 19f * u) }
            drawPath(p, ink, style = line)
        }
    }
}

/** The card for [c]. */
@Composable
internal fun HopbackCard(
    c: Card, s: StoryScope, clock: CardClock, label: HopbackLabel.Content, look: HopbackLabel.Look, onLook: (HopbackLabel.Look) -> Unit, onSkip: () -> Unit,
) {
    when (c) {
        Card.REWIND -> RewindCard(s, clock)
        Card.NEEDLE -> NeedleCard(s, clock, onSkip)
        Card.ROTATION -> RotationCard(s, clock)
        Card.TOP_SONGS -> TopSongsCard(s, clock)
        Card.TOP_ARTISTS -> TopArtistsCard(s, clock)
        Card.COUNTER -> CounterCard(s, clock)
        Card.GROOVES -> GroovesCard(s, clock)
        Card.SPEED -> SpeedCard(s, clock)
        Card.SIDES -> SidesCard(s, clock)
        Card.LABEL -> LabelCard(s, clock, label, look, onLook)
    }
}
