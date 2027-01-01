package fansirsqi.xposed.sesame.task.antForest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AntForestPropHelpersTest {

    @Test
    fun mapsEnergyIdsRenewabilityAndEmojis() {
        assertEquals(0, AntForestPropHelpers.getEnergyId(0))
        assertEquals(39, AntForestPropHelpers.getEnergyId(10))
        assertEquals(40, AntForestPropHelpers.getEnergyId(18))
        assertEquals(41, AntForestPropHelpers.getEnergyId(33))
        assertEquals(42, AntForestPropHelpers.getEnergyId(66))

        assertTrue(AntForestPropHelpers.isRenewableProp("ENERGY_SHIELD"))
        assertTrue(AntForestPropHelpers.isRenewableProp("ENERGY_BOMB_CARD"))
        assertTrue(AntForestPropHelpers.isRenewableProp("DOUBLE_CLICK"))
        assertFalse(AntForestPropHelpers.isRenewableProp("STEALTH_CARD"))

        assertEquals("🛡️", AntForestPropHelpers.propEmoji("能量保护罩"))
        assertEquals("💥", AntForestPropHelpers.propEmoji("能量炸弹卡"))
        assertEquals("🥳", AntForestPropHelpers.propEmoji("其他道具"))
    }
}
