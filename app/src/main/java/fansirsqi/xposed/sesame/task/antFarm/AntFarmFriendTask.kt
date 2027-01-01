package fansirsqi.xposed.sesame.task.antFarm

import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.hook.Toast
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.maps.UserMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * 帮喂好友小鸡与通知好友被偷吃任务执行器。
 */
internal class AntFarmFriendTask(private val host: AntFarm) {

    private val TAG: String = AntFarm.TAG

    suspend fun feedFriend() {
        try {
            val feedFriendAnimalMap: Map<String?, Int?> = host.feedFriendAnimalList!!.value
            for (entry in feedFriendAnimalMap.entries) {
                val userId: String = entry.key!!
                val maxDailyCount: Int = entry.value!!

                // 智能冲突避免：如果是自己的账号
                if (userId == UserMap.currentUid) {
                    if (host.feedAnimal!!.value) {
                        // 已开启"自动喂小鸡" → 优先使用蹲点机制（更精准），跳过好友列表喂食
                        Toast.show(
                            "⚠️ 配置冲突提醒\n" +
                                    "已开启「自动喂小鸡」，将使用蹲点机制（精准时间）\n" +
                                    "好友列表中的自己（配置${maxDailyCount}次）已被忽略\n" +
                                    "建议：无需在好友列表中添加自己"
                        )
                        continue
                    } else {
                        // 未开启"自动喂小鸡" → 使用好友列表机制（尊重次数限制）
                        // 继续执行后续逻辑
                    }
                }

                if (!Status.canFeedFriendToday(userId, maxDailyCount)) continue
                val jo = JSONObject(AntFarmRpcCall.enterFarm(userId, userId))
                delay(3 * 1000L) //延迟3秒
                if (ResChecker.checkRes("$TAG[enterFarmFeedFriend]", jo)) {
                    val subFarmVOjo = jo.getJSONObject("farmVO").getJSONObject("subFarmVO")
                    val friendFarmId = subFarmVOjo.getString("farmId")
                    val jaAnimals = subFarmVOjo.getJSONArray("animals")
                    for (j in 0..<jaAnimals.length()) {
                        val animalsjo = jaAnimals.getJSONObject(j)

                        val masterFarmId = animalsjo.getString("masterFarmId")
                        if (masterFarmId == friendFarmId) { //遍历到的鸡 如果在自己的庄园
                            val animalStatusVO = animalsjo.getJSONObject("animalStatusVO")
                            val animalInteractStatus =
                                animalStatusVO.getString("animalInteractStatus") //动物互动状态
                            val animalFeedStatus =
                                animalStatusVO.getString("animalFeedStatus") //动物饲料状态
                            if (AntFarm.AnimalInteractStatus.HOME.name == animalInteractStatus && AntFarm.AnimalFeedStatus.HUNGRY.name == animalFeedStatus) { //状态是饥饿 并且在庄园
                                val user = UserMap.getMaskName(userId) //喂 给我喂
                                if (AntFarm.foodStock < 180) {
                                    if (host.unreceiveTaskAward > 0) {
                                        Log.runtime(TAG, "✨还有待领取的饲料")
                                        host.receiveFarmAwards() //先去领个饲料
                                    }
                                }
                                //第二次检查
                                if (AntFarm.foodStock >= 180) {
                                    if (Status.hasFlagToday("farm::feedFriendLimit")) {
                                        return
                                    }
                                    val feedFriendAnimaljo =
                                        JSONObject(AntFarmRpcCall.feedFriendAnimal(friendFarmId))
                                    if (ResChecker.checkRes("$TAG[feedFriendAnimal]", feedFriendAnimaljo)) {
                                        AntFarm.foodStock = feedFriendAnimaljo.getInt("AntFarm.foodStock")
                                        Log.farm("帮喂好友🥣[" + user + "]的小鸡[180g]#剩余" + AntFarm.foodStock + "g")
                                        Status.feedFriendToday(
                                            AntFarmRpcCall.farmId2UserId(
                                                friendFarmId
                                            )
                                        )
                                    } else {
                                        Log.error(
                                            TAG,
                                            "😞喂[$user]的鸡失败$feedFriendAnimaljo"
                                        )
                                        Status.setFlagToday("farm::feedFriendLimit")
                                        break
                                    }
                                } else {
                                    Log.runtime(TAG, "😞喂鸡[$user]饲料不足")
                                }
                            }
                            break
                        }
                    }
                }else{
                    val username=UserMap.getMaskName(userId)
                    Log.error(TAG, "😞进入用户 $userId[$username] 的庄园失败> $jo")
                }
            }
        } catch (e: CancellationException) {
            // 协程取消异常必须重新抛出，不能吞掉
            Log.runtime(TAG, "feedFriend 协程被取消")
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "feedFriendAnimal err:", t)
        }
    }


    fun notifyFriend() {
        if (AntFarm.foodStock >= AntFarm.foodStockLimit) return
        try {
            var hasNext = false
            var pageStartSum = 0
            var s: String?
            var jo: JSONObject
            do {
                s = AntFarmRpcCall.rankingList(pageStartSum)
                // 检查空响应
                if (s.isNullOrEmpty()) {
                    Log.runtime(TAG, "notifyFriend.rankingList: 收到空响应，终止通知")
                    break // 跳出do-while循环
                }
                jo = JSONObject(s)
                var memo = jo.getString("memo")
                if (ResChecker.checkRes("$TAG[rankingList]", jo)) {
                    hasNext = jo.getBoolean("hasNext")
                    val jaRankingList = jo.getJSONArray("rankingList")
                    pageStartSum += jaRankingList.length()
                    for (i in 0..<jaRankingList.length()) {
                        jo = jaRankingList.getJSONObject(i)
                        val userId = jo.getString("userId")
                        val userName = UserMap.getMaskName(userId)
                        var isNotifyFriend = host.notifyFriendList!!.value.contains(userId)
                        if (host.notifyFriendType!!.value == AntFarm.NotifyFriendType.DONT_NOTIFY) {
                            isNotifyFriend = !isNotifyFriend
                        }
                        if (!isNotifyFriend || userId == UserMap.currentUid) {
                            continue
                        }
                        val starve =
                            jo.has("actionType") && "starve_action" == jo.getString("actionType")
                        if (jo.getBoolean("stealingAnimal") && !starve) {
                            s = AntFarmRpcCall.enterFarm(userId, userId)
                            // 循环内的空响应检查：静默跳过该好友，继续处理下一个
                            if (s.isNullOrEmpty()) {
                                continue // 跳过当前好友，处理下一个
                            }
                            jo = JSONObject(s)
                            memo = jo.getString("memo")
                            if (ResChecker.checkRes("$TAG[enterFarmNotify]", jo)) {
                                jo = jo.getJSONObject("farmVO").getJSONObject("subFarmVO")
                                val friendFarmId = jo.getString("farmId")
                                val jaAnimals = jo.getJSONArray("animals")
                                var notified = (host.notifyFriend!!.value)
                                for (j in 0..<jaAnimals.length()) {
                                    jo = jaAnimals.getJSONObject(j)
                                    val animalId = jo.getString("animalId")
                                    val masterFarmId = jo.getString("masterFarmId")
                                    if (masterFarmId != friendFarmId && masterFarmId != host.ownerFarmId) {
                                        if (notified) continue
                                        jo = jo.getJSONObject("animalStatusVO")
                                        notified =
                                            notifyFriend(jo, friendFarmId, animalId, userName)
                                    }
                                }
                            } else {
                                Log.runtime(memo)
                                Log.runtime(s)
                            }
                        }
                    }
                } else {
                    Log.runtime(memo)
                    Log.runtime(s)
                }
            } while (hasNext)
            Log.runtime(TAG, "饲料剩余[" + AntFarm.foodStock + "g]")
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "notifyFriend err:",t)
        }
    }

    private fun notifyFriend(
        joAnimalStatusVO: JSONObject,
        friendFarmId: String?,
        animalId: String?,
        user: String?
    ): Boolean {
        try {
            if (AntFarm.AnimalInteractStatus.STEALING.name == joAnimalStatusVO.getString("animalInteractStatus") && AntFarm.AnimalFeedStatus.EATING.name == joAnimalStatusVO.getString(
                    "animalFeedStatus"
                )
            ) {
                val jo = JSONObject(AntFarmRpcCall.notifyFriend(animalId, friendFarmId))
                if (ResChecker.checkRes("$TAG[notifyFriend]", jo)) {
                    val rewardCount = jo.getDouble("rewardCount")
                    if (jo.getBoolean("refreshFoodStock")) AntFarm.foodStock =
                        jo.getDouble("finalFoodStock").toInt()
                    else host.add2FoodStock(rewardCount.toInt())
                    Log.farm("通知好友📧[" + user + "]被偷吃#奖励" + rewardCount + "g")
                    return true
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "notifyFriend err:", t)
        }
        return false
    }
}
