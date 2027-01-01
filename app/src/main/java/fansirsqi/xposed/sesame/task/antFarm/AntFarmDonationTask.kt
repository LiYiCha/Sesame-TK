package fansirsqi.xposed.sesame.task.antFarm

import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.task.antFarm.AntFarm.DonationMode
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.maps.UserMap
import org.json.JSONObject

/**
 * 蚂蚁庄园公益捐蛋子任务。
 */
internal object AntFarmDonationTask {

    private const val TAG = "AntFarm"

    private data class DonationTarget(
        val projectId: String,
        val batchId: String,
        val targetId: String
    )

    fun run(
        mode: Int,
        amount: Int,
        currentEggs: Double,
        onEggsUpdated: (Double) -> Unit
    ) {
        var eggs = currentEggs
        try {
            val uid = UserMap.currentUid
            if (uid.isNullOrBlank()) {
                Log.farm("公益捐蛋跳过：当前用户ID为空")
                return
            }
            if (eggs < amount) {
                Log.farm("可用爱心蛋不足，跳过普通每日捐蛋：当前${eggs}颗，需要${amount}颗")
                return
            }

            val s = AntFarmRpcCall.listActivityInfo()
            val jo = JSONObject(s)
            if (!ResChecker.checkRes("$TAG[listActivity]", jo)) {
                Log.farm("查询公益捐蛋项目失败: $s")
                return
            }

            val jaActivityInfos = jo.optJSONArray("activityInfos") ?: run {
                Log.farm("查询公益捐蛋项目失败：activityInfos 为空")
                return
            }

            var hasAvailableProject = false
            var hasDonationSuccess = false
            var donationFailed = false
            var stoppedForInsufficientEggs = false

            for (i in 0 until jaActivityInfos.length()) {
                val activity = jaActivityInfos.optJSONObject(i) ?: continue
                val activityId = activity.optString("activityId")
                if (activityId.isBlank()) {
                    Log.farm("公益捐蛋项目缺少 activityId，跳过")
                    continue
                }
                if (!activity.has("donationTotal") || !activity.has("donationLimit")) {
                    Log.farm("公益捐蛋项目[$activityId]缺少 donationTotal/donationLimit，跳过")
                    continue
                }

                val activityName = activity.optString("projectName", activityId)
                val donationTotal = activity.optDouble("donationTotal", 0.0)
                val donationLimit = activity.optDouble("donationLimit", 0.0)
                if (donationTotal >= donationLimit) {
                    continue
                }
                hasAvailableProject = true

                if (mode == DonationMode.ALL_UNDONATED_PROJECTS) {
                    when (isUndonatedByCurrentUser(activity, uid)) {
                        true -> Unit
                        false -> {
                            Log.farm("公益捐蛋活动❤️[$activityName]#当前账号已捐过，跳过")
                            continue
                        }
                        null -> {
                            Log.farm("公益捐蛋活动❤️[$activityName]#无法确认当前账号是否未捐，跳过")
                            continue
                        }
                    }
                }

                if (eggs < amount) {
                    stoppedForInsufficientEggs = true
                    Log.farm("可用爱心蛋不足，停止本轮普通每日捐蛋：当前${eggs}颗，需要${amount}颗")
                    break
                }

                val donationTarget = resolveDonationTarget(activity)
                if (activity.optString("projectType") == "SOLDBY" && donationTarget == null) {
                    Log.farm("公益捐蛋活动❤️[$activityName]#自营项目缺少可用捐赠标的，跳过残缺请求")
                    continue
                }

                val nextEggs = performDonation(activityId, activityName, amount, eggs, donationTarget)
                if (nextEggs == null) {
                    donationFailed = true
                    break
                }
                eggs = nextEggs
                onEggsUpdated(eggs)
                hasDonationSuccess = true

                if (mode == DonationMode.ONE_AVAILABLE_PROJECT) {
                    break
                }
            }

            if (!hasAvailableProject) {
                Log.farm("今日已无可捐赠的活动")
            }

            val shouldMarkDone = when (mode) {
                DonationMode.ONE_AVAILABLE_PROJECT -> hasDonationSuccess
                DonationMode.ALL_AVAILABLE_PROJECTS ->
                    !donationFailed && !stoppedForInsufficientEggs && (hasDonationSuccess || !hasAvailableProject)
                DonationMode.ALL_UNDONATED_PROJECTS ->
                    !donationFailed && !stoppedForInsufficientEggs
                else -> hasDonationSuccess
            }

            if (shouldMarkDone) {
                Status.donationEgg(uid)
                Log.farm("今日捐蛋完成")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "donation err:", t)
        }
    }

    private fun resolveDonationTarget(activity: JSONObject): DonationTarget? {
        if (activity.optString("projectType") != "SOLDBY") {
            return null
        }
        val projectId = activity.optString("projectId")
        val batches = activity.optJSONArray("batchInfo") ?: return null
        for (batchIndex in 0 until batches.length()) {
            val batch = batches.optJSONObject(batchIndex) ?: continue
            val batchId = batch.optString("batchId")
            val targets = batch.optJSONArray("targetList") ?: continue
            for (targetIndex in 0 until targets.length()) {
                val target = targets.optJSONObject(targetIndex) ?: continue
                if (target.optBoolean("finished", false)) {
                    continue
                }
                val targetId = target.optString("targetId")
                if (projectId.isNotBlank() && batchId.isNotBlank() && targetId.isNotBlank()) {
                    return DonationTarget(projectId, batchId, targetId)
                }
            }
        }
        return null
    }

    private fun isUndonatedByCurrentUser(activity: JSONObject, uid: String): Boolean? {
        val activityRecords = activity.optJSONArray("activityRecords") ?: return null
        for (index in 0 until activityRecords.length()) {
            val record = activityRecords.optJSONObject(index) ?: return null
            val userInfo = record.optJSONObject("userInfo") ?: return null
            val recordUserId = userInfo.optString("userId")
            if (recordUserId.isBlank()) {
                return null
            }
            if (recordUserId == uid) {
                return false
            }
        }
        return true
    }

    private fun performDonation(
        activityId: String?,
        activityName: String?,
        count: Int,
        currentEggs: Double,
        donationTarget: DonationTarget?
    ): Double? {
        try {
            val s = AntFarmRpcCall.donation(
                activityId,
                count,
                donationTarget?.projectId,
                donationTarget?.batchId,
                donationTarget?.targetId
            )
            val donationResponse = JSONObject(s)
            val memo = donationResponse.optString("memo")
            if (ResChecker.checkRes("$TAG[donation]", donationResponse)) {
                val donationDetails = donationResponse.optJSONObject("donation")
                val updatedEggs = if (donationDetails != null && donationDetails.has("harvestBenevolenceScore")) {
                    donationDetails.getDouble("harvestBenevolenceScore")
                } else {
                    (currentEggs - count).coerceAtLeast(0.0)
                }
                val times = donationDetails?.optInt("donationTimesStat", 1) ?: 1
                Log.farm("捐赠活动❤️[$activityName]#捐赠了${count}颗蛋，累计捐赠${times}次")
                return updatedEggs
            } else {
                Log.runtime(memo)
                Log.runtime(s)
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "performDonation err:", t)
        }
        return null
    }
}
