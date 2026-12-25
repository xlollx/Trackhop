package com.xlollx.songport.ui

import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.heading
import com.xlollx.songport.providers.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.xlollx.songport.platform.env
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import android.content.Intent
import android.net.Uri
import com.xlollx.songport.BuildConfig
import com.xlollx.songport.R
import kotlinx.coroutines.launch

/** The welcome's page about plugins: GitHub and F-Droid builds only, and only once plugins are on ([PluginsSwitch]). */
internal object PluginsOnboarding {
    val shown: Boolean get() = !BuildConfig.STORE_BUILD && com.xlollx.songport.plugins.PluginsSwitch.shown
}

private val PAGES: Int get() = if (PluginsOnboarding.shown) 5 else 4

/**
 * First start, in three pages: what Trackhop does (the services it joins), the three moves, and how
 * logins are kept and why the app is free. Skip goes straight to the app; the last page offers the
 * guided first sync, and its main button the choice of the first service to connect ([onConnect]).
 * Who comes from another phone goes from the first page to the set-up's file ([onRestore]).
 * Discover shows itself in its tab; the site and the code are in Settings › About.
 */
@Composable
fun OnboardingScreen(onDone: () -> Unit, onTour: () -> Unit = onDone, onConnect: () -> Unit = onDone, onRestore: () -> Unit = onDone) {
    val pager = rememberPagerState { PAGES }
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == PAGES - 1
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().themePage()) {
            HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { page ->
                when (page) {
                    0 -> WelcomePage(onRestore)
                    1 -> StylePage()
                    2 -> StepsPage()
                    3 -> if (PluginsOnboarding.shown) PluginsPage() else TrustPage()
                    else -> TrustPage()
                }
            }
            // Skip, the dots and Next stay in the same place on every page.
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f).padding(end = 12.dp)) {
                    if (!last) TextButton(onClick = onDone, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.onboarding_skip), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    // The end of the welcome offers the guided first sync, once; Start goes straight in.
                    else TextButton(onClick = onTour, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.tour_offer)) }
                }
                Dots(pager.currentPage)
                Box(Modifier.weight(1f).padding(start = 12.dp), contentAlignment = Alignment.CenterEnd) {
                    if (last) {
                        Button(onClick = onConnect, modifier = Modifier.heightIn(min = 48.dp).themeAction(androidx.compose.material3.ButtonDefaults.shape), colors = themedButtonColors()) { Text(stringResource(R.string.onboarding_connect_first), textAlign = TextAlign.Center) }
                    } else {
                        Button(onClick = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, modifier = Modifier.heightIn(min = 48.dp).themeAction(androidx.compose.material3.ButtonDefaults.shape), colors = themedButtonColors()) {
                            Text(stringResource(R.string.onboarding_next))
                            Spacer(Modifier.width(6.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Dots(current: Int) {
    val label = stringResource(R.string.onboarding_page, current + 1, PAGES)
    Row(Modifier.semantics { contentDescription = label }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(PAGES) { i ->
            val on = i == current
            val w by animateDpAsState(if (on) 22.dp else 8.dp, label = "dot")
            val c by animateColorAsState(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, label = "dotColor")
            Box(Modifier.height(8.dp).width(w).clip(CircleShape).background(c))
        }
    }
}

/** A page's text: a readable column in the middle of a wide screen, the full width on a phone. */
private fun ColumnScope.readable(): Modifier = Modifier.widthIn(max = WindowLayout.READABLE_CONTENT).fillMaxWidth().align(Alignment.CenterHorizontally)

/** The page's art on the brand beam, under the status bar. */
@Composable
private fun Hero(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .brandBeam(edgeY = 0.3f)
            .statusBarsPadding()
            .padding(horizontal = 24.dp, vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp),
        content = content,
    )
}

/** Page 1: the mark among the services it joins, and what the app is for. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun WelcomePage(onRestore: () -> Unit) {
    val ctx = LocalContext.current
    val logos = remember {
        // Amazon Music only where the build carries its connector: the Play build reaches it through
        // a separately installed plugin, so it does not show it as a service of its own.
        // The same goes for the other quick sign-in services (Qobuz, Anghami): only where built in.
        // SoundCloud too: without a built-in connector the Play build lists it as not available.
        val builtInOnly = setOf("amazon", "qobuz_web", "anghami_web", "soundcloud")
        listOf("spotify", "apple", "ytm", "amazon", "tidal", "deezer", "qobuz_web", "soundcloud", "anghami_web", "subsonic", "jellyfin", "emby", "plex")
            .filter { it !in builtInOnly || com.xlollx.songport.providers.BridgePlugin.builtIn }
            .mapNotNull { id -> Providers.services().firstOrNull { it.serviceId == id } }
            // Deezer's official route is not offered to new users (Deezer accepts no new apps): its mark
            // stays only where the build reaches Deezer another way.
            .filter { it !is com.xlollx.songport.providers.DeezerProvider || it.offered(ctx.env) || com.xlollx.songport.providers.BridgePlugin.builtIn }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Hero {
            BrandTile(88.dp)
            BrandWordmark(36.dp, color = Color.White)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                logos.forEach { ServiceLogo(it, 44.dp) }
            }
        }
        Column(readable().padding(horizontal = 24.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.onboarding_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.onboarding_intro), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Store builds without a connector plugin: which services this version reaches, and where the others are explained.
            OfficialOnlyNotice(stringResource(R.string.official_only_intro), Modifier.padding(top = 6.dp))
            TextButton(onClick = onRestore, modifier = Modifier.heightIn(min = 48.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp)) {
                Text(stringResource(R.string.onboarding_other_phone))
            }
        }
    }
}

/** Page 3: connect, create, let it run, as three linked steps. */
@Composable
private fun StepsPage() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Hero {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HeroIcon(Icons.Filled.AccountCircle)
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Color.White.copy(alpha = 0.7f))
                HeroIcon(Icons.Filled.PlaylistAdd)
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = Color.White.copy(alpha = 0.7f))
                HeroIcon(Icons.Filled.Sync)
            }
        }
        Column(readable().padding(horizontal = 16.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Each step in the colour of where it happens: Accounts' teal, the syncs' own, then the schedule.
            StepRow(Icons.Filled.AccountCircle, stringResource(R.string.onboarding_step1_title), stringResource(R.string.onboarding_step1_desc), JobColor.TEAL)
            StepRow(Icons.Filled.PlaylistAdd, stringResource(R.string.onboarding_step2_title), stringResource(R.string.onboarding_step2_desc))
            StepRow(Icons.Filled.Schedule, stringResource(R.string.onboarding_step3_title), stringResource(R.string.onboarding_step3_desc), JobColor.BLUE)
        }
    }
}

