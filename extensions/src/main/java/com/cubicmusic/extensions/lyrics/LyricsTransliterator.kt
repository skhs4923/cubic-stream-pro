package com.cubicmusic.extensions.lyrics

import android.os.Build
import com.cubicmusic.extensions.LyricsLine
import java.text.Normalizer

/**
 * Offline Phonetic English (Romanization) transliterator for lyrics.
 *
 * Converts non-Latin scripts into phonetic English pronunciation of the original words
 * (NOT meaning translation), with zero network calls or paid API keys:
 * - Android API 29+ (Q+): Uses platform `android.icu.text.Transliterator("Any-Latin; Latin-ASCII")`
 *   supporting Devanagari/Hindi, Kannada, Tamil, Telugu, Malayalam, Bengali, Punjabi, Gujarati,
 *   Korean, Japanese, Chinese/Han, Arabic, Urdu, Cyrillic, Greek, Thai, and more.
 * - Android API 24–28 (and fallback): Uses a built-in Kotlin Unicode table transliterator with
 *   proper Indic abugida vowel/virama handling, Hangul decomposition, Kana, Arabic, Cyrillic, and Greek.
 */
object LyricsTransliterator {

    private val icuTransliterator: Any? by lazy {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                android.icu.text.Transliterator.getInstance("Any-Latin; Latin-ASCII")
            }.getOrNull()
        } else {
            null
        }
    }

    private val COMBINING_DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val MULTI_SPACE_REGEX = Regex("[ \\t]{2,}")

    /**
     * Returns true if [text] contains any non-Latin script letter (Indic, CJK, Hangul,
     * Arabic, Cyrillic, Greek, Hebrew, Thai, etc.).
     */
    fun containsNonLatinScript(text: String): Boolean {
        for (ch in text) {
            val code = ch.code
            if (code > 0x024F && Character.isLetter(ch)) {
                return true
            }
        }
        return false
    }

    /**
     * Converts [input] into readable phonetic English/Latin spelling while preserving punctuation
     * and spacing. Already-Latin text is returned unchanged.
     */
    fun transliterate(input: String): String {
        if (input.isBlank() || !containsNonLatinScript(input)) return input

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val transliterator = icuTransliterator
            if (transliterator is android.icu.text.Transliterator) {
                val icuResult = runCatching { transliterator.transliterate(input) }.getOrNull()
                if (!icuResult.isNullOrBlank() && !containsNonLatinScript(icuResult)) {
                    return polishLatinOutput(icuResult)
                }
            }
        }

        return polishLatinOutput(transliterateFallback(input))
    }

    /**
     * Transliterates all [LyricsLine] entries AND their word-level [com.cubicmusic.extensions.WordTiming]
     * tokens while preserving every exact `startMs` and `endMs` timestamp for synced karaoke highlighting.
     */
    fun transliterateLines(lines: List<LyricsLine>): List<LyricsLine> {
        return lines.map { line ->
            val romanizedLine = transliterate(line.text)
            val romanizedWords = if (line.words.isNotEmpty()) {
                line.words.map { word ->
                    val romWord = transliterate(word.text)
                    word.copy(romanizedText = romWord)
                }
            } else {
                emptyList()
            }
            line.copy(
                romanizedText = romanizedLine,
                words = romanizedWords,
            )
        }
    }

    /**
     * Pure-Kotlin Unicode-table phonetic transliterator used on Android API 24–28 and as a
     * universal fallback whenever ICU is unavailable.
     */
    fun transliterateFallback(input: String): String {
        if (input.isBlank()) return input
        val sb = StringBuilder(input.length * 2)
        var i = 0
        val len = input.length
        while (i < len) {
            val ch = input[i]
            val code = ch.code

            when {
                // Devanagari (Hindi / Marathi / Sanskrit): U+0900..U+097F
                code in 0x0900..0x097F -> {
                    i = appendIndicChar(input, i, DEVANAGARI_CONSONANTS, DEVANAGARI_VOWELS, DEVANAGARI_MATRAS, DEVANAGARI_SIGNS, '\u094D', '\u093C', sb)
                    continue
                }
                // Bengali: U+0980..U+09FF
                code in 0x0980..0x09FF -> {
                    i = appendIndicChar(input, i, BENGALI_CONSONANTS, BENGALI_VOWELS, BENGALI_MATRAS, BENGALI_SIGNS, '\u09CD', '\u09BC', sb)
                    continue
                }
                // Gurmukhi (Punjabi): U+0A00..U+0A7F
                code in 0x0A00..0x0A7F -> {
                    i = appendIndicChar(input, i, GURMUKHI_CONSONANTS, GURMUKHI_VOWELS, GURMUKHI_MATRAS, GURMUKHI_SIGNS, '\u0A4D', '\u0A3C', sb)
                    continue
                }
                // Gujarati: U+0A80..U+0AFF
                code in 0x0A80..0x0AFF -> {
                    i = appendIndicChar(input, i, GUJARATI_CONSONANTS, GUJARATI_VOWELS, GUJARATI_MATRAS, GUJARATI_SIGNS, '\u0ACD', '\u0ABC', sb)
                    continue
                }
                // Tamil: U+0B80..U+0BFF
                code in 0x0B80..0x0BFF -> {
                    i = appendIndicChar(input, i, TAMIL_CONSONANTS, TAMIL_VOWELS, TAMIL_MATRAS, TAMIL_SIGNS, '\u0BCD', '\u0000', sb)
                    continue
                }
                // Telugu: U+0C00..U+0C7F
                code in 0x0C00..0x0C7F -> {
                    i = appendIndicChar(input, i, TELUGU_CONSONANTS, TELUGU_VOWELS, TELUGU_MATRAS, TELUGU_SIGNS, '\u0C4D', '\u0000', sb)
                    continue
                }
                // Kannada: U+0C80..U+0CFF
                code in 0x0C80..0x0CFF -> {
                    i = appendIndicChar(input, i, KANNADA_CONSONANTS, KANNADA_VOWELS, KANNADA_MATRAS, KANNADA_SIGNS, '\u0CCD', '\u0CBC', sb)
                    continue
                }
                // Malayalam: U+0D00..U+0D7F
                code in 0x0D00..0x0D7F -> {
                    i = appendIndicChar(input, i, MALAYALAM_CONSONANTS, MALAYALAM_VOWELS, MALAYALAM_MATRAS, MALAYALAM_SIGNS, '\u0D4D', '\u0000', sb)
                    continue
                }
                // Korean Hangul Syllables: U+AC00..U+D7A3
                code in 0xAC00..0xD7A3 -> {
                    val sIndex = code - 0xAC00
                    val initial = sIndex / (21 * 28)
                    val medial = (sIndex % (21 * 28)) / 28
                    val finalCons = sIndex % 28
                    sb.append(HANGUL_INITIALS[initial])
                    sb.append(HANGUL_MEDIALS[medial])
                    sb.append(HANGUL_FINALS[finalCons])
                }
                // Japanese Hiragana / Katakana
                code in 0x3041..0x3096 || code in 0x30A1..0x30F6 -> {
                    val hira = if (code in 0x30A1..0x30F6) (code - 0x60).toChar() else ch
                    val nextRaw = input.getOrNull(i + 1)
                    val nextHira = nextRaw?.let { if (it.code in 0x30A1..0x30F6) (it.code - 0x60).toChar() else it }
                    if (hira == 'っ' && nextHira != null) {
                        val nextMapped = KANA_MAP[nextHira]
                        if (!nextMapped.isNullOrEmpty() && nextMapped[0].isLetter()) {
                            sb.append(nextMapped[0])
                        }
                    } else if (nextHira != null && (nextHira == 'ゃ' || nextHira == 'ゅ' || nextHira == 'ょ')) {
                        val base = KANA_MAP[hira]
                        val glide = when (nextHira) {
                            'ゃ' -> "ya"
                            'ゅ' -> "yu"
                            else -> "yo"
                        }
                        if (base != null && base.endsWith("i")) {
                            val prefix = base.dropLast(1)
                            sb.append(
                                when (prefix) {
                                    "sh", "ch", "j" -> prefix + glide.drop(1)
                                    else -> prefix + glide
                                },
                            )
                            i += 2
                            continue
                        } else {
                            sb.append(base ?: ch)
                        }
                    } else {
                        sb.append(KANA_MAP[hira] ?: ch)
                    }
                }
                code == 0x30FC -> {
                    // Katakana prolonged sound mark ー: repeat previous vowel if present
                    val prev = sb.lastOrNull()
                    if (prev != null && prev in "aeiou") sb.append(prev)
                }
                // Cyrillic
                CYRILLIC_MAP.containsKey(ch.lowercaseChar()) -> {
                    val mapped = CYRILLIC_MAP[ch.lowercaseChar()].orEmpty()
                    sb.append(if (ch.isUpperCase()) mapped.replaceFirstChar { it.uppercase() } else mapped)
                }
                // Greek
                GREEK_MAP.containsKey(ch.lowercaseChar()) -> {
                    val mapped = GREEK_MAP[ch.lowercaseChar()].orEmpty()
                    sb.append(if (ch.isUpperCase()) mapped.replaceFirstChar { it.uppercase() } else mapped)
                }
                // Arabic / Urdu
                ARABIC_MAP.containsKey(ch) -> {
                    sb.append(ARABIC_MAP[ch])
                }
                else -> sb.append(ch)
            }
            i++
        }
        return sb.toString()
    }

    /**
     * Handles Indic abugida syllable rules:
     * consonant + optional nukta + (virama -> suppress 'a', matra -> replace 'a', else inherent 'a').
     */
    private fun appendIndicChar(
        input: String,
        index: Int,
        consonants: Map<Char, String>,
        vowels: Map<Char, String>,
        matras: Map<Char, String>,
        signs: Map<Char, String>,
        virama: Char,
        nukta: Char,
        out: StringBuilder,
    ): Int {
        val ch = input[index]
        consonants[ch]?.let { baseCons ->
            var cursor = index + 1
            var cons = baseCons
            // Optional nukta modifier (e.g. क़->q, ख़->kh, ग़->gh, ज़->z, फ़->f, ड़->r)
            if (nukta != '\u0000' && cursor < input.length && input[cursor] == nukta) {
                cons = NUKTA_OVERRIDES[ch] ?: cons
                cursor++
            }
            out.append(cons)
            val next = input.getOrNull(cursor)
            return when {
                next == virama -> cursor + 1
                next != null && matras.containsKey(next) -> {
                    out.append(matras[next])
                    cursor + 1
                }
                else -> {
                    // Add inherent 'a' unless end-of-word schwa deletion applies in Devanagari/Hindi
                    val isWordFinal = next == null || next.isWhitespace() || !Character.isLetterOrDigit(next)
                    val suppressFinalSchwa = isWordFinal && ch in '\u0915'..'\u0939' && out.length > cons.length + 1
                    if (!suppressFinalSchwa) {
                        out.append('a')
                    }
                    cursor
                }
            }
        }
        vowels[ch]?.let {
            out.append(it)
            return index + 1
        }
        matras[ch]?.let {
            out.append(it)
            return index + 1
        }
        signs[ch]?.let {
            out.append(it)
            return index + 1
        }
        if (ch == virama || ch == nukta) {
            return index + 1
        }
        out.append(ch)
        return index + 1
    }

    private fun polishLatinOutput(raw: String): String {
        val nfd = Normalizer.normalize(raw, Normalizer.Form.NFD)
        val asciiClean = COMBINING_DIACRITICS_REGEX.replace(nfd, "")
        return MULTI_SPACE_REGEX.replace(asciiClean, " ").trim()
    }

    private val NUKTA_OVERRIDES = mapOf(
        'क' to "q", 'ख' to "kh", 'ग' to "gh", 'ज' to "z", 'ड' to "r", 'ढ' to "rh", 'फ' to "f",
    )

    // ---- Devanagari (Hindi / Marathi / Sanskrit) ----
    private val DEVANAGARI_VOWELS = mapOf(
        'अ' to "a", 'आ' to "aa", 'इ' to "i", 'ई' to "ee", 'उ' to "u", 'ऊ' to "oo",
        'ऋ' to "ri", 'ए' to "e", 'ऐ' to "ai", 'ओ' to "o", 'औ' to "au", 'ऑ' to "o", 'ऍ' to "e",
    )
    private val DEVANAGARI_CONSONANTS = mapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "ng",
        'च' to "ch", 'छ' to "chh", 'ज' to "j", 'झ' to "jh", 'ञ' to "ny",
        'ट' to "t", 'ठ' to "th", 'ड' to "d", 'ढ' to "dh", 'ण' to "n",
        'त' to "t", 'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n",
        'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh", 'म' to "m",
        'य' to "y", 'र' to "r", 'ल' to "l", 'ळ' to "l", 'व' to "v",
        'श' to "sh", 'ष' to "sh", 'स' to "s", 'ह' to "h",
        '\u0958' to "q", '\u0959' to "kh", '\u095A' to "gh", '\u095B' to "z", '\u095C' to "r", '\u095D' to "rh", '\u095E' to "f",
    )
    private val DEVANAGARI_MATRAS = mapOf(
        'ा' to "aa", 'ि' to "i", 'ी' to "ee", 'ु' to "u", 'ू' to "oo",
        'ृ' to "ri", 'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au", 'ॉ' to "o", 'ॅ' to "e",
    )
    private val DEVANAGARI_SIGNS = mapOf(
        'ं' to "n", 'ँ' to "n", 'ः' to "h", '।' to ".", '॥' to ".", 'ॐ' to "om",
    )

    // ---- Kannada ----
    private val KANNADA_VOWELS = mapOf(
        'ಅ' to "a", 'ಆ' to "aa", 'ಇ' to "i", 'ಈ' to "ee", 'ಉ' to "u", 'ಊ' to "oo",
        'ಋ' to "ru", 'ಎ' to "e", 'ಏ' to "e", 'ಐ' to "ai", 'ಒ' to "o", 'ಓ' to "o", 'ಔ' to "au",
    )
    private val KANNADA_CONSONANTS = mapOf(
        'ಕ' to "k", 'ಖ' to "kh", 'ಗ' to "g", 'ಘ' to "gh", 'ಙ' to "ng",
        'ಚ' to "ch", 'ಛ' to "chh", 'ಜ' to "j", 'ಝ' to "jh", 'ಞ' to "ny",
        'ಟ' to "t", 'ಠ' to "th", 'ಡ' to "d", 'ಢ' to "dh", 'ಣ' to "n",
        'ತ' to "t", 'ಥ' to "th", 'ದ' to "d", 'ಧ' to "dh", 'ನ' to "n",
        'ಪ' to "p", 'ಫ' to "ph", 'ಬ' to "b", 'ಭ' to "bh", 'ಮ' to "m",
        'ಯ' to "y", 'ರ' to "r", 'ಱ' to "r", 'ಲ' to "l", 'ಳ' to "l", 'ವ' to "v",
        'ಶ' to "sh", 'ಷ' to "sh", 'ಸ' to "s", 'ಹ' to "h",
    )
    private val KANNADA_MATRAS = mapOf(
        'ಾ' to "aa", 'ಿ' to "i", 'ೀ' to "ee", 'ು' to "u", 'ೂ' to "oo",
        'ೃ' to "ru", 'ೆ' to "e", 'ೇ' to "e", 'ೈ' to "ai", 'ೊ' to "o", 'ೋ' to "o", 'ೌ' to "au",
    )
    private val KANNADA_SIGNS = mapOf('ಂ' to "m", 'ಃ' to "h")

    // ---- Tamil ----
    private val TAMIL_VOWELS = mapOf(
        'அ' to "a", 'ஆ' to "aa", 'இ' to "i", 'ஈ' to "ee", 'உ' to "u", 'ஊ' to "oo",
        'எ' to "e", 'ஏ' to "e", 'ஐ' to "ai", 'ஒ' to "o", 'ஓ' to "o", 'ஔ' to "au",
    )
    private val TAMIL_CONSONANTS = mapOf(
        'க' to "k", 'ங' to "ng", 'ச' to "ch", 'ஜ' to "j", 'ஞ' to "ny",
        'ட' to "t", 'ண' to "n", 'த' to "th", 'ந' to "n", 'ன' to "n",
        'ப' to "p", 'ம' to "m", 'ய' to "y", 'ர' to "r", 'ற' to "r",
        'ல' to "l", 'ள' to "l", 'ழ' to "zh", 'வ' to "v",
        'ஶ' to "sh", 'ஷ' to "sh", 'ஸ' to "s", 'ஹ' to "h",
    )
    private val TAMIL_MATRAS = mapOf(
        'ா' to "aa", 'ி' to "i", 'ீ' to "ee", 'ு' to "u", 'ூ' to "oo",
        'ெ' to "e", 'ே' to "e", 'ை' to "ai", 'ொ' to "o", 'ோ' to "o", 'ௌ' to "au",
    )
    private val TAMIL_SIGNS = mapOf('ஂ' to "m", 'ஃ' to "h")

    // ---- Telugu ----
    private val TELUGU_VOWELS = mapOf(
        'అ' to "a", 'ఆ' to "aa", 'ఇ' to "i", 'ఈ' to "ee", 'ఉ' to "u", 'ఊ' to "oo",
        'ఋ' to "ru", 'ఎ' to "e", 'ఏ' to "e", 'ఐ' to "ai", 'ఒ' to "o", 'ఓ' to "o", 'ఔ' to "au",
    )
    private val TELUGU_CONSONANTS = mapOf(
        'క' to "k", 'ఖ' to "kh", 'గ' to "g", 'ఘ' to "gh", 'ఙ' to "ng",
        'చ' to "ch", 'ఛ' to "chh", 'జ' to "j", 'ఝ' to "jh", 'ఞ' to "ny",
        'ట' to "t", 'ఠ' to "th", 'డ' to "d", 'ఢ' to "dh", 'ణ' to "n",
        'త' to "t", 'థ' to "th", 'ద' to "d", 'ధ' to "dh", 'న' to "n",
        'ప' to "p", 'ఫ' to "ph", 'బ' to "b", 'భ' to "bh", 'మ' to "m",
        'య' to "y", 'ర' to "r", 'ఱ' to "r", 'ల' to "l", 'ళ' to "l", 'వ' to "v",
        'శ' to "sh", 'ష' to "sh", 'స' to "s", 'హ' to "h",
    )
    private val TELUGU_MATRAS = mapOf(
        'ా' to "aa", 'ి' to "i", 'ీ' to "ee", 'ు' to "u", 'ూ' to "oo",
        'ృ' to "ru", 'ె' to "e", 'ే' to "e", 'ై' to "ai", 'ొ' to "o", 'ో' to "o", 'ౌ' to "au",
    )
    private val TELUGU_SIGNS = mapOf('ం' to "m", 'ః' to "h")

    // ---- Malayalam ----
    private val MALAYALAM_VOWELS = mapOf(
        'അ' to "a", 'ആ' to "aa", 'ഇ' to "i", 'ഈ' to "ee", 'ഉ' to "u", 'ഊ' to "oo",
        'ഋ' to "ru", 'എ' to "e", 'ഏ' to "e", 'ഐ' to "ai", 'ഒ' to "o", 'ഓ' to "o", 'ഔ' to "au",
    )
    private val MALAYALAM_CONSONANTS = mapOf(
        'ക' to "k", 'ഖ' to "kh", 'ഗ' to "g", 'ഘ' to "gh", 'ങ' to "ng",
        'ച' to "ch", 'ഛ' to "chh", 'ജ' to "j", 'ഝ' to "jh", 'ഞ' to "ny",
        'ട' to "t", 'ഠ' to "th", 'ഡ' to "d", 'ഢ' to "dh", 'ണ' to "n",
        'ത' to "t", 'ഥ' to "th", 'ദ' to "d", 'ധ' to "dh", 'ന' to "n",
        'പ' to "p", 'ഫ' to "ph", 'ബ' to "b", 'ഭ' to "bh", 'മ' to "m",
        'യ' to "y", 'ര' to "r", 'റ' to "r", 'ല' to "l", 'ള' to "l", 'ഴ' to "zh", 'വ' to "v",
        'ശ' to "sh", 'ഷ' to "sh", 'സ' to "s", 'ഹ' to "h",
    )
    private val MALAYALAM_MATRAS = mapOf(
        'ാ' to "aa", 'ി' to "i", 'ീ' to "ee", 'ു' to "u", 'ൂ' to "oo",
        'ൃ' to "ru", 'െ' to "e", 'േ' to "e", 'ൈ' to "ai", 'ൊ' to "o", 'ോ' to "o", 'ൌ' to "au", 'ൗ' to "au",
    )
    private val MALAYALAM_SIGNS = mapOf(
        'ം' to "m", 'ഃ' to "h", 'ൻ' to "n", 'ർ' to "r", 'ൽ' to "l", 'ൾ' to "l", 'ൺ' to "n",
    )

    // ---- Bengali ----
    private val BENGALI_VOWELS = mapOf(
        'অ' to "o", 'আ' to "aa", 'ই' to "i", 'ঈ' to "ee", 'উ' to "u", 'ঊ' to "oo",
        'ঋ' to "ri", 'এ' to "e", 'ঐ' to "oi", 'ও' to "o", 'ঔ' to "ou",
    )
    private val BENGALI_CONSONANTS = mapOf(
        'ক' to "k", 'খ' to "kh", 'গ' to "g", 'ঘ' to "gh", 'ঙ' to "ng",
        'চ' to "ch", 'ছ' to "chh", 'জ' to "j", 'ঝ' to "jh", 'ঞ' to "ny",
        'ট' to "t", 'ঠ' to "th", 'ড' to "d", 'ঢ' to "dh", 'ণ' to "n",
        'ত' to "t", 'থ' to "th", 'দ' to "d", 'ধ' to "dh", 'ন' to "n",
        'প' to "p", 'ফ' to "ph", 'ব' to "b", 'ভ' to "bh", 'ম' to "m",
        'য' to "j", 'র' to "r", 'ল' to "l", 'শ' to "sh", 'ষ' to "sh", 'স' to "s", 'হ' to "h",
        '\u09DC' to "r", '\u09DD' to "rh", '\u09DF' to "y",
    )
    private val BENGALI_MATRAS = mapOf(
        'া' to "aa", 'ি' to "i", 'ী' to "ee", 'ু' to "u", 'ূ' to "oo",
        'ৃ' to "ri", 'ে' to "e", 'ৈ' to "oi", 'ো' to "o", 'ৌ' to "ou",
    )
    private val BENGALI_SIGNS = mapOf('ং' to "ng", 'ঁ' to "n", 'ঃ' to "h", 'ৎ' to "t")

    // ---- Gurmukhi (Punjabi) ----
    private val GURMUKHI_VOWELS = mapOf(
        'ਅ' to "a", 'ਆ' to "aa", 'ਇ' to "i", 'ਈ' to "ee", 'ਉ' to "u", 'ਊ' to "oo",
        'ਏ' to "e", 'ਐ' to "ai", 'ਓ' to "o", 'ਔ' to "au",
    )
    private val GURMUKHI_CONSONANTS = mapOf(
        'ਕ' to "k", 'ਖ' to "kh", 'ਗ' to "g", 'ਘ' to "gh", 'ਙ' to "ng",
        'ਚ' to "ch", 'ਛ' to "chh", 'ਜ' to "j", 'ਝ' to "jh", 'ਞ' to "ny",
        'ਟ' to "t", 'ਠ' to "th", 'ਡ' to "d", 'ਢ' to "dh", 'ਣ' to "n",
        'ਤ' to "t", 'ਥ' to "th", 'ਦ' to "d", 'ਧ' to "dh", 'ਨ' to "n",
        'ਪ' to "p", 'ਫ' to "ph", 'ਬ' to "b", 'ਭ' to "bh", 'ਮ' to "m",
        'ਯ' to "y", 'ਰ' to "r", 'ਲ' to "l", 'ਵ' to "v", 'ੜ' to "r",
        'ਸ' to "s", '\u0A36' to "sh", 'ਹ' to "h", '\u0A59' to "kh", '\u0A5A' to "gh", '\u0A5B' to "z", '\u0A5E' to "f",
    )
    private val GURMUKHI_MATRAS = mapOf(
        'ਾ' to "aa", 'ਿ' to "i", 'ੀ' to "ee", 'ੁ' to "u", 'ੂ' to "oo",
        'ੇ' to "e", 'ੈ' to "ai", 'ੋ' to "o", 'ੌ' to "au",
    )
    private val GURMUKHI_SIGNS = mapOf('ਂ' to "n", 'ੰ' to "n", 'ੱ' to "")

    // ---- Gujarati ----
    private val GUJARATI_VOWELS = mapOf(
        'અ' to "a", 'આ' to "aa", 'ઇ' to "i", 'ઈ' to "ee", 'ઉ' to "u", 'ઊ' to "oo",
        'ઋ' to "ru", 'એ' to "e", 'ઐ' to "ai", 'ઓ' to "o", 'ઔ' to "au",
    )
    private val GUJARATI_CONSONANTS = mapOf(
        'ક' to "k", 'ખ' to "kh", 'ગ' to "g", 'ઘ' to "gh", 'ઙ' to "ng",
        'ચ' to "ch", 'છ' to "chh", 'જ' to "j", 'ઝ' to "jh", 'ઞ' to "ny",
        'ટ' to "t", 'ઠ' to "th", 'ડ' to "d", 'ઢ' to "dh", 'ણ' to "n",
        'ત' to "t", 'થ' to "th", 'દ' to "d", 'ધ' to "dh", 'ન' to "n",
        'પ' to "p", 'ફ' to "ph", 'બ' to "b", 'ભ' to "bh", 'મ' to "m",
        'ય' to "y", 'ર' to "r", 'લ' to "l", 'ળ' to "l", 'વ' to "v",
        'શ' to "sh", 'ષ' to "sh", 'સ' to "s", 'હ' to "h",
    )
    private val GUJARATI_MATRAS = mapOf(
        'ા' to "aa", 'િ' to "i", 'ી' to "ee", 'ુ' to "u", 'ૂ' to "oo",
        'ૃ' to "ru", 'ે' to "e", 'ૈ' to "ai", 'ો' to "o", 'ૌ' to "au",
    )
    private val GUJARATI_SIGNS = mapOf('ં' to "n", 'ઁ' to "n", 'ઃ' to "h")

    // ---- Korean Hangul ----
    private val HANGUL_INITIALS = arrayOf(
        "g", "kk", "n", "d", "tt", "r", "m", "b", "pp", "s", "ss", "", "j", "jj", "ch", "k", "t", "p", "h",
    )
    private val HANGUL_MEDIALS = arrayOf(
        "a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa", "wae", "oe", "yo", "u", "wo", "we", "wi", "yu", "eu", "ui", "i",
    )
    private val HANGUL_FINALS = arrayOf(
        "", "k", "k", "k", "n", "n", "n", "t", "l", "l", "l", "l", "l", "l", "l", "l", "m", "p", "p", "t", "t", "ng", "t", "t", "k", "t", "p", "t",
    )

    // ---- Japanese Kana ----
    private val KANA_MAP = mapOf(
        'あ' to "a", 'い' to "i", 'う' to "u", 'え' to "e", 'お' to "o",
        'か' to "ka", 'き' to "ki", 'く' to "ku", 'け' to "ke", 'こ' to "ko",
        'さ' to "sa", 'し' to "shi", 'す' to "su", 'せ' to "se", 'そ' to "so",
        'た' to "ta", 'ち' to "chi", 'つ' to "tsu", 'て' to "te", 'と' to "to",
        'な' to "na", 'に' to "ni", 'ぬ' to "nu", 'ね' to "ne", 'の' to "no",
        'は' to "ha", 'ひ' to "hi", 'ふ' to "fu", 'へ' to "he", 'ほ' to "ho",
        'ま' to "ma", 'み' to "mi", 'む' to "mu", 'め' to "me", 'も' to "mo",
        'や' to "ya", 'ゆ' to "yu", 'よ' to "yo",
        'ら' to "ra", 'り' to "ri", 'る' to "ru", 'れ' to "re", 'ろ' to "ro",
        'わ' to "wa", 'を' to "wo", 'ん' to "n",
        'が' to "ga", 'ぎ' to "gi", 'ぐ' to "gu", 'げ' to "ge", 'ご' to "go",
        'ざ' to "za", 'じ' to "ji", 'ず' to "zu", 'ぜ' to "ze", 'ぞ' to "zo",
        'だ' to "da", 'ぢ' to "ji", 'づ' to "zu", 'で' to "de", 'ど' to "do",
        'ば' to "ba", 'び' to "bi", 'ぶ' to "bu", 'べ' to "be", 'ぼ' to "bo",
        'ぱ' to "pa", 'ぴ' to "pi", 'ぷ' to "pu", 'ぺ' to "pe", 'ぽ' to "po",
        'ぁ' to "a", 'ぃ' to "i", 'ぅ' to "u", 'ぇ' to "e", 'ぉ' to "o",
    )

    // ---- Cyrillic ----
    private val CYRILLIC_MAP = mapOf(
        'а' to "a", 'б' to "b", 'в' to "v", 'г' to "g", 'д' to "d", 'е' to "e", 'ё' to "yo",
        'ж' to "zh", 'з' to "z", 'и' to "i", 'й' to "y", 'к' to "k", 'л' to "l", 'м' to "m",
        'н' to "n", 'о' to "o", 'п' to "p", 'р' to "r", 'с' to "s", 'т' to "t", 'у' to "u",
        'ф' to "f", 'х' to "kh", 'ц' to "ts", 'ч' to "ch", 'ш' to "sh", 'щ' to "shch",
        'ы' to "y", 'э' to "e", 'ю' to "yu", 'я' to "ya", 'ь' to "", 'ъ' to "",
    )

    // ---- Greek ----
    private val GREEK_MAP = mapOf(
        'α' to "a", 'β' to "v", 'γ' to "g", 'δ' to "d", 'ε' to "e", 'ζ' to "z", 'η' to "i",
        'θ' to "th", 'ι' to "i", 'κ' to "k", 'λ' to "l", 'μ' to "m", 'ν' to "n", 'ξ' to "x",
        'ο' to "o", 'π' to "p", 'ρ' to "r", 'σ' to "s", 'ς' to "s", 'τ' to "t", 'υ' to "y",
        'φ' to "f", 'χ' to "ch", 'ψ' to "ps", 'ω' to "o",
        'ά' to "a", 'έ' to "e", 'ή' to "i", 'ί' to "i", 'ό' to "o", 'ύ' to "y", 'ώ' to "o",
    )

    // ---- Arabic / Urdu ----
    private val ARABIC_MAP = mapOf(
        'ا' to "a", 'أ' to "a", 'إ' to "i", 'آ' to "aa", 'ب' to "b", 'پ' to "p",
        'ت' to "t", 'ٹ' to "t", 'ث' to "th", 'ج' to "j", 'چ' to "ch", 'ح' to "h",
        'خ' to "kh", 'د' to "d", 'ڈ' to "d", 'ذ' to "dh", 'ر' to "r", 'ڑ' to "r",
        'ز' to "z", 'ژ' to "zh", 'س' to "s", 'ش' to "sh", 'ص' to "s", 'ض' to "d",
        'ط' to "t", 'ظ' to "z", 'ع' to "a", 'غ' to "gh", 'ف' to "f", 'ق' to "q",
        'ك' to "k", 'ک' to "k", 'گ' to "g", 'ل' to "l", 'م' to "m", 'ن' to "n",
        'ں' to "n", 'ه' to "h", 'ہ' to "h", 'ھ' to "h", 'و' to "w", 'ي' to "y",
        'ی' to "y", 'ے' to "e", 'ة' to "a", 'ى' to "a",
    )
}
