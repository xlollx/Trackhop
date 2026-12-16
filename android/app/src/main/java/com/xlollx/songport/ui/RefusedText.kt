package com.xlollx.songport.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.xlollx.songport.R

// Songs a sync's target found and refused when they were added (SyncReport.rejected, with the
// service's answer): fixed by hand like the songs not found, with another version or none, and said
// apart from them, as the server's pages say them: never counted or listed as "not found".

/**
 * The words for [total] songs to fix by hand, [refused] of which [service] refused when they were added
 * (null: more than one service did), as string ids with their arguments: "Not found: N", "Refused by X: M".
 */
internal fun toFixParts(total: Int, refused: Int, service: String?): List<Pair<Int, List<Any>>> {
    val r = refused.coerceIn(0, maxOf(total, 0))
    val notFound = total - r
    return buildList {
        if (notFound > 0 || r == 0) add(R.string.pill_not_found to listOf<Any>(notFound))
        if (r > 0) add(if (service != null) R.string.pill_refused to listOf<Any>(service, r) else R.string.pill_refused_count to listOf<Any>(r))
    }
}

/** [toFixParts] in words, one after the other. */
@Composable
internal fun toFixText(total: Int, refused: Int, service: String?): String =
    toFixParts(total, refused, service).map { (id, args) -> stringResource(id, *args.toTypedArray()) }.joinToString(" · ")
