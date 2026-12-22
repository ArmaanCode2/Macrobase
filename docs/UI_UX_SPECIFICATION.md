# MacroBase UI/UX Specification: the Mentor design

This describes the app's look from version 1.2.6, the "Mentor" design. Until 1.2.5 the app used a flat Material dark theme; that version of this document is in git history.

The values below are the ones in the code. When they disagree with this file, the code wins:

- Tokens: `core/designsystem/Color.kt` (`AppColors`, `AppBrushes`), `Typography.kt` (`AppTypography`), `Shape.kt` (`AppShapes`), `Spacing.kt` (`AppSpacing`), `Dimensions.kt`.
- Components: `core/designsystem/components/` (`Mb*` composables).
- Motion: `MbMotion` in `MbFoundation.kt`.

The design was ported from an HTML demo. Its working notes (`design.txt` and `implementation-phases.txt`) live outside the repo, in `designs/`, next to the project folder.

## 1. Principles

- Dark only, with no light mode and no theme picker. The canvas is pure black (`#000000`), so on AMOLED screens its pixels are off.
- One slow-moving green glow (the aura) sits behind the top of every screen except the scanner.
- Panels and rows are outlined and faintly tinted, with large rounded corners. There is no Material elevation on cards; only floating pieces (bar, view switch, "+", sheets) cast a shadow.
- One typeface, Jura, in Light (300) and Medium (500), in sentence case everywhere. The widget title "MACROBASE" is the one exception.
- Look only: the redesign changed no database table, calculation or backup format.

## 2. Colour

| Token | Value | Use |
|---|---|---|
| `Background` | `#000000` | Page canvas; also the window, status bar and navigation bar (`themes.xml`) |
| `Surface`, `SheetFill` | `#0A0D0B` | Sheets and dialogs |
| `PanelFill` + `AppBrushes.PanelTint` | white 1.8%, green tint at the top left | Panels |
| `RowTile` | `#0B0F0C` | Opaque rows that hide what is behind them (swipe rows) |
| `Edge` / `Edge2` | `rgba(150,255,170,0.10)` / `0.22` | Outlines of panels and rows / icon circles and sheets |
| `PillFill`, `PillInnerLine` | `#0D120F`, white 8% | Bottom bar, view switch, pinned basket backing |
| `Capsule`, `CapsuleBorder` | `#17261C`, `rgba(91,216,106,0.28)` | Behind the active tab or view |
| `NavActive` / `NavInactive` | `#6FE07C` / `#9AA39C` | Tab and view text and icons |
| `Primary` (`Accent`) | `#5BD86A` | Active states, links, ticks, focus |
| `OnPrimary` | `#050A06` | Ink on green fills (light text on green is only about 1.6:1) |
| `AccentStrong` | `#84E48F` | Rank name, emphasised values |
| `TextPrimary` / `TextSecondary` / `TextMuted` | `#EDF2EE` / `#A7B0A9` / `#838D85` | Text |
| `MacroProtein` / `MacroCarbs` / `MacroFat` | `#5BD86A` / `#D3F444` / `#33CB9E` | Macro rings and legends |
| `WaterCyan` | `#3FD0C9` | Water |
| `Error`, `ProgressOver` | `#FF6B5E` | Errors, "over", negative RR |
| `DangerFill` / `CopyFill` | `#B5372D` / `#7A4A12` | Swipe Delete / Copy, filled delete buttons |
| `Badge`, `BadgeInk` | `#D3F444`, `#0B1A06` | Basket count |
| `HeaderBand` | `#070907` + a white 6% line | A pinned header once content scrolls under it |
| Calendar cells | none white 4%, under `#193A20`, on target `#3CB956`, over `#75731F`, well over `#7D3626` | Calendar and consistency grid. A day before the first log has a faint dashed outline and is not counted; a day marked done has a small dot |
| `ChartBarUnder` / `On` / `Over` / `High` | `#31723F` / `#3CB956` / `#75731F` / `#A74833` | Calorie bars: the calendar's hues, each at least 3:1 on the panel |
| `ToastFill` / `ToastInk` | `#14221A` / `#C9F5CF` | The message pill |
| `DisabledAlpha` | 0.6 | Every disabled control, one value |

Gradients (`AppBrushes`):

