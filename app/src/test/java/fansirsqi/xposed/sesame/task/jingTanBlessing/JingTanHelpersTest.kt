package fansirsqi.xposed.sesame.task.jingTanBlessing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class JingTanHelpersTest {

    @Test
    fun classifiesRewardsAndRestrictedTasks() {
        assertTrue(JingTanHelpers.canReward("COMPLETED"))
        assertFalse(JingTanHelpers.canReward("PROCESSING"))
        assertTrue(JingTanHelpers.isPurchaseTask("PURCHASE_NFT", ""))
        assertTrue(JingTanHelpers.isPurchaseTask("OTHER", "https://x?anchor=gift"))
        assertFalse(JingTanHelpers.isPurchaseTask("SIGN_IN", ""))
        assertTrue(JingTanHelpers.isAuthOrGiftTask("SUBSCRIBE_NOTIFY"))
        assertTrue(JingTanHelpers.isAuthOrGiftTask("GIFT_GIVING_TASK"))
        assertFalse(JingTanHelpers.isAuthOrGiftTask("SIGN_IN"))
    }

    @Test
    fun normalizesGenderAndClip() {
        assertEquals("m", JingTanHelpers.normalizeGender("MALE"))
        assertEquals("f", JingTanHelpers.normalizeGender("女"))
        assertEquals("", JingTanHelpers.normalizeGender("unknown"))

        val longText = "a".repeat(300)
        assertTrue(JingTanHelpers.clipValue(longText).length < longText.length)
        assertEquals("", JingTanHelpers.clipValue(null))
    }
}
