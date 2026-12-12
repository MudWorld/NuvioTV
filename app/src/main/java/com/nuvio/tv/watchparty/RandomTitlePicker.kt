package com.nuvio.tv.watchparty

import kotlin.random.Random

/**
 * WatchParty item 14 ("Zufall" in the library): one hit plus up to three suggestions.
 * Unwatched titles are preferred; watched ones only fill up when there are not enough unwatched.
 */
object RandomTitlePicker {
    fun <T> pick(
        items: List<T>,
        isWatched: (T) -> Boolean,
        count: Int = 4,
        exclude: Set<T> = emptySet(),
        random: Random = Random.Default,
    ): List<T> {
        if (items.isEmpty() || count <= 0) return emptyList()
        val pool = items.distinct().filterNot { it in exclude }.ifEmpty { items.distinct() }
        val (watched, unwatched) = pool.partition(isWatched)
        return (unwatched.shuffled(random) + watched.shuffled(random)).take(count)
    }
}