- Brand, 90 degrees: `#35CE4F`, `#7FDC48`, `#D3F444`. Used for the calorie bar and the widget bar.
- Primary button: `#2DB04C`, `#62BF3F`, `#9CCB3A`, with dark ink.
- "+" button, 140 degrees: `#B6EF4A`, `#6FDC5A`, `#2FC6A0`, with a green shadow.

## 3. Type

Jura, bundled as `res/font/jura_light.ttf` and `jura_medium.ttf`. Weights 100-400 map to Light and 500-900 to Medium, so Compose never fakes a bold. Base tracking is +0.005em, and -0.03em on large numbers. Jura has no tabular figures, so right-align numbers in columns.

| Style | Size / line | Weight | Use |
|---|---|---|---|
| `Hero` | 46 / 46 sp | 500 | "776" in "776 / 2,000 kcal" |
| `HeroUnit` | 16 / 20 sp | 500 | "/ 2,000 kcal" |
| `BigStat` | 40 / 42 sp | 500 | Lifestyle score, weight |
| `ValueLg` | 32 / 36 sp | 500 | Large values |
| `Header1` | 18 / 24 sp | 500 | Screen titles, Home's day name |
| `Header2` | 17 / 22 sp | 500 | Section headings ("Breakfast") |
| `Header3` | 15 / 20 sp | 500 | Small headings |
| `Body1` | 15 / 21 sp | 500 | Row titles, body |
| `Body2` | 13.5 / 19 sp | 300 | Secondary lines, notes |
| `Button` | 15.5 / 20 sp | 500 | Buttons |
| `Chip` | 13.5 / 18 sp | 500 | Chips, tab and view labels |
| `Caption` | 12 / 16 sp | 500 | Labels, captions |

Material 3 components (dialogs, date pickers, text fields) get a Jura typography too (`MaterialJuraTypography`).

## 4. Shape, spacing and sizes

