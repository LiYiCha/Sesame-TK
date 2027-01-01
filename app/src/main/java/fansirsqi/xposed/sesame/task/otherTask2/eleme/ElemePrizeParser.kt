package fansirsqi.xposed.sesame.task.otherTask2.eleme

import org.json.JSONObject

/**
 * 饿了么抽奖/任务响应的通用奖品文案解析器（纯 JSON 解析，无网络或 Android 依赖）。
 */
internal object ElemePrizeParser {

    fun extractPrizeDesc(root: JSONObject?): String {
        if (root == null) return ""
        // 抽奖响应的 data 有时直接是奖品数组，此时不能再按对象字段取
        val directArr = root.optJSONArray("data")
        val data = root.optJSONObject("data") ?: root
        val arr = directArr
            ?: data.optJSONArray("rlist")
            ?: data.optJSONArray("rewards")
            ?: data.optJSONArray("rewardList")
            ?: data.optJSONArray("prizeList")
        val items = mutableListOf<JSONObject>()
        if (arr != null && arr.length() > 0) {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { items.add(it) }
            }
        } else {
            items.add(data)
        }
        val out = mutableListOf<String>()
        for (it in items) {
            val dis = it.optJSONObject("discountInfo")
            val info = it.optJSONObject("materialInfo")
                ?: it.optJSONObject("rightMaterialInfoDTO")
                ?: it.optJSONObject("prizeMaterialInfo")
                ?: it.optJSONObject("uppPrizeResult")?.optJSONObject("materialInfo")
            val uppDis = it.optJSONObject("uppPrizeResult")?.optJSONObject("discountInfo")
            val btype = dis?.optString("benefitType").orEmpty()
                .ifEmpty { uppDis?.optString("benefitType").orEmpty() }
                .ifEmpty { it.optString("prizeType").orEmpty() }
            val amount = selectPrizeAmount(
                benefitType = btype,
                reductionYuan = dis?.optString("reductionYuan").orEmpty()
                    .ifEmpty { uppDis?.optString("reductionYuan").orEmpty() },
                reduction = dis?.optString("reduction").orEmpty()
                    .ifEmpty { uppDis?.optString("reduction").orEmpty() },
                discountAmount = dis?.optString("amount").orEmpty()
                    .ifEmpty { uppDis?.optString("amount").orEmpty() },
                prizeAmount = it.optString("prizeAmount").orEmpty(),
                prizeValue = it.optString("prizeValue").orEmpty(),
                equityValue = it.optString("equityValue").orEmpty(),
                value = it.optString("value").orEmpty(),
                itemAmount = it.optString("amount").orEmpty(),
                prizeNum = it.optString("prizeNum").orEmpty()
            )
            val unit = it.optString("prizeUnit").orEmpty().ifEmpty { it.optString("unit").orEmpty() }
            val rawName = info?.optString("title").orEmpty()
                .ifEmpty { it.optString("prizeName").orEmpty() }
                .ifEmpty { it.optString("name").orEmpty() }
                .ifEmpty { it.optString("title").orEmpty() }
                .ifEmpty { it.optString("couponName").orEmpty() }
            formatPrizeItem(btype, amount, unit, rawName)?.let { out.add(it) }
        }
        return out.joinToString("、")
    }

    internal fun selectPrizeAmount(
        benefitType: String,
        reductionYuan: String = "",
        reduction: String = "",
        discountAmount: String = "",
        prizeAmount: String = "",
        prizeValue: String = "",
        equityValue: String = "",
        value: String = "",
        itemAmount: String = "",
        prizeNum: String = ""
    ): String? {
        return if (benefitType == "VIRTUAL_INTEGRAL" || benefitType == "STAR") {
            // 幸运星/虚拟积分仅提取真实数值字段，严禁读取 reductionYuan 虚构“元”单位
            prizeValue.ifEmpty { null }
                ?: equityValue.ifEmpty { null }
                ?: value.ifEmpty { null }
                ?: prizeAmount.ifEmpty { null }
                ?: itemAmount.ifEmpty { null }
                ?: prizeNum.ifEmpty { null }
                ?: discountAmount.ifEmpty { null }
        } else {
            reductionYuan.ifEmpty { null }
                ?: reduction.ifEmpty { null }
                ?: discountAmount.ifEmpty { null }
                ?: prizeAmount.ifEmpty { null }
                ?: prizeValue.ifEmpty { null }
                ?: equityValue.ifEmpty { null }
                ?: value.ifEmpty { null }
                ?: itemAmount.ifEmpty { null }
                ?: prizeNum.ifEmpty { null }
        }
    }

    internal fun formatPrizeItem(
        benefitType: String,
        amount: String?,
        unit: String,
        rawName: String
    ): String? {
        val name = rawName.ifEmpty {
            when (benefitType) {
                "VIRTUAL_INTEGRAL", "STAR" -> "幸运星"
                "COUPON" -> "优惠券"
                "RED_PACKET" -> "红包"
                "INTEGRAL_PROPERTY" -> "积分"
                else -> benefitType
            }
        }
        if (amount.isNullOrEmpty() && name.isEmpty()) return null
        return when {
            benefitType == "VIRTUAL_INTEGRAL" || benefitType == "STAR" -> {
                if (!amount.isNullOrEmpty()) "+$amount 幸运星" else "幸运星"
            }
            !amount.isNullOrEmpty() && name.isNotEmpty() && !name.contains(amount) ->
                "$amount$unit$name"
            name.isNotEmpty() -> name
            else -> "$amount$unit"
        }
    }
}
