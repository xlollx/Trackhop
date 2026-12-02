package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.platform.WebViewInfo
import com.xlollx.songport.shared.WebViewAge

/**
 * "Your Android System WebView/Chrome may be outdated", shown in Accounts when the phone's WebView is
 * below [WebViewAge.MIN_MAJOR]. Only a notice: nothing is blocked. The button opens the Play page of the
 * WebView in use; one without a Play page (Vanadium, the AOSP WebView) gets the text alone.
 */
@Composable
fun WebViewOldNotice(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val old = remember { WebViewInfo.outdated(ctx) } ?: return
    Card(
        modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(Modifier.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = if (WebViewAge.hasPlayPage(old.packageName)) 4.dp else 12.dp), verticalAlignment = Alignment.Top) {
            Icon(Icons.Filled.Info, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.webview_old_notice, old.versionName.orEmpty()), style = MaterialTheme.typography.bodyMedium)
                if (WebViewAge.hasPlayPage(old.packageName)) TextButton(
                    onClick = { WebViewInfo.openPlay(ctx, old) },
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.webview_old_update)) }
            }
        }
    }
}
