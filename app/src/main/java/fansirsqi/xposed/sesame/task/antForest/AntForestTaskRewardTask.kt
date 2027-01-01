package fansirsqi.xposed.sesame.task.antForest

import fansirsqi.xposed.sesame.task.TaskStatus
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.RandomUtil
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TaskBlacklist
import fansirsqi.xposed.sesame.util.maps.UserMap
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 蚂蚁森林签到与活力值任务领取执行器。
 */
internal object AntForestTaskRewardTask {

    private val TAG: String = AntForest.TAG

    fun dailyTask(forestSignVOList: JSONArray): Int {
        try {
            val forestSignVO = forestSignVOList.getJSONObject(0)
            val currentSignKey = forestSignVO.getString("currentSignKey")
            val signId = forestSignVO.getString("signId")
            val sceneCode = forestSignVO.getString("sceneCode")
            val signRecords = forestSignVO.getJSONArray("signRecords")
            for (i in 0..<signRecords.length()) {
                val signRecord = signRecords.getJSONObject(i)
                val signKey = signRecord.getString("signKey")
                val awardCount = signRecord.optInt("awardCount", 0)
                if (signKey == currentSignKey && !signRecord.getBoolean("signed")) {
                    val joSign = JSONObject(
                        AntForestRpcCall.antiepSign(
                            signId,
                            UserMap.currentUid,
                            sceneCode
                        )
                    )
                    GlobalThreadPools.sleepCompat(300)
                    if (ResChecker.checkRes(TAG + "森林签到失败:", joSign)) {
                        Log.forest("森林签到📆成功")
                        return awardCount
                    }
                    break
                }
            }
            return 0
        } catch (e: Exception) {
            Log.printStackTrace(e)
            return 0
        }
    }

