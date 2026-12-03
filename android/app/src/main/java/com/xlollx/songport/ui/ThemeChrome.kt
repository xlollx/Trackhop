package com.xlollx.songport.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.materials.ExperimentalHazeMaterialsApi
import dev.chrisbanes.haze.materials.HazeMaterials

/**
 * The tabs along the bottom in the current style: a floating bar (64dp, 16dp in from the edges,
 * the active tab a pill with its name, the others their icon, still named for TalkBack) in glass,
 * or in wood for Walnut; Classic's full-width tab bar with every name under its icon. At a large
 * font size the floating bar is what it was already: only the active tab keeps its name.
 */
@OptIn(ExperimentalHazeMaterialsApi::class)
@Composable
fun ThemedTabBar(
    tabs: List<Triple<Int, ImageVector, Int>>, tab: Int, onTab: (Int) -> Unit, tabModifier: (Int) -> Modifier,
    bigText: Boolean, haze: HazeState, modifier: Modifier = Modifier,
) {
    val look = LocalThemeLook.current
    if (!look.spec.floatingBar) {
        Column(modifier.hazeEffect(state = haze, style = HazeMaterials.thin(MaterialTheme.colorScheme.surface))) {
            HorizontalDivider(thickness = Dp.Hairline, color = MaterialTheme.colorScheme.outlineVariant)
            NavigationBar(containerColor = Color.Transparent, windowInsets = NavigationBarDefaults.windowInsets) {
                tabs.forEach { (label, icon, index) ->
                    val name = stringResource(label)
                    NavigationBarItem(
                        modifier = tabModifier(index),
                        selected = tab == index,
                        onClick = { onTab(index) },
                        icon = { Icon(icon, contentDescription = if (bigText) name else null) },
                        label = { com.xlollx.songport.TabLabel(name) },
                        alwaysShowLabel = !bigText,
                        // The tab bar of grouped lists: the chosen tab in the accent, no pill behind it.
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = Color.Transparent,
                            selectedIconColor = MaterialTheme.colorScheme.primary, selectedTextColor = MaterialTheme.colorScheme.primary,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant, unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                    )
                }
            }
        }
        return
    }
    val wood = themeWoodBrush()
    val knob = themeKnob()
    val shape = CircleShape
    val idle = onWood()?.let { look.tokens.wood?.on2 } ?: MaterialTheme.colorScheme.onSurfaceVariant
    Box(modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).shadow(10.dp, shape, ambientColor = Color.Black.copy(alpha = 0.25f), spotColor = Color.Black.copy(alpha = 0.25f))
                .clip(shape)
                .then(if (wood != null) Modifier.background(wood) else Modifier.hazeEffect(state = haze, style = HazeMaterials.thin(MaterialTheme.colorScheme.surfaceContainerLow)))
                .border(Dp.Hairline, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), shape)
                .selectableGroup()
                .padding(6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            tabs.forEach { (label, icon, index) ->
                val name = stringResource(label)
                val on = tab == index
                val fill = when {
                    !on -> Modifier
                    knob != null -> Modifier.background(knob.first, shape)
                    else -> Modifier.background(MaterialTheme.colorScheme.secondaryContainer, shape)
                }
                val ink = if (!on) idle else knob?.second ?: MaterialTheme.colorScheme.onSecondaryContainer
                Row(
                    tabModifier(index).weight(if (on) 2.3f else 1f).height(52.dp).clip(shape).then(fill)
                        // Named in words where the name is not shown, so TalkBack (and a tap by name) still finds it.
                        .then(if (on) Modifier else Modifier.semantics { text = androidx.compose.ui.text.AnnotatedString(name) })
                        .selectable(selected = on, role = Role.Tab, onClick = { onTab(index) })
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CompositionLocalProvider(LocalContentColor provides ink) {
                        Icon(icon, contentDescription = null)
                        if (on) {
                            Spacer(Modifier.width(6.dp))
                            Box(Modifier.weight(1f, fill = false)) { com.xlollx.songport.TabLabel(name) }
                        }
                    }
                }
            }
        }
    }
}

