package com.macrobase.app

import com.macrobase.app.domain.model.scanner.NutritionLabelDraft
import com.macrobase.app.feature.barcode.BarcodeAnalyzer
import java.nio.ByteBuffer
import java.lang.reflect.Proxy
import androidx.camera.core.ImageInfo
import androidx.camera.core.ImageProxy
import androidx.lifecycle.SavedStateHandle
import androidx.room.Room
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.macrobase.app.core.config.DatabaseConfig
import com.macrobase.app.data.database.BuiltInDatabaseManager
import com.macrobase.app.data.database.UserDatabase
import com.macrobase.app.data.provider.FoodDataProvider
import com.macrobase.app.data.provider.LocalFoodDatabaseProvider
import com.macrobase.app.data.repository.FoodRepositoryImpl
import com.macrobase.app.domain.model.Barcode
import com.macrobase.app.domain.model.CustomFood
import com.macrobase.app.domain.model.Food
import com.macrobase.app.domain.model.Nutrition
import com.macrobase.app.domain.model.Serving
import com.macrobase.app.domain.model.ServingUnit
import com.macrobase.app.domain.repository.FoodRepository
import com.macrobase.app.domain.usecase.FindFoodByBarcodeUseCase
import com.macrobase.app.feature.barcode.BARCODE_CHECK_ERROR
import com.macrobase.app.feature.barcode.BARCODE_LENGTH_ERROR
import com.macrobase.app.feature.barcode.BARCODE_LOOKUP_ERROR
import com.macrobase.app.feature.barcode.BarcodePanel
import com.macrobase.app.feature.barcode.BarcodeReader
import com.macrobase.app.feature.barcode.BarcodeUiState
import com.macrobase.app.feature.barcode.BarcodeViewModel
import com.macrobase.app.feature.barcode.barcodeInputError
import com.macrobase.app.feature.barcode.barcodePanel
import com.macrobase.app.feature.customfoods.CustomFoodForm
import com.macrobase.app.feature.customfoods.CustomFoodsViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException

/** Phase 6 step 14: the number itself, before anything is looked up. */
class BarcodeNumberTests {

    @Test
    fun onlyDigitsAreKeptAndAnythingElseIsNoBarcode() {
        assertEquals("8904406097256", Barcode.digitsOf(" 8 904406-097256 "))
        assertNull(Barcode.digitsOf("89O4406097256"))
        assertNull(Barcode.digitsOf("  "))
        // Digits of other scripts are not the ones printed under a barcode
        assertNull(Barcode.digitsOf("\u0968\u0969\u096A\u096B\u096C\u096D\u096E\u096F"))
    }

    @Test
    fun theLastDigitChecksTheOthersInEveryKind() {
        for (right in listOf("8904406097256", "4006381333931", "96385074", "036000291452", "10012345678902", "04252614")) {
            assertTrue(right, Barcode.isValid(right))
            val lastWrong = right.dropLast(1) + ((right.last() - '0' + 1) % 10)
            assertFalse(lastWrong, Barcode.isValid(lastWrong))
        }
        for (wrong in listOf("", "0", "12345", "8904406097265", "0000000000000", "89044060972561")) assertFalse(wrong, Barcode.isValid(wrong))
    }

    @Test
    fun aShortAmericanCodeStandsForItsLongOne() {
        assertEquals("042100005264", Barcode.expandUpcE("04252614"))
        assertEquals("012000001239".length, Barcode.expandUpcE("01212345")!!.length)
        assertNull("an EAN-8", Barcode.expandUpcE("96385074"))
        assertTrue("042100005264" in Barcode.spellings("04252614"))
    }

    @Test
    fun theZerosInFrontNeverHideAProduct() {
        // One product: 12 digits on the pack, 13 to a scanner, 11 in a list that dropped the zeros
        for (written in listOf("089094021177", "0089094021177")) {
            val spellings = Barcode.spellings(written)
            assertTrue(written, spellings.containsAll(listOf("89094021177", "089094021177", "0089094021177")))
            assertEquals(written, spellings.first())
            assertEquals(spellings.distinct(), spellings)
        }
        assertEquals(listOf("8904406097256", "08904406097256"), Barcode.spellings("8904406097256"))
    }

    @Test
    fun whatIsWrongWithATypedNumberIsSaid() {
        assertNull(barcodeInputError("8 904406 097256"))
        assertEquals(BARCODE_CHECK_ERROR, barcodeInputError("8904406097255"))
        assertEquals(BARCODE_LENGTH_ERROR, barcodeInputError("89044060972"))
        assertEquals(BARCODE_LENGTH_ERROR, barcodeInputError("abc"))
    }
}

