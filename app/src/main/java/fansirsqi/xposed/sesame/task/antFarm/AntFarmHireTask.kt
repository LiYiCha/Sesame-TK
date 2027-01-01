package fansirsqi.xposed.sesame.task.antFarm

import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.hook.Toast
import fansirsqi.xposed.sesame.task.ModelTask.ChildModelTask
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TimeUtil
import fansirsqi.xposed.sesame.util.maps.UserMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

/**
 * 庄园到访、好友小鸡雇佣与 NPC 小鸡调度执行器。
 */
internal class AntFarmHireTask(private val host: AntFarm) {

    fun visitAnimal() {
        try {
            val response = AntFarmRpcCall.visitAnimal()
            if (response.isNullOrEmpty()) {
                Log.runtime(TAG, "visitAnimal: 收到空响应")
                return
            }
            var jo = JSONObject(response)
            if (ResChecker.checkRes("$TAG[visitAnimal]", jo)) {
                if (!jo.has("talkConfigs")) return
                val talkConfigs = jo.getJSONArray("talkConfigs")
                val talkNodes = jo.getJSONArray("talkNodes")
                val data = talkConfigs.getJSONObject(0)
                val farmId = data.getString("farmId")

                val response2 = AntFarmRpcCall.feedFriendAnimalVisit(farmId)
                if (response2.isNullOrEmpty()) {
                    Log.runtime(TAG, "feedFriendAnimalVisit: 收到空响应")
                    return
                }
                jo = JSONObject(response2)
                if (ResChecker.checkRes("$TAG[friendAnimalVisit]", jo)) {
                    for (i in 0..<talkNodes.length()) {
                        jo = talkNodes.getJSONObject(i)
                        if ("FEED" != jo.getString("type")) continue
                        val consistencyKey = jo.getString("consistencyKey")

                        val response3 = AntFarmRpcCall.visitAnimalSendPrize(consistencyKey)
                        if (response3.isNullOrEmpty()) continue
                        jo = JSONObject(response3)
                        if (ResChecker.checkRes("$TAG[animalSendPrize]", jo)) {
                            val prizeName = jo.getString("prizeName")
                            Log.farm("小鸡到访💞[$prizeName]")
                        } else {
                            Log.runtime(jo.getString("memo"), jo.toString())
                        }
                    }
                } else {
                    Log.runtime(jo.getString("memo"), jo.toString())
                }
            } else {
                Log.runtime(jo.getString("resultDesc"), jo.toString())
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "visitAnimal err:", t)
        }
    }

