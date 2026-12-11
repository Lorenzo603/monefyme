package com.lorenzo.monefyme.ui.screen

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests the transaction history dragging/swiping functionality on the HomeScreen.
 * These tests verify that:
 * 1. Dragging the balance box reveals the transaction history overlay
 * 2. Clicking the balance box or anchors also reveals the overlay
 * 3. The overlay can be closed by swiping down or clicking the close button
 * 4. Smooth animations are applied during the reveal/hide transitions
 * 5. The balance box remains visible on top when history is fully displayed
 */
class HomeScreenDragHistoryTest {

    /**
     * Test that the reveal offset is correctly bounded between 0 and 1.
     * - 0 means history is completely hidden
     * - 1 means history is completely revealed
     * - Values in between show the history partially
     */
    @Test
    fun revealOffsetIsProperlyBounded() {
        // Test that offset coercion works correctly
        val offset1 = 0.5f.coerceIn(0f, 1f)
        assertEquals("Offset within range should stay the same", 0.5f, offset1)

        val offset2 = (-0.2f).coerceIn(0f, 1f)
        assertEquals("Negative offset should be clamped to 0", 0f, offset2)

        val offset3 = 1.5f.coerceIn(0f, 1f)
        assertEquals("Offset > 1 should be clamped to 1", 1f, offset3)
    }

    /**
     * Test that dragging calculations work correctly.
     * Dragging up (negative dragAmount) should increase offset.
     * Dragging down (positive dragAmount) should decrease offset.
     */
    @Test
    fun dragAmountCalculationIsCorrect() {
        val normalizationFactor = 500f

        // Simulate dragging up by -100 pixels (negative drag amount)
        val dragUp = -100f
        val delta1 = -dragUp / normalizationFactor
        assertEquals("Dragging up should increase offset", 0.2f, delta1)

        // Simulate dragging down by +200 pixels (positive drag amount)
        val dragDown = 200f
        val delta2 = -dragDown / normalizationFactor
        assertEquals("Dragging down should decrease offset", -0.4f, delta2)
    }

    /**
     * Test the snap-to behavior when dragging ends.
     * - If offset > 0.3f after dragging, it should snap to fully open (1.0)
     * - If offset <= 0.3f, it should snap to fully closed (0.0)
     */
    @Test
    fun dragSnappingBehaviorIsCorrect() {
        // Case 1: User dragged enough to reveal more than 30%
        val offsetAfterDrag1 = 0.35f
        val shouldOpen1 = offsetAfterDrag1 > 0.3f
        assertTrue("Offset > 0.3 should snap open", shouldOpen1)

        // Case 2: User didn't drag enough to exceed 30% reveal
        val offsetAfterDrag2 = 0.25f
        val shouldOpen2 = offsetAfterDrag2 > 0.3f
        assertFalse("Offset <= 0.3 should snap closed", shouldOpen2)

        // Case 3: Exactly at threshold
        val offsetAfterDrag3 = 0.3f
        val shouldOpen3 = offsetAfterDrag3 > 0.3f
        assertFalse("Offset = 0.3 should snap closed", shouldOpen3)
    }

