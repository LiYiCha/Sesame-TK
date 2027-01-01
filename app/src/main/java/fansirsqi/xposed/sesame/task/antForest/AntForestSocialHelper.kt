package fansirsqi.xposed.sesame.task.antForest

import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.entity.KVMap
import fansirsqi.xposed.sesame.hook.Toast
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.maps.UserMap
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.min

/**
 * 蚂蚁森林浇水金球、好友浇水、赠送道具领取、动物派遣能量、炸弹卡能量、礼盒与复活辅助类。
 */
internal class AntForestSocialHelper(private val host: AntForest) {

    private fun interface JsonArrayHandler {
        fun handle(array: JSONArray?)
    }

    private fun processJsonArray(
        initialObj: JSONObject?,
        arrayKey: String?,
        handler: JsonArrayHandler
    ) {
        var hasMore: Boolean
        var currentObj = initialObj
        do {
            val jsonArray = currentObj?.optJSONArray(arrayKey)
            if (jsonArray != null && jsonArray.length() > 0) {
                handler.handle(jsonArray)
                hasMore = jsonArray.length() >= 20
            } else {
                hasMore = false
            }
            if (hasMore) {
                GlobalThreadPools.sleepCompat(2000L)
                currentObj = host.querySelfHome()
            }
        } while (hasMore)
    }

    fun wateringBubbles(selfHomeObj: JSONObject?) {
        processJsonArray(selfHomeObj, "wateringBubbles") { arr ->
            collectWateringBubbles(arr!!)
        }
    }

    fun givenProps(selfHomeObj: JSONObject?) {
        processJsonArray(selfHomeObj, "givenProps") { arr ->
            collectGivenProps(arr!!)
        }
    }

    private fun collectWateringBubbles(wateringBubbles: JSONArray) {
        for (i in 0..<wateringBubbles.length()) {
            try {
                val wateringBubble = wateringBubbles.getJSONObject(i)
                when (val bizType = wateringBubble.getString("bizType")) {
                    "jiaoshui" -> collectWater(wateringBubble)
                    "fuhuo" -> collectRebornEnergy()
                    "baohuhuizeng" -> collectReturnEnergy(wateringBubble)
                    else -> {
                        Log.runtime(TAG, "未知bizType: $bizType")
                        continue
                    }
                }
                GlobalThreadPools.sleepCompat(500L)
            } catch (e: JSONException) {
                Log.runtime(TAG, "浇水金球JSON解析错误: " + e.message)
            } catch (e: RuntimeException) {
                Log.runtime(TAG, "浇水金球处理异常: " + e.message)
            }
        }
    }

    private fun collectWater(wateringBubble: JSONObject) {
        try {
            val id = wateringBubble.getLong("id")
            val response = AntForestRpcCall.collectEnergy("jiaoshui", host.selfId, id)
            processCollectResult(response, "收取金球🍯浇水")
        } catch (e: JSONException) {
            Log.runtime(TAG, "收取浇水JSON解析错误: " + e.message)
        }
    }

    private fun collectRebornEnergy() {
        try {
            val response = AntForestRpcCall.collectRebornEnergy()
            processCollectResult(response, "收取金球🍯复活")
        } catch (e: RuntimeException) {
            Log.runtime(TAG, "收取金球运行时异常: " + e.message)
        }
    }

    private fun collectReturnEnergy(wateringBubble: JSONObject) {
        try {
            val friendId = wateringBubble.getString("userId")
            val id = wateringBubble.getLong("id")
            val response = AntForestRpcCall.collectEnergy("baohuhuizeng", host.selfId, id)
            processCollectResult(
                response,
                "收取金球🍯[" + UserMap.getMaskName(friendId) + "]复活回赠"
            )
        } catch (e: JSONException) {
            Log.runtime(TAG, "收取金球回赠JSON解析错误: " + e.message)
        }
    }

