package fansirsqi.xposed.sesame.task.antMember

import fansirsqi.xposed.sesame.data.Status.Companion.canMemberPointExchangeBenefitToday
import fansirsqi.xposed.sesame.data.Status.Companion.hasFlagToday
import fansirsqi.xposed.sesame.data.Status.Companion.memberPointExchangeBenefitToday
import fansirsqi.xposed.sesame.data.Status.Companion.setFlagToday
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.maps.IdMapManager
import fansirsqi.xposed.sesame.util.maps.MemberBenefitsMap
import fansirsqi.xposed.sesame.util.maps.UserMap
import org.json.JSONObject

/**
 * 会员积分权益道具兑换子任务（仅对纯积分虚拟道具自动兑换，其余仅记录提醒）。
 */
internal object MemberBenefitExchangeTask {

    private const val TAG = "AntMember"

    private enum class ExchangeSafety { AUTO, LOG_ONLY, UNAVAILABLE }

    private data class ExchangeCandidate(
        val name: String,
        val benefitId: String,
        val itemId: String,
        val pointNeeded: String,
        val benefitMark: String,
        val itemSource: String,
        val safety: ExchangeSafety,
        val safetyReason: String
    )

    private val exchangeOrderKeywords = listOf(
        "收货", "发货", "下单", "实付", "支付页", "支付链路", "支付金额", "支付成功", "支付时", "邮寄", "快递", "订单",
        "付邮", "邮费", "包邮", "商品详情", "商品", "实物", "优惠券", "红包", "话费", "券", "小程序",
        "goods", "goodsDetail", "platformPhysicalItem", "MINIAPP_ITEMBASE", "UNION_PRICE", "DEDUCT_CASH",
        "COUPON_PURCHASE", "needSendCoupon", "recruitPlatform"
    )

    internal fun hasPositiveCash(vararg rawValues: String?): Boolean =
        rawValues.any { value ->
            val normalized = value?.trim().orEmpty()
            normalized.isNotEmpty() && (normalized.toBigDecimalOrNull()?.signum() ?: 0) > 0
        }

    internal fun hasOrderLikeText(vararg textValues: String?): Boolean {
        val text = textValues.joinToString(" ").lowercase()
        return exchangeOrderKeywords.any { text.contains(it.lowercase()) }
    }

