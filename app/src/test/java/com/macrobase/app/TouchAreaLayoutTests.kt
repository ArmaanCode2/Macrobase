package com.macrobase.app

import com.macrobase.app.feature.dashboard.TrackerCard
import androidx.compose.foundation.layout.Arrangement
import java.lang.reflect.Proxy
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.font.ResourceFont
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.remember
import android.util.TypedValue
import android.graphics.drawable.Drawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.Typeface
import android.graphics.Bitmap
import android.content.res.Resources
import android.content.ContextWrapper
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.designsystem.Ph
import com.macrobase.app.core.designsystem.components.MbChip
import com.macrobase.app.core.designsystem.components.MbFilledPlusButton
import com.macrobase.app.core.designsystem.components.MbIconButton
import com.macrobase.app.core.designsystem.components.MbScanButton
import com.macrobase.app.core.designsystem.components.swipeActionsWidth
import com.macrobase.app.feature.preferences.ProfileSaveBar
import com.macrobase.app.feature.preferences.ProfileSaveNotice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration
import kotlin.math.roundToInt

/*
 * Phase 6 step 7: the shared chip and icon button can be touched on at least 48 dp while they are
 * drawn, and take room, as before; and they grow with large text instead of cutting it.
 */

/**
 * The controls laid out for real, with real text sizes (native graphics). The recomposer and frame
 * clock are the test's own, as in FoodDetailButtonsLayoutTests.
 */