/**
 * Page 2, in the welcome only (an update never shows it): the look, the current one chosen, so
 * Next never waits on a choice. Each tap applies at once: the welcome redraws in it. Light, dark or
 * the phone's own below.
 */
@Composable
private fun StylePage() {
    val store = com.xlollx.songport.data.Store.get(LocalContext.current)
    val settings = store.state.collectAsState().value.settings
    // Walnut: the title on the wood band, as every page's header (and under the status bar's light icons).
    val wood = themeWoodBrush()
    val ink = onWood()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(
            Modifier.fillMaxWidth()
                .then(if (wood != null) Modifier.clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)).background(wood) else Modifier)
                .statusBarsPadding().padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = if (wood != null) 20.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.onboarding_style_title), style = MaterialTheme.typography.headlineLarge, color = ink ?: MaterialTheme.colorScheme.onSurface, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.onboarding_style_text), style = MaterialTheme.typography.bodyLarge, color = LocalThemeLook.current.tokens.wood?.on2?.takeIf { ink != null } ?: MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(readable().padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            StyleChoiceList(settings.themeStyle, onSelect = { k -> store.updateSettings { it.copy(themeStyle = k) } })
            val mode = ThemeMode.of(settings.themeMode)
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { m ->
                    androidx.compose.material3.FilterChip(
                        selected = m == mode, onClick = { store.updateSettings { it.copy(themeMode = m.name) } },
                        shape = CircleShape, colors = themedChipColors(), modifier = Modifier.weight(1f),
                        label = {
                            Text(
                                stringResource(when (m) { ThemeMode.SYSTEM -> R.string.settings_theme_system; ThemeMode.LIGHT -> R.string.settings_theme_light; ThemeMode.DARK -> R.string.settings_theme_dark }),
                                maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
                            )
                        },
                    )
                }
            }
        }
    }
}

/** The page before the last in the GitHub and F-Droid builds: plugins, added whenever the user likes, each asking first. */
@Composable
private fun PluginsPage() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Hero { HeroIcon(Icons.Filled.Extension, 72.dp) }
        Column(readable().padding(horizontal = 24.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.onboarding_plugins_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.onboarding_plugins_text), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

/** The last page: logins stay on the phone; why the app is free. */
@Composable
private fun TrustPage() {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Hero { HeroIcon(Icons.Filled.Lock, 72.dp) }
        Column(readable().padding(horizontal = 24.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(R.string.security_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
            Text(stringResource(R.string.onboarding_security), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.onboarding_credentials), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            // Why it is free, on a card of its own with the way to support it.
            PageCard {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(stringResource(R.string.free_why_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
                    // The Play build never points to payments outside Google Play: no coffee there.
                    Text(stringResource(if (com.xlollx.songport.BuildConfig.STORE_BUILD) R.string.settings_free_note else R.string.free_why_body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!BuildConfig.STORE_BUILD && (BuildConfig.KOFI_URL.isNotBlank() || BuildConfig.SPONSORS_URL.isNotBlank())) {
                        TextButton(onClick = { openSupport(ctx) }, modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(Icons.Filled.Favorite, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.support_row))
                        }
                    } else Spacer(Modifier.height(4.dp))
                }
            }
        }
    }
}

@Composable
private fun HeroIcon(icon: ImageVector, size: Dp = 56.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(size * 0.5f))
    }
}

/**
 * One thing the app does, on a card of its own as the rows of Tools and Settings are: the sign on a
 * tile in [accent] (the colour its tab wears), a title and a line under it.
 */
@Composable
private fun StepRow(icon: ImageVector, title: String, desc: String, accent: JobColor? = null) {
    val dark = LocalAppDark.current
    val color = accent?.let { if (dark) it.dark else it.light } ?: MaterialTheme.colorScheme.primary
    PageCard {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(lerp(MaterialTheme.colorScheme.surfaceContainerHighest, color, if (dark) 0.28f else 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = if (dark) color else lerp(color, MaterialTheme.colorScheme.onSurface, 0.25f), modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(desc, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
