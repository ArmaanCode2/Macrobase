# MacroBase Backup Format Specification

## 1. Overview & Portability Principles

MacroBase provides 100% offline data portability. Users own and control their personal nutrition and biometric data without accounts, servers, or cloud dependencies.

- **Format Name**: `MacroBaseBackup`
- **Format Version**: `1.7.0`
- **MIME Type**: `application/zip`
- **Default Filename**: `MacroBase_Backup_YYYY-MM-DD.zip`
- **Storage Strategy**: Decoupled from AndroidX Room internal SQLite schemas. Serialized as structured JSON documents within a standard ZIP archive.

---

## 2. Archive File Structure

A valid MacroBase backup file is a ZIP archive containing the following structured files:

```
MacroBase_Backup_2026-08-19.zip
├── manifest.json
├── diary.json
├── custom_foods.json
├── recipes.json
├── weight.json
├── water.json
├── goals.json
└── preferences.json
```

> [!IMPORTANT]
> The built-in food catalog (`built_in_foods.db`) and static assets are deliberately **excluded** from the backup. The built-in database is bundled with the application and remains immutable.

---

## 3. Manifest Specification (`manifest.json`)

The manifest contains metadata, schema compatibility, exact record counts, and SHA-256 integrity checksums for every data file in the archive.

```json
{
  "format": "MacroBaseBackup",
  "backupVersion": "1.7.0",
  "appVersion": "1.2.5",
  "schemaVersion": 6,
  "exportedAt": "2026-08-19T07:15:30Z",
  "timeZone": "America/New_York",
  "deviceInfo": "Android",
  "counts": {
    "diaryEntries": 1245,
    "customFoods": 18,
    "recipes": 6,
    "weightEntries": 75,
    "waterEntries": 412,
    "goals": 1,
    "preferences": 1
  },
  "checksums": {
    "diary.json": "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
    "custom_foods.json": "ca978112ca1bbdcafac231b39a23dc4da786eff8147c4e72b9807785afee48bb",
    "recipes.json": "4e07408562bedb8b60ce05c1decfe3ad16b72230967de01f640b7e4729b49fce",
    "weight.json": "4b227777d4dd1fc61c6f884f48641d02b4d121d3fd328cb08b5531fcacdabf8a",
    "water.json": "ef2d127de37b942baad06145e54b0c619a1f22327b2ebbcfbec78f5564afe39d",
    "goals.json": "8a835561a0d8157790b4bf8934fb5b45287f3b8b668d2a6a1ee59996d9fa24d8",
    "preferences.json": "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08"
  },
  "compatibility": {
    "minSupportedAppVersion": "1.0.0",
    "supportedSchemaVersion": 6
  }
}
```

---

## 4. Entity DTO Specifications

### 4.1. Diary Entries (`diary.json`)
Stores historical meal logs with immutable nutrition snapshots.
```json
[
  {
    "uuid": "4c94f58b-bf11-4f32-9447-9759d57a94d8",
    "dateEpochDay": 20684,
    "dateString": "2026-08-19",
    "mealType": "BREAKFAST",
    "foodId": 101,
    "foodName": "Oatmeal with Honey",
    "userQuantity": 1.5,
    "servingDescription": "1 cup cooked",
    "gramWeight": 234.0,
    "loggedCalories": 300.0,
    "loggedProtein": 10.5,
    "loggedCarbs": 54.0,
    "loggedFat": 4.5,
    "loggedFiber": 6.0,
    "loggedSugar": 12.0,
    "loggedSodium": 0.0,
    "loggedSaturatedFat": null,
    "loggedTransFat": null,
    "loggedCholesterol": null,
    "loggedPotassium": 210.0,
    "loggedCalcium": 48.0,
    "loggedIron": null,
    "customFoodUuid": null,
    "recipeUuid": null,
    "createdAt": 1787121996830
  }
]
```

Secondary nutrients: `null` means the food did not state the value, and `0.0` means it has none.
- Format 1.1.0 added `loggedFiber`, `loggedSugar`, `loggedSodium` and the custom food and recipe uuids. Backups from 1.0.0 lack them and restore them as `null`.
- Format 1.3.0 added `loggedSaturatedFat`, `loggedTransFat` and `loggedCholesterol`, and writes `null` for an unknown value. Formats 1.1.0 and 1.2.0 were written from columns that stored `0.0` for "unknown", so on restore their `0.0` fiber, sugar and sodium are read as `null` (`BackupJsonSerializer.legacyZerosAsUnknown`, BUG-037).
- Format 1.7.0 added `loggedPotassium`, `loggedCalcium` and `loggedIron`, in mg. Backups from earlier formats lack them and restore them as `null`.