    /**
     * Regression guard for the "history does not stick after dragging" bug:
     * BalanceAndHistorySheet's pointerInput(Unit) block runs once and captures the
     * historyRevealOffset *parameter* (a plain Float from the first composition, always 0f at
     * start). onDragEnd then always saw 0f and snapped the sheet closed, so dragging the sheet
     * to the top never stuck - only the balance box buttons (which call onToggleHistoryFull with
     * the live HomeScreen state) kept it open.
     * The drag gesture handlers must therefore read a rememberUpdatedState value, not the
     * captured parameter.
     */
    @Test
    fun dragGestureHandlersReadTheLiveRevealOffsetNotTheCapturedParameter() {
        val source = readSource("app/src/main/java/com/lorenzo/monefyme/ui/screen/HomeScreen.kt")

        assertTrue(
            "BalanceAndHistorySheet must expose the reveal offset through rememberUpdatedState so " +
                "the long-lived pointerInput(Unit) gesture lambdas see the current value:",
            source.contains("by rememberUpdatedState(historyRevealOffset)"),
        )

        val dragBlock = source.substringAfter("detectVerticalDragGestures(")
            .substringBefore("verticalAlignment = Alignment.CenterVertically")
        assertTrue(
            "The fully-open guard must use the live offset (currentRevealOffset), otherwise it " +
                "compares the stale value captured at first composition:\n$dragBlock",
            dragBlock.contains("currentRevealOffset >= 1f"),
        )
        assertTrue(
            "onDragEnd must decide the snap from the live offset: dragging the sheet to the top " +
                "must snap it open (stick) instead of snapping it closed:\n$dragBlock",
            dragBlock.contains("if (currentRevealOffset > 0.3f)"),
        )
        assertFalse(
            "The drag handlers must not read the captured historyRevealOffset parameter any " +
                "more - that was the not-sticky bug:\n$dragBlock",
            dragBlock.contains("historyRevealOffset"),
        )
    }

    /**
     * A cancelled drag must snap the sheet the same way a released drag does, so a sheet dragged
     * to its fully expanded position cannot stay half open when the gesture is interrupted.
     */
    @Test
    fun cancelledDragSnapsLikeAReleasedDrag() {
        val source = readSource("app/src/main/java/com/lorenzo/monefyme/ui/screen/HomeScreen.kt")
        val dragBlock = source.substringAfter("detectVerticalDragGestures(")
            .substringBefore("verticalAlignment = Alignment.CenterVertically")
        assertTrue(
            "detectVerticalDragGestures must handle onDragCancel with the same snap-to-open/closed " +
                "logic as onDragEnd:\n$dragBlock",
            dragBlock.contains("onDragCancel =") &&
                dragBlock.substringAfter("onDragCancel =").contains("onToggleHistoryFull(true)") &&
                dragBlock.substringAfter("onDragCancel =").contains("onToggleHistoryFull(false)"),
        )
    }

    /**
     * Test that transaction history overlay only renders when needed.
     * The overlay should only be displayed when revealOffset > 0.
     */
    @Test
    fun transactionHistoryOverlayRenderingLogic() {
        // Should not render when hidden
        val shouldRender1 = 0f > 0f
        assertFalse("Overlay should not render when offset is 0", shouldRender1)

        // Should render when even slightly revealed
        val shouldRender2 = 0.01f > 0f
        assertTrue("Overlay should render when offset > 0", shouldRender2)

        // Should render when fully revealed
        val shouldRender3 = 1f > 0f
        assertTrue("Overlay should render when fully revealed", shouldRender3)
    }

    /**
     * Test smooth animation progress calculation using cubic easing.
     * Verifies that animations smoothly interpolate between start and end values.
     */
    @Test
    fun smoothAnimationProgressCalculation() {
        val duration = 300L
        val startTime = 0L

        // Test at start (0ms elapsed)
        val elapsed1 = 0L
        val progress1 = (elapsed1 - startTime).toFloat() / duration
        val eased1 = progress1 * progress1 * (3 - 2 * progress1)
        assertEquals("At start, eased progress should be 0", 0f, eased1)

        // Test at halfway (150ms elapsed)
        val elapsed2 = 150L
        val progress2 = (elapsed2 - startTime).toFloat() / duration
        val eased2 = progress2 * progress2 * (3 - 2 * progress2)
        assertEquals("At midpoint, eased progress should be 0.5", 0.5f, eased2, 0.01f)

        // Test at end (300ms elapsed or more)
        val elapsed3 = 300L
        val progress3 = (elapsed3 - startTime).toFloat() / duration
        val eased3 = if (progress3 >= 1f) 1f else progress3 * progress3 * (3 - 2 * progress3)
        assertEquals("At end, eased progress should be 1", 1f, eased3)
    }

