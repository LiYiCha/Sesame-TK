package fansirsqi.xposed.sesame.task.otherTask2.gameCenter

import fansirsqi.xposed.sesame.hook.RequestManager
import org.json.JSONArray
import org.json.JSONObject

/**
 * 游戏中心金币提现/红包共享 RPC 封装
 * 供 GameCenterGold（常规任务）与 GameCenterGoldEX（整点秒杀）共用
 */
object GameCenterGoldRpc {
    const val GIT = "9e159d58cce04c13a"
    const val APP_ID = "2021003125685383"
    const val P2E_VERSION = ""

    private const val METHOD_QUERY_PRIZE_PAGE = "com.alipay.gamecenteruprod.biz.rpc.p2e.queryGoldExgPrizePage"
    private const val METHOD_DO_EXCHANGE = "com.alipay.gamecenteruprod.biz.rpc.p2e.doGoldExchangePrize"

    fun queryGoldExgPrizePage(): String {
        val params = "[{\"__git\":\"$GIT\",\"appId\":\"$APP_ID\",\"p2eVersion\":\"$P2E_VERSION\"}]"
        return RequestManager.requestString(METHOD_QUERY_PRIZE_PAGE, params)
    }

    fun buildExchangeParams(
        prizeConfigId: String,
        outBizNo: String,
        sendSign: String,
        sendSignNew: String,
        withdrawalTierType: String
    ): JSONArray {
        val obj = JSONObject().apply {
            put("__git", GIT)
            put("appId", APP_ID)
            put("outBizNo", outBizNo)
            put("p2eVersion", P2E_VERSION)
            put("prizeConfigId", prizeConfigId)
            put("sendSign", sendSign)
            put("sendSignNew", sendSignNew)
            put("withdrawalTierType", withdrawalTierType)
        }
        return JSONArray().put(obj)
    }

    fun doGoldExchangePrize(
        prizeConfigId: String,
        outBizNo: String,
        sendSign: String,
        sendSignNew: String,
        withdrawalTierType: String
    ): String {
        val params = buildExchangeParams(prizeConfigId, outBizNo, sendSign, sendSignNew, withdrawalTierType)
        return doGoldExchangePrize(params)
    }

    fun doGoldExchangePrize(params: JSONArray): String {
        return RequestManager.requestString(METHOD_DO_EXCHANGE, params.toString())
    }

    fun extractCashPrizes(dataObj: JSONObject): JSONArray? {
        val cashModule = dataObj.optJSONObject("cashExchangeModule")
        val cashPrizes = cashModule?.optJSONArray("prizes")
        if (cashPrizes != null && cashPrizes.length() > 0) return cashPrizes
        return dataObj.optJSONArray("exgPrizes")
    }
}
