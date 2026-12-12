package com.nuvio.tv.watchparty

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem

/** Pure text building for the banner (unit tested). */
object NewEpisodesBannerText {
    fun build(names: List<String>, german: Boolean = true): String? {
        val distinct = names.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (distinct.isEmpty()) return null
        val count = distinct.size
        val head = if (german) {
            if (count == 1) "1 neue Folge" else "$count neue Folgen"
        } else {
            if (count == 1) "1 new episode" else "$count new episodes"
        }
        val shown = distinct.take(3).joinToString(", ")
        val more = if (count > 3) (if (german) " und ${count - 3} weitere" else " and ${count - 3} more") else ""
        return "$head: $shown$more"
    }
}

/**
 * WatchParty item 9: "N neue Folgen" banner above Continue Watching, built from the
 * release alerts the next-up logic already computes (isReleaseAlert). Not focusable.
 */
@Composable
fun NewEpisodesBanner(items: List<ContinueWatchingItem>, modifier: Modifier = Modifier) {
    val text = remember(items) {
        val names = items.mapNotNull { (it as? ContinueWatchingItem.NextUp)?.info?.takeIf { info -> info.isReleaseAlert }?.name }
        NewEpisodesBannerText.build(names, german = WatchPartyLanguagePrefs.effectiveTmdbLanguage() != "en")
    } ?: return
    Row(
        modifier = modifier
            .padding(start = 48.dp, end = 48.dp, bottom = 8.dp)
            .background(Color(0xCCE50914), RoundedCornerShape(50))
            .padding(horizontal = 14.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "● $text",
            style = MaterialTheme.typography.labelLarge,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
