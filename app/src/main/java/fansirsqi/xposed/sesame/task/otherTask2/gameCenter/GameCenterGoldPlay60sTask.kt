package fansirsqi.xposed.sesame.task.otherTask2.gameCenter

import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.hook.core.ModuleScope
import fansirsqi.xposed.sesame.util.DataStore
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.RandomUtil
import fansirsqi.xposed.sesame.util.TimeUtil
import fansirsqi.xposed.sesame.util.maps.UserMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

/**
 * 游戏中心金币 60s 试玩后台任务执行器。
 */
internal class GameCenterGoldPlay60sTask(private val host: GameCenterGold) {

    /**
     * 检查是否存在待完成的60秒玩游戏任务槽位
     * 若全部槽位已完成，自动设置当日完成标记并返回 false
     */
    fun hasPendingPlay60sTask(): Boolean {
        return try {
            val listRes = host.queryTaskList()
            if (listRes.isNullOrEmpty()) return false
            val listJson = JSONObject(listRes)
            if (!listJson.optBoolean("success")) return false
            val data = listJson.optJSONObject("data") ?: return false
            val adTaskModule = data.optJSONObject("adTaskModule") ?: return false
            val gameModuleId = adTaskModule.optString("gameModuleId")
            if (gameModuleId.isEmpty()) return false
            val taskProgress = adTaskModule.optJSONObject("taskProgress") ?: return false
            val slots = taskProgress.optJSONArray("slots") ?: return false

            var hasUnfinished = false
            for (i in 0 until slots.length()) {
                val slot = slots.getJSONObject(i)
                val status = slot.optString("status")
                if (status != "FINISHED") {
                    hasUnfinished = true
                    break
                }
            }

            if (!hasUnfinished && slots.length() > 0) {
                Status.setFlagToday("GameCenterGold_Play60s_Completed")
                return false
            }
            hasUnfinished
        } catch (e: Exception) {
            Log.error(host.logTag, "检查60s游戏任务状态失败: ${e.message}")
            false
        }
    }

    /**
     * 启动60s玩游戏后台协程
     */
    fun launchPlay60sTasksAsync() {
        if (GameCenterGold.playJob?.isActive == true) {
            Log.runtime(host.logTag, "$host.displayName: 60s游戏任务后台协程正在运行中，跳过重复启动")
            return
        }

        GameCenterGold.playJob = ModuleScope.launch(Dispatchers.IO) {
            try {
                Log.runtime(host.logTag, "$host.displayName: 启动60s游戏任务后台协程")
                processPlay60sTasks()
                host.handleMilestoneRewards()
            } catch (_: CancellationException) {
                Log.runtime(host.logTag, "$host.displayName: 60s游戏任务后台协程已取消")
            } catch (e: Exception) {
                Log.error(host.logTag, "$host.displayName: 60s游戏任务协程异常: ${e.message}")
            } finally {
                GameCenterGold.playJob = null
            }
        }
    }

