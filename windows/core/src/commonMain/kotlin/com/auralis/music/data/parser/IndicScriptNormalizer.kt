package com.auralis.music.data.parser

import java.text.Normalizer

/**
 * Normalizer and Phonetic Transliteration Engine for Indic Scripts (Devanagari, Gurmukhi, Bengali, etc.)
 * Provides seamless cross-script matching between Romanized metadata (e.g. "Raja Ji Ke Dilwa")
 * and native Indic script metadata (e.g. "राजा जी के दिलवा").
 */
object IndicScriptNormalizer {

    private val DIACRITIC_MARKS_REGEX = Regex("""[\u0300-\u036F]""")
    private val MULTI_WHITESPACE_REGEX = Regex("""\s+""")
    private val STRAY_MARKS_REGEX = Regex("""[\u0300-\u036F\u25CC\u093C\u093D]""")
    private val INDIC_STRIP_REGEX = Regex("""[\u0300-\u036F\u0900-\u0DFF\u25CC]""")
    private val SINGH_WORD_REGEX = Regex("""(?i)\bsingh\b""")
    private val SINH_WORD_REGEX = Regex("""(?i)\bsinh\b""")
    private val REPEATED_CHAR_REGEX = Regex("""(.)\1+""")
    private val NON_ALNUM_SPACE_REGEX = Regex("""[^\p{L}\p{Nd}\s]""")

    private val VOWEL_MAP = mapOf(
        // Devanagari Independent Vowels
        "अ" to "a", "आ" to "a", "इ" to "i", "ई" to "i", "उ" to "u", "ऊ" to "u",
        "ऋ" to "ri", "ए" to "e", "ऐ" to "ai", "ओ" to "o", "औ" to "au",
        "ऑ" to "o", "ऍ" to "e",
        // Gurmukhi Vowels
        "ਅ" to "a", "ਆ" to "a", "ਇ" to "i", "ਈ" to "i", "ਉ" to "u", "ਊ" to "u",
        "ਏ" to "e", "ਐ" to "ai", "ਓ" to "o", "ਔ" to "au",
        // Bengali Vowels
        "অ" to "a", "আ" to "a", "ই" to "i", "ঈ" to "i", "উ" to "u", "ঊ" to "u",
        "ঋ" to "ri", "এ" to "e", "ঐ" to "oi", "ও" to "o", "ঔ" to "ou"
    )

    /** Anusvara, chandrabindu and visarga: they follow the vowel, they don't replace it. */
    private val NASAL_OR_VISARGA = setOf("ं", "ँ", "ः", "ਂ", "ੰ", "ঁ", "ং", "ঃ")

    private val MATRA_MAP = mapOf(
        // Devanagari Matras
        "ा" to "a", "ि" to "i", "ी" to "i", "ु" to "u", "ू" to "u",
        "ृ" to "ri", "े" to "e", "ै" to "ai", "ो" to "o", "ौ" to "au",
        "ं" to "n", "ँ" to "n", "ः" to "h", "ॅ" to "e", "ॉ" to "o",
        // Gurmukhi Matras
        "ਾ" to "a", "ਿ" to "i", "ੀ" to "i", "ੁ" to "u", "ੂ" to "u",
        "ੇ" to "e", "ੈ" to "ai", "ੋ" to "o", "ੌ" to "au",
        "ਂ" to "n", "ੰ" to "n",
        // Bengali Matras
        "া" to "a", "ি" to "i", "ী" to "i", "ু" to "u", "ূ" to "u",
        "ৃ" to "ri", "ে" to "e", "ৈ" to "oi", "ো" to "o", "ৌ" to "ou",
        "ং" to "ng", "ঁ" to "n", "ঃ" to "h"
    )

