package com.activebook.autoclick.app.service.overlay

import com.activebook.autoclick.app.domain.geometry.ScreenRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelPlacementTest {
    private val area = ScreenRect(0f, 96f, 1080f, 2366f)
    private val gap = 24 // 8 dp at 3x density

    @Test
    fun rightEdgeHand_placesControlsLeftOfHandWithGapAndCentred() {
        val hand = ScreenRect(948f, 602f, 1068f, 722f) // 40 dp hand hugging right edge
        val (x, y) = PanelPlacement.position(hand, area, panelWidth = 408, panelHeight = 120, gap = gap)
        assertEquals(948 - 24 - 408, x) // 516
        assertEquals(602, y) // 662 - 60
        assertEquals(hand.left - x, gap + 408f)
    }

    @Test
    fun rightEdgeHand_placesSettingsLeftOfHandWithGapAndCentred() {
        val hand = ScreenRect(948f, 602f, 1068f, 722f)
        val settingsW = 600 // 200 dp
        val settingsH = 726 // measured height
        val (x, y) = PanelPlacement.position(hand, area, settingsW, settingsH, gap)
        assertEquals(948 - 24 - 600, x) // 324: 192 px left of where 136 dp controls sit (516)
        assertEquals((662 - settingsH / 2f).toInt(), y)
        assertTrue(x + settingsW < hand.left) // never overlaps the hand
    }

    @Test
    fun leftEdgeHand_placesSettingsRightOfHandWithGapAndCentred() {
        val hand = ScreenRect(12f, 600f, 132f, 720f)
        val settingsW = 600
        val settingsH = 726
        val (x, y) = PanelPlacement.position(hand, area, settingsW, settingsH, gap)
        assertEquals(132 + 24, x) // 156: to the right of the hand
        assertEquals((660 - settingsH / 2f).toInt(), y)
        assertEquals(x - hand.right, gap.toFloat())
    }

    @Test
    fun nearTopAndBottom_clampsVerticallyInsideUsableArea() {
        val topHand = ScreenRect(948f, 96f, 1068f, 216f)
        assertEquals(area.top.toInt(), PanelPlacement.position(topHand, area, 600, 726, gap).second)

        val bottomHand = ScreenRect(948f, 2246f, 1068f, 2366f)
        val yBottom = PanelPlacement.position(bottomHand, area, 600, 726, gap).second
        assertEquals(area.bottom.toInt() - 726, yBottom)
    }

    @Test
    fun leftEdgeHand_placesControlsRightOfHandWithGapAndCentred() {
        val hand = ScreenRect(12f, 600f, 132f, 720f)
        val (x, y) = PanelPlacement.position(hand, area, panelWidth = 408, panelHeight = 120, gap = gap)
        assertEquals(132 + 24, x)
        assertEquals(600, y)
        assertEquals(x - hand.right, gap.toFloat())
    }

    @Test
    fun settingsHeightChange_recentresVerticallyOnSameHand() {
        val hand = ScreenRect(948f, 900f, 1068f, 1020f)
        val width = 600
        val (tapX, tapY) = PanelPlacement.position(hand, area, width, panelHeight = 960, gap = gap)
        val (scrollX, scrollY) = PanelPlacement.position(hand, area, width, panelHeight = 660, gap = gap)

        assertEquals(tapX, scrollX)
        assertEquals(hand.left - gap - width, tapX.toFloat())
        assertEquals(hand.center.y.toInt(), tapY + 960 / 2)
        assertEquals(hand.center.y.toInt(), scrollY + 660 / 2)
    }

    @Test
    fun emptyAreaOrBubble_fallsBackToBubbleOrigin() {
        val hand = ScreenRect(100f, 200f, 220f, 320f)
        val emptyArea = ScreenRect(0f, 0f, 0f, 0f)
        assertEquals(100 to 200, PanelPlacement.position(hand, emptyArea, 600, 726, gap))

        val emptyBubble = ScreenRect(50f, 60f, 50f, 60f)
        assertEquals(50 to 60, PanelPlacement.position(emptyBubble, area, 600, 726, gap))
    }

    @Test
    fun panelNearCenter_clampsHorizontallyInsideArea() {
        val nearCenterRight = ScreenRect(540f, 600f, 660f, 720f)
        val (xLeft, _) = PanelPlacement.position(nearCenterRight, area, panelWidth = 600, panelHeight = 726, gap = gap)
        assertEquals(area.left.toInt(), xLeft)

        val nearCenterLeft = ScreenRect(420f, 600f, 540f, 720f)
        val (xRight, _) = PanelPlacement.position(nearCenterLeft, area, panelWidth = 600, panelHeight = 726, gap = gap)
        assertEquals(area.right.toInt() - 600, xRight)
    }
}
