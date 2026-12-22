# Database Schema & Storage Architecture

MacroBase employs a clean two-database storage model:

1. **Static Built-in Food Database (`built_in_foods.db`)**: Read-only SQLite database containing Indian foods (INDB recipes) and basic foods (USDA, CoFID), normalized nutrients, structured portions, search aliases, and the `food_search` word table.
2. **Dynamic User Database (`macrobase_user.db`)**: Read/write AndroidX Room database for meal diary logs, custom foods, recipes, body weight, and water intake.

---

## 1. Built-in Food Database (`built_in_foods.db`)

Packaged in Android assets at `app/src/main/assets/databases/built_in_foods.db` (45.8 MB) and managed by `BuiltInDatabaseManager` and `LocalFoodDatabaseProvider`.

```
categories (1) ────< foods (N) ────< servings (N)
                      │      │
                      │      └──< food_aliases (N)
                      │
                      └──< food_nutrients (N) >──── (1) nutrients
```

### 1.1. Core Tables

Built by `tools/catalog/build_catalog.py` (see `tools/catalog/README.md`). Row counts are for catalog 2.6.0.

- **`categories`** (15 rows): `id (PK)`, `name (UNIQUE)`, `description`, `display_order`
- **`foods`** (977 rows: 738 INDB recipes, 190 foods from USDA FoodData Central and UK CoFID 2021, and 49 MacroBase standard recipes worked out from them): `id (PK)`, `uuid (UNIQUE)`, `source_id`, `source_name`, `original_food_id`, `name`, `normalized_name`, `brand`, `category_id (FK)`, `food_type`, `serving_basis`, `calories`, `protein`, `carbohydrates`, `fat`, `fiber`, `sugar`, `saturated_fat`, `trans_fat`, `cholesterol`, `sodium`, `potassium`, `calcium`, `iron`, `magnesium`, `phosphorus`, `zinc`, `vitamin_a_rae`, `vitamin_c`, `vitamin_d_mcg`, `vitamin_e`, `vitamin_k`, `thiamin_b1`, `riboflavin_b2`, `niacin_b3`, `vitamin_b6`, `folate_b9`, `vitamin_b12`, `water`, `is_active`
- **`nutrients`** (18 rows): `id (PK)`, `code (UNIQUE)`, `name`, `unit`, `tag`, `description`
- **`food_nutrients`** (17,100 rows): `food_id (PK, FK)`, `nutrient_id (PK, FK)`, `amount`. Carbohydrate is total carbohydrate with fibre for every food that states its fibre
- **`servings`** (1,831 rows): `id (PK)`, `food_id (FK)`, `description`, `unit_type`, `quantity`, `gram_weight`, `is_default`, `sequence`
- **`food_aliases`** (721 rows): `id (PK)`, `food_id (FK)`, `alias`, `alias_type`
- **`food_search`** (977 rows): `food_id (PK, FK)`, `terms`, `name_terms`, `names`, `priority`. The words search matches and ranks by; Android's SQLite has no FTS5, so the catalog has no full-text table.
- **`database_metadata`** (14 rows): `key (PK)`, `value` (`database_version: 2.6.0`, `schema_version: 2`)

### 1.2. Branded Products Database (`branded_foods.db`)

A second read-only asset with the same tables, built by `tools/catalog/build_branded.py` from Open Food Facts: 1,615
packaged products sold in India (barcodes registered in India, GS1 890), `food_type` `branded`, names starting with their brand. It is a
separate file because Open Food Facts is under the Open Database Licence (ODbL 1.0), which this database therefore
carries; the main catalog stays out of it. `database_metadata` has `dataset_name: macrobase_branded_foods_off` and
`database_version: 1.1.0`. Its food ids never meet the main catalog's or the user ranges, and
`LocalFoodDatabaseProvider` searches and looks up both files.

---

## 2. Dynamic User Room Database (`macrobase_user.db`)

Managed via **AndroidX Room** in `com.macrobase.app.data.database.UserDatabase`.

### 2.1. Table Schemas