/** The camera's part that needs no camera: a drawn barcode is read from grey values. */
class BarcodeReaderTests {

    private val reader = BarcodeReader()
    private val width = 640
    private val height = 360

    /** [digits] printed as [format] in the middle of a grey picture, with [stride] bytes a line. */
    private fun picture(digits: String, format: BarcodeFormat, stride: Int = width): ByteArray {
        val bars = MultiFormatWriter().encode(digits, format, 400, 160)
        val grey = ByteArray(stride * height) { 200.toByte() }
        for (y in 0 until bars.height) for (x in 0 until bars.width) {
            grey[(y + 100) * stride + x + 120] = if (bars[x, y]) 20 else 235.toByte()
        }
        return grey
    }

    /** The same picture as the sensor of an upright phone sees it: a quarter turned. */
    private fun turned(grey: ByteArray): ByteArray {
        val out = ByteArray(grey.size)
        for (y in 0 until height) for (x in 0 until width) out[(width - 1 - x) * height + y] = grey[y * width + x]
        return out
    }

    @Test
    fun theFourKindsOnFoodAreRead() {
        assertEquals("8904406097256", reader.read(picture("8904406097256", BarcodeFormat.EAN_13), width, width, height, sideways = false))
        assertEquals("96385074", reader.read(picture("96385074", BarcodeFormat.EAN_8), width, width, height, sideways = false))
        assertEquals("036000291452", reader.read(picture("036000291452", BarcodeFormat.UPC_A), width, width, height, sideways = false))
        assertEquals("04252614", reader.read(picture("04252614", BarcodeFormat.UPC_E), width, width, height, sideways = false))
    }

    @Test
    fun aPhoneHeldUprightReadsThemToo() {
        val sensor = turned(picture("8904406097256", BarcodeFormat.EAN_13))
        assertEquals("8904406097256", reader.read(sensor, rowStride = height, width = height, height = width, sideways = true))
    }

    // Cameras pad each line; the last one may come without its padding
    @Test
    fun paddedLinesAreRead() {
        val stride = width + 32
        val padded = picture("8904406097256", BarcodeFormat.EAN_13, stride)
        assertEquals("8904406097256", reader.read(padded.copyOf(stride * (height - 1) + width), stride, width, height, sideways = false))
        assertEquals(null, reader.read(padded.copyOf(100), stride, width, height, sideways = false))
    }

    @Test
    fun aQrCodeOrAnEmptyPictureIsNoBarcode() {
        val qr = MultiFormatWriter().encode("8904406097256", BarcodeFormat.QR_CODE, 300, 300)
        val grey = ByteArray(width * height) { 235.toByte() }
        for (y in 0 until qr.height) for (x in 0 until qr.width) if (qr[x, y]) grey[(y + 30) * width + x + 100] = 20
        assertNull(reader.read(grey, width, width, height, sideways = false))
        assertNull(reader.read(ByteArray(width * height), width, width, height, sideways = false))
        // Read right after one that failed
        assertEquals("96385074", reader.read(picture("96385074", BarcodeFormat.EAN_8), width, width, height, sideways = false))
    }
}

