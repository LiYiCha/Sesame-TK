package fansirsqi.xposed.sesame.task.antStall

import android.util.Base64
import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.data.StatusFlags
import fansirsqi.xposed.sesame.task.antOrchard.UrlUtil
import fansirsqi.xposed.sesame.task.antOrchard.XLightRpcCall
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.JsonUtil
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.RandomUtil
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TaskBlacklist
import fansirsqi.xposed.sesame.util.maps.UserMap
import org.json.JSONArray
import org.json.JSONObject

/**
 * 蚂蚁新村日常任务、广告浏览、签到、邀请注册与好友助力执行器。
 */
internal class AntStallTaskHelper(private val host: AntStall) {

    private val TAG: String = AntStall.TAG

    /**
     * @brief 处理任务列表
     */
    fun taskList() {
        try {
            val response = AntStallRpcCall.taskList()
            val json = JSONObject(response)

            if (!ResChecker.checkRes(TAG, json)) {
                Log.error(TAG, "taskList err: $response")
                return
            }

            // 签到
            val signListModel = json.getJSONObject("signListModel")
            if (!signListModel.getBoolean("currentKeySigned")) {
                Log.runtime(TAG, "开始执行每日签到...")
                signToday()
            }

            val taskModels = json.getJSONArray("taskModels")
            Log.runtime(TAG, "开始检查 ${taskModels.length()} 个新村任务...")

            for (i in 0 until taskModels.length()) {
                try {
                    val task = taskModels.getJSONObject(i)
                    val taskStatus = task.getString("taskStatus")
                    val taskType = task.getString("taskType")

                    // 已完成的任务领取奖励
                    if (taskStatus == "FINISHED") {
                        Log.runtime(TAG, "任务[$taskType]已完成,尝试领取奖励...")
                        receiveTaskAward(taskType)
                        continue
                    }

                    if (taskStatus != "TODO") continue

                    val bizInfo = JSONObject(task.getString("bizInfo"))
                    val title = bizInfo.optString("title", taskType)
                    val actionType = bizInfo.getString("actionType")

                    // 自动完成任务
                    if (actionType == "VISIT_AUTO_FINISH" || taskType in AntStall.TASK_TYPE_LIST) {
                        if (finishTask(taskType)) {
                            Log.farm("蚂蚁新村💣任务[$title]完成")
                            GlobalThreadPools.sleepCompat(200L)
                        }
                        continue
                    }

                    // 特殊任务处理
                    when (taskType) {
                        "ANTSTALL_NORMAL_DAILY_QA" -> {
                            if (ReadingDada.answerQuestion(bizInfo)) {
                                receiveTaskAward(taskType)
                            }
                        }

                        "ANTSTALL_NORMAL_INVITE_REGISTER" -> {
                            if (inviteRegister()) {
                                GlobalThreadPools.sleepCompat(200L)
                            }
                        }

                        "ANTSTALL_XLIGHT_VARIABLE_AWARD" -> {
                            handleXlightTask()
                        }
                    }

                    GlobalThreadPools.sleepCompat(200L)

                } catch (t: Throwable) {
                    Log.printStackTrace(TAG, "taskList for err:", t)
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "taskList err:", t)
        }
    }

    /**
     * @brief 处理X-light任务
     */
    private fun handleXlightTask() {
        try {
            val response = AntStallRpcCall.xlightPlugin()
            val json = JSONObject(response)

            if (!json.has("playingResult")) {
                Log.error(TAG, "taskList.xlightPlugin err: ${json.optString("resultDesc")}")
                return
            }

            val playingResult = json.getJSONObject("playingResult")
            val pid = playingResult.getString("playingBizId")
            val eventList = JsonUtil.getValueByPathObject(
                playingResult,
                "eventRewardDetail.eventRewardInfoList"
            ) as? JSONArray ?: return

            if (eventList.length() == 0) return

            for (j in 0 until eventList.length()) {
                try {
                    val eventInfo = eventList.getJSONObject(j)
                    val finishResponse = AntStallRpcCall.finish(pid, eventInfo)
                    Log.runtime("延时5S 木兰市集")
                    GlobalThreadPools.sleepCompat(5000)

                    val finishJson = JSONObject(finishResponse)
                    if (!finishJson.optBoolean("success")) {
                        Log.error(TAG, "taskList.finish err: ${finishJson.optString("resultDesc")}")
                    }
                } catch (t: Throwable) {
                    Log.printStackTrace(TAG, "taskList for err:", t)
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "handleXlightTask err:", t)
        }
    }

    /**
     * @brief 今日签到
     */
    private fun signToday() {
        try {
            val response = AntStallRpcCall.signToday()
            val json = JSONObject(response)

            if (ResChecker.checkRes(TAG, json)) {
                Log.farm("蚂蚁新村⛪[签到成功]")
            } else {
                Log.error(TAG, "signToday err: $response")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "signToday err:", t)
        }
    }

    /**
     * @brief 领取任务奖励
     */
    private fun receiveTaskAward(taskType: String) {
        if (!host.stallReceiveAward.value) return

        try {
            val response = AntStallRpcCall.receiveTaskAward(taskType)
            val json = JSONObject(response)

            if (json.optBoolean("success")) {
                Log.farm("蚂蚁新村⛪[领取奖励]")
            } else {
                Log.error(TAG, "receiveTaskAward err: $response")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "receiveTaskAward err:", t)
        }
    }

    /**
     * @brief 完成任务
     */
    private fun finishTask(taskType: String): Boolean {
        try {
            val response = AntStallRpcCall.finishTask(
                "${taskType}_${System.currentTimeMillis()}",
                taskType
            )
            val json = JSONObject(response)

            if (json.optBoolean("success")) {
                return true
            } else {
                Log.error(TAG, "finishTask err: $response")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "finishTask err:", t)
        }
        return false
    }

    /**
     * @brief 邀请好友注册
     */
    fun inviteRegister(): Boolean {
        if (!host.stallInviteRegister.value) return false

        try {
            val response = AntStallRpcCall.rankInviteRegister()
            val json = JSONObject(response)

            if (!ResChecker.checkRes(TAG, json)) {
                Log.error(TAG, "rankInviteRegister err: $response")
                return false
            }

            val friendRankList = json.optJSONArray("friendRankList") ?: return false
            if (friendRankList.length() == 0) return false

            for (i in 0 until friendRankList.length()) {
                val friend = friendRankList.getJSONObject(i)

                if (!friend.optBoolean("canInviteRegister", false) ||
                    friend.getString("userStatus") != "UNREGISTER"
                ) {
                    continue
                }

                val userId = friend.getString("userId")
                if (!host.stallInviteRegisterList.value.contains(userId)) {
                    continue
                }

                val inviteResponse = AntStallRpcCall.friendInviteRegister(userId)
                val inviteJson = JSONObject(inviteResponse)

                if (ResChecker.checkRes(TAG, inviteJson)) {
                    Log.farm("蚂蚁新村⛪邀请好友[${UserMap.getMaskName(userId)}]#开通新村")
                    return true
                } else {
                    Log.error(TAG, "friendInviteRegister err: $inviteJson")
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "InviteRegister err:", t)
        }
        return false
    }

    /**
     * @brief 分享助力
     */
    private fun shareP2P(): String? {
        try {
            val response = AntStallRpcCall.shareP2P()
            val json = JSONObject(response)

            if (json.optBoolean("success")) {
                val shareId = json.getString("shareId")
                Log.runtime(TAG, "蚂蚁新村⛪[分享助力]")
                return shareId
            } else {
                Log.error(TAG, "shareP2P err: $response")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "shareP2P err:", t)
        }
        return null
    }

    /**
     * @brief 助力好友
     */
    fun assistFriend() {
        try {
            if (!Status.canAntStallAssistFriendToday()) {
                Log.runtime(TAG, "今日新村助力次数已用完。")
                return
            }

            val friendSet = host.assistFriendList.value
            if (friendSet.isEmpty()) {
                Log.runtime(TAG, "未设置新村助力好友列表。")
                return
            }

            Log.runtime(TAG, "开始为 ${friendSet.size} 位好友进行新村助力...")

            for (uid in friendSet) {
                val shareId = Base64.encodeToString(
                    "$uid-${RandomUtil.getRandomInt(5)}ANUTSALTML_2PA_SHARE".toByteArray(),
                    Base64.NO_WRAP
                )

                val response = AntStallRpcCall.achieveBeShareP2P(shareId)
                val json = JSONObject(response)
                val name = UserMap.getMaskName(uid)

                if (!json.optBoolean("success")) {
                    when (json.getString("code")) {
                        "600000028" -> {
                            Log.runtime(TAG, "新村助力🮐被助力次数上限[$name]")
                            continue
                        }

                        "600000027" -> {
                            Log.runtime(TAG, "新村助力💪今日助力他人次数上限")
                            Status.antStallAssistFriendToday()
                            return
                        }

                        else -> {
                            Log.error(TAG, "新村助力😔失败[$name]${json.optString("desc")}")
                            continue
                        }
                    }
                }

                Log.farm("新村助力🎉成功[$name]")
                GlobalThreadPools.sleepCompat(5000)
            }

            Status.antStallAssistFriendToday()

        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "assistFriend err:", t)
        }
    }
}
