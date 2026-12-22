package com.macrobase.app.feature.search

import com.macrobase.app.domain.model.Food

/** One titled list on Search's page before anything is typed. */
internal data class SearchStartSection(val title: String, val foods: List<Food>)

/**
 * Search's page before anything is typed: your usuals, then the other custom foods, then the other
 * foods logged recently. A food is on the page once, in the first list that has it, and a list left
 * empty is not shown.
 */
internal fun searchStartSections(usuals: List<Food>, customFoods: List<Food>, recentFoods: List<Food>): List<SearchStartSection> {
    val shown = HashSet<Long>()
    return listOf("Your usuals" to usuals, "Custom foods" to customFoods, "Recently logged" to recentFoods)
        .map { (title, foods) -> SearchStartSection(title, foods.filter { shown.add(it.id) }) }
        .filter { it.foods.isNotEmpty() }
}

/**
 * The key of the heading of section [index]. The first heading keeps one key whatever it says: a
 * list holds its place by key, so usuals that appear above the custom foods while the page is at
 * its top would otherwise be scrolled out of sight.
 */
internal fun searchHeadingKey(index: Int, section: SearchStartSection): String =
    if (index == 0) "heading_first" else "heading_${section.title}"