    fun run(selectedBenefitIds: Collection<String>?) {
        if (hasFlagToday("memberBenefit::refresh")) {
            return
        }
        try {
            val userId = UserMap.currentUid
            Log.runtime(TAG, "会员积分商品加载..")
            val categoryMap = mapOf(
                "公益道具" to listOf("94000SR2025022012011004"),
                "出行旅游" to listOf("94000SR2025010611441006", "94000SR2025010611458001"),
                "餐饮" to listOf("94000SR2025110315351006"),
                "皮肤藏品" to listOf("94000SR2025110315357001", "94000SR2025111015444005"),
                "理财还款" to listOf("94000SR2025011411575008", "94000SR2025091814834002"),
                "红包神券" to listOf("94000SR2025092414916001"),
                "充值缴费" to listOf("94000SR2025011611640002", "94000SR2025091814821018")
            )
            categoryMap.forEach { (catName, ids) ->
                if (Thread.currentThread().isInterrupted) return
                var currentPage = 1
                var hasNextPage = true
                while (hasNextPage) {
                    if (Thread.currentThread().isInterrupted) return
                    GlobalThreadPools.sleepCompat(1000L)
                    val responseStr = AntMemberRpcCall.queryDeliveryZoneDetail(ids, currentPage, 48)
                    if (responseStr.isNullOrEmpty()) {
                        Log.error(TAG, "分类[$catName] 接口返回空字符串")
                        break
                    }
                    val jo = JSONObject(responseStr)
                    if (!ResChecker.checkRes(TAG, jo)) {
                        Log.error(TAG, "分类[$catName] 校验失败: $responseStr")
                        break
                    }
                    val benefits = jo.optJSONArray("briefConfigInfos")
                    if (benefits == null || benefits.length() == 0) {
                        Log.error(TAG, "分类[$catName] 第 $currentPage 页没有权益数据")
                        break
                    }
                    for (i in 0 until benefits.length()) {
                        val rawItem = benefits.getJSONObject(i)
                        val benefit = if (rawItem.has("benefitInfo")) rawItem.getJSONObject("benefitInfo") else rawItem
                        val candidate = buildCandidate(benefit) ?: continue
                        IdMapManager.getInstance(MemberBenefitsMap::class.java).add(candidate.benefitId, candidate.name)
                        val inWhiteList = selectedBenefitIds?.contains(candidate.benefitId) ?: false
                        if (!inWhiteList) continue
                        if (!canMemberPointExchangeBenefitToday(candidate.benefitId)) continue
                        when (candidate.safety) {
                            ExchangeSafety.UNAVAILABLE -> {
                                Log.runtime(TAG, "会员积分🎐跳过[${candidate.name}]#${candidate.safetyReason}")
                            }
                            ExchangeSafety.LOG_ONLY -> {
                                Log.runtime(TAG, "会员积分🎐已勾选[${candidate.name}]#${candidate.safetyReason}，仅提醒不自动兑换")
                                memberPointExchangeBenefitToday(candidate.benefitId)
                            }
                            ExchangeSafety.AUTO -> {
                                if (exchangeBenefit(candidate)) {
                                    memberPointExchangeBenefitToday(candidate.benefitId)
                                }
                            }
                        }
                    }
                    val nextPageNum = jo.optInt("nextPageNum", 0)
                    if (nextPageNum > 0 && nextPageNum > currentPage) {
                        currentPage = nextPageNum
                    } else {
                        hasNextPage = false
                    }
                }
                IdMapManager.getInstance(MemberBenefitsMap::class.java).save(userId)
                Log.runtime(TAG, "分类[$catName]处理完毕，已执行中间保存")
            }
            IdMapManager.getInstance(MemberBenefitsMap::class.java).save(userId)
            Log.runtime(TAG, "会员积分🎐全部分类任务处理完毕")
            setFlagToday("memberBenefit::refresh")
        } catch (t: Throwable) {
            Log.runtime(TAG, "memberPointExchangeBenefit 运行异常: ${t.message}")
            Log.printStackTrace(TAG, t)
        }
    }

    private fun buildCandidate(benefit: JSONObject): ExchangeCandidate? {
        val benefitId = benefit.optString("benefitId").trim()
        val itemId = benefit.optString("itemId").trim()
        val name = benefit.optString("name", benefit.optString("shortTitle", "未知权益")).trim()
        if (benefitId.isEmpty()) {
            Log.runtime(TAG, "商品[$name] 没有 benefitId，跳过")
            return null
        }
        val pricePresentation = benefit.optJSONObject("pricePresentation")
        val pointNeeded = pricePresentation?.optString("point").orEmpty()
            .ifEmpty { benefit.optJSONObject("pointPriceForDisplay")?.optString("minPoint").orEmpty() }
        val yuan = pricePresentation?.optString("yuan").orEmpty()
        val channelPrice = benefit.optString("channelPrice")
        val benefitMark = benefit.optString("benefitMark")
        val itemSource = benefit.optString("itemSource")
        val actionUrl = benefit.optString("actionUrl")
        val extInfo = benefit.optJSONObject("extInfo")
        val linkInfo = benefit.optJSONObject("linkInfo")
        val nextQuantity = benefit.optInt("nextQuantity", -1)
        val reserve = benefit.optInt("reserve", -1)
        val serverUsable = when {
            benefit.has("usable") -> benefit.optBoolean("usable", false)
            benefit.has("exchangeable") -> benefit.optBoolean("exchangeable", false)
            else -> true
        }
        val statusReason = when {
            !serverUsable -> "服务端不可兑"
            nextQuantity == 0 && reserve <= 0 -> "库存不足"
            else -> ""
        }
        val isPureVirtual = benefitMark.equals("ONE_PARTY_VIRTUAL_ITEM", ignoreCase = true) &&
                itemSource.equals("PROMO", ignoreCase = true)
        val cashLike = hasPositiveCash(channelPrice, yuan)
        val orderLike = hasOrderLikeText(
            name, benefitMark, actionUrl, itemSource, extInfo?.toString(), linkInfo?.toString()
        )
        val safety = when {
            statusReason.isNotEmpty() -> ExchangeSafety.UNAVAILABLE to statusReason
            !isPureVirtual -> ExchangeSafety.LOG_ONLY to "非纯积分虚拟道具"
            cashLike || orderLike -> ExchangeSafety.LOG_ONLY to "涉及实付或下单链路"
            else -> ExchangeSafety.AUTO to ""
        }
        return ExchangeCandidate(
            name = name,
            benefitId = benefitId,
            itemId = itemId,
            pointNeeded = pointNeeded,
            benefitMark = benefitMark,
            itemSource = itemSource,
            safety = safety.first,
            safetyReason = safety.second
        )
    }

