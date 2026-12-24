package app.anotelly.core.ui

import app.anotelly.core.model.PageInfo
import app.anotelly.core.model.Template
import kotlin.test.Test
import kotlin.test.assertEquals

class PalmPanTest {
    private val v = Viewport().apply {
        setLayout(List(6) { PageInfo("p$it", Template.Lined, 595f, 842f) })
        setViewSize(1000f, 800f)
    }
    private val palm = PalmPan(v, 20f)
    private fun pan(dy: Float, cutShort: Boolean, lifted: Boolean, zoom: Float = 1f): Float {
        val before = v.offsetY
        palm.begin(); v.pan(0f, dy); if (zoom != 1f) v.zoomBy(zoom, 500f, 400f)
        palm.end(cutShort, lifted)
        return v.offsetY - before
    }

    @Test fun aQuickFlickStaysWhereItWent() = assertEquals(-600f, pan(-600f, cutShort = true, lifted = true), .5f)

    @Test fun aQuickPinchStays() {
        val s = v.scale
        pan(0f, cutShort = true, lifted = true, zoom = 1.5f)
        assertEquals(s * 1.5f, v.scale, .01f)
    }

    @Test fun aPalmBeforeThePenIsTakenBack() = assertEquals(0f, pan(-600f, cutShort = true, lifted = false), .5f)

    @Test fun aTinySlipIsTakenBack() = assertEquals(0f, pan(-12f, cutShort = true, lifted = true), .5f)

    @Test fun aLongPanAlwaysStays() = assertEquals(-12f, pan(-12f, cutShort = false, lifted = false), .5f)

    @Test fun anEndWithoutABeginDoesNothing() {
        val y = v.offsetY
        palm.end(cutShort = true, lifted = false)
        assertEquals(y, v.offsetY)
    }
}
