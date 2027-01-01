package fansirsqi.xposed.sesame.task.otherTask2.eleme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ElemeCookieHelperTest {

    @Test
    fun extractsAndUpsertsCookiesSafely() {
        val base = "a=1; _m_h5_tk=tok_123; b=2"
        assertEquals("tok_123", ElemeCookieHelper.extractCookieValue(base, "_m_h5_tk"))
        assertEquals("", ElemeCookieHelper.extractCookieValue(base, "missing"))
        assertEquals("", ElemeCookieHelper.extractCookieValue("", "a"))

        assertEquals(
            "a=1; _m_h5_tk=tok_456; b=2",
            ElemeCookieHelper.upsertCookie(base, "_m_h5_tk", "tok_456")
        )
        assertEquals(
            "a=1; _m_h5_tk=tok_123; b=2; _m_h5_tk_enc=enc_9",
            ElemeCookieHelper.upsertCookie(base, "_m_h5_tk_enc", "enc_9")
        )
        assertEquals(base, ElemeCookieHelper.upsertCookie(base, "_m_h5_tk", ""))
    }

    @Test
    fun parsesSetCookieLines() {
        assertEquals(
            "_m_h5_tk" to "abc_1",
            ElemeCookieHelper.parseSetCookiePair("_m_h5_tk=abc_1; Path=/; HttpOnly")
        )
        assertNull(ElemeCookieHelper.parseSetCookiePair("invalid-cookie"))
        assertNull(ElemeCookieHelper.parseSetCookiePair("=novalue"))
    }
}
