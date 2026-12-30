package com.minrime.ime.rime

/**
 * Formats raw Rime candidate comments for compact above-word display.
 * - Preserves all Rime comments (toned pinyin, toneless pinyin, typo tips, radical lookup, completions).
 * - Strips redundant outer full-width brackets added by rime-ice / rime-frost comment_format.
 * - Converts numeric-tone pinyin syllables (e.g. "shuo1 hua4", "lv3") into tone diacritics ("shuō huà", "lǚ").
 */
object CandidateCommentFormatter {

    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val NUMERIC_TONE_SYLLABLE_REGEX = Regex("\\b([A-Za-züÜvV]+)([1-5])\\b")

    private val TONE_MARKS = mapOf(
        'a' to charArrayOf('ā', 'á', 'ǎ', 'à'),
        'e' to charArrayOf('ē', 'é', 'ě', 'è'),
        'i' to charArrayOf('ī', 'í', 'ǐ', 'ì'),
        'o' to charArrayOf('ō', 'ó', 'ǒ', 'ò'),
        'u' to charArrayOf('ū', 'ú', 'ǔ', 'ù'),
        'ü' to charArrayOf('ǖ', 'ǘ', 'ǚ', 'ǜ'),
        'A' to charArrayOf('Ā', 'Á', 'Ǎ', 'À'),
        'E' to charArrayOf('Ē', 'É', 'Ě', 'È'),
        'I' to charArrayOf('Ī', 'Í', 'Ǐ', 'Ì'),
        'O' to charArrayOf('Ō', 'Ó', 'Ǒ', 'Ò'),
        'U' to charArrayOf('Ū', 'Ú', 'Ǔ', 'Ù'),
        'Ü' to charArrayOf('Ǖ', 'Ǘ', 'Ǚ', 'Ǜ'),
    )

    fun format(raw: String): String {
        var text = raw.trim()
        if (text.isEmpty()) return ""

        // Strip redundant outer brackets added by rime-ice / rime-frost ("［shuo hua］" -> "shuo hua").
        if (text.length >= 2 && text.startsWith("［") && text.endsWith("］")) {
            text = text.substring(1, text.length - 1).trim()
        }
        if (text.isEmpty()) return ""

        text = MULTI_SPACE_REGEX.replace(text, " ")

        return NUMERIC_TONE_SYLLABLE_REGEX.replace(text) { match ->
            val syllable = match.groupValues[1]
            val tone = match.groupValues[2][0] - '0'
            applyToneMark(syllable, tone) ?: match.value
        }
    }

    private fun applyToneMark(rawSyllable: String, tone: Int): String? {
        if (tone !in 1..5) return null
        val syllable = normalizeUmlaut(rawSyllable)
        val lower = syllable.lowercase()

        // Guard against non-pinyin alphanumeric tokens like "mp3" or "h2".
        val vowelIdx = findToneVowelIndex(lower) ?: return null
        if (tone == 5) return syllable

        val targetChar = syllable[vowelIdx]
        val marked = TONE_MARKS[targetChar]?.getOrNull(tone - 1) ?: return null
        return buildString(syllable.length) {
            append(syllable, 0, vowelIdx)
            append(marked)
            append(syllable, vowelIdx + 1, syllable.length)
        }
    }

    private fun normalizeUmlaut(syllable: String): String {
        val lower = syllable.lowercase()
        if (!lower.contains('v')) return syllable
        if (lower.startsWith("nv") || lower.startsWith("lv") || lower == "v") {
            return syllable.replace('v', 'ü').replace('V', 'Ü')
        }
        return syllable
    }

    /**
     * Standard Hanyu Pinyin tone placement:
     * 1. 'a' or 'e' always takes the tone mark.
     * 2. In 'ou', 'o' takes the tone mark.
     * 3. Otherwise the last vowel among i/o/u/ü takes the tone mark (handles iu -> iú, ui -> uì, uo -> uō).
     */
    private fun findToneVowelIndex(lower: String): Int? {
        val aOrE = lower.indexOfFirst { it == 'a' || it == 'e' }
        if (aOrE >= 0) return aOrE

        val ou = lower.indexOf("ou")
        if (ou >= 0) return ou

        val lastVowel = lower.indexOfLast { it == 'i' || it == 'o' || it == 'u' || it == 'ü' }
        return if (lastVowel >= 0) lastVowel else null
    }
}
