# MacroBase

MacroBase is an offline-first nutrition and macronutrient tracking application for Android. It is designed for fast food logging, complete data privacy, and flexible portion editing without requiring an internet connection or a user account.

---

## Documentation

For developers, architects, and AI coding agents, comprehensive technical documentation is available:

- **[AGENTS.md](AGENTS.md)**: Strict architectural invariants, mathematical calculation contracts, locale/encoding rules, and regression checklists.
- **[Documentation Index (docs/INDEX.md)](docs/INDEX.md)**: The master directory for all architectural, mathematical, database, and quality documentation.
  - **[Architecture (docs/ARCHITECTURE.md)](docs/ARCHITECTURE.md)**: Clean Architecture layers, Koin DI modules, and immutable historical snapshotting.
  - **[Calculation Engine (docs/CALCULATION_ENGINE.md)](docs/CALCULATION_ENGINE.md)**: Exact mathematical formulas for serving multipliers, Atwater energy, recipes, net carbs, and aggregations.
  - **[Known Pitfalls & Guardrails (docs/KNOWN_PITFALLS_AND_GUARDRAILS.md)](docs/KNOWN_PITFALLS_AND_GUARDRAILS.md)**: Critical engineering pitfalls and regression prevention catalog.
  - **[Database Schema (docs/DATABASE_SCHEMA.md)](docs/DATABASE_SCHEMA.md)**: Schemas for read-only `built_in_foods.db` and Room `macrobase_user.db` (version 6).
  - **[Data Pipeline (docs/DATA_PIPELINE.md)](docs/DATA_PIPELINE.md)**: Data lifecycle from search and basket to diary persistence and edit mode.
  - **[Basket Architecture (docs/BASKET_ARCHITECTURE.md)](docs/BASKET_ARCHITECTURE.md)**: The basket new foods wait in, saved on the phone, and its bulk editing flow.

---

## Overview

Most nutrition tracking apps rely on cloud services, subscriptions, and telemetry. MacroBase keeps everything on the phone, in SQLite and Room. It comes with an offline Indian food catalog and packaged products, reads nutrition labels and barcodes on the device, and has a food basket where several items can be changed at once before they go into the diary.

---

## Key Features

- **Daily dashboard**: calories against your target and protein, carbs and fat in rings, over six meals (Breakfast, Lunch, Dinner, AM Snack, PM Snack, Late Snack). A sheet adds the day's fiber, sugar, sodium, potassium, calcium and iron. A day can be marked "Done logging".
- **Fast offline search**: the built-in Indian catalog, packaged products sold in India (Open Food Facts), your own foods and your recipes. Word starts in any order, other spellings and Hindi names, everyday foods first. The foods you log most wait at the top, and a food opens with the portion you logged last.
- **Barcode search**: the camera reads a product's barcode, or you type its number. Your own foods come first, then the packaged products. A number no food has can be saved with a new food.
- **Nutrition label scanner**: reads a photographed label with ML Kit Text Recognition, on the phone.
- **Quick calories**: a number, with macros if you know them, when there is no food to pick.
- **Food basket**: new foods wait here until you log them, also when the app is closed (`PersistentBasketRepository`). Change an item's amount or serving in place, and the meal and day for all of them at once.
- **Diary editing**: change an entry's amount, serving, meal or day; copy or move a meal; undo a delete. An entry keeps the values it was logged with, whatever happens to the food later.
- **Your own foods and recipes**: foods with their own portion names, and recipes that work out their nutrition per serving. A recipe weighed once cooked can be logged by grams.
- **Water and weight**: water by quick amounts or any amount you type; weight with a trend, a pace and a goal line.
- **Statistics**: a calendar of days on target, consistency, averages, patterns, weight and rank history.
- **Rank**: a ladder of ranks that follows how well your days match your target and what you eat, in seasons.
- **Targets**: your calorie target, macro split and strategy (cutting, maintaining or bulking), with every past day judged by the target it had. After enough logged days and weigh-ins, Profile estimates your maintenance calories.
- **Shortcuts and a widget**: search, label scan and water from the app's icon, and today's calories on the home screen.
- **Backup and restore**: everything you entered in one ZIP file of JSON, with checksums. A restore can replace or merge, and refuses archives built to exhaust memory. Home reminds you when the last backup is old.

---

## Tech Stack and Architecture

The app follows Clean Architecture, with separate presentation, domain, and data layers.

- **UI**: Jetpack Compose with the app's own "Mentor" design system on Material 3 (see `docs/UI_UX_SPECIFICATION.md`): a pure black canvas, the Jura typeface, and a pill bottom bar with five tabs (Home, Foods, Stats, Rank, Profile).
- **Language**: Kotlin (Coroutines, Flow, StateFlow).
- **Local storage**:
  - `built_in_foods.db`: read-only SQLite catalog, built by `tools/catalog/build_catalog.py`.
  - `branded_foods.db`: read-only packaged products from Open Food Facts, built by `tools/catalog/build_branded.py`.
  - `macrobase_user.db`: Room database (version 6) with diary entries and the values they were logged with, custom foods, recipes, weight and water.
  - AndroidX DataStore for goals and preferences.
