package fansirsqi.xposed.sesame.task.antFarm

import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.task.TaskStatus
import fansirsqi.xposed.sesame.task.antFarm.AntFarm.AnimalFeedStatus
import fansirsqi.xposed.sesame.task.antFarm.AntFarm.AnimalInteractStatus
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.maps.UserMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Objects

/**
 * 蚂蚁庄园家庭协作辅助任务（亲密度同步、好友邀请、扭蛋抽奖、请吃美食、帮喂成员）。
 */
internal class AntFarmFamilyHelper(
    private val familyGroupId: () -> String?,
    private val familyOptions: () -> Set<String?>,
    private val notInviteList: () -> Set<String?>,
    private val giftFamilyDrawFragment: () -> String?,
    private val getFoodStock: () -> Int,
    private val add2FoodStock: (Int) -> Unit
) {
    private val TAG = "AntFarm"

    fun syncFamilyStatusIntimacy(groupId: String?) {
        try {
            val userId = UserMap.currentUid
            val jo = JSONObject(AntFarmRpcCall.syncFamilyStatus(groupId, "INTIMACY_VALUE", userId))
            ResChecker.checkRes("$TAG[syncFamilyIntimacy]", jo)
        } catch (e: CancellationException) {
            // 协程取消异常必须重新抛出，不能吞掉
            Log.runtime(TAG, "syncFamilyStatusIntimacy 协程被取消")
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "syncFamilyStatus err:",t)
        }
    }

    /**
     * 邀请好友访问家庭
     * @param friendUserIds 好友用户ID列表
     */
    suspend fun inviteFriendVisitFamily(friendUserIds: MutableList<String?>) {
        try {
            if (Status.hasFlagToday("antFarm::inviteFriendVisitFamily")) {
                return
            }
            val familyValue: Set<String?> = notInviteList()
            if (familyValue.isEmpty()) {
                return
            }
            if (Objects.isNull(friendUserIds) || friendUserIds.isEmpty()) {
                return
            }
            val userIdArray = JSONArray()
            for (u in familyValue) {
                if (!friendUserIds.contains(u) && userIdArray.length() < 6) {
                    userIdArray.put(u)
                }
                if (userIdArray.length() >= 6) {
                    break
                }
            }
            val jo = JSONObject(AntFarmRpcCall.inviteFriendVisitFamily(userIdArray))
            if ("SUCCESS" == jo.getString("memo")) {
                Log.farm("亲密家庭🏠提交任务[分享好友]")
                Status.setFlagToday("antFarm::inviteFriendVisitFamily")
                delay(500)
                syncFamilyStatusIntimacy(familyGroupId())
            }
        } catch (e: CancellationException) {
            // 协程取消异常必须重新抛出，不能吞掉
            Log.runtime(TAG, "inviteFriendVisitFamily 协程被取消")
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "inviteFriendVisitFamily err:",t)
        }
    }

    /**
     * 家庭批量邀请P2P任务
     * @param friendUserIds 好友用户ID列表
     * @param familyDrawInfo 家庭扭蛋信息
     */
    private suspend fun familyBatchInviteP2PTask(
        friendUserIds: MutableList<String?>,
        familyDrawInfo: JSONObject
    ) {
        try {
            if (Status.hasFlagToday("antFarm::familyBatchInviteP2P")) {
                return
            }
            if (Objects.isNull(friendUserIds) || friendUserIds.isEmpty()) {
                return
            }
            val activityId = familyDrawInfo.optString("activityId")
            val sceneCode = "ANTFARM_FD_VISIT_$activityId"
            var jo = JSONObject(AntFarmRpcCall.familyShareP2PPanelInfo(sceneCode))
            if (ResChecker.checkRes("$TAG[familyShareP2P]", jo)) {
                val p2PFriendVOList = jo.getJSONArray("p2PFriendVOList")
                if (Objects.isNull(p2PFriendVOList) || p2PFriendVOList.length() <= 0) {
                    return
                }
                val inviteP2PVOList = JSONArray()
                for (i in 0..<p2PFriendVOList.length()) {
                    if (inviteP2PVOList.length() < 6) {
                        val `object` = JSONObject()
                        `object`.put(
                            "beInvitedUserId",
                            p2PFriendVOList.getJSONObject(i).getString("userId")
                        )
                        `object`.put("bizTraceId", "")
                        inviteP2PVOList.put(`object`)
                    }
                    if (inviteP2PVOList.length() >= 6) {
                        break
                    }
                }
                jo = JSONObject(AntFarmRpcCall.familyBatchInviteP2P(inviteP2PVOList, sceneCode))
                if (ResChecker.checkRes("$TAG[familyBatchInvite]", jo)) {
                    Log.farm("亲密家庭🏠提交任务[好友串门送扭蛋]")
                    Status.setFlagToday("antFarm::familyBatchInviteP2P")
                    delay(500)
                }
            }
        } catch (e: CancellationException) {
            // 协程取消异常必须重新抛出，不能吞掉
            Log.runtime(TAG, "familyBatchInviteP2PTask 协程被取消")
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "familyBatchInviteP2PTask err:",t)
        }
    }

    /**
     * 家庭扭蛋任务
     * @param friendUserIds 好友用户ID列表
     * @param familyDrawInfo 家庭扭蛋信息
     */
    suspend fun familyDrawTask(friendUserIds: MutableList<String?>, familyDrawInfo: JSONObject) {
        try {
            val listFarmTask = familyDrawListFarmTask() ?: return
            for (i in 0..<listFarmTask.length()) {
                val jo = listFarmTask.getJSONObject(i)
                val taskStatus = TaskStatus.valueOf(jo.getString("taskStatus"))
                val taskId = jo.optString("taskId")
                val title = jo.optString("title")
                if (taskStatus == TaskStatus.RECEIVED) {
                    continue
                }
                if (taskStatus == TaskStatus.TODO && taskId == "FAMILY_DRAW_VISIT_TASK" && familyOptions()
                        .contains("batchInviteP2P")
                ) {
                    //分享
                    familyBatchInviteP2PTask(friendUserIds, familyDrawInfo)
                    continue
                }
                if (taskStatus == TaskStatus.FINISHED && taskId == "FAMILY_DRAW_FREE_TASK") {
                    //签到
                    familyDrawSignReceiveFarmTaskAward(taskId, title)
                    continue
                }
                delay(1000)
            }
            val jo = JSONObject(AntFarmRpcCall.queryFamilyDrawActivity())
            if (ResChecker.checkRes("$TAG[queryFamilyDraw]", jo)) {
                delay(1000)
                val drawTimes = jo.optInt("familyDrawTimes")
                //碎片个数
                val giftNum = jo.optInt("mengliFragmentCount")
                if (giftNum >= 20 && !Objects.isNull(giftFamilyDrawFragment())) {
                    giftFamilyDrawFragment(giftFamilyDrawFragment(), giftNum)
                }
                for (i in 0..<drawTimes) {
                    if (!familyDraw()) {
                        return
                    }
                    delay(1500)
                }
            }
        } catch (e: CancellationException) {
            // 协程取消异常必须重新抛出，不能吞掉
            Log.runtime(TAG, "familyDrawTask 协程被取消")
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "familyDrawTask err:",t)
        }
    }

    private fun giftFamilyDrawFragment(giftUserId: String?, giftNum: Int) {
        try {
            val jo = JSONObject(AntFarmRpcCall.giftFamilyDrawFragment(giftUserId, giftNum))
            if (ResChecker.checkRes("$TAG[giftFamilyFragment]", jo)) {
                Log.farm("亲密家庭🏠赠送扭蛋碎片#" + giftNum + "个#" + giftUserId)
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "giftFamilyDrawFragment err:",t)
        }
    }

    private fun familyDrawListFarmTask(): JSONArray? {
        try {
            val jo = JSONObject(AntFarmRpcCall.familyDrawListFarmTask())
            if (ResChecker.checkRes("$TAG[familyDrawListTask]", jo)) {
                return jo.getJSONArray("farmTaskList")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "familyDrawListFarmTask err:",t)
        }
        return null
    }

    /**
     * 家庭扭蛋抽奖
     * @return 是否还有剩余抽奖次数
     */
    private fun familyDraw(): Boolean {
        try {
            val jo = JSONObject(AntFarmRpcCall.familyDraw())
            if (ResChecker.checkRes("$TAG[familyDraw]", jo)) {
                val familyDrawPrize = jo.getJSONObject("familyDrawPrize")
                val title = familyDrawPrize.optString("title")
                val awardCount = familyDrawPrize.getString("awardCount")
                val familyDrawTimes = jo.optInt("familyDrawTimes")
                Log.farm("开扭蛋🎟️抽中[$title]#[$awardCount]")
                return familyDrawTimes != 0
            }
        } catch (e: CancellationException) {
            // 协程取消异常必须重新抛出，不能吞掉
            Log.runtime(TAG, "familyDraw 协程被取消")
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "familyDraw err:",t)
        }
        return false
    }

    suspend fun familyEatTogether(
        eatTogetherConfig: JSONObject,
        familyInteractActions: JSONArray,
        friendUserIds: MutableList<String?>
    ) {
        try {
            var isEat = false
            val periodItemList = eatTogetherConfig.getJSONArray("periodItemList")
            if (Objects.isNull(periodItemList) || periodItemList.length() <= 0) {
                return
            }
            if (!Objects.isNull(familyInteractActions) && familyInteractActions.length() > 0) {
                for (i in 0..<familyInteractActions.length()) {
                    val familyInteractAction = familyInteractActions.getJSONObject(i)
                    if ("EatTogether" == familyInteractAction.optString("familyInteractType")) {
                        return
                    }
                }
            }
            var periodName = ""
            val currentTime = Calendar.getInstance()
            for (i in 0..<periodItemList.length()) {
                val periodItem = periodItemList.getJSONObject(i)
                val startHour = periodItem.optInt("startHour")
                val startMinute = periodItem.optInt("startMinute")
                val endHour = periodItem.optInt("endHour")
                val endMinute = periodItem.optInt("endMinute")
                val startTime = Calendar.getInstance()
                startTime.set(Calendar.HOUR_OF_DAY, startHour)
                startTime.set(Calendar.MINUTE, startMinute)
                val endTime = Calendar.getInstance()
                endTime.set(Calendar.HOUR_OF_DAY, endHour)
                endTime.set(Calendar.MINUTE, endMinute)
                if (currentTime.after(startTime) && currentTime.before(endTime)) {
                    periodName = periodItem.optString("periodName")
                    isEat = true
                    break
                }
            }
            if (!isEat) {
                return
            }
            if (Objects.isNull(friendUserIds) || friendUserIds.isEmpty()) {
                return
            }
            val array = queryRecentFarmFood(friendUserIds.size) ?: return
            val friendUserIdList = JSONArray()
            for (userId in friendUserIds) {
                friendUserIdList.put(userId)
            }
            val jo =
                JSONObject(AntFarmRpcCall.familyEatTogether(familyGroupId(), friendUserIdList, array))
            if (ResChecker.checkRes("$TAG[familyEatTogether]", jo)) {
                Log.farm("庄园家庭🏠" + periodName + "请客#消耗美食" + friendUserIdList.length() + "份")
                delay(500)
                syncFamilyStatusIntimacy(familyGroupId())
            }
        } catch (e: CancellationException) {
            // 协程取消异常必须重新抛出，不能吞掉
            Log.runtime(TAG, "familyEatTogether 协程被取消")
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "familyEatTogether err:",t)
        }
    }

    private fun familyDrawSignReceiveFarmTaskAward(taskId: String?, title: String?) {
        try {
            val jo = JSONObject(AntFarmRpcCall.familyDrawSignReceiveFarmTaskAward(taskId))
            if (ResChecker.checkRes("$TAG[familyDrawSignAward]", jo)) {
                Log.farm("亲密家庭🏠扭蛋任务#$title#奖励领取成功")
            }
        } catch (e: CancellationException) {
            // 协程取消异常必须重新抛出，不能吞掉
            Log.runtime(TAG, "familyDrawSignReceiveFarmTaskAward 协程被取消")
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "familyDrawSignReceiveFarmTaskAward err:",t)
        }
    }

    private fun queryRecentFarmFood(queryNum: Int): JSONArray? {
        try {
            val jo = JSONObject(AntFarmRpcCall.queryRecentFarmFood(queryNum))
            if (!ResChecker.checkRes("$TAG[queryRecentFood]", jo)) {
                return null
            }
            val cuisines = jo.getJSONArray("cuisines")
            if (Objects.isNull(cuisines) || cuisines.length() == 0) {
                return null
            }
            var count = 0
            for (i in 0..<cuisines.length()) {
                count += cuisines.getJSONObject(i).optInt("count")
            }
            if (count >= queryNum) {
                return cuisines
            }
        } catch (e: CancellationException) {
            // 协程取消异常必须重新抛出，不能吞掉
            Log.runtime(TAG, "queryRecentFarmFood 协程被取消")
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryRecentFarmFood err:",t)
        }
        return null
    }

    fun familyFeedFriendAnimal(animals: JSONArray) {
        try {
            for (i in 0..<animals.length()) {
                val animal = animals.getJSONObject(i)
                val animalStatusVo = animal.getJSONObject("animalStatusVO")
                if (AnimalInteractStatus.HOME.name == animalStatusVo.getString("animalInteractStatus") && AnimalFeedStatus.HUNGRY.name == animalStatusVo.getString(
                        "animalFeedStatus"
                    )
                ) {
                    val groupId = animal.getString("groupId")
                    val farmId = animal.getString("farmId")
                    val userId = animal.getString("userId")
                    if (!UserMap.getUserIdSet().contains(userId)) {
                        //非好友
                        continue
                    }
                    if (Status.hasFlagToday("farm::feedFriendLimit")) {
                        Log.runtime("今日喂鸡次数已达上限🥣")
                        return
                    }
                    val jo = JSONObject(AntFarmRpcCall.feedFriendAnimal(farmId, groupId))
                    if (ResChecker.checkRes("$TAG[familyFeedFriend]", jo)) {
                        val feedFood: Int = getFoodStock() - jo.getInt("foodStock")
                        if (feedFood > 0) {
                            add2FoodStock(-feedFood)
                        }
                        Log.farm("庄园家庭🏠帮喂好友🥣[" + UserMap.getMaskName(userId) + "]的小鸡[" + feedFood + "g]#剩余" + getFoodStock() + "g")
                    }
                }
            }
        } catch (e: CancellationException) {
            // 协程取消异常必须重新抛出，不能吞掉
            Log.runtime(TAG, "familyFeedFriendAnimal 协程被取消")
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "familyFeedFriendAnimal err:",t)
        }
    }
}
