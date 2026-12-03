package com.nuvio.tv.watchparty

import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.Stream

// WatchParty: hide streams by audio language. The German Providers plugins put the language into every stream name
// ("Huhu · Deutsch · voe.sx", "Aniworld · Japanisch, dt. UT · …"); addons usually say "German"/"GER"/"DE" or a flag.
enum class StreamLanguageFilter(val storageValue: String, val label: String) {
    ALL("all", "Alle Sprachen"),
    GERMAN_AND_SUBTITLED("german_subtitled", "Deutsch und deutsche Untertitel"),
    GERMAN_ONLY("german_only", "Nur Deutsch"),
    ;

    companion object {
        fun fromStorage(value: String?): StreamLanguageFilter =
            entries.firstOrNull { it.storageValue == value } ?: ALL
    }
}

object StreamLanguageClassifier {
    enum class Language { GERMAN, GERMAN_SUBTITLED, OTHER, UNKNOWN }

    private val subtitled = Regex(
        """dt\.\s*UT|\bOmU\b|ger(man)?[\s._-]*sub|deutsche?\s+untertitel|untertitel\s+deutsch""",
        RegexOption.IGNORE_CASE,
    )
    private val german = Regex("""deutsch|\bgerman\b|\bger\b|\bdeu\b""", RegexOption.IGNORE_CASE)

    // upper case only: a lower-case "de" is a word in French, Spanish and Dutch titles
    private val germanCode = Regex("""\bDE\b|🇩🇪""")
    private val english = Regex(
        """englisch|\benglish\b|\beng\b|\bdual(?:\s*audio)?\b|\bmulti(?:[\s-]*audio)?\b|🇬🇧|🇺🇸""",
        RegexOption.IGNORE_CASE,
    )
    private val englishCode = Regex("""\bEN\b""")
    private val foreignLanguage = Regex(
        """hindi|tamil|telugu|malayalam|kannada|punjabi|bengali|marathi|urdu|""" +
            """russisch|\brussian\b|\brus\b|französisch|\bfrench\b|\bfre\b|\bfra\b|""" +
            """spanisch|\bspanish\b|\bspa\b|italienisch|\bitalian\b|\bita\b|""" +
            """türkisch|\bturkish\b|\btur\b|arabisch|\barabic\b|\bara\b|""" +
            """polnisch|\bpolish\b|\bpol\b|portugiesisch|\bportuguese\b|\bpor\b|""" +
            """ptbr|esla|kurdish|ukrainian|indonesian|vietnamese|\bthai\b|""" +
            """chinese|mandarin|cantonese|korean|\bkor\b""",
        RegexOption.IGNORE_CASE,
    )
    private val other = Regex(
        """englisch|\benglish\b|\beng\b|französisch|\bfrench\b|spanisch|\bspanish\b|italienisch|\bitalian\b|""" +
            """japanisch|\bjapanese\b|türkisch|\bturkish\b|russisch|\brussian\b|\bOV\b|original|\bmulti\b|🇬🇧|🇺🇸""",
        RegexOption.IGNORE_CASE,
    )

    fun isGermanOrEnglishAllowed(stream: Stream, sourceMode: SourceLanguageMode): Boolean {
        val text = listOfNotNull(stream.name, stream.title, stream.description).joinToString(" · ")
        val hasGerman = german.containsMatchIn(text) || germanCode.containsMatchIn(text) || subtitled.containsMatchIn(text)
        val hasEnglish = english.containsMatchIn(text) || englishCode.containsMatchIn(text)
        val hasForeign = foreignLanguage.containsMatchIn(text)
        if (hasForeign && !hasGerman && !hasEnglish) return false
        return when (sourceMode) {
            SourceLanguageMode.ENGLISH_ONLY -> !(hasGerman && !hasEnglish)
            SourceLanguageMode.GERMAN_ONLY -> true
            SourceLanguageMode.BOTH -> true
        }
    }

    fun classify(stream: Stream): Language {
        val text = listOfNotNull(stream.name, stream.title, stream.description).joinToString(" · ")
        return when {
            subtitled.containsMatchIn(text) -> Language.GERMAN_SUBTITLED
            german.containsMatchIn(text) || germanCode.containsMatchIn(text) -> Language.GERMAN
            other.containsMatchIn(text) -> Language.OTHER
            else -> Language.UNKNOWN
        }
    }

    // UNKNOWN stays visible for ALL only: an addon that names no language is not known to be German.
    fun keeps(stream: Stream, filter: StreamLanguageFilter): Boolean = when (filter) {
        StreamLanguageFilter.ALL -> true
        StreamLanguageFilter.GERMAN_AND_SUBTITLED -> classify(stream).let { it == Language.GERMAN || it == Language.GERMAN_SUBTITLED }
        StreamLanguageFilter.GERMAN_ONLY -> classify(stream) == Language.GERMAN
    }

    fun apply(
        groups: List<AddonStreams>,
        filter: StreamLanguageFilter,
        sourceMode: SourceLanguageMode = WatchPartyLanguagePrefs.effectiveMode(),
    ): List<AddonStreams> = groups.map { group ->
        val allowed = group.streams.filter { isGermanOrEnglishAllowed(it, sourceMode) }
        val finalStreams = if (filter == StreamLanguageFilter.ALL || sourceMode == SourceLanguageMode.ENGLISH_ONLY) {
            allowed
        } else {
            allowed.filter { keeps(it, filter) }
        }
        group.copy(streams = finalStreams)
    }
}