- Corners: panels 20 dp, small panels and tiles 16 dp, rows 18 dp, inputs 14 dp, calendar cells 10 dp, sheet tops 28 dp. Buttons, chips, the bar, the capsule, the "+" and avatars are fully round.
- Screen side margin 16 dp. Gap between Home sections 22 dp. Panel padding 16 dp. Gap between list rows 8 dp.
- Touch targets are at least 48 dp, also around a control drawn smaller. Icon buttons are drawn at 36-46 dp, bar items 48 dp tall, the "+" is 60 dp.
- A bar pinned at the bottom (Food Detail, Basket, Profile's Save) is measured, and the content above it leaves that much room, so a larger font never hides the last row. Profile pins Save only while at least 200 dp of form stay visible.

## 5. Shell and navigation

- **Bottom dock**, on the five tab roots only:
  - A full-width pill bar, 60 dp tall, 16 dp from the screen edges and the bottom inset, with the tabs Home, Foods, Stats, Rank and Profile.
  - The active tab is 98 dp wide and shows its label. A capsule slides behind it.
  - The round "+" (60 dp) sits above the bar's right end and opens the Add sheet: search, barcode, nutrition label, quick calories, create a food, log a recipe, copy from yesterday, water and weight.
  - On screens with several views (Foods: Custom foods / Recipes; Stats: Calendar, Weight, Consistency, Averages, Patterns, Rank history), a pill view switch fills the rest of the "+" row. With more than two views it scrolls and snaps the active view to the centre.
  - A fade behind the dock runs from transparent to the canvas black.
- **Headers** (`MbHeader`): a back arrow, a centred 18 sp title and an optional action. They stay pinned and get the `HeaderBand` once content scrolls under them. Home, Search, Rank, Food Detail and the scanner draw their own tops.
- **Sheets** (`MbSheet`): `#0A0D0B`, 28 dp top corners, an `Edge2` top line, a grab handle and a scrim. The title is at the top left with a close button; actions sit in a footer row.
- **Dialogs** (`MbDialog`): the sheet fill, an `Edge2` outline, `MbButton` pills that stack when they do not fit side by side. No stock Material dialog is left; the date picker wears the same outline and buttons.
- **The Basket** is opened through one helper (`openBasket()`), so it is never on the back stack twice.
- **Pushed screens** (Search, Food Detail, Basket, forms, Quick calories, Scan barcode, Water, Weight) and the scanner have no dock.
- **App icon shortcuts:** "Search foods", "Scan label" and "Log water", for today and the meal of the time. They open over the screen in use. Logging then comes back to a form or an entry that was left half done, not past it.
- **Keyboard:** the window is resized (`adjustResize`), and each screen makes room for the keyboard once, with `imePadding` on the area that holds its fields. A pinned bar rides on the keyboard while a field keeps at least 96 dp over it (`KeyboardRoom.kt`); on a phone held sideways the bar waits until the keyboard closes. Dialogs and sheets are windows of their own.
- **Back swipe** (Android 14+): the screen follows the finger and fades evenly, and the one under it comes in. A custom food or recipe form with unsaved changes asks first, so it shows no preview; nor do Stats, Rank and Profile, whose Back keeps the tab.

## 6. Home, top to bottom

1. **Header:** a 48 dp avatar ring with the first-name initial (opens Profile), "Hello, <name>" and "What are you eating today?".
2. **Basket button** (46 dp, with a count badge): pinned at the top right while Home scrolls. At the top of the page it sits in the header row. Once the page scrolls under it, it fades in the bar's pill fill and shadow (200 ms) so it stays readable over the cards.
3. **Calories panel**, 22 dp below the header:
   - "eaten / target kcal", with a 40 dp daily-summary button in the corner;
   - the 6 dp brand-gradient calorie bar (red and full when over);
   - three 78 dp macro rings with "eaten/target" in grams;
   - the search pill with its scan button.

   A sideways swipe on the panel steps a day: left for the next day, right for the day before, once the finger travels 48 dp (the calendar's month swipe distance). The panel follows a third of the finger's travel, 32 dp at most, and the new day comes in from its side.
4. **Day row**, 14 dp below the panel: `<  Today  >`. A 40 dp caret on each side steps a day, and the day name is centred between them ("Today", "Yesterday" or a date). Tapping the name opens the date picker.
5. **Meals**, starting 10 dp below the day row:
   - Breakfast, Lunch and Dinner always show; snacks only when they have entries.
   - Each meal has a header row: its name, a small "+", an info button and the meal's kcal.
   - Then one swipe row per food, or a dashed "No foods logged yet." tile, which opens the same search as the "+".
   - Deleting a row hides it and shows "Entry deleted" with "Undo". A meal deleted from its card, a water log and a weigh-in work the same way. The entry is deleted for good only when that message leaves, another entry is deleted, the day changes or Home is left. Until then the diary still holds it.
6. **Trackers:** two compact cards. Water has its icon and "+250 mL" ("+8 oz" in imperial); Weight has its icon and "Log weight".

Below the last meal, "Done logging this day" marks a day as finished; averages can then leave out the others. When the last backup is old, or none was ever made, and there is something to lose, a quiet card above the calories panel offers to make one or be reminded later.

Until a target or profile is saved, a card under the header says which calorie target is in use and opens Profile.

Home is a lazy list: only the rows on screen are built.

## 7. Components

| Component | Composable | Notes |
|---|---|---|
| Panel | `MbPanel` | Radius 20, `Edge` outline, panel fill and tint |
| Row tile | `MbRowTile` | Radius 18, icon circle, title with a secondary line, value and chevron |
| Buttons | `MbButton`, `MbDangerGhostButton`, `MbFilledPlusButton` | Primary gradient, secondary outline, danger; at least 48 dp |
| Icon button | `MbIconButton` | Drawn at 36-46 dp, optionally outlined; touched on at least 48 dp |
| Chips | `MbChip`, `MbChipRow` | Pill, at least 40 dp, touched on at least 48 dp; rows scroll sideways |
| Touch area | `rememberMbTouchArea()` | Gives a control drawn smaller 48 dp to touch, without moving what is around it |
| Glow | `Modifier.mbGlow`, `MbGlow` | One pulse behind an element, drawn only |
| Text field | `MbTextField` | Radius 14, label above, help or error below, unit suffix inside |
| Search pill | `MbSearchPill`, `MbScanButton` | Black 25% fill, white 13% outline |
| Macro ring | `MbMacroRing` | 78 dp, 5 dp stroke, from 12 o'clock clockwise; no arc when nothing is eaten |
| Swipe row | `MbSwipeRow` (Home and Basket) | Drag left for Delete and Copy (Home) or Delete (Basket); opens past 40%; one open at a time |
| "When" table | `MealAndDayPicker` | 3 x 3: three meals, three snacks, then Yesterday, Today and Choose a day |
| View switch | `MbViewSwitch` | In the dock, with the same capsule as the bar |
| Basket button | `MbBasketButton` | With the count badge |
| Aura | `MbAura` | Two radial glows, moved by layer transform only |
| Loading | `MbDelayedProgress` | Shows only after 300 ms, so quick loads never flash a spinner |
| Message | `MbMessages`, `MbMessageHost` | One pill above the dock or a pinned bar. See section 15 |
| Dialog | `MbDialog` | See section 5 |
| Empty state | `MbEmptyState` | Phosphor icon, title, a sentence, and one button that leads to the fix |
| Counting number, bar | `MbAnimatedNumber`, `MbAnimatedBar` | Move from the old value to the new one; never on first load or a day change |
| Chart touch | `Modifier.chartScrub` | A tap picks and keeps a point, a sideways drag moves the pick, an up or down drag scrolls the page |

## 8. Motion and vibration

- Easing "ease" is `CubicBezierEasing(0.16, 1, 0.3, 1)`; "sine" is `(0.37, 0, 0.63, 1)`.
- Tab and view capsules slide in 340 ms, and the active tab's label fades in over 300 ms.
- Screen changes: a tab rises in over 220 ms, a pushed screen slides in from the right over 280 ms, and going back slides in from the left over 240 ms. The old screen leaves at once.
- Press feedback: every pressable control scales to 0.92-0.97 in 140 ms.
- Macro rings fill from empty when Home opens (700 ms) and from their old value when a log changes them. They don't refill when they scroll back into view.
- Home's calories number, bar and meal totals move with the rings (700 ms).
- List rows on Home, Weight and Water fade and slide only when an entry comes or goes in the list on screen: never on first load, after a rotation, or on a day or range change (`MbRowMotion`).
- Swipe rows snap open or closed in 260 ms. Sheets slide up in 340 ms and down in 180 ms, also when one of their own buttons closes them.
- Stats views cross-fade: 220 ms in, 140 ms out.
- Aura: layer A moves on a 34 x 21 dp ellipse every 14.4 s and stretches over 6.4 s. Layer B moves on a 64 x 32 dp ellipse every 22.4 s, stretches over 4.4 s and pulses over 5.6 s.
- Small moments, each once for what happened and never for opening a screen: a day marked done (the calorie bar and the row that was tapped glow), the first food that takes today's calories on target (the bar glows), and a new rank (its picture glows). One pulse of about 600 ms, one vibration and one line, which never replaces an Undo. After a restore the target and the rank stay quiet for the day.
- Reduced motion: no glow, only the vibration and the line. When the system animator scale is 0, everything shows its final state, and the aura stays still with layer B hidden.
- Vibration follows the phone's touch-vibration setting:
  - a clock tick on switching to another tab or view;
  - a gesture tick (Android 14+, a clock tick before that) when a swiped row reaches the point where letting go opens it;
  - a confirm when something was logged, added, saved or deleted, and a reject when a write failed (Android 11+, with older fallbacks);
  - a light tick on steppers, day changes and each new point of a chart drag, at most one per 8 dp and 40 ms.

## 9. Icons

Phosphor Icons 2.1.1 (MIT), converted to vector drawables named `res/drawable/ic_ph_<name>_<weight>.xml`. Inactive tabs and most icons use Light; active tabs and filled buttons use Regular; check-circle is Fill. They are accessed through the `Ph` enum in `PhosphorIcons.kt`.

## 10. Accessibility

- Text contrast is at least 4.5:1, including the greeting over the brightest moment of the aura. Primary button text on its gradient is 7:1 or better.
- A button or chip drawn smaller than 48 x 48 dp is still touched on at least that much.
- With text up to twice its size, buttons and chips grow instead of cutting their words: a height around a line of text is a least height. The meal and day table shortens a label that does not fit.
- Every icon-only control has a label. Examples: "Add food to Breakfast", "Breakfast nutrition", "Daily summary", "Scan nutrition label", "Basket, N items", "Previous day", "Next day", "Choose a day", and the tab names.
- Macro rings read as "Protein: 27 of 125 g", and the calories as "776 of 2,000 kcal".
- Swipe rows offer Copy and Delete in the actions menu, as a screen reader cannot swipe them open.
- A message with a button says its button ("Entry deleted. Undo"). It stays as long as the phone's accessibility setting asks, up to 2 minutes, and a tap beside the button does not dismiss it.
- The consistency grid is drawn as one picture. While an accessibility service is on, each day is also a labelled, tappable spot.

## 11. Home-screen widget

The widget keeps the app's text and layout, restyled dark:
- the "MACROBASE" title and the date;
- the kcal eaten and the kcal remaining;
- the calorie bar with its percentage;
- one line of protein, carbs and fat against their targets.

When the figures cannot be read it keeps the last ones, and it says "Tap to open MacroBase" when it has none. It never draws a made-up target.

## 12. Rules that apply to every screen

From AGENTS.md:
- Displayed nutrient, calorie and percent values use `roundToInt()`, never `.toInt()`.
- Every `String.format` passes `Locale.US`.
- Kotlin string literals use Unicode escapes for non-ASCII characters.
- A missing nutrient shows "-"; a real zero shows "0.0 g".
- Whole numbers have a thousands separator (`wholeNumber`), energy is always "kcal", dates come from `AppDates` ("Wed, 9 Dec", with the year only when it is another year), and times follow the phone's 12 or 24 hour setting.

## 13. Stats

Six views, in the dock's view switch. Stats opens on the view and ranges it was left on (kept in preferences, not in backups). A range chip lights on the tap; the old figures stay, dimmed after 300 ms, until the new ones arrive. Figures kept from before a restore or a change made elsewhere show dimmed too.

| View | Shows |
|---|---|
| Calendar | A month of days in the calendar colours, with days on target and days missed |
| Weight | Trend, change and pace; a chart of weigh-ins with the trend and the goal line. The Weight screen shows the same tiles and chart |
| Consistency | The score, calories per day (per week from 6 months), and the grid. Days before the first food with calories are neither eligible nor missed |
| Averages | Calories against target, the macro split, then calories by meal, other nutrients, most logged foods and water |
| Patterns | Findings with the numbers behind them, and calories by weekday |
| Rank history | RR over time, by season |

Weight figures:
- The trend smooths by time: each weigh-in moves it 1 - 0.9^days of the way, so weekly and daily weighers get the same trend.
- The pace is the straight-line slope of the last 28 days of weigh-ins. When those hold fewer than 6 and cannot tell on their own, it reaches back up to 12 weeks and says so; weeks that contradict the last 28 days never set the pace. It reads "Steady" under 0.05 kg a week, and "Not clear yet" when the change is within the weigh-ins' own scatter.
- "At this pace: around ..." shows only for a clear pace toward the goal with at least 3 weigh-ins over 14 days, and never for today or a day gone by.

"On target" means over 85% and up to 105% of the day's calorie target (`CalendarPerformanceConfig`).

## 14. Adding food

- **Search, empty:** up to 6 usuals first (the foods and recipes logged most in the last 60 days, at least twice), then your custom foods, then the recent ones. A food opens with the serving and amount it was last logged with; another serving starts at 1 again.
- **Quick calories:** calories, then a name and macros if known. A blank macro says it is saved as 0 g. It goes through the basket like any food, and logging says the meal and day.
- **Scan barcode:** the camera's picture in a rounded panel with a frame to hold the barcode in, a flash button when the camera has one, and a field for the number below. Without a camera, or without its permission, the panel says so and the field still works. A wrong check digit is named. A number no food has offers "Scan the label", "Create food" and "Try another barcode"; the new food keeps the number.
- **Recipe:** "Servings" and "Grams" chips in its log sheet once the recipe has a cooked weight. Changing between them starts at one serving.
- **Profile, Maintenance calories:** an estimate from the last 28 days, what it is based on, and "Use this", which only fills the field. Without one, what is missing ("Log 6 more days for your own estimate").

## 15. Saying what happened

- A finished action shows one short line in the message pill ("Logged to Breakfast", "Added to basket" with "View", "Breakfast moved to Lunch") with a confirm vibration. It shows only after the write succeeded.
- The newest message replaces the one on screen, except an Undo: only the next delete's Undo replaces that.
- What is in the basket is always logged, as it was staged. A food since renamed, deleted or replaced by a restore is logged without its link, never dropped and never against another food.
- A failed write shows the "Not saved" dialog with a reject vibration. A screen that cannot read what it should edit says so in place, with "Try again".
