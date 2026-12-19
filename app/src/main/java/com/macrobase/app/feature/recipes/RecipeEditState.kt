package com.macrobase.app.feature.recipes

import com.macrobase.app.domain.model.Recipe
import java.util.UUID

/**
 * Where the recipe an edit form opened for stands (audit of 13 Dec, BUG-005), as for the custom
 * food form (CustomFoodEditState). The recipe editor used to load with no error handling: a recipe
 * that was gone left a blank "Edit recipe" form, one brought back after the app was closed saved
 * as a second recipe before its recipe had loaded, and a database error closed the app.
 */
internal enum class RecipeEditState {
    /** A form for a new recipe: nothing to wait for. */
    New,
    /** An edit whose stored recipe is still being read. */
    Loading,
    /** An edit whose stored recipe is in: its id and uuid are known. */
    Found,
    /** An edit whose recipe is no longer stored (deleted elsewhere): saving creates it again as a new recipe. */
    Gone,
    /** An edit whose recipe could not be read: its id is not known. */
    Failed
}

/** Where the recipe a form opened for [recipeId] stands ([RecipeEditState]). */
internal fun recipeEditState(recipeId: Long, loadFinished: Boolean, recipeFound: Boolean, loadFailed: Boolean): RecipeEditState = when {
    recipeId <= 0L -> RecipeEditState.New
    recipeFound -> RecipeEditState.Found
    !loadFinished -> RecipeEditState.Loading
    loadFailed -> RecipeEditState.Failed
    else -> RecipeEditState.Gone
}

/**
 * Whether the form's Save and a Delete may act: for a new recipe, and for an edit once its stored
 * recipe has loaded or is known to be gone. Never while it loads (a form brought back after the app
 * was closed shows its fields at once, and a Save would store the edit as a second recipe), nor
 * after it could not be read.
 */
internal fun recipeWritesAllowed(state: RecipeEditState): Boolean =
    state == RecipeEditState.New || state == RecipeEditState.Found || state == RecipeEditState.Gone

/**
 * What a save writes: for an edit, [recipe] over the stored one ([existing]), whatever id and uuid
 * the caller gave; for a recipe that is gone, a new row with a new uuid; for a new recipe, what was
 * given.
 */
internal fun recipeSaveTarget(state: RecipeEditState, existing: Recipe?, recipe: Recipe): Recipe = when {
    state == RecipeEditState.Found && existing != null -> recipe.copy(id = existing.id, uuid = existing.uuid)
    state == RecipeEditState.Gone -> recipe.copy(id = 0L, uuid = UUID.randomUUID().toString())
    else -> recipe
}

/**
 * Whether the form's fields are drawn. A new recipe's are, at once. An edit form's wait for the
 * stored recipe, so they never show empty and then fill; a form brought back with what was typed
 * ([formHasContent]) has nothing to wait for. Never once the stored recipe could not be read
 * ([loadFailed]): what was typed into an empty form then would keep the recipe from filling it when
 * a later try opens it, and be saved over the recipe. What the form already held stays in it.
 */
internal fun recipeFormShowsFields(recipeId: Long, loadFinished: Boolean, formHasContent: Boolean, loadFailed: Boolean): Boolean =
    recipeId <= 0L || (!loadFailed && (loadFinished || formHasContent))

/** Whether the form edits a stored recipe: from the first frame, and once loaded only if it is still there. */
internal fun recipeFormIsEditing(recipeId: Long, loadFinished: Boolean, recipeFound: Boolean): Boolean =
    recipeId > 0L && (!loadFinished || recipeFound)

/** Said above an edit form whose recipe is no longer stored. */
internal const val RECIPE_GONE_TEXT = "This recipe was deleted. Saving creates it again as a new recipe."

/** Shown when the recipe an edit form opens for cannot be read, under the failure dialog's "Not saved". */
internal const val RECIPE_LOAD_FAILED_MESSAGE = "MacroBase couldn't open this recipe, so nothing here can be saved. Tap Try again to open it again."

/** The line an edit form shows in place of its fields while its recipe could not be read, above "Try again". */
internal const val RECIPE_LOAD_FAILED_LINE = "MacroBase couldn't open this recipe, so it can't be edited yet."

/** Said above an edit form's fields while its stored recipe loads, so Update is not greyed out for no reason. */
internal const val RECIPE_LOADING_LINE = "Loading this recipe\u2026"

/** The line above the fields while they wait for the stored recipe: only when they are shown. */
internal fun recipeLoadingLine(state: RecipeEditState, showsFields: Boolean): String? =
    if (state == RecipeEditState.Loading && showsFields) RECIPE_LOADING_LINE else null

/** The line above the form: only for an edit whose recipe is gone, so the Save that follows is not a surprise. */
internal fun recipeGoneLine(state: RecipeEditState): String? = if (state == RecipeEditState.Gone) RECIPE_GONE_TEXT else null

/** What Back asks before what was entered is thrown away. */
internal data class RecipeLeavePrompt(val title: String, val text: String)

/** With the fields hidden (the recipe could not be opened) it does not speak of fields the user cannot see. */
internal fun recipeLeavePrompt(showsFields: Boolean): RecipeLeavePrompt =
    if (showsFields) {
        RecipeLeavePrompt("Discard this recipe?", "What you entered here has not been saved.")
    } else {
        RecipeLeavePrompt("Leave without saving?", "What you entered earlier has not been saved.")
    }
