package fansirsqi.xposed.sesame.task.exchange

import fansirsqi.xposed.sesame.model.ModelGroup
import fansirsqi.xposed.sesame.model.modelFieldExt.BooleanModelField
import fansirsqi.xposed.sesame.model.modelFieldExt.IntegerModelField
import fansirsqi.xposed.sesame.task.otherTask2.gameCenter.GameCenterGoldRpc
import fansirsqi.xposed.sesame.util.Log
import org.json.JSONArray
import org.json.JSONObject

class GameCenterGoldEX : BaseFlashSaleTask() {

    companion object {
        private const val TAG = "游戏金币EX🎮"
        private const val TARGET_PRIZE_AMOUNT = 10.0

        private fun extractCashPrizes(dataObj: JSONObject): JSONArray? =
            GameCenterGoldRpc.extractCashPrizes(dataObj)
    }

    var enableGameCenterGold: BooleanModelField? = null
    var targetHourField: IntegerModelField? = null

    override fun getName(): String = "游戏金币EX🎮"
    override fun getGroup(): ModelGroup = ModelGroup.EXCHANGE
    override fun getIcon(): String = "AntSports.png"

    /** 目标开抢整点：默认 0 点（0点刷新限量现金红包库存） */
    override fun getTargetHour(): Long {
        val hour = targetHourField?.value ?: 0
        return hour.toLong()
    }

    override val exchangeMode: ExchangeMode
        get() = ExchangeMode.MULTI

    override val completedKey: String
        get() = "GameCenterGoldEX"

    override fun buildExchangeItems(): List<ExchangeItem> {
        return try {
            val response = GameCenterGoldRpc.queryGoldExgPrizePage()
            if (response.isEmpty()) {
                Log.error(TAG, "拉取游戏金币红包列表失败，任务终止")
                return emptyList()
            }
            val json = JSONObject(response)
            if (!json.optBoolean("success", false)) {
                Log.error(TAG, "拉取游戏金币红包列表返回错误: ${json.optString("errorMsg")}")
                return emptyList()
            }
            val dataObj = json.optJSONObject("data") ?: return emptyList()
            val currentGold = dataObj.optJSONObject("assetModuleVO")
                ?.optString("goldAmount")?.toLongOrNull() ?: 0L
            val prizesArray = extractCashPrizes(dataObj) ?: return emptyList()

            val resultList = mutableListOf<ExchangeItem>()
            for (i in 0 until prizesArray.length()) {
                val prizeObj = prizesArray.getJSONObject(i)
                val prizeConfigId = prizeObj.optString("prizeConfigId")
                if (prizeConfigId.isEmpty()) continue
                val amountStr = prizeObj.optString("prizeAmount")
                val amountNum = amountStr.toDoubleOrNull()
                if (amountNum != TARGET_PRIZE_AMOUNT) continue

                val unit = prizeObj.optString("prizeUnit", "元")
                val consumeGold = prizeObj.optJSONObject("confirmPopup")?.optString("consumeGold")
                    ?.toIntOrNull() ?: prizeObj.optInt("consumeGold", 0)
                val title = "${amountStr}${unit}现金红包"
                if (consumeGold > 0 && currentGold < consumeGold) {
                    Log.other("$TAG ℹ️ [$title] 当前金币 $currentGold 不足 ${consumeGold}，跳过构建")
                    continue
                }
                resultList.add(ExchangeItem(prizeConfigId, 0.0, consumeGold, title))
            }
            if (resultList.isEmpty()) {
                Log.other("$TAG ℹ️ 未匹配到可构建的 10 元现金红包")
            }
            resultList
        } catch (e: Exception) {
            Log.error(TAG, "构建秒杀条目失败: ${e.message}")
            emptyList()
        }
    }

    override fun tryExchange(item: ExchangeItem): Boolean {
        return buildLiveParams(item, logBuild = true)
    }

    private fun buildLiveParams(item: ExchangeItem, logBuild: Boolean = false): Boolean {
        return try {
            val response = GameCenterGoldRpc.queryGoldExgPrizePage()
            if (response.isEmpty()) {
                Log.error(TAG, "获取红包最新加签失败，prizeConfigId: ${item.code}")
                return false
            }
            val json = JSONObject(response)
            val dataObj = json.optJSONObject("data") ?: return false
            val prizesArray = extractCashPrizes(dataObj) ?: return false

            var prizeObj: JSONObject? = null
            for (i in 0 until prizesArray.length()) {
                val prize = prizesArray.getJSONObject(i)
                if (prize.optString("prizeConfigId") == item.code) {
                    prizeObj = prize
                    break
                }
            }
            if (prizeObj == null) {
                Log.error(TAG, "未在最新红包列表中查找到 prizeConfigId: ${item.code}")
                return false
            }

            item.exchangeParams = GameCenterGoldRpc.buildExchangeParams(
                prizeConfigId = item.code,
                outBizNo = prizeObj.optString("outBizNo"),
                sendSign = prizeObj.optString("sendSign"),
                sendSignNew = prizeObj.optString("sendSignNew"),
                withdrawalTierType = prizeObj.optString("withdrawalTierType")
            )
            if (logBuild) {
                Log.other("$TAG ✅ 已准备 [${item.name}] 秒杀参数 (状态: ${prizeObj.optString("prizeStatusText")})")
            }
            true
        } catch (e: Exception) {
            Log.error(TAG, "构建秒杀参数异常 [${item.name}]: ${e.message}")
            false
        }
    }

    override fun sendExchangeRequest(params: JSONArray, item: ExchangeItem): Boolean {
        return try {
            // 0点开抢瞬间先现拉一次最新 outBizNo / sendSignNew（抢光状态下预构建时可能无 outBizNo）
            buildLiveParams(item, logBuild = false)
            val liveParams = item.exchangeParams ?: params
            val responseStr = GameCenterGoldRpc.doGoldExchangePrize(liveParams)
            if (responseStr.isEmpty()) {
                Log.other("$TAG ❌ 兑换 [${item.name}] 返回为空")
                return false
            }
            val resJson = JSONObject(responseStr)
            if (resJson.optBoolean("success", false)) {
                val arrivalTips = resJson.optJSONObject("data")
                    ?.optString("arrivalTips", "现金已发放至【支付宝-余额】")
                    ?: "现金已发放至【支付宝-余额】"
                Log.other("$TAG 🎉 现金提现成功 [${item.name}] $arrivalTips")
                true
            } else {
                val errorMsg = resJson.optString("errorMsg", "未知错误")
                Log.other("$TAG ⚠️ 兑换 [${item.name}] 失败: $errorMsg")
                false
            }
        } catch (e: Exception) {
            Log.error(TAG, "兑换请求异常 [${item.name}]: ${e.message}")
            false
        }
    }
}