#### 2.1.1. `diary_entries`
| Column | Type | Constraints | Description |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Entry identifier |
| `uuid` | `TEXT` | `NOT NULL UNIQUE` | Deterministic UUID |
| `dateEpochDay` | `INTEGER` | `NOT NULL, INDEXED` | `LocalDate.toEpochDay()` for high-speed range queries |
| `mealType` | `TEXT` | `NOT NULL, INDEXED` | `BREAKFAST`, `LUNCH`, `PM_SNACK`, `DINNER`, `SNACK` |
| `foodId` | `INTEGER` | `NOT NULL` | Reference to Food ID |
| `foodName` | `TEXT` | `NOT NULL` | Materialized food title snapshot |
| `userQuantity` | `REAL` | `NOT NULL` | Multiplier logged by user (e.g. `1.5`) |
| `servingDescription`| `TEXT`| `NOT NULL` | Serving label snapshot (e.g. `"1 cup"`) |
| `gramWeight` | `REAL` | `NOT NULL` | Gram weight per portion unit |
| `loggedCalories` | `REAL` | `NOT NULL` | Scaled calories snapshot |
| `loggedProtein` | `REAL` | `NOT NULL` | Scaled protein snapshot (g) |
| `loggedCarbs` | `REAL` | `NOT NULL` | Scaled carbs snapshot (g) |
| `loggedFat` | `REAL` | `NOT NULL` | Scaled fat snapshot (g) |
| `loggedFiber` | `REAL` | `NULL` | Scaled dietary fiber snapshot (g); null = not stated [Added v3] |
| `loggedSugar` | `REAL` | `NULL` | Scaled sugars snapshot (g); null = not stated [Added v3] |
| `loggedSodium` | `REAL` | `NULL` | Scaled sodium snapshot (mg); null = not stated [Added v3] |
| `loggedSaturatedFat` | `REAL` | `NULL` | Scaled saturated fat snapshot (g); null = not stated [Added v3] |
| `loggedTransFat` | `REAL` | `NULL` | Scaled trans fat snapshot (g); null = not stated [Added v3] |
| `loggedCholesterol` | `REAL` | `NULL` | Scaled cholesterol snapshot (mg); null = not stated [Added v3] |
| `loggedPotassium` | `REAL` | `NULL` | Scaled potassium snapshot (mg); null = not stated [Added v6] |
| `loggedCalcium` | `REAL` | `NULL` | Scaled calcium snapshot (mg); null = not stated [Added v6] |
| `loggedIron` | `REAL` | `NULL` | Scaled iron snapshot (mg); null = not stated [Added v6] |
| `createdAt` | `INTEGER` | `NOT NULL` | Creation timestamp |

#### 2.1.2. `custom_foods`
| Column | Type | Constraints | Description |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Custom food ID |
| `uuid` | `TEXT` | `NOT NULL UNIQUE` | Unique UUID |
| `name` | `TEXT` | `NOT NULL, INDEXED` | Food title |
| `brand` | `TEXT` | `NULL` | Optional brand |
| `servingSize` | `REAL` | `NOT NULL` | Portion quantity |
| `servingUnit` | `TEXT` | `NOT NULL` | Serving unit enum name |
| `customUnitName` | `TEXT` | `NULL` | Freeform custom portion unit label [Added v2] |
| `calories` | `REAL` | `NOT NULL` | Calories |
| `proteinGrams` | `REAL` | `NOT NULL` | Protein in grams |
| `carbsGrams` | `REAL` | `NOT NULL` | Carbs in grams |
| `fatGrams` | `REAL` | `NOT NULL` | Fat in grams |
| `saturatedFatGrams` | `REAL` | `NULL` | Saturated fat (nullable) [Added v5] |
| `fiberGrams` | `REAL` | `NULL` | Fiber (nullable) |
| `sugarGrams` | `REAL` | `NULL` | Sugar (nullable) |
| `sodiumMg` | `REAL` | `NULL` | Sodium (nullable) |
| `potassiumMg` | `REAL` | `NULL` | Potassium (nullable) |
| `calciumMg` | `REAL` | `NULL` | Calcium (nullable) |
| `ironMg` | `REAL` | `NULL` | Iron (nullable) |
| `barcode` | `TEXT` | `NULL, INDEXED` | The digits of the product's barcode (nullable) [Added v6] |
| `createdAt` | `INTEGER` | `NOT NULL` | Creation timestamp |

