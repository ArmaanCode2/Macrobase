package com.macrobase.app.data.repository

import com.macrobase.app.data.portability.BackupJsonSerializer
import androidx.room.withTransaction
import com.macrobase.app.core.config.PortabilityConfig
import com.macrobase.app.data.database.UserDatabase
import com.macrobase.app.data.database.entity.CustomFoodEntity
import com.macrobase.app.data.database.entity.DiaryEntryEntity
import com.macrobase.app.data.database.entity.RecipeEntity
import com.macrobase.app.data.database.entity.WaterLogEntity
import com.macrobase.app.data.database.entity.WeightEntryEntity
import com.macrobase.app.data.portability.BackupArchiveManager
import com.macrobase.app.data.portability.BackupDays
import com.macrobase.app.data.portability.withoutRepeatedRecords
import com.macrobase.app.core.util.briefErrorText
import com.macrobase.app.data.portability.storedCreatedAt
import com.macrobase.app.domain.model.BackupCompatibilityDto
import com.macrobase.app.domain.model.BackupManifestDto
import com.macrobase.app.domain.model.BackupRecordCountsDto
import com.macrobase.app.domain.model.BackupValidationResult
import com.macrobase.app.domain.model.CustomFoodBackupDto
import com.macrobase.app.domain.model.DiaryEntryBackupDto
import com.macrobase.app.domain.model.ImportMode
import com.macrobase.app.domain.model.ImportResult
import com.macrobase.app.domain.model.LeftOutBackupRecord
import com.macrobase.app.domain.model.MacroBaseBackupData
import com.macrobase.app.domain.model.Recipe
import com.macrobase.app.domain.model.RecipeBackupDto
import com.macrobase.app.domain.model.UnitSystem
import com.macrobase.app.domain.model.UserPreferences
import com.macrobase.app.domain.model.UserPreferencesBackupDto
import com.macrobase.app.domain.model.WaterLogBackupDto
import com.macrobase.app.domain.model.WeightEntryBackupDto
import com.macrobase.app.domain.model.leftOutRecordsText
import com.macrobase.app.domain.repository.GoalsRepository
import com.macrobase.app.domain.repository.PortabilityRepository
import com.macrobase.app.domain.repository.PreferencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.util.TimeZone

class PortabilityRepositoryImpl(
    private val userDatabase: UserDatabase,
    private val goalsRepository: GoalsRepository,
    private val preferencesRepository: PreferencesRepository,
    /** The staged foods; an Overwrite empties it (audit of 13 Dec, BUG-003). Null leaves no basket to clear. */
    private val basketRepository: com.macrobase.app.domain.repository.basket.BasketRepository? = null,
    /** Called once after a successful import; the app refreshes its home-screen widget (BUG-048). */
    private val onUserDataChanged: () -> Unit = {}
) : PortabilityRepository {

    override suspend fun exportAllUserData(): MacroBaseBackupData = withContext(Dispatchers.IO) {
        // A stored day LocalDate cannot hold (imported by an earlier build: milliseconds written as a
        // day) made every export fail. Such a row is left out and counted (audit of 13 Dec, BUG-007);
        // every other day goes out with its own dateString, which a restore always accepts
        val leftOut = mutableListOf<LeftOutBackupRecord>()
        fun <T> writable(file: String, rows: List<T>, day: (T) -> Long): List<T> = rows.filterIndexed { index, row ->
            BackupDays.isDate(day(row)).also { if (!it) leftOut += LeftOutBackupRecord(file, index + 1, datedOutsideRange = false) }
        }
        val diaryEntities = writable(PortabilityConfig.FILE_DIARY, userDatabase.diaryDao().getAllEntries()) { it.dateEpochDay }
        val customFoodEntities = userDatabase.customFoodDao().getAllCustomFoods()
        val recipeEntities = userDatabase.recipeDao().getAllRecipes()
        val weightEntities = writable(PortabilityConfig.FILE_WEIGHT, userDatabase.weightDao().getAllWeightEntriesList()) { it.dateEpochDay }
        val waterEntities = writable(PortabilityConfig.FILE_WATER, userDatabase.waterDao().getAllWaterLogsList()) { it.dateEpochDay }
        val currentPrefs = preferencesRepository.getPreferencesForBackup()

        val customFoodsByRowId = customFoodEntities.associateBy { it.id }
        // Write the uuid only when the row is still the logged food: entries mis-linked by
        // earlier restores must not be exported as authoritative links (import then falls back
        // to name matching).
        fun customFoodUuidFor(e: DiaryEntryEntity): String? =
            FoodRepositoryImpl.customRowIdOrNull(e.foodId)
                ?.let { customFoodsByRowId[it] }
                ?.takeIf { it.name.trim().equals(e.foodName.trim(), ignoreCase = true) }
                ?.uuid
        val recipesByRowId = recipeEntities.associateBy { it.id }
        fun recipeUuidFor(e: DiaryEntryEntity): String? =
            Recipe.rowIdOrNull(e.foodId)
                ?.let { recipesByRowId[it] }
                ?.takeIf { it.name.trim().equals(e.foodName.trim(), ignoreCase = true) }
                ?.uuid
        val diaryDtos = diaryEntities.map { e ->
            DiaryEntryBackupDto(
                uuid = e.uuid,
                dateEpochDay = e.dateEpochDay,
                dateString = LocalDate.ofEpochDay(e.dateEpochDay).toString(),
                mealType = e.mealType,
                foodId = e.foodId,
                foodName = e.foodName,
                userQuantity = e.userQuantity,
                servingDescription = e.servingDescription,
                gramWeight = e.gramWeight,
                loggedCalories = e.loggedCalories,
                loggedProtein = e.loggedProtein,
                loggedCarbs = e.loggedCarbs,
                loggedFat = e.loggedFat,
                createdAt = e.createdAt,
                loggedFiber = e.loggedFiber,
                loggedSugar = e.loggedSugar,
                loggedSodium = e.loggedSodium,
                loggedSaturatedFat = e.loggedSaturatedFat,
                loggedTransFat = e.loggedTransFat,
                loggedCholesterol = e.loggedCholesterol,
                loggedPotassium = e.loggedPotassium,
                loggedCalcium = e.loggedCalcium,
                loggedIron = e.loggedIron,
                customFoodUuid = customFoodUuidFor(e),
                recipeUuid = recipeUuidFor(e)
            )
        }

        val customFoodDtos = customFoodEntities.map { f ->
            CustomFoodBackupDto(
                uuid = f.uuid,
                name = f.name,
                brand = f.brand,
                servingSize = f.servingSize,
                servingUnit = f.servingUnit,
                customUnitName = f.customUnitName,
                calories = f.calories,
                proteinGrams = f.proteinGrams,
                carbsGrams = f.carbsGrams,
                fatGrams = f.fatGrams,
                fiberGrams = f.fiberGrams,
                sugarGrams = f.sugarGrams,
                sodiumMg = f.sodiumMg,
                potassiumMg = f.potassiumMg,
                calciumMg = f.calciumMg,
                ironMg = f.ironMg,
                createdAt = f.createdAt,
                saturatedFatGrams = f.saturatedFatGrams,
                barcode = f.barcode
            )
        }

        val recipeDtos = recipeEntities.map { r ->
            RecipeBackupDto(
                uuid = r.uuid,
                name = r.name,
                servingsProduced = r.servingsProduced,
                ingredientsJson = r.ingredientsJson,
                caloriesPerServing = r.caloriesPerServing,
                proteinPerServing = r.proteinPerServing,
                carbsPerServing = r.carbsPerServing,
                fatPerServing = r.fatPerServing,
                createdAt = r.createdAt,
                cookedWeightGrams = r.cookedWeightGrams
            )
        }

        val weightDtos = weightEntities.map { w ->
            WeightEntryBackupDto(
                dateEpochDay = w.dateEpochDay,
                dateString = LocalDate.ofEpochDay(w.dateEpochDay).toString(),
                weightKg = w.weightKg,
                note = w.note,
                createdAt = w.createdAt
            )
        }

        val waterDtos = waterEntities.map { w ->
            WaterLogBackupDto(
                dateEpochDay = w.dateEpochDay,
                dateString = LocalDate.ofEpochDay(w.dateEpochDay).toString(),
                amountMl = w.amountMl,
                timestamp = w.timestamp
            )
        }

        // Targets plus strategy, any scheduled change and the strategy history (BUG-016)
        val goalDto = goalsRepository.exportGoalBackup()

        val prefsDto = UserPreferencesBackupDto(
            firstName = currentPrefs.firstName,
            lastName = currentPrefs.lastName,
            timeZone = currentPrefs.timeZone,
            unitSystem = currentPrefs.unitSystem.name,
            heightCm = currentPrefs.heightCm,
            currentWeightKg = currentPrefs.currentWeightKg,
            targetWeightKg = currentPrefs.targetWeightKg,
            dailyWaterGoalMl = currentPrefs.dailyWaterGoalMl,
            finishedDays = preferencesRepository.getFinishedDaysForBackup().sorted().map { it.toString() },
            // Format 1.6.0 (audit of 13 Dec, BUG-004)
            statsFinishedDaysOnly = preferencesRepository.getStatsFinishedDaysOnlyForBackup()
        )

        val manifest = BackupManifestDto(
            format = PortabilityConfig.BACKUP_FORMAT_NAME,
            backupVersion = PortabilityConfig.BACKUP_FORMAT_VERSION,
            appVersion = PortabilityConfig.CURRENT_APP_VERSION,
            schemaVersion = PortabilityConfig.DATABASE_SCHEMA_VERSION,
            exportedAt = Instant.now().toString(),
            timeZone = TimeZone.getDefault().id,
            deviceInfo = "Android",
            counts = BackupRecordCountsDto(
                diaryEntries = diaryDtos.size,
                customFoods = customFoodDtos.size,
                recipes = recipeDtos.size,
                weightEntries = weightDtos.size,
                waterEntries = waterDtos.size,
                goals = 1,
                preferences = 1
            )
        )

        MacroBaseBackupData(
            manifest = manifest,
            diaryEntries = diaryDtos,
            customFoods = customFoodDtos,
            recipes = recipeDtos,
            weightEntries = weightDtos,
            waterEntries = waterDtos,
            goals = goalDto,
            preferences = prefsDto,
            leftOut = leftOut
        )
    }

    override suspend fun writeBackupArchive(outputStream: OutputStream) {
        writeBackupArchiveCountingLeftOut(outputStream)
    }

    // How many stored records the archive left out, for the export's message (audit of 13 Dec, BUG-007)
    override suspend fun writeBackupArchiveCountingLeftOut(outputStream: OutputStream): Int = withContext(Dispatchers.IO) {
        val data = exportAllUserData()
        BackupArchiveManager.createBackupArchive(data, outputStream)
        data.leftOut.size
    }

    override suspend fun validateBackupArchive(inputStream: InputStream): BackupValidationResult = withContext(Dispatchers.IO) {
        BackupArchiveManager.extractAndValidateBackup(inputStream)
    }

    // Not tied to the screen: Room commits a running transaction even when its caller is cancelled,
    // so leaving mid-restore would otherwise keep the records and skip the goals and profile (BUG-010)
    override suspend fun importUserData(backupData: MacroBaseBackupData, mode: ImportMode): ImportResult = withContext(Dispatchers.IO + NonCancellable) {
        // A record on a day that does not restore would break every later export. It is left out
        // before anything is written, whatever built the records, counted as skipped and named in
        // the result; one such record used to refuse the whole restore (audit of 13 Dec, BUG-007)
        val dated = BackupDays.withRestorableDays(backupData)
        val leftOutNote = leftOutRecordsText(dated.leftOut)?.let { " $it" } ?: ""
        // One of each record: a copy in the same file counted twice and replaced the other,
        // whatever its createdAt. Copies left out count as skipped (audit of 13 Dec, BUG-012)
        val (records, repeated) = withoutRepeatedRecords(dated)
        val result = try {
            var imported = 0
            var skipped = repeated + dated.leftOut.size
            var updated = 0
            var conflicts = 0

            if (mode == ImportMode.OVERWRITE) {
                // Execute destructive overwrite in transaction
                userDatabase.withTransaction {
                    userDatabase.diaryDao().clearAllEntries()
                    userDatabase.customFoodDao().clearAllCustomFoods()
                    userDatabase.recipeDao().clearAllRecipes()
                    userDatabase.weightDao().clearAllWeightEntries()
                    userDatabase.waterDao().clearAllWaterLogs()

                    // Insert Custom Foods
                    val customEntities = records.customFoods.map { it.toEntity() }
                    userDatabase.customFoodDao().insertCustomFoods(customEntities)
                    imported += customEntities.size

                    // Insert Recipes
                    val recipeEntities = records.recipes.map { it.toEntity() }
                    userDatabase.recipeDao().insertRecipes(recipeEntities)
                    imported += recipeEntities.size

                    // Insert Diary Entries, pointing custom-food and recipe entries at the restored rows
                    val resolveFoodId = foodIdResolver()
                    val diaryEntities = records.diaryEntries.map { it.toEntity(resolveFoodId(it)) }
                    userDatabase.diaryDao().insertEntries(diaryEntities)
                    imported += diaryEntities.size

                    // Insert Weight Entries
                    val weightEntities = records.weightEntries.map { it.toEntity() }
                    userDatabase.weightDao().insertWeightEntries(weightEntities)
                    imported += weightEntities.size

                    // Insert Water Logs
                    val waterEntities = records.waterEntries.map { it.toEntity() }
                    userDatabase.waterDao().insertWaterLogs(waterEntities)
                    imported += waterEntities.size
                }

                // The staged foods name custom foods and recipes by the row ids just replaced: one
                // logged now would point at nothing, or at another food that took its id. Emptied
                // as soon as the transaction has committed, whatever the settings do next, and saved
                // before going on; a restore that rolled back never gets here (audit of 13 Dec, BUG-003)
                val basketNote = emptyingBasket()

                // Restore Goals & Preferences as they were in the backup; a restore is not a
                // strategy change, so nothing is scheduled for tomorrow (BUG-016)
                val settingsNote = restoringSettings {
                    records.goals?.let { g ->
                        goalsRepository.restoreGoalBackup(g)
                        imported++
                    }
                    records.preferences?.let { p ->
                        // The backup's profile over an empty one, not over this phone's: a height or
                        // weight the backup does not have is none, not this phone's (audit of 13 Dec,
                        // BUG-004). Every backup format writes all three, null when not set
                        preferencesRepository.updatePreferences(p.toPreferences(UserPreferences()))
                        // The Stats switch as the backup had it; one from before format 1.6.0 says
                        // nothing of it, so this phone's stays as it is (audit of 13 Dec, BUG-004)
                        p.statsFinishedDaysOnly?.let { preferencesRepository.setStatsFinishedDaysOnly(it) }
                        imported++
                    }
                    // The backup's finished days in place of this phone's; a backup from before
                    // format 1.5.0 has none
                    preferencesRepository.restoreFinishedDays(finishedDaysOf(records), replace = true)
                }
                settleMoments()

                ImportResult(
                    isSuccess = true,
                    mode = ImportMode.OVERWRITE,
                    recordsImported = imported,
                    recordsSkipped = skipped,
                    recordsUpdated = 0,
                    conflictsResolved = 0,
                    message = "Successfully restored $imported records in Overwrite mode.$leftOutNote$basketNote$settingsNote"
                )
            } else {
                // MERGE Mode: Non-destructive resolution
                // A backup from before format 1.7.0 says nothing about a barcode or a cooked weight.
                // Taken as "none", it would differ from this phone's food and take the barcode away
                val saysNothingOfNewFields = BackupJsonSerializer.isFormatBefore(records.manifest.backupVersion, "1.7.0")
                userDatabase.withTransaction {
                    // 1. Merge Custom Foods
                    val existingCustomFoods = userDatabase.customFoodDao().getAllCustomFoods().associateBy { it.uuid }
                    val toInsertFoods = mutableListOf<CustomFoodEntity>()
                    for (read in records.customFoods) {
                        val existing = existingCustomFoods[read.uuid]
                        val dto = if (saysNothingOfNewFields) read.copy(barcode = existing?.barcode) else read
                        if (existing == null) {
                            toInsertFoods.add(dto.toEntity())
                            imported++
                        } else {
                            if (existing.isIdenticalTo(dto)) {
                                skipped++
                            } else if (dto.createdAt >= existing.createdAt) {
                                toInsertFoods.add(dto.toEntity(existingId = existing.id))
                                updated++
                                conflicts++
                            } else {
                                skipped++
                                conflicts++
                            }
                        }
                    }
                    if (toInsertFoods.isNotEmpty()) {
                        userDatabase.customFoodDao().insertCustomFoods(toInsertFoods)
                    }

                    // 2. Merge Recipes
                    val existingRecipes = userDatabase.recipeDao().getAllRecipes().associateBy { it.uuid }
                    val toInsertRecipes = mutableListOf<RecipeEntity>()
                    for (read in records.recipes) {
                        val existing = existingRecipes[read.uuid]
                        val dto = if (saysNothingOfNewFields) read.copy(cookedWeightGrams = existing?.cookedWeightGrams) else read
                        if (existing == null) {
                            toInsertRecipes.add(dto.toEntity())
                            imported++
                        } else {
                            if (existing.isIdenticalTo(dto)) {
                                skipped++
                            } else if (dto.createdAt >= existing.createdAt) {
                                toInsertRecipes.add(dto.toEntity(existingId = existing.id))
                                updated++
                                conflicts++
                            } else {
                                skipped++
                                conflicts++
                            }
                        }
                    }
                    if (toInsertRecipes.isNotEmpty()) {
                        userDatabase.recipeDao().insertRecipes(toInsertRecipes)
                    }

                    // 3. Merge Diary Entries
                    val existingDiaryEntries = userDatabase.diaryDao().getAllEntries().associateBy { it.uuid }
                    val toInsertDiary = mutableListOf<DiaryEntryEntity>()
                    val resolveFoodId = foodIdResolver()
                    for (dto in records.diaryEntries) {
                        if (!existingDiaryEntries.containsKey(dto.uuid)) {
                            toInsertDiary.add(dto.toEntity(resolveFoodId(dto)))
                            imported++
                        } else {
                            skipped++
                        }
                    }
                    if (toInsertDiary.isNotEmpty()) {
                        userDatabase.diaryDao().insertEntries(toInsertDiary)
                    }

                    // 4. Merge Weight Entries (1 entry per date)
                    val existingWeights = userDatabase.weightDao().getAllWeightEntriesList().associateBy { it.dateEpochDay }
                    val toInsertWeights = mutableListOf<WeightEntryEntity>()
                    for (dto in records.weightEntries) {
                        val existing = existingWeights[dto.dateEpochDay]
                        if (existing == null) {
                            toInsertWeights.add(dto.toEntity())
                            imported++
                        } else {
                            if (existing.weightKg == dto.weightKg && existing.note == dto.note) {
                                skipped++
                            } else if (dto.createdAt >= existing.createdAt) {
                                toInsertWeights.add(dto.toEntity(existingId = existing.id))
                                updated++
                                conflicts++
                            } else {
                                skipped++
                                conflicts++
                            }
                        }
                    }
                    if (toInsertWeights.isNotEmpty()) {
                        userDatabase.weightDao().insertWeightEntries(toInsertWeights)
                    }

                    // 5. Merge Water Logs. A log is its day and time: editing one keeps its time, so
                    // a backup's older amount is the same log, and this phone's amount stays (BUG-047)
                    val existingWater = userDatabase.waterDao().getAllWaterLogsList()
                        .associate { (it.dateEpochDay to it.timestamp) to it.amountMl }
                    val toInsertWater = mutableListOf<WaterLogEntity>()
                    for (dto in records.waterEntries) {
                        val phoneAmount = existingWater[dto.dateEpochDay to dto.timestamp]
                        if (phoneAmount == null) {
                            toInsertWater.add(dto.toEntity())
                            imported++
                        } else {
                            skipped++
                            if (phoneAmount != dto.amountMl) conflicts++
                        }
                    }
                    if (toInsertWater.isNotEmpty()) {
                        userDatabase.waterDao().insertWaterLogs(toInsertWater)
                    }
                }

                // Merge keeps this phone's goals and profile. A backup only fills them on a phone
                // where none were saved yet, such as a fresh install (BUG-016). Past days are
                // different: the imported ones keep the goals they had, or they would leave the
                // rank and be judged against a goal they never had (BUG-011).
                var keptGoals = false
                var keptProfile = false
                val settingsNote = restoringSettings {
                    records.goals?.let { g ->
                        if (goalsRepository.hasSavedGoals()) {
                            keptGoals = true
                            skipped++
                            goalsRepository.mergeGoalHistory(g)
                        } else {
                            goalsRepository.restoreGoalBackup(g)
                            imported++
                        }
                    }
                    records.preferences?.let { p ->
                        if (preferencesRepository.hasSavedPreferences()) {
                            keptProfile = true
                            skipped++
                        } else {
                            preferencesRepository.updatePreferences(p.toPreferences(preferencesRepository.getPreferences()))
                            // With the profile it fills, never over a kept one, and never over a switch
                            // this phone has: the switch alone is not a saved profile (audit of 13 Dec, BUG-004)
                            p.statsFinishedDaysOnly?.let { if (!phoneHasStatsSwitch()) preferencesRepository.setStatsFinishedDaysOnly(it) }
                            imported++
                        }
                    }
                    // Finished days are days, not profile: the backup's join this phone's even
                    // when the profile is kept
                    val finishedDays = finishedDaysOf(records)
                    if (finishedDays.isNotEmpty()) preferencesRepository.restoreFinishedDays(finishedDays, replace = false)
                }
                settleMoments()

                val kept = when {
                    keptGoals && keptProfile -> "goals and profile were"
                    keptGoals -> "goals were"
                    keptProfile -> "profile was"
                    else -> null
                }
                val keptNote = kept?.let { " Your current $it kept; restore with Overwrite to use the backup's." } ?: ""
                ImportResult(
                    isSuccess = true,
                    mode = ImportMode.MERGE,
                    recordsImported = imported,
                    recordsSkipped = skipped,
                    recordsUpdated = updated,
                    conflictsResolved = conflicts,
                    // Records both sides hold where this phone's version was kept (BUG-047): of the
                    // conflicts, those the backup's newer copy did not win, which "updated" counts
                    message = "Merge complete: $imported imported, $updated updated, $skipped skipped." +
                        (if (conflicts > updated) " ${conflicts - updated} kept this phone's version." else "") + "$keptNote$leftOutNote$settingsNote"
                )
            }
        } catch (e: OutOfMemoryError) {
            // Settings are written last and report their own failure, so this is the database step,
            // which a transaction rolls back
            ImportResult(isSuccess = false, mode = mode, errorMessage = PortabilityConfig.BACKUP_TOO_LARGE_FOR_DEVICE_MESSAGE)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            ImportResult(
                isSuccess = false,
                mode = mode,
                errorMessage = "Import failed transactionally: ${briefErrorText(e, "Database error")}"
            )
        }
        // After the transaction and the settings: a Merge that adds today's food changes the
        // widget's totals even when it leaves the goals alone (BUG-048)
        if (result.isSuccess) onUserDataChanged()
        result
    }

    /**
     * The records are this phone's now, so neither the rank nor today's target is news. Whether or not
     * the goals and the profile could be written, and never a reason to call the restore half done: it
     * only keeps two small moments quiet.
     */
    private suspend fun settleMoments() {
        try {
            preferencesRepository.settleMomentsAfterRestore()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("PortabilityRepository", "The moments after a restore were not kept quiet: ${e.message}")
        } catch (e: OutOfMemoryError) {
            // The records are already committed, so this must not be reported as a failed restore
            android.util.Log.w("PortabilityRepository", "No memory left to keep the moments after a restore quiet")
        }
    }

    /**
     * Goals and profile live outside the database, so they are written after its transaction has
     * committed. If writing them fails, the records are still restored: say exactly that instead
     * of reporting the whole import as failed. Returns a note for the result message.
     */
    private suspend fun restoringSettings(block: suspend () -> Unit): String = try {
        block()
        ""
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        " Your records were restored, but your goals and profile could not be saved (${briefErrorText(e, "storage error")})."
    } catch (e: OutOfMemoryError) {
        // The records are already committed, so this must not be reported as a failed restore
        " Your records were restored, but your goals and profile could not be saved (out of memory)."
    }

    /**
     * Empties the basket and returns once that is saved, so a process ended right after the restore
     * cannot bring the old basket back at the next start (audit of 13 Dec, BUG-003). The records are
     * committed by now, so a failure is a note in the result, never a failed restore; the basket's
     * commit still logs no stale custom food or recipe.
     */
    private suspend fun emptyingBasket(): String = try {
        basketRepository?.clearBasketDurably()
        ""
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        " Your basket could not be emptied (${briefErrorText(e, "storage error")}): check it before logging."
    }

    /** Whether this phone has the Stats switch stored; taken as yes when that cannot be read, so Merge writes nothing over it. */
    private suspend fun phoneHasStatsSwitch(): Boolean = try {
        preferencesRepository.hasStoredStatsFinishedDaysOnly()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (e: Exception) {
        true
    }

    // Helper Entity Converters

    /** The backup's finished days as dates; a damaged one is left out. */
    private fun finishedDaysOf(backupData: MacroBaseBackupData): Set<LocalDate> =
        backupData.preferences?.finishedDays.orEmpty().mapNotNull { text ->
            try {
                LocalDate.parse(text)
            } catch (e: DateTimeParseException) {
                null
            }
        }.toSet()

    /**
     * The backup's profile fields over [base], so settings a backup does not carry are [base]'s.
     * Overwrite passes an empty profile, so the backup's null height or weight stays null (audit of
     * 13 Dec, BUG-004); Merge passes this phone's, which it writes only when none was saved.
     * Saving null clears a stored value (BUG-028).
     */
    private fun UserPreferencesBackupDto.toPreferences(base: UserPreferences) = base.copy(
        firstName = firstName,
        lastName = lastName,
        timeZone = timeZone,
        unitSystem = try { UnitSystem.valueOf(unitSystem) } catch (e: Exception) { UnitSystem.METRIC },
        heightCm = heightCm ?: base.heightCm,
        currentWeightKg = currentWeightKg ?: base.currentWeightKg,
        targetWeightKg = targetWeightKg ?: base.targetWeightKg,
        dailyWaterGoalMl = dailyWaterGoalMl
    )

    private fun CustomFoodBackupDto.toEntity(existingId: Long = 0L) = CustomFoodEntity(
        id = existingId,
        uuid = uuid,
        name = name,
        brand = brand,
        servingSize = servingSize,
        servingUnit = servingUnit,
        customUnitName = customUnitName,
        calories = calories,
        proteinGrams = proteinGrams,
        carbsGrams = carbsGrams,
        fatGrams = fatGrams,
        saturatedFatGrams = saturatedFatGrams,
        fiberGrams = fiberGrams,
        sugarGrams = sugarGrams,
        sodiumMg = sodiumMg,
        potassiumMg = potassiumMg,
        calciumMg = calciumMg,
        ironMg = ironMg,
        barcode = barcode,
        createdAt = storedCreatedAt(createdAt, System.currentTimeMillis())
    )

    private fun RecipeBackupDto.toEntity(existingId: Long = 0L) = RecipeEntity(
        id = existingId,
        uuid = uuid,
        name = name,
        servingsProduced = servingsProduced,
        ingredientsJson = ingredientsJson,
        caloriesPerServing = caloriesPerServing,
        proteinPerServing = proteinPerServing,
        carbsPerServing = carbsPerServing,
        fatPerServing = fatPerServing,
        cookedWeightGrams = cookedWeightGrams,
        createdAt = storedCreatedAt(createdAt, System.currentTimeMillis())
    )

    private fun DiaryEntryBackupDto.toEntity(resolvedFoodId: Long = foodId) = DiaryEntryEntity(
        id = 0L,
        uuid = uuid,
        dateEpochDay = dateEpochDay,
        mealType = mealType,
        foodId = resolvedFoodId,
        foodName = foodName,
        userQuantity = userQuantity,
        servingDescription = servingDescription,
        gramWeight = gramWeight,
        loggedCalories = loggedCalories,
        loggedProtein = loggedProtein,
        loggedCarbs = loggedCarbs,
        loggedFat = loggedFat,
        // Null stays null: older backups lack these, and "unknown" must not become 0.0 (BUG-037)
        loggedFiber = loggedFiber,
        loggedSugar = loggedSugar,
        loggedSodium = loggedSodium,
        loggedSaturatedFat = loggedSaturatedFat,
        loggedTransFat = loggedTransFat,
        loggedCholesterol = loggedCholesterol,
        loggedPotassium = loggedPotassium,
        loggedCalcium = loggedCalcium,
        loggedIron = loggedIron,
        createdAt = storedCreatedAt(createdAt, System.currentTimeMillis())
    )

    /**
     * Restored custom foods and recipes get new Room row ids, so a diary entry's food id from
     * the backup is stale. Re-point it by the food's uuid; backups without one (custom foods
     * before format 1.1.0, or a link that no longer matched at export) fall back to a unique
     * name match. Call after custom foods and recipes are written.
     *
     * The backup's row id means nothing in this database, so an entry that cannot be matched
     * (food deleted before export, or two foods with the same name) is unlinked rather than
     * kept: it then always opens from its own snapshot, never as another food.
     * Catalog ids and older raw ids are kept.
     */
    private suspend fun foodIdResolver(): (DiaryEntryBackupDto) -> Long {
        val localFoods = userDatabase.customFoodDao().getAllCustomFoods()
        val foodRowIdByUuid = localFoods.associate { it.uuid to it.id }
        val foodsByName = localFoods.groupBy { it.name.trim().lowercase() }
        val localRecipes = userDatabase.recipeDao().getAllRecipes()
        val recipeRowIdByUuid = localRecipes.associate { it.uuid to it.id }
        val recipesByName = localRecipes.groupBy { it.name.trim().lowercase() }
        return { dto ->
            val name = dto.foodName.trim().lowercase()
            when {
                FoodRepositoryImpl.customRowIdOrNull(dto.foodId) != null -> {
                    val rowId = dto.customFoodUuid?.let { foodRowIdByUuid[it] }
                        ?: foodsByName[name]?.singleOrNull()?.id
                    rowId?.let { FoodRepositoryImpl.CUSTOM_FOOD_ID_OFFSET + it } ?: FoodRepositoryImpl.UNLINKED_CUSTOM_FOOD_ID
                }
                Recipe.rowIdOrNull(dto.foodId) != null -> {
                    val rowId = dto.recipeUuid?.let { recipeRowIdByUuid[it] }
                        ?: recipesByName[name]?.singleOrNull()?.id
                    rowId?.let { Recipe.FOOD_ID_OFFSET + it } ?: Recipe.UNLINKED_FOOD_ID
                }
                else -> dto.foodId
            }
        }
    }

    private fun WeightEntryBackupDto.toEntity(existingId: Long = 0L) = WeightEntryEntity(
        id = existingId,
        dateEpochDay = dateEpochDay,
        weightKg = weightKg,
        note = note,
        createdAt = storedCreatedAt(createdAt, System.currentTimeMillis())
    )

    private fun WaterLogBackupDto.toEntity() = WaterLogEntity(
        id = 0L,
        dateEpochDay = dateEpochDay,
        amountMl = amountMl,
        timestamp = timestamp
    )

    // Whole rows are compared, so every column that toEntity maps is compared: a field list
    // missed potassium, calcium and iron (BUG-051). A test checks that every column has a backup
    // field. createdAt is not content; it decides which side wins a conflict.
    private fun CustomFoodEntity.isIdenticalTo(dto: CustomFoodBackupDto): Boolean =
        this == dto.toEntity(existingId = id).copy(createdAt = createdAt)

    private fun RecipeEntity.isIdenticalTo(dto: RecipeBackupDto): Boolean =
        this == dto.toEntity(existingId = id).copy(createdAt = createdAt)
}
