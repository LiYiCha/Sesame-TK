package fansirsqi.xposed.sesame.task.antMember

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MemberAdSupportTest {

    @Test
    fun decodesNestedUrlComponentsAndExtractsParams() {
        val encoded = "https%3A%2F%2Fexample.com%2Fpage%3FrenderConfigKey%3DadPosId%2523123%2523%2523rewardNum%25235"
        val decoded = MemberAdSupport.decodeUrlComponentRepeated(encoded)
        assertEquals("https://example.com/page?renderConfigKey=adPosId#123##rewardNum#5", decoded)
        assertEquals("123", MemberAdSupport.extractAdRenderConfigValue("adPosId#123##rewardNum#5", "adPosId"))
        assertEquals("5", MemberAdSupport.extractAdRenderConfigValue("adPosId#123##rewardNum#5", "rewardNum"))
        assertNull(MemberAdSupport.buildAdTaskSpaceCodeFromRenderConfigKey("unrelated"))
    }

    @Test
    fun extractsRawQueryParamAndPreservesPlusOnSingleDecode() {
        val url = "https://example.com/ad?url=https%3A%2F%2Finner.test%2Fp%3FreferToken%3Dabc%2Bdef%26spaceCode%3DS1&referToken=raw+tok%3D%3D"
        assertEquals("raw+tok%3D%3D", MemberAdSupport.extractRawQueryParam(url, "referToken"))
        assertEquals("raw+tok==", MemberAdSupport.decodeOncePreservingPlus("raw+tok%3D%3D"))
        val nested = MemberAdSupport.decodeOncePreservingPlus(MemberAdSupport.extractRawQueryParam(url, "url")!!)
        assertEquals("https://inner.test/p?referToken=abc+def&spaceCode=S1", nested)
        assertNull(MemberAdSupport.extractRawQueryParam(url, "missing"))
    }
}
