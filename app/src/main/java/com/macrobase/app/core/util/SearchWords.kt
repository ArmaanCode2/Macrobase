package com.macrobase.app.core.util

import java.text.Normalizer
import java.util.Locale

/*
 * How a food's name is searched, the same for the catalog (whose names tools/catalog/build_catalog.py
 * splits the same way) and the user's own foods.
 */

private val NOT_A_WORD_CHARACTER = Regex("""[^\p{L}\p{M}\p{N}]+""")

// Accents on Latin letters only: the vowel signs of Indic scripts are part of the word
private val LATIN_ACCENTS = Regex("""(?<=\p{IsLatin})\p{Mn}+""")

// Dropped from a word rather than splitting it: apostrophes ("lady's" is "ladys") and the
// zero-width joiners Indic keyboards type
private val JOINED_INSIDE_WORDS = Regex("['\u2019\u200C\u200D]")

/** [text] lower-cased without accents on Latin letters. */
fun foldSearchText(text: String): String =
    Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
        .replace(LATIN_ACCENTS, "")
        .let { Normalizer.normalize(it, Normalizer.Form.NFC) }

/** The different words of [text], folded ([foldSearchText]), in order; none when it holds no letter or digit. */
fun searchWordsOf(text: String): List<String> =
    foldSearchText(text).replace(JOINED_INSIDE_WORDS, "").split(NOT_A_WORD_CHARACTER)
        .filter { it.isNotEmpty() }
        .distinct()

/**
 * Whether [name] holds a word starting with each of [words] ([searchWordsOf] a search), in any
 * order: "grilled chicken" finds "Chicken, grilled". Never for no words.
 */
fun nameHoldsWords(name: String, words: List<String>): Boolean {
    if (words.isEmpty()) return false
    val held = searchWordsOf(name)
    return words.all { word -> held.any { it.startsWith(word) } }
}

/**
 * The words to look for in the user's own foods for [query]; none for a search with a sign that
 * means something in it ("100% whey", "1/2", "_"), which is only looked for as typed (audit of 13
 * Dec, BUG-001).
 */
fun ownFoodSearchWords(query: String): List<String> = if (query.any { it in "%_/" }) emptyList() else searchWordsOf(query)
