package fansirsqi.xposed.sesame.task.antFarm

import fansirsqi.xposed.sesame.util.CoroutineUtils
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.RandomUtil
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.maps.UserMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

/**
 * 小鸡厨房食材收集、做菜与美食使用执行器。
 */
internal object AntFarmKitchenTask {

    private val TAG: String = AntFarm.TAG

    fun collectDailyFoodMaterial() {
        try {
            val userId = UserMap.currentUid
            var jo = JSONObject(AntFarmRpcCall.enterKitchen(userId))
            if (ResChecker.checkRes("$TAG[enterKitchen]", jo)) {
                val canCollectDailyFoodMaterial = jo.getBoolean("canCollectDailyFoodMaterial")
                val dailyFoodMaterialAmount = jo.getInt("dailyFoodMaterialAmount")
                val garbageAmount = jo.optInt("garbageAmount", 0)
                if (jo.has("orchardFoodMaterialStatus")) {
                    val orchardFoodMaterialStatus = jo.getJSONObject("orchardFoodMaterialStatus")
                    if ("FINISHED" == orchardFoodMaterialStatus.optString("foodStatus")) {
                        jo = JSONObject(AntFarmRpcCall.farmFoodMaterialCollect())
                        if (ResChecker.checkRes("$TAG[foodMaterialCollect]", jo)) {
                            Log.farm("小鸡厨房👨🏻‍🍳[领取农场食材]#" + jo.getInt("foodMaterialAddCount") + "g")
                        }
                    }
                }
                if (canCollectDailyFoodMaterial) {
                    jo = JSONObject(AntFarmRpcCall.collectDailyFoodMaterial(dailyFoodMaterialAmount))
                    if (ResChecker.checkRes("$TAG[collectDailyFood]", jo)) {
                        Log.farm("小鸡厨房👨🏻‍🍳[领取今日食材]#" + dailyFoodMaterialAmount + "g")
                    }
                }
                if (garbageAmount > 0) {
                    jo = JSONObject(AntFarmRpcCall.collectKitchenGarbage())
                    if (ResChecker.checkRes("$TAG[kitchenGarbage]", jo)) {
                        Log.farm("小鸡厨房👨🏻‍🍳[领取肥料]#" + jo.getInt("recievedKitchenGarbageAmount") + "g")
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "收集每日食材", t)
        }
    }

    fun collectDailyLimitedFoodMaterial() {
        try {
            var jo = JSONObject(AntFarmRpcCall.queryFoodMaterialPack())
            if (ResChecker.checkRes("$TAG[foodMaterialPack]", jo)) {
                val canCollectDailyLimitedFoodMaterial = jo.getBoolean("canCollectDailyLimitedFoodMaterial")
                if (canCollectDailyLimitedFoodMaterial) {
                    val dailyLimitedFoodMaterialAmount = jo.getInt("dailyLimitedFoodMaterialAmount")
                    jo = JSONObject(AntFarmRpcCall.collectDailyLimitedFoodMaterial(dailyLimitedFoodMaterialAmount))
                    if (ResChecker.checkRes("$TAG[collectLimitedFood]", jo)) {
                        Log.farm("小鸡厨房👨🏻‍🍳[领取爱心食材店食材]#" + dailyLimitedFoodMaterialAmount + "g")
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "领取爱心食材店食材", t)
        }
    }

    suspend fun cook() {
        try {
            val userId = UserMap.currentUid
            var jo = JSONObject(AntFarmRpcCall.enterKitchen(userId))
            Log.runtime(TAG, "cook userid :$userId")
            if (ResChecker.checkRes("$TAG[enterKitchenCook]", jo)) {
                val cookTimesAllowed = jo.getInt("cookTimesAllowed")
                if (cookTimesAllowed > 0) {
                    for (i in 0..<cookTimesAllowed) {
                        jo = JSONObject(AntFarmRpcCall.cook(userId, "VILLA"))
                        if (ResChecker.checkRes("$TAG[cook]", jo)) {
                            val cuisineVO = jo.getJSONObject("cuisineVO")
                            Log.farm("小鸡厨房👨🏻‍🍳[" + cuisineVO.getString("name") + "]制作成功")
                        } else {
                            Log.runtime(TAG, "小鸡厨房制作$jo")
                        }
                        delay(RandomUtil.delay().toLong())
                    }
                }
            }
        } catch (e: CancellationException) {
            Log.runtime(TAG, "cook 协程被取消")
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "cook err:", t)
        }
    }

    fun useSpecialFood(cuisineList: JSONArray, maxUsage: Int = cuisineList.length()) {
        try {
            var totalUsed = 0
            val counts = IntArray(cuisineList.length()) { i ->
                cuisineList.getJSONObject(i).optInt("count", 0)
            }
            val totalFoodCount = counts.sum()
            Log.runtime(TAG, "美食总量为:$totalFoodCount")

            while (totalUsed < maxUsage) {
                var usedInThisRound = false
                for (i in 0..<cuisineList.length()) {
                    if (totalUsed >= maxUsage) break
                    if (counts[i] <= 0) continue
                    val jo = cuisineList.getJSONObject(i)
                    val cookbookId = jo.getString("cookbookId")
                    val cuisineId = jo.getString("cuisineId")
                    val name = jo.getString("name")

                    val res = AntFarmRpcCall.useFarmFood(cookbookId, cuisineId)
                    val joRes = JSONObject(res)

                    if (ResChecker.checkRes("$TAG[useFarmFood]", joRes)) {
                        val deltaProduce = joRes.optJSONObject("foodEffect")?.optDouble("deltaProduce", 0.0) ?: 0.0
                        Log.farm("使用美食🍱[$name]#加速${deltaProduce}颗爱心鸡蛋")
                        counts[i]--
                        totalUsed++
                        usedInThisRound = true
                        CoroutineUtils.sleepCompat(RandomUtil.nextInt(800, 1100).toLong())
                    } else {
                        counts[i] = 0
                    }
                }
                if (!usedInThisRound) break
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "useSpecialFood err:", t)
        }
    }
}