    fun receiveTaskAward(
        forestTaskTryCount: ConcurrentHashMap<String, AtomicInteger>,
        onException: (String, Throwable) -> Unit
    ) {
        try {
            while (true) {
                var doubleCheck = false
                val s = AntForestRpcCall.queryTaskList()
                val jo = JSONObject(s)

                if (!ResChecker.checkRes(TAG + "查询森林任务失败:", jo)) {
                    Log.runtime(jo.getString("resultDesc"))
                    break
                }
                val forestSignVOList = jo.getJSONArray("forestSignVOList")
                var sumawardCount = 0
                val dailyawardCount = dailyTask(forestSignVOList)
                sumawardCount += dailyawardCount

                val forestTasksNew = jo.optJSONArray("forestTasksNew")
                if (forestTasksNew == null || forestTasksNew.length() == 0) {
                    break
                }

                for (i in 0..<forestTasksNew.length()) {
                    val forestTask = forestTasksNew.getJSONObject(i)
                    val taskInfoList = forestTask.getJSONArray("taskInfoList")

                    for (j in 0..<taskInfoList.length()) {
                        val taskInfo = taskInfoList.getJSONObject(j)
                        val taskBaseInfo = taskInfo.getJSONObject("taskBaseInfo")
                        val taskType = taskBaseInfo.getString("taskType")
                        val sceneCode = taskBaseInfo.getString("sceneCode")
                        val taskStatus = taskBaseInfo.getString("taskStatus")

                        val bizInfo = JSONObject(taskBaseInfo.getString("bizInfo"))
                        val taskTitle = bizInfo.optString("taskTitle", taskType)

                        val taskRights = JSONObject(taskInfo.getString("taskRights"))
                        val awardCount = taskRights.optInt("awardCount", 0)

                        if (TaskStatus.FINISHED.name == taskStatus) {
                            val joAward = JSONObject(
                                AntForestRpcCall.receiveTaskAward(
                                    sceneCode,
                                    taskType
                                )
                            )
                            if (ResChecker.checkRes(TAG + "领取森林任务奖励失败:", joAward)) {
                                Log.forest("森林奖励🎖️[" + taskTitle + "]# " + awardCount + "活力值")
                                sumawardCount += awardCount
                                doubleCheck = true
                            } else {
                                Log.error(TAG, "领取失败: $taskTitle")
                                Log.error(joAward.toString())
                            }
                            GlobalThreadPools.sleepCompat(500)
                        } else if (TaskStatus.TODO.name == taskStatus) {
                            if (TaskBlacklist.isTaskInBlacklist(taskType) || TaskBlacklist.isTaskInBlacklist(taskTitle)) continue
                            val bizKey = sceneCode + "_" + taskType
                            val count = forestTaskTryCount
                                .computeIfAbsent(bizKey) { _: String? ->
                                    AtomicInteger(0)
                                }
                                .incrementAndGet()
                            val joFinishTask = JSONObject(
                                AntForestRpcCall.finishTask(sceneCode, taskType)
                            )

                            if (!ResChecker.checkRes(TAG + "完成森林任务失败:", joFinishTask)) {
                                val errorCode = joFinishTask.optString("code", "")
                                val errorDesc = joFinishTask.optString("desc", "未知错误")
                                TaskBlacklist.autoAddToBlacklist(taskType, taskTitle, errorCode, errorDesc)
                                if (count > 1) {
                                    TaskBlacklist.addToBlacklist(taskType, taskTitle)
                                }
                            } else {
                                Log.forest("森林任务🧾️[$taskTitle]")
                                doubleCheck = true
                            }
                            GlobalThreadPools.sleepCompat(RandomUtil.nextInt(3000, 4001).toLong())
                        }

                        if ("mokuai_senlin_hlz" == taskType) {
                            val gameUrl = bizInfo.getString("taskJumpUrl")
                            Log.runtime(TAG, "跳转到游戏: $gameUrl")
                            Log.runtime(TAG, "等待30S")
                            GlobalThreadPools.sleepCompat(30000)
                            val joFinishTask = JSONObject(
                                AntForestRpcCall.finishTask(
                                    sceneCode,
                                    taskType
                                )
                            )

                            val error = joFinishTask.optString("code", "")
                            val errorMsg = joFinishTask.optString("desc", joFinishTask.optString("errorMessage", ""))
                            if (ResChecker.checkRes(TAG + "完成游戏任务失败:", joFinishTask)) {
                                Log.forest("游戏任务完成 🎮️[" + taskTitle + "]# " + awardCount + "活力值")
                                sumawardCount += awardCount
                                doubleCheck = true
                            } else {
                                TaskBlacklist.autoAddToBlacklist(taskType, taskTitle, error, errorMsg)
                            }
                            GlobalThreadPools.sleepCompat(RandomUtil.nextInt(3000, 4001).toLong())
                        }
                    }
                }
                if (!doubleCheck) break
            }

            // 新RPC接口任务：查询走 listTaskopengreen，完成与领奖仍走 H5 接口
            while (true) {
                var doubleCheck = false
                val s = AntForestRpcCall.listTaskopengreen(
                    "ANTFOREST_VITALITY_TASK",
                    "chInfo_ch_appcenter__chsub_9patch"
                )
                val jo = JSONObject(s)
                if (!ResChecker.checkRes(TAG + "查询新森林任务失败:", jo)) {
                    Log.error(jo.optString("desc", "未知错误"))
                    break
                }
                val taskInfoList = jo.optJSONArray("taskInfoList")
                if (taskInfoList == null || taskInfoList.length() == 0) break

                for (j in 0..<taskInfoList.length()) {
                    val taskInfo = taskInfoList.getJSONObject(j)
                    val taskBaseInfo = taskInfo.optJSONObject("taskBaseInfo") ?: continue
                    val taskType = taskBaseInfo.optString("taskType", "")
                    val sceneCode = taskBaseInfo.optString("sceneCode", "")
                    val taskStatus = taskBaseInfo.optString("taskStatus", "")
                    if (taskType.isEmpty()) continue

                    val bizInfoStr = taskBaseInfo.optString("bizInfo", "{}")
                    val bizInfo = JSONObject(bizInfoStr)
                    val taskTitle = bizInfo.optString("taskTitle", taskType)

                    val taskRights = taskInfo.optJSONObject("taskRights") ?: JSONObject()
                    val awardCount = taskRights.optInt("awardCount", 0)

                    if (TaskStatus.FINISHED.name == taskStatus) {
                        val joAward = JSONObject(
                            AntForestRpcCall.receiveTaskAward(sceneCode, taskType)
                        )
                        if (ResChecker.checkRes(TAG + "领取新森林任务奖励失败:", joAward)) {
                            Log.forest("森林奖励🎖️[$taskTitle]# $awardCount 活力值")
                            doubleCheck = true
                        } else {
                            Log.error(TAG, "领取失败: $taskTitle")
                            Log.runtime(joAward.toString())
                        }
                        GlobalThreadPools.sleepCompat(500)
                    } else if (TaskStatus.TODO.name == taskStatus) {
                        if (TaskBlacklist.isTaskInBlacklist(taskType) || TaskBlacklist.isTaskInBlacklist(taskTitle)) continue
                        val bizKey = sceneCode + "_" + taskType
                        val count = forestTaskTryCount
                            .computeIfAbsent(bizKey) { AtomicInteger(0) }
                            .incrementAndGet()
                        val joFinishTask = JSONObject(
                            AntForestRpcCall.finishTask(sceneCode, taskType)
                        )
                        if (!ResChecker.checkRes(TAG + "完成新森林任务失败:", joFinishTask)) {
                            val errorCode = joFinishTask.optString("code", "")
                            val errorDesc = joFinishTask.optString("desc", "未知错误")
                            TaskBlacklist.autoAddToBlacklist(taskType, taskTitle, errorCode, errorDesc)
                            if (count > 1) {
                                TaskBlacklist.addToBlacklist(taskType, taskTitle)
                            }
                        } else {
                            Log.forest("森林任务🧾️[$taskTitle]")
                            doubleCheck = true
                        }
                        GlobalThreadPools.sleepCompat(RandomUtil.nextInt(3000, 4001).toLong())
                    }
                }
                if (!doubleCheck) break
            }
        } catch (t: Throwable) {
            onException("receiveTaskAward", t)
        }
    }
}
