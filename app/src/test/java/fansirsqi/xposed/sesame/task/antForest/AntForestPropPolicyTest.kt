package fansirsqi.xposed.sesame.task.antForest

import fansirsqi.xposed.sesame.util.TimeFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AntForestPropPolicyTest {

    private val now = 1_700_000_000_000L

    @Test
    fun shieldRenewalRespectsOfficialWindowThresholdAndExpiry() {
        val day = TimeFormatter.ONE_DAY_MS
        assertTrue(AntForestPropPolicy.shouldRenewShield(now - 1000L, now))
        assertFalse(AntForestPropPolicy.shouldRenewShield(now + 7 * day, now))
        assertTrue(AntForestPropPolicy.shouldRenewShield(now + 6 * day, now))

        val shieldEnd = now + 2 * day
        val thresholdMs = AntForestPropPolicy.parseThresholdHhmmMs(2359)
        assertFalse(AntForestPropPolicy.shouldRenewShield(shieldEnd, now, propExpireTime = Long.MAX_VALUE))
        assertTrue(AntForestPropPolicy.shouldRenewShield(shieldEnd, now, propExpireTime = shieldEnd - thresholdMs))
        assertTrue(AntForestPropPolicy.shouldRenewShield(now + 12 * TimeFormatter.ONE_HOUR_MS, now, propExpireTime = Long.MAX_VALUE))

        // Invalid minute falls back to 23:59
        assertEquals(thresholdMs, AntForestPropPolicy.parseThresholdHhmmMs(1299))
    }

    @Test
    fun renewWindowEvaluatesBombAndDoubleCardStates() {
        val day = TimeFormatter.ONE_DAY_MS

        assertEquals(
            AntForestPropPolicy.RenewStatus.ANOMALOUS_PAST,
            AntForestPropPolicy.evaluateRenewWindow(now - 400 * day, now, AntForestPropPolicy.BOMB_RENEW_THRESHOLD_MS)
        )
        assertEquals(
            AntForestPropPolicy.RenewStatus.EXPIRED,
            AntForestPropPolicy.evaluateRenewWindow(now - 5_000L, now, AntForestPropPolicy.BOMB_RENEW_THRESHOLD_MS)
        )
        assertEquals(
            AntForestPropPolicy.RenewStatus.INACTIVE,
            AntForestPropPolicy.evaluateRenewWindow(0L, now, AntForestPropPolicy.DOUBLE_RENEW_THRESHOLD_MS)
        )
        assertEquals(
            AntForestPropPolicy.RenewStatus.NEED_RENEW,
            AntForestPropPolicy.evaluateRenewWindow(
                endTime = now + 2 * day,
                nowMillis = now,
                renewThresholdMs = AntForestPropPolicy.BOMB_RENEW_THRESHOLD_MS,
                maxDurationAfterRenewMs = AntForestPropPolicy.BOMB_MAX_DURATION_MS,
                renewDurationMs = day
            )
        )
        assertEquals(
            AntForestPropPolicy.RenewStatus.NO_NEED,
            AntForestPropPolicy.evaluateRenewWindow(
                endTime = now + 3 * day + 1_000L,
                nowMillis = now,
                renewThresholdMs = AntForestPropPolicy.BOMB_RENEW_THRESHOLD_MS,
                maxDurationAfterRenewMs = AntForestPropPolicy.BOMB_MAX_DURATION_MS,
                renewDurationMs = day
            )
        )
        assertEquals(
            AntForestPropPolicy.RenewStatus.NO_NEED,
            AntForestPropPolicy.evaluateRenewWindow(
                endTime = now + 32 * day,
                nowMillis = now,
                renewThresholdMs = AntForestPropPolicy.DOUBLE_RENEW_THRESHOLD_MS
            )
        )
    }
}