    private val CONSONANT_MAP = mapOf(
        // Devanagari Consonants
        "क" to "k", "ख" to "kh", "ग" to "g", "घ" to "gh", "ङ" to "ng",
        "च" to "ch", "छ" to "chh", "ज" to "j", "झ" to "jh", "ञ" to "ny",
        "ट" to "t", "ठ" to "th", "ड" to "d", "ढ" to "dh", "ण" to "n",
        "त" to "t", "थ" to "th", "द" to "d", "ध" to "dh", "न" to "n",
        "प" to "p", "फ" to "ph", "ब" to "b", "भ" to "bh", "म" to "m",
        "य" to "y", "र" to "r", "ल" to "l", "व" to "v",
        "श" to "sh", "ष" to "sh", "स" to "s", "ह" to "h",
        // Devanagari Nukta Consonants (Composed & Pre-composed)
        "क़" to "k", "ख़" to "kh", "ग़" to "g", "ज़" to "z", "फ़" to "f",
        "ड़" to "d", "ढ़" to "dh", "य़" to "y", "ळ" to "l",
        "\u0958" to "k", "\u0959" to "kh", "\u095A" to "g", "\u095B" to "z",
        "\u095C" to "d", "\u095D" to "dh", "\u095E" to "f", "\u095F" to "y",
        // Gurmukhi Consonants
        "ਕ" to "k", "ਖ" to "kh", "ਗ" to "g", "ਘ" to "gh",
        "ਚ" to "ch", "ਛ" to "chh", "ਜ" to "j", "ਝ" to "jh",
        "ਟ" to "t", "ਠ" to "th", "ਡ" to "d", "ਢ" to "dh", "ਣ" to "n",
        "ਤ" to "t", "ਥ" to "th", "ਦ" to "d", "ਧ" to "dh", "ਨ" to "n",
        "ਪ" to "p", "ਫ" to "ph", "ਬ" to "b", "ਭ" to "bh", "ਮ" to "m",
        "ਯ" to "y", "ਰ" to "r", "ਲ" to "l", "ਵ" to "v", "ਸ" to "s", "ਹ" to "h",
        // Bengali Consonants
        "ক" to "k", "খ" to "kh", "গ" to "g", "ঘ" to "gh", "ঙ" to "ng",
        "চ" to "ch", "ছ" to "chh", "জ" to "j", "ঝ" to "jh", "ঞ" to "ny",
        "ট" to "t", "ঠ" to "th", "ড" to "d", "ঢ" to "dh", "ণ" to "n",
        "ত" to "t", "থ" to "th", "দ" to "d", "ਧ" to "dh", "ন" to "n",
        "প" to "p", "ফ" to "ph", "ব" to "b", "ভ" to "bh", "ম" to "m",
        "য" to "j", "র" to "r", "ল" to "l", "শ" to "sh", "ষ" to "sh", "স" to "s", "ਹ" to "h",
        "ড়" to "r", "ঢ়" to "rh", "য়" to "y"
    )

    private fun isVirama(c: Char): Boolean = c == '्' || c == '্' || c == '੍'

    /**
     * Checks whether text contains any Indic script characters (Devanagari, Bengali, Gurmukhi, Tamil, Telugu, etc.).
     */
    fun containsIndicScript(text: String): Boolean {
        for (ch in text) {
            val code = ch.code
            if (code in 0x0900..0x0DFF) return true
        }
        return false
    }

    /**
     * Normalizes punctuation, zero-width characters, and script quirks.
     */
    fun normalizeIndicText(text: String): String {
        var result = Normalizer.normalize(text, Normalizer.Form.NFC)
        result = result
            .replace('\u0964', ' ') // Devanagari Danda ।
            .replace('\u0965', ' ') // Devanagari Double Danda ॥
            .replace('\u093D', ' ') // Avagraha ऽ
            .replace("\u093C", "")  // Devanagari Nukta
            .replace("\u200C", "")  // Zero Width Non-Joiner (ZWNJ)
            .replace("\u200D", "")  // Zero Width Joiner (ZWJ)
            .replace('\uFEFF', ' ') // Byte Order Mark
            .replace("\u25CC", "")  // Dotted circle placeholder
            .replace(DIACRITIC_MARKS_REGEX, "") // Combining diacritical marks
            .replace(MULTI_WHITESPACE_REGEX, " ")
            .trim()
        return result
    }

    /**
     * Transliterates an Indic string into phonetic Latin Romanization tokens with proper schwa handling.
     */
    fun transliterateToPhoneticLatin(text: String): String {
        return transliterateToReadableHinglish(text)
    }