#### 2.1.3. `recipes`
| Column | Type | Constraints | Description |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Recipe ID |
| `uuid` | `TEXT` | `NOT NULL UNIQUE` | Unique UUID |
| `name` | `TEXT` | `NOT NULL` | Recipe title |
| `servingsProduced`| `INTEGER`| `NOT NULL` | Total servings produced |
| `ingredientsJson` | `TEXT` | `NOT NULL` | Serialized ingredient items |
| `caloriesPerServing`| `REAL` | `NOT NULL` | Calories per serving |
| `proteinPerServing` | `REAL` | `NOT NULL` | Protein per serving (g) |
| `carbsPerServing` | `REAL` | `NOT NULL` | Carbs per serving (g) |
| `fatPerServing` | `REAL` | `NOT NULL` | Fat per serving (g) |
| `cookedWeightGrams` | `REAL` | `NULL` | What the whole recipe weighs once cooked (nullable) [Added v6] |
| `createdAt` | `INTEGER` | `NOT NULL` | Timestamp |

#### 2.1.4. `weight_entries`
| Column | Type | Constraints | Description |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Entry ID |
| `dateEpochDay` | `INTEGER` | `NOT NULL UNIQUE, INDEXED` | One weight entry per date |
| `weightKg` | `REAL` | `NOT NULL` | Body weight in kilograms |
| `note` | `TEXT` | `NULL` | Optional log note |
| `createdAt` | `INTEGER` | `NOT NULL` | Timestamp |

#### 2.1.5. `water_logs`
| Column | Type | Constraints | Description |
| :--- | :--- | :--- | :--- |
| `id` | `INTEGER` | `PRIMARY KEY AUTOINCREMENT` | Log ID |
| `dateEpochDay` | `INTEGER` | `NOT NULL, INDEXED` | Date |
| `amountMl` | `REAL` | `NOT NULL` | Intake in mL |
| `timestamp` | `INTEGER` | `NOT NULL` | Timestamp |

---

## 3. Versioning & Migration Strategy

### 3.1. Built-in Database Versioning
- **Database Version**: Tracked in `database_metadata` (`database_version: 2.6.0`, `schema_version: 2`; the branded database `1.1.0`). `BuiltInDatabaseManager` replaces an installed catalog whose version differs from `EXPECTED_DATABASE_VERSION`, and the build refuses new content under a version already pinned in `tools/catalog/catalog_versions.csv`.
- **Update Mechanism**: Asset database updates are handled atomically via `BuiltInDatabaseManager`. The database is opened strictly in read-only mode (`SQLiteDatabase.OPEN_READONLY`).

### 3.2. User Database Schema & Migration History
The Room user database is versioned via `DatabaseConfig.USER_DATABASE_VERSION = 5`. Every schema change keeps every row:

- **Version 1 (Initial Release)**:
  - Base schema with `diary_entries`, `custom_foods`, `recipes`, `weight_entries`, and `water_logs`.
- **Version 2 (`MIGRATION_1_2`)**:
  - Added support for freeform custom serving unit names (e.g., "roti", "scoop", "chapati").
  ```sql
  ALTER TABLE custom_foods ADD COLUMN customUnitName TEXT
  ```
- **Version 3 (`MIGRATION_2_3`)**:
  - Persisted secondary nutrients in historical diary logs. The columns are nullable with no default, so "not stated" (`NULL`) stays apart from "none" (`0.0`). Entries from version 2 never recorded them and become `NULL` (BUG-037).
  ```sql
  ALTER TABLE diary_entries ADD COLUMN loggedFiber REAL;
  ALTER TABLE diary_entries ADD COLUMN loggedSugar REAL;
  ALTER TABLE diary_entries ADD COLUMN loggedSodium REAL;
  ALTER TABLE diary_entries ADD COLUMN loggedSaturatedFat REAL;
  ALTER TABLE diary_entries ADD COLUMN loggedTransFat REAL;
  ALTER TABLE diary_entries ADD COLUMN loggedCholesterol REAL;
  ```
