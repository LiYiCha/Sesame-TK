package fansirsqi.xposed.sesame.task.antMember

import fansirsqi.xposed.sesame.data.Status.Companion.hasFlagToday
import fansirsqi.xposed.sesame.data.Status.Companion.setFlagToday
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import org.json.JSONObject
import kotlin.random.Random

/**
 * 黄金票子任务（签到、任务大奖、猜涨跌与整百提取）。
 */
internal object MemberGoldTicketTask {

    private const val TAG = "AntMember"

    fun run(
        doSignIn: Boolean,
        doConsume: Boolean,
        enableGuess: Boolean,
        guessStrategy: Int
    ) {
        try {
            var homeResult: JSONObject? = null
            if (doSignIn) {
                val homeRes = AntMemberRpcCall.queryWelfareHome()
                if (homeRes != null) {
                    val homeJson = JSONObject(homeRes)
                    if (ResChecker.checkRes(TAG, homeJson)) {
                        homeResult = homeJson.optJSONObject("result")
                    }
                }
            }

            if (doSignIn && homeResult != null) {
                doSignIn(homeResult)
                val taskModule = homeResult.optJSONObject("taskModule")
                if (taskModule?.optBoolean("canTriggerBigPrize") == true) {
                    val bigRaw = AntMemberRpcCall.goldTicketTriggerBigPrize()
                    val bigJo = runCatching { JSONObject(bigRaw) }.getOrNull()
                    if (bigJo != null && ResChecker.checkRes(TAG, bigJo)) {
                        val amount = bigJo.optJSONObject("result")?.optJSONObject("bigPrizeInfo")?.optString("amount").orEmpty()
                        Log.other("黄金票🎫[任务大奖领取成功]${if (amount.isNotEmpty()) "#${amount}元" else ""}")
                    } else {
                        Log.error(TAG, "黄金票🎫[任务大奖领取失败]: $bigRaw")
                    }
                }
            }
            if (doSignIn && enableGuess) {
                doGuess(guessStrategy)
            }

            if (doConsume) {
                doConsume()
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
    }

    private fun doGuess(strategy: Int) {
        val symbol = "1A0001.SH"
        try {
            val queryRaw = AntMemberRpcCall.queryGoldTicketGuess(symbol, null)
            if (queryRaw.isEmpty()) return
            val queryJo = JSONObject(queryRaw)
            val result = queryJo.optJSONObject("result")
            if (result != null && result.opt("isAdmitGoldTickets") == false) {
                Log.runtime(TAG, "黄金票猜涨跌：当前账号暂未开放参与资格")
                return
            }
            if (!ResChecker.checkRes(TAG, queryJo) || result == null || result.opt("success") == false) {
                return
            }

            val reward = result.optJSONObject("reward")
            if (result.optBoolean("isShowReward") && result.optBoolean("rewardSuc") &&
                reward?.optString("guessCorrect") == "CORRECT" && reward.optString("status") == "INIT"
            ) {
                val chipId = reward.optString("chipId")
                if (chipId.isNotEmpty()) {
                    val claimRaw = AntMemberRpcCall.queryGoldTicketGuess(symbol, chipId)
                    val claimJo = runCatching { JSONObject(claimRaw) }.getOrNull()
                    val claimRes = claimJo?.optJSONObject("result")
                    if (claimJo != null && ResChecker.checkRes(TAG, claimJo) && claimRes != null && claimRes.opt("success") != false) {
                        val rewardDay = reward.optString("rewardDay")
                        Log.other("黄金票🎫[猜中奖励领取]#$rewardDay")
                    } else {
                        Log.error(TAG, "黄金票🎫[猜中奖励领取失败]: $claimRaw")
                    }
                }
            }

            val admission = result.opt("isAdmitGoldTickets") as? Boolean ?: return
            val statuses = result.optJSONArray("guessStatus") ?: return
            var direction = ""
            for (i in 0 until statuses.length()) {
                val statusObj = statuses.optJSONObject(i) ?: continue
                if (!statusObj.optBoolean("status", false)) continue
                val guessDay = statusObj.optString("nextGuessDay").ifBlank { statusObj.optString("ratioGuessDay") }
                if (guessDay.isBlank()) continue
                if (hasFlagToday("antMember::goldTicketGuess::$guessDay")) continue

                if (direction.isBlank()) {
                    direction = when (strategy) {
                        0, 1 -> {
                            val rate = result.optJSONObject("dailyRate")
                            val upCount = rate?.optLong("upGuessCount", -1L) ?: -1L
                            val downCount = rate?.optLong("downGuessCount", -1L) ?: -1L
                            val chooseUp = if (strategy == 1 && upCount >= 0 && downCount >= 0 && upCount != downCount) {
                                upCount > downCount
                            } else {
                                Random.nextInt(0, 2) == 0
                            }
                            if (chooseUp) "UP" else "DOWN"
                        }
                        2 -> "UP"
                        3 -> "DOWN"
                        else -> "UP"
                    }
                }
                val submitRaw = AntMemberRpcCall.submitGoldTicketGuess(symbol, guessDay, direction, admission)
                val submitJo = runCatching { JSONObject(submitRaw) }.getOrNull()
                val submitRes = submitJo?.optJSONObject("result")
                if (submitJo != null && ResChecker.checkRes(TAG, submitJo) && submitRes?.optBoolean("success") == true) {
                    setFlagToday("antMember::goldTicketGuess::$guessDay")
                    Log.other("黄金票🎫[猜涨跌]#$guessDay 选择${if (direction == "UP") "涨" else "跌"}")
                } else {
                    Log.error(TAG, "黄金票🎫[猜涨跌提交失败][$guessDay]: $submitRaw")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "doGoldTicketGuess err:", t)
        }
    }

    private fun doSignIn(homeResult: JSONObject) {
        try {
            val signObj = homeResult.optJSONObject("sign")
            if (signObj != null) {
                val todayHasSigned = signObj.optBoolean("todayHasSigned", false)
                if (!todayHasSigned) {
                    Log.runtime("黄金票🎫[准备签到]")
                    val signRes = AntMemberRpcCall.welfareCenterTrigger("SIGN")
                    val signJson = JSONObject(signRes)
                    if (ResChecker.checkRes(TAG, signJson)) {
                        val signResult = signJson.optJSONObject("result")
                        var amount = ""
                        if (signResult != null && signResult.has("prize")) {
                            amount = signResult.getJSONObject("prize").optString("amount")
                        }
                        Log.other("黄金票🎫[签到成功]#获得: $amount")
                    }
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
    }

    private fun doConsume() {
        try {
            val queryRes = AntMemberRpcCall.queryConsumeHome() ?: return
            val queryJson = JSONObject(queryRes)
            if (!ResChecker.checkRes(TAG, queryJson)) return
            val result = queryJson.optJSONObject("result") ?: return
            val assetInfo = result.optJSONObject("assetInfo") ?: return
            val availableAmount = assetInfo.optInt("availableAmount", 0)
            val extractAmount = (availableAmount / 100) * 100

            if (extractAmount < 100) {
                if (!hasFlagToday("GoldTicket_LowBalance_Logged")) {
                    Log.runtime("黄金票🎫[余额不足] 当前: $availableAmount，最低需100")
                    setFlagToday("GoldTicket_LowBalance_Logged")
                }
                return
            }

            var productId = ""
            val product = result.optJSONObject("product")
            if (product != null) {
                productId = product.optString("productId")
            } else if (result.has("productList") && result.optJSONArray("productList") != null && (result.optJSONArray(
                    "productList"
                )?.length() ?: 0) > 0
            ) {
                productId = result.optJSONArray("productList")?.optJSONObject(0)?.optString("productId") ?: ""
            }

            if (productId.isEmpty()) {
                Log.error("黄金票🎫[提取异常] 未找到有效的基金ID")
                return
            }

            var bonusAmount = 0
            val bonusInfo = result.optJSONObject("bonusInfo")
            if (bonusInfo != null) {
                bonusAmount = bonusInfo.optInt("bonusAmount", 0)
            }

            Log.runtime("黄金票🎫[开始提取] 计划: $extractAmount 份 (持有: $availableAmount)")
            val submitRes = AntMemberRpcCall.submitConsume(extractAmount, productId, bonusAmount)

            if (submitRes != null) {
                val submitJson = JSONObject(submitRes)
                if (ResChecker.checkRes(TAG, submitJson)) {
                    val submitResult = submitJson.optJSONObject("result")
                    val writeOffNo = if (submitResult != null) submitResult.optString("writeOffNo") else ""

                    if (writeOffNo.isNotEmpty()) {
                        val resultRaw = AntMemberRpcCall.queryConsumeResult(writeOffNo)
                        val resultJo = runCatching { JSONObject(resultRaw) }.getOrNull()
                        val state = resultJo?.optJSONObject("result")?.optString("status").orEmpty()
                        Log.other("黄金票🎫[提取已受理]#消耗: $extractAmount 份${if (state.isNotEmpty()) " ($state)" else ""}")
                    } else {
                        Log.error("黄金票🎫[提取失败] 未返回核销码")
                    }
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, e)
        }
    }
}
