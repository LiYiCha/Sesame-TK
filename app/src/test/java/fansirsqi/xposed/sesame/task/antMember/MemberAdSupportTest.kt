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
}