### 4.2. Custom Foods (`custom_foods.json`)
```json
[
  {
    "uuid": "8b3f2c59-1e34-4b57-a36c-9b88950d8841",
    "name": "Whey Isolate Vanilla",
    "brand": "Optimum Nutrition",
    "servingSize": 1.0,
    "servingUnit": "scoop (31g)",
    "calories": 120.0,
    "proteinGrams": 24.0,
    "carbsGrams": 3.0,
    "fatGrams": 1.0,
    "saturatedFatGrams": 0.5,
    "fiberGrams": 0.0,
    "sugarGrams": 1.0,
    "sodiumMg": 130.0,
    "potassiumMg": 160.0,
    "calciumMg": 100.0,
    "ironMg": 0.0,
    "barcode": "8901234567894",
    "createdAt": 1787121946482
  }
]
```

- Format 1.4.0 added `saturatedFatGrams`, written as `null` when the food does not state it. Backups from earlier formats lack it and restore it as `null`. Apps that read format 1.x ignore the field, so they still import a 1.4.0 backup, but a backup they write afterwards no longer has it.
- Format 1.7.0 added `barcode`, the digits of the product's barcode as text, or `null`. A Merge of a backup from an earlier format keeps the barcode this phone has for that food.

### 4.3. Recipes (`recipes.json`)
```json
[
  {
    "uuid": "99df2103-6258-450a-b2bb-76f83ecff388",
    "name": "High-Protein Smoothie",
    "servingsProduced": 2,
    "ingredientsJson": "[{\"foodId\":101,\"quantity\":1.0,\"unitDescription\":\"1 cup\"},{\"foodId\":205,\"quantity\":1.0,\"unitDescription\":\"1 scoop\"}]",
    "caloriesPerServing": 210.0,
    "proteinPerServing": 27.5,
    "carbsPerServing": 18.0,
    "fatPerServing": 2.5,
    "cookedWeightGrams": 640.0,
    "createdAt": 1787121933971
  }
]
```

- Format 1.7.0 added `cookedWeightGrams`, what the whole recipe weighs once cooked, or `null`. A Merge of a backup from an earlier format keeps the cooked weight this phone has for that recipe.

### 4.4. Weight Entries (`weight.json`)
```json
[
  {
    "dateEpochDay": 20684,
    "dateString": "2026-08-19",
    "weightKg": 82.5,
    "note": "Morning weigh-in",
    "createdAt": 1787121921954
  }
]
```

### 4.5. Water Logs (`water.json`)
```json
[
  {
    "dateEpochDay": 20684,
    "dateString": "2026-08-19",
    "amountMl": 500.0,
    "timestamp": 1787121874722
  }
]
```

### 4.6. Goals (`goals.json`)
```json
{
  "dailyCalorieGoal": 2200.0,
  "carbPercentage": 45.0,
  "proteinPercentage": 30.0,
  "fatPercentage": 25.0
}
```

### 4.7. Preferences (`preferences.json`)
```json
{
  "firstName": "Alex",
  "lastName": "Mercer",
  "timeZone": "America/New_York",
  "unitSystem": "METRIC",
  "heightCm": 180.0,
  "currentWeightKg": 82.5,
  "targetWeightKg": 78.0,
  "dailyWaterGoalMl": 3000.0,
  "finishedDays": ["2026-11-12", "2026-11-13"],
  "statsFinishedDaysOnly": false
}
```

- Format 1.5.0 added `finishedDays`: the days the user marked "Done logging" on Home, as ISO dates (`yyyy-MM-dd`), oldest first. Backups from earlier formats lack it and restore as no finished days. On restore a date that cannot be read, or one after today on the restoring phone, is left out. Apps that read format 1.x ignore the field.
- Format 1.6.0 added `statsFinishedDaysOnly`: `true` when the Stats averages and patterns count finished days only (the "Finished days" switch), `false` when they count every logged day. Backups from earlier formats lack it (read as `null`). Apps that read format 1.x ignore the field.
- `heightCm`, `currentWeightKg` and `targetWeightKg` are written by every format, as `null` when the phone had no value. `timeZone` is the stored time zone; Profile no longer shows it, but it is still written and restored.

---

## 5. Restoration Modes & Deterministic Conflict Handling

### 5.0. Records repeated in one backup (both modes)
A backup that holds the same record twice (a custom food, recipe or diary entry with one `uuid`, or two weights on one `dateEpochDay`) restores it once: the copy with the newest `createdAt`, the later one in the file on a tie. A copy without `createdAt` counts as the oldest, here and against this phone's copy in a Merge; restored, it is stored with the time of the restore. The copies left out count as skipped. Water logs are all restored, even two with one `dateEpochDay` and `timestamp`: their table holds no such key, and logs read from a file without times all get the same one.

