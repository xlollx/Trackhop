package com.xlollx.songport.ui

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.material3.Slider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.launch
import androidx.compose.material.icons.filled.Upgrade
import androidx.compose.material.icons.filled.LocalCafe
import com.xlollx.songport.providers.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.semantics.heading
import com.xlollx.songport.R
import com.xlollx.songport.model.Schedule
import com.xlollx.songport.providers.MusicProvider
import com.xlollx.songport.providers.Providers
import java.text.DateFormat
import java.util.Date

// ---------------------------------------------------------------------------------------------
// Servizi
// ---------------------------------------------------------------------------------------------

@Composable
fun ProviderLabel(providerId: String, detail: String? = null, modifier: Modifier = Modifier) {
    val p = Providers.byId(providerId)
    val ctx = LocalContext.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        ProviderBadge(p, 20.dp, accountRing(p?.id))
        Spacer(Modifier.width(8.dp))
        Text(
            text = buildString {
                append(p?.label(ctx) ?: providerId)
                if (!detail.isNullOrBlank()) append(" · ").append(detail)
            },
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The small service mark in a chip: colour and initial, never the colour alone, and it tells
 * TalkBack which service it is. The chip's label carries the account name next to it.
 */
@Composable
fun ProviderDot(p: MusicProvider?, sizeDp: Int = 18) = ProviderBadge(p, sizeDp.dp)

/** The service's mark ([ServiceLogo]): its glyph on its colour, read by TalkBack as its name; [ring]: the account's colour round it. */
@Composable
fun ProviderBadge(p: MusicProvider?, size: Dp = 36.dp, ring: androidx.compose.ui.graphics.Color? = null) = ServiceLogo(p, size, ring = ring)

// ---------------------------------------------------------------------------------------------
// Blocchi di interfaccia condivisi
// ---------------------------------------------------------------------------------------------

/**
 * Runs [block] on the main thread. Compose state and snackbars are touched only there: after an IO
 * hop a coroutine can resume on the worker thread (the UI tests' effect dispatcher does), and a
 * state write from there may never reach the screen.
 */
suspend fun <T> onMain(block: suspend kotlinx.coroutines.CoroutineScope.() -> T): T =
    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main.immediate, block)

/** Warning: nothing failed, but something waits for the user (held-back removals, tracks not found). */
enum class Tone { Ok, Error, Neutral, Accent, Warning }

/** Etichetta di stato: colore + icona + testo, mai solo il colore. */
/** A status tone's background, as pills and badges wear it. */
@Composable
fun toneBackground(tone: Tone): Color = when (tone) {
    Tone.Ok -> Tones.successContainer()
    Tone.Error -> MaterialTheme.colorScheme.errorContainer
    Tone.Accent -> MaterialTheme.colorScheme.primaryContainer
    Tone.Neutral -> MaterialTheme.colorScheme.surfaceContainerHighest
    Tone.Warning -> Tones.warningContainer()
}

/** Text and icons on [toneBackground]. */
@Composable
fun toneContent(tone: Tone): Color = when (tone) {
    Tone.Ok -> Tones.onSuccessContainer()
    Tone.Error -> MaterialTheme.colorScheme.onErrorContainer
    Tone.Accent -> MaterialTheme.colorScheme.onPrimaryContainer
    Tone.Neutral -> MaterialTheme.colorScheme.onSurfaceVariant
    Tone.Warning -> Tones.onWarningContainer()
}

@Composable
fun StatusPill(text: String, tone: Tone, icon: ImageVector? = null, modifier: Modifier = Modifier, leading: (@Composable () -> Unit)? = null) {
    val bg = toneBackground(tone)
    val fg = toneContent(tone)
    Row(
        modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(4.dp))
        } else if (icon != null) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(text, color = fg, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/**
 * The state of one entry inside a list: a small dot in the tone's strong colour and the word beside
 * it, never the colour alone. [StatusPill] stays where the user must act at once or can tap it,
 * and for the tones that are not a problem (connected, beta, roles, AI).
 */
@Composable
fun StatusDot(text: String, tone: Tone, modifier: Modifier = Modifier) {
    val dot = when (tone) {
        Tone.Error -> MaterialTheme.colorScheme.error
        Tone.Warning -> Tones.warning()
        Tone.Ok -> Tones.onSuccessContainer()
        Tone.Accent -> MaterialTheme.colorScheme.primary
        Tone.Neutral -> MaterialTheme.colorScheme.outline
    }
    // As tall as a pill, so the two sit on one line.
    Row(modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(6.dp))
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium, maxLines = 1)
    }
}

