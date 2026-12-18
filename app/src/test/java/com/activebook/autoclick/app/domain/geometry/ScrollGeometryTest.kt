package com.activebook.autoclick.app.domain.geometry

import com.activebook.autoclick.app.domain.model.ScrollDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrollGeometryTest {

    private val portrait = ScreenRect(0f, 0f, 1080f, 1920f)
    private val landscape = ScreenRect(0f, 0f, 2400f, 1080f)
    private val inset = ScreenRect(0f, 200f, 1080f, 2200f)

    @Test
    fun `down means the page moves down, so the finger swipes up`() {
        val swipe = ScrollGeometry.swipeFor(ScrollDirection.DOWN, portrait)
        assertEquals(540f, swipe.from.x, 0.01f)
        assertEquals(540f, swipe.to.x, 0.01f)
        assertTrue("down: finger travels from below the centre to above", swipe.from.y > swipe.to.y)
        assertEquals(1440f, swipe.from.y, 0.01f)
        assertEquals(480f, swipe.to.y, 0.01f)
    }

    @Test
    fun `up means the finger swipes down`() {
        val swipe = ScrollGeometry.swipeFor(ScrollDirection.UP, portrait)
        assertEquals(480f, swipe.from.y, 0.01f)
        assertEquals(1440f, swipe.to.y, 0.01f)
        assertTrue(swipe.from.y < swipe.to.y)
        assertEquals(swipe.from.x, swipe.to.x, 0.01f)
    }

    @Test
    fun `right means the finger swipes left`() {
        val swipe = ScrollGeometry.swipeFor(ScrollDirection.RIGHT, portrait)
        assertEquals(960f, swipe.from.y, 0.01f)
        assertEquals(960f, swipe.to.y, 0.01f)
        assertTrue(swipe.from.x > swipe.to.x)
        assertEquals(810f, swipe.from.x, 0.01f)
        assertEquals(270f, swipe.to.x, 0.01f)
    }

    @Test
    fun `left means the finger swipes right`() {
        val swipe = ScrollGeometry.swipeFor(ScrollDirection.LEFT, portrait)
        assertEquals(270f, swipe.from.x, 0.01f)
        assertEquals(810f, swipe.to.x, 0.01f)
        assertTrue(swipe.from.x < swipe.to.x)
        assertEquals(swipe.from.y, swipe.to.y, 0.01f)
    }

    @Test
    fun `every direction is centred on the usable area and spans its central half`() {
        ScrollDirection.entries.forEach { direction ->
            val swipe = ScrollGeometry.swipeFor(direction, portrait)
            val midX = (swipe.from.x + swipe.to.x) / 2f
            val midY = (swipe.from.y + swipe.to.y) / 2f
            assertEquals("$direction midpoint x", portrait.center.x, midX, 0.01f)
            assertEquals("$direction midpoint y", portrait.center.y, midY, 0.01f)

            val dx = kotlin.math.abs(swipe.to.x - swipe.from.x)
            val dy = kotlin.math.abs(swipe.to.y - swipe.from.y)
            when (direction) {
                ScrollDirection.LEFT, ScrollDirection.RIGHT ->
                    assertEquals("$direction span", portrait.width * 0.5f, dx, 0.01f)
                ScrollDirection.UP, ScrollDirection.DOWN ->
                    assertEquals("$direction span", portrait.height * 0.5f, dy, 0.01f)
            }
        }
    }

    @Test
    fun `every direction stays inside the usable area with a quarter clear of each edge`() {
        listOf(portrait, landscape, inset).forEach { area ->
            ScrollDirection.entries.forEach { direction ->
                val swipe = ScrollGeometry.swipeFor(direction, area)
                listOf(swipe.from, swipe.to).forEach { point ->
                    assertTrue("$direction x=${point.x} in ${area.left}..${area.right}", point.x >= area.left && point.x <= area.right)
                    assertTrue("$direction y=${point.y} in ${area.top}..${area.bottom}", point.y >= area.top && point.y <= area.bottom)
                }
                // ≥ 25 % of the relevant dimension away from every edge on the swipe's axis.
                assertTrue(swipe.from.y >= area.top + area.height * 0.25f - 0.01f)
                assertTrue(swipe.to.y >= area.top + area.height * 0.25f - 0.01f)
                assertTrue(swipe.from.y <= area.bottom - area.height * 0.25f + 0.01f)
                assertTrue(swipe.to.y <= area.bottom - area.height * 0.25f + 0.01f)
                assertTrue(swipe.from.x >= area.left + area.width * 0.25f - 0.01f)
                assertTrue(swipe.to.x >= area.left + area.width * 0.25f - 0.01f)
                assertTrue(swipe.from.x <= area.right - area.width * 0.25f + 0.01f)
                assertTrue(swipe.to.x <= area.right - area.width * 0.25f + 0.01f)
            }
        }
    }

    @Test
    fun `a landscape area uses its own centre and width`() {
        val swipe = ScrollGeometry.swipeFor(ScrollDirection.LEFT, landscape)
        // Centre y = 540.
        assertEquals(540f, swipe.from.y, 0.01f)
        assertEquals(540f, swipe.to.y, 0.01f)
        // Centre x = 1200, half-span = 25 % of 2400 = 600.
        assertEquals(600f, swipe.from.x, 0.01f)
        assertEquals(1800f, swipe.to.x, 0.01f)
    }
}