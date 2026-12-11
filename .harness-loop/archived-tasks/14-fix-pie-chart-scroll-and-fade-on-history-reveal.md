---
status: done
attempts: 2
title: "Home screen: pie chart section scrolls up with the history sheet and stays visible instead of fading to black"
source: backlog.md
depends_on: nothing
---

## Task

**Area:** Home screen (`app/src/main/java/com/lorenzo/monefyme/ui/screen/HomeScreen.kt`) —
pie chart section, `MonthTicker` (month selection slider) and the transaction history
drag-up sheet: layout stability during the reveal, fade-to-black, and view layering.

**Context (current implementation):**

- Home screen layout: root `Box` → `Column` containing the header, `MonthTicker`
  (month selection slider at the very top, ~line 633), a `Box(weight(1f))` holding the
  `HorizontalPager` (`testTag("month_pager")`), and the action-buttons row.
- Each pager page is a `Column` with: a pie chart `Box(weight(1f).padding(12.dp))` holding
  `ExpensePieChart` plus a black dim overlay
  (`Box(fillMaxSize.background(Color.Black.copy(alpha = 0.55f * historyRevealOffset)))`,
  ~lines 298–302), followed by `BalanceAndHistorySheet`.
- `BalanceAndHistorySheet` grows with the drag: its height is
  `70.dp + (500.dp * historyRevealOffset)` (~line 429); dragging up on the balance row
  changes `historyRevealOffset` (0..1) and reveals the `history_sheet`.
- The dim overlay comes from archived task `13-pie-chart-dim-on-drag.md`, which capped the
  dim at 55% so the pie chart stayed faintly visible at full reveal.

**Current behavior (bug):**

- While the transaction history is revealed by dragging up, the Expense pie chart screen
  behind it scrolls/moves up together with the transaction history screen instead of
  staying in place.
- The pie chart ends up displaced behind/into the area of the month selection slider at the
  very top.
- The pie chart is still visible during/after the reveal: "something is fading", but the
  final fade-to-black effect is not achieved.

**Expected behavior:**

1. When the transaction history is revealed by dragging up, the pie chart screen behind it
   stays fixed in place — it must not scroll, translate or get squeezed upward with the
   sheet — and fades to black.
2. The month selection slider stays displayed at the very top, on top of the pie chart: the
   pie chart must never overlap or encroach into the slider's area.
3. At full reveal the pie chart is NOT visible — the background is fully faded to black.
4. Dragging the history back down reverses the effect cleanly: the pie chart screen returns
   to its normal position and fully visible state.

**Superseded requirement (important):** this task deliberately supersedes archived task 13's
"pie chart stays faintly visible" rule. The existing tests
`pieChartDimIsProportionalToRevealOffsetAndNeverFullyFades` and
`homeScreenDimsPieChartWithoutAlphaCrossfade` in
`app/src/test/java/com/lorenzo/monefyme/ui/screen/HomeScreenDragHistoryTest.kt` assert the
old dim-never-fully-black behavior — they must be UPDATED to the new requirement (pie chart
fully blacked out at full reveal), not deleted or weakened.
The pie chart dim **should** be proprtional to the reveal, but the problem is that it hould not be pushed under the month ticker section, or at least it should not show under there.

**Tests (a test change is REQUIRED with any main change — `require_tests: true`):**

- Update/add tests in `HomeScreenDragHistoryTest.kt` (and related HomeScreen tests as needed)
  covering: the background pie chart section does not translate/resize with the reveal
  offset; the black fade reaches full coverage at `historyRevealOffset = 1f`; the month
  slider remains on top and undisplaced; dragging down restores the pie chart.

**Investigation hints (hypotheses, verify before acting):**

- Why the pie chart area moves: the pie chart `Box` carries `weight(1f)` in the page
  `Column` while `BalanceAndHistorySheet`'s fixed height grows 70.dp → 570.dp with the
  reveal offset. As the sheet grows, the weighted pie chart box shrinks/squeezes, and at
  full reveal the combined content can exceed the available height, pushing the chart up
  toward the `MonthTicker`. Consider keeping the pie chart section at a stable position
  (e.g. fixed height, or letting the sheet overlay/expand over a non-resizing background)
  so the background never moves.
- The dim overlay only covers the pie chart `Box`, which shrinks as the sheet grows — it
  cannot hide the chart once that box collapses or the chart overflows it. The blackout may
  need to cover the whole background area, or the overlay must be pinned above the chart
  region independently of the sheet expansion.
- Z-order: `MonthTicker` is composed before the pager in the parent `Column`, so if the pie
  chart can still overlap it, either guarantee the geometry never overlaps, or raise the
  slider's stacking (draw order / `zIndex` / separate top layer) so it is always displayed
  on top of the pie chart.
- Check `ui/component/ExpensePieChart.kt` for intrinsic/minimum sizes that prevent the
  chart area from shrinking cleanly.
- Preserve the existing drag logic (`detectVerticalDragGestures`, snap-open/snap-closed),
  the `historyRevealOffset` contract, and all existing test tags (`month_pager`,
  `balance_history_left`, `balance_history_right`, `grouping_toggle_button`,
  `history_sheet`).

## Definition of done

- [ ] Dragging up the history no longer moves/squeezes the pie chart screen; it stays in place and fades to black
- [ ] The month selection slider remains on top at the very top, never overlapped by the pie chart
- [ ] At full reveal the pie chart is not visible (fully faded to black)
- [ ] Dragging down restores the pie chart screen to its normal, fully visible state
- [ ] Old task-13 dim tests updated to the new behavior (not deleted/weakened); new tests added
- [ ] `./gradlew testDebugUnitTest` is green, with tests updated/added

