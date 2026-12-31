package fansirsqi.xposed.sesame.task.antFarm

import org.junit.Assert.assertEquals
import org.junit.Test

class AntFarmHelpersTest {

    @Test
    fun mapsFeedStatusCodesToReadableText() {
        assertEquals("饥饿", AntFarmHelpers.toFeedStatusName("HUNGRY"))
        assertEquals("进食中", AntFarmHelpers.toFeedStatusName("EATING"))
        assertEquals("睡觉中", AntFarmHelpers.toFeedStatusName("SLEEPY"))
        assertEquals("OTHER", AntFarmHelpers.toFeedStatusName("OTHER"))
        assertEquals("未知", AntFarmHelpers.toFeedStatusName(null))
    }
}