- **Version 4 (`MIGRATION_3_4`, app 1.2.3)**:
  - Version 3 reached a phone with two `diary_entries` layouts. The 7 Oct 2026 build added only `loggedFiber`, `loggedSugar` and `loggedSodium`, as `REAL NOT NULL DEFAULT 0.0`; Room refused that layout under version 3, so 1.2.2 crashed on open there.
  - The migration rebuilds `diary_entries` in the current layout from whichever columns exist and copies every row (SQLite cannot drop `NOT NULL` in place). A nutrient column that was `NOT NULL` stored 0.0 for "not recorded", so its 0.0 becomes `NULL`, as for a backup from before format 1.3.0; other values are kept. A column the old table lacked becomes `NULL`. A column the code does not know is kept, with every row, in `diary_entries_v3_backup`. The AUTOINCREMENT high-water mark is kept. The tables are otherwise the same as version 3.
  - Before Room upgrades a database from version N, `UserDatabase.create()` copies the file to `files/database-backups/<name>.v<N>`, once per version.
- **Version 5 (`MIGRATION_4_5`)**:
  - Custom foods can state saturated fat, which the rank's food quality score uses. The column is nullable with no default, so custom foods saved before it read as "not stated" (`NULL`) until the user edits them. The migration does not touch diary entries.
  ```sql
  ALTER TABLE custom_foods ADD COLUMN saturatedFatGrams REAL
  ```
- **Version 6 (`MIGRATION_5_6`)**:
  - Diary entries keep the potassium, calcium and iron of what was logged, recipes can state their cooked weight, and custom foods can hold a barcode. Every column is nullable with no default, so rows saved before it read as "not stated" (`NULL`). No row is changed.
  ```sql
  ALTER TABLE diary_entries ADD COLUMN loggedPotassium REAL;
  ALTER TABLE diary_entries ADD COLUMN loggedCalcium REAL;
  ALTER TABLE diary_entries ADD COLUMN loggedIron REAL;
  ALTER TABLE recipes ADD COLUMN cookedWeightGrams REAL;
  ALTER TABLE custom_foods ADD COLUMN barcode TEXT;
  CREATE INDEX IF NOT EXISTS index_custom_foods_barcode ON custom_foods (barcode);
  ```
  - An app from before it (1.2.9 and earlier) cannot open a version 6 database: Room refuses a downgrade instead of deleting it. The copy in `files/database-backups/<name>.v5` is the file as it was.
- **Room Builder Configuration** (`UserDatabase.create()`, used by `DiModules.kt`):
  ```kotlin
  Room.databaseBuilder(context, UserDatabase::class.java, DatabaseConfig.USER_DATABASE_NAME)
      .addMigrations(*UserDatabase.ALL_MIGRATIONS)
      .build()
  ```
  There is no destructive fallback (BUG-046). A missing migration or a downgrade throws instead of deleting the user's data.
- **Schema history**: `exportSchema = true`, and Room writes every version to `app/schemas/com.macrobase.app.data.database.UserDatabase/<version>.json`. `2.json` was exported from v1.0.3 (commit `054a547`). `P3PhaseOneDataSafetyTests` builds a version 2 database from it, migrates it, and checks every row survives. It also rebuilds both 7 Oct 2026 version 3 layouts (upgraded and newly created), upgrades them to the current version, and checks that a failed upgrade leaves the database untouched. It also upgrades a version 4 database (from `4.json`) to the current version and checks every row survives, with custom food saturated fat `NULL`. `DatabaseVersionSixTests` does the same from version 5 (`5.json`) and compares every value of every table.

### 3.3. Stable Food Identity Strategy
Diary entries record the food reference (`foodId`, `uuid`) and snapshot immutable nutrition and portion descriptions (`loggedCalories`, `loggedProtein`, `loggedCarbs`, `loggedFat`, `loggedFiber`, `loggedSugar`, `loggedSodium`, `loggedSaturatedFat`, `loggedTransFat`, `loggedCholesterol`, `loggedPotassium`, `loggedCalcium`, `loggedIron`, `servingDescription`, `gramWeight`). This guarantees that older diary entries remain readable and mathematically accurate across future database updates, custom food mutations, or food deletions.
