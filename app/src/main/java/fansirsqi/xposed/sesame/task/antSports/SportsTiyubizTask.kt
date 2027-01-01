package fansirsqi.xposed.sesame.task.antSports

import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TimeUtil
import org.json.JSONObject

/**
 * 蚂蚁运动文体中心子任务（任务组查询/领奖、路线浏览与参赛）。
 */
internal object SportsTiyubizTask {

    private const val TAG = "AntSports"

    /**
     * @brief 文体中心任务组查询并自动完成 TODO 状态任务
     */
    fun userTaskGroupQuery(groupId: String) {
        try {
            val s = AntSportsRpcCall.userTaskGroupQuery(groupId)
            var jo = JSONObject(s)
            if (ResChecker.checkRes(TAG, jo)) {
                jo = jo.getJSONObject("group")
                val userTaskList = jo.getJSONArray("userTaskList")
                for (i in 0 until userTaskList.length()) {
                    jo = userTaskList.getJSONObject(i)
                    if ("TODO" != jo.getString("status")) continue
                    val taskInfo = jo.getJSONObject("taskInfo")
                    val bizType = taskInfo.getString("bizType")
                    val taskId = taskInfo.getString("taskId")
                    val res = JSONObject(AntSportsRpcCall.userTaskComplete(bizType, taskId))
                    if (ResChecker.checkRes(TAG, res)) {
                        val taskName = taskInfo.optString("taskName", taskId)
                        Log.other("完成任务🧾[$taskName]")
                    } else {
                        Log.runtime(TAG, "文体每日任务 $res")
                    }
                }
            } else {
                Log.runtime(TAG, "文体每日任务 $s")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "userTaskGroupQuery err:", t)
        }
    }