/** Schermata vuota: un'icona, una frase, al massimo un pulsante. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    ctaLabel: String? = null,
    onCta: (() -> Unit)? = null,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(88.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(40.dp))
        }
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (ctaLabel != null && onCta != null) {
            Spacer(Modifier.height(20.dp))
            Button(onClick = onCta) { Text(ctaLabel) }
        }
        if (secondaryLabel != null && onSecondary != null) {
            Spacer(Modifier.height(if (ctaLabel != null) 4.dp else 20.dp))
            androidx.compose.material3.TextButton(onClick = onSecondary, modifier = Modifier.heightIn(min = 48.dp)) { Text(secondaryLabel) }
        }
    }
}

/**
 * Scheda con titolo opzionale: raggruppa le impostazioni in blocchi leggibili. The title is text,
 * not an action, so it is in the text colour: the accent is kept for what can be tapped.
 */
@Composable
fun SectionCard(title: String? = null, modifier: Modifier = Modifier, background: androidx.compose.ui.graphics.Brush? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = MaterialTheme.shapes.large
    Card(
        // A [background] wash goes over the card's usual colour.
        modifier.fillMaxWidth().then(
            if (background != null) Modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerLow).background(background) else Modifier,
        ),
        shape = shape,
        colors = CardDefaults.cardColors(containerColor = if (background != null) Color.Transparent else themeCardColor()),
    ) {
        Column(Modifier.then(if (background == null) Modifier.themeCard(shape) else Modifier).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != null) WholeWords(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 4.dp))
            content()
        }
    }
}

/**
 * A settings row that is one big switch: title, note and the control, with the whole row as the
 * touch target (56dp at least) and read out by TalkBack as a single switch.
 */
@Composable
fun SwitchRow(
    title: String, subtitle: String?, checked: Boolean, enabled: Boolean = true,
    modifier: Modifier = Modifier, help: (@Composable () -> Unit)? = null, onChange: (Boolean) -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp).clip(MaterialTheme.shapes.small)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch) { v ->
                haptics.performHapticFeedback(if (v) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                onChange(v)
            }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            WholeWords(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // A "?" sits between the words and the switch: its own target, outside the toggle.
        if (help != null && LocalHelpButtons.current) help() else Spacer(Modifier.width(16.dp))
        // The row owns the toggle; the switch only shows the state.
        Switch(checked = checked, onCheckedChange = null, enabled = enabled, colors = themedSwitchColors())
    }
}

/**
 * A settings row with a control on the right (button, value...). When [onClick] is given the whole
 * row is the target, as in Android's own settings; otherwise the control is.
 */
@Composable
fun SettingRow(title: String, desc: String, onClick: (() -> Unit)? = null, control: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(MaterialTheme.shapes.small)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            WholeWords(title, style = MaterialTheme.typography.bodyLarge)
            Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        control()
    }
}

/** A light tap you can feel, for the actions that start or save something. */
@Composable
fun rememberConfirmHaptic(): () -> Unit {
    val haptics = LocalHapticFeedback.current
    return { haptics.performHapticFeedback(HapticFeedbackType.Confirm) }
}

