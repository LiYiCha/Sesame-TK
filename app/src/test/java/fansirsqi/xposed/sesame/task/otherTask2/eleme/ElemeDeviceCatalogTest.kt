package fansirsqi.xposed.sesame.task.otherTask2.eleme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ElemeDeviceCatalogTest {

    @Test
    fun `parseCustomUa extracts fields and keeps profile consistent`() {
        val rawUa =
            "Mozilla/5.0 (Linux; Android 15; 24117RK2CC Build/VKQ1.240723.001; wv) " +
                "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/126.0.6478.122 " +
                "Mobile Safari/537.36 AlipayDefined(nt:WIFI,ws:412|0|915) " +
                "AliApp(AP/12.12.30.8000) AlipayClient/12.12.30.8000"
        val profile = ElemeDeviceCatalog.parseCustomUa(rawUa)
        assertEquals("15", profile.release)
        assertEquals("24117RK2CC", profile.model)
        assertEquals("Redmi", profile.brand)
        assertEquals("VKQ1.240723.001", profile.buildId)
        assertEquals("12.12.30.8000", profile.alipayVer)
        assertEquals("Redmi K80", profile.marketingName)
        assertTrue(profile.consistencyIssues().isEmpty())
    }

    @Test
    fun `formatBrandModelDisplay combines brand marketing name and model without duplication`() {
        assertEquals(
            "vivo X100  V2309A",
            ElemeDeviceCatalog.formatBrandModelDisplay("vivo", "vivo X100", "V2309A")
        )
        assertEquals(
            "Redmi K80  24117RK2CC",
            ElemeDeviceCatalog.formatBrandModelDisplay("Redmi", "Redmi K80", "24117RK2CC")
        )
        assertEquals(
            "OPPO  PHZ110",
            ElemeDeviceCatalog.formatBrandModelDisplay("OPPO", "自定义UA (PHZ110)", "PHZ110")
        )
    }
}
