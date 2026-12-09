package com.xlollx.songport.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.platform.env
import com.xlollx.songport.providers.BuiltIn
import com.xlollx.songport.providers.LastFmProvider

/**
 * A connected Last.fm account's last.fm website session (#134), where the build has the website
 * sign-in ([BuiltIn.lastFmWebSignIn]: GitHub and F-Droid; nothing in the store builds): signed in;
 * ended ("Sign in again", after the site refused it twice, or the keep-alive found it gone); or none
 * yet ("Sign in on last.fm (website)"). Each opens the same sign-in page.
 */
@Composable
internal fun LastFmWebSection(p: LastFmProvider, onChanged: () -> Unit, onMessage: (String) -> Unit) {
    val ctx = LocalContext.current
    val signIn = remember(p.id) { BuiltIn.lastFmWebSignIn(ctx, p.id) } ?: return
    val env = ctx.env
    val on = remember(p.id) { p.webCookies(env) != null }
    val ended = remember(p.id) { p.webSessionEnded(env) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            r.data?.getStringExtra("message")?.let(onMessage)
            onChanged()
        }
    }
    Spacer(Modifier.height(8.dp))
    when {
        ended -> PageNote(
            stringResource(R.string.lastfm_web_session_ended), tone = Tone.Error,
            trailing = { Button(onClick = { launcher.launch(signIn) }) { Text(stringResource(R.string.sign_in_again)) } },
        )
        on -> PageNote(stringResource(R.string.lastfm_web_session_on), tone = Tone.Ok)
        else -> PageNote(
            stringResource(R.string.lastfm_web_signin_desc),
            trailing = { TextButton(onClick = { launcher.launch(signIn) }) { Text(stringResource(R.string.lastfm_web_signin)) } },
        )
    }
}
