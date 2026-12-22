package com.macrobase.app.domain.model

/**
 * Reads product barcodes: EAN-13, EAN-8, UPC-A and UPC-E. The digits alone are kept, and the last
 * one checks the others, so a mistyped or misread number is caught before it is looked up.
 */
object Barcode {
    /** The number lengths a product code has: EAN-8 (and UPC-E), UPC-A, EAN-13 and the 14 digits of a carton. */
    private val LENGTHS = setOf(8, 12, 13, 14)

    /** What was typed or read, as digits: spaces and hyphens between groups are left out. Null when anything else is in it. */
    fun digitsOf(text: String): String? =
        text.filterNot { it.isWhitespace() || it == '-' }.takeIf { digits -> digits.isNotEmpty() && digits.all { it in '0'..'9' } }

    /** Whether [digits] is as long as a product code and its last digit fits the others. */
    fun isValid(digits: String): Boolean =
        digits.length in LENGTHS && digits.any { it != '0' } && (checkDigitFits(digits) || expandUpcE(digits)?.let(::checkDigitFits) == true)

    /** The last digit fits the others: they count three times and once in turn from the right, up to a multiple of ten. */
    private fun checkDigitFits(digits: String): Boolean {
        val sum = digits.dropLast(1).reversed().foldIndexed(0) { i, total, c -> total + (c - '0') * if (i % 2 == 0) 3 else 1 }
        return (10 - sum % 10) % 10 == digits.last() - '0'
    }

    /**
     * The 12 digits an 8-digit UPC-E stands for, or null when [digits] is not one: it starts with 0
     * or 1, and its seventh digit says where the zeros that were left out belong.
     */
    fun expandUpcE(digits: String): String? {
        if (digits.length != 8 || digits[0] !in "01") return null
        val body = digits.substring(1, 7)
        val middle = when (val last = body[5]) {
            '0', '1', '2' -> body.substring(0, 2) + last + "0000" + body.substring(2, 5)
            '3' -> body.substring(0, 3) + "00000" + body.substring(3, 5)
            '4' -> body.substring(0, 4) + "00000" + body[4]
            else -> body.substring(0, 5) + "0000" + last
        }
        return "${digits[0]}$middle${digits[7]}"
    }

    /**
     * Every way [digits] may have been written down: as read, and with and without the zeros in
     * front, since one product is 12 digits to an American scanner, 13 to a European one, and some
     * lists drop the zeros altogether. A UPC-E is also looked for as the number it stands for.
     */
    fun spellings(digits: String): List<String> {
        val codes = listOfNotNull(digits, expandUpcE(digits)?.takeIf(::checkDigitFits))
        return codes.flatMap { code ->
            val bare = code.trimStart('0').ifEmpty { return@flatMap listOf(code) }
            listOf(code, bare) + LENGTHS.filter { it >= bare.length }.map { bare.padStart(it, '0') }
        }.distinct()
    }
}