@OptIn(ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h800dp")
class TouchAreaLayoutTests {

    private val clock = BroadcastFrameClock()
    private val scheduler = TestCoroutineScheduler()
    private val dispatcher = StandardTestDispatcher(scheduler)
    private val job = Job()
    private val recomposer = Recomposer(dispatcher + clock)
    private lateinit var activity: ComponentActivity
    private val placed = HashMap<String, LayoutCoordinates>()

    @Before
    fun setUp() {
        CoroutineScope(dispatcher + clock + job).launch { recomposer.runRecomposeAndApplyChanges() }
        scheduler.runCurrent()
    }

    @After
    fun tearDown() {
        recomposer.cancel()
        job.cancel()
        scheduler.runCurrent()
    }

    /** [content] on a screen as wide as a small phone's, with [margin] around it. */
    private fun open(fontScale: Float = 1f, margin: Dp = 20.dp, content: @Composable () -> Unit) {
        activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        activity.setContent(parent = recomposer) {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale),
                LocalContext provides remember { WithPlainIcons(activity) },
                LocalFontFamilyResolver provides remember { juraFromItsFiles(activity) }
            ) {
                Column(Modifier.width(360.dp).padding(margin)) { content() }
            }
        }
        repeat(2) { frame() }
    }

    private fun root(view: View): ViewRootForTest? {
        if (view is ViewRootForTest) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) root(view.getChildAt(i))?.let { return it }
        return null
    }

    private fun frame() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
        Snapshot.sendApplyNotifications()
        scheduler.runCurrent()
        clock.sendFrame(System.nanoTime())
        Snapshot.sendApplyNotifications()
        root(activity.window.decorView)!!.measureAndLayoutForTest()
        scheduler.runCurrent()
    }

    private fun px(dp: Dp): Int = (dp.value * activity.resources.displayMetrics.density).roundToInt()

    private fun nodes(from: SemanticsNode): List<SemanticsNode> = listOf(from) + from.children.flatMap { nodes(it) }

    /** What a finger or a screen reader finds: the clickable element that says [name]. */
    private fun touch(name: String): SemanticsNode =
        nodes(root(activity.window.decorView)!!.semanticsOwner.rootSemanticsNode).single { node ->
            node.config.getOrNull(SemanticsActions.OnClick) != null &&
                (node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
                    node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }).contains(name)
        }

    private fun textLayout(name: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        val node = nodes(root(activity.window.decorView)!!.semanticsOwner.unmergedRootSemanticsNode)
            .single { it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == name } }
        node.config[SemanticsActions.GetTextLayoutResult].action!!(results)
        return results.single()
    }

    /**
     * Every word of [text] is drawn: no line is left out or shortened, and each fits the text's own
     * box. Not hasVisualOverflow: it compares that box with the width offered, and is true for any
     * line shorter than its row. A line's width, not where it ends: centred text starts further in.
     */
    private fun showsAllItsWords(text: TextLayoutResult): Boolean =
        !text.multiParagraph.didExceedMaxLines && text.size.height + 1 >= text.multiParagraph.height &&
            (0 until text.lineCount).all { !text.isLineEllipsized(it) && text.getLineRight(it) - text.getLineLeft(it) <= text.size.width + 1 }

    private fun assertTouchedOn48(name: String) {
        val bounds = touch(name).boundsInRoot
        assertTrue("$name: $bounds", bounds.width.roundToInt() >= px(48.dp) && bounds.height.roundToInt() >= px(48.dp))
    }

    @Test
    fun aSmallIconButtonIsTouchedOn48DpAndTakesTheRoomItIsDrawnIn() {
        open {
            MbIconButton(icon = Ph.X.light, contentDescription = "Clear", onClick = {}, size = 36.dp, modifier = Modifier.onPlaced { placed["clear"] = it })
        }

        assertTouchedOn48("Clear")
        assertEquals(px(36.dp), placed.getValue("clear").size.width)
        assertEquals(px(36.dp), placed.getValue("clear").size.height)
        // Around its middle, so it is as easy to hit from every side
        assertEquals(px(20.dp) - (px(48.dp) - px(36.dp)) / 2, touch("Clear").boundsInRoot.left.roundToInt())
    }

    @Test
    fun aButtonOfTheUsualSizeAndTheSearchBarsButtonsAreTouchedOn48Dp() {
        open {
            MbIconButton(icon = Ph.Info.light, contentDescription = "Info", onClick = {})
            MbScanButton(onClick = {}, contentDescription = "Scan")
            MbFilledPlusButton(onClick = {}, contentDescription = "Create")
        }

        for (name in listOf("Info", "Scan", "Create")) assertTouchedOn48(name)
    }

    @Test
    fun aChipIsTouchedOn48DpAndIsStill40DpTall() {
        open {
            MbChip(text = "All", selected = false, onClick = {}, modifier = Modifier.onPlaced { placed["chip"] = it })
        }

        assertTouchedOn48("All")
        assertEquals(px(40.dp), placed.getValue("chip").size.height)
    }

    @Test
    fun aChipThatFillsItsShareOfARowStillFillsIt() {
        open {
            Row(Modifier.width(200.dp)) {
                MbChip(text = "A", selected = true, onClick = {}, modifier = Modifier.weight(1f).onPlaced { placed["a"] = it })
                MbChip(text = "B", selected = false, onClick = {}, modifier = Modifier.weight(1f))
            }
        }

        assertEquals(px(100.dp), placed.getValue("a").size.width)
        assertEquals(px(100.dp), touch("A").boundsInRoot.width.roundToInt())
    }

    @Test
    fun withTextTwiceAsLargeTheChipGrowsInsteadOfCuttingItsText() {
        open(fontScale = 2f) {
            MbChip(text = "Last 30 days", selected = false, onClick = {}, modifier = Modifier.onPlaced { placed["chip"] = it })
        }

        assertTouchedOn48("Last 30 days")
        val text = textLayout("Last 30 days")
        assertTrue(placed.getValue("chip").size.height >= text.size.height)
        assertTrue(showsAllItsWords(text))
    }

    @Test
    fun profilesSaveButtonShowsAllItsWordsAtBothTextSizes() {
        for (scale in listOf(1f, 2f)) {
            // The bar brings its own margins
            open(fontScale = scale, margin = 0.dp) {
                ProfileSaveBar(notice = ProfileSaveNotice.UNSAVED, saveError = null, saveEnabled = true, onSave = {}, bottomInset = 0.dp, onHeightPx = {})
            }

            assertTouchedOn48("Save preferences and goals")
            val text = textLayout("Save preferences and goals")
            assertTrue("at $scale", showsAllItsWords(text))
            assertTrue("at $scale", touch("Save preferences and goals").boundsInRoot.height >= text.size.height)
        }
    }

    // At the usual text size the actions are as wide as they were; larger text widens them, up to a limit
    // Home puts its two cards side by side in what a 360 dp phone leaves between the margins
    @Test
    fun homesTrackerButtonsShowAllTheirWordsAtEveryTextSize() {
        for (scale in listOf(1f, 1.15f, 1.5f, 2f)) {
            open(fontScale = scale) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TrackerCard(Ph.Drop, "Water tracker", {}, "+250 mL", {}, Modifier.weight(1f))
                    TrackerCard(Ph.Scales, "Weight tracker", {}, "Log weight", {}, Modifier.weight(1f))
                }
            }
            for (label in listOf("+250 mL", "Log weight")) assertTrue("$label at $scale", showsAllItsWords(textLayout(label)))
        }
    }

    @Test
    fun theActionsBehindARowWidenWithTheText() {
        assertEquals(140.dp, swipeActionsWidth(140.dp, fontScale = 1f))
        assertEquals(140.dp, swipeActionsWidth(140.dp, fontScale = 0.85f))
        assertEquals(182.dp.value, swipeActionsWidth(140.dp, fontScale = 1.3f).value, 0.01f)
        assertEquals(224.dp.value, swipeActionsWidth(140.dp, fontScale = 2f).value, 0.01f)
    }
}