class MenuAction(
    val label: String, val onClick: () -> Unit, val destructive: Boolean = false, val enabled: Boolean = true,
    /** A leading icon; decorative, the label names the action. */
    val icon: ImageVector? = null,
    /** A second, smaller line under the label: what the action leads to. */
    val subtitle: String? = null,
    /** Set apart from the others: a tinted row in the primary colour (a menu's first, most wanted action). */
    val highlighted: Boolean = false,
)

/**
 * Le azioni secondarie stanno dietro un solo pulsante "Altro": la scheda resta pulita.
 *
 * The menu is a rounded sheet with an icon before each entry; the destructive ones (delete,
 * remove) come last, in the error colour, below a divider. [container] tints it (a sync card
 * passes its colour, see [jobMenuContainer]), [iconTint] colours the icons, and [title] puts a
 * small header on top that says what the menu is about. Plain colours only: no blend mode.
 */
@Composable
fun OverflowMenu(
    actions: List<MenuAction>, enabled: Boolean = true,
    container: Color = MaterialTheme.colorScheme.surfaceContainer,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    title: String? = null,
) {
    if (actions.isEmpty()) return
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, enabled = enabled) {
            Icon(Icons.Filled.MoreVert, stringResource(R.string.more_actions))
        }
        OverflowDropdown(open, { open = false }, actions, container, iconTint, title)
    }
}

/**
 * One choice among a few, a row each. For three or more whose words can be long: in a segmented row they
 * were cut off (a third of a phone's width holds one short word).
 */