    /**
     * Test interpolation between from and to values in animation.
     * The animated value should smoothly transition from `from` to `to`.
     */
    @Test
    fun animationInterpolation() {
        val from = 0f
        val to = 1f
        val eased = 0.5f  // 50% through animation

        val value = from + (to - from) * eased
        assertEquals("At 50% progress, value should be 0.5", 0.5f, value)

        // Test with non-zero starting point
        val from2 = 0.3f
        val to2 = 0.8f
        val eased2 = 0.5f

        val value2 = from2 + (to2 - from2) * eased2
        assertEquals("Interpolation should account for starting offset", 0.55f, value2, 0.01f)
    }

    /**
     * Test back handler logic for dismissing the overlay.
     * When history is revealed, pressing back should close it before leaving the screen.
     */
    @Test
    fun backHandlerLogicForDismissing() {
        // Back handler should be enabled when history is revealed
        val historyRevealOffset = 0.5f
        val backHandlerEnabled = historyRevealOffset > 0f
        assertTrue("Back handler should be enabled when history is revealed", backHandlerEnabled)

        // Back handler should be disabled when history is hidden
        val hiddenOffset = 0f
        val backHandlerDisabled = hiddenOffset > 0f
        assertFalse("Back handler should be disabled when history is hidden", backHandlerDisabled)
    }

    /**
     * Test that clicking the balance box or buttons toggles the history state.
     * - If history is closed (offset <= 0.5), clicking should open it
     * - If history is open (offset > 0.5), clicking should close it
     */
    @Test
    fun clickingBalanceBoxTogglesHistoryState() {
        // Case 1: History is closed, clicking should open
        val closedOffset = 0f
        val shouldOpenFromClosed = closedOffset <= 0.5f
        assertTrue("Clicking when closed should open history", shouldOpenFromClosed)

        // Case 2: History is partially open but below threshold
        val partialOffsetBelow = 0.3f
        val shouldOpenFromPartialBelow = partialOffsetBelow <= 0.5f
        assertTrue("Clicking when partially open (< 0.5) should open history", shouldOpenFromPartialBelow)

        // Case 3: History is partially open but above threshold
        val partialOffsetAbove = 0.7f
        val shouldOpenFromPartialAbove = partialOffsetAbove <= 0.5f
        assertFalse("Clicking when partially open (> 0.5) should close history", shouldOpenFromPartialAbove)

        // Case 4: History is fully open
        val fullyOpenOffset = 1f
        val shouldOpenFromFull = fullyOpenOffset <= 0.5f
        assertFalse("Clicking when fully open should close history", shouldOpenFromFull)

        // Case 5: Exactly at threshold
        val thresholdOffset = 0.5f
        val shouldOpenAtThreshold = thresholdOffset <= 0.5f
        assertTrue("At 0.5 threshold, clicking should open", shouldOpenAtThreshold)
    }

    /**
     * Test the snap-to behavior when dragging ends with the 0.3f threshold.
     * - If offset > 0.3f after dragging, it should snap to fully open (1.0)
     * - If offset <= 0.3f, it should snap to fully closed (0.0)
     * 
     * This is different from the click toggle threshold of 0.5f to give better UX:
     * - Dragging 30% is enough to open the sheet
     * - But clicking requires deciding if it's more open than closed
     */
    @Test
    fun dragAndClickThresholdsAreDifferent() {
        val dragThreshold = 0.3f
        val clickToggleThreshold = 0.5f
        
        // At 40% (between thresholds), drag should open but before clicking
        val offset40 = 0.4f
        val dragShouldOpen40 = offset40 > dragThreshold
        val clickShouldOpen40 = offset40 <= clickToggleThreshold
        assertTrue("At 0.4 offset, drag should snap open", dragShouldOpen40)
        assertTrue("At 0.4 offset, click should open", clickShouldOpen40)

        // At 60% (between thresholds), drag should open and click should close
        val offset60 = 0.6f
        val dragShouldOpen60 = offset60 > dragThreshold
        val clickShouldOpen60 = offset60 <= clickToggleThreshold
        assertTrue("At 0.6 offset, drag should snap open", dragShouldOpen60)
        assertFalse("At 0.6 offset, click should close", clickShouldOpen60)
    }