    private fun processCollectResult(response: String, successMessage: String?) {
        try {
            val joEnergy = JSONObject(response)
            if (ResChecker.checkRes(TAG + "收集能量失败:", joEnergy)) {
                val bubbles = joEnergy.getJSONArray("bubbles")
                if (bubbles.length() > 0) {
                    val collected = bubbles.getJSONObject(0).getInt("collectedEnergy")
                    if (collected > 0) {
                        val msg = successMessage + "[" + collected + "g]"
                        Log.forest(msg)
                        Toast.show(msg)
                    } else {
                        Log.runtime(successMessage + "失败")
                    }
                } else {
                    Log.runtime(successMessage + "失败: 未找到金球信息")
                }
            } else {
                Log.runtime(successMessage + "失败:" + joEnergy.getString("resultDesc"))
                Log.runtime(response)
            }
        } catch (e: JSONException) {
            Log.runtime(TAG, "JSON解析错误: " + e.message)
        } catch (e: Exception) {
            Log.runtime(TAG, "处理收能量结果错误: " + e.message)
        }
    }

    private fun collectGivenProps(givenProps: JSONArray) {
        try {
            for (i in 0..<givenProps.length()) {
                val jo = givenProps.getJSONObject(i)
                val giveConfigId = jo.getString("giveConfigId")
                val giveId = jo.getString("giveId")
                val propConfig = jo.getJSONObject("propConfig")
                val propName = propConfig.getString("propName")
                try {
                    val response = AntForestRpcCall.collectProp(giveConfigId, giveId)
                    val responseObj = JSONObject(response)
                    if (ResChecker.checkRes(TAG + "领取道具失败:", responseObj)) {
                        val str = "领取道具🎭[$propName]"
                        Log.forest(str)
                        Toast.show(str)
                    } else {
                        Log.runtime(
                            TAG,
                            "领取道具🎭[" + propName + "]失败:" + responseObj.getString("resultDesc")
                        )
                        Log.runtime(response)
                    }
                } catch (e: Exception) {
                    Log.printStackTrace(TAG, "领取道具时发生错误: " + e.message, e)
                }
                GlobalThreadPools.sleepCompat(1000L)
            }
        } catch (e: JSONException) {
            Log.printStackTrace(TAG, "givenProps JSON解析错误: " + e.message, e)
        }
    }

