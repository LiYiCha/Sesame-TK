package fansirsqi.xposed.sesame.task.antSports

import fansirsqi.xposed.sesame.util.DataStore
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TimeUtil
import fansirsqi.xposed.sesame.util.maps.UserMap
import org.json.JSONObject

/**
 * 抢好友大战子任务（主页收益泡泡收集、训练好友与抢购好友）。
 */
internal class SportsClubTask(
    private val getZeroTrainCoinCount: () -> Int,
    private val setZeroTrainCoinCount: (Int) -> Unit
) {
    private val TAG = "AntSports"

    private var zeroTrainCoinCount: Int
        get() = getZeroTrainCoinCount()
        set(value) = setZeroTrainCoinCount(value)

    /**
     * @brief 抢好友主页查询 + 训练好友收益泡泡收集
     */
    fun queryClubHome(zeroCoinLimit: Int) {
        try {
            val maxCount = zeroCoinLimit
            if (zeroTrainCoinCount >= maxCount) {
                val today = TimeUtil.getDateStr2()
                DataStore.put(AntSports.TRAIN_FRIEND_ZERO_COIN_DATE, today)
                Log.runtime(TAG, "✅ 训练好友获得0金币已达${maxCount}次上限，今日不再执行")
                return
            }
            val clubHomeData = JSONObject(AntSportsRpcCall.queryClubHome())
            processBubbleList(clubHomeData.optJSONObject("mainRoom"), zeroCoinLimit)
            val roomList = clubHomeData.optJSONArray("roomList")
            if (roomList != null) {
                for (i in 0 until roomList.length()) {
                    val room = roomList.optJSONObject(i)
                    processBubbleList(room, zeroCoinLimit)
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryClubHome err:", t)
        }
    }

    /**
     * @brief 训练好友收益泡泡收集逻辑
     */
    private fun processBubbleList(obj: JSONObject?, zeroCoinLimit: Int) {
        if (obj == null || !obj.has("bubbleList")) return
        try {
            val bubbleList = obj.getJSONArray("bubbleList")
            for (j in 0 until bubbleList.length()) {
                val bubble = bubbleList.getJSONObject(j)
                val bubbleId = bubble.optString("bubbleId")

                val responseStr = AntSportsRpcCall.pickBubbleTaskEnergy(bubbleId, false)
                val responseJson = JSONObject(responseStr)

                if (!ResChecker.checkRes(TAG, responseJson)) {
                    Log.error(TAG, "收取训练好友 失败: $responseStr")
                    continue
                }

                var amount = 0
                val data = responseJson.optJSONObject("data")
                if (data != null) {
                    val changeAmountStr = data.optString("changeAmount", "0")
                    amount = changeAmountStr.toIntOrNull() ?: 0
                }

                Log.other("训练好友💰️ [获得:$amount 金币]")

                if (amount <= 0) {
                    zeroTrainCoinCount++
                    val maxCount = zeroCoinLimit
                    if (zeroTrainCoinCount >= maxCount) {
                        val today = TimeUtil.getDateStr2()
                        DataStore.put(AntSports.TRAIN_FRIEND_ZERO_COIN_DATE, today)
                        Log.runtime(TAG, "✅ 连续获得0金币已达${maxCount}次，今日停止执行")
                        return
                    } else {
                        Log.runtime(TAG, "训练好友0金币计数: $zeroTrainCoinCount/$maxCount")
                    }
                }

                GlobalThreadPools.sleepCompat(1000)
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "processBubbleList 异常:", t)
        }
    }

    /**
     * @brief 训练好友：选取可训练好友并执行一次训练
     */
    fun queryTrainItem() {
        try {
            val clubHomeData = JSONObject(AntSportsRpcCall.queryClubHome())
            val roomList = clubHomeData.optJSONArray("roomList") ?: return

            for (i in 0 until roomList.length()) {
                val room = roomList.optJSONObject(i) ?: continue
                val memberList = room.optJSONArray("memberList") ?: continue

                for (j in 0 until memberList.length()) {
                    val member = memberList.optJSONObject(j) ?: continue
                    val trainInfo = member.optJSONObject("trainInfo")
                    if (trainInfo == null || trainInfo.optBoolean("training", false)) continue

                    val memberId = member.optString("memberId")
                    val originBossId = member.optString("originBossId")
                    val userName = UserMap.getMaskName(originBossId) ?: originBossId

                    val responseData = AntSportsRpcCall.queryTrainItem()
                    val responseJson = JSONObject(responseData)
                    if (!ResChecker.checkRes(TAG, responseJson)) {
                        Log.runtime(
                            TAG,
                            "queryTrainItem rpc failed: ${responseJson.optString("resultDesc")}"
                        )
                        return
                    }

                    var bizId = responseJson.optString("bizId", "")
                    // 关联广告任务ID与训练业务号分离，上报 completeAdTask 时使用
                    val relatedTaskId = responseJson.optJSONObject("taskDetail")?.optString("taskId", "") ?: ""

                    val trainItemList = responseJson.optJSONArray("trainItemList")
                    if (bizId.isEmpty() || trainItemList == null || trainItemList.length() == 0) {
                        Log.runtime(TAG, "queryTrainItem response missing bizId or trainItemList")
                        return
                    }

                    var bestItem: JSONObject? = null
                    var bestProduction = -1
                    for (k in 0 until trainItemList.length()) {
                        val item = trainItemList.optJSONObject(k) ?: continue
                        val production = item.optInt("production", 0)
                        if (production > bestProduction) {
                            bestProduction = production
                            bestItem = item
                        }
                    }

                    if (bestItem == null) return

                    val itemType = bestItem.optString("itemType")
                    val trainItemName = bestItem.optString("name")

                    val trainMemberResponse = AntSportsRpcCall.trainMember(
                        bizId,
                        itemType,
                        memberId,
                        originBossId
                    )
                    val trainMemberJson = JSONObject(trainMemberResponse)
                    if (!ResChecker.checkRes(TAG, trainMemberJson)) {
                        Log.runtime(
                            TAG,
                            "trainMember request failed: ${trainMemberJson.optString("resultDesc")}"
                        )
                        return
                    }

                    Log.other("训练好友🥋[训练:$userName $trainItemName]")

                    // 上报关联广告任务
                    if (relatedTaskId.isNotEmpty()) {
                        GlobalThreadPools.sleepCompat(800)
                        try {
                            val adJo = JSONObject(AntSportsRpcCall.completeAdTask(relatedTaskId, bizId))
                            if (ResChecker.checkRes(TAG, adJo)) {
                                Log.runtime(TAG, "好友训练关联广告任务已上报")
                            } else {
                                Log.error(TAG, "好友训练关联广告任务上报失败: ${adJo.optString("resultDesc")}")
                            }
                        } catch (t: Throwable) {
                            Log.printStackTrace(TAG, "completeAdTask err:", t)
                        }
                    }

                    // 回查确认训练已开始，未确认则本轮停止
                    GlobalThreadPools.sleepCompat(1000)
                    try {
                        val refreshedHome = JSONObject(AntSportsRpcCall.queryClubHome())
                        var confirmed = false
                        val refreshedRooms = refreshedHome.optJSONArray("roomList")
                        for (ri in 0 until (refreshedRooms?.length() ?: 0)) {
                            val refreshedMembers = refreshedRooms?.optJSONObject(ri)?.optJSONArray("memberList") ?: continue
                            for (mi in 0 until refreshedMembers.length()) {
                                val m = refreshedMembers.optJSONObject(mi) ?: continue
                                if (m.optString("memberId") == memberId && m.optString("originBossId") == originBossId) {
                                    confirmed = m.optJSONObject("trainInfo")?.optBoolean("training", false) == true
                                }
                            }
                        }
                        if (confirmed) {
                            Log.runtime(TAG, "训练回查确认：$userName 已进入训练")
                        } else {
                            Log.error(TAG, "训练回查未确认 $userName 进入训练，本轮停止")
                            return
                        }
                    } catch (t: Throwable) {
                        Log.printStackTrace(TAG, "训练回查 err:", t)
                    }
                    return
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryTrainItem err:", t)
        }
    }

    /**
     * @brief 抢好友大战：抢购好友逻辑
     */
    fun buyMember(originBossIdList: Collection<String>, battleForFriendType: Int, trainFriend: Boolean) {
        try {
            val clubHomeResponse = AntSportsRpcCall.queryClubHome()
            GlobalThreadPools.sleepCompat(500)
            val clubHomeJson = JSONObject(clubHomeResponse)

            if ("ENABLE" != clubHomeJson.optString("clubAuth")) {
                Log.runtime(TAG, "抢好友大战🧑‍🤝‍🧑未授权开启")
                return
            }

            val assetsInfo = clubHomeJson.optJSONObject("assetsInfo") ?: return
            val coinBalance = assetsInfo.optInt("energyBalance", 0)
            if (coinBalance <= 0) {
                Log.runtime(TAG, "抢好友大战🧑‍🤝‍🧑当前能量为0，跳过抢好友")
                return
            }

            val roomList = clubHomeJson.optJSONArray("roomList") ?: return

            for (i in 0 until roomList.length()) {
                val room = roomList.optJSONObject(i) ?: continue
                val memberList = room.optJSONArray("memberList")

                if (memberList != null && memberList.length() > 0) continue

                val roomId = room.optString("roomId")
                if (roomId.isEmpty()) continue

                val memberPriceResult = AntSportsRpcCall.queryMemberPriceRanking(coinBalance)
                GlobalThreadPools.sleepCompat(500)
                val memberPriceJson = JSONObject(memberPriceResult)
                if (!memberPriceJson.optBoolean("success", true)) {
                    Log.error(TAG, "queryMemberPriceRanking err: ${memberPriceJson.optString("resultDesc")}")
                    continue
                }

                val memberDetailList = memberPriceJson.optJSONArray("memberDetailList") ?: run {
                    Log.runtime(TAG, "抢好友大战🧑‍🤝‍🧑暂无可抢好友")
                    continue
                }

                for (j in 0 until memberDetailList.length()) {
                    val detail = memberDetailList.optJSONObject(j) ?: continue
                    val memberModel = detail.optJSONObject("memberModel") ?: continue

                    val originBossId = memberModel.optString("originBossId")
                    val memberIdFromRank = memberModel.optString("memberId")
                    if (originBossId.isEmpty() || memberIdFromRank.isEmpty()) continue

                    var isTarget = originBossIdList.contains(originBossId)
                    if (battleForFriendType == AntSports.BattleForFriendType.DONT_ROB) {
                        isTarget = !isTarget
                    }
                    if (!isTarget) continue

                    val priceInfoObj = memberModel.optJSONObject("priceInfo") ?: continue
                    val price = priceInfoObj.optInt("price", Int.MAX_VALUE)
                    if (price > coinBalance) continue

                    val clubMemberResult = AntSportsRpcCall.queryClubMember(memberIdFromRank, originBossId)
                    GlobalThreadPools.sleepCompat(500)
                    val clubMemberDetailJson = JSONObject(clubMemberResult)
                    if (!clubMemberDetailJson.optBoolean("success", true) ||
                        !clubMemberDetailJson.has("member")
                    ) continue

                    val memberObj = clubMemberDetailJson.getJSONObject("member")
                    val currentBossId = memberObj.optString("currentBossId")
                    val memberId = memberObj.optString("memberId")
                    val priceInfoFull = memberObj.optJSONObject("priceInfo") ?: continue

                    if (currentBossId.isEmpty() || memberId.isEmpty()) continue

                    val priceInfoStr = priceInfoFull.toString()

                    val buyMemberResult = AntSportsRpcCall.buyMember(
                        currentBossId,
                        memberId,
                        originBossId,
                        priceInfoStr,
                        roomId
                    )
                    GlobalThreadPools.sleepCompat(500)
                    val buyMemberResponse = JSONObject(buyMemberResult)

                    if (ResChecker.checkRes(TAG, buyMemberResponse)) {
                        val userName = UserMap.getMaskName(originBossId) ?: originBossId
                        Log.other("抢购好友🥋[成功:将 $userName 抢回来]")
                        if (trainFriend) {
                            queryTrainItem()
                        }
                        return
                    } else if ("CLUB_AMOUNT_NOT_ENOUGH" == buyMemberResponse.optString("resultCode")) {
                        Log.runtime(TAG, "[能量🎈不足，无法完成抢购好友！]")
                        return
                    } else if ("CLUB_MEMBER_TRADE_PROTECT" == buyMemberResponse.optString("resultCode")) {
                        Log.runtime(TAG, "[暂时无法抢购好友，给Ta一段独处的时间吧！]")
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "buyMember err:", t)
        }
    }
}
