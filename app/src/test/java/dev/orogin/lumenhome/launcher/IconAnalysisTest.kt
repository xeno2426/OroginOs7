package dev.orogin.lumenhome.launcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class IconAnalysisTest {
    private val size = 104

    private fun filled(color: Int) = IntArray(size * size) { color }

    private fun circle(radius: Float, colorAt: (Int, Int) -> Int): IntArray {
        val out = IntArray(size * size)
        val c = (size - 1) / 2f
        for (y in 0 until size) {
            for (x in 0 until size) {
                if (hypot(x - c, y - c) <= radius) out[y * size + x] = colorAt(x, y)
            }
        }
        return out
    }

    @Test
    fun opaqueSquareReturnsMaskOnly() {
        assertEquals(IconFill.MaskOnly, analyzeIconPixels(filled(0xFF112233.toInt()), size, size))
    }

    @Test
    fun solidEdgeCircleReturnsSolidFill() {
        val white = 0xFFFFFFFF.toInt()
        val blue = 0xFF007AFF.toInt()
        val c = (size - 1) / 2f
        val pixels = circle(48f) { x, y -> if (hypot(x - c, y - c) < 20f) blue else white }
        assertEquals(IconFill.SolidFill(white), analyzeIconPixels(pixels, size, size))
    }

    @Test
    fun coloredCircleWithInnerGlyphReturnsSolidFill() {
        val green = 0xFF25D366.toInt()
        val white = 0xFFFFFFFF.toInt()
        val c = (size - 1) / 2f
        val pixels = circle(47f) { x, y -> if (hypot(x - c, y - c) < 18f) white else green }
        assertEquals(IconFill.SolidFill(green), analyzeIconPixels(pixels, size, size))
    }

    @Test
    fun multiColorCircleReturnsScaleToCover() {
        val c = (size - 1) / 2f
        val pixels = circle(47f) { x, y ->
            when {
                x < c && y < c -> 0xFFEA4335.toInt()
                x >= c && y < c -> 0xFFFBBC05.toInt()
                x < c && y >= c -> 0xFF34A853.toInt()
                else -> 0xFF4285F4.toInt()
            }
        }
        val result = analyzeIconPixels(pixels, size, size)
        assertTrue("Expected ScaleToCover, got $result", result is IconFill.ScaleToCover)
        val scale = (result as IconFill.ScaleToCover).scale
        assertTrue("Expected scale > 1.2f, got $scale", scale > 1.2f && scale <= 1.6f)
    }

    @Test
    fun smallFloatingGlyphReturnsPlate() {
        val pixels = circle(20f) { _, _ -> 0xFF33AA55.toInt() }
        assertEquals(IconFill.Plate, analyzeIconPixels(pixels, size, size))
    }
}
