package com.macrobase.app.core.config

/**
 * Portability, Backup Schema, Versioning, and Compatibility Constants.
 */
object PortabilityConfig {
    const val BACKUP_FORMAT_NAME = "MacroBaseBackup"
    // 1.1.0: diary entries carry fiber/sugar/sodium and the custom food and recipe uuids. Additive, so
    // apps reading 1.x still import it and older 1.0.0 backups still import here.
    // 1.2.0: goals.json also carries the fitness strategy, maintenance calories, a scheduled change
    // and the strategy history (BUG-016). Additive in the same way.
    // 1.3.0: diary entries also carry saturated fat, trans fat and cholesterol, and an unknown
    // secondary nutrient is written as null instead of 0.0 (BUG-037). Older backups wrote 0.0 for
    // "unknown", so their zeros are read back as unknown (BackupJsonSerializer.legacyZerosAsUnknown).
    // 1.4.0: custom foods also carry saturated fat (null when not stated). Additive: apps reading
    // 1.x ignore it, and older backups restore it as unknown.
    // 1.5.0: preferences.json also carries finishedDays, the days marked "Done logging". Additive:
    // apps reading 1.x ignore it, and older backups restore as no finished days.
    // 1.6.0: preferences.json also carries statsFinishedDaysOnly, the Stats "Finished days" switch.
    // Additive: apps reading 1.x ignore it; a restore from an older backup leaves this phone's switch.
    // 1.7.0: diary entries also carry potassium, calcium and iron, recipes their cooked weight and
    // custom foods their barcode, each null when not stated. Additive: apps reading 1.x ignore them.
    // An older backup says nothing about them, so a Merge keeps this phone's barcode and cooked weight.
    const val BACKUP_FORMAT_VERSION = "1.7.0"
    // The app that wrote the backup, shown on the import preview. Follows versionName in app/build.gradle.kts
    const val CURRENT_APP_VERSION = com.macrobase.app.BuildConfig.VERSION_NAME
    const val DATABASE_SCHEMA_VERSION = DatabaseConfig.USER_DATABASE_VERSION
    const val MIN_SUPPORTED_BACKUP_VERSION = "1.0.0"

    // The years a diary, weight or water record restores on without its dateString agreeing: the
    // app's date picker's (audit BUG-007; see BackupDays)
    const val FIRST_RESTORABLE_YEAR = 1900
    const val LAST_RESTORABLE_YEAR = 2100

    // A backup refused because of its size (BUG-047): over the limits, or more than this phone's memory
    const val BACKUP_OVER_LIMIT_MESSAGE = "This backup is larger than MacroBase can restore."
    const val BACKUP_TOO_LARGE_FOR_DEVICE_MESSAGE = "This backup is too large to open on this device."

    // An export that ran out of this phone's memory (BUG-049)
    const val BACKUP_TOO_LARGE_TO_EXPORT_MESSAGE = "Your data is too large to export on this device."

    const val BACKUP_ZIP_FILENAME_PREFIX = "MacroBase_Backup_"
    const val BACKUP_FILE_EXTENSION = ".zip"
    const val BACKUP_MIME_TYPE = "application/zip"

    // Structured JSON file names within the ZIP archive
    const val FILE_MANIFEST = "manifest.json"
    const val FILE_DIARY = "diary.json"
    const val FILE_CUSTOM_FOODS = "custom_foods.json"
    const val FILE_RECIPES = "recipes.json"
    const val FILE_WEIGHT = "weight.json"
    const val FILE_WATER = "water.json"
    const val FILE_GOALS = "goals.json"
    const val FILE_PREFERENCES = "preferences.json"
}
