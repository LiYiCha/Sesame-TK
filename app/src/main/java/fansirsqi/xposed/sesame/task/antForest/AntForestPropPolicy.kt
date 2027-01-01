package fansirsqi.xposed.sesame.task.antForest

import fansirsqi.xposed.sesame.util.TimeFormatter
import kotlin.math.abs

/**
 * 蚂蚁森林道具续用窗口纯策略判定（无日志/网络副作用）。
 */
internal object AntForestPropPolicy {

    const val SHIELD_RENEW_THRESHOLD_HHMM = 2359
    const val BOMB_RENEW_THRESHOLD_MS = 3 * TimeFormatter.ONE_DAY_MS
    const val BOMB_MAX_DURATION_MS = 4 * TimeFormatter.ONE_DAY_MS
    const val DOUBLE_RENEW_THRESHOLD_MS = 31 * TimeFormatter.ONE_DAY_MS
    private const val ONE_YEAR_MS = 365 * TimeFormatter.ONE_DAY_MS

    enum class RenewStatus {
        ANOMALOUS_PAST,
        EXPIRED,
        INACTIVE,
        NEED_RENEW,
        NO_NEED
    }

    /**
     * 保护罩剩余时间判断。
     * 未指定库存到期时间时只判断官方延期窗口（剩余不足7天即可续用）；
     * 选定库存后再检查续用阈值（整数 HHmm）和临期条件。
     */
    fun shouldRenewShield(
        shieldEnd: Long,
        nowMillis: Long,
        propExpireTime: Long? = null,
        thresholdHhmm: Int = SHIELD_RENEW_THRESHOLD_HHMM
    ): Boolean {
        if (shieldEnd <= nowMillis) {
            return true
        }
        val remain = shieldEnd - nowMillis
        if (remain >= 7 * TimeFormatter.ONE_DAY_MS) {
            return false
        }
        if (propExpireTime == null) {
            return true
        }
        val thresholdMs = parseThresholdHhmmMs(thresholdHhmm)
        return remain < thresholdMs || propExpireTime <= shieldEnd - thresholdMs
    }

    fun parseThresholdHhmmMs(thresholdHhmm: Int): Long {
        val absVal = abs(thresholdHhmm)
        var hours = absVal / 100
        var minutes = absVal % 100
        if (minutes > 59) {
            hours = 23
            minutes = 59
        }
        return hours * TimeFormatter.ONE_HOUR_MS + minutes * TimeFormatter.ONE_MINUTE_MS
    }

    fun evaluateRenewWindow(
        endTime: Long,
        nowMillis: Long,
        renewThresholdMs: Long,
        maxDurationAfterRenewMs: Long? = null,
        renewDurationMs: Long = 0L
    ): RenewStatus {
        if (endTime > 0 && endTime < nowMillis - ONE_YEAR_MS) {
            return RenewStatus.ANOMALOUS_PAST
        }
        if (endTime in 1..nowMillis) {
            return RenewStatus.EXPIRED
        }
        if (endTime == 0L) {
            return RenewStatus.INACTIVE
        }
        val remain = endTime - nowMillis
        val needRenew = if (maxDurationAfterRenewMs != null) {
            remain <= renewThresholdMs && (remain + renewDurationMs) <= maxDurationAfterRenewMs
        } else {
            remain <= renewThresholdMs
        }
        return if (needRenew) RenewStatus.NEED_RENEW else RenewStatus.NO_NEED
    }
}