    fun handleUserProps(selfHomeObj: JSONObject) {
        try {
            val usingUserProps = if (host.isTeam(selfHomeObj)) {
                selfHomeObj.optJSONObject("teamHomeResult")
                    ?.optJSONObject("mainMember")
                    ?.optJSONArray("usingUserProps")
                    ?: JSONArray()
            } else {
                selfHomeObj.optJSONArray("usingUserPropsNew") ?: JSONArray()
            }
            AntForest.canConsumeAnimalProp = true
            if (usingUserProps.length() == 0) {
                return
            }
            for (i in 0..<usingUserProps.length()) {
                val jo = usingUserProps.getJSONObject(i)
                if ("animal" != jo.getString("propGroup")) {
                    continue
                }
                AntForest.canConsumeAnimalProp = false
                val extInfo = JSONObject(jo.getString("extInfo"))
                if (extInfo.optBoolean("isCollected")) {
                    Log.runtime(TAG, "动物派遣能量已被收取")
                    continue
                }
                val propId = jo.getString("propId")
                val propType = jo.getString("propType")
                val shortDay = extInfo.getString("shortDay")
                val animalName = extInfo.getJSONObject("animal").getString("name")
                val response = AntForestRpcCall.collectAnimalRobEnergy(propId, propType, shortDay)
                val responseObj = JSONObject(response)
                if (ResChecker.checkRes(TAG + "收取动物派遣能量失败:", responseObj)) {
                    val energy = extInfo.optInt("energy", 0)
                    AntForest.totalCollected += energy
                    val str = "收取[" + animalName + "]派遣能量🦩[" + energy + "g]"
                    Toast.show(str)
                    Log.forest(str)
                } else {
                    Log.runtime(TAG, "收取动物能量失败: " + responseObj.getString("resultDesc"))
                    Log.runtime(response)
                }
                GlobalThreadPools.sleepCompat(300L)
                break
            }
        } catch (e: JSONException) {
            Log.printStackTrace(e)
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "handleUserProps err", e)
        }
    }

    fun collectEnergyBomb(selfHomeObj: JSONObject) {
        try {
            val usingUserProps = if (host.isTeam(selfHomeObj)) {
                selfHomeObj.optJSONObject("teamHomeResult")
                    ?.optJSONObject("mainMember")
                    ?.optJSONArray("usingUserProps")
                    ?: JSONArray()
            } else {
                selfHomeObj.optJSONArray("usingUserPropsNew") ?: JSONArray()
            }

            if (usingUserProps.length() == 0) return

            for (i in 0..<usingUserProps.length()) {
                val jo = usingUserProps.getJSONObject(i)
                if ("energyBombCard" != jo.getString("propGroup")) {
                    continue
                }
                val extInfoStr = jo.optString("extInfo")
                if (extInfoStr.isEmpty()) continue
                val extInfo = JSONObject(extInfoStr)
                val remainEnergy = extInfo.optInt("remainEnergy", 0)

                if (remainEnergy > 0) {
                    val propId = jo.getString("propId")
                    val propName = jo.getString("propName")
                    Log.runtime(TAG, "发现[$propName]有 $remainEnergy g能量待收取，尝试收取...")

                    val response = AntForestRpcCall.collectBombCardEnergy(propId)
                    val responseObj = JSONObject(response)
                    if (ResChecker.checkRes(TAG + "收取炸弹卡能量失败:", responseObj)) {
                        val collected = responseObj.optInt("collectEnergy", 0)
                        AntForest.totalCollected += collected
                        val str = "收取炸弹卡能量💥[$collected g]"
                        Toast.show(str)
                        Log.forest(str)
                        host.updateSelfHomePage()
                    } else {
                        Log.runtime(TAG, "收取炸弹卡失败: " + responseObj.getString("resultDesc"))
                    }
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "collectEnergyBomb err", e)
        }
    }

    fun waterFriends() {
        try {
            val friendMap = host.waterFriendList!!.value
            val notify = host.notifyFriend!!.value

            for (friendEntry in friendMap.entries) {
                val uid = friendEntry.key
                if (host.selfId == uid) {
                    continue
                }
                var waterCount = friendEntry.value
                if (waterCount == null || waterCount <= 0) {
                    continue
                }
                waterCount = min(waterCount, 3)

                val completedCount = Status.getWaterFriendTodayCount(uid)
                val remainingCount = waterCount - (completedCount ?: 0)
                if (remainingCount > 0) {
                    try {
                        val response = AntForestRpcCall.queryFriendHomePage(uid, null)
                        val jo = JSONObject(response)
                        if (ResChecker.checkRes("$TAG[queryFriendHome]", jo)) {
                            val bizNo = jo.getString("bizNo")
                            val waterCountKVNode = returnFriendWater(
                                uid, bizNo, remainingCount, host.waterFriendCount!!.value, notify
                            )
                            val actualWaterCount: Int = waterCountKVNode.key!!
                            if (actualWaterCount > 0) {
                                Status.waterFriendToday(uid, (completedCount ?: 0) + actualWaterCount)
                            }
                            if (java.lang.Boolean.FALSE == waterCountKVNode.value) {
                                break
                            }
                        } else {
                            Log.runtime(jo.getString("resultDesc"))
                        }
                    } catch (e: JSONException) {
                        Log.runtime(TAG, "waterFriends JSON解析错误: " + e.message)
                    } catch (t: Throwable) {
                        Log.printStackTrace(TAG, t)
                    }
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "未知错误: " + e.message, e)
        }
    }

    fun returnFriendWater(
        userId: String?,
        bizNo: String?,
        count: Int,
        waterEnergy: Int,
        notifyFriend: Boolean
    ): KVMap<Int?, Boolean?> {
        if (bizNo == null || bizNo.isEmpty()) {
            return KVMap(0, true)
        }

        var wateredTimes = 0
        var isContinue = true

        try {
            val energyId = AntForestPropHelpers.getEnergyId(waterEnergy)
            var waterCount = 1
            var retryCount = 0
            label@ while (waterCount <= count) {
                val rpcResponse = AntForestRpcCall.transferEnergy(userId, bizNo, energyId, notifyFriend)
                if (rpcResponse.isEmpty()) {
                    Log.runtime(TAG, "好友浇水返回空: " + UserMap.getMaskName(userId))
                    isContinue = false
                    break
                }

                val jo = JSONObject(rpcResponse)
                val errorCode = jo.optString("error")
                if ("1009" == errorCode) {
                    Log.runtime(TAG, "好友浇水🚿访问被拒绝: " + UserMap.getMaskName(userId))
                    isContinue = false
                    break
                } else if ("3000" == errorCode) {
                    if (++retryCount > 3) {
                        Log.runtime(TAG, "好友浇水🚿系统错误重试超限，停止浇水: " + UserMap.getMaskName(userId))
                        isContinue = false
                        break
                    }
                    Log.runtime(TAG, "好友浇水🚿系统错误，稍后重试: " + UserMap.getMaskName(userId))
                    Thread.sleep(500)
                    continue
                }

                val resultCode = jo.optString("resultCode")
                when (resultCode) {
                    "SUCCESS" -> {
                        val userBaseInfo = jo.optJSONObject("userBaseInfo")
                        val currentEnergy = userBaseInfo?.optInt("currentEnergy", 0) ?: "未知"
                        val totalEnergy = userBaseInfo?.optInt("totalEnergy", 0) ?: "未知"
                        Log.forest("好友浇水🚿[${UserMap.getMaskName(userId)}]#$waterEnergy g，当前能量状态 [$currentEnergy/$totalEnergy g]")
                        wateredTimes++
                        GlobalThreadPools.sleepCompat(1200L)
                    }

                    "WATERING_TIMES_LIMIT" -> {
                        Log.runtime(TAG, "好友浇水🚿今日已达上限: " + UserMap.getMaskName(userId))
                        wateredTimes = 3
                        break@label
                    }

                    "ENERGY_INSUFFICIENT" -> {
                        Log.runtime(TAG, "好友浇水🚿" + jo.optString("resultDesc"))
                        isContinue = false
                        break@label
                    }

                    else -> {
                        Log.runtime(TAG, "好友浇水🚿" + jo.optString("resultDesc"))
                        Log.runtime(jo.toString())
                    }
                }
                waterCount++
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "returnFriendWater err", t)
        }

        return KVMap(wateredTimes, isContinue)
    }

    fun collectGiftBox(userHomeObj: JSONObject) {
        try {
            val giftBoxInfo = userHomeObj.optJSONObject("giftBoxInfo")
            val userEnergy = userHomeObj.optJSONObject("userEnergy")
            val userId = if (userEnergy == null) UserMap.currentUid else userEnergy.optString("userId")
            if (giftBoxInfo != null) {
                val giftBoxList = giftBoxInfo.optJSONArray("giftBoxList")
                if (giftBoxList != null && giftBoxList.length() > 0) {
                    for (ii in 0..<giftBoxList.length()) {
                        try {
                            val giftBox = giftBoxList.getJSONObject(ii)
                            val giftBoxId = giftBox.getString("giftBoxId")
                            val title = giftBox.getString("title")
                            val giftBoxResult =
                                JSONObject(AntForestRpcCall.collectFriendGiftBox(giftBoxId, userId))
                            if (!ResChecker.checkRes(TAG + "领取好友礼盒失败:", giftBoxResult)) {
                                Log.runtime(giftBoxResult.getString("resultDesc"))
                                Log.runtime(giftBoxResult.toString())
                                continue
                            }
                            val energy = giftBoxResult.optInt("energy", 0)
                            Log.forest("礼盒能量🎁[" + UserMap.getMaskName(userId) + "-" + title + "]#" + energy + "g")
                        } catch (t: Throwable) {
                            Log.printStackTrace(t)
                            break
                        } finally {
                            GlobalThreadPools.sleepCompat(500L)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(e)
        }
    }

    fun recordHelpFriendCandidate(
        userHomeObj: JSONObject,
        candidates: ConcurrentHashMap<String, Int>
    ) {
        try {
            val wateringBubbles = userHomeObj.optJSONArray("wateringBubbles") ?: return
            val userEnergy = userHomeObj.optJSONObject("userEnergy") ?: return
            val userId = userEnergy.optString("userId", "")
            if (userId.isEmpty() || userId == host.selfId) return
            var bestEnergy = -1
            for (j in 0..<wateringBubbles.length()) {
                val wateringBubble = wateringBubbles.optJSONObject(j) ?: continue
                if ("fuhuo" != wateringBubble.optString("bizType")) continue
                if (wateringBubble.optJSONObject("extInfo")?.optInt("restTimes", 0) == 0) {
                    Status.protectBubbleToday(host.selfId)
                    return
                }
                if (!wateringBubble.optBoolean("canProtect")) continue
                val fullEnergy = wateringBubble.optInt("fullEnergy", 0)
                if (fullEnergy > bestEnergy) {
                    bestEnergy = fullEnergy
                }
            }
            if (bestEnergy >= 0) {
                candidates.merge(userId, bestEnergy) { oldVal, newVal -> maxOf(oldVal, newVal) }
            }
        } catch (e: Exception) {
            Log.printStackTrace(e)
        }
    }

    fun protectFriendEnergyCandidates(candidates: ConcurrentHashMap<String, Int>) {
        if (candidates.isEmpty() || !Status.canProtectBubbleToday(host.selfId) || AntForest.errorWait) return
        val sorted = candidates.entries
            .sortedByDescending { it.value }
            .take(AntForest.HELP_FRIEND_COLLECT_CANDIDATE_LIMIT)
        for ((userId, _) in sorted) {
            if (!Status.canProtectBubbleToday(host.selfId) || AntForest.errorWait || Thread.currentThread().isInterrupted) break
            try {
                val latestHome = host.queryFriendHome(userId, null)
                if (latestHome == null) {
                    GlobalThreadPools.sleepCompat(300)
                    continue
                }
                protectFriendEnergy(latestHome)
                val bubbles = latestHome.optJSONArray("wateringBubbles")
                if (bubbles == null || bubbles.length() == 0) {
                    GlobalThreadPools.sleepCompat(300)
                }
            } catch (e: Exception) {
                Log.printStackTrace(e)
            }
        }
    }

    fun protectFriendEnergy(userHomeObj: JSONObject) {
        try {
            val wateringBubbles = userHomeObj.optJSONArray("wateringBubbles")
            val userEnergy = userHomeObj.optJSONObject("userEnergy")
            val userId = if (userEnergy == null) UserMap.currentUid else userEnergy.optString("userId")
            if (wateringBubbles != null && wateringBubbles.length() > 0) {
                for (j in 0..<wateringBubbles.length()) {
                    try {
                        val wateringBubble = wateringBubbles.getJSONObject(j)
                        if ("fuhuo" != wateringBubble.getString("bizType")) {
                            continue
                        }
                        if (wateringBubble.getJSONObject("extInfo").optInt("restTimes", 0) == 0) {
                            Status.protectBubbleToday(host.selfId)
                        }
                        if (!wateringBubble.getBoolean("canProtect")) {
                            continue
                        }
                        val joProtect = JSONObject(AntForestRpcCall.protectBubble(userId))
                        if (!ResChecker.checkRes(TAG + "复活能量失败:", joProtect)) {
                            continue
                        }
                        val vitalityAmount = joProtect.optInt("vitalityAmount", 0)
                        val fullEnergy = wateringBubble.optInt("fullEnergy", 0)
                        val str =
                            "复活能量🚑[" + UserMap.getMaskName(userId) + "-" + fullEnergy + "g]" + (if (vitalityAmount > 0) "#活力值+$vitalityAmount" else "")
                        Log.forest(str)
                        break
                    } catch (t: Throwable) {
                        Log.printStackTrace(t)
                        break
                    } finally {
                        GlobalThreadPools.sleepCompat(500)
                    }
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(e)
        }
    }

    companion object {
        private val TAG: String = AntForest.TAG
    }
}
