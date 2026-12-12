package com.macrobase.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Polish, audit fixes: one empty-state look. Every empty list is the shared MbEmptyState, with the
 * app's own Phosphor icons and its words kept as they were; the old Material card is gone.
 */
class PolishEmptyStateTests {

    private val sourceRoot: File =
        listOf(File("src/main/java/com/macrobase/app"), File("app/src/main/java/com/macrobase/app")).first { it.isDirectory }

    private fun source(path: String): String = File(sourceRoot, path).readText().replace("\r\n", "\n")

    /** The empty state that starts at [title], up to its closing bracket. */
    private fun String.emptyStateWith(title: String): String {
        val at = indexOf("title = \"$title\",")
        assertTrue("missing: $title", at >= 0)
        val start = lastIndexOf("MbEmptyState(", at)
        assertTrue("not an MbEmptyState: $title", start >= 0 && !substring(start, at).contains("\n)"))
        return substring(start, indexOf(")\n", at))
    }

    @Test
    fun theOldMaterialEmptyCardIsGoneEverywhere() {
        val users = sourceRoot.walkTopDown()
            .filter { it.extension == "kt" && it.readText().contains("EmptyStateCard") }
            .map { it.name }
            .toList()

        assertEquals(emptyList<String>(), users)
    }

    @Test
    fun everyEmptyListKeepsItsWordsAndTakesAPhosphorIcon() {
        val foods = source("feature/customfoods/CustomFoodsScreen.kt")
        val search = source("feature/search/SearchScreen.kt")
        val recipes = source("feature/recipes/RecipesScreen.kt")

        val expected = listOf(
            Triple(foods.emptyStateWith("No custom foods"), "Ph.ForkKnife.light", "text = \"Create and save your custom ingredients or foods to easily search and log them anytime.\","),
            Triple(foods.emptyStateWith("No matches found"), "Ph.MagnifyingGlass.light", "text = \"No custom foods match '\${uiState.searchQuery}'.\","),
            Triple(search.emptyStateWith("No custom foods"), "Ph.ForkKnife.light", "text = \"You haven't created any custom foods yet. Type above to search the offline database or create a new custom food.\","),
            Triple(search.emptyStateWith("No foods found"), "Ph.MagnifyingGlass.light", "text = \"We couldn't find matching items in the offline database.\","),
            Triple(search.emptyStateWith("Search error"), "Ph.WarningCircle.light", "text = uiState.errorMessage ?: \"Failed to perform search.\","),
            Triple(recipes.emptyStateWith("My recipes"), "Ph.CookingPot.light", "text = \"Build multi-ingredient recipes with automatic per-serving nutrition calculation.\",")
        )
        for ((state, icon, text) in expected) {
            assertTrue(state, state.contains("icon = $icon,"))
            assertTrue(state, state.contains(text))
        }
        // The Material icons they used are gone from these screens
        for (screen in listOf(foods, search, recipes)) {
            assertFalse(screen.contains("Icons."))
            assertFalse(screen.contains("import androidx.compose.material.icons"))
        }
    }

    // The "+" is an icon, not part of the words
    @Test
    fun theActionsSayWhatTheyDoAndTheirPlusIsAnIcon() {
        val foods = source("feature/customfoods/CustomFoodsScreen.kt")
        val search = source("feature/search/SearchScreen.kt")
        val recipes = source("feature/recipes/RecipesScreen.kt")

        val actions = listOf(
            foods.emptyStateWith("No custom foods") to "actionText = \"Create custom food\",",
            search.emptyStateWith("No custom foods") to "actionText = \"Create custom food\",",
            search.emptyStateWith("No foods found") to "actionText = \"Create custom food\",",
            search.emptyStateWith("Search error") to "actionText = \"Create custom food\",",
            recipes.emptyStateWith("My recipes") to "actionText = \"Create new recipe\","
        )
        for ((state, action) in actions) {
            assertTrue(state, state.contains(action))
            assertTrue(state, state.contains("actionIcon = Ph.Plus.regular,"))
        }
        // A search with no match has nothing to do but search again
        assertFalse(foods.emptyStateWith("No matches found").contains("actionText"))
        for (screen in listOf(foods, search, recipes)) assertFalse(screen.contains("actionText = \"+"))
    }

    @Test
    fun theEmptyBasketIsTheSameLookWithItsTitleAndItsAddFood() {
        val basket = source("feature/basket/BasketScreen.kt").emptyStateWith("Your basket is empty.")

        assertTrue(basket.contains("icon = Ph.Basket.light,"))
        // No sentence of its own was ever written for it
        assertTrue(basket.contains("text = null,"))
        assertTrue(basket.contains("actionText = \"Add food\","))
        assertTrue(basket.contains("actionIcon = Ph.Plus.regular,"))
        assertTrue(basket.contains("onAction = onNavigateToSearch"))
    }

    @Test
    fun theSharedEmptyStateDrawsItsSentenceAndItsButtonsIconOnlyWhenGiven() {
        val state = source("core/designsystem/components/MbEmptyState.kt")

        assertTrue(state.contains("text: String?,"))
        assertTrue(state.contains("@DrawableRes actionIcon: Int? = null"))
        assertTrue(state.contains("if (text != null) {"))
        assertTrue(state.contains("MbButton(text = actionText, onClick = onAction, icon = actionIcon, modifier = Modifier.padding(top = AppSpacing.xl))"))
    }
}
