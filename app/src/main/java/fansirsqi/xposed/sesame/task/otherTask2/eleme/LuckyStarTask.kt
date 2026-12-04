package fansirsqi.xposed.sesame.task.otherTask2.eleme

import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.entity.ElemeMallEntity
import fansirsqi.xposed.sesame.util.DataStore
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.Notify
import fansirsqi.xposed.sesame.util.RandomUtil
import fansirsqi.xposed.sesame.util.maps.UserMap
import org.json.JSONObject
import java.util.concurrent.locks.ReentrantLock

/**
 * 饿了么幸运星日常自动化任务（1:1 对齐 shangou_daily.js 逻辑）
 */
object LuckyStarTask {
    private const val TAG = "LuckyStarTask"
    private const val FLAG_SIGNIN = FreeOrderTask.FLAG_SIGNIN
    private const val FLAG_LOTTERY_DONE = FreeOrderTask.FLAG_LOTTERY_DONE
    private val lock = ReentrantLock()

    fun handle() {
        if (!ElemeTask.elemeLuckyStar.value) return
        if (!lock.tryLock()) return

        try {
            val initCookie = ElemeAuth.ensureCookie()
            if (initCookie.isEmpty() || !ElemeAuth.isBound()) {
                Log.other("饿了么", "[幸运星] 未获取到有效登录凭证或账号未绑定，本轮跳过，请在支付宝打开饿了么小程序完成授权")
                return
            }

            val cookie = ElemeAuth.validateOrRefreshCookie(initCookie)
            if (cookie.isNullOrEmpty()) {
                Log.other("饿了么", "[幸运星] ⚠️ 饿了么会话校验未通过且自动刷新失败，请在支付宝手动打开饿了么小程序完成授权")
                return
            }

            val alipayUidRaw = UserMap.currentUid.orEmpty()
            val alipayUidLog = if (alipayUidRaw.length > 8) alipayUidRaw.take(4) + "***" + alipayUidRaw.takeLast(4) else alipayUidRaw.ifEmpty { "未知" }
            Log.other("饿了么", "[幸运星] 账号: 支付宝 $alipayUidLog | ${ElemeAuth.getElemeAccountLine()}")
            Log.other("饿了么", "[幸运星] 设备UA: ${ElemeMtopUtil.briefUa()}")

            // 1. 拉取幸运星首页（初始星数、任务集合 ID、夺宝组件）
            val homepageResp = LuckyStarRpcCall.getHomepageData(cookie)
            val hpData = homepageResp?.optJSONObject("data") ?: homepageResp
            val initialStars = extractStarAmount(hpData)

            val resourceCpns = hpData?.optJSONObject("resource")?.optJSONObject("data")
            val interactResource = resourceCpns?.optJSONArray("INTERACT_RESOURCE_CPN")
            val missionCollectionId = interactResource?.optJSONObject(0)
                ?.optString("missionCollectionId")
                ?.takeIf { it.isNotEmpty() }
                ?: LuckyStarRpcCall.COLLECTION_ID

            // 2. 幸运星签到（优先 querysignin + copyId 缓存兜底 -> signinandreceive / recordsignin v1.0）
            runLuckySignIn(cookie, hpData)

            // 3. 幸运星夺宝抽奖（可选组件）
            runLuckyLottery(cookie, resourceCpns)

            // 4. 幸运星任务（统一任务引擎：querytask -> PAGEVIEW/THIRD -> 重查 -> receiveprize）
            Log.other("饿了么", "[幸运星] · 开始幸运星任务…")
            val taskRes = LuckyStarRpcCall.runTaskScene(
                cookie = cookie,
                bizScene = "interact_center",
                collectionId = missionCollectionId,
                label = "[幸运星]",
                rewardUnit = "星"
            )

            // 5. 趣味话题答题（仅在设置页填写了答题活动 actId 时执行）
            ElemeQuiz.run(cookie, "[幸运星]")

            // 6. 收尾：重查最终幸运星余额 + 刷新兑换商城目录缓存
            val finalProperty = LuckyStarRpcCall.queryProperty(cookie)
            val finalStars = extractStarAmount(finalProperty).takeIf { it > 0 } ?: initialStars
            val delta = finalStars - initialStars

            refreshMallCache(cookie, finalStars)

            val deltaText = if (delta >= 0) " (+$delta)" else " ($delta)"
            val blockText = if (taskRes.blockedCount > 0) "｜领奖被拦 ${taskRes.blockedCount} 项" else ""
            val limitText = if (taskRes.limit405) "｜打点限流" else ""
            Log.other(
                "饿了么",
                "[幸运星] 🌟 执行完毕: 完成 ${taskRes.actedCount} 项｜领奖 ${taskRes.claimedCount} 项" +
                    (if (taskRes.rewardTotal > 0) "｜共 +${taskRes.rewardTotal} 星" else "") +
                    "$blockText$limitText｜余额 $finalStars$deltaText"
            )
        } catch (t: Throwable) {
            val errMsg = "[幸运星] ❌ 执行异常: ${t.message}"
            Log.error(TAG, errMsg)
            Log.printStackTrace(TAG, errMsg, t)
            Log.other("饿了么", errMsg)
        } finally {
            lock.unlock()
        }
    }

