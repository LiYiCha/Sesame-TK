package fansirsqi.xposed.sesame.hook.captcha

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PuzzleSliderGeometryTest {

    @Test
    fun rejectsInvalidGeometry() {
        assertFalse(PuzzleSliderGeometry.map(-1, 10f, 100f).success)
        assertFalse(PuzzleSliderGeometry.map(50, Float.NaN, 100f).success)
        assertFalse(PuzzleSliderGeometry.map(50, 10f, Float.POSITIVE_INFINITY).success)
        assertFalse(PuzzleSliderGeometry.map(50, 100f, 100f).success)
        assertFalse(PuzzleSliderGeometry.map(50, 120f, 100f).success)
    }

    @Test
    fun mapsWithinTrackWithoutClamping() {
        val m = PuzzleSliderGeometry.map(180, 100f, 600f)
        assertTrue(m.success)
        assertFalse(m.clamped)
        assertEquals(180f, m.touchDistance, 0.001f)
        assertEquals(280f, m.endX, 0.001f)
        assertEquals(500f, m.trackTravel, 0.001f)
    }

    @Test
    fun clampsDisplacementExceedingTrackTravel() {
        val m = PuzzleSliderGeometry.map(900, 100f, 500f)
        assertTrue(m.success)
        assertTrue(m.clamped)
        assertEquals(400f, m.touchDistance, 0.001f)
        assertEquals(500f, m.endX, 0.001f)
    }
}