/** The app's resources are not in the unit tests: every icon is one plain dot, drawn at the size it is given. */
private class WithPlainIcons(base: Context) : ContextWrapper(base) {
    @Suppress("DEPRECATION")
    private val icons = object : Resources(base.assets, base.resources.displayMetrics, base.resources.configuration) {
        override fun getValue(id: Int, outValue: TypedValue, resolveRefs: Boolean) {
            outValue.string = "icon.png"
        }

        override fun getDrawable(id: Int, theme: Theme?): Drawable =
            BitmapDrawable(this, Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888))
    }

    override fun getResources(): Resources = icons
}

/**
 * Compose's own font resolver, reading the app's Jura files from the source folder, as the resource
 * ids lead nowhere here. So a line is as wide and as tall as on a phone.
 */
private fun juraFromItsFiles(context: Context): FontFamily.Resolver {
    val folder = listOf(File("src/main/res/font"), File("app/src/main/res/font")).first { it.isDirectory }
    val files = R.font::class.java.fields.associate { it.getInt(null) to File(folder, "${it.name}.ttf") }
    val loaderType = Class.forName("androidx.compose.ui.text.font.PlatformFontLoader")
    val loader = Proxy.newProxyInstance(loaderType.classLoader, arrayOf(loaderType)) { _, method, args ->
        if (method.name == "getCacheKey") "jura-files" else Typeface.createFromFile(files.getValue((args[0] as ResourceFont).resId))
    }
    return createFontFamilyResolver(context).also { resolver ->
        resolver.javaClass.getDeclaredField("platformFontLoader").apply { isAccessible = true }.set(resolver, loader)
    }
}

/** The screens' own small controls use the shared touch area, and one line of text never sits in a fixed height. */
class TouchAreaWiringTests {

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    @Test
    fun everyControlDrawnUnder48DpHasTheTouchArea() {
        val controls = mapOf(
            "feature/dashboard/HomeScreen.kt" to 3,
            "feature/water/WaterScreen.kt" to 1,
            "feature/weight/WeightScreen.kt" to 1,
            "core/designsystem/components/MealDayPicker.kt" to 1,
            "core/designsystem/components/MbSearch.kt" to 2,
            "core/designsystem/components/MbControls.kt" to 2
        )
        for ((path, count) in controls) {
            assertEquals(path, count, Regex("""\.then\(touch\.around\)""").findAll(source(path)).count())
            assertEquals(path, count, Regex("""\.then\(touch\.drawn\)""").findAll(source(path)).count())
        }
    }

    @Test
    fun noLineOfTextSitsInAFixedHeight() {
        val home = source("feature/dashboard/HomeScreen.kt")
        assertFalse(home.contains(".height(40.dp)"))
        assertFalse(home.contains(".height(36.dp)"))
        assertFalse(source("feature/water/WaterScreen.kt").contains(".height(40.dp)"))
        assertFalse(source("feature/weight/WeightScreen.kt").contains(".height(44.dp)"))
        assertFalse(source("core/designsystem/components/MealDayPicker.kt").contains(".height(46.dp)"))
        assertFalse(source("core/designsystem/components/MbControls.kt").contains(".height(40.dp)"))
    }
}
