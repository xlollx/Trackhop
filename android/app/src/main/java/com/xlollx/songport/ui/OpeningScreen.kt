package com.xlollx.songport.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R

/**
 * The first frame, while the saved state is read (seconds, when it is large): the opening's own
 * colour, turntable and name, still, where the system's splash and [com.xlollx.songport.PixelIntro]
 * have them. It says nothing about the syncs, not known yet: no welcome, no empty list, no lock.
 */
@Composable
fun OpeningScreen() {
    val loading = stringResource(R.string.loading)
    Box(
        Modifier.fillMaxSize().background(colorResource(R.color.splash_background)).semantics { contentDescription = loading },
        contentAlignment = Alignment.Center,
    ) {
        Image(ImageBitmap.imageResource(R.drawable.splash_frame_14), null, Modifier.size(288.dp), filterQuality = FilterQuality.None)
        // As in the intro: 176 dp wide, its bottom edge 20 dp above the turntable.
        Image(painterResource(R.drawable.ic_wordmark_reversed), null, Modifier.offset(y = (-138).dp).size(176.dp, 44.dp))
    }
}
