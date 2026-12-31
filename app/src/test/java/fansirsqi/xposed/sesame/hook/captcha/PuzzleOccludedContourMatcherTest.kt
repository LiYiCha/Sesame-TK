package fansirsqi.xposed.sesame.hook.captcha

import org.junit.Assert.assertNull
import org.junit.Test

class PuzzleOccludedContourMatcherTest {

    @Test
    fun returnsNullSafelyOnNarrowAndEmptyImages() {
        val reader = PuzzleSliderMatcherCore.PixelReader { _, _, w, h, out ->
            for (i in 0 until w * h) {
                out[i] = 0xFFFFFFFF.toInt()
            }
        }
        assertNull(PuzzleOccludedContourMatcher.estimate(100, 100, 80f, 0, reader, 100L, -1))
        assertNull(PuzzleOccludedContourMatcher.estimate(300, 600, 400f, 0, reader, 100L, 1))
        assertNull(PuzzleOccludedContourMatcher.estimate(1264, 2780, 1800f, 0, reader, 0L, -1))
    }

    @Test
    fun returnsNullSafelyOnUniformCanvas() {
        val reader = PuzzleSliderMatcherCore.PixelReader { _, _, w, h, out ->
            for (i in 0 until w * h) {
                out[i] = 0xFFCCCCCC.toInt()
            }
        }
        assertNull(PuzzleOccludedContourMatcher.estimate(1264, 2780, 1800f, 0, reader, 200L, -1))
    }
}