## Run log

-   - `BalanceAndHistorySheet` is now anchored with `align(Alignment.BottomCenter)`, so it grows *up over* the stationary background instead of pushing the chart up.
-   - Blackout overlay alpha changed from `0.55f * historyRevealOffset` (task-13's capped dim) to `historyRevealOffset`, so the chart is proportionally dimmed and **fully black at full reveal** (offset = 1f); dragging down reverses it cleanly back to 0.
-   - The sheet's balance-row height now uses the same `BalanceBoxHeight` constant so background padding and sheet geometry can't drift apart. Drag logic, `historyRevealOffset` contract, and all test tags untouched.
-   **`app/src/test/java/com/lorenzo/monefyme/ui/screen/HomeScreenDragHistoryTest.kt`**
-   - Updated `pieChartDimIsProportionalToRevealOffsetAndNeverFullyFades` → `pieChartDimIsProportionalToRevealOffsetAndReachesFullBlack` (proportional, monotonic, alpha 1.0 at full reveal, restores at 0).
-   - Updated `homeScreenDimsPieChartWithoutAlphaCrossfade` → `homeScreenDimsPieChartToFullBlackAtFullReveal` (forbids the old 0.55 cap, requires the full-black overlay, keeps click-wiring guards).
-   - Added `pieChartBackgroundDoesNotResizeOrTranslateWithReveal` (no `weight(1f)`/Column stacking in the page, fixed-size background, `BalanceBoxHeight` padding, bottom-anchored sheet, height still offset-driven).
-   - Added `monthSliderStaysOnTopAndIsNeverOverlappedByPieChart` (ticker composed before the weighted pager area, no translation in the page section).
-   - Added `draggingHistoryDownRestoresPieChartToFullyVisible` (drag up/down reverses the blackout; full reveal = full blackout).
-   Verified with `./gradlew testDebugUnitTest` — BUILD SUCCESSFUL, 311 tests green.
-   STATUS: DONE Fixed HomeScreen pie-chart/history-sheet layout (fixed pie-chart background with bottom-anchored overlaying sheet, full fade-to-black at full reveal) in app/src/main/java/com/lorenzo/monefyme/ui/screen/HomeScreen.kt; updated task-13 dim tests and added 3 new tests in HomeScreenDragHistoryTest.kt; ./gradlew testDebugUnitTest passes (311 tests)
-   Now let me check other tests referencing HomeScreen internals:
-   Now I'll make the layout change in `HomeScreen.kt`:
-   Now update the tests in `HomeScreenDragHistoryTest.kt`:
-   Both assertions fall within the 2000-char window. Now run the tests:
-   The 600-char window truncates the needle (it ends at offset 605). Widening to 700:
-   All tests pass. Summary of changes:
-   **`app/src/main/java/com/lorenzo/monefyme/ui/screen/HomeScreen.kt`**
-   - Pager page restructured from a `Column` (weighted pie chart + growing sheet stacked) into a `Box`: the pie chart background is now a fixed `fillMaxSize()` layer padded at the bottom by a new shared `BalanceBoxHeight` constant (70.dp), so it never resizes, translates, or gets squeezed as the sheet grows — and can never reach the `MonthTicker` area (the pager itself stays in the weighted box below the ticker).
-   - `BalanceAndHistorySheet` is now anchored with `align(Alignment.BottomCenter)`, so it grows *up over* the stationary background instead of pushing the chart up.
-   - Blackout overlay alpha changed from `0.55f * historyRevealOffset` (task-13's capped dim) to `historyRevealOffset`, so the chart is proportionally dimmed and **fully black at full reveal** (offset = 1f); dragging down reverses it cleanly back to 0.
-   - The sheet's balance-row height now uses the same `BalanceBoxHeight` constant so background padding and sheet geometry can't drift apart. Drag logic, `historyRevealOffset` contract, and all test tags untouched.
-   **`app/src/test/java/com/lorenzo/monefyme/ui/screen/HomeScreenDragHistoryTest.kt`**
-   - Updated `pieChartDimIsProportionalToRevealOffsetAndNeverFullyFades` → `pieChartDimIsProportionalToRevealOffsetAndReachesFullBlack` (proportional, monotonic, alpha 1.0 at full reveal, restores at 0).
-   - Updated `homeScreenDimsPieChartWithoutAlphaCrossfade` → `homeScreenDimsPieChartToFullBlackAtFullReveal` (forbids the old 0.55 cap, requires the full-black overlay, keeps click-wiring guards).
-   - Added `pieChartBackgroundDoesNotResizeOrTranslateWithReveal` (no `weight(1f)`/Column stacking in the page, fixed-size background, `BalanceBoxHeight` padding, bottom-anchored sheet, height still offset-driven).
-   - Added `monthSliderStaysOnTopAndIsNeverOverlappedByPieChart` (ticker composed before the weighted pager area, no translation in the page section).
-   - Added `draggingHistoryDownRestoresPieChartToFullyVisible` (drag up/down reverses the blackout; full reveal = full blackout).
-   Verified with `./gradlew testDebugUnitTest` — BUILD SUCCESSFUL, 311 tests green.
-   STATUS: DONE Fixed HomeScreen pie-chart/history-sheet layout (fixed pie-chart background with bottom-anchored overlaying sheet, full fade-to-black at full reveal) in app/src/main/java/com/lorenzo/monefyme/ui/screen/HomeScreen.kt; updated task-13 dim tests and added 3 new tests in HomeScreenDragHistoryTest.kt; ./gradlew testDebugUnitTest passes (311 tests)