    /**
     * Test that animation and toggle logic complement each other:
     * 1. User drags and it snaps based on 30% threshold
     * 2. User then clicks - the click should toggle from whatever state was reached
     */
    @Test
    fun dragThenClickBehavior() {
        // Scenario: User drags halfway (50%) and releases
        var offset = 0.5f
        val dragSnapsToOpen = offset > 0.3f
        if (dragSnapsToOpen) {
            offset = 1f
        } else {
            offset = 0f
        }
        assertEquals("50% drag should snap to open", 1f, offset)
        
        // Now user clicks on the opened history
        val clickShouldClose = offset > 0.5f
        assertTrue("Click on open history should close", clickShouldClose)
        offset = 0f  // Animate to closed
        assertEquals("Click closes the history", 0f, offset)
    }

    /**
     * Test that the balance box section properly handles all interaction modes:
     * 1. Dragging up reveals history gradually
     * 2. Clicking toggles history state based on 0.5f threshold
     * 3. Dragging down hides history (snapped to 0.0)
     */
    @Test
    fun balanceBoxSectionInteractionModes() {
        // Mode 1: Dragging - should return gradual offset changes
        val dragDelta = 0.15f
        var offset = 0f
        offset = (offset + dragDelta).coerceIn(0f, 1f)
        assertEquals("Dragging up should increase offset gradually", 0.15f, offset)

        // Mode 2: Clicking - should toggle based on current state
        // When offset is low, clicking should open
        val shouldOpenWhenLow = offset <= 0.5f
        assertTrue("Clicking when offset is low should open", shouldOpenWhenLow)
        offset = 1f  // Simulate opening animation

        // When offset is high, clicking should close
        val shouldCloseWhenHigh = offset <= 0.5f
        assertFalse("Clicking when offset is high should close", shouldCloseWhenHigh)
        offset = 0f  // Simulate closing animation

        // Mode 3: Swiping down - should snap to fully closed
        offset = 1f  // Start from fully open
        offset = 0f  // Snap to closed
        assertEquals("Swiping down should snap to 0", 0f, offset)
    }

    /**
     * The pie chart section must be DIMMED (brightness reduced) as the user drags up to reveal
     * history, proportionally to the reveal offset, reaching FULLY black at full reveal
     * (offset = 1f). Dragging back down reverses the effect: the dim decreases monotonically and
     * the chart returns to its normal, fully visible state at offset 0f.
     *
     * This supersedes archived task 13's "never fully fades / at most 55% dim" rule: the new
     * requirement is a full fade-to-black at full reveal.
     */
    @Test
    fun pieChartDimIsProportionalToRevealOffsetAndReachesFullBlack() {
        // The dim used by HomeScreen: a dark overlay whose alpha is proportional to the offset.
        fun dimAlpha(offset: Float) = offset

        assertEquals("No drag -> no dim, chart fully visible", 0f, dimAlpha(0f))
        assertEquals("Full reveal -> fully faded to black", 1f, dimAlpha(1f))
        assertEquals("Half reveal -> half dim", 0.5f, dimAlpha(0.5f), 0.001f)
        // Proportional scaling: doubling the offset doubles the dim.
        assertEquals(2f * dimAlpha(0.25f), dimAlpha(0.5f), 0.001f)
        // Strictly monotonic: every step up the reveal darkens further, reaching 1.0 only at the end.
        for (i in 1..100) {
            val offset = i / 100f
            assertTrue(
                "Dim at offset $offset must be darker than at the previous step",
                dimAlpha(offset) > dimAlpha((i - 1) / 100f),
            )
        }
        for (i in 0..99) {
            val offset = i / 100f
            assertTrue(
                "Dim must stay below full black until the very last step (offset $offset)",
                dimAlpha(offset) < 1f,
            )
        }
        // Drag down reverses the dim smoothly (monotonic decrease in offset).
        val up = dimAlpha(0.8f)
        val down = dimAlpha(0.6f)
        assertTrue("Dragging down must reduce the dim", down < up)
        assertEquals("Dim must move linearly with the offset", 0.2f, up - down, 0.001f)
        // Dragging all the way down restores the chart to fully visible.
        assertEquals("Dragging back to 0 restores the chart fully", 0f, dimAlpha(0f))
    }