@Composable
internal fun <T> RadioRows(items: List<Pair<T, Int>>, selected: T, modifier: Modifier = Modifier, tagOf: ((T) -> String)? = null, onPick: (T) -> Unit) {
    Column(modifier.fillMaxWidth().selectableGroup()) {
        items.forEach { (value, label) ->
            Row(
                Modifier.fillMaxWidth().then(tagOf?.let { Modifier.testTag(it(value)) } ?: Modifier).heightIn(min = 48.dp)
                    .selectable(selected = value == selected, role = Role.RadioButton) { onPick(value) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = value == selected, onClick = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** [OverflowMenu]'s list of actions, opened by something else (a tile held down); anchored to the parent. */
@Composable
fun OverflowDropdown(
    open: Boolean, onDismiss: () -> Unit, actions: List<MenuAction>,
    container: Color = MaterialTheme.colorScheme.surfaceContainer,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    title: String? = null,
) {
        DropdownMenu(
            expanded = open, onDismissRequest = onDismiss,
            shape = RoundedCornerShape(18.dp),
            containerColor = container,
            tonalElevation = 0.dp,
            shadowElevation = 6.dp,
            modifier = Modifier.widthIn(min = 200.dp),
        ) {
            if (title != null) {
                Text(
                    title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 260.dp).padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 6.dp).semantics { heading() },
                )
            }
            val (plain, destructive) = actions.partition { !it.destructive }
            plain.forEach { a -> OverflowItem(a, iconTint) { onDismiss(); a.onClick() } }
            if (destructive.isNotEmpty()) {
                if (plain.isNotEmpty() || title != null) HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
                destructive.forEach { a -> OverflowItem(a, iconTint) { onDismiss(); a.onClick() } }
            }
        }
}

@Composable
private fun OverflowItem(a: MenuAction, iconTint: Color, onClick: () -> Unit) {
    val error = MaterialTheme.colorScheme.error
    val primary = MaterialTheme.colorScheme.primary
    val ink = if (a.destructive) error else if (a.highlighted) primary else Color.Unspecified
    DropdownMenuItem(
        text = {
            if (a.subtitle == null) Text(a.label, style = MaterialTheme.typography.bodyLarge, color = ink)
            else Column(Modifier.padding(vertical = 6.dp)) {
                Text(a.label, style = MaterialTheme.typography.bodyLarge, color = ink, fontWeight = if (a.highlighted) androidx.compose.ui.text.font.FontWeight.SemiBold else null)
                Text(a.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        leadingIcon = a.icon?.let { icon -> { Icon(icon, contentDescription = null, tint = if (a.destructive) error else if (a.highlighted) primary else iconTint) } },
        enabled = a.enabled,
        onClick = onClick,
        // Rounded highlight inside the rounded sheet; 48 dp tall at least, as every touch target.
        modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 6.dp).clip(RoundedCornerShape(12.dp))
            .then(if (a.highlighted) Modifier.background(primary.copy(alpha = 0.12f)) else Modifier),
        contentPadding = PaddingValues(horizontal = 12.dp),
    )
}

/** Il marchio Trackhop (nota nell'anello), tinto con il colore che serve. */
@Composable
fun BrandMark(size: Dp = 28.dp, tint: Color = MaterialTheme.colorScheme.primary) {
    Icon(painterResource(R.drawable.ic_brand_mark), contentDescription = null, tint = tint, modifier = Modifier.size(size))
}

/**
 * The mark in white on the glass tile of the icon and the store graphics: white at 18 % with a
 * faint lighter edge, corners at 0.24 of the side, the mark filling two thirds of it. For the
 * brand surfaces (onboarding, the stats card), on the beam.
 */
@Composable
fun BrandTile(size: Dp = 40.dp) {
    val shape = RoundedCornerShape(size * 0.24f)
    Box(
        Modifier.size(size).clip(shape).background(Color.White.copy(alpha = 0.18f)).border(1.dp, Color.White.copy(alpha = 0.35f), shape),
        contentAlignment = Alignment.Center,
    ) {
        BrandMark(size * 0.8f, tint = Color.White)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopBar(
    title: String, showBrand: Boolean = true,
    /** Set: the bar slides away as the page scrolls on and comes back as it scrolls back. */
    scrollBehavior: androidx.compose.material3.TopAppBarScrollBehavior? = null,
    /** The bar's own colour; clear on the main tabs, whose page (the style's material, [themePage]) goes on behind it. */
    containerColor: Color = MaterialTheme.colorScheme.surface,
    /** A main tab's page: its name as a large title (the style's headline), without the mark beside it. */
    large: Boolean = false,
    /**
     * With a blank [title] (the Syncs tab): what follows the mark in the title's place, in the width the
     * actions leave. The bar measures its actions first, so this is what gives way in a narrow window.
     */
    beside: (@Composable RowScope.() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    // Walnut: the header is wood, its lower corners rounded, the text in the wood's light ink.
    val wood = themeWoodBrush()
    val ink = onWood()
    TopAppBar(
        modifier = if (wood != null) Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)).background(wood) else Modifier,
        title = {
            // A blank title (the Syncs tab): the mark alone, a little larger, named for TalkBack.
            if (title.isBlank()) {
                val name = androidx.compose.ui.res.stringResource(R.string.app_name)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.semantics { contentDescription = name; heading() }) { BrandMark(30.dp, tint = ink ?: MaterialTheme.colorScheme.primary) }
                    if (beside != null) {
                        Spacer(Modifier.width(12.dp))
                        beside()
                    }
                }
            } else Row(verticalAlignment = Alignment.CenterVertically) {
                if (showBrand && !large) {
                    BrandMark(26.dp, tint = ink ?: MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                }
                // Beside three buttons a long name ("Senkronizasyonlar") has little room on a narrow phone: smaller, never cut.
                if (large) FittedLine(title, MaterialTheme.typography.headlineLarge, minSize = 16.sp, modifier = Modifier.padding(end = 8.dp))
                else Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
        },
        actions = { OnWoodColors(ink.takeIf { wood != null }) { Row(verticalAlignment = Alignment.CenterVertically) { actions() } } },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = if (wood != null) Color.Transparent else containerColor,
            scrolledContainerColor = if (wood != null) Color.Transparent else containerColor,
            titleContentColor = ink ?: MaterialTheme.colorScheme.onSurface,
            navigationIconContentColor = ink ?: MaterialTheme.colorScheme.onSurface,
            actionIconContentColor = ink ?: MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        scrollBehavior = scrollBehavior,
    )
}

/** [text] on one line, in [style] or as much smaller (down to [minSize]) as it takes to read whole. */
@Composable
internal fun FittedLine(text: String, style: androidx.compose.ui.text.TextStyle, minSize: androidx.compose.ui.unit.TextUnit, modifier: Modifier = Modifier) {
    androidx.compose.foundation.text.BasicText(
        text, modifier,
        style = style.copy(color = androidx.compose.material3.LocalContentColor.current),
        maxLines = 1,
        autoSize = androidx.compose.foundation.text.TextAutoSize.StepBased(minFontSize = minSize, maxFontSize = style.fontSize, stepSize = 0.5.sp),
    )
}

// ---------------------------------------------------------------------------------------------
// Testi
// ---------------------------------------------------------------------------------------------

@Composable
fun scheduleLabel(s: Schedule): String = stringResource(
    when (s) {
        Schedule.MANUAL -> R.string.schedule_manual
        Schedule.HOURLY -> R.string.schedule_hourly
        Schedule.EVERY_6H -> R.string.schedule_6h
        Schedule.DAILY -> R.string.schedule_daily
        Schedule.WEEKLY -> R.string.schedule_weekly
    }
)

/** A step of the timing slider in words: "Manual only", "Every 3 hours", "Daily", "Every 2 days", "Weekly". */
@Composable
fun stepLabel(minutes: Int): String = when {
    minutes <= 0 -> stringResource(R.string.schedule_manual)
    minutes == 60 -> stringResource(R.string.schedule_hourly)
    minutes < 1440 -> stringResource(R.string.timing_every_hours, minutes / 60)
    minutes == 1440 -> stringResource(R.string.schedule_daily)
    minutes < 10080 -> stringResource(R.string.timing_every_days, minutes / 1440)
    else -> stringResource(R.string.schedule_weekly)
}

private fun dayNames(days: List<Int>): String = days.joinToString(", ") {
    java.time.DayOfWeek.of(it.coerceIn(1, 7)).getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault())
}

private fun fullDayName(day: Int): String =
    java.time.DayOfWeek.of(day.coerceIn(1, 7)).getDisplayName(java.time.format.TextStyle.FULL_STANDALONE, java.util.Locale.getDefault())
        .let { n -> if (n.isNotEmpty() && n.first().isDigit()) java.time.DayOfWeek.of(day.coerceIn(1, 7)).getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.getDefault()) else n }

/** The day a weekly sync saved before days could be chosen runs on: the day of its last run, else none. */
fun legacyWeeklyDay(job: com.xlollx.songport.model.SyncJob): Int? =
    if (job.days.isEmpty() && com.xlollx.songport.sync.Timing.interval(job) >= 10080 && job.lastRunEpoch > 0)
        java.time.Instant.ofEpochMilli(job.lastRunEpoch).atZone(java.time.ZoneId.systemDefault()).dayOfWeek.value else null

/** A sync's timing in words, for its card: "Every 3 hours", "Daily at 07:30", "Every Saturday at 09:00", "Mon, Wed, Fri at 08:00". */
@Composable
fun timingLabel(job: com.xlollx.songport.model.SyncJob): String {
    val T = com.xlollx.songport.sync.Timing
    if (job.days.size == 1) return stringResource(R.string.timing_weekly_on, fullDayName(job.days[0]), job.at ?: "09:00")
    if (job.days.isNotEmpty()) return stringResource(R.string.timing_at, dayNames(job.days), job.at ?: "09:00")
    legacyWeeklyDay(job)?.let { return stringResource(R.string.timing_weekly_on, fullDayName(it), job.at ?: "09:00") }
    val step = stepLabel(T.interval(job))
    return if (T.timed(job) && job.at != null) stringResource(R.string.timing_at, step, job.at!!) else step
}

/**
 * How often a sync runs: a slider that stops at manual, 1–23 hours, 1–6 days and a week, its value
 * read out above it; from a day up, the time of day. Weekly runs on one day of the week (a row of
 * days, one chosen: "Every Saturday at 09:00"); "On chosen days" takes two or more.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimingPicker(
    every: Int, at: String, daysCsv: String, onEvery: (Int) -> Unit, onAt: (String) -> Unit, onDays: (String) -> Unit,
    /** Off for a saved schedule: "Manual only" is not one, so neither its chip nor the slider's first stop is offered. */
    manual: Boolean = true,
) {
    val first = if (manual) 0 else 1
    val steps = com.xlollx.songport.sync.Timing.STEPS
    val index = steps.indexOf(every).takeIf { it >= 0 } ?: steps.indexOfFirst { it >= every }.coerceAtLeast(0)
    val days = daysCsv.split(",").mapNotNull { it.trim().toIntOrNull() }
    val today = java.time.LocalDate.now().dayOfWeek.value
    val weekly = days.size == 1 || (days.isEmpty() && every >= 10080)
    val chosenDays = days.size >= 2
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // The usual choices one tap away; the slider in between for the rest.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(0, 60, 360, 1440).filter { manual || it > 0 }.forEach { m ->
                FilterChip(selected = every == m && days.isEmpty(), onClick = { onDays(""); onEvery(m) }, label = { Text(stepLabel(m)) })
            }
            FilterChip(selected = weekly, onClick = {
                if (days.size != 1) { onEvery(10080); onDays(today.toString()) }
            }, label = { Text(stepLabel(10080)) })
            // Two or more days of the week.
            FilterChip(selected = chosenDays, onClick = {
                if (!chosenDays) { val first = days.firstOrNull() ?: today; onDays(listOf(first, first % 7 + 1).sorted().joinToString(",")) }
            }, label = { Text(stringResource(R.string.timing_custom_days)) })
        }
        Text(
            when {
                days.size == 1 -> stringResource(R.string.timing_weekly_on, fullDayName(days[0]), at)
                days.isNotEmpty() -> stringResource(R.string.timing_at, dayNames(days), at)
                else -> stepLabel(every)
            },
            style = MaterialTheme.typography.titleMedium,
        )
        if (days.isEmpty()) Slider(
            value = index.coerceAtLeast(first).toFloat(),
            onValueChange = {
                val m = steps[kotlin.math.round(it).toInt().coerceIn(first, steps.size - 1)]
                onEvery(m)
                // The slider's last stop is a week: it runs on a day, today's until another is picked.
                if (m >= 10080) onDays(today.toString())
            },
            valueRange = first.toFloat()..(steps.size - 1).toFloat(),
            steps = steps.size - 2 - first,
        )
        if (every >= 1440 || days.isNotEmpty()) {
            var picking by rememberSaveable { mutableStateOf(false) }
            OutlinedButton(onClick = { picking = true }) { Text(stringResource(R.string.timing_at_label, at)) }
            if (picking) {
                val t = runCatching { java.time.LocalTime.parse(at) }.getOrDefault(java.time.LocalTime.of(9, 0))
                RadioTimeDialog(t.hour * 60 + t.minute, onDismiss = { picking = false }) { m -> picking = false; onAt("%02d:%02d".format(m / 60, m % 60)) }
            }
        }
        if (days.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                (1..7).forEach { d ->
                    val on = d in days
                    FilterChip(selected = on, onClick = {
                        if (days.size == 1) { onDays(d.toString()); return@FilterChip }
                        val next = if (on) days - d else (days + d).sorted()
                        when {
                            // Every day is Daily; one day left is Weekly on that day.
                            next.size == 7 -> { onDays(""); onEvery(1440) }
                            next.isEmpty() -> onDays(today.toString())
                            else -> onDays(next.joinToString(","))
                        }
                    }, label = { Text(dayNames(listOf(d))) })
                }
            }
        }
    }
}

