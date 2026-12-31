package fansirsqi.xposed.sesame.task.antMember

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemberSubtasksTest {

    @Test
    fun detectsPositiveCashAndOrderLikeText() {
        assertFalse(MemberBenefitExchangeTask.hasPositiveCash(null, "", "0", "0.00"))
        assertTrue(MemberBenefitExchangeTask.hasPositiveCash("0", "0.01"))
        assertTrue(MemberBenefitExchangeTask.hasOrderLikeText("纯积分", "需要支付邮费"))
        assertTrue(MemberBenefitExchangeTask.hasOrderLikeText("platformPhysicalItem"))
        assertFalse(MemberBenefitExchangeTask.hasOrderLikeText("蚂蚁森林装扮道具", "ONE_PARTY_VIRTUAL_ITEM"))
    }

    @Test
    fun findsFreePositionAndMergePairInBlockWorld() {
        val placed1 = MemberBlockWorldTask.BwBlock("r1", "c1", 1, 2, 2, 0, 0)
        val placed2 = MemberBlockWorldTask.BwBlock("r2", "c1", 1, 1, 1, 2, 0)
        val home = MemberBlockWorldTask.BwHome(
            canvas = MemberBlockWorldTask.BwCanvas("ch1", "s1", 4, 4),
            chapters = emptyList(),
            pendingBlocks = emptyList(),
            placedBlocks = listOf(placed1, placed2)
        )
        assertEquals(0 to 2, MemberBlockWorldTask.findFreePos(home, MemberBlockWorldTask.BwBlock("p", "c2", 1, 2, 2, null, null)))
        assertNull(MemberBlockWorldTask.findFreePos(home, MemberBlockWorldTask.BwBlock("big", "c2", 1, 5, 1, null, null)))
        assertEquals(placed1 to placed2, MemberBlockWorldTask.findMergePair(home))
    }
}
