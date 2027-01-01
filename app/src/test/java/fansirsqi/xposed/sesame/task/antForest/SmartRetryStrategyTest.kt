package fansirsqi.xposed.sesame.task.antForest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartRetryStrategyTest {

    @Test
    fun evaluatesRetryRulesAndDelays() {
        val strategy = SmartRetryStrategy()
        assertFalse(strategy.shouldRetry(3, "网络错误", 60_000L))
        assertFalse(strategy.shouldRetry(0, "网络错误", 9_999L))
        assertFalse(strategy.shouldRetry(0, "保护中", 60_000L))
        assertTrue(strategy.shouldRetry(2, "网络错误", 60_000L))
        assertTrue(strategy.shouldRetry(1, "临时异常", 60_000L))
        assertFalse(strategy.shouldRetry(2, "未知错误", 60_000L))

        val freqDelay = strategy.getRetryDelay(0, "频繁请求")
        assertTrue("expected delay near 30s, got $freqDelay", freqDelay in 28_000L..32_000L)
    }

    @Test
    fun formatsDurationsAndStatuses() {
        assertEquals("1小时30分钟", EnergyWaitingFormatters.formatTime(90 * 60_000L))
        assertEquals("5分钟", EnergyWaitingFormatters.formatTime(5 * 60_000L))
        assertEquals("12秒", EnergyWaitingFormatters.formatTime(12_000L))

        assertEquals("剩余2分19秒", EnergyWaitingFormatters.formatTimeStatus(0L, 139_000L))
        assertEquals("剩余45秒", EnergyWaitingFormatters.formatTimeStatus(0L, 45_000L))
        assertEquals("已成熟1分5秒", EnergyWaitingFormatters.formatTimeStatus(65_000L, 0L))
        assertEquals("已成熟9秒", EnergyWaitingFormatters.formatTimeStatus(9_000L, 0L))
    }
}
