package fansirsqi.xposed.sesame.task.antMember

import fansirsqi.xposed.sesame.data.Status.Companion.hasFlagToday
import fansirsqi.xposed.sesame.data.Status.Companion.setFlagToday
import fansirsqi.xposed.sesame.util.CoroutineUtils
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import fansirsqi.xposed.sesame.util.maps.IdMapManager
import fansirsqi.xposed.sesame.util.maps.SesameGiftMap
import fansirsqi.xposed.sesame.util.maps.UserMap
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * 芝麻粒商品兑换扫描与回查确认执行器。
 */
internal object MemberGrainExchangeTask {

    private val TAG: String = AntMember.TAG

    suspend fun doSesameGrainExchange(targetIds: Collection<String>): Unit = CoroutineUtils.run {
        // 每日只运行一次，避免重复请求
        if (hasFlagToday("sesameGrainExchange::done")) {
            return@run
        }

        try {
            val userId = UserMap.currentUid
            // 获取用户在配置中选中的商品ID列表（白名单）
                    // 限制最大页数，防止无限循环（抓包看大概也就3-5页）
            val maxPage = 10
            val pageSize = 99 //适当调整pageSize 减少请求

            // 标签遍历：先查全部商品，再从响应 tabList 发现其余标签
            val pendingTabs = mutableListOf<String?>(null)
            val scannedTabs = linkedSetOf<String>()
            var tabIndex = 0
            while (tabIndex < pendingTabs.size) {
                val tab = pendingTabs[tabIndex++]
                val tabKey = tab ?: ""
                if (!scannedTabs.add(tabKey)) continue
                var currentPage = 1
                val seenItemIds = linkedSetOf<String>()

                while (currentPage <= maxPage) {
                    // 稍微延时，避免请求过快被风控
                    GlobalThreadPools.sleepCompat(1500L)
                    // 调用 RPC 获取列表
                    val jo = JSONObject(AntMemberRpcCall.queryExchangeList(currentPage, pageSize, tab))
                    if (!ResChecker.checkRes(TAG, jo)) {//一次失败直接return不要break
                        Log.error(TAG, "芝麻粒商品列表校验失败: $jo")
                        return@run
                    }

                    val data = jo.optJSONObject("data") ?: return@run //没数据也return

                    // 发现新标签加入待扫描队列
                    val tabList = data.optJSONArray("tabList")
                    if (tabList != null) {
                        for (i in 0 until tabList.length()) {
                            val discoveredTab = tabList.optJSONObject(i)?.optString("tab")?.trim().orEmpty()
                                .ifEmpty { tabList.optString(i) }
                            if (discoveredTab.isNotBlank() && discoveredTab != "all" &&
                                !scannedTabs.contains(discoveredTab) && !pendingTabs.contains(discoveredTab)
                            ) {
                                pendingTabs.add(discoveredTab)
                            }
                        }
                    }

                    val list = data.optJSONArray("awardTemplateList") ?: return@run
                    val seenCount = seenItemIds.size

                    // 遍历当前页的商品
                    for (i in 0 until list.length()) {
                        val item = list.getJSONObject(i)
                        val name = item.optString("awardName", "未知商品")
                        val id = item.optString("awardTemplateId")
                        val pointNeeded = item.optString("point", "0")
                        val remainingBudget = item.optInt("remainingBudget", 0) // 库存
                        if (id.isEmpty()) continue
                        seenItemIds.add(id)
                        // 1. 核心步骤：记录 ID 和 名称 的映射关系
                        // 这样下次进入设置界面，就能看到中文名称了
                        IdMapManager.getInstance(SesameGiftMap::class.java).add(id, name)
                        // 2. 检查是否在用户的待兑换列表里（白名单）
                        val inWhiteList = targetIds.contains(id)
                        if (!inWhiteList) {
                            // 如果没勾选，就跳过，不做处理
                            continue
                        }
                        // 3. 检查库存
                        if (remainingBudget <= 0) {
                            Log.runtime(TAG, "跳过[$name]: 库存不足")
                            continue
                        }
                        // 4. 执行兑换 (这里不加每日限制判断了，只要有库存且勾选了就尝试兑换)
                        Log.runtime(TAG, "准备兑换[$name], ID: $id, 需芝麻粒: $pointNeeded")
                        if (exchangeSesameGift(id, name, pointNeeded)) {
                            // 兑换成功后，稍微等待一下
                            delay(2000)
                        }
                    }

                    val hasNext = data.optBoolean("hasNext", false)
                    // 分页未前进时终止当前标签，防止死循环
                    if (hasNext && (list.length() == 0 || seenItemIds.size == seenCount)) {
                        Log.error(TAG, "芝麻粒兑换分页未前进: tab=$tabKey page=$currentPage，停止当前标签")
                        break
                    }
                    if (!hasNext) break
                    currentPage++
                }
            }

            // 保存映射关系到本地文件 sesame_gift.json
            IdMapManager.getInstance(SesameGiftMap::class.java).save(userId)
            Log.runtime(TAG, "芝麻粒兑换任务处理完毕，商品列表已更新")
            // 标记今日已完成
            setFlagToday("sesameGrainExchange::done")

        } catch (t: Throwable) {//这里
            Log.printStackTrace(TAG, "doSesameGrainExchange 运行异常:", t)
        }
    }

    /**
     * 执行具体的芝麻粒兑换请求：详情确认 → 兑换 → 结果回查
     */
    private fun exchangeSesameGift(templateId: String, name: String, point: String): Boolean {
        try {
            // 兑换前查询详情确认当前状态
            val detailJo = JSONObject(AntMemberRpcCall.queryAwardDetail(templateId))
            if (!ResChecker.checkRes(TAG, detailJo)) {
                Log.error(TAG, "芝麻粒兑换详情查询失败[$name]")
                return false
            }
            val template = detailJo.optJSONObject("data")?.optJSONObject("awardTemplateVO")
            if (template == null) {
                Log.error(TAG, "芝麻粒兑换详情缺少 awardTemplateVO[$name]")
                return false
            }
            if (template.optBoolean("hasTaken", false) || template.optBoolean("hasFinished", false)) {
                Log.other("芝麻粒兑换🛒[$name]已领取或已完成")
                return true
            }

            // 执行兑换
            val resString = AntMemberRpcCall.obtainAward(templateId)
            val jo = JSONObject(resString)
            if (!ResChecker.checkRes(TAG, jo)) {
                val errorMsg = jo.optString("resultView", resString)
                // 如果是“积分不足”等错误，也会在这里打印
                Log.error(TAG, "兑换失败[$name]: $errorMsg")
                return false
            }
            val recordId = jo.optJSONObject("data")?.optString("awardRecordId", "").orEmpty()
            if (recordId.isEmpty()) {
                Log.error(TAG, "芝麻粒兑换未返回 awardRecordId[$name]")
                return false
            }

            // 回查兑换结果确认到账
            val awardDetail = JSONObject(AntMemberRpcCall.queryMyAwardDetail(recordId))
            if (!ResChecker.checkRes(TAG, awardDetail) || awardDetail.optJSONObject("data") == null) {
                Log.error(TAG, "芝麻粒兑换结果未确认[$name] recordId=$recordId")
                return false
            }
            Log.other("芝麻粒兑换🛒[成功] $name #消耗${point}粒")
            return true
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "exchangeSesameGift 错误:", t)
        }
        return false
    }
}