fun formatDate(epoch: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(epoch))

/** [playlistId] is where [provider] keeps the songs its user likes: its Liked songs, or Amazon's own playlist of them. */
fun likesPlaylist(provider: String?, playlistId: String?): Boolean =
    playlistId == MusicProvider.LIKED_ID || provider != null && Providers.byId(provider)?.isLikes(playlistId) == true

@Composable
fun playlistDisplayName(playlistId: String?, name: String, provider: String? = null): String = when (playlistId) {
    // The heart marks the service's own default list, the one every app has; Last.fm calls it "Loved tracks".
    MusicProvider.LIKED_ID -> "\u2665 " + stringResource(if (provider in com.xlollx.songport.providers.AudioscrobblerProvider.SERVICES) R.string.lastfm_loved else R.string.liked_songs)
    MusicProvider.ALBUMS_ID -> stringResource(R.string.saved_albums)
    MusicProvider.ARTISTS_ID -> stringResource(R.string.followed_artists)
    MusicProvider.PODCASTS_ID -> stringResource(R.string.followed_podcasts)
    MusicProvider.RECENT_ID -> stringResource(R.string.recently_played)
    // Amazon's own likes are a playlist, with the name its account gives it: the same heart.
    else -> if (likesPlaylist(provider, playlistId)) "\u2665 $name" else name
}

