package com.macrobase.app

import androidx.room.Room
import com.macrobase.app.data.database.BuiltInDatabaseManager
import com.macrobase.app.data.database.UserDatabase
import com.macrobase.app.data.database.entity.CustomFoodEntity
import com.macrobase.app.data.provider.FoodDataProvider
import com.macrobase.app.data.provider.LocalFoodDatabaseProvider
import com.macrobase.app.data.repository.FoodRepositoryImpl
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Serving
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Audit of 13 Dec, BUG-001: a custom food search reads what was typed literally ("%", "_" and
 * "100% whey" are text, not wildcards), lists its matches in a fixed order, and never takes the
 * whole list, so built-in and branded foods still appear beside many custom ones.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CustomFoodSearchTests {

    private lateinit var db: UserDatabase

    /** A catalog holding [count] foods that match any query, named "Catalog food 1" and on. */
    private class Catalog(private val count: Int) : FoodDataProvider {
        override val providerId = "test"
        override val displayName = "test"
        override val isLocal = true
        override suspend fun searchFoods(query: String, limit: Int): List<Food> =
            (1..minOf(count, limit)).map { i ->
                Food(id = 1_896_880_878_330_341L + i, uuid = "catalog-$i", name = "Catalog food $i", nutrition = Nutrition.ZERO)
            }
        override suspend fun getFoodById(id: Long): Food? = null
        override suspend fun getFoodByBarcode(barcode: String): Food? = null
        override suspend fun getFoodServings(foodId: Long) = emptyList<Serving>()
    }

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), UserDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun customFoods(vararg names: String) {
        for (name in names) {
            db.customFoodDao().insertCustomFood(
                CustomFoodEntity(
                    uuid = "c-$name", name = name, servingSize = 1.0, servingUnit = "SERVING",
                    calories = 100.0, proteinGrams = 5.0, carbsGrams = 10.0, fatGrams = 3.0
                )
            )
        }
    }

    private fun foods(catalogSize: Int = 0) = FoodRepositoryImpl(Catalog(catalogSize), db.customFoodDao())

    /** A catalog whose search fails with [error], as one that cannot be installed or read does. */
    private class FailingCatalog(private val error: Exception) : FoodDataProvider {
        override val providerId = "failing"
        override val displayName = "failing"
        override val isLocal = true
        override suspend fun searchFoods(query: String, limit: Int): List<Food> = throw error
        override suspend fun getFoodById(id: Long): Food? = null
        override suspend fun getFoodByBarcode(barcode: String): Food? = null
        override suspend fun getFoodServings(foodId: Long) = emptyList<Serving>()
    }

    // Since every search asks the catalog, a catalog that failed took the custom matches down with it
    @Test
    fun aCatalogThatFailsStillLeavesTheCustomMatches() = runBlocking {
        customFoods("Oat bar", "Oat milk")

        val found = FoodRepositoryImpl(FailingCatalog(IllegalStateException("catalog unreadable")), db.customFoodDao()).searchFoods("oat", 30)

        assertEquals(listOf("Oat bar", "Oat milk"), found.map { it.name })
    }

    // The report's case: the main catalog cannot be installed, so opening it throws in the provider
    @Test
    fun aMainCatalogThatCannotBeOpenedStillLeavesTheCustomMatches() = runBlocking {
        customFoods("Paneer wrap")
        val context = RuntimeEnvironment.getApplication()
        val missing = BuiltInDatabaseManager.Catalog.MAIN.copy(dbName = "main_missing_test.db", assetPath = "databases/main_missing_test.db")
        context.getDatabasePath(missing.dbName).delete()

        val found = FoodRepositoryImpl(LocalFoodDatabaseProvider(BuiltInDatabaseManager(context, missing)), db.customFoodDao()).searchFoods("paneer", 30)

        assertEquals(listOf("Paneer wrap"), found.map { it.name })
    }

    @Test
    fun aCancelledCatalogSearchIsNotSwallowed() {
        assertThrows(CancellationException::class.java) {
            runBlocking { FoodRepositoryImpl(FailingCatalog(CancellationException("search left")), db.customFoodDao()).searchFoods("oat", 30) }
        }
    }

    private suspend fun customNames(query: String, limit: Int = 50) =
        foods().searchFoods(query, limit).map { it.name }

    @Test
    fun aPercentSignIsTextNotAWildcard() = runBlocking {
        customFoods("Apple", "100% whey", "Greek yogurt")

        assertEquals(listOf("100% whey"), customNames("%"))
    }

    @Test
    fun anUnderscoreIsTextNotAWildcard() = runBlocking {
        customFoods("A_B bar", "AxB bar", "Oats")

        assertEquals(listOf("A_B bar"), customNames("_"))
    }

    // Unescaped, "100% whey" would also match "100 g whey" (the % standing for " g")
    @Test
    fun aHundredPercentWheyFindsOnlyThatText() = runBlocking {
        customFoods("100% whey isolate", "100 g whey", "100 whey isolate")

        assertEquals(listOf("100% whey isolate"), customNames("100% whey"))
    }

    // The catalog has always been searched this way; the user's own foods were not
    @Test
    fun accentsAndWordOrderDoNotHideACustomFood() = runBlocking {
        customFoods("Cr\u00e8me br\u00fbl\u00e9e", "Chicken, grilled", "Grilled chicken wrap", "Brown rice")

        assertEquals(listOf("Cr\u00e8me br\u00fbl\u00e9e"), customNames("creme brulee"))
        assertEquals(listOf("Cr\u00e8me br\u00fbl\u00e9e"), customNames("BRULEE creme"))
        // As typed first, then by its words
        assertEquals(listOf("Grilled chicken wrap", "Chicken, grilled"), customNames("grilled chicken"))
        // Words match from their start, never from inside: "ice" is not in "rice"
        assertEquals(emptyList<String>(), customNames("brown ice"))
        assertEquals(emptyList<String>(), customNames("grilled fish"))
        // Commas, hyphens and apostrophes only part the words, however many there are
        assertEquals(listOf("Chicken, grilled", "Grilled chicken wrap"), customNames("chicken-grilled"))
        customFoods("Low fat paneer with a little salt pepper chilli and mint", "Lady's finger fry")
        assertEquals(1, customNames("low-fat paneer").size)
        assertEquals(1, customNames("mint paneer").size)
        assertEquals(listOf("Lady's finger fry"), customNames("ladys fry"))
    }

    // The escape character itself is text too
    @Test
    fun aSlashIsText() = runBlocking {
        customFoods("1/2 cup oats", "12 cup oats")

        assertEquals(listOf("1/2 cup oats"), customNames("1/2"))
    }

    @Test
    fun namesThatStartWithTheQueryComeFirstThenShorterNamesThenByName() = runBlocking {
        customFoods("Spicy chicken wings", "Chicken curry", "Grilled chicken", "chicken soup", "Chicken", "Baked chicken")

        assertEquals(
            listOf("Chicken", "chicken soup", "Chicken curry", "Baked chicken", "Grilled chicken", "Spicy chicken wings"),
            customNames("chicken")
        )
    }

    // Recipe ingredients search 20 at a time; 25 custom foods used to take all 20
    @Test
    fun manyCustomMatchesLeaveRoomForTheCatalog() = runBlocking {
        customFoods(*Array(25) { "Chicken custom ${it + 1}" })

        val found = foods(catalogSize = 30).searchFoods("chicken", 20)

        assertEquals(20, found.size)
        assertEquals(10, found.count { it.isUserOwned })
        assertEquals(10, found.count { !it.isUserOwned })
        // Custom foods first, as before
        assertTrue(found.take(10).all { it.isUserOwned })
    }

    @Test
    fun aFewCustomMatchesAreAllListedAndTheCatalogFillsTheRest() = runBlocking {
        customFoods("Chicken a", "Chicken b", "Chicken c")

        val found = foods(catalogSize = 30).searchFoods("chicken", 20)

        assertEquals(20, found.size)
        assertEquals(3, found.count { it.isUserOwned })
        assertEquals(17, found.count { !it.isUserOwned })
    }

    // Room the catalog does not use goes to the custom foods
    @Test
    fun customMatchesFillWhatTheCatalogLeaves() = runBlocking {
        customFoods(*Array(25) { "Chicken custom ${it + 1}" })

        val found = foods(catalogSize = 2).searchFoods("chicken", 20)

        assertEquals(20, found.size)
        assertEquals(18, found.count { it.isUserOwned })
        assertEquals(2, found.count { !it.isUserOwned })
    }
}