    fun hireAnimal() {
        host.isFarmFull = false
        var animals: JSONArray? = null
        try {
            val jsonObject = host.enterFarm() ?: return
            if ("SUCCESS" == jsonObject.getString("memo")) {
                val farmVO = jsonObject.getJSONObject("farmVO")
                val subFarmVO = farmVO.getJSONObject("subFarmVO")
                animals = subFarmVO.getJSONArray("animals")
            } else {
                Log.runtime(jsonObject.getString("memo"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "getAnimalCount err:", t)
            return
        }
        if (animals == null) {
            return
        }
        try {
            var i = 0
            val len = animals.length()
            while (i < len) {
                val joo = animals.getJSONObject(i)
                if (joo.getString("subAnimalType") == "WORK") {
                    val taskId = "HIRE|" + joo.getString("animalId")
                    val beHiredEndTime = joo.getLong("beHiredEndTime")
                    if (!host.hasChildTask(taskId)) {
                        host.addChildTask(
                            ChildModelTask(
                                taskId,
                                "HIRE",
                                suspendRunnable = { hireAnimal() },
                                beHiredEndTime
                            )
                        )
                        Log.runtime(
                            TAG,
                            "添加蹲点雇佣👷在[" + TimeUtil.getCommonDate(beHiredEndTime) + "]执行"
                        )
                    } else {
                        host.addChildTask(
                            ChildModelTask(
                                taskId,
                                "HIRE",
                                suspendRunnable = { hireAnimal() },
                                beHiredEndTime
                            )
                        )
                    }
                }
                i++
            }
            var animalCount = animals.length()
            if (animalCount >= 3) {
                return
            }
            val needHireCount = 3 - animalCount
            Log.farm("雇佣小鸡👷[当前可雇佣小鸡数量:${needHireCount}只]")

            if (AntFarm.foodStock < 50) {
                Log.runtime(TAG, "❌ 雇佣失败：饲料不足（当前${AntFarm.foodStock}g，至少需要50g）")
                return
            }

            val hireAnimalSet = host.hireAnimalList!!.value
            if (hireAnimalSet.isEmpty()) {
                Log.runtime(TAG, "❌ 雇佣失败：未配置雇佣好友列表")
                Toast.show(
                    "⚠️ 雇佣小鸡配置错误\n" +
                        "已开启「雇佣小鸡」但未配置好友列表\n" +
                        "请在「雇佣小鸡 | 好友列表」中勾选好友"
                )
                return
            }

            var hasNext: Boolean
            var pageStartSum = 0
            var s: String?
            var jo: JSONObject?
            var checkedCount = 0
            var availableCount = 0
            val initialAnimalCount = animalCount

            do {
                s = AntFarmRpcCall.rankingList(pageStartSum)
                jo = JSONObject(s)
                val memo = jo.getString("memo")
                if (ResChecker.checkRes("$TAG[rankingListHire]", jo)) {
                    hasNext = jo.getBoolean("hasNext")
                    val jaRankingList = jo.getJSONArray("rankingList")
                    pageStartSum += jaRankingList.length()
                    for (j in 0..<jaRankingList.length()) {
                        val joo = jaRankingList.getJSONObject(j)
                        val userId = joo.getString("userId")
                        var isHireAnimal = hireAnimalSet.contains(userId)
                        if (host.hireAnimalType!!.value == AntFarm.HireAnimalType.DONT_HIRE) {
                            isHireAnimal = !isHireAnimal
                        }
                        if (!isHireAnimal || userId == UserMap.currentUid) {
                            continue
                        }

                        checkedCount++
                        val actionTypeListStr = joo.getJSONArray("actionTypeList").toString()
                        if (actionTypeListStr.contains("can_hire_action")) {
                            availableCount++
                            if (hireAnimalAction(userId)) {
                                animalCount++
                                break
                            }
                            if (host.isFarmFull) {
                                animalCount = 3
                                break
                            }
                        }
                    }
                } else {
                    Log.runtime(memo)
                    Log.runtime(s)
                    break
                }
            } while (hasNext && animalCount < 3)

            val hiredCount = animalCount - initialAnimalCount
            if (animalCount < 3) {
                val stillNeed = 3 - animalCount
                Log.runtime(TAG, "雇佣小鸡结果统计：")
                Log.runtime(TAG, "  • 成功雇佣：${hiredCount}只")
                Log.runtime(TAG, "  • 还需雇佣：${stillNeed}只")
                Log.runtime(TAG, "  • 已检查好友：${checkedCount}人")
                Log.runtime(TAG, "  • 可雇佣状态：${availableCount}人")

                if (availableCount == 0) {
                    Log.runtime(TAG, "❌ 失败原因：好友列表中没有可雇佣的小鸡")
                    Log.runtime(TAG, "   建议：等待好友的小鸡回家或添加更多好友")
                } else if (hiredCount < availableCount) {
                    Log.runtime(TAG, "⚠️ 部分雇佣失败：好友的小鸡可能不在家")
                } else {
                    Log.runtime(TAG, "❌ 失败原因：可雇佣的小鸡数量不足")
                }
            } else if (hiredCount > 0) {
                Log.runtime(TAG, "✅ 雇佣成功：共雇佣${hiredCount}只小鸡")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "hireAnimal err:", t)
        }
    }

    private fun hireAnimalAction(userId: String?): Boolean {
        try {
            val s = AntFarmRpcCall.enterFarm(userId, userId)
            var jo = JSONObject(s)
            if (ResChecker.checkRes("$TAG[enterFarmHire]", jo)) {
                val farmVO = jo.getJSONObject("farmVO")
                val subFarmVO = farmVO.getJSONObject("subFarmVO")
                val farmId = subFarmVO.getString("farmId")
                val animals = subFarmVO.getJSONArray("animals")
                var i = 0
                val len = animals.length()
                while (i < len) {
                    val animal = animals.getJSONObject(i)
                    if (animal.getJSONObject("masterUserInfoVO").getString("userId") == userId) {
                        val animalStatusVo = animal.getJSONObject("animalStatusVO")
                        if (AntFarm.AnimalInteractStatus.HOME.name != animalStatusVo.getString("animalInteractStatus")) {
                            Log.runtime(UserMap.getMaskName(userId) + "的小鸡不在家")
                            return false
                        }
                        val animalId = animal.getString("animalId")
                        jo = JSONObject(AntFarmRpcCall.hireAnimal(farmId, animalId))
                        if (ResChecker.checkRes("$TAG[hireAnimal]", jo)) {
                            Log.farm("雇佣小鸡👷[" + UserMap.getMaskName(userId) + "] 成功")
                            val newAnimals = jo.getJSONArray("animals")
                            var ii = 0
                            val newLen = newAnimals.length()
                            while (ii < newLen) {
                                val joo = newAnimals.getJSONObject(ii)
                                if (joo.getString("animalId") == animalId) {
                                    val beHiredEndTime = joo.getLong("beHiredEndTime")
                                    host.addChildTask(
                                        ChildModelTask(
                                            "HIRE|$animalId",
                                            "HIRE",
                                            suspendRunnable = { hireAnimal() },
                                            beHiredEndTime
                                        )
                                    )
                                    Log.runtime(
                                        TAG,
                                        "添加蹲点雇佣👷在[" + TimeUtil.getCommonDate(beHiredEndTime) + "]执行"
                                    )
                                    break
                                }
                                ii++
                            }
                            return true
                        } else {
                            val resultCode = jo.optString("resultCode", "")
                            val memo = jo.optString("memo", "")
                            if (resultCode == "I07" || memo.contains("庄园的小鸡太多了")) {
                                host.isFarmFull = true
                                Log.runtime(TAG, "庄园小鸡已满，停止雇佣")
                                return false
                            }
                            Log.runtime(memo)
                            Log.runtime(s)
                        }
                        return false
                    }
                    i++
                }
            } else {
                Log.runtime(jo.getString("memo"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "hireAnimal err:", t)
        }
        return false
    }

    suspend fun handleNpcAnimalLogic() {
        try {
            val selectedNpcNames = host.npcAnimalTypeMulti?.value?.toList() ?: emptyList()

            if (selectedNpcNames.isNotEmpty()) {
                if (!Status.hasFlagToday("NpcChicken_Selected_Logged")) {
                    Log.runtime(TAG, "NPC智能调度🤖[已选择: ${selectedNpcNames.joinToString(", ")}]")
                    Status.setFlagToday("NpcChicken_Selected_Logged")
                }
                val npcChicken = NpcChicken()
                host.ownerFarmId?.let { npcChicken.runSmartScheduler(it, selectedNpcNames) }
                return
            }

            val selectedIndex = host.npcAnimalType?.value ?: 0
            val targetConfig = AntFarm.NpcConfig.getByIndex(selectedIndex)
            if (targetConfig == AntFarm.NpcConfig.NONE) return

            val remoteConfig = NpcChicken.NpcRepository.getMergedNpcConfigs()[targetConfig.nickName]
            if (remoteConfig == null) {
                if (!Status.hasFlagToday("NpcSingle_NoRemote_Logged")) {
                    Log.runtime(TAG, "NPC小鸡🤖[服务端无${targetConfig.nickName}配置，跳过单选雇佣]")
                    Status.setFlagToday("NpcSingle_NoRemote_Logged")
                }
                return
            }

            val syncRes = AntFarmRpcCall.syncAnimalStatus(host.ownerFarmId, "SYNC_NPC", "QUERY_FARM_INFO")
            val joSync = JSONObject(syncRes)
            if (ResChecker.checkRes("$TAG[syncNpc]", joSync)) {
                host.parseSyncAnimalStatusResponse(joSync)
            } else {
                return
            }

            var currentNpcAnimal: AntFarm.Animal? = null
            var currentNpcJson: JSONObject? = null
            val subFarmVO = joSync.optJSONObject("subFarmVO")
            val animalsJa = subFarmVO?.optJSONArray("animals")

            if (animalsJa != null && host.animals != null) {
                for (i in 0 until animalsJa.length()) {
                    val a = animalsJa.getJSONObject(i)
                    if ("NPC" == a.optString("subAnimalType")) {
                        currentNpcJson = a
                        val id = a.optString("animalId")
                        currentNpcAnimal = host.animals?.find { it.animalId == id }
                        break
                    }
                }
            }

            if (currentNpcAnimal == null) {
                Log.runtime(TAG, "NPC小鸡🤖[当前未雇佣，准备雇佣${targetConfig.nickName}]")
                hireNpc(remoteConfig)
            } else {
                val currentId = currentNpcAnimal.animalId
                if (currentId == remoteConfig.animalId) {
                    checkRewardAndTask(currentNpcAnimal, currentNpcJson, targetConfig, remoteConfig)
                } else {
                    val currentName = currentNpcAnimal.masterUserInfoVO?.get("nickName") as? String ?: "未知NPC"
                    Log.runtime(TAG, "NPC小鸡🤖[检测到${currentName}，目标是${targetConfig.nickName}，执行切换]")

                    val sendBackRes = AntFarmRpcCall.sendBackNpcAnimal(
                        currentNpcAnimal.animalId,
                        currentNpcAnimal.currentFarmId,
                        currentNpcAnimal.masterFarmId
                    )
                    if (ResChecker.checkRes("$TAG[sendBackNpc]", JSONObject(sendBackRes))) {
                        Log.farm("NPC小鸡🤖[已遣返${currentName}]")
                        delay(1500)
                        hireNpc(remoteConfig)
                    } else {
                        Log.runtime(TAG, "NPC小鸡🤖[遣返失败，暂停切换]")
                    }
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException || t is InterruptedException) throw t
            Log.printStackTrace(TAG, "handleNpcAnimalLogic err:", t)
        }
    }

    private fun hireNpc(config: NpcChicken.NpcSmartConfig): Boolean {
        try {
            val s = AntFarmRpcCall.hireNpcAnimal(config.animalId, config.source)
            val jo = JSONObject(s)
            if (ResChecker.checkRes("$TAG[hireNpc]", jo)) {
                Log.farm("NPC小鸡🤖[成功雇佣${config.nickName}]")
                host.syncAnimalStatus(host.ownerFarmId)
                return true
            } else {
                Log.runtime(TAG, "NPC小鸡🤖[雇佣${config.nickName}失败: ${jo.optString("memo")}]")
            }
        } catch (e: Exception) {
            if (e is CancellationException || e is InterruptedException) throw e
            Log.printStackTrace(TAG, "hireNpc err", e)
        }
        return false
    }

    private suspend fun checkRewardAndTask(
        animal: AntFarm.Animal,
        animalJson: JSONObject?,
        config: AntFarm.NpcConfig,
        remoteConfig: NpcChicken.NpcSmartConfig
    ) {
        when (config) {
            AntFarm.NpcConfig.ZHIMA_PIGEON -> AntFarmGameCenterTask.handleZhimaPigeonTasks()
            AntFarm.NpcConfig.FARM_CHICKEN -> AntFarmGameCenterTask.handleFarmChickenTasks()
            AntFarm.NpcConfig.GOLD_CHICKEN -> AntFarmGameCenterTask.handleGoldChickenTasks()
            else -> {}
        }

        val currentReward = animalJson?.optDouble("npcBizReward", 0.0) ?: 0.0
        val isLimit = animalJson?.optBoolean("reachNpcBizRewardLimit", false) ?: false
        val dynamicThreshold = remoteConfig.rewardThreshold
        val isFull = isLimit || (dynamicThreshold > 0.0 && currentReward >= dynamicThreshold)

        if (isFull) {
            Log.farm("NPC小鸡🤖[${config.nickName}产出已满($currentReward)，领取并重雇]")
            val sendBackRes = AntFarmRpcCall.sendBackNpcAnimal(
                animal.animalId,
                animal.currentFarmId,
                animal.masterFarmId
            )
            val joSendBack = JSONObject(sendBackRes)
            if (ResChecker.checkRes("$TAG[sendBackNpcReward]", joSendBack)) {
                Log.farm("NPC小鸡🤖[产出奖励领取成功]")
                delay(2000)
                if (!hireNpc(remoteConfig)) {
                    Log.runtime(TAG, "NPC小鸡🤖[重雇失败，请检查状态]")
                }
            } else {
                Log.runtime(TAG, "NPC小鸡🤖[遣返领取奖励失败: ${joSendBack.optString("memo")}]")
            }
        } else {
            Log.runtime(TAG, "NPC小鸡🤖[${config.nickName}工作中... 当前产出:$currentReward]")
        }
    }

    companion object {
        private val TAG: String = AntFarm.TAG
    }
}