- **Dependency injection**: Koin (`databaseModule`, `repositoryModule`, `useCaseModule`, `viewModelModule`).
- **Navigation**: Jetpack Navigation Compose.
- **Camera**: CameraX, Google ML Kit Text Recognition for labels and ZXing core for barcodes, all on the phone.
- **Architecture**: MVVM with unidirectional data flow, and diary entries as immutable snapshots.
- **Testing**: JUnit 4, Robolectric, Kotlinx Coroutines Test, Room in-memory databases and real upgrades from older schemas.

---

## Project Structure

```
macrobase/
├── AGENTS.md                       # AI agent invariants, contracts, and guardrails
├── docs/                           # Comprehensive technical documentation & audits
│   ├── INDEX.md                    # Master documentation directory
│   ├── ARCHITECTURE.md             # System architecture & Clean Architecture layers
│   ├── CALCULATION_ENGINE.md       # Exact mathematical formulas and serving logic
│   ├── KNOWN_PITFALLS_AND_GUARDRAILS.md # Architectural hazards and regression catalog
│   ├── DATABASE_SCHEMA.md          # SQLite and Room schema definitions (version 6)
│   ├── DATA_PIPELINE.md            # End-to-end data lifecycle & edit mode
│   ├── BASKET_ARCHITECTURE.md      # The basket new foods wait in
│   └── ...                         # Security, privacy, performance, and UI specs
├── app/
│   └── src/
│       ├── main/
│       │   ├── assets/
│       │   │   ├── databases/  # Read-only built_in_foods.db and branded_foods.db
│       │   │   └── licenses/   # Terms of the food data, fonts, icons and ZXing
│       │   ├── java/com/macrobase/app/
│       │   │   ├── core/           # Design system, navigation, DI, utilities
│       │   │   ├── data/           # Room entities, DAOs, repositories, database
│       │   │   ├── domain/         # Domain models, repository contracts, use cases
│       │   │   └── feature/        # Compose screens and ViewModels
│       │   └── res/                # Vector drawables, strings, theme XMLs
│       └── test/                   # Comprehensive unit test suite (2,200+ tests)
├── tools/catalog/                  # Builds the two food databases from their CSV files
├── LICENSE
├── build.gradle.kts
├── settings.gradle.kts
└── gradle.properties
```

---

## Getting Started

### Prerequisites

- Android Studio Ladybug Feature Drop (2024.2.2) or newer
- JDK 21
- Android SDK 35 to build; the app runs on Android 8.0 (API 26) and newer

### Building from Source

1. Clone the repository:
   ```bash
   git clone https://github.com/ArmaanCode2/Macrobase.git
   cd Macrobase
   ```

2. Open the project in Android Studio or build via the command line:
   ```bash
   ./gradlew assembleDebug
   ```

3. Run the unit test suite:
   ```bash
   ./gradlew testDebugUnitTest
   ```

4. Install the debug build on a connected device or emulator:
   ```bash
   ./gradlew installDebug
   ```

---

## Privacy and Offline Operation

MacroBase has no internet permission, and a build that asks for one fails. It does not collect telemetry, perform background analytics, or transmit your logs to external servers. All calculations, database queries, and camera reading run on the phone.

---

## License

The source code is under the [MIT License](LICENSE).

The MIT License covers the code only. What comes with it keeps its own terms; `app/src/main/assets/licenses` has those of the food data, the font, the icons and ZXing:

- The packaged products (`branded_foods.db` and `tools/catalog/branded/`) come from Open Food Facts and are under the Open Database License (ODbL).
- The other food data comes from USDA FoodData Central (public domain), the UK's CoFID (Open Government Licence) and the [Indian Nutrient Databank](https://github.com/lindsayjaacks/Indian-Nutrient-Databank-INDB-) (Vijayakumar et al., 2024). Its paper is under CC BY 4.0 and offers the databank for use by researchers, governments and the private and third sectors, but the data files carry no license of their own. Its dishes were worked out mainly from the Indian Food Composition Tables 2017 of the National Institute of Nutrition, which are not included here. `Food-data-sources.txt` has the full credits. This also holds for the CSV files in `tools/catalog/` and `macrobase_indian_foods_canonical.csv`.
- The Jura font is under the SIL Open Font License, the Phosphor icons under MIT, and ZXing under the Apache License 2.0. The other libraries (AndroidX, Koin, ML Kit) keep their own licenses.
- The rank pictures are the author's own, made with AI image tools. They and the app's logo are not code, so the MIT License does not cover them.