    /**
     * @brief 文体中心走路挑战报名
     */
    fun participate() {
        try {
            val s = AntSportsRpcCall.queryAccount()
            var jo = JSONObject(s)
            if (ResChecker.checkRes(TAG, jo)) {
                val balance = jo.getDouble("balance")
                if (balance < 100) return

                jo = JSONObject(AntSportsRpcCall.queryRoundList())
                if (ResChecker.checkRes(TAG, jo)) {
                    val dataList = jo.getJSONArray("dataList")
                    for (i in 0 until dataList.length()) {
                        jo = dataList.getJSONObject(i)
                        if ("P" != jo.getString("status")) continue
                        if (jo.has("userRecord")) continue
                        val instanceList = jo.getJSONArray("instanceList")
                        var pointOptions = 0
                        val roundId = jo.getString("id")
                        var instanceId: String? = null
                        var resultId: String? = null

                        for (j in instanceList.length() - 1 downTo 0) {
                            val inst = instanceList.getJSONObject(j)
                            if (inst.getInt("pointOptions") < pointOptions) continue
                            pointOptions = inst.getInt("pointOptions")
                            instanceId = inst.getString("id")
                            resultId = inst.getString("instanceResultId")
                        }
                        val res = JSONObject(
                            AntSportsRpcCall.participate(
                                pointOptions,
                                instanceId ?: continue,
                                resultId ?: continue,
                                roundId
                            )
                        )
                        if (ResChecker.checkRes(TAG, res)) {
                            val data = res.getJSONObject("data")
                            val roundDescription = data.getString("roundDescription")
                            val targetStepCount = data.getInt("targetStepCount")
                            Log.other("走路挑战🚶🏻‍♂️[$roundDescription]#$targetStepCount")
                        } else {
                            Log.runtime(TAG, "走路挑战赛 $res")
                        }
                    }
                } else {
                    Log.runtime(TAG, "queryRoundList $jo")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "participate err:", t)
        }
    }

    /**
     * @brief 文体中心奖励领取
     */
    fun userTaskRightsReceive() {
        try {
            val s = AntSportsRpcCall.userTaskGroupQuery("SPORTS_DAILY_GROUP")
            var jo = JSONObject(s)
            if (ResChecker.checkRes(TAG, jo)) {
                jo = jo.getJSONObject("group")
                val userTaskList = jo.getJSONArray("userTaskList")
                for (i in 0 until userTaskList.length()) {
                    jo = userTaskList.getJSONObject(i)
                    if ("COMPLETED" != jo.getString("status")) continue
                    val userTaskId = jo.getString("userTaskId")
                    val taskInfo = jo.getJSONObject("taskInfo")
                    val taskId = taskInfo.getString("taskId")
                    val res = JSONObject(AntSportsRpcCall.userTaskRightsReceive(taskId, userTaskId))
                    if (ResChecker.checkRes(TAG, res)) {
                        val taskName = taskInfo.optString("taskName", taskId)
                        val rightsRuleList = taskInfo.getJSONArray("rightsRuleList")
                        val award = StringBuilder()
                        for (j in 0 until rightsRuleList.length()) {
                            val r = rightsRuleList.getJSONObject(j)
                            award.append(r.getString("rightsName"))
                                .append("*")
                                .append(r.getInt("baseAwardCount"))
                        }
                        Log.other("领取奖励🎖️[$taskName]#$award")
                    } else {
                        Log.runtime(TAG, "文体中心领取奖励")
                        Log.runtime(res.toString())
                    }
                }
            } else {
                Log.runtime(TAG, "文体中心领取奖励")
                Log.runtime(s)
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "userTaskRightsReceive err:", t)
        }
    }

    /**
     * @brief 文体中心路径特性查询 + 行走任务/加入路径
     */
    fun pathFeatureQuery() {
        try {
            val s = AntSportsRpcCall.pathFeatureQuery()
            var jo = JSONObject(s)
            if (ResChecker.checkRes(TAG, jo)) {
                val path = jo.getJSONObject("path")
                val pathId = path.getString("pathId")
                val title = path.getString("title")
                val minGoStepCount = path.getInt("minGoStepCount")
                if (jo.has("userPath")) {
                    val userPath = jo.getJSONObject("userPath")
                    val userPathRecordStatus = userPath.getString("userPathRecordStatus")
                    if ("COMPLETED" == userPathRecordStatus) {
                        pathMapHomepage(pathId)
                        pathMapJoin(title, pathId)
                    } else if ("GOING" == userPathRecordStatus) {
                        pathMapHomepage(pathId)
                        val countDate = TimeUtil.getFormatDate()
                        jo = JSONObject(AntSportsRpcCall.stepQuery(countDate, pathId))
                        if (ResChecker.checkRes(TAG, jo)) {
                            val canGoStepCount = jo.getInt("canGoStepCount")
                            if (canGoStepCount >= minGoStepCount) {
                                val userPathRecordId = userPath.getString("userPathRecordId")
                                tiyubizGo(countDate, title, canGoStepCount, pathId, userPathRecordId)
                            }
                        }
                    }
                } else {
                    pathMapJoin(title, pathId)
                }
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "pathFeatureQuery err:", t)
        }
    }

    /**
     * @brief 文体中心地图首页 & 奖励领取
     */
    private fun pathMapHomepage(pathId: String) {
        try {
            val s = AntSportsRpcCall.pathMapHomepage(pathId)
            var jo = JSONObject(s)
            if (ResChecker.checkRes(TAG, jo)) {
                if (!jo.has("userPathGoRewardList")) return
                val userPathGoRewardList = jo.getJSONArray("userPathGoRewardList")
                for (i in 0 until userPathGoRewardList.length()) {
                    jo = userPathGoRewardList.getJSONObject(i)
                    if ("UNRECEIVED" != jo.getString("status")) continue
                    val userPathRewardId = jo.getString("userPathRewardId")
                    val res = JSONObject(AntSportsRpcCall.rewardReceive(pathId, userPathRewardId))
                    if (ResChecker.checkRes(TAG, res)) {
                        val detail = res.getJSONObject("userPathRewardDetail")
                        val rightsRuleList = detail.getJSONArray("userPathRewardRightsList")
                        val award = StringBuilder()
                        for (j in 0 until rightsRuleList.length()) {
                            val right = rightsRuleList.getJSONObject(j).getJSONObject("rightsContent")
                            award.append(right.getString("name"))
                                .append("*")
                                .append(right.getInt("count"))
                        }
                        Log.other("文体宝箱🎁[$award]")
                    } else {
                        Log.runtime(TAG, "文体中心开宝箱")
                        Log.runtime(res.toString())
                    }
                }
            } else {
                Log.runtime(TAG, "文体中心开宝箱")
                Log.runtime(s)
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "pathMapHomepage err:", t)
        }
    }

    /**
     * @brief 文体中心加入路线
     */
    private fun pathMapJoin(title: String, pathId: String) {
        try {
            val jo = JSONObject(AntSportsRpcCall.pathMapJoin(pathId))
            if (ResChecker.checkRes(TAG, jo)) {
                Log.other("加入线路🚶🏻‍♂️[$title]")
                pathFeatureQuery()
            } else {
                Log.runtime(TAG, jo.toString())
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "pathMapJoin err:", t)
        }
    }

    /**
     * @brief 文体中心行走逻辑
     */
    private fun tiyubizGo(
        countDate: String,
        title: String,
        goStepCount: Int,
        pathId: String,
        userPathRecordId: String
    ) {
        try {
            val s = AntSportsRpcCall.tiyubizGo(countDate, goStepCount, pathId, userPathRecordId)
            var jo = JSONObject(s)
            if (ResChecker.checkRes(TAG, jo)) {
                jo = jo.getJSONObject("userPath")
                Log.other(
                    "行走线路🚶🏻‍♂️[$title]#前进了" +
                            jo.getInt("userPathRecordForwardStepCount") + "步"
                )
                pathMapHomepage(pathId)
                val completed = "COMPLETED" == jo.getString("userPathRecordStatus")
                if (completed) {
                    Log.other("完成线路🚶🏻‍♂️[$title]")
                    pathFeatureQuery()
                }
            } else {
                Log.runtime(TAG, s)
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "tiyubizGo err:", t)
        }
    }
}
