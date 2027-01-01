package fansirsqi.xposed.sesame.task.otherTask2.eleme

import fansirsqi.xposed.sesame.hook.MtopSender
import fansirsqi.xposed.sesame.hook.internal.SecurityBodyHelper
import fansirsqi.xposed.sesame.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * 饿了么「扭蛋券」外部联动与扭蛋机活动的纯 MTOP RPC 请求及响应解析辅助类。
 */
internal object ElemeGashaponRpcHelper {
    private const val TAG = "ElemeGashaponTask"
    private const val SUB_TAG = "[扭蛋券]"

    private const val API_LONGQUAN_RESOURCE = "mtop.com.cainiao.longquan.place.getPageResourceContent"
    private const val API_SLOTMACHINE = "mtop.cainiao.interact.sdk.gateway.interactalliance.slotmachine"
    private const val API_FEEDS_REWARD = "mtop.cainiao.cnactivitycenter.v2.feeds.rewardv2"
    private const val API_FINISH_EXTERNAL = "mtop.cnactivitycenter.common.externaltask.finishexternaltask"
    private const val API_LOTTERY = "mtop.cnactivitycenter.interactalliance.slotmachine.lottery"

    private const val ASAC_TASK_REWARD = "7A25829OGXG8A8WZ00UPCN"
    private const val ASAC_LOTTERY = "7A258292JZG8A8D1P9VECN"

    private const val BIZ_CODE = "allianceSlotMachine"
    private const val PLACE_CREDITS = "3580001"
    private const val PLACE_TASKS = "3604001"
    internal const val CREDIT_TICKET = "204"
    internal const val CREDIT_COIN = "203"

    fun callSlotmachineAbility(
        domainCode: String,
        abilityCode: String,
        subType: String,
        exParams: JSONObject
    ): MtopSender.Result {
        val sysVer = ElemeMtopUtil.getActiveProfile().alipayVer
        exParams.put("clientSource", 2)
        exParams.put("system", "Android")
        exParams.put("systemVersion", sysVer)
        val model = JSONObject().apply {
            put("domainCode", domainCode)
            put("abilityCode", abilityCode)
            put("subType", subType)
            put("exParams", exParams)
        }
        val data = JSONObject().put("models", JSONArray().put(model).toString())
        return sendCainiaoMtop(API_SLOTMACHINE, data.toString(), needWua = false, usePost = false)
    }

    fun callFinishExternalTask(session: ElemeGashaponTask.ChannelSession): MtopSender.Result {
        val data = JSONObject().apply {
            put("bizCode", BIZ_CODE)
            put("externalTaskToken", session.externalTaskToken)
            put("gameId", session.taskId)
            put("source", session.source)
            put("taskListId", session.taskListId)
        }
        return sendCainiaoMtop(API_FINISH_EXTERNAL, data.toString(), needWua = false, usePost = false)
    }

    /**
     * 查询扭蛋券（204）与金币（203）余额
     */
    fun queryCredits(session: ElemeGashaponTask.ChannelSession): Pair<Int, Int>? {
        val sysVer = ElemeMtopUtil.getActiveProfile().alipayVer
        val paramMap = JSONObject().apply {
            put("subChannelId", session.subChannelId)
            put("channel", session.source)
            put("clientSource", 2)
            put("system", "Android")
            put("systemVersion", sysVer)
        }
        val data = JSONObject().apply {
            put("inclusivePlaceIds", "[\"$PLACE_CREDITS\"]")
            put("pageId", session.pageId)
            put("paramMap", paramMap.toString())
        }
        val res = sendCainiaoMtop(API_LONGQUAN_RESOURCE, data.toString(), needWua = false, usePost = false)
        if (!res.ok) {
            Log.runtime(TAG, "查询扭蛋券余额失败: ${formatMtopError(res)}")
            return null
        }
        val contentArr = res.body()?.optJSONObject("result")
            ?.optJSONObject("placeContentMap")
            ?.optJSONObject(PLACE_CREDITS)
            ?.optJSONArray("contentList") ?: return null
        val creditsObj = contentArr.optJSONObject(0)?.optJSONObject("data") ?: return 0 to 0
        val tickets = creditsObj.optJSONObject(CREDIT_TICKET)?.optInt("userCredit", 0) ?: 0
        val coins = creditsObj.optJSONObject(CREDIT_COIN)?.optInt("userCredit", 0) ?: 0
        return tickets to coins
    }