/** The lookup, in the packaged catalog the app ships and in the user's own foods. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BarcodeLookupTests {

    private lateinit var db: UserDatabase
    private lateinit var catalog: LocalFoodDatabaseProvider

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        for (name in listOf(DatabaseConfig.BUILT_IN_FOODS_DB_NAME, DatabaseConfig.BRANDED_FOODS_DB_NAME)) {
            val installed = context.getDatabasePath(name)
            installed.parentFile?.mkdirs()
            listOf(File("src/main/assets/databases/$name"), File("app/src/main/assets/databases/$name")).first { it.exists() }.copyTo(installed, overwrite = true)
        }
        catalog = LocalFoodDatabaseProvider(BuiltInDatabaseManager(context), BuiltInDatabaseManager(context, BuiltInDatabaseManager.Catalog.BRANDED))
        db = Room.inMemoryDatabaseBuilder(context, UserDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.build()
    }

    @After
    fun tearDown() = db.close()

    private val foods get() = FoodRepositoryImpl(catalog, db.customFoodDao())

    private fun ownFood(name: String, barcode: String?) = CustomFood(
        uuid = "own-$name", name = name, servingSize = 1.0, servingUnit = ServingUnit.SERVING, barcode = barcode,
        nutritionPerServing = Nutrition(calories = 100.0, proteinGrams = 1.0, carbsGrams = 1.0, fatGrams = 1.0)
    )

    @Test
    fun aPackagedProductIsFoundHoweverItsNumberIsWritten() = runBlocking {
        val find = FindFoodByBarcodeUseCase(foods)

        val iceCream = find("8904406097256")!!
        assertEquals("Get-A-Way Mango Ice Cream", iceCream.name)
        assertTrue("its page needs its servings", iceCream.servings.isNotEmpty())
        // The catalog lists this one without the zero its barcode starts with
        assertEquals(find("089094021177")!!.id, find("0089094021177")!!.id)
        assertEquals(8, "89008430".length)
        assertTrue(find("89008430") != null)
    }

    @Test
    fun aRightNumberNoFoodHasFindsNothing() = runBlocking {
        assertNull(FindFoodByBarcodeUseCase(foods)("4006381333931"))
        assertNull("never looked up", FindFoodByBarcodeUseCase(foods)("8904406097255"))
    }

    @Test
    fun theUsersOwnFoodComesFirst() = runBlocking {
        val repo = foods
        repo.saveCustomFood(ownFood("Oats, no barcode", null))
        val id = repo.saveCustomFood(ownFood("My mango ice cream", "8904406097256"))

        assertEquals(id, repo.getFoodByBarcode("8904406097256")!!.id)
        // Saved as 12 digits, read as 13
        val american = repo.saveCustomFood(ownFood("Peanut butter", "036000291452"))
        assertEquals(american, repo.getFoodByBarcode("0036000291452")!!.id)
        // Deleted: the packaged one again
        repo.deleteCustomFood(id)
        assertEquals("Get-A-Way Mango Ice Cream", repo.getFoodByBarcode("8904406097256")!!.name)
    }

    // "No food has this barcode" would be a lie when the packaged foods could not be read
    @Test
    fun aCatalogThatCannotBeReadIsAFailureNotAnAnswer() {
        val missing = BuiltInDatabaseManager.Catalog.BRANDED.copy(dbName = "missing.db", assetPath = "databases/missing.db")
        val context = RuntimeEnvironment.getApplication()
        val broken = LocalFoodDatabaseProvider(BuiltInDatabaseManager(context), BuiltInDatabaseManager(context, missing))
        repeat(2) {
            val failure = runCatching { runBlocking { broken.getFoodByBarcode("8904406097256") } }.exceptionOrNull()
            assertTrue("$failure", failure != null)
        }
    }
}

/** The screen's rules: what a read or typed number leads to. */
@OptIn(ExperimentalCoroutinesApi::class)
class BarcodeViewModelTests {

    private class Foods(private val answer: suspend (String) -> Food?) : FoodRepository {
        val asked = mutableListOf<String>()
        override suspend fun searchFoods(query: String, limit: Int) = emptyList<Food>()
        override suspend fun getFoodById(id: Long): Food? = null
        override suspend fun getFoodByBarcode(barcode: String): Food? {
            asked += barcode
            return answer(barcode)
        }
        override suspend fun getFoodServings(foodId: Long) = emptyList<Serving>()
        override suspend fun getRecentFoods(limit: Int) = emptyList<Food>()
        override fun observeCustomFoods() = flowOf(emptyList<Food>())
        override suspend fun getCustomFoods() = emptyList<Food>()
        override suspend fun saveCustomFood(food: CustomFood) = 0L
        override suspend fun deleteCustomFood(id: Long) {}
    }

    private val dispatcher = UnconfinedTestDispatcher()
    private val product = Food(id = 221_146_044_269_319L, uuid = "p", name = "Ice cream", nutrition = Nutrition.ZERO)

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(foods: Foods, state: SavedStateHandle = SavedStateHandle()) = BarcodeViewModel(FindFoodByBarcodeUseCase(foods), state)

    @Test
    fun aBarcodeReadTwiceOpensItsFoodOnce() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val foods = Foods { gate.await(); product }
        val vm = viewModel(foods)
        val opened = mutableListOf<Long>()
        backgroundScope.launch { vm.found.collect { opened += it } }

        vm.onScanned("8904406097256")
        assertFalse(vm.uiState.value.cameraReads)
        vm.onScanned("8904406097256")
        gate.complete(Unit)
        // The screen is closing: a last picture starts nothing
        vm.onScanned("8904406097256")