/** Under a playlist's name, where the likes are a playlist among the others (Amazon Music): which one they are, and which one only bears the name. Null elsewhere. */
@Composable
fun likesNote(provider: MusicProvider?, playlistId: String?, name: String): String? {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    return when (com.xlollx.songport.providers.LikesList.of(provider, playlistId, name, stringResource(R.string.liked_songs))) {
        com.xlollx.songport.providers.LikesList.LIKES -> stringResource(R.string.likes_list_note, provider!!.label(ctx))
        com.xlollx.songport.providers.LikesList.LOOKALIKE -> stringResource(R.string.likes_lookalike_note, provider!!.label(ctx))
        com.xlollx.songport.providers.LikesList.OTHER -> null
    }
}


/**
 * The warm cup in the Syncs bar: "Support Trackhop" (Ko-fi or GitHub Sponsors, in a sheet), as on the
 * site: visible without shouting. The cup alone, named for TalkBack. Only in the GitHub/F-Droid
 * build: the Play build never points to payments outside Google Play.
 */
@Composable
fun SupportButton() {
    if (com.xlollx.songport.BuildConfig.STORE_BUILD || (com.xlollx.songport.BuildConfig.KOFI_URL.isBlank() && com.xlollx.songport.BuildConfig.SPONSORS_URL.isBlank())) return
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val dark = LocalAppDark.current
    BarRoundButton(
        androidx.compose.ui.res.stringResource(com.xlollx.songport.R.string.support_row),
        if (dark) Color(0xFF4A3410) else Color(0xFFFFE2A8), Modifier.testTag(BAR_SUPPORT_TAG), onClick = { openSupport(ctx) },
    ) {
        Icon(androidx.compose.material.icons.Icons.Filled.LocalCafe, null, Modifier.size(20.dp), tint = if (dark) Color(0xFFFFDF9E) else Color(0xFF4A2C00))
    }
}

/** The update button and the cup in the Syncs bar (for the UI tests). */
const val BAR_UPDATE_TAG = "bar-update"
const val BAR_SUPPORT_TAG = "bar-support"

/** A round button of the Syncs bar: a 40dp disc of [container] in a 48dp target, named [label] for TalkBack. */
@Composable
internal fun BarRoundButton(label: String, container: Color, modifier: Modifier = Modifier, onClick: () -> Unit, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    Box(
        // Not clipped: a badge on the button's edge (the bell's count) would be cut off. The ripple stays round.
        modifier.size(48.dp)
            .clickable(
                interactionSource = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = androidx.compose.material3.ripple(bounded = false, radius = 24.dp),
                role = Role.Button, onClickLabel = label, onClick = onClick,
            )
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.matchParentSize().clip(CircleShape).background(container))
            content()
        }
    }
}