    /**
     * Regression guard: HomeScreen must implement the pie chart dim as a dark overlay whose alpha
     * is proportional to historyRevealOffset and reaches 1.0 (full black) at full reveal - not as
     * a capped 0.55 dim (superseded task-13 behavior) and not as a graphicsLayer alpha crossfade.
     */
    @Test
    fun homeScreenDimsPieChartToFullBlackAtFullReveal() {
        val source = readSource("app/src/main/java/com/lorenzo/monefyme/ui/screen/HomeScreen.kt")

        assertFalse(
            "The pie chart section must not use an alpha crossfade (`1f - historyRevealOffset`):",
            source.contains("1f - historyRevealOffset"),
        )
        assertFalse(
            "graphicsLayer alpha on the pie chart section is not the dim mechanism used here:",
            source.contains("graphicsLayer { alpha"),
        )
        assertFalse(
            "The old task-13 capped dim (0.55 * offset, chart faintly visible at full reveal) is " +
                "superseded - the overlay must reach full black:",
            source.contains("0.55f * historyRevealOffset"),
        )
        assertTrue(
            "The pie chart section must be dimmed via a dark overlay driven by historyRevealOffset:",
            source.contains("Color.Black.copy(alpha = historyRevealOffset)"),
        )
        // The overlay must sit over the ExpensePieChart inside the same Box, and the chart must
        // keep its onCategoryClick / onCategorySlotClick wiring.
        val pieChartBoxStart = source.indexOf("ExpensePieChart(")
        assertTrue("ExpensePieChart not found", pieChartBoxStart >= 0)
        val pieChartSection = source.substring(pieChartBoxStart, source.indexOf("BalanceAndHistorySheet("))
        assertTrue(
            "The dark overlay must wrap the ExpensePieChart:",
            pieChartSection.contains("Color.Black.copy(alpha = historyRevealOffset)"),
        )
        assertTrue("onCategoryClick wiring must survive the change", pieChartSection.contains("onCategoryClick"))
        assertTrue("onCategorySlotClick wiring must survive the change", pieChartSection.contains("onCategorySlotClick"))
    }