    /**
     * 处理玩游戏60秒任务（协程挂起非阻塞）
     */
    suspend fun processPlay60sTasks() {
        val maxIterations = 20
        var loopCount = 0

        while (loopCount < maxIterations) {
            loopCount++
            try {
                val listRes = host.queryTaskList()
                if (listRes.isNullOrEmpty()) break
                val listJson = JSONObject(listRes)
                if (!listJson.optBoolean("success")) break

                val data = listJson.optJSONObject("data") ?: break
                val adTaskModule = data.optJSONObject("adTaskModule") ?: break
                val gameModuleId = adTaskModule.optString("gameModuleId")
                if (gameModuleId.isEmpty()) break

                val taskProgress = adTaskModule.optJSONObject("taskProgress") ?: break
                val slots = taskProgress.optJSONArray("slots") ?: break

                var allFinished = true
                var targetSlotIdx = -1
                for (i in 0 until slots.length()) {
                    val slot = slots.getJSONObject(i)
                    val status = slot.optString("status")
                    if (status != "FINISHED") {
                        allFinished = false
                        if (targetSlotIdx == -1) {
                            targetSlotIdx = i
                        }
                    }
                }

                if (allFinished) {
                    Log.other("$host.displayName: 60s游戏任务全部槽位已完成")
                    Status.setFlagToday("GameCenterGold_Play60s_Completed")
                    break
                }

                if (targetSlotIdx == -1) break

                val slotDesc = slots.getJSONObject(targetSlotIdx).optString("desc")

                // 收集可玩游戏列表
                val gameIds = mutableListOf<String>()
                val gameIdToAppId = mutableMapOf<String, String>()
                val platformGameTaskModule = data.optJSONObject("platformGameTaskModule")
                if (platformGameTaskModule != null) {
                    val gameTaskList = platformGameTaskModule.optJSONArray("gameTaskList")
                    if (gameTaskList != null) {
                        for (i in 0 until gameTaskList.length()) {
                            val game = gameTaskList.getJSONObject(i)
                            val gameId = game.optString("gameId")
                            val appId = game.optString("appId")
                            if (gameId.isNotEmpty()) {
                                if (!gameIds.contains(gameId)) gameIds.add(gameId)
                                if (appId.isNotEmpty()) gameIdToAppId[gameId] = appId
                            }
                        }
                    }
                }

                val storeKey = "GameCenterGold_Play60s_UsedGamesMap"
                val today = TimeUtil.getFormatDate()
                val uid = UserMap.currentUid ?: ""
                val mapKey = "${uid}_$today"
                val usedMap = DataStore.getOrCreate<MutableMap<String, List<String>>>(storeKey)

                // 移除历史天数据
                val iterator = usedMap.entries.iterator()
                while (iterator.hasNext()) {
                    val entry = iterator.next()
                    if (!entry.key.endsWith("_$today")) {
                        iterator.remove()
                    }
                }

                val todayPlayedGames = (usedMap[mapKey] ?: emptyList()).toMutableList()
                var selectedGameId = ""
                for (gid in gameIds) {
                    if (!todayPlayedGames.contains(gid)) {
                        selectedGameId = gid
                        break
                    }
                }

                if (selectedGameId.isEmpty()) {
                    Log.other("$host.displayName: 今日暂无可用的新游戏，结束60s任务")
                    break
                }

                val appId = gameIdToAppId[selectedGameId] ?: ""
                if (appId.isEmpty()) {
                    todayPlayedGames.add(selectedGameId)
                    usedMap[mapKey] = todayPlayedGames
                    DataStore.put(storeKey, usedMap)
                    continue
                }

                Log.other("$host.displayName: 启动游戏[$selectedGameId] (槽位: $slotDesc)...")

                val consultRes = host.gameP2eFloatingBallConsult(selectedGameId, gameModuleId)
                if (consultRes.isNotEmpty() && JSONObject(consultRes).optBoolean("success")) {
                    delay(30000)
                    host.submitUserPlayDurationAction(appId, 30)

                    val remainTime = RandomUtil.nextLong(32000, 35000)
                    val playTimeSec = (remainTime / 1000).toInt()
                    delay(remainTime)
                    host.submitUserPlayDurationAction(appId, playTimeSec)

                    val completeRes = host.gameP2eFloatingBallComplete(selectedGameId, gameModuleId)
                    if (completeRes.isNotEmpty() && JSONObject(completeRes).optBoolean("success")) {
                        Log.other("$host.displayName: 槽位[$slotDesc]玩游戏60s任务完成✅")
                        todayPlayedGames.add(selectedGameId)
                        usedMap[mapKey] = todayPlayedGames
                        DataStore.put(storeKey, usedMap)
                        host.handleMilestoneRewards()
                    } else {
                        Log.error(host.logTag, "槽位[$slotDesc]提交完成RPC失败: $completeRes")
                    }

                    host.queryHomePage()
                    delay(RandomUtil.nextLong(1000, 2000))
                } else {
                    Log.other("$host.displayName: 游戏 $selectedGameId 启动咨询失败，跳过该游戏")
                    todayPlayedGames.add(selectedGameId)
                    usedMap[mapKey] = todayPlayedGames
                    DataStore.put(storeKey, usedMap)
                    delay(3000)
                }

            } catch (_: CancellationException) {
                throw CancellationException()
            } catch (e: Exception) {
                Log.error(host.logTag, "$host.displayName: 处理60s游戏任务单次异常: ${e.message}")
                delay(3000)
            }
        }
    }
}
