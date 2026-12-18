package fansirsqi.xposed.sesame.task.otherTask2.eleme

import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.util.Log
import java.util.concurrent.locks.ReentrantLock

/**
 * 饿了么外卖专享爆红包领取任务（独立于免单活动）
 * 单例设计与并发互斥锁保护，防止多线程冲突
 */
object BurstRedTask {
    private const val TAG = "BurstRedTask"
    private const val FLAG_TODAY = "Eleme_BurstRed_Done"
    private val lock = ReentrantLock()

    @JvmOverloads
    fun handle(preValidatedCookie: String? = null) {
        if (Status.hasFlagToday(FLAG_TODAY)) {
            return
        }

        if (!lock.tryLock()) {
            return
        }

        try {
            val cookie = preValidatedCookie?.takeIf { it.isNotEmpty() }
                ?: ElemeAuth.resolveValidatedCookie("[爆红包]")
                ?: return

            // 领取外卖小程序首页/进站专享 3 张 5 元爆红包
            val sendResp = FreeOrderRpcCall.sendBet(cookie)
            if (sendResp != null) {
                val data = sendResp.optJSONObject("data") ?: sendResp
                val coupon = data.optJSONObject("resultObj")
                    ?.optJSONObject("eatPluginResult")
                    ?.optJSONObject("EAT_PAID_COUPON_SEND")

                if (coupon != null) {
                    val count = coupon.optString("count", "3")
                    val reduction = coupon.optString("reductionYuan", "5")
                    val name = coupon.optString("rightName", "爆红包")
                    Log.other("饿了么", "[爆红包] 🎉 成功领取: $count 张 $reduction 元 $name")
                    // 仅确认领取成功才置位；失败/响应异常时不置位，保留当天重试机会
                    Status.setFlagToday(FLAG_TODAY)
                } else {
                    Log.other("饿了么", "[爆红包] 本次未返回领取结果，未置位完成标记，稍后可重试")
                }
            } else {
                Log.other("饿了么", "[爆红包] 请求无响应，未置位完成标记，稍后可重试")
            }
        } catch (t: Throwable) {
            Log.other("饿了么", "[爆红包] ❌ 执行异常: ${t.message}")
        } finally {
            lock.unlock()
        }
    }
}
