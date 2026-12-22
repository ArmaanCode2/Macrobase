# Centralized Food Basket Architecture

## Core Philosophy
The Centralized Food Basket is a crucial architectural component introduced to ensure that food items are not immediately committed to the historical diary database upon selection. 

**Core Rule**: Adding food to the diary MUST pass through the Basket. The diary database (`DiaryEntryEntity`) is modified ONLY when the user presses the final "Log Food / Submit Basket" button. Direct logging from Food Detail, Search, Recipes, or Custom Foods is forbidden.

## Basket Lifetime & Scope
- **State Medium**: a `StateFlow` in a Koin singleton (`PersistentBasketRepository`), written to a file on every change (BUG-015). Tests use `InMemoryBasketRepository`.
- **Survives**: Navigation events, recomposition, configuration changes (device rotation), and the app being closed or killed.
- **Cleared**: On explicit submission (successful transaction commit to `DiaryRepository`), on "Clear", and by a restore that replaces this phone's data.

## BasketItem Model
The `BasketItem` acts as a snapshot of the food precisely at the moment the user confirms portion and quantity.
It explicitly snapshots:
- `foodNameSnapshot` and `brandSnapshot`
- `calculatedNutrition` (pre-calculated scaled macros and calories)
- `quantity` and `serving`
- Target `date` and `mealType`

This guarantees that if the underlying Custom Food or Recipe is mutated while the item sits pending in the basket, the pending log remains historically accurate to what the user actually saw.

## Date & Meal Policies
- **Adding from Dashboard**: Defaults to the selected dashboard date and meal slot (e.g., if the user taps '+' on "Lunch", the basket item receives `mealType = LUNCH`).
- **Adding from generic Food Search**: Defaults to `LocalDate.now()` and a reasonable generic meal type (e.g., `LUNCH`).
- **Batch Editing**: The Basket screen allows applying a uniform date and meal type to all pending items.

## Transactional Commit Behavior
When "Log Food" is triggered:
1. All `BasketItem`s are converted to `DiaryEntry`s.
2. The list is passed to `DiaryRepository.addEntries()`, which commits the list as a single transactional batch into Room.
3. Upon success, the `BasketRepository` is cleared, and the UI routes back to the Dashboard.
4. Existing logged foods edited from the Dashboard continue to bypass the basket (they represent an update to an *already committed* historical fact, not a new pending log).

## Recipe Handling
Recipes are treated as composite entities but are logged as a single atomic `BasketItem`. The nutritional scaling occurs during the `AddFoodToBasketUseCase` phase. Recipes do not dump their individual constituent ingredients into the basket or diary; they log a single flattened `Food` item representing the recipe.

---

## Unified Food Logging Lifecycle

```
[Search / Scanner / Custom Foods]
               │ Select Food
               ▼
      [FoodDetailScreen]
         │          │
 [New Food Mode] [Edit Diary Mode]
         │          │
         ▼          ▼
   [BasketScreen] [DiaryRepository.updateEntry]
         │          │
  Commit │          │ Direct Room UPDATE
         ▼          ▼
       [macrobase_user.db (Room)]
                    │
                    ▼
          [Flow<DailyNutritionSummary>]
                    │
                    ▼
          [Home Dashboard Screen]
```

### New Food Logging vs. Diary Entry Edit Mode
- **New Food Logging Mode**: Food selected from search, catalog, or scanner has `entryId == null`. Tapping "Add to Basket" stages the item in `PersistentBasketRepository`. The item can be bulk-edited or cancelled before atomic commit.
- **Diary Entry Edit Mode**: Existing diary entry clicked from the home dashboard has `entryId > 0`. Bypasses the basket completely and updates the existing entry directly in `DiaryRepositoryImpl`.
