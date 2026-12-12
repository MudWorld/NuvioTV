package com.nuvio.tv.watchparty

/** WatchParty: small DE/EN texts for our own UI (follows the app language, German by default). */
object Wp {
    fun t(de: String, en: String): String =
        if (WatchPartyLanguagePrefs.effectiveTmdbLanguage() == "en") en else de
}
