package com.nuvio.tv.watchparty

/**
 * WatchParty item 5: subtitles follow the source language ("Automatisch").
 * English-only sources → English subtitles first, German as second choice; German-only → German.
 * "none" (subtitles off) and an explicit choice in the player are always respected (the caller checks the latter).
 */
object SubtitleFollowRules {
    fun resolve(mode: SourceLanguageMode, preferred: String, secondary: String?): Pair<String, String?> {
        if (preferred.equals("none", ignoreCase = true)) return preferred to secondary
        return when (mode) {
            SourceLanguageMode.ENGLISH_ONLY -> "en" to "de"
            SourceLanguageMode.GERMAN_ONLY -> "de" to (secondary?.takeIf { !it.equals("de", true) } ?: "en")
            SourceLanguageMode.BOTH -> preferred to secondary
        }
    }
}