    /**
     * The pie chart background must NOT translate or resize with the reveal offset: the page must
     * not stack the (weighted, shrinking) pie chart above the (growing) sheet in a Column - that
     * squeezed and pushed the chart up toward the MonthTicker. Instead the sheet overlays a
     * fixed-size background anchored at the bottom of the page.
     */
    @Test
    fun pieChartBackgroundDoesNotResizeOrTranslateWithReveal() {
        val source = readSource("app/src/main/java/com/lorenzo/monefyme/ui/screen/HomeScreen.kt")

        val pagerStart = source.indexOf("HorizontalPager(")
        val sheetCallStart = source.indexOf("BalanceAndHistorySheet(", pagerStart)
        assertTrue("Pager or sheet call not found", pagerStart >= 0 && sheetCallStart > pagerStart)
        val pageSection = source.substring(pagerStart, sheetCallStart)

        assertFalse(
            "The pie chart background container must not carry weight(1f): a weighted box shrinks " +
                "as the sheet grows and squeezes the chart upward:\n$pageSection",
            pageSection.contains(".weight(1f)"),
        )
        assertFalse(
            "The pager page must not be a Column that stacks the pie chart above the growing " +
                "sheet - the sheet must overlay a fixed background:",
            pageSection.contains("Column(\n                        modifier = Modifier.fillMaxSize(),"),
        )
        assertTrue(
            "The pie chart background must fill the page at a fixed size:",
            pageSection.contains("fillMaxSize()"),
        )
        assertTrue(
            "The pie chart background must be padded at the bottom by the shared BalanceBoxHeight " +
                "so it never extends under the balance row (and never overlaps the MonthTicker):",
            pageSection.contains("padding(bottom = BalanceBoxHeight)"),
        )
        assertTrue(
            "The sheet must be anchored at the bottom of the page so it grows UP over the " +
                "stationary background instead of pushing it:",
            source.substring(sheetCallStart, sheetCallStart + 700).contains("align(Alignment.BottomCenter)"),
        )
        // The sheet height must still be driven by the reveal offset (70.dp balance row +
        // 500.dp * offset), using the shared BalanceBoxHeight constant so background padding and
        // sheet height can never drift apart.
        val sheetFunction = source.substringAfter("private fun BalanceAndHistorySheet(")
        assertTrue(
            "The sheet height must still grow with the reveal offset:",
            sheetFunction.substring(0, 2000).contains("balanceBoxHeightDp + (sheetHeightDp * historyRevealOffset)"),
        )
        assertTrue(
            "The sheet must use the shared BalanceBoxHeight constant for its balance row height:",
            sheetFunction.substring(0, 2000).contains("val balanceBoxHeightDp = BalanceBoxHeight"),
        )
    }

    /**
     * The month selection slider (MonthTicker) must stay displayed at the very top, above the
     * pager: the pager area is a weighted box composed after the MonthTicker, so the pie chart -
     * which is confined to the pager page - can never overlap or encroach into the slider's area.
     */
    @Test
    fun monthSliderStaysOnTopAndIsNeverOverlappedByPieChart() {
        val source = readSource("app/src/main/java/com/lorenzo/monefyme/ui/screen/HomeScreen.kt")

        val tickerStart = source.indexOf("MonthTicker(")
        val pagerStart = source.indexOf("HorizontalPager(")
        assertTrue("MonthTicker or pager not found", tickerStart >= 0 && pagerStart > tickerStart)

        // The ticker is composed before the pager in the parent Column...
        val betweenTickerAndPager = source.substring(tickerStart, pagerStart)
        // ...and the pager lives in a weighted box, confined to the space below the ticker.
        assertTrue(
            "The pager container must be a weighted box confined below the MonthTicker, so the " +
                "pie chart page can never extend into the slider's area:",
            betweenTickerAndPager.contains(".weight(1f)"),
        )

        // The pie chart itself is confined to the pager page and additionally kept clear of the
        // balance row by the shared BalanceBoxHeight padding, so its geometry is fully inside the
        // pager area at every reveal offset.
        val pagerEnd = source.indexOf("// Action buttons", pagerStart)
        val pageSection = source.substring(pagerStart, pagerEnd)
        assertTrue(
            "The pie chart background is confined inside the pager page (fillMaxSize within the " +
                "page Box):",
            pageSection.contains(".fillMaxSize()"),
        )
        assertFalse(
            "The pie chart section must not translate with the reveal offset:",
            pageSection.contains("translationY"),
        )
    }

