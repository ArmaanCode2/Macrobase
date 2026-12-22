package com.macrobase.app.domain.model.rank

import com.macrobase.app.core.config.RankScoringConfig
import java.time.LocalDate

/**
 * The rank the user saw last, with what it was worked out under: a season's start and the version of
 * the rules. [index] is [RankTier.tierGlobalIndex], 0 for Fat Bear I.
 */
data class SeenRank(val index: Int, val seasonStart: LocalDate?, val rulesVersion: Int) {

    /** One line for the preferences: "7|2026-01-05|4", with nothing between the bars for no season. */
    fun encode(): String = "$index|${seasonStart ?: ""}|$rulesVersion"

    companion object {
        /** The rank [text] holds, or null when it is not one this version wrote. */
        fun decode(text: String): SeenRank? {
            val parts = text.split("|")
            if (parts.size != 3) return null
            return try {
                SeenRank(parts[0].toInt(), parts[1].ifEmpty { null }?.let(LocalDate::parse), parts[2].toInt())
            } catch (e: IllegalArgumentException) {
                null
            } catch (e: java.time.format.DateTimeParseException) {
                null
            }
        }

        fun of(profile: RankProfile): SeenRank =
            SeenRank(profile.rankTier.tierGlobalIndex, profile.season?.start, RankScoringConfig.RULES_VERSION)
    }
}

/**
 * Whether [now] is a rank up from the rank [seen] last: higher, in the same season and by the same
 * rules. With none seen yet (the first run, or the day of a restore) there is nothing to be up from.
 */
fun isRankUp(seen: SeenRank?, now: SeenRank): Boolean =
    seen != null && seen.seasonStart == now.seasonStart && seen.rulesVersion == now.rulesVersion && now.index > seen.index
