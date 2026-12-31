package fansirsqi.xposed.sesame.task.antMember

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MemberMerchantTaskTest {

    @Test
    fun resolvesDefaultActionCodesAndViewedCandidates() {
        assertEquals("JFLL_VIEWED", MemberMerchantTask.resolveDefaultActionCode("JFLLRW_TASK"))
        assertEquals("rcr_llrw_VIEWED", MemberMerchantTask.resolveDefaultActionCode("RCR_RWZX_LLRW_TASK"))
        assertNull(MemberMerchantTask.resolveDefaultActionCode("UNKNOWN_TASK"))

        val set = LinkedHashSet<String>()
        MemberMerchantTask.addMerchantActionCodeCandidates(set, "DEMO_ACT")
        MemberMerchantTask.addMerchantActionCodeCandidates(set, "ALREADY_VIEWED")
        MemberMerchantTask.addMerchantActionCodeCandidates(set, "  ")
        assertEquals(listOf("DEMO_ACT", "DEMO_ACT_VIEWED", "ALREADY_VIEWED"), set.toList())
    }
}
