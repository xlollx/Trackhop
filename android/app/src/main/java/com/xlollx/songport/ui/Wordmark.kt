package com.xlollx.songport.ui

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R

/**
 * The "trackhop" wordmark (hop4 H2, Outfit Bold drawn as outlines), [height] tall, in [color]: the
 * thinned reversed cut on a light colour (a dark background), the normal one otherwise. Read by
 * TalkBack as the app's name. For the brand places (About, onboarding), not page titles.
 */
@Composable
fun BrandWordmark(height: Dp = 24.dp, color: Color = MaterialTheme.colorScheme.onSurface, modifier: Modifier = Modifier) {
    val name = stringResource(R.string.app_name)
    Icon(
        painterResource(if (color.luminance() > 0.5f) R.drawable.ic_wordmark_reversed else R.drawable.ic_wordmark),
        contentDescription = null,
        tint = color,
        modifier = modifier.height(height).width(height * (862.85f / 213.74f)).semantics { contentDescription = name },
    )
}

/** The "hopback" wordmark's width for its height (docs/assets/hopback-wordmark.svg's viewBox). */
internal const val HOPBACK_WORDMARK_RATIO = 804.46f / 213.74f

/**
 * Hopback's name as its wordmark: the "hop" of the trackhop one (the h tilted, the o raised like a
 * record) and "back" in the same Outfit Bold, [height] tall, in [color] (the thinned reversed cut on
 * a light colour, as [BrandWordmark]). Read by TalkBack as "Hopback".
 */
@Composable
fun HopbackWordmark(height: Dp = 24.dp, color: Color = MaterialTheme.colorScheme.onSurface, modifier: Modifier = Modifier) {
    val name = stringResource(R.string.hopback_name)
    Icon(
        painterResource(if (color.luminance() > 0.5f) R.drawable.ic_hopback_wordmark_reversed else R.drawable.ic_hopback_wordmark),
        contentDescription = null,
        tint = color,
        modifier = modifier.height(height).width(height * HOPBACK_WORDMARK_RATIO).semantics { contentDescription = name },
    )
}
