package fansirsqi.xposed.sesame.task.antForest

import fansirsqi.xposed.sesame.task.antForest.ForestUtil.hasBombCard
import fansirsqi.xposed.sesame.task.antForest.ForestUtil.hasShield
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.TimeCounter
import fansirsqi.xposed.sesame.util.maps.UserMap
import org.json.JSONObject

/**
 * 蚂蚁森林“找能量”轮询收取执行器。
 */
internal class AntForestTakeLookHelper(private val host: AntForest) {

    fun collectEnergyByTakeLook() {
        val currentTime = System.currentTimeMillis()
        if (currentTime < AntForest.nextTakeLookTime) {
            return
        }

        val tc = TimeCounter(TAG)
        var foundCount = 0
        val maxAttempts = 10
        var consecutiveEmpty = 0
        var shouldCooldown = false
        val visitedInSession = mutableSetOf<String>()
        val emptyParam = JSONObject()

        try {
            loop@ for (attempt in 1..maxAttempts) {
                val takeLookResult = try {
                    JSONObject(AntForestRpcCall.takeLook(emptyParam))
                } catch (e: Exception) {
                    Log.printStackTrace(TAG, "找能量接口异常", e)
                    shouldCooldown = true
                    break@loop
                }

                if (!ResChecker.checkRes("$TAG 接口业务失败:", takeLookResult)) {
                    break@loop
                }

                val friendId = takeLookResult.optString("friendId")
                if (friendId.isNullOrBlank()) {
                    consecutiveEmpty++
                    if (consecutiveEmpty >= 2) {
                        break@loop
                    }
                    GlobalThreadPools.sleepCompat(500L)
                    continue@loop
                }

                if (friendId == host.selfId) {
                    consecutiveEmpty++
                    continue@loop
                }

                if (visitedInSession.contains(friendId)) {
                    consecutiveEmpty++
                    if (consecutiveEmpty >= 3) break@loop
                    continue@loop
                }

                visitedInSession.add(friendId)

                if (host.skipUsersCache.containsKey(friendId)) {
                    continue@loop
                }

                val friendHomeObj = host.queryFriendHome(friendId, "TAKE_LOOK") ?: continue@loop

                val now = System.currentTimeMillis()
                val hasShield = hasShield(friendHomeObj, now)
                val hasBomb = hasBombCard(friendHomeObj, now)

                if (hasShield || hasBomb) {
                    UserMap.getMaskName(friendId) ?: "未知好友"
                    if (hasShield) "保护罩" else "炸弹卡"
                    host.addToSkipUsers(friendId)
                } else {
                    host.collectEnergy(friendId, friendHomeObj, "takeLook")
                    foundCount++
                    consecutiveEmpty = 0
                    GlobalThreadPools.sleepCompat(1200L)
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "找能量流程异常", e)
        } finally {
            AntForest.nextTakeLookTime = if (shouldCooldown) {
                System.currentTimeMillis() + AntForest.TAKE_LOOK_COOLDOWN_MS
            } else {
                0
            }
            val msg = "找能量结束，本次收取: $foundCount 个"
            Log.runtime(TAG, msg)
            tc.countDebug(msg)
        }
    }

    fun quickcollectEnergyByTakeLook() {
        val currentTime = System.currentTimeMillis()
        if (currentTime < AntForest.nextTakeLookTime) {
            return
        }

        val tc = TimeCounter(TAG)
        var foundCount = 0
        val maxAttempts = 10
        var consecutiveEmpty = 0
        var shouldCooldown = false
        val visitedInSession = mutableSetOf<String>()
        val emptyParam = JSONObject()

        try {
            loop@ for (attempt in 1..maxAttempts) {
                val takeLookResult = try {
                    JSONObject(AntForestRpcCall.takeLook(emptyParam))
                } catch (e: Exception) {
                    Log.printStackTrace(TAG, "找能量接口异常", e)
                    shouldCooldown = true
                    break@loop
                }

                if (!ResChecker.checkRes("$TAG 接口业务失败:", takeLookResult)) {
                    break@loop
                }

                val friendId = takeLookResult.optString("friendId")
                if (friendId.isNullOrBlank()) {
                    consecutiveEmpty++
                    if (consecutiveEmpty >= 2) {
                        break@loop
                    }
                    GlobalThreadPools.sleepCompat(500L)
                    continue@loop
                }

                if (friendId == host.selfId) {
                    consecutiveEmpty++
                    continue@loop
                }

                if (visitedInSession.contains(friendId)) {
                    consecutiveEmpty++
                    if (consecutiveEmpty >= 3) break@loop
                    continue@loop
                }

                visitedInSession.add(friendId)

                val friendHomeObj = host.queryFriendHome(friendId, "TAKE_LOOK") ?: continue@loop

                host.collectEnergy(friendId, friendHomeObj, "takeLook")
                foundCount++
                consecutiveEmpty = 0
                GlobalThreadPools.sleepCompat(500L)
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "找能量流程异常", e)
        } finally {
            AntForest.nextTakeLookTime = if (shouldCooldown) {
                System.currentTimeMillis() + AntForest.TAKE_LOOK_COOLDOWN_MS
            } else {
                0
            }
            val msg = "找能量结束，本次尝试收取: $foundCount 个"
            Log.runtime(TAG, msg)
            tc.countDebug(msg)
        }
    }

    companion object {
        private val TAG: String = AntForest.TAG
    }
}
