package app.anotelly.windows

import app.anotelly.windows.input.WintabContext
import app.anotelly.windows.input.tiltOf
import app.anotelly.windows.input.wintabTilt
import kotlin.math.PI
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

class InputMathTest {
    private fun near(a: Float, b: Float, eps: Float = 0.01f) = assertTrue(abs(a - b) <= eps, "$a != $b")

    @Test
    fun wintabMapsTabletCornersToScreenWithYFlipped() {
        // 0..1000 tablet counts onto a 1920x1080 screen at (0, 0); Wintab y points up.
        val c = WintabContext(0, 0, 1000, 1000, 0, 0, 1920, 1080)
        val (x0, y0) = c.toScreen(0, 1000)
        near(x0, 0f); near(y0, 0f)
        val (x1, y1) = c.toScreen(1000, 0)
        near(x1, 1920f); near(y1, 1080f)
        val (xm, ym) = c.toScreen(500, 500)
        near(xm, 960f); near(ym, 540f)
    }

    @Test
    fun wintabKeepsSubPixelPrecision() {
        val c = WintabContext(0, 0, 100_000, 60_000, 100, 50, 1920, 1080)
        val (x, _) = c.toScreen(1, 0)
        assertTrue(x > 100f && x < 100.1f)
    }

    @Test
    fun wintabNegativeOutputExtentMeansYDown() {
        val c = WintabContext(0, 0, 1000, -1000, 0, 0, 1000, 1000)
        near(c.toScreen(0, 0).second, 0f)
        near(c.toScreen(0, 1000).second, 1000f)
    }

    @Test
    fun uprightPenHasNoTilt() {
        val (tx, ty) = wintabTilt(altitude = 900, azimuth = 1234, altitudeMax = 900, azimuthMax = 3599)
        near(tx, 0f); near(ty, 0f)
    }

    @Test
    fun wintabAzimuthEastLeansRight() {
        // 45° above the tablet, pointing to the right (azimuth 90°).
        val (tx, ty) = wintabTilt(altitude = 450, azimuth = 900, altitudeMax = 900, azimuthMax = 3599)
        near(tx, 45f, 0.1f); near(ty, 0f, 0.1f)
    }

    @Test
    fun tiltXYConvertToTiltAndAzimuth() {
        val (t, az) = tiltOf(30f, 0f)
        near(t, (PI / 6).toFloat(), 0.001f); near(az, 0f)
        val (t2, az2) = tiltOf(0f, 45f)
        near(t2, (PI / 4).toFloat(), 0.001f); near(az2, (PI / 2).toFloat(), 0.001f)
        near(tiltOf(null, null).first, 0f)
    }
}