    fun queryGashaponTaskList(session: ElemeGashaponTask.ChannelSession): JSONArray? {
        val sysVer = ElemeMtopUtil.getActiveProfile().alipayVer
        val (ua, umid) = resolveSecurityTokens()
        val paramMap = JSONObject().apply {
            put("subChannelId", session.subChannelId)
            put("channel", session.source)
            put("clientSource", 2)
            put("system", "Android")
            put("systemVersion", sysVer)
            put("sdkBizCode", BIZ_CODE)
            put("bizType", BIZ_CODE)
        }
        val data = JSONObject().apply {
            put("asac", ASAC_TASK_REWARD)
            put("inclusivePlaceIds", "[\"$PLACE_TASKS\"]")
            put("pageId", session.pageId)
            put("paramMap", paramMap.toString())
            if (ua.isNotEmpty()) put("ua", ua)
            put("umidToken", umid)
        }
        val res = sendCainiaoMtop(API_LONGQUAN_RESOURCE, data.toString(), needWua = true, usePost = true)
        if (!res.ok) {
            Log.other("饿了么", "$SUB_TAG ⚠️ 获取扭蛋任务列表失败: ${formatMtopError(res)}")
            return null
        }
        return res.body()?.optJSONObject("result")
            ?.optJSONObject("placeContentMap")
            ?.optJSONObject(PLACE_TASKS)
            ?.optJSONArray("contentList")
            ?.optJSONObject(0)
            ?.optJSONObject("data")
            ?.optJSONObject("value")
            ?.optJSONArray("taskItemList")
    }

    fun callFeedsRewardV2(session: ElemeGashaponTask.ChannelSession, uuid: String, step: Int): MtopSender.Result {
        val sysVer = ElemeMtopUtil.getActiveProfile().alipayVer
        val (ua, umid) = resolveSecurityTokens()
        val data = JSONObject().apply {
            put("asac", ASAC_TASK_REWARD)
            put("bizCode", BIZ_CODE)
            put("clientSource", 2)
            put("clientType", "ALIPAY")
            put("idempotentKey", "$uuid@0_1_${step}_0_32\$32\$\$${session.subChannelId}")
            put("stayTime", 0)
            put("system", "Android")
            put("systemVersion", sysVer)
            if (ua.isNotEmpty()) put("ua", ua)
            if (umid.isNotEmpty()) put("umidToken", umid)
            put("version", "")
        }
        return sendCainiaoMtop(API_FEEDS_REWARD, data.toString(), needWua = true, usePost = true)
    }

    fun callLottery(session: ElemeGashaponTask.ChannelSession): MtopSender.Result {
        val sysVer = ElemeMtopUtil.getActiveProfile().alipayVer
        val (ua, umid) = resolveSecurityTokens()
        val data = JSONObject().apply {
            put("asac", ASAC_LOTTERY)
            put("channel", session.source)
            put("clientSource", 2)
            put("subChannelId", session.subChannelId)
            put("system", "Android")
            put("systemVersion", sysVer)
            if (ua.isNotEmpty()) put("ua", ua)
            if (umid.isNotEmpty()) put("umidToken", umid)
        }
        return sendCainiaoMtop(API_LOTTERY, data.toString(), needWua = true, usePost = true)
    }

    private fun resolveSecurityTokens(): Pair<String, String> {
        val ua = MtopSender.getObservedDataUa().takeIf { !it.isNullOrEmpty() }
            ?: SecurityBodyHelper.getSecurityBodyData(8)?.takeIf { it.isNotEmpty() }
            ?: SecurityBodyHelper.getSecurityBodyData(4).orEmpty()
        val umid = MtopSender.getObservedDataUmid().takeIf { !it.isNullOrEmpty() }
            ?: SecurityBodyHelper.getUmidToken().orEmpty()
        return ua to umid
    }

    fun extractLotteryResultArray(res: MtopSender.Result): JSONArray? {
        val body = res.body() ?: return null
        return body.optJSONArray("result")
            ?: body.optJSONObject("data")?.optJSONArray("result")
    }

    fun extractInnerResultBoolean(res: MtopSender.Result): Boolean {
        val body = res.body() ?: return false
        if (body.optJSONObject("result")?.optBoolean("result") == true) return true
        return body.optBoolean("result", false)
    }

    fun sendCainiaoMtop(
        apiName: String,
        data: String,
        needWua: Boolean,
        usePost: Boolean
    ): MtopSender.Result {
        val primary = MtopSender.sendWithConfig(
            apiName,
            "1.0",
            data,
            needWua,
            null,
            MtopSender.SendConfig(usePost, true, false, "DEFAULT_AUTH")
        )
        if (primary.ok || (!primary.isAuthExpired() && !primary.isSecurityFail())) {
            return primary
        }
        // 部分账号/网关对 ecode 或 openAppkey 要求不同，按观测策略重试一次
        Log.runtime(TAG, "MTOP 重试($apiName): ${primary.brief()}")
        return MtopSender.sendWithConfig(
            apiName,
            "1.0",
            data,
            needWua,
            null,
            MtopSender.SendConfig(usePost, true, true, "")
        )
    }

    fun formatMtopError(res: MtopSender.Result): String {
        val codeMsg = listOf(res.retCode, res.retMsg).filter { it.isNotEmpty() }.joinToString("::")
        return codeMsg.ifEmpty { res.brief() }
    }
}