    private fun exchangeBenefit(candidate: ExchangeCandidate): Boolean {
        return try {
            val detailResp = JSONObject(AntMemberRpcCall.querySingleBenefitDetail(candidate.benefitId, ""))
            if (!ResChecker.checkRes(TAG + "会员积分权益详情查询失败:", detailResp)) {
                Log.runtime(TAG, "会员积分🎐详情查询失败[${candidate.name}]，中止兑换")
                return false
            }
            val detailCandidate = detailResp.optJSONObject("benefitDetail")
                ?.let { buildCandidate(it) } ?: candidate
            if (detailCandidate.safety != ExchangeSafety.AUTO) {
                Log.runtime(TAG, "会员积分🎐详情复核跳过[${detailCandidate.name}]#${detailCandidate.safetyReason}")
                return false
            }
            val active = detailCandidate
            val confirmResp = JSONObject(AntMemberRpcCall.queryPromoBenefitOrderConfirmInfo(active.benefitId))
            if (!ResChecker.checkRes(TAG + "会员积分兑换确认失败:", confirmResp)) {
                Log.runtime(TAG, "会员积分🎐确认查询失败[${active.name}]，中止兑换")
                return false
            }
            val confirmCandidate = confirmResp.optJSONObject("promoBenefitOrderConfirmInfo")
                ?.let { buildCandidate(it) } ?: active
            if (confirmCandidate.safety != ExchangeSafety.AUTO) {
                Log.runtime(TAG, "会员积分🎐确认页复核跳过[${confirmCandidate.name}]#${confirmCandidate.safetyReason}")
                return false
            }
            val finalCandidate = confirmCandidate
            if (finalCandidate.itemId.isEmpty()) {
                Log.runtime(TAG, "会员积分🎐跳过[${finalCandidate.name}]#缺少 itemId")
                return false
            }
            val resString = AntMemberRpcCall.exchangeBenefit(finalCandidate.benefitId, finalCandidate.itemId, "", "")
            val jo = JSONObject(resString)
            if (jo.optString("resultCode") == "BEYOND_BUYING_TIMES") {
                Log.runtime(TAG, "会员权益兑换已达上限，标记任务今日完成")
                memberPointExchangeBenefitToday(finalCandidate.benefitId)
                return true
            }
            if (!ResChecker.checkRes(TAG + "会员权益兑换失败:", jo)) {
                Log.runtime(TAG, "会员积分🎐兑换失败[${finalCandidate.name}]#$resString")
                return false
            }
            Log.other("会员积分🎐兑换[${finalCandidate.name}]#消耗[${finalCandidate.pointNeeded}积分]")
            val orderId = jo.optString("orderId")
            if (orderId.isNotEmpty()) {
                try {
                    val orderResp = JSONObject(
                        AntMemberRpcCall.querySingleExchangeOrderDetail(
                            finalCandidate.benefitId, finalCandidate.itemSource.ifEmpty { "PROMO" }, orderId
                        )
                    )
                    if (ResChecker.checkRes(TAG, orderResp)) {
                        val detail = orderResp.optJSONObject("exchangeOrderDetailConfigInfo")
                        val status = detail?.optString("orderStatus").orEmpty()
                            .ifEmpty { detail?.optString("status").orEmpty() }
                        Log.runtime(TAG, "会员积分🎐兑换结果[${finalCandidate.name}]#${status.ifEmpty { "已提交" }}")
                    }
                } catch (t: Throwable) {
                    Log.printStackTrace(TAG, "exchangeMemberPointBenefit.queryOrderDetail err:", t)
                }
            }
            true
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "exchangeMemberPointBenefit err:", t)
            false
        }
    }
}