        assertEquals(listOf(product.id), opened)
        assertEquals(1, foods.asked.size)
    }

    @Test
    fun aNumberNoFoodHasIsKeptForTheNewFood() = runTest(dispatcher) {
        val state = SavedStateHandle()
        val vm = viewModel(Foods { null }, state)
        vm.onScanned("4006381333931")

        assertEquals("4006381333931", vm.uiState.value.notFound)
        assertEquals(BarcodePanel.NOT_FOUND, barcodePanel(vm.uiState.value, hasPermission = false, cameraFailed = true))
        // Still there when the app was closed meanwhile
        assertEquals("4006381333931", viewModel(Foods { null }, state).uiState.value.notFound)

        vm.tryAgain()
        assertEquals(BarcodeUiState(), vm.uiState.value)
        assertEquals(BarcodeUiState(), viewModel(Foods { null }, state).uiState.value)
    }

    @Test
    fun aTypedNumberIsCheckedBeforeItIsLookedUp() = runTest(dispatcher) {
        val foods = Foods { product }
        val vm = viewModel(foods)
        vm.onTyped("8904406097255")
        vm.findTyped()
        assertEquals(BARCODE_CHECK_ERROR, vm.uiState.value.error)
        assertTrue(foods.asked.isEmpty())

        // Typing again takes the message away
        vm.onTyped("8 904406 097256")
        assertNull(vm.uiState.value.error)
        vm.findTyped()
        assertEquals(listOf("8904406097256"), foods.asked)
    }

    @Test
    fun aLookupThatFailsSaysSoAndCanBeTriedAgain() = runTest(dispatcher) {
        var fails = true
        val vm = viewModel(Foods { if (fails) throw IOException("disk") else null })
        vm.onTyped("4006381333931")
        vm.findTyped()
        assertEquals(BARCODE_LOOKUP_ERROR, vm.uiState.value.error)
        assertNull(vm.uiState.value.notFound)

        fails = false
        vm.findTyped()
        assertEquals("4006381333931", vm.uiState.value.notFound)
    }

    // Still over the barcode, the camera would fail on it again with every picture. It waits, and the
    // number it read is in the field for "Find food"
    @Test
    fun afterAFailedLookupTheCameraWaitsWithTheNumberInTheField() = runTest(dispatcher) {
        val foods = Foods { throw IOException("disk") }
        val vm = viewModel(foods)
        vm.onScanned("4006381333931")

        assertEquals("4006381333931", vm.uiState.value.typed)
        assertFalse(vm.uiState.value.cameraReads)
        vm.onScanned("4006381333931")
        assertEquals("one lookup", 1, foods.asked.size)

        vm.onTyped("")
        assertTrue(vm.uiState.value.cameraReads)
        // A typing mistake is no reason to stop reading
        vm.onTyped("123")
        vm.findTyped()
        assertEquals(BARCODE_LENGTH_ERROR, vm.uiState.value.error)
        assertTrue(vm.uiState.value.cameraReads)
    }

    @Test
    fun withoutACameraTheNumberCanStillBeTyped() {
        assertEquals(BarcodePanel.ASK_FOR_CAMERA, barcodePanel(BarcodeUiState(), hasPermission = false, cameraFailed = false))
        assertEquals(BarcodePanel.NO_CAMERA, barcodePanel(BarcodeUiState(), hasPermission = true, cameraFailed = true))
        assertEquals(BarcodePanel.CAMERA, barcodePanel(BarcodeUiState(), hasPermission = true, cameraFailed = false))
    }
}

/** Each camera picture, as CameraX hands it over. */
class BarcodeAnalyzerTests {

    private var closed = 0

    /** A picture of a barcode whose sensor is turned by [rotation], with padded lines. */
    private fun picture(rotation: Int, upright: Boolean): ImageProxy {
        val bars = MultiFormatWriter().encode("4006381333931", BarcodeFormat.EAN_13, 400, 160)
        // The bars run across the lines, or down them when the sensor lies on its side
        val (width, height) = if (upright) 640 to 360 else 360 to 640
        val stride = width + 24
        val grey = ByteArray(stride * height) { 200.toByte() }
        for (y in 0 until bars.height) for (x in 0 until bars.width) {
            val value = if (bars[x, y]) 20 else 235.toByte()
            if (upright) grey[(y + 100) * stride + x + 120] = value else grey[(x + 120) * stride + y + 100] = value
        }
        fun <T> fake(type: Class<T>, answers: Map<String, Any?>): T = type.cast(
            Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ -> if (method.name == "close") { closed++; null } else answers.getValue(method.name) }
        )
        val plane = fake(ImageProxy.PlaneProxy::class.java, mapOf("getBuffer" to ByteBuffer.wrap(grey), "getRowStride" to stride, "getPixelStride" to 1))
        val info = fake(ImageInfo::class.java, mapOf("getRotationDegrees" to rotation))
        return fake(ImageProxy::class.java, mapOf("getPlanes" to arrayOf(plane), "getImageInfo" to info, "getWidth" to width, "getHeight" to height))
    }

    @Test
    fun aBarcodeIsReadHoweverItLiesWithinTwoPictures() {
        for ((rotation, upright) in listOf(0 to true, 0 to false, 90 to true, 90 to false, 180 to true, 270 to false)) {
            val found = mutableListOf<String>()
            val analyzer = BarcodeAnalyzer { found += it }
            repeat(2) { analyzer.analyze(picture(rotation, upright)) }
            assertEquals("turned $rotation, upright $upright", listOf("4006381333931"), found)
        }
        assertEquals("every picture is given back", 12, closed)
    }

    @Test
    fun nothingIsReadAfterAFindOrWhilePausedUntilItIsAskedAgain() {
        val found = mutableListOf<String>()
        val analyzer = BarcodeAnalyzer { found += it }
        analyzer.pause()
        repeat(2) { analyzer.analyze(picture(0, upright = true)) }
        assertTrue(found.isEmpty())
        analyzer.resume()
        repeat(4) { analyzer.analyze(picture(0, upright = true)) }
        assertEquals(1, found.size)
        analyzer.resume()
        repeat(2) { analyzer.analyze(picture(0, upright = true)) }
        assertEquals(2, found.size)
    }
}

