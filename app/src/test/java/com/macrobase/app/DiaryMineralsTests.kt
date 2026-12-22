package com.macrobase.app

import androidx.room.Room
import com.macrobase.app.data.database.UserDatabase
import com.macrobase.app.data.database.entity.DiaryEntryEntity
import com.macrobase.app.data.repository.DiaryRepositoryImpl
import com.macrobase.app.data.repository.GoalsRepositoryImpl
import com.macrobase.app.data.repository.basket.InMemoryBasketRepository
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.MealType
import com.macrobase.app.domain.model.NutrientAverage
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.SecondaryNutrient
import com.macrobase.app.domain.model.SecondaryNutrientHistory
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.usecase.basket.AddFoodToBasketUseCase
import com.macrobase.app.domain.usecase.basket.CommitSingleBasketItemUseCase
import com.macrobase.app.feature.dashboard.summaryWithoutEntries
import com.macrobase.app.feature.statistics.nutrientAmountText
import com.macrobase.app.feature.statistics.nutrientAverageNote
import com.macrobase.app.feature.statistics.nutrientAverageNumber
import com.macrobase.app.feature.statistics.secondaryNutrientLabel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** Phase 6 step 12: potassium, calcium and iron are logged with a food and shown for the day and over time. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DiaryMineralsTests {

    private val day = LocalDate.of(2026, 12, 20)
    private lateinit var db: UserDatabase
    private lateinit var diary: DiaryRepositoryImpl
    private val basket = InMemoryBasketRepository()

    private val spinach = Food(
        id = 1_896_880_878_330_341L, uuid = "spinach", name = "Spinach",
        nutrition = Nutrition(calories = 23.0, proteinGrams = 2.9, carbsGrams = 3.6, fatGrams = 0.4, potassiumMg = 558.0, calciumMg = 99.0, ironMg = 2.7),
        servings = listOf(Serving(description = "100 g", gramWeight = 100.0, isDefault = true))
    )

    /** A packaged food: its label states no minerals. */
    private val biscuits = Food(
        id = 221_146_044_269_319L, uuid = "biscuits", name = "Biscuits",
        nutrition = Nutrition(calories = 480.0, proteinGrams = 7.0, carbsGrams = 70.0, fatGrams = 19.0),
        servings = listOf(Serving(description = "100 g", gramWeight = 100.0, isDefault = true))
    )

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.build()
        diary = DiaryRepositoryImpl(db, GoalsRepositoryImpl(context))
    }

    @After
    fun tearDown() = db.close()

    private suspend fun log(food: Food, amount: Double, date: LocalDate = day) {
        val serving = food.servings.first()
        val id = AddFoodToBasketUseCase(basket)(food, serving, amount, food.nutritionFor(serving, amount), date, MealType.LUNCH)
        assertTrue(CommitSingleBasketItemUseCase(basket, diary)(id).isSuccess)
    }

    /** As a version 1.2.9 diary holds it after the upgrade. */
    private suspend fun oldEntry(date: LocalDate) = db.diaryDao().insertEntry(
        DiaryEntryEntity(
            uuid = "old-$date", dateEpochDay = date.toEpochDay(), mealType = "LUNCH", foodId = spinach.id, foodName = "Spinach", userQuantity = 1.0,
            servingDescription = "100 g", gramWeight = 100.0, loggedCalories = 23.0, loggedProtein = 2.9, loggedCarbs = 3.6, loggedFat = 0.4, createdAt = 1L
        )
    )

    @Test
    fun aLogKeepsWhatTheFoodStatesAndNothingItDoesNot() = runBlocking {
        log(spinach, 2.0)
        log(biscuits, 1.0)

        val (first, second) = db.diaryDao().getAllEntries().sortedBy { it.id }
        assertEquals(1116.0, first.loggedPotassium!!, 1e-9)
        assertEquals(198.0, first.loggedCalcium!!, 1e-9)
        assertEquals(5.4, first.loggedIron!!, 1e-9)
        assertEquals(listOf(null, null, null), listOf(second.loggedPotassium, second.loggedCalcium, second.loggedIron))
    }

    @Test
    fun theDaysTotalsAddThemUpAndADayThatStatesNoneHasNone() = runBlocking {
        log(spinach, 1.0)
        log(spinach, 1.0)
        log(biscuits, 1.0)
        val summary = diary.getDiaryForDate(day)

        assertEquals(1116.0, summary.totalPotassiumMg!!, 1e-9)
        assertEquals(198.0, summary.totalCalciumMg!!, 1e-9)
        assertEquals(5.4, summary.totalIronMg!!, 1e-9)

        // A food waiting for its Undo is left out of these too
        val entries = summary.meals.flatMap { it.entries }
        val oneLess = summaryWithoutEntries(summary, setOf(entries.first { it.food.name == "Spinach" }.id))
        assertEquals(558.0, oneLess.totalPotassiumMg!!, 1e-9)
        val biscuitsOnly = summaryWithoutEntries(summary, entries.filter { it.food.name == "Spinach" }.map { it.id }.toSet())
        assertNull(biscuitsOnly.totalPotassiumMg)
        assertNull(biscuitsOnly.totalCalciumMg)
        assertNull(biscuitsOnly.totalIronMg)
    }

    @Test
    fun statsAverageOnlyTheDaysThatStatedThem() = runBlocking {
        oldEntry(day.minusDays(1))
        log(spinach, 1.0)
        val history = SecondaryNutrientHistory(diary.observeDailySecondaryNutrients(day.minusDays(2), day).first())

        for ((nutrient, value) in mapOf(SecondaryNutrient.POTASSIUM to 558.0, SecondaryNutrient.CALCIUM to 99.0, SecondaryNutrient.IRON to 2.7)) {
            val average = history.average(nutrient)
            assertEquals(NutrientAverage(value, statedDays = 1, countedDays = 2), average)
            assertEquals("from 1 of 2 days", nutrientAverageNote(average, nutrient))
        }
    }

    @Test
    fun aRangeThatNeverStatedOneShowsADash() = runBlocking {
        oldEntry(day)
        val iron = SecondaryNutrientHistory(diary.observeDailySecondaryNutrients(day, day).first()).average(SecondaryNutrient.IRON)

        assertEquals("-", nutrientAverageNumber(iron, SecondaryNutrient.IRON))
        assertEquals("No food on these days stated its iron.", nutrientAverageNote(iron, SecondaryNutrient.IRON))
    }

    // A day's iron is a few milligrams: whole numbers would say 8 for 7.6 and 0 for 0.4
    @Test
    fun ironKeepsADecimalAndTheOtherMilligramsAreWhole() {
        assertEquals("0.4 mg", nutrientAmountText(0.44, SecondaryNutrient.IRON))
        assertEquals("7.6 mg", nutrientAmountText(7.6, SecondaryNutrient.IRON))
        assertEquals("18 mg", nutrientAmountText(17.6, SecondaryNutrient.IRON))
        assertEquals("3,500 mg", nutrientAmountText(3499.7, SecondaryNutrient.POTASSIUM))
        assertEquals("1 mg", nutrientAmountText(0.6, SecondaryNutrient.CALCIUM))
        assertEquals(listOf("Potassium", "Calcium", "Iron"), SecondaryNutrient.entries.takeLast(3).map { secondaryNutrientLabel(it) })
    }

    @Test
    fun foodDetailAndTheDaysTotalsListThem() {
        fun source(path: String) = listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path")).first { it.exists() }.readText()
        val detail = source("feature/detail/FoodDetailScreen.kt")
        val home = source("feature/dashboard/HomeScreen.kt")
        for ((label, field) in listOf("Potassium" to "potassiumMg", "Calcium" to "calciumMg", "Iron" to "ironMg")) {
            assertTrue(label, detail.contains("NutritionRow(\"$label\", nutrition.$field, \"mg\", true)"))
            assertTrue(label, home.contains("\"$label: \${formatOptionalTotal(summary.total${label}Mg, \"mg\")}\""))
        }
    }

    // The rank's score reads none of them
    @Test
    fun theRankDoesNotScoreThem() {
        val folder = listOf(File("src/main/java/com/macrobase/app/domain"), File("app/src/main/java/com/macrobase/app/domain")).first { it.isDirectory }
        val rank = folder.walkTopDown().filter { it.isFile && it.path.replace('\\', '/').contains("/rank/") }.joinToString("\n") { it.readText() }
        assertTrue(rank.isNotEmpty())
        for (word in listOf("potassium", "calcium", "ironMg", "loggedIron")) assertTrue(word, !rank.contains(word, ignoreCase = true))
    }
}
