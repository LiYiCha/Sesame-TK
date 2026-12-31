package fansirsqi.xposed.sesame.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnceLoggerTest {

    @Test
    fun logsEachKeyOnlyOnceUntilReset() {
        val logger = OnceLogger("Test")
        assertTrue(logger.shouldLog("k1"))
        assertFalse(logger.shouldLog("k1"))
        assertTrue(logger.shouldLog("k2"))
        logger.reset()
        assertTrue(logger.shouldLog("k1"))
    }
}
