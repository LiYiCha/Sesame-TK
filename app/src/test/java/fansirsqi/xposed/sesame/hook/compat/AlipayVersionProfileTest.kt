package fansirsqi.xposed.sesame.hook.compat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlipayVersionProfileTest {

    @Test
    fun parsesUnknownAndMalformedVersionsSafely() {
        val empty = AlipayVersionProfile.of("")
        assertEquals(AlipayVersionProfile.AccountSegment.UNKNOWN, empty.accountSegment)
        assertEquals(AlipayVersionProfile.CaptchaSegment.UNKNOWN, empty.captchaSegment)

        val bad = AlipayVersionProfile.of("abc.def")
        assertEquals(AlipayVersionProfile.AccountSegment.UNKNOWN, bad.accountSegment)
        assertEquals(AlipayVersionProfile.CaptchaSegment.UNKNOWN, bad.captchaSegment)
    }

    @Test
    fun classifiesLegacyEntryGapTransitionAndAdapters() {
        assertEquals(
            AlipayVersionProfile.AccountSegment.LEGACY,
            AlipayVersionProfile.of("10.6.33.8000").accountSegment
        )
        assertEquals(
            AlipayVersionProfile.AccountSegment.ENTRY_GAP,
            AlipayVersionProfile.of("10.7.16.8000").accountSegment
        )
        assertEquals(
            AlipayVersionProfile.AccountSegment.TRANSITION,
            AlipayVersionProfile.of("10.7.80.8000").accountSegment
        )
        assertEquals(
            AlipayVersionProfile.AccountSegment.K_ADAPTER,
            AlipayVersionProfile.of("12.12.26.8000").accountSegment
        )
        assertEquals(
            AlipayVersionProfile.AccountSegment.L_ADAPTER,
            AlipayVersionProfile.of("12.12.66.8000").accountSegment
        )
    }

    @Test
    fun classifiesCaptchaSegmentsAndMissingRange() {
        assertEquals(
            AlipayVersionProfile.CaptchaSegment.LEGACY_GESTURE,
            AlipayVersionProfile.of("10.6.33.8000").captchaSegment
        )
        assertEquals(
            AlipayVersionProfile.CaptchaSegment.MODE_B,
            AlipayVersionProfile.of("10.7.70.8000").captchaSegment
        )
        val missing = AlipayVersionProfile.of("10.7.80.8000")
        assertEquals(AlipayVersionProfile.CaptchaSegment.AUTO_MISSING, missing.captchaSegment)
        assertTrue(missing.isAutoCaptchaMissing)

        val modern = AlipayVersionProfile.of("12.12.66.8000")
        assertEquals(AlipayVersionProfile.CaptchaSegment.MODE_A, modern.captchaSegment)
        assertFalse(modern.isAutoCaptchaMissing)
        assertTrue(modern.accountEntrySupported())
    }
}
