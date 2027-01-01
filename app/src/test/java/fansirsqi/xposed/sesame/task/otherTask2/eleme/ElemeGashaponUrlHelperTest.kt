package fansirsqi.xposed.sesame.task.otherTask2.eleme

import org.junit.Assert.assertEquals
import org.junit.Test

class ElemeGashaponUrlHelperTest {

    @Test
    fun parsesBothQueryAndHashFragmentParameters() {
        val url = "https://example.com/app?scene=1&title=%E6%89%AD%E8%9B%8B#/home?actId=A99&channel=C2"
        val params = ElemeGashaponUrlHelper.parseUrlAndFragmentParams(url)
        assertEquals("1", params["scene"])
        assertEquals("扭蛋", params["title"])
        assertEquals("A99", params["actId"])
        assertEquals("C2", params["channel"])
    }
}