    private fun runLuckySignIn(cookie: String, hpData: JSONObject?) {
        if (Status.hasFlagToday(FLAG_SIGNIN)) return
        try {
            val sqResp = LuckyStarRpcCall.queryLuckySignIn(cookie)
            val sqData = sqResp?.optJSONObject("data")?.takeIf { it.length() > 0 }
                ?: sqResp?.takeIf { it.has("signInQueryPrizeDTOS") || it.has("extInfo") }
            val signinData = sqData ?: hpData?.optJSONObject("signIn")?.optJSONObject("data")

            val dtos = signinData?.optJSONArray("signInQueryPrizeDTOS")
            var todayDto: JSONObject? = null
            if (dtos != null) {
                for (i in 0 until dtos.length()) {
                    val d = dtos.optJSONObject(i) ?: continue
                    if (d.optBoolean("today", false)) {
                        todayDto = d
                        break
                    }
                }
            }

            val signedToday = todayDto?.optBoolean("signIn", false) ?: false
            val copyIdKey = ElemeAuth.getUidKey("Eleme_Lucky_CopyId")
            val liveCopyId = todayDto?.optJSONObject("extInfo")?.optString("copyId").orEmpty()
                .ifEmpty { signinData?.optJSONObject("extInfo")?.optString("copyId").orEmpty() }
            if (liveCopyId.isNotEmpty()) {
                DataStore.put(copyIdKey, liveCopyId)
            }
            val copyId = liveCopyId.ifEmpty { DataStore.get(copyIdKey, String::class.java).orEmpty() }

            if (signedToday) {
                Status.setFlagToday(FLAG_SIGNIN)
                val dayNo = todayDto?.optInt("dayNo", 1) ?: 1
                Log.other("饿了么", "[幸运星] ℹ️ 签到: 今日已签到（连签第 $dayNo 天）")
                return
            }

            if (signinData == null && copyId.isEmpty()) {
                Log.other("饿了么", "[幸运星] ⚠️ 签到查询失败且无缓存 copyId，本轮跳过")
                return
            }

            val strategy = signinData?.optString("signInRewardStrategy").orEmpty()
            val award = todayDto?.optJSONObject("extInfo")?.optJSONArray("stageAward")?.optJSONObject(0)
            val signRes = LuckyStarRpcCall.signIn(
                cookie = cookie,
                copyId = copyId,
                strategy = strategy,
                actCode = award?.optString("actCode").orEmpty(),
                sceneCode = award?.optString("sceneCode").orEmpty(),
                prizeMark = award?.optString("prizeMark").orEmpty(),
                signInDay = award?.optString("signInDay").orEmpty()
            )
            when {
                signRes.isSuccess -> {
                    Status.setFlagToday(FLAG_SIGNIN)
                    val rewText = extractSignInReward(signRes.data)
                    val dayNo = todayDto?.optInt("dayNo", 1) ?: 1
                    Log.other("饿了么", "[幸运星] ✅ 签到成功: 连签第 $dayNo 天${if (rewText.isNotEmpty()) "，今日 $rewText" else ""}")
                }
                Regex("ALREADY|REPEAT|HAS_SIGN|已签到", RegexOption.IGNORE_CASE)
                    .containsMatchIn("${signRes.errorCode} ${signRes.errorMsg}") -> {
                    Status.setFlagToday(FLAG_SIGNIN)
                    Log.other("饿了么", "[幸运星] ℹ️ 签到: 今日已签到")
                }
                else -> {
                    Log.other("饿了么", "[幸运星] ❌ 签到失败: ${signRes.errorCode}::${signRes.errorMsg}")
                }
            }
            Thread.sleep(RandomUtil.nextGaussianLong(500, 1000))
        } catch (e: Throwable) {
            Log.error(TAG, "幸运星签到异常: ${e.message}")
        }
    }

