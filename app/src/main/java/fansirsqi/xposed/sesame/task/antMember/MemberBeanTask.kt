package fansirsqi.xposed.sesame.task.antMember

import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import org.json.JSONArray
import org.json.JSONObject

/**
 * 安心豆签到与浏览任务子任务。
 */
internal object MemberBeanTask {

    private const val TAG = "AntMember"

    fun beanSignIn() {
        try {
            try {
                val signInProcessStr = AntMemberRpcCall.querySignInProcess("AP16242232", "INS_BLUE_BEAN_SIGN")

                var jo = JSONObject(signInProcessStr)
                if (!ResChecker.checkRes(TAG, jo)) {
                    Log.runtime(jo.toString())
                    return
                }

                if (jo.getJSONObject("result").getBoolean("canPush")) {
                    val signInTriggerStr = AntMemberRpcCall.signInTrigger("AP16242232", "INS_BLUE_BEAN_SIGN")

                    jo = JSONObject(signInTriggerStr)
                    if (ResChecker.checkRes(TAG, jo)) {
                        val prizeName = jo.getJSONObject("result").getJSONArray("prizeSendOrderDTOList").getJSONObject(0).getString("prizeName")
                        Log.runtime(TAG, "安心豆🫘[$prizeName]")
                    } else {
                        Log.runtime(jo.toString())
                    }
                }
            } catch (e: NullPointerException) {
                Log.printStackTrace(TAG, "安心豆🫘[RPC桥接失败]#可能是RpcBridge未初始化", e)
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "beanSignIn err:", t)
        }
        // V2: 过滤有效权益
        try {
            val filterResp = AntMemberRpcCall.filterValidBizProperty()
            val filterJo = JSONObject(filterResp)
            if (ResChecker.checkRes(TAG, filterJo)) {
                val validCount = filterJo.optJSONArray("validBizPropertyList")?.length() ?: 0
                Log.runtime(TAG, "安心豆🫘V2有效权益[$validCount]个")
            }
        } catch (_: Exception) {}
    }

    // 安心豆浏览任务订单缓存（进程内 store）
    private val beanBrowseOrders = mutableMapOf<String, String>()

    /**
     * 安心豆浏览任务 V2: 报名(signup) → 发奖(send) → 回查(sendPrizeSendOrderList)
     * 对齐   processBeanBrowseTask 三阶段流程
     */
    private fun processBeanBrowseTask(task: JSONObject) {
        try {
            val taskProcessStatus = task.optString("taskProcessStatus", "")
            task.optString("taskMainType", "")
            task.optString("taskType", "")
            val appletId = task.optString("appletId", "")
            val center = task.optString("taskCenterId", "")
            val orderKey = "$appletId|$center"
            var orderId = beanBrowseOrders[orderKey].orEmpty()

            // 阶段 1: 未报名 → signup
            if (taskProcessStatus == "NONE_SIGNUP" && orderId.isEmpty()) {
                val signupStr = AntMemberRpcCall.beanTaskTrigger(appletId, "AXD_TAK_LIST", center, "signup")
                val signupJo = JSONObject(signupStr)
                if (!ResChecker.checkRes(TAG, signupJo)) return
                orderId = signupJo.optJSONObject("result")?.optString("taskOrderId", "").orEmpty()
                if (orderId.isEmpty()) {
                    Log.error(TAG, "安心豆🫘浏览报名未返回订单:$signupStr")
                    return
                }
                beanBrowseOrders[orderKey] = orderId
                Log.runtime(TAG, "安心豆🫘浏览报名[$orderKey]成功")
            }

            // 阶段 2: send 发奖
            val sentStr = AntMemberRpcCall.beanTaskTrigger(appletId, "AXD_TAK_LIST", center, "send")
            val sentJo = JSONObject(sentStr)
            val accepted = ResChecker.checkRes(TAG, sentJo)
            if (!accepted) return
            val returnedOrder = sentJo.optJSONObject("result")?.optString("taskOrderId", "").orEmpty()
            if (returnedOrder.isNotEmpty()) {
                orderId = returnedOrder
                beanBrowseOrders[orderKey] = orderId
            }

            // 阶段 3: 回查 — 用 beanTaskCenterConsult 查 sendPrizeSendOrderList
            val consultStr = AntMemberRpcCall.beanTaskCenterConsult(center, "AXD_TAK_LIST")
            val consultJo = JSONObject(consultStr)
            if (ResChecker.checkRes(TAG, consultJo)) {
                val data = consultJo.optJSONObject("result")?.optJSONObject("data") ?: JSONObject()
                val awards = data.optJSONArray("sendPrizeSendOrderList") ?: JSONArray()
                for (i in 0 until awards.length()) {
                    val award = awards.optJSONObject(i) ?: continue
                    val extInfo = award.optJSONObject("extInfo") ?: continue
                    val extOrderId = extInfo.optString("TASK_ORDER_ID", "")
                    val sendStatus = award.optString("sendStatus", "")
                    if (extOrderId == orderId && sendStatus == "SUCCESS") {
                        // 发奖已确认 → 从缓存移除
                        beanBrowseOrders.remove(orderKey)
                        Log.runtime(TAG, "安心豆🫘浏览发奖已确认[$orderId]")
                        return
                    }
                }
                // 未查到发奖，保留在缓存等下次重试
                Log.runtime(TAG, "安心豆🫘浏览发奖待确认[$orderId]")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "安心豆浏览任务推进失败:", t)
        }
    }

    /**
     * 遍历安心豆任务中心，对浏览类型任务执行 processBeanBrowseTask
     */
    fun processAllBeanBrowseTasks() {
        try {
            // 先查任务中心（简化版，不传 taskCenterId 让服务端返回默认）
            val consultStr = AntMemberRpcCall.beanTaskCenterConsult("", "AXD_TAK_LIST")
            val consultJo = JSONObject(consultStr)
            if (!ResChecker.checkRes(TAG, consultJo)) return
            val data = consultJo.optJSONObject("result")?.optJSONObject("data") ?: JSONObject()
            val pendingList = data.optJSONArray("taskDetailList") ?: JSONArray()
            for (i in 0 until pendingList.length()) {
                val task = pendingList.optJSONObject(i) ?: continue
                val taskType = task.optString("taskType", "")
                val taskMainType = task.optString("taskMainType", "")
                // 浏览类任务特征: taskMainType=BROWSE 或 taskType 含 browse
                if (taskMainType == "BROWSE" || taskType.lowercase().contains("browse")) {
                    processBeanBrowseTask(task)
                }
            }
            // 遍历已发奖但可能还没确认的缓存订单
            beanBrowseOrders.entries.toList().forEach { (orderKey, _) ->
                val (appletId, center) = orderKey.split("|", limit = 2)
                if (appletId.isNotEmpty() && center.isNotEmpty()) {
                    // 用 send 触发一次，让服务端走确认流程
                    val sentStr = AntMemberRpcCall.beanTaskTrigger(appletId, "AXD_TAK_LIST", center, "send")
                    val sentJo = JSONObject(sentStr)
                    if (ResChecker.checkRes(TAG, sentJo)) {
                        Log.runtime(TAG, "安心豆🫘浏览重试发奖[$orderKey]")
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "processAllBeanBrowseTasks err:", t)
        }
    }
}
