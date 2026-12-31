package fansirsqi.xposed.sesame.task.antMember

import org.junit.Assert.assertEquals
import org.junit.Test

class MemberZhimaTreeTaskTest {

    @Test
    fun buildsReferAndExtractsAppId() {
        assertEquals(
            "https://render.alipay.com/p/yuyan/180020010001288004/zmTree.html?caprMode=sync&chInfo=ch_test",
            MemberZhimaTreeTask.buildReferFromChInfo("ch_test")
        )
        assertEquals(
            AntMemberRpcCall.ZHIMATREE_REFER,
            MemberZhimaTreeTask.buildReferFromChInfo("")
        )
        assertEquals(
            AntMemberRpcCall.ZHIMATREE_REFER,
            MemberZhimaTreeTask.buildReferFromChInfo("alipays://platformapi/startapp?appId=123")
        )
        assertEquals("2021001234", MemberZhimaTreeTask.extractSesameAppId("2021001234"))
        assertEquals(
            "2021005678",
            MemberZhimaTreeTask.extractSesameAppId("https://2021005678.hybrid.alipay-eco.com/index.html")
        )
        assertEquals("", MemberZhimaTreeTask.extractSesameAppId("not-an-id"))
    }
}