/** What hands the number on, which the tests of each part would not miss. */
class BarcodeWiringTests {

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    @Test
    fun theFormIsOpenedWithTheNumberAndSavesTheOneInItsField() {
        assertTrue(source("core/navigation/NavGraph.kt").contains("if (barcodeArg != null) viewModel.startWithBarcode(barcodeArg)"))
        assertTrue(source("feature/customfoods/CustomFoodsScreen.kt").contains("barcode = Barcode.digitsOf(form.barcode),"))
    }

    @Test
    fun aLabelScannedIntoTheFormLeavesItsNumber() {
        assertEquals("4006381333931", CustomFoodForm(barcode = "4006381333931").withDraft(NutritionLabelDraft()).barcode)
    }

    @Test
    fun theLightAndTheReadingStopWhenTheScreenIsLeft() {
        val screen = source("feature/barcode/BarcodeScreen.kt")
        assertTrue(screen.contains("isInUse = false\n            torchOn = false"))
        assertTrue(screen.contains("reads = uiState.cameraReads && isInUse,"))
    }
}

/** The number stays with the food made for it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BarcodeInTheFoodFormTests {

    private object NoPackagedFoods : FoodDataProvider {
        override val providerId = "none"
        override val displayName = "none"
        override val isLocal = true
        override suspend fun searchFoods(query: String, limit: Int) = emptyList<Food>()
        override suspend fun getFoodById(id: Long): Food? = null
        override suspend fun getFoodByBarcode(barcode: String): Food? = null
        override suspend fun getFoodServings(foodId: Long) = emptyList<Serving>()
    }

    private lateinit var db: UserDatabase
    private val foods get() = FoodRepositoryImpl(NoPackagedFoods, db.customFoodDao())

    @Before
    fun setUp() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), UserDatabase::class.java)
            .allowMainThreadQueries().setQueryExecutor { it.run() }.setTransactionExecutor { it.run() }.build()
    }

    @After
    fun tearDown() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun aFoodMadeForABarcodeIsFoundByItNextTime() = runBlocking {
        val state = SavedStateHandle()
        val vm = CustomFoodsViewModel(foods, state)
        vm.startWithBarcode("4006381333931")
        assertEquals("4006381333931", vm.form.value.barcode)
        assertFalse("nothing was typed yet, so Back asks nothing", vm.hasUnsavedChanges())
        // The user clears it; a rotation asks again and must not bring it back
        vm.updateForm { it.copy(barcode = "") }
        vm.startWithBarcode("4006381333931")
        CustomFoodsViewModel(foods, state).startWithBarcode("4006381333931")
        assertEquals("", vm.form.value.barcode)
        vm.updateForm { it.copy(barcode = "4 006381 333931") }

        vm.saveCustomFood(
            name = "Oat bar", servingSize = 40.0, servingUnit = ServingUnit.GRAMS, calories = 160.0, protein = 4.0, carbs = 24.0, fat = 5.0,
            barcode = Barcode.digitsOf(vm.form.value.barcode)
        ) {}

        assertEquals("Oat bar", foods.getFoodByBarcode("4006381333931")!!.name)
        val stored = foods.getCustomFoods().single()
        assertEquals("4006381333931", CustomFoodForm.from(foods.getCustomFood(stored.id)!!).barcode)
    }
}