### 5.1. MERGE Mode (Non-Destructive)
- **Custom Foods**: Matched by `uuid`. If identical $\rightarrow$ skipped. If different $\rightarrow$ newer record (`createdAt`) wins. If absent $\rightarrow$ inserted.
- **Recipes**: Matched by `uuid`. If identical $\rightarrow$ skipped. If different $\rightarrow$ newer record (`createdAt`) wins. If absent $\rightarrow$ inserted.
- **Diary Entries**: Matched by `uuid`. If exists $\rightarrow$ skipped. If absent $\rightarrow$ inserted.
- **Weight Entries**: Matched by `dateEpochDay`. If exists $\rightarrow$ newer record (`createdAt`) wins. If absent $\rightarrow$ inserted.
- **Water Logs**: Matched by `(dateEpochDay, timestamp)`, since editing a log keeps its time. A log this phone already holds keeps this phone's amount, even when the backup's is newer (water logs carry no edit time); one whose amount differs counts as a conflict, and the result says how many. New logs are inserted.
- **Goals & Preferences**: This phone's are kept when it has saved any: its current goal, strategy, any scheduled change and its profile stay, and the result says so. On a phone that has saved none, such as a fresh install, the backup fills them. Finished days and the dismissed rank notices do not count as a saved profile.
- **Finished Days**: The backup's `finishedDays` are added to this phone's, even when this phone's profile is kept. A backup without the field leaves this phone's finished days as they are.
- **Stats Switch**: The backup's `statsFinishedDaysOnly` is used only where the backup fills the profile (a phone that has saved none), and never over a switch this phone has stored (the switch alone is not a saved profile). A kept profile keeps this phone's switch, and a backup without the field leaves it as it is.
- **Goal History**: A merge that keeps this phone's goals still takes the backup's `transitions` dated before this phone's first saved day, so imported days keep the goals they had and count in the rank. The backup's `2000-01-01` record replaces this phone's, and records from the first saved day on stay this phone's. A backup without `transitions` changes nothing, and merging the same backup again changes nothing more.

### 5.2. OVERWRITE Mode (Destructive)
- Requires explicit user confirmation via a prominent red warning dialog.
- Clears all user tables (`diary_entries`, `custom_foods`, `recipes`, `weight_entries`, `water_logs`) in `macrobase_user.db`.
- Inserts all backup records transactionally.
- Replaces this phone's finished days with the backup's `finishedDays`. A backup without the field leaves no finished days.
- Replaces the profile with the backup's: a `null` height or weight in the backup leaves none on this phone, never this phone's own value.
- Sets the Stats switch to the backup's `statsFinishedDaysOnly`. A backup without the field (before format 1.6.0) leaves this phone's switch as it is.
- Empties the basket of foods waiting to be logged, since their food ids name custom foods and recipes the restore replaced, and saves the empty basket before the restore returns. A restore that fails and rolls back leaves the basket as it was. Logging a basket never logs an item whose custom food or recipe id now holds another food, or none (a copied diary entry whose food was deleted is still logged from its snapshot).
- **Built-in Catalog Guarantee**: `built_in_foods.db` is strictly untouched and unaffected.

---

## 6. Transactional Safety & Integrity Verification
- **Reading an archive** (`BackupArchiveManager.extractAndValidateBackup`) is one pass. Each file is hashed while it streams, and the data files are parsed record by record as they arrive. Files may appear in any order, and files the app does not know are skipped.
- **Record shape**: every record in a data file is a flat JSON object, with no nested values, at most 64 fields and at most 16,384 characters (524,288 for a recipe).
- **Size limits**:
  - 50 MB compressed.
  - 96 MB per data file and 128 MB in total.
  - Records: diary 120,000, water 120,000, weight 40,000, custom foods 20,000, recipes 5,000.
  - 200,000 characters per string, and 24 million characters of text for the whole backup.
  - 1 MB each for `manifest.json`, `goals.json` and `preferences.json`.
  - These allow twice a five-year backup at 30 diary entries a day.
- **On failure**, validation returns one short message and never quotes a string value from the file (BUG-047):
  - A backup past a limit gets "This backup is larger than MacroBase can restore."
  - Running out of memory gets "This backup is too large to open on this device." instead of a crash.
- **Before anything is written**, validation checks the manifest, every file's checksum, that all five data files are present, and that each file holds the record count the manifest lists.
- **Record days**: a diary, weight or water record restores on its `dateEpochDay` when that day is from 1900-01-01 to 2100-12-31 (the years the app's date picker offers, so every day the app can log), or on any day its `dateString` names too. The export writes every stored day with its own `dateString`, so a day an earlier build stored outside those years still goes through this phone's backups, while a value written by mistake (milliseconds or seconds where a day belongs) matches no `dateString`. A `dateEpochDay` that is missing or outside those years gives way to a `dateString` inside them. A record on no day that passes is left out, counted as skipped, and named by file and place in the preview and the result, never by content: "Left out, as their day cannot be restored: diary.json record 3 (no readable date), weight.json record 2 (dated outside 1900 to 2100)." The rest of the backup restores. The restore checks the same before it writes anything. An export leaves out a stored row whose day cannot be written as a date at all, and says how many it left out.
- **Restoration** runs the database step inside one Room transaction (`withTransaction`). Any error there rolls it back, so the diary is never left half restored.
- **Goals and preferences** are written after that transaction commits. If writing them fails, the result says the records were restored but the settings were not saved.
- **Leaving the screen does not stop a restore.** Room commits a running transaction even when its caller is cancelled, so `importUserData` runs under `NonCancellable`: the database, goals, preferences and widget refresh all finish together. While it runs, a dialog blocks Back and the header arrow, so the result is always shown.
