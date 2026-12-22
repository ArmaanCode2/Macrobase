package com.macrobase.app.domain.model

/**
 * What Stats remembers from one visit to the next: the view it was on and the range of each view
 * that has one. Each is stored by name, so a name the app no longer knows falls back to the
 * default. View state only: it is not part of the profile and never goes into a backup.
 */
enum class StatsChoice {
    VIEW,
    WEIGHT_RANGE,
    CONSISTENCY_RANGE,
    AVERAGES_RANGE
}