    private fun runLuckyLottery(cookie: String, resourceCpns: JSONObject?) {
        if (Status.hasFlagToday(FLAG_LOTTERY_DONE)) return
        try {
            val lotteries = resourceCpns?.optJSONArray("INTERACT_CENTER_LOTTERY") ?: return
            for (k in 0 until lotteries.length()) {
                val lot = lotteries.optJSONObject(k) ?: continue
                if (lot.optString("actId").isEmpty() || lot.optString("componentId").isEmpty()) continue
                val drawRes = LuckyStarRpcCall.drawLottery(cookie, lot)
                if (drawRes.isSuccess) {
                    val prize = ElemeMtopUtil.extractPrizeDesc(drawRes.data)
                    if (prize.isNotEmpty()) {
                        Log.other("饿了么", "[幸运星] 🎁 夺宝抽奖: $prize")
                        if (prize.contains("免单")) {
                            Notify.sendPrizeNotification("🎉 饿了么免单中奖通知", "恭喜在夺宝抽奖中命中【$prize】！")
                        }
                    } else {
                        Log.other("饿了么", "[幸运星] 🎁 夺宝抽奖: 已抽")
                    }
                } else {
                    val msg = "${drawRes.errorCode} ${drawRes.errorMsg}"
                    when {
                        Regex("NO_ENOUGH_REMAIN|CHANCE|已抽完|次数|日剩", RegexOption.IGNORE_CASE).containsMatchIn(msg) -> {
                            Status.setFlagToday(FLAG_LOTTERY_DONE)
                            Log.other("饿了么", "[幸运星] ℹ️ 夺宝抽奖: 今日次数已用完")
                            break
                        }
                        Regex("未中奖|NO_DECISION_STRATEGY|NOT_WINNING", RegexOption.IGNORE_CASE).containsMatchIn(msg) -> {
                            Log.other("饿了么", "[幸运星] 🎰 夺宝抽奖: 未中奖")
                        }
                        else -> {
                            Log.other("饿了么", "[幸运星] ❌ 夺宝抽奖失败: ${drawRes.errorCode}::${drawRes.errorMsg}")
                        }
                    }
                }
                Thread.sleep(RandomUtil.nextGaussianLong(1000, 1800))
            }
        } catch (e: Throwable) {
            Log.error(TAG, "幸运星夺宝异常: ${e.message}")
        }
    }

    private fun refreshMallCache(cookie: String, finalStars: Int) {
        try {
            val mallResp = LuckyStarRpcCall.queryMallList(cookie)
            val mallData = mallResp?.optJSONObject("data") ?: mallResp
            val items = mallData?.optJSONArray("list")
            if (items != null && items.length() > 0) {
                ElemeMallEntity.updateFromMallResponse(mallResp)
                ElemeMallEntity.recordFetchSnapshot(System.currentTimeMillis(), finalStars)
            }
        } catch (t: Throwable) {
            Log.error(TAG, "拉取兑换商城异常: ${t.message}")
        }
    }

    private fun extractSignInReward(data: JSONObject?): String {
        if (data == null) return ""
        val root = data.optJSONObject("data") ?: data
        val rewards = root.optJSONArray("rewards") ?: return ""
        var total = 0
        var ptype = "星"
        for (i in 0 until rewards.length()) {
            val r = rewards.optJSONObject(i) ?: continue
            val v = r.optDouble("prizeValue", r.optDouble("equityValue", r.optDouble("value", 0.0))).toInt()
            total += v
            val pt = r.optString("prizeType")
            if (pt.isNotEmpty() && pt != "STAR") {
                ptype = pt
            }
        }
        return if (total > 0) "+$total $ptype" else ""
    }

    private fun extractStarAmount(root: JSONObject?): Int {
        if (root == null) return 0
        val data = root.optJSONObject("data") ?: root
        val prop = data.optJSONObject("property") ?: data.optJSONObject("data")?.optJSONObject("property")
        val starObj = prop?.optJSONObject("data")?.optJSONObject("STAR")
        if (starObj != null) {
            return starObj.optInt("amount", 0)
        }
        return prop?.optInt("amount", 0) ?: data.optInt("currentProperty", 0)
    }
}