    /**
     * Converts Indic text (Hindi, Bhojpuri, Punjabi, Bengali, etc.) into clean, natural,
     * human-readable Hinglish / Romanized Latin phonetic lyrics with proper schwa deletion and capitalization.
     */
    fun transliterateToReadableHinglish(text: String): String {
        if (text.isBlank()) return text
        if (!containsIndicScript(text)) {
            // Strip any stray combining marks or dotted circles that might have leaked from external lyrics
            return text.replace(STRAY_MARKS_REGEX, "").trim()
        }

        val normalized = normalizeIndicText(text)
        val sb = StringBuilder()
        var prevHadVowel = false

        var i = 0
        while (i < normalized.length) {
            // Check 2-char combinations first (e.g. consonant + nukta if any remain)
            if (i + 1 < normalized.length) {
                val twoChar = normalized.substring(i, i + 2)
                val mappedTwo = CONSONANT_MAP[twoChar]
                if (mappedTwo != null) {
                    sb.append(mappedTwo)
                    i += 2
                    continue
                }
            }

            val chStr = normalized[i].toString()
            val ch = normalized[i]

            // Skip any isolated combining diacritics / nuktas
            if (ch == '\u093C' || ch == '\u093D' || ch == '\u25CC' || (ch.code in 0x0300..0x036F)) {
                i++
                continue
            }

            // 1. Independent Vowel
            val vowel = VOWEL_MAP[chStr]
            if (vowel != null) {
                sb.append(vowel)
                prevHadVowel = true
                i++
                continue
            }

            // 2. Consonant, with Hindi schwa deletion: the inherent "a" is dropped at the end of a
            // word (मन -> man, not mana) and between a vowel and a consonant that carries its own
            // vowel sign (भरता -> bharta, करना -> karna); it is kept everywhere else (मन -> man, not mn).
            val consonant = CONSONANT_MAP[chStr]
            if (consonant != null) {
                sb.append(consonant)
                val nextChar = if (i + 1 < normalized.length) normalized[i + 1] else null
                val nextStr = nextChar?.toString()

                if (nextChar != null && isVirama(nextChar)) {
                    prevHadVowel = false
                    i += 2
                    continue
                }
                if (nextStr != null && nextStr in NASAL_OR_VISARGA) {
                    // मं / मँ: the consonant keeps its schwa and the mark nasalises it ("man").
                    sb.append("a").append(MATRA_MAP[nextStr])
                    prevHadVowel = true
                    i += 2
                    continue
                }
                if (nextStr != null && MATRA_MAP.containsKey(nextStr)) {
                    sb.append(MATRA_MAP[nextStr])
                    prevHadVowel = true
                    i += 2
                    continue
                }

                val wordFinal = nextChar == null || nextStr!!.let { n -> !CONSONANT_MAP.containsKey(n) && !MATRA_MAP.containsKey(n) && !isVirama(nextChar) }
                val afterNext = if (i + 2 < normalized.length) normalized[i + 2].toString() else null
                // A short-i sign keeps the schwa before it (केसरिया -> kesariya, सरिता -> sarita).
                val nextConsonantHasVowelSign = nextStr != null && CONSONANT_MAP.containsKey(nextStr) &&
                    afterNext != null && MATRA_MAP.containsKey(afterNext) && afterNext !in NASAL_OR_VISARGA &&
                    afterNext != "ि" && afterNext != "ਿ"
                val dropSchwa = wordFinal || (prevHadVowel && nextConsonantHasVowelSign)
                if (!dropSchwa) sb.append("a")
                prevHadVowel = !dropSchwa
                i++
                continue
            }

            // 3. Matra standalone
            val matra = MATRA_MAP[chStr]
            if (matra != null) {
                sb.append(matra)
                i++
                continue
            }

            // 4. Other character (punctuation, English text, whitespace) ends the word
            prevHadVowel = false
            // 4. Other character (punctuation, English text, whitespace)
            // Filter out any unmapped Indic characters to prevent dotted circle glyph rendering
            if (ch.code in 0x0900..0x0DFF) {
                // Unmapped Indic symbol: ignore to prevent dotted placeholder
            } else {
                sb.append(chStr)
            }
            i++
        }

        val raw = sb.toString()
            .replace(INDIC_STRIP_REGEX, "")
            .replace("  ", " ")
            .trim()

        return raw.split(" ").joinToString(" ") { word ->
            if (word.isNotEmpty()) word.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() } else ""
        }
    }

    /**
     * Reduces Latin strings to canonical phonetic forms (e.g. 'w' <-> 'v', 'ee' <-> 'i', 'oo' <-> 'u', 'sh' <-> 's').
     */
    fun toPhoneticCanonical(text: String): String {
        return text.lowercase()
            .replace(SINGH_WORD_REGEX, "sing")
            .replace(SINH_WORD_REGEX, "sing")
            .replace("pawn", "pavn")
            .replace("pawan", "pavn")
            .replace("pavan", "pavn")
            .replace("dilwa", "dilva")
            .replace("dilava", "dilva")
            .replace("w", "v")
            .replace("ee", "i")
            .replace("oo", "u")
            .replace("aa", "a")
            .replace("sh", "s")
            .replace("z", "j")
            .replace("kh", "k")
            .replace("gh", "g")
            .replace("bh", "b")
            .replace("dh", "d")
            .replace("th", "t")
            .replace("ph", "f")
            .replace(REPEATED_CHAR_REGEX, "$1") // deduplicate repeated letters like ll -> l
            .replace(NON_ALNUM_SPACE_REGEX, " ")
            .replace(MULTI_WHITESPACE_REGEX, " ")
            .trim()
    }
}
