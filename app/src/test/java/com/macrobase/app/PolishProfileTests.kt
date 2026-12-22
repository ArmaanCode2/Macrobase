package com.macrobase.app

import java.io.ByteArrayOutputStream
import java.io.ByteArrayInputStream
import com.macrobase.app.domain.model.UserPreferencesBackupDto
import com.macrobase.app.domain.model.MacroBaseBackupData
import com.macrobase.app.domain.model.BackupRecordCountsDto
import com.macrobase.app.domain.model.BackupManifestDto
import com.macrobase.app.data.portability.BackupArchiveManager
import androidx.compose.ui.unit.dp
import com.macrobase.app.core.navigation.ScaffoldChrome
import com.macrobase.app.core.navigation.messageBottomInset
import com.macrobase.app.domain.model.FitnessGoal
import com.macrobase.app.domain.model.Goal
import com.macrobase.app.domain.model.UnitSystem
import com.macrobase.app.domain.model.UserPreferences
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.domain.repository.PreferencesRepository
import com.macrobase.app.domain.usecase.CancelScheduledGoalUseCase
import com.macrobase.app.domain.usecase.GetGoalsUseCase
import com.macrobase.app.domain.usecase.UpdateGoalsUseCase
import com.macrobase.app.feature.preferences.PROFILE_SAVED_TEXT
import com.macrobase.app.feature.preferences.PROFILE_UNSAVED_TEXT
import com.macrobase.app.feature.preferences.PreferenceField
import com.macrobase.app.feature.preferences.PreferencesViewModel
import com.macrobase.app.feature.preferences.ProfileSaveNotice
import com.macrobase.app.feature.preferences.profileFormBottomInset
import com.macrobase.app.feature.preferences.profileSaveBarBottom
import com.macrobase.app.feature.preferences.profileSaveBarPinned
import com.macrobase.app.feature.preferences.ProfileSaveBarLeastHeight
import com.macrobase.app.feature.preferences.ProfileFormMinHeight
import com.macrobase.app.feature.preferences.profileSaveNotice
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * Polish step 4.11: Profile is arranged the way it is used. The links to the trackers, the rank
 * and the backup are at the top, Save is pinned at the bottom where every field can reach it, and
 * "Unsaved changes" shows only while something really is waiting to be saved.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ProfileLayoutTests {

    private class Prefs(
        initial: UserPreferences = UserPreferences(firstName = "Asha", currentWeightKg = 72.5, targetWeightKg = 70.0, heightCm = 172.0)
    ) : PreferencesRepository {
        val flow = MutableStateFlow(initial)
        override suspend fun getPreferences() = flow.value
        override fun observePreferences() = flow
        override suspend fun updatePreferences(preferences: UserPreferences) {
            flow.value = preferences
        }
    }

    /** Targets save at once; a different strategy waits for tomorrow, as in GoalsRepositoryImpl. */
    private class Goals(initial: Goal = Goal()) : GoalsRepository {
        val flow = MutableStateFlow(initial)
        override suspend fun getGoals() = flow.value
        override fun observeGoals() = flow
        override suspend fun updateGoals(goals: Goal) {
            val current = flow.value
            val targets = current.copy(
                dailyCalorieGoal = goals.dailyCalorieGoal,
                carbPercentage = goals.carbPercentage,
                proteinPercentage = goals.proteinPercentage,
                fatPercentage = goals.fatPercentage
            )
            val sameStrategy = goals.fitnessGoal == current.fitnessGoal && goals.maintenanceCalories == current.maintenanceCalories
            flow.value = if (sameStrategy) {
                targets
            } else {
                targets.copy(
                    scheduledFitnessGoal = goals.fitnessGoal,
                    scheduledMaintenanceCalories = goals.maintenanceCalories,
                    scheduledEffectiveDate = LocalDate.now().plusDays(1)
                )
            }
        }
    }

    private fun viewModel(prefs: Prefs = Prefs(), goals: Goals = Goals()) =
        PreferencesViewModel(prefs, GetGoalsUseCase(goals), UpdateGoalsUseCase(goals), CancelScheduledGoalUseCase(goals))

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // ----- What counts as a pending change

    @Test
    fun anUntouchedFormHasNothingPending() {
        val vm = viewModel()

        assertTrue(vm.form.value.isLoaded)
        assertFalse(vm.hasPendingChanges())
    }

    @Test
    fun aNumberThatDiffersFromTheStoredOneIsPending() {
        val vm = viewModel()

        vm.onFieldChanged(PreferenceField.WEIGHT, "71")

        assertTrue(vm.hasPendingChanges())
    }

    // The form still counts the field as edited, but a save would change nothing
    @Test
    fun aNumberTypedBackToItsStoredValueIsNotPending() {
        val vm = viewModel()
        vm.onFieldChanged(PreferenceField.WEIGHT, "71")

        vm.onFieldChanged(PreferenceField.WEIGHT, "72.5")

        assertTrue(PreferenceField.WEIGHT in vm.form.value.typed)
        assertFalse(vm.hasPendingChanges())
        // The same number written another way
        vm.onFieldChanged(PreferenceField.WEIGHT, "72.50")
        assertFalse(vm.hasPendingChanges())
        vm.onFieldChanged(PreferenceField.WEIGHT, "72,5")
        assertFalse(vm.hasPendingChanges())
    }

    @Test
    fun aFieldEmptiedOrFilledWithSomethingThatIsNotANumberIsPending() {
        val vm = viewModel()

        vm.onFieldChanged(PreferenceField.WEIGHT, "")
        assertTrue(vm.hasPendingChanges())
        vm.onFieldChanged(PreferenceField.WEIGHT, "abc")
        assertTrue(vm.hasPendingChanges())
    }

    @Test
    fun aNameIsPendingOnlyWhileItWouldBeSavedDifferently() {
        val vm = viewModel()

        vm.onFirstNameChanged("Ash")
        assertTrue(vm.hasPendingChanges())
        vm.onFirstNameChanged("Asha")
        assertFalse(vm.hasPendingChanges())
        // Saved trimmed, so a space at the end changes nothing
        vm.onFirstNameChanged("Asha ")
        assertFalse(vm.hasPendingChanges())
        vm.onLastNameChanged("Rao")
        assertTrue(vm.hasPendingChanges())
    }

    @Test
    fun theUnitSystemAndTheStrategyCountToo() {
        val units = viewModel()
        units.onUnitSystemChanged(UnitSystem.IMPERIAL)
        assertTrue(units.hasPendingChanges())
        units.onUnitSystemChanged(UnitSystem.METRIC)
        assertFalse(units.hasPendingChanges())

        val strategy = viewModel()
        strategy.onStrategySelected(FitnessGoal.CUTTING)
        assertTrue(strategy.hasPendingChanges())
        strategy.onStrategySelected(FitnessGoal.MAINTAINING)
        assertFalse(strategy.hasPendingChanges())
    }

    // A number typed in one unit and shown in the other is still the stored value
    @Test
    fun switchingTheUnitDoesNotMakeAnUnchangedNumberPending() {
        val vm = viewModel()
        vm.onFieldChanged(PreferenceField.WEIGHT, "72.5")

        vm.onUnitSystemChanged(UnitSystem.IMPERIAL)
        vm.onUnitSystemChanged(UnitSystem.METRIC)

        assertFalse(vm.hasPendingChanges())
    }

    // Review D5: a stored 72.46 kg shows "72.5". Typed again, "72.5" is no change, and a save must not write it
    @Test
    fun aFieldTypedBackToTheTextShownForItsStoredValueIsNeitherPendingNorSaved() {
        val prefs = Prefs(UserPreferences(firstName = "Asha", currentWeightKg = 72.46, targetWeightKg = 70.0, heightCm = 172.0))
        val vm = viewModel(prefs)

        vm.onFieldChanged(PreferenceField.WEIGHT, "72.5")
        assertFalse(vm.hasPendingChanges())
        // Something that is a change, so the save writes the profile
        vm.onFirstNameChanged("Ash")
        vm.save()

        assertEquals("Ash", prefs.flow.value.firstName)
        assertEquals(72.46, prefs.flow.value.currentWeightKg!!, 0.0)
        assertFalse(vm.hasPendingChanges())
    }

    // The same number written another way is the same text for this rule, as for the line
    @Test
    fun theSameNumberWrittenAnotherWayIsNotSavedEither() {
        val prefs = Prefs(UserPreferences(firstName = "Asha", currentWeightKg = 72.46, targetWeightKg = 70.0, heightCm = 172.0))
        val vm = viewModel(prefs)

        vm.onFieldChanged(PreferenceField.WEIGHT, "72.50")
        vm.save()

        assertEquals(72.46, prefs.flow.value.currentWeightKg!!, 0.0)
    }

    // Anything the line does announce is what the save writes
    @Test
    fun aRealChangeIsPendingAndSaved() {
        val prefs = Prefs(UserPreferences(firstName = "Asha", currentWeightKg = 72.46, targetWeightKg = 70.0, heightCm = 172.0))
        val vm = viewModel(prefs)

        vm.onFieldChanged(PreferenceField.WEIGHT, "72.4")
        assertTrue(vm.hasPendingChanges())
        vm.save()

        assertEquals(72.4, prefs.flow.value.currentWeightKg!!, 0.0)
        assertFalse(vm.hasPendingChanges())
    }

    @Test
    fun aSaveLeavesNothingPending() {
        val prefs = Prefs()
        val vm = viewModel(prefs)
        vm.onFieldChanged(PreferenceField.WEIGHT, "71")
        vm.onFirstNameChanged("Ash")

        vm.save()

        assertTrue(vm.form.value.showSavedMessage)
        assertFalse(vm.hasPendingChanges())
        assertEquals(71.0, prefs.flow.value.currentWeightKg!!, 0.0)
    }

    // ----- The line above Save

    @Test
    fun withNothingPendingThereIsNoNotice() {
        assertEquals(ProfileSaveNotice.NONE, profileSaveNotice(saveError = null, hasPendingChanges = false, showSavedMessage = false))
    }

    @Test
    fun unsavedChangesShowsOnlyWhileAChangeIsPending() {
        assertEquals(ProfileSaveNotice.UNSAVED, profileSaveNotice(saveError = null, hasPendingChanges = true, showSavedMessage = false))
        assertEquals("Unsaved changes", PROFILE_UNSAVED_TEXT)
    }

    @Test
    fun aFailedSaveSaysWhyBeforeAnythingElse() {
        assertEquals(ProfileSaveNotice.ERROR, profileSaveNotice(saveError = "Fix the highlighted fields first.", hasPendingChanges = true, showSavedMessage = false))
        assertEquals(ProfileSaveNotice.ERROR, profileSaveNotice(saveError = "x", hasPendingChanges = false, showSavedMessage = true))
    }

    @Test
    fun theSavedConfirmationShowsUntilSomethingElseIsPending() {
        assertEquals(ProfileSaveNotice.SAVED, profileSaveNotice(saveError = null, hasPendingChanges = false, showSavedMessage = true))
        // Typed while the save ran
        assertEquals(ProfileSaveNotice.UNSAVED, profileSaveNotice(saveError = null, hasPendingChanges = true, showSavedMessage = true))
        // The words Food Detail's saved edit uses
        assertEquals("Changes saved", PROFILE_SAVED_TEXT)
    }

    @Test
    fun theNoticeFollowsTheFormThroughAnEditAndASave() {
        val vm = viewModel()
        fun notice() = vm.form.value.let { profileSaveNotice(it.saveError, vm.hasPendingChanges(it), it.showSavedMessage) }
        assertEquals(ProfileSaveNotice.NONE, notice())

        vm.onFieldChanged(PreferenceField.CALORIES, "1900")
        assertEquals(ProfileSaveNotice.UNSAVED, notice())

        vm.save()
        assertEquals(ProfileSaveNotice.SAVED, notice())

        vm.onFieldChanged(PreferenceField.CALORIES, "1900")
        assertEquals("the stored value typed again is no change, and the edit cleared the confirmation", ProfileSaveNotice.NONE, notice())
    }

    @Test
    fun aSaveThatIsRefusedShowsItsReason() {
        val vm = viewModel()
        vm.onFieldChanged(PreferenceField.CARBS, "90")

        vm.save()

        val form = vm.form.value
        assertEquals(ProfileSaveNotice.ERROR, profileSaveNotice(form.saveError, vm.hasPendingChanges(form), form.showSavedMessage))
    }

    // ----- Where the bar and a message sit

    @Test
    fun theSaveBarSitsAboveTheDockOrDirectlyAboveTheKeyboard() {
        assertEquals(192.dp, profileSaveBarBottom(imeBottom = 0.dp, dockInset = 192.dp))
        // The keyboard is up, taller than the dock (which is hidden then): never both
        assertEquals(0.dp, profileSaveBarBottom(imeBottom = 300.dp, dockInset = 192.dp))
        // Pushed over another screen there is no dock
        assertEquals(0.dp, profileSaveBarBottom(imeBottom = 0.dp, dockInset = 0.dp))
    }

    // Review D4: chosen from whether the keyboard was up, the space under the bar went from the dock to nothing in
    // one frame while the keyboard was still at the bottom. From its height, the bar stays where the dock was until
    // the keyboard reaches it, then rides on it
    @Test
    fun theSaveBarRidesTheKeyboardAsItSlidesWithoutAJump() {
        val dock = 192.dp
        var before = dock
        for (ime in 0..320 step 8) {
            // The screen's area ends at the keyboard, so the bar's height above the screen's bottom is the two together
            val aboveScreenBottom = ime.dp + profileSaveBarBottom(imeBottom = ime.dp, dockInset = dock)
            assertEquals(maxOf(dock, ime.dp), aboveScreenBottom)
            assertTrue("a jump at $ime dp", aboveScreenBottom - before <= 8.dp)
            before = aboveScreenBottom
        }
        assertEquals(150.dp, profileSaveBarBottom(imeBottom = 42.dp, dockInset = dock))
        // The form's end follows the bar the same way
        assertEquals(150.dp + 60.dp, profileFormBottomInset(profileSaveBarBottom(imeBottom = 42.dp, dockInset = dock), saveBarHeight = 76.dp))
    }

    // ----- Pinned only while the form keeps a usable height (review D3)

    @Test
    fun saveIsPinnedWhileTheFormKeepsAUsableHeight() {
        // A phone upright on the Profile tab: the dock's 192 dp and a 76 dp bar leave plenty
        assertTrue(profileSaveBarPinned(areaHeight = 720.dp, saveBarBottom = 192.dp, saveBarHeight = 76.dp))
        // The keyboard up: the area ends at it, the dock is gone
        assertTrue(profileSaveBarPinned(areaHeight = 420.dp, saveBarBottom = 0.dp, saveBarHeight = 76.dp))
    }

    // In landscape the bar and the dock left about 48 dp of form
    @Test
    fun inLandscapeOrSplitScreenSaveGoesToTheEndOfTheForm() {
        assertEquals(200.dp, ProfileFormMinHeight)
        assertFalse(profileSaveBarPinned(areaHeight = 300.dp, saveBarBottom = 192.dp, saveBarHeight = 76.dp))
        // 200 dp of form is enough; a dp less is not
        assertTrue(profileSaveBarPinned(areaHeight = 452.dp, saveBarBottom = 192.dp, saveBarHeight = 76.dp))
        assertFalse(profileSaveBarPinned(areaHeight = 451.dp, saveBarBottom = 192.dp, saveBarHeight = 76.dp))
        // A notice line makes the bar taller, and the form shorter
        assertFalse(profileSaveBarPinned(areaHeight = 452.dp, saveBarBottom = 192.dp, saveBarHeight = 104.dp))
    }

    // Before the bar is measured it counts as one button tall, so the first frame decides as the next will
    @Test
    fun beforeTheBarIsMeasuredItCountsAsOneButtonTall() {
        assertEquals(76.dp, ProfileSaveBarLeastHeight)
        assertEquals(
            profileSaveBarPinned(areaHeight = 300.dp, saveBarBottom = 192.dp, saveBarHeight = 76.dp),
            profileSaveBarPinned(areaHeight = 300.dp, saveBarBottom = 192.dp, saveBarHeight = 0.dp)
        )
        assertEquals(
            profileSaveBarPinned(areaHeight = 720.dp, saveBarBottom = 192.dp, saveBarHeight = 76.dp),
            profileSaveBarPinned(areaHeight = 720.dp, saveBarBottom = 192.dp, saveBarHeight = 0.dp)
        )
    }

    // Everything under the bar's 16 dp fade is the bar's: the form scrolls only above it
    @Test
    fun theFormEndsAtTheSaveBar() {
        // On the tab: the dock, then the bar (76 dp with its fade)
        assertEquals(192.dp + 60.dp, profileFormBottomInset(saveBarBottom = 192.dp, saveBarHeight = 76.dp))
        // Above the keyboard there is only the bar; taller with its notice line
        assertEquals(60.dp, profileFormBottomInset(saveBarBottom = 0.dp, saveBarHeight = 76.dp))
        assertEquals(88.dp, profileFormBottomInset(saveBarBottom = 0.dp, saveBarHeight = 104.dp))
        // Before the bar has been measured, never a negative inset
        assertEquals(0.dp, profileFormBottomInset(saveBarBottom = 0.dp, saveBarHeight = 0.dp))
        assertEquals(176.dp, profileFormBottomInset(saveBarBottom = 192.dp, saveBarHeight = 0.dp))
    }

    @Test
    fun aMessageSitsAboveABarPinnedOverTheDock() {
        assertEquals(
            192.dp + 76.dp,
            messageBottomInset(imeVisible = false, isTabRoot = true, dockInset = 192.dp, navBarBottom = 24.dp, pinnedBar = 76.dp, pinnedBarRidesKeyboard = true)
        )
    }

    // Food Detail's bar is covered by the keyboard; Profile's moves up with it
    @Test
    fun aMessageStaysAboveABarThatMovesUpWithTheKeyboard() {
        assertEquals(
            76.dp,
            messageBottomInset(imeVisible = true, isTabRoot = true, dockInset = 192.dp, navBarBottom = 24.dp, pinnedBar = 76.dp, pinnedBarRidesKeyboard = true)
        )
        assertEquals(
            16.dp,
            messageBottomInset(imeVisible = true, isTabRoot = false, dockInset = 0.dp, navBarBottom = 24.dp, pinnedBar = 76.dp, pinnedBarRidesKeyboard = false)
        )
        // Not yet measured: as with no bar
        assertEquals(
            16.dp,
            messageBottomInset(imeVisible = true, isTabRoot = true, dockInset = 192.dp, navBarBottom = 24.dp, pinnedBar = 0.dp, pinnedBarRidesKeyboard = true)
        )
    }

    @Test
    fun theScaffoldKnowsWhichPinnedBarMovesUpWithTheKeyboard() {
        val chrome = ScaffoldChrome()
        val profile = Any()
        val foodDetail = Any()

        chrome.setPinnedBottomBar(profile, "profile-entry", 76.dp, ridesKeyboard = true)
        chrome.setPinnedBottomBar(foodDetail, "detail-entry", 76.dp)

        assertTrue(chrome.pinnedBottomBarRidesKeyboardFor("profile-entry"))
        assertFalse(chrome.pinnedBottomBarRidesKeyboardFor("detail-entry"))
        assertFalse(chrome.pinnedBottomBarRidesKeyboardFor("search-entry"))
    }

    // ----- The screen

    private fun source(path: String): String =
        listOf(File("src/main/java/com/macrobase/app/$path"), File("app/src/main/java/com/macrobase/app/$path"))
            .first { it.isFile }.readText().replace("\r\n", "\n")

    @Test
    fun theLinksComeBeforeTheFormWithTheirWordsAndPlaces() {
        val screen = source("feature/preferences/PreferencesScreen.kt")
        val form = screen.indexOf("ProfileSection(title = \"Personal information\")")
        val links = listOf(
            "title = \"Weight tracker\"" to "onClick = onOpenWeight",
            "title = \"Water tracker\"" to "onClick = onOpenWater",
            "title = \"Rank\"" to "onClick = onOpenRank",
            "title = \"Data & backup\"" to "onClick = onNavigateToImportExport"
        )

        assertTrue(form > 0)
        for ((title, destination) in links) {
            val at = screen.indexOf(title)
            assertTrue(title, at in 1 until form)
            assertEquals("$title is there once", at, screen.lastIndexOf(title))
            assertTrue(title, screen.indexOf(destination, at) in at until form)
        }
        assertTrue(screen.contains("subtitle = \"Log your weight and see the trend\""))
        assertTrue(screen.contains("subtitle = \"Log water and see each day's total\""))
        assertTrue(screen.contains("subtitle = \"Your rank and lifestyle score\""))
        // How old the last backup is, once that has been read
        assertTrue(screen.contains("lastBackupText("))
        // Not a link to a screen: it stays under "More", after the form
        assertTrue(screen.indexOf("title = \"Home screen widget\"") > screen.indexOf("ProfileSection(title = \"Hydration target\")"))
    }

    @Test
    fun saveIsPinnedOutsideTheScrollingFormAndReportsItsBar() {
        val screen = source("feature/preferences/PreferencesScreen.kt")
        val bar = source("feature/preferences/ProfileSaveBar.kt")

        // One Save button, in the bar, with the rule it had
        assertFalse(screen.contains("MbButton("))
        assertEquals(1, Regex("""text = "Save preferences and goals"""").findAll(bar).count())
        assertTrue(screen.contains("saveEnabled = form.isLoaded && !form.isSaving && check.isValid,"))
        assertTrue(screen.contains("onSave = { viewModel.save() },"))
        // One bar, drawn in one of two places
        assertEquals(1, Regex("""ProfileSaveBar\(""").findAll(screen).count())
        assertTrue(screen.contains("val savePinned = profileSaveBarPinned(areaHeight = maxHeight, saveBarBottom = saveBarBottom, saveBarHeight = saveBarHeight)"))
        // Pinned: after the scrolling column has closed, at the bottom of the box around both
        val pinned = screen.indexOf("if (savePinned) saveBar(true, Modifier.align(Alignment.BottomCenter))")
        assertTrue(pinned > screen.indexOf("Spacer(modifier = Modifier.height(ProfileSaveBarFade))"))
        // On a short window: at the end of the form, where Save was before it was pinned, before "More"
        val inForm = screen.indexOf("if (!savePinned) saveBar(false, Modifier)")
        assertTrue(inForm in screen.indexOf("ProfileSection(title = \"Hydration target\")") until screen.indexOf("ProfileSection(title = \"More\")"))
        // The form's scroll area ends at a pinned bar, so a focused field is never brought into view behind it
        assertTrue(
            Regex("""\.padding\(bottom = if \(savePinned\) profileFormBottomInset\(saveBarBottom, saveBarHeight\) else 0\.dp\)\s+\.verticalScroll\(scrollState\)""")
                .containsMatchIn(screen)
        )
        assertTrue(screen.contains(".imePadding()"))
        // Only a pinned bar is reported to the scaffold: in the form it scrolls away
        assertTrue(screen.contains("if (savePinned) ReportPinnedBottomBar(saveBarHeight, ridesKeyboard = true)"))
        assertEquals(1, Regex("""ReportPinnedBottomBar\(""").findAll(screen).count())
        // Review D4: from the keyboard's height, not from whether it is up
        assertTrue(screen.contains("val saveBarBottom = profileSaveBarBottom(imeBottom, LocalDockInset.current)"))
        assertFalse(screen.contains("getBottom(density) > 0"))
        assertTrue(screen.contains("profileSaveNotice(form.saveError, viewModel.hasPendingChanges(form), form.showSavedMessage)"))
    }

    // Decided: nothing reads the time zone for dates, so Profile no longer shows it. The stored
    // value stays, goes into backups and comes back from them
    @Test
    fun profileHasNoTimeZoneField() {
        val screen = source("feature/preferences/PreferencesScreen.kt")

        assertFalse(screen.contains("label = \"Time zone\""))
        assertFalse(screen.contains("onTimeZoneChanged"))
        assertFalse(screen.contains("TIME_ZONE"))
        assertFalse(screen.contains("form.timeZone"))
    }

    // A save writes the profile over what is stored, so the time zone it no longer shows is kept, never emptied
    @Test
    fun aSaveKeepsTheStoredTimeZone() {
        val prefs = Prefs(UserPreferences(firstName = "Asha", timeZone = "Asia/Kolkata", currentWeightKg = 72.5, targetWeightKg = 70.0, heightCm = 172.0))
        val vm = viewModel(prefs)

        vm.onFirstNameChanged("Ash")
        vm.onFieldChanged(PreferenceField.WEIGHT, "71")
        vm.save()

        assertEquals("Ash", prefs.flow.value.firstName)
        assertEquals(71.0, prefs.flow.value.currentWeightKg!!, 0.0)
        assertEquals("Asia/Kolkata", prefs.flow.value.timeZone)
    }

    // The stored preference keeps the value, and a backup carries it out and back in: the real
    // archive is written and read again, through the backup's own serializer
    @Test
    fun theStoredTimeZoneStillGoesIntoBackupsAndComesBack() {
        val repository = source("data/repository/PreferencesRepositoryImpl.kt")
        assertTrue(repository.contains("val TIME_ZONE = stringPreferencesKey(\"time_zone\")"))
        assertTrue(repository.contains("prefs[Keys.TIME_ZONE] = preferences.timeZone"))

        val exported = MacroBaseBackupData(
            manifest = BackupManifestDto(exportedAt = "2026-12-12T08:00:00Z", timeZone = "UTC", counts = BackupRecordCountsDto()),
            preferences = UserPreferencesBackupDto("Asha", "Rao", "Asia/Kolkata", "METRIC", 165.0, 72.5, 65.0, 3000.0)
        )
        val archive = ByteArrayOutputStream().also { BackupArchiveManager.createBackupArchive(exported, it) }.toByteArray()
        val imported = BackupArchiveManager.extractAndValidateBackup(ByteArrayInputStream(archive))

        assertTrue(imported.errorMessage, imported.isValid)
        // Not the "UTC" a backup without the value reads as
        assertEquals("Asia/Kolkata", imported.backupData!!.preferences!!.timeZone)
    }
}
