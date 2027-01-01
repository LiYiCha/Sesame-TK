package fansirsqi.xposed.sesame.task.antForest

import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TimeCounter
import fansirsqi.xposed.sesame.util.maps.UserMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * 蚂蚁森林好友榜与 PK 榜协程批量收取执行器。
 */
internal class AntForestRankingHelper(private val host: AntForest) {

    private val TAG: String = AntForest.TAG

    suspend fun collectRankingsCoroutine(
        rankingName: String?,
        rpcCall: AntForest.RpcSupplier<String?>,
        jsonArrayKey: String?,
        flag: String,
        preCondition: AntForest.JsonPredicate<JSONObject?>?
    ) = withContext(Dispatchers.Default) {
        val helpFriendCandidates = if (flag != "pk") ConcurrentHashMap<String, Int>() else null
        try {
    //            Log.runtime(TAG, "开始处理$rankingName...")
            val tc = TimeCounter(TAG)
            var rankingObject: JSONObject? = null
            for (i in 0..2) {
                var response: String? = null
                try {
                    response = rpcCall.get()
                    if (response != null && !response.isEmpty()) {
                        rankingObject = JSONObject(response)
                        break
                    }
                } catch (e: Exception) {
                    Log.printStackTrace(
                        TAG,
                        "collectRankings $rankingName, response: $response",
                        e
                    )
                }
                if (i < 2) {
                    Log.runtime(TAG, "获取" + rankingName + "失败，" + (5 * (i + 1)) + "秒后重试")
                    GlobalThreadPools.sleepCompat(5000L * (i + 1))
                }
            }

            if (rankingObject == null) {
                Log.error(TAG, "获取" + rankingName + "失败")
                return@withContext
            }
            if (!ResChecker.checkRes(TAG + "获取" + rankingName + "失败:", rankingObject)) {
                Log.error(
                    TAG,
                    "获取" + rankingName + "失败: " + rankingObject.optString("resultDesc")
                )
                return@withContext
            }
            val totalDatas = rankingObject.optJSONArray(jsonArrayKey)
            if (totalDatas == null) {
                Log.runtime(TAG, rankingName + "数据为空，跳过处理。")
                return@withContext
            }
    //            Log.runtime(
    //                TAG,
    //                "成功获取" + rankingName + "数据，共发现" + totalDatas.length() + "位好友。"
    //            )
    //            tc.countDebug("获取$rankingName")
            if (preCondition != null && !preCondition.test(rankingObject)) {
                return@withContext
            }
            // 处理前20个  超过会报错
    //            Log.runtime(TAG, "开始处理" + rankingName + "前20位好友...")
            val friendRanking = rankingObject.optJSONArray("friendRanking")
            if (friendRanking != null) {
                processFriendsEnergyCoroutine(friendRanking, flag, "${rankingName}前20位", helpFriendCandidates)
            }
    //            tc.countDebug("处理" + rankingName + "靠前的好友")
            // 分批并行处理后续的（协程版本）
            if (totalDatas.length() <= 20) {
    //                Log.runtime(TAG, rankingName + "没有更多的好友需要处理，跳过")
                return@withContext
            }

            // 处理所有好友（无限制模式）
            val remainingToProcess = totalDatas.length() - 20

            if (remainingToProcess <= 0) {
    //                Log.runtime(TAG, rankingName + "已处理前20位好友，跳过后续处理")
                return@withContext
            }

            val idList: MutableList<String?> = ArrayList()
            val batchSize = 20
            val batches = (remainingToProcess + batchSize - 1) / batchSize
    //            Log.runtime(
    //                TAG,
    //                "🌟 处理所有好友：" + rankingName + "共${totalDatas.length()}位好友，需处理后续${remainingToProcess}位，共${batches}批"
    //            )

            // 串行处理批次，避免总并发数过高
            var batchCount = 0

            for (pos in 20..<totalDatas.length()) {
                // 检查协程是否被取消
                if (!isActive) {
                    Log.runtime(TAG, "协程被取消，停止处理${rankingName}批次")
                    return@withContext
                }

                val friend = totalDatas.getJSONObject(pos)
                val userId = friend.getString("userId")
                if (userId == host.selfId) continue
                idList.add(userId)

                if (idList.size == batchSize) {
                    val batch: MutableList<String?> = ArrayList(idList)
                    val currentBatchNum = ++batchCount

                    // 串行执行：等待当前批次完成再处理下一批次
    //                    //Log.runtime(TAG, "[批次$currentBatchNum/$batches] 开始处理...")
                    try {
                        processFriendsEnergyCoroutine(batch, flag, "批次$currentBatchNum", helpFriendCandidates)
                        //Log.runtime(TAG, "[批次$currentBatchNum/$batches] 处理完成")
                    } catch (e: CancellationException) {
                        Log.runtime(TAG, "[批次$currentBatchNum/$batches] 被取消")
                        throw e
                    }

                    idList.clear()
                }
            }

            // 处理剩余的用户
            if (idList.isNotEmpty()) {
                // 检查协程是否被取消
                if (!isActive) {
                    Log.runtime(TAG, "协程被取消，跳过${rankingName}剩余用户处理")
                    return@withContext
                }

                val currentBatchNum = ++batchCount
    //                //Log.runtime(TAG, "[批次$currentBatchNum/$batches] 开始处理...")
                try {
                    processFriendsEnergyCoroutine(idList, flag, "批次$currentBatchNum", helpFriendCandidates)
                    //Log.runtime(TAG, "[批次$currentBatchNum/$batches] 处理完成")
                } catch (e: CancellationException) {
                    Log.runtime(TAG, "[批次$currentBatchNum/$batches] 被取消")
                    throw e
                }
            }
            tc.countDebug("分批处理" + rankingName + "其他好友")
            //Log.runtime(TAG, "收取" + rankingName + "能量完成！")
        } catch (e: CancellationException) {
            // 协程被取消是正常行为，不记录错误日志
            Log.runtime(TAG, "处理" + rankingName + "时协程被取消")
            throw e // 重新抛出，让协程系统处理
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "collectRankings 异常", e)
        } finally {
            if (helpFriendCandidates != null && helpFriendCandidates.isNotEmpty() && !AntForest.errorWait && isActive) {
                host.protectFriendEnergyCandidates(helpFriendCandidates)
            }
        }
    }

    /**
     * 协程版本：收取PK好友能量
     */
    suspend fun collectPKEnergyCoroutine() {
        collectRankingsCoroutine(
            "PK排行榜",
            { AntForestRpcCall.queryTopEnergyChallengeRanking() },
            "totalData",
            "pk",
            AntForest.JsonPredicate { pkObject: JSONObject? ->
                if (pkObject!!.getString("rankMemberStatus") != "JOIN") {
                   // Log.runtime(TAG, "未加入PK排行榜,跳过,尝试关闭")
                    host.pkEnergy!!.value = false
                    return@JsonPredicate false
                }
                true
            }
        )
    }

    /**
     * 使用找能量功能收取好友能量（协程版本）
     * 这是一个更高效的收取方式，可以直接找到有能量的好友
     */
    /**
     * 使用找能量功能收取好友能量（协程版本 - 修正版）
     * 逻辑：服务器自动轮询，返回空 friendId 代表无更多目标
     */
    /**
     * 协程版本：收取好友能量
     */
    suspend fun collectFriendEnergyCoroutine() {
        collectRankingsCoroutine(
            "好友排行榜",
            { AntForestRpcCall.queryFriendsEnergyRanking() },
            "totalDatas",
            "普通好友",
            null
        )
    }

    /**
     * 统一的协程批量好友处理方法
     *
     * @param friendSource 好友数据源，可以是：
     *   - JSONArray: 直接的好友列表
     *   - MutableList<String?>: 用户ID列表，需要通过API获取
     * @param flag 标记（空字符串=普通好友，"pk"=PK好友）
     * @param sourceName 数据源名称（用于日志）
     */
    private suspend fun processFriendsEnergyCoroutine(
        friendSource: Any,
        flag: String,
        sourceName: String = "好友",
        helpFriendCandidates: ConcurrentHashMap<String, Int>? = null
    ) = withContext(Dispatchers.Default) {
        try {
            if (AntForest.errorWait) return@withContext

            val friendList: JSONArray? = when (friendSource) {
                is JSONArray -> {
                    // 直接的好友列表
                    friendSource
                }

                is MutableList<*> -> {
                    // 用户ID列表，需要通过API获取详细信息
                    @Suppress("UNCHECKED_CAST")
                    val userIds = friendSource as MutableList<String?>
                    val jsonStr = if (flag == "pk") {
                        AntForestRpcCall.fillUserRobFlag(JSONArray(userIds), true)
                    } else {
                        AntForestRpcCall.fillUserRobFlag(JSONArray(userIds))
                    }
                    val batchObj = JSONObject(jsonStr)
                    batchObj.optJSONArray("friendRanking")
                }

                else -> {
                    Log.error(TAG, "不支持的好友数据源类型: ${friendSource.javaClass.simpleName}")
                    return@withContext
                }
            }

            if (friendList == null) {
                Log.runtime(TAG, "${sourceName}数据为空，跳过处理")
                return@withContext
            }

            if (friendList.length() == 0) {
                Log.runtime(TAG, "${sourceName}列表为空，跳过处理")
                return@withContext
            }

            // 先收集并显示所有好友名单
            val friendNames = mutableListOf<String>()
            for (i in 0..<friendList.length()) {
                val friendObj = friendList.getJSONObject(i)
                val userId = friendObj.optString("userId", "")
                val displayName = friendObj.optString("displayName", UserMap.getMaskName(userId))
                friendNames.add(displayName)
            }

    //            Log.runtime(TAG, "📋 开始处理${friendList.length()}个${sourceName}（并发数:60）")
            //Log.runtime(TAG, "👥 ${friendNames.joinToString(" | ")}")
            val startTime = System.currentTimeMillis()

            // 使用协程并发处理每个好友（带并发控制）
            val friendJobs = mutableListOf<Deferred<Unit>>()
            for (i in 0..<friendList.length()) {
                val friendObj = friendList.getJSONObject(i)
                val job = async {
                    host.concurrencyLimiter.acquire()
                    try {
                        // 直接调用内部方法，减少一层包装以提高性能
                        processEnergyInternal(friendObj, flag, helpFriendCandidates)
                    } catch (e: Exception) {
                        Log.error(TAG+"处理好友异常:"+ e)
                    } finally {
                        host.concurrencyLimiter.release()
                    }
                }
                friendJobs.add(job)
            }

            // 等待所有好友处理完成
            friendJobs.awaitAll()
            val elapsed = System.currentTimeMillis() - startTime
            //Log.runtime(TAG, "✅ ${sourceName}处理完成，耗时${elapsed}ms，平均${elapsed / friendList.length()}ms/人")

        } catch (e: CancellationException) {
            // 协程被取消是正常行为，不记录错误日志
            Log.runtime(TAG, "处理${sourceName}时协程被取消")
            throw e // 重新抛出，让协程系统处理
        } catch (e: JSONException) {
            Log.printStackTrace(TAG, "解析${sourceName}数据失败", e)
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "处理${sourceName}出错", e)
        }
    }

    /**
     * 处理单个好友的核心逻辑（无锁）
     *
     * @param obj  好友/PK好友 的JSON对象
     * @param flag 标记是普通好友还是PK好友
     */
    @Throws(Exception::class)
    private fun processEnergyInternal(
        obj: JSONObject,
        flag: String?,
        helpFriendCandidates: ConcurrentHashMap<String, Int>? = null
    ) {
        if (AntForest.errorWait) return
        val userId = obj.getString("userId")
        if (userId == host.selfId) return  // 跳过自己
        // 检查是否在"手速太快"冷却期
        if (ForestUtil.isUserInFrequencyCooldown(userId)) {
            return  // 跳过处理
        }
        var userName = obj.optString("displayName", UserMap.getMaskName(userId))
        if (host.emptyForestCache.containsKey(userId)) { //本轮已知为空的树林
            return
        }

        val isPk = "pk" == flag
        if (isPk) {
            userName = "PK榜好友|$userName"
        }
        //  Log.runtime(TAG, "  processEnergy 开始处理用户: [" + userName + "], 类型: " + (isPk ? "PK" : "普通"));
        if (isPk) {
            val needCollectEnergy = host.collectEnergy!!.value && host.pkEnergy!!.value
            if (!needCollectEnergy) {
                //Log.runtime(TAG, "    PK好友: [$userName$userId], 不满足收取条件，跳过")
                return
            }
           // Log.runtime(TAG, "  正在查询PK好友 [$userName$userId] 的主页...")
            host.collectEnergy(userId, host.queryFriendHome(userId, "PKContest"), "pk")
        } else { // 普通好友
            val needCollectEnergy =
                host.collectEnergy!!.value && !host.jsonCollectMap.contains(userId)
            val needHelpProtect = host.helpFriendCollectType!!.value != AntForest.HelpFriendCollectType.NONE && obj.optBoolean("canProtectBubble") && Status.canProtectBubbleToday(host.selfId)
            val needCollectGiftBox = host.collectGiftBox!!.value && obj.optBoolean("canCollectGiftBox")
            if (!needCollectEnergy && !needHelpProtect && !needCollectGiftBox) {
                //   Log.runtime(TAG, "    普通好友: [$userName$userId], 所有条件不满足，跳过")
                return
            }
            var userHomeObj: JSONObject? = null
            // 只要开启了收能量，就进去看看，以便添加蹲点
            if (needCollectEnergy) {
                // 即使排行榜信息显示没有可收能量，也进去检查，以便添加蹲点任务
    //                Log.runtime(TAG, "  正在查询好友 [$userName$userId] 的主页...")
                userHomeObj = host.collectEnergy(userId, host.queryFriendHome(userId, null), "friend")
            }
            if (needHelpProtect) {
                val isProtected = host.isIsProtected(userId)
                /** lzw add end */
                if (isProtected) {
                    if (userHomeObj == null) {
                        userHomeObj = host.queryFriendHome(userId, null)
                    }
                    if (userHomeObj != null) {
                        if (helpFriendCandidates != null) {
                            host.recordHelpFriendCandidate(userHomeObj, helpFriendCandidates)
                        } else {
                            host.protectFriendEnergy(userHomeObj)
                        }
                    }
                }
            }
            // 尝试领取礼物盒
            if (needCollectGiftBox) {
                if (userHomeObj == null) {
                    userHomeObj = host.queryFriendHome(userId, null)
                }
                if (userHomeObj != null) {
                    host.collectGiftBox(userHomeObj)
                }
            }
        }
    }
}