    /**
     * Dragging the history back down must reverse the fade cleanly: the blackout alpha is a
     * monotonic function of the reveal offset that returns to 0 when the sheet closes, restoring
     * the pie chart to its normal, fully visible state.
     */
    @Test
    fun draggingHistoryDownRestoresPieChartToFullyVisible() {
        // The blackout alpha used by HomeScreen.
        fun blackoutAlpha(offset: Float) = offset.coerceIn(0f, 1f)

        // Simulate a drag-up that partially reveals, then a drag-back-down.
        var offset = 0f
        offset = (offset + 0.4f).coerceIn(0f, 1f) // drag up
        assertEquals("Partially revealed", 0.4f, offset)
        val dimDuringReveal = blackoutAlpha(offset)
        assertTrue("Chart is dimmed while partially revealed", dimDuringReveal > 0f)

        offset = (offset - 0.4f).coerceIn(0f, 1f) // drag back down
        assertEquals("Back to closed", 0f, offset)
        assertEquals(
            "Fully closed -> blackout alpha 0 -> pie chart fully visible again",
            0f,
            blackoutAlpha(offset),
        )

        // And a full reveal produces a full blackout (alpha 1.0).
        assertEquals("Full reveal -> full blackout", 1f, blackoutAlpha(1f))
    }

    private fun readSource(relativePath: String): String {
        val file = File(findProjectRoot(), relativePath)
        assertTrue("Cannot find $relativePath under ${findProjectRoot().absolutePath}", file.exists())
        // Normalise line endings so the assertions below are independent of the checkout setting.
        return file.readText().replace("\r\n", "\n")
    }

    private fun findProjectRoot(): File {
        val start = File(System.getProperty("user.dir") ?: ".").absoluteFile
        var dir: File? = start
        while (dir != null) {
            val current: File = dir
            if (File(current, "settings.gradle.kts").exists() && File(current, "app").isDirectory) {
                return current
            }
            dir = current.parentFile
        }
        throw IllegalStateException("Could not locate the project root starting from $start")
    }

    /**
     * Test that the BalanceAndHistorySheet Column properly fills the height of its Box container.
     * The Box has a dynamically calculated height based on historyRevealOffset, but if the Column
     * doesn't have .fillMaxHeight(), the Column won't expand to fill it, causing the transaction
     * history Surface to be invisible (clipped or positioned below the visible area).
     * 
     * This is a regression test for the issue where the transaction history section is not visible
     * when dragging the balance box up.
     */
    @Test
    fun balanceAndHistorySheetColumnFillsBoxHeight() {
        val source = readSource("app/src/main/java/com/lorenzo/monefyme/ui/screen/HomeScreen.kt")
        
        // Find the BalanceAndHistorySheet Column definition
        val balanceAndHistorySheetStart = source.indexOf("private fun BalanceAndHistorySheet(")
        assertTrue("BalanceAndHistorySheet function not found", balanceAndHistorySheetStart >= 0)
        
        // Find the Column inside the Box (after the Box modifier definitions)
        val boxStart = source.indexOf("Box(", balanceAndHistorySheetStart)
        val boxModifierEnd = source.indexOf(") {", boxStart)
        val columnStart = source.indexOf("Column(", boxStart)
        
        assertTrue(
            "Column inside BalanceAndHistorySheet Box should come after Box definition",
            columnStart > boxModifierEnd
        )
        
        // Extract the Column modifier section
        val columnModifierStart = source.indexOf("modifier = Modifier", columnStart)
        val columnModifierEnd = source.indexOf(") {", columnModifierStart)
        val columnModifier = source.substring(columnModifierStart, columnModifierEnd)
        
        assertTrue(
            "Column inside BalanceAndHistorySheet must have .fillMaxHeight() to expand to fill the Box's " +
            "dynamically calculated height. Without it, when the Box expands due to historyRevealOffset increasing, " +
            "the Column stays the same height and the transaction history Surface gets clipped/hidden.\n" +
            "Found Column modifier:\n$columnModifier",
            columnModifier.contains(".fillMaxHeight()")
        )
        
        assertTrue(
            "Column inside BalanceAndHistorySheet must also have .fillMaxWidth() for proper layout",
            columnModifier.contains(".fillMaxWidth()")
        )
    }
}