/** The main action's fill in the current style (Satin's label, Vinyl's black and gold), or null for the primary. */
@Composable
fun Modifier.themeAction(shape: androidx.compose.ui.graphics.Shape = CircleShape): Modifier {
    val brush = LocalThemeLook.current.tokens.action ?: return this
    return this.clip(shape).background(brush)
}

/** What reads on [themeAction]: its own ink, or the primary's. */
@Composable
fun onThemeAction(): Color = LocalThemeLook.current.tokens.onAction ?: MaterialTheme.colorScheme.onPrimary

/** The main action's container when [themeAction] paints it: clear; else the primary. */
@Composable
fun themeActionContainer(): Color = if (LocalThemeLook.current.tokens.action != null) Color.Transparent else MaterialTheme.colorScheme.primary

/**
 * A filter chip's colours in the current style: chosen, it is filled like the style's selections
 * (Classic's blue, Satin's graphite, Vinyl's black or paper, Walnut's wood); Material's for Default.
 */
@Composable
fun themedChipColors(): androidx.compose.material3.SelectableChipColors {
    val look = LocalThemeLook.current
    val cs = MaterialTheme.colorScheme
    if (look.isDefault) return androidx.compose.material3.FilterChipDefaults.filterChipColors()
    val (bg, fg) = if (look.spec.cardDeco == CardDeco.TILE) cs.primary to cs.onPrimary else cs.secondary to cs.onSecondary
    return androidx.compose.material3.FilterChipDefaults.filterChipColors(
        selectedContainerColor = bg, selectedLabelColor = fg, selectedLeadingIconColor = fg, selectedTrailingIconColor = fg,
    )
}

/**
 * The five styles to choose from, each with a small picture of itself, its name and a line about
 * it; the chosen one ticked. In Settings › Appearance and in the welcome's "Choose your style".
 */
@Composable
fun StyleChoiceList(selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val dark = LocalAppDark.current
    Column(modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ThemeStyle.all.forEach { spec ->
            val on = spec.key == selected || (spec === ThemeStyle.Default && ThemeStyle.all.none { it.key == selected })
            Row(
                Modifier.fillMaxWidth().heightIn(min = 56.dp).clip(MaterialTheme.shapes.medium)
                    .then(if (on) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, MaterialTheme.shapes.medium) else Modifier)
                    .selectable(selected = on, role = Role.RadioButton) { onSelect(spec.key) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StyleSwatch(spec, dark)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    androidx.compose.material3.Text(stringResource(spec.label), style = MaterialTheme.typography.bodyLarge)
                    androidx.compose.material3.Text(stringResource(spec.description), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                androidx.compose.material3.RadioButton(selected = on, onClick = null)
            }
        }
    }
}

/**
 * A page's bar in the current style: Material's TopAppBar with the title a size larger, and for
 * Walnut in wood with rounded lower corners and the wood's light ink (the caller's [colors] give
 * way to it there). Same parameters as the TopAppBar it stands for.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun ThemedTopAppBar(
    title: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    navigationIcon: @Composable () -> Unit = {},
    actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {},
    windowInsets: androidx.compose.foundation.layout.WindowInsets = androidx.compose.material3.TopAppBarDefaults.windowInsets,
    colors: androidx.compose.material3.TopAppBarColors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(),
    scrollBehavior: androidx.compose.material3.TopAppBarScrollBehavior? = null,
) {
    val wood = themeWoodBrush()
    val ink = onWood()
    androidx.compose.material3.TopAppBar(
        title = { androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.headlineSmall) { title() } },
        modifier = if (wood != null) modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)).background(wood) else modifier,
        navigationIcon = navigationIcon,
        actions = actions,
        windowInsets = windowInsets,
        colors = if (wood != null && ink != null) androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
            containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent,
            titleContentColor = ink, navigationIconContentColor = ink, actionIconContentColor = ink,
        ) else colors,
        scrollBehavior = scrollBehavior,
    )
}

/** A main action's button colours in the current style, used with [themeAction] while it is enabled. */
@Composable
fun themedButtonColors(): androidx.compose.material3.ButtonColors =
    androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = themeActionContainer(), contentColor = onThemeAction())
