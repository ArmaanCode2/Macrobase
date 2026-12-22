package com.macrobase.app

import android.database.sqlite.SQLiteDatabase
import com.macrobase.app.core.config.DatabaseConfig
import com.macrobase.app.data.database.BuiltInDatabaseManager
import com.macrobase.app.data.provider.LocalFoodDatabaseProvider
import com.macrobase.app.domain.model.FoodType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.Collections

/**
 * Audit of 13 Dec, BUG-006: one failed read of branded_foods.db left the Open Food Facts products
 * out of every search until the app was closed. A failure now leaves them out of that search only:
 * the next one tries again, and only failures in a row wait longer, so a catalog that cannot be
 * installed is not copied again on every keystroke. Closing a catalog takes the same lock as
 * opening it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BrandedCatalogRetryTests {

    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var main: BuiltInDatabaseManager

    /** The branded catalog under another file name whose asset does not exist, so it fails until [installBranded]. */
    private val missingBranded = BuiltInDatabaseManager.Catalog.BRANDED.copy(
        dbName = "branded_retry_test.db",
        assetPath = "databases/branded_retry_test_missing.db"
    )

    private var nowMs = 1_000_000L

    @Before
    fun setUp() {
        installed(DatabaseConfig.BUILT_IN_FOODS_DB_NAME).let { asset(DatabaseConfig.BUILT_IN_FOODS_DB_NAME).copyTo(it, overwrite = true) }
        installed(missingBranded.dbName).delete()
        main = BuiltInDatabaseManager(context)
    }

    private fun installed(name: String): File = context.getDatabasePath(name).also { it.parentFile?.mkdirs() }

    private fun asset(name: String): File =
        listOf(File("src/main/assets/databases/$name"), File("app/src/main/assets/databases/$name")).first { it.isFile }

    /** The branded file appears, as a later install that worked would leave it. */
    private fun installBranded() {
        asset(DatabaseConfig.BRANDED_FOODS_DB_NAME).copyTo(installed(missingBranded.dbName), overwrite = true)
    }

    private fun provider() = LocalFoodDatabaseProvider(main, BuiltInDatabaseManager(context, missingBranded), nowMs = { nowMs })

    private suspend fun LocalFoodDatabaseProvider.findsBranded() = searchFoods("parle g", 30).any { it.foodType == FoodType.BRANDED }

    @Test
    fun aSearchAfterOneFailureTriesTheBrandedCatalogAgain() = runBlocking {
        val provider = provider()
        assertFalse(provider.findsBranded())

        installBranded()

        assertTrue("the branded catalog stayed off after one failure", provider.findsBranded())
    }

    // A failed search still lists what the built-in catalog has
    @Test
    fun aFailingBrandedCatalogLeavesTheBuiltInResults() = runBlocking {
        val found = provider().searchFoods("paneer", 30)

        assertTrue(found.isNotEmpty())
        assertTrue(found.none { it.foodType == FoodType.BRANDED })
    }

    // Failures in a row wait: a catalog that cannot be installed is not copied again on every keystroke
    @Test
    fun failuresInARowWaitLongerBeforeTheNextTry() = runBlocking {
        val provider = provider()
        assertFalse(provider.findsBranded()) // first failure: the next search tries again
        assertFalse(provider.findsBranded()) // second failure: two seconds before the next try

        installBranded()
        nowMs += 1_999L
        assertFalse("tried again before its wait", provider.findsBranded())
        nowMs += 1L
        assertTrue(provider.findsBranded())
    }

    // Lookups by id count too, and a read that works ends the wait
    @Test
    fun aLookupThatWorksResetsTheWait() = runBlocking {
        val provider = provider()
        assertFalse(provider.findsBranded())
        installBranded()
        assertTrue(provider.findsBranded())
        val parle = provider.searchFoods("parle g", 5).first()

        assertEquals(parle.name, provider.getFoodById(parle.id)?.name)
        assertTrue(provider.getFoodServings(parle.id).isNotEmpty())
    }

    /**
     * A branded file that installs, opens and passes its checks, but whose word table lacks the
     * columns a search reads, and the id of one of its foods (looked up from the foods table, which works).
     */
    private fun unqueryableBranded(): Pair<BuiltInDatabaseManager, Long> {
        val catalog = missingBranded.copy(dbName = "branded_unqueryable_test.db")
        val file = installed(catalog.dbName)
        asset(DatabaseConfig.BRANDED_FOODS_DB_NAME).copyTo(file, overwrite = true)
        var foodId = 0L
        val db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            db.execSQL("ALTER TABLE food_search RENAME TO food_search_old")
            db.execSQL("CREATE TABLE food_search (food_id INTEGER, names TEXT)")
            db.rawQuery("SELECT id FROM foods LIMIT 1", null).use { cursor ->
                assertTrue(cursor.moveToFirst())
                foodId = cursor.getLong(0)
            }
        } finally {
            db.close()
        }
        return BuiltInDatabaseManager(context, catalog) to foodId
    }

    // A query error was swallowed: the branded file counted as read, its foods quietly left every
    // search, and nothing waited before the next try
    @Test
    fun aBrandedSearchThatFailsCountsAsAFailedRead() = runBlocking {
        val (branded, foodId) = unqueryableBranded()
        val provider = LocalFoodDatabaseProvider(main, branded, nowMs = { nowMs })

        assertFalse(provider.findsBranded()) // first failure: the next read tries again
        assertFalse(provider.findsBranded()) // second failure: two seconds before the next try
        // The file's foods table still reads, so a lookup shows whether the wait holds
        assertNull("tried the branded catalog again before its wait", provider.getFoodById(foodId))

        nowMs += 2_000L
        assertNotNull(provider.getFoodById(foodId))
        // The built-in catalog is searched as before
        assertTrue(provider.searchFoods("paneer", 30).isNotEmpty())
    }

    @Test
    fun theWaitIsNoneAfterOneFailureThenDoublesUpToFiveMinutes() {
        assertEquals(0L, LocalFoodDatabaseProvider.brandedRetryDelayMs(1))
        assertEquals(2_000L, LocalFoodDatabaseProvider.brandedRetryDelayMs(2))
        assertEquals(4_000L, LocalFoodDatabaseProvider.brandedRetryDelayMs(3))
        assertEquals(8_000L, LocalFoodDatabaseProvider.brandedRetryDelayMs(4))
        assertEquals(300_000L, LocalFoodDatabaseProvider.brandedRetryDelayMs(10))
        assertEquals(300_000L, LocalFoodDatabaseProvider.brandedRetryDelayMs(Int.MAX_VALUE))
    }

    @Test
    fun aClosedCatalogOpensAgainOnTheNextRead() = runBlocking {
        val first = main.getDatabase()
        main.close()
        assertFalse(first.isOpen)

        val again = main.getDatabase()
        assertTrue(again.isOpen)
        again.rawQuery("SELECT COUNT(*) FROM foods", null).use { assertTrue(it.moveToFirst() && it.getInt(0) > 0) }
    }

    // Opening and closing take one lock, so a close can never drop a handle that is being opened and
    // leave it open with nothing to close it: after a last close, every handle ever given out is closed
    @Test
    fun closingWhileOtherCallsOpenLeavesNoHandleOpen() = runBlocking {
        val handedOut = Collections.synchronizedList(mutableListOf<SQLiteDatabase>())
        coroutineScope {
            repeat(8) {
                launch(Dispatchers.IO) { repeat(25) { handedOut += main.getDatabase() } }
                launch(Dispatchers.IO) { repeat(25) { main.close() } }
            }
        }
        main.close()

        assertTrue(handedOut.isNotEmpty())
        assertTrue(handedOut.none { it.isOpen })
    }
}
