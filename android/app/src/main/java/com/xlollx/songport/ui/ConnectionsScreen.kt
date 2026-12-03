package com.xlollx.songport.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.xlollx.songport.R
import com.xlollx.songport.net.HostLog
import com.xlollx.songport.providers.BuiltIn

/**
 * Settings › Advanced › Show connections, on a screen of its own (the list is long): the note about the
 * web connectors on top, every host with its requests and last time, newest or busiest first, a search,
 * and the button that clears the list. Search and order survive the activity being made anew.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectionsScreen(onClose: () -> Unit) {
    ScreenBackHandler(onClose)
    var version by remember { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var byCount by rememberSaveable { mutableStateOf(false) }
    val all = remember(version) { HostLog.entries() }
    val shown = remember(all, query, byCount) {
        all.filter { it.host.contains(query.trim(), ignoreCase = true) }
            .let { l -> if (byCount) l.sortedWith(compareByDescending<HostLog.Entry> { it.count }.thenByDescending { it.lastAt }) else l.sortedByDescending { it.lastAt } }
    }
    ThemedScaffold(
        topBar = {
            ThemedTopAppBar(
                title = { Text(stringResource(R.string.security_connections)) },
                navigationIcon = { IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.nav_back)) } },
            )
        },
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxWidth(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp + LocalBottomBarInset.current),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (BuiltIn.available) item { Text(stringResource(R.string.security_connections_web), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            if (all.isEmpty()) item { Text(stringResource(R.string.security_connections_none), style = MaterialTheme.typography.bodyMedium) }
            else {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(query, { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.connections_search)) })
                        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(!byCount, { byCount = false }, label = { Text(stringResource(R.string.connections_sort_recent)) })
                            FilterChip(byCount, { byCount = true }, label = { Text(stringResource(R.string.connections_sort_requests)) })
                        }
                    }
                }
                if (shown.isEmpty()) item { Text(stringResource(R.string.connections_no_match), style = MaterialTheme.typography.bodyMedium) }
                items(shown, key = { it.host }) { e ->
                    Column {
                        Text(e.host, style = MaterialTheme.typography.bodyMedium)
                        Text(stringResource(R.string.security_connections_count, e.count, formatDate(e.lastAt)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item {
                    TextButton(onClick = { HostLog.clear(); version++ }, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text(stringResource(R.string.security_connections_clear))
                    }
                }
            }
        }
    }
}
