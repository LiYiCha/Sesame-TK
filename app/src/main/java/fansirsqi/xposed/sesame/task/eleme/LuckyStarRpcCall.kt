package fansirsqi.xposed.sesame.task.eleme

import fansirsqi.xposed.sesame.hook.internal.LocationHelper
import fansirsqi.xposed.sesame.util.Log
import org.json.JSONObject

/**
 * 饿了么幸运星 RPC 调用封装
 * 统一复用 ElemeMtopUtil（支持 H5 MTOP 签名与请求协议）
 */
object LuckyStarRpcCall {
    private const val TAG = "LuckyStarRpcCall"
    const val API_QUERY_TASK = "mtop.ele.biz.growth.task.core.querytask"
    const val API_RECEIVE_PRIZE = "mtop.ele.biz.growth.task.core.receiveprize"
    const val API_HOMEPAGE = "mtop.alsc.interact.et.interact.center.homepage"
    const val API_CHECK_LOGIN = "mtop.alsc.user.session.ele.check.login"
    const val API_SUBSCRIBE_REMIND = "mtop.eleme.notify.subscribeRemindService.querySubscribeRemind"
    const val API_PAGEVIEW = "mtop.ele.biz.growth.task.event.pageview"
    const val API_TRIGGER = "mtop.ele.biz.growth.task.event.trigger"

    // 签到与打卡
    const val API_SIGNIN = "mtop.alsc.interact.playapp.signin.component.signinandreceive"
    // 幸运星独立签到接口（对齐 幸运星.py；koubei 接口仅属于天天免单 ETMD）
    const val API_RECORD_SIGNIN = "mtop.alsc.interact.playapp.signin.component.recordsignin"
    // 幸运星专用签到查询接口（homepage 的 signIn 组件常返回 SIGN_IN_QUERY_FAILED）
    const val API_SIGN_QUERY = "mtop.alsc.interact.playapp.signin.component.querysignin"

    // 夺宝/抽奖
    const val API_LOTTERY_DRAW = "mtop.alsc.interact.playapp.reward.lottery.draw"
    const val API_ORDERFREE_DRAW = "mtop.alsc.interact.et.orderfree.draw"

    // 兑换商城与资产
    /** 幸运星资产明细（今日收益统计），参数与 幸运星.py wallet() 一致 */
    const val API_PROPERTY_DETAIL = "mtop.koubei.interaction.center.common.querypropertydetail"
    const val API_MALL_LIST = "mtop.alsc.interact.playapp.reward.right.mallrecall"
    const val API_MALL_EXCHANGE = "mtop.alsc.interact.playapp.reward.right.exchange"

    // 前置营销弹窗与权益召回（对齐 tb.log 真实生命周期）
    const val API_CARD_DATA_RECALL = "mtop.alsc.card.cardDataRecallFacade"
    const val API_RIGHTS_PAGE_RECALL = "mtop.ele.rights.page.recall"

    // 商业化广告点击（对齐 tb2.log 真实生命周期）
    const val API_AD_ACTION = "mtop.o2o.ad.action.get"
    const val API_STORE_ENTER = "mtop.alsc.security.xteam.report.store.enter"
    const val API_PAGE_RECALL = "mtop.alsc.activity.recall.pagerecall"

    val DEFAULT_SHOPS = listOf("E17114852004455759851", "E10646771939934355446", "E5546719372226793034")

    // 趣味话题答题/猜价格（对齐 幸运星.py quiz_query/quiz_submit/quiz_award）
    const val API_QUIZ_QUERY = "mtop.alsc.interact.playapp.quiz.query"
    const val API_QUIZ_SUBMIT = "mtop.alsc.interact.playapp.quiz.submit"
    const val API_QUIZ_AWARD = "mtop.alsc.interact.playapp.quiz.award"

    // 天天免单 (ETMD) 专属 API 与常量（严格对齐 tb2.log 抓包）
    const val API_ETMD_HOMEPAGE = "mtop.alsc.interact.et.md.homepage"
    const val API_ETMD_SIGN_QUERY = "mtop.koubei.interactioncenter.sign.component.querysigninfo"
    const val API_ETMD_SIGN_RECORD = "mtop.koubei.interactioncenter.sign.component.recordsignin"
    const val API_ETMD_ICON_DRAW = "mtop.ele.growth.fission.client.etmd.et.icondraw"

    const val ETMD_COLLECTION_ID = "2602"
    const val ETMD_BIZ_SCENE = "ETMD"
    const val ETMD_CHANNEL_SCENE = "ETMD_CHANNEL"
    const val ETMD_VERSION = "1.10.29"
    const val ETMD_DEFAULT_UNION_PARAMS = "scene=bc3900efd5aa428f895605cdeabca7e8"

    const val ASAC_PRIZE = "alscadOjfleDPawx9zVoT0"
    const val ASAC_PAGEVIEW = "alscFS8BNTO6jivYS7XOAM"
    const val ASAC_TRIGGER = "2A21607NIIT1ND5C4YXJ6C"
    const val ASAC_SIGNIN = "alsc3Lhy681SA5TT4iLHgL3"
    const val ASAC_ETMD_SIGN = "alscTE55RJS59KBpKaL4kk"
    const val ASAC_ETMD_HOME_DRAW = "alsc6AD8Rni21gsqJ5rceg"
    const val ASAC_LOTTERY_DRAW = "alscdZLQXT9DEAlXvQQOLO"
    const val ASAC_ORDER_FREE_DRAW = "alscrX2P4rmvl0NhmQgr9x"
    const val ASAC_MALL_EXCHANGE = "alsc5KvbdX5mHl3sdv4guV"
    const val ASAC_QUIZ_AWARD = "alsc0Ue9L6Q0YtTZjC3Ovx"

    const val COLLECTION_ID = "3112"
    const val PAGE_VERSION = "1.4.2"
    private const val BIZ_SCENE = "interact_center"
    private const val SP_PAGE_ID = "26051124184460076"

    fun getCoordinates(): Pair<String, String> {
        val loc = LocationHelper.getLocation()
        val lat = loc?.optString("latitude")?.takeIf { it.isNotEmpty() } ?: "25.274027"
        val lng = loc?.optString("longitude")?.takeIf { it.isNotEmpty() } ?: "110.299078"
        return Pair(lat, lng)
    }

    /**
     * 查询任务列表（支持全量列表或单任务精准刷新，兼容幸运星 3112 与天天免单 2602）
     * @param missionId 若指定则仅刷新该任务状态
     */
    fun queryTaskList(
        cookie: String,
        missionId: Long? = null,
        collectionId: String = COLLECTION_ID,
        bizScene: String = if (collectionId == ETMD_COLLECTION_ID) ETMD_CHANNEL_SCENE else BIZ_SCENE
    ): JSONObject? {
        val (lat, lng) = getCoordinates()
        val locInfo = "[\"{\\\"lng\\\":\\\"$lng\\\",\\\"lat\\\":\\\"$lat\\\"}\"]"
        val data = JSONObject().apply {
            put("missionCollectionId", collectionId)
            put("bizScene", bizScene)
            if (bizScene == BIZ_SCENE) {
                put("launchChannels", "[]")
            }
            if (missionId != null && missionId > 0) {
                put("missionIds", "[$missionId]")
            }
            put("accountPlan", "HAVANA_COMMON")
            put("longitude", lng)
            put("latitude", lat)
            put("locationInfos", locInfo)
            if (bizScene == BIZ_SCENE) {
                put("spPageId", SP_PAGE_ID)
            }
            put("instance", "INNER")
        }
        return ElemeMtopUtil.send(API_QUERY_TASK, data.toString(), cookie, method = "GET")
    }

    /**
     * 获取任务当前处于已达成(FINISH)且待领奖(TODO)的所有阶段
     */
    fun getRewardStages(task: JSONObject): List<JSONObject> {
        val stages = task.optJSONArray("missionStageDTOS") ?: return emptyList()
        val list = mutableListOf<JSONObject>()
        for (i in 0 until stages.length()) {
            val st = stages.optJSONObject(i) ?: continue
            val sa = st.optJSONObject("sourceAction")
            val subtype = sa?.optString("actionSubtype").orEmpty()
            val subSubType = sa?.optString("actionSubSubType").orEmpty()
            val status = st.optString("status")
            val rewardStatus = st.optString("rewardStatus")
            if (status == "FINISH" && rewardStatus != "SUCCESS" && rewardStatus != "RECEIVED"
                && rewardStatus != "EXPIRED" && rewardStatus != "HAVERECEIVED"
                && st.optString("receiveStatus") != "HAVERECEIVED"
                && subtype != "NO_REWARD" && subSubType != "REWARD_SEND_AUTO" && subSubType != "NOTIFY_REACH_STAGE"
            ) {
                list.add(st)
            }
        }
        return list
    }

    /**
     * 判断任务是否存在可领奖阶段
     */
    fun getRewardStage(task: JSONObject): JSONObject? = getRewardStages(task).firstOrNull()

    /**
     * 判断任务是否已达成领奖条件（排除未完成却标记为 TORECEIVE 的初始态）
     */
    fun isTaskRewardable(task: JSONObject): Boolean {
        // 1. 如果存在阶段配置，必须有阶段处于 FINISH 且未领奖
        if (getRewardStages(task).isNotEmpty()) return true

        // 2. 如果无阶段配置或者是单节点任务
        val stages = task.optJSONArray("missionStageDTOS")
        if (stages == null || stages.length() == 0) {
            val status = task.optString("status")
            val rewardStatus = task.optString("rewardStatus")
            val receiveStatus = task.optString("receiveStatus")
            if (status == "FINISH" && rewardStatus != "SUCCESS" && rewardStatus != "RECEIVED" && rewardStatus != "HAVERECEIVED") {
                return true
            }
            if (rewardStatus == "WAITING_RECEIVE" || (status == "FINISH" && receiveStatus == "TORECEIVE")) {
                return true
            }
        }
        return false
    }

    /**
     * 智能领取任务奖励（严格对齐 tb2.log 真实参数与 Header asac）
     */
    fun receivePrize(
        cookie: String,
        task: JSONObject,
        targetStage: JSONObject? = null,
        bizScene: String = BIZ_SCENE
    ): ElemeMtopUtil.MtopResult {
        val missionDefId = task.optLong("missionDefId").takeIf { it > 0 } ?: task.optLong("id")
        val missionXId = task.optString("missionXId")
        val collectionId = task.optString("missionCollectionId").ifEmpty {
            task.optString("missionCollectId", COLLECTION_ID)
        }
        val instanceId = task.optString("instanceId")
        val stage = targetStage ?: getRewardStage(task)

        val (lat, lng) = getCoordinates()
        val locInfo = "[\"{\\\"lng\\\":\\\"$lng\\\",\\\"lat\\\":\\\"$lat\\\"}\"]"
        val count = if (stage != null && stage.has("stageCount")) {
            stage.optInt("stageCount")
        } else {
            task.optJSONObject("actionConfig")?.optJSONObject("actionValue")?.optInt("finalStageCount")?.takeIf { it > 0 } ?: 1
        }
        val data = JSONObject().apply {
            put("missionCollectionId", collectionId.toIntOrNull() ?: 3112)
            put("missionId", missionDefId)
            if (missionXId.isNotEmpty()) {
                put("missionXId", missionXId)
            }
            put("extInfo", "{\"triggerScene\":\"MISSION_LIST\"}")
            put("asac", ASAC_PRIZE)
            if (stage != null && stage.has("stageSum")) {
                put("sum", stage.opt("stageSum"))
            }
            put("count", count)
            if (instanceId.isNotEmpty()) {
                put("instanceId", instanceId)
            }
            put("bizScene", bizScene)
            put("accountPlan", "HAVANA_COMMON")
            put("longitude", lng)
            put("latitude", lat)
            put("locationInfos", locInfo)
            put("spPageId", SP_PAGE_ID)
            put("instance", "INNER")
        }
        val headers = mapOf("asac" to ASAC_PRIZE)
        return ElemeMtopUtil.execute(API_RECEIVE_PRIZE, data.toString(), cookie, method = "GET", version = "1.0", extraHeaders = headers)
    }

    /**
     * 浏览任务埋点上报（严格对齐 tb2.log 真实生命周期与 Header asac）
     */
    fun reportPageView(
        cookie: String,
        missionDefId: Long,
        pageSpm: String,
        viewTime: Int = 15,
        instanceId: String? = null,
        collectionId: String = COLLECTION_ID,
        bizScene: String = BIZ_SCENE
    ): ElemeMtopUtil.MtopResult {
        val (lat, lng) = getCoordinates()
        val locInfo = "[\"{\\\"lng\\\":\\\"$lng\\\",\\\"lat\\\":\\\"$lat\\\"}\"]"
        val data = JSONObject().apply {
            put("sync", true)
            put("collectionId", collectionId.toIntOrNull() ?: 3112)
            put("missionId", missionDefId)
            put("pageFrom", pageSpm.ifEmpty { "a2ogi.bx1500380" })
            put("actionCode", "PAGEVIEW")
            put("viewTime", viewTime.coerceAtLeast(1).toString())
            put("asac", ASAC_PAGEVIEW)
            put("bizScene", bizScene)
            put("accountPlan", "HAVANA_COMMON")
            put("longitude", lng)
            put("latitude", lat)
            put("locationInfos", locInfo)
            if (!instanceId.isNullOrEmpty()) {
                put("instanceId", instanceId)
            }
            put("spPageId", SP_PAGE_ID)
            put("instance", "INNER")
        }
        val headers = mapOf("asac" to ASAC_PAGEVIEW)
        return ElemeMtopUtil.execute(API_PAGEVIEW, data.toString(), cookie, method = "GET", version = "1.1", extraHeaders = headers)
    }

    /**
     * 活动落地页/H5模块召回（如“浏览外卖品质好店”、“点击3个店铺”主会场、安心权益等）
     * 严格遵循 tb2.log 真实生命周期：打开落地页向服务端登记页面访问与挂载任务
     */
    fun reportAlscPageRecall(
        cookie: String,
        pageUrl: String,
        missionDefId: Long? = null,
        collectionId: String = COLLECTION_ID,
        bizScene: String = BIZ_SCENE,
        asac: String = ASAC_PAGEVIEW
    ): ElemeMtopUtil.MtopResult {
        val (lat, lng) = getCoordinates()
        var path = pageUrl
        if (missionDefId != null && !path.contains("missionid=")) {
            val sep = if (path.contains("?")) "&" else "?"
            path = "$path${sep}missioncollectid=$collectionId&missionid=$missionDefId&bizscene=$bizScene&taskfrom=a2ogi.bx1500380&taskpageviewasac=$asac&preloadSite=eleme&miniAppFrom=elmc&longitude=$lng&latitude=$lat"
        }
        val locDto = JSONObject().apply {
            put("latitude", lat.toDoubleOrNull() ?: 25.274215)
            put("longitude", lng.toDoubleOrNull() ?: 110.299121)
            put("locationType", "realTime")
        }
        val data = JSONObject().apply {
            put("source", "ALSC_MOD")
            put("bizCode", "")
            put("pagePath", path)
            put("locationDTO", locDto.toString())
            put("pageScreenDTO", "{}")
        }
        return ElemeMtopUtil.execute(API_PAGE_RECALL, data.toString(), cookie, method = "GET", version = "1.0")
    }

    /**
     * THIRD 动作/点击任务事件推进（如“在页面内点击3个店铺”）
     */
    fun reportTrigger(
        cookie: String,
        missionDefId: Long,
        missionXId: String,
        bizScene: String = missionDefId.toString(),
        collectionId: String = COLLECTION_ID
    ): ElemeMtopUtil.MtopResult {
        val (lat, lng) = getCoordinates()
        val now = System.currentTimeMillis()
        val data = JSONObject().apply {
            put("latitude", lat)
            put("longitude", lng)
            put("riskScene", "duobao_external")
            put("bizScene", bizScene)
            put("eventType", "THIRD")
            put("eventSubType", "EVENT_FINISH")
            put("eventId", now)
            put("eventIdemPotent", now)
            put("eventTime", now)
            put("triggerType", "SYNC")
            // 对齐幸运星.py：collectionId 必须使用任务自身的 missionCollectionId，
            // 抽免单等非幸运星集合的任务固定传幸运星集合 ID 会因场景不匹配被服务端过滤
            put("collectionId", collectionId)
            put("missionId", missionDefId.toString())
            put("missionXId", missionXId)
        }
        val headers = mapOf("asac" to ASAC_TRIGGER)
        return ElemeMtopUtil.execute(API_TRIGGER, data.toString(), cookie, method = "GET", version = "1.1", extraHeaders = headers)
    }

    /**
     * 商业化广告/店铺点击上报（如“在页面内点击3个店铺”）
     * 对齐 tb2.log 真实调用链路：通过 mtop.o2o.ad.action.get 独立上报店铺点击行为
     */
    fun reportAdShopClick(
        cookie: String,
        shopId: String,
        o2iAction: String = "GY_TASK_44914003"
    ): ElemeMtopUtil.MtopResult {
        val (lat, lng) = getCoordinates()
        val now = System.currentTimeMillis()
        val randomSuffix = (1000..9999).random().toString() + (1000..9999).random().toString()
        val clickId = "O2O_A20_${randomSuffix.take(6)}$now"
        val pObj = JSONObject().apply {
            put("spmid", "a13.b_activity_m179203_8")
            put("visit_time", now)
            put("biz_unit", 3)
            put("shop_id", shopId)
            put("ct", now - (10..50).random())
            put("spm", "a13.b_activity_m179203_8.mod121408-1739948095277DPCDy.whole-card")
            put("o2i_action", o2iAction)
            put("latitude", lat.toDoubleOrNull() ?: 25.274215)
            put("longitude", lng.toDoubleOrNull() ?: 110.299121)
            put("ua", JSONObject())
            put("alsc_exsrc", "ES0000008947")
            put("gmkey", "CLK")
            put("alsc_clk_id", clickId)
            put("alsc_pvid", "a13.b_activity_m179203_8_${java.util.UUID.randomUUID()}_$now")
            put("typekey", "action")
            put("o2oclickid", clickId)
            put("advertiser_id", shopId)
            put("advertiser_type", 1)
            put("publish_object_id", shopId)
            put("publish_object_type", 2)
            put("is_shop", 1)
            put("is_goods", 0)
            put("is_coupon", 0)
            put("adVersion", "2.2.2-H5")
            put("is_ad", 0)
        }
        val data = JSONObject().apply {
            put("actionId", clickId)
            put("o2oclickid", clickId)
            put("p", pObj.toString())
        }
        return ElemeMtopUtil.execute(API_AD_ACTION, data.toString(), cookie, method = "GET", version = "1.0")
    }

    /**
     * 模拟进店安全打点（对齐 tb2.log 真实调用链路：店铺点击后进店上报）
     */
    fun reportStoreEnter(cookie: String, shopId: String): ElemeMtopUtil.MtopResult {
        val data = JSONObject().apply {
            put("shopId", shopId)
        }
        return ElemeMtopUtil.execute(API_STORE_ENTER, data.toString(), cookie, method = "POST", version = "1.0")
    }

    /**
     * 查询互动中心主页与星星余额
     */
    fun queryProperty(cookie: String): JSONObject? {
        val (lat, lng) = getCoordinates()
        val data = JSONObject().apply {
            put("bizScene", BIZ_SCENE)
            put("version", PAGE_VERSION)
            put("modules", "[\"property\"]")
            put("latitude", lat)
            put("longitude", lng)
            put("cityName", "")
            put("channel", "ES0021178012")
            put("spPageId", SP_PAGE_ID)
            put("instance", "INNER")
        }
        return ElemeMtopUtil.send(API_HOMEPAGE, data.toString(), cookie, method = "GET", version = "1.0")
    }

    /**
     * 会话状态校验（模拟页面进入第一步，对应 tb.log 第 56/72/988 行）
     */
    fun checkLogin(cookie: String): JSONObject? {
        val res = checkLoginResult(cookie)
        return if (res.isSuccess) res.data else null
    }

    /**
     * 会话状态校验（返回结构化 MtopResult）
     */
    fun checkLoginResult(cookie: String): ElemeMtopUtil.MtopResult {
        val data = JSONObject().apply {
            put("instance", "INNER")
        }
        return ElemeMtopUtil.execute(API_CHECK_LOGIN, data.toString(), cookie, method = "POST")
    }

    /**
     * 页面动效、气泡、弹窗任务组件加载（模拟页面渲染环境，对应 tb.log 第 1030 行）
     */
    fun initPageComponents(cookie: String): JSONObject? {
        val (lat, lng) = getCoordinates()
        val cpnCodes = "[\"PLAY_NOTICE_CPN\",\"INTERACT_RESOURCE_CPN\",\"MORE_MENU_CPN\",\"STAR_MSG_CONTENT_CPN\",\"PLAY_RESOURCE_CPN\",\"INTERACT_CENTER_SKIN_COMPONENT\",\"INTERACT_CENTER_BUBBLE\",\"INTERACT_CENTER_DRAW_BUBBLE\",\"INTERACT_CENTER_LOTTERY\",\"INTERACT_CENTER_CDP_CONFIG\",\"INTERACT_CENTER_MODAL_TASK\"]"
        val data = JSONObject().apply {
            put("bizScene", BIZ_SCENE)
            put("version", PAGE_VERSION)
            put("cpnCodes", cpnCodes)
            put("latitude", lat)
            put("longitude", lng)
            put("cityName", "")
            put("channel", "ES0021178012")
            put("instance", "INNER")
        }
        return ElemeMtopUtil.send(API_HOMEPAGE, data.toString(), cookie, method = "GET", version = "1.0")
    }

    /**
     * 从 querytask 响应中取出任务数组（各接口返回的键名不一致，按真实抓包顺序回退）。
     * 原本在 LuckyStarTask 与 FreeOrderTask 中各有一份逐字相同的副本，统一到此处。
     */
    @JvmStatic
    fun extractTaskArray(root: JSONObject?): org.json.JSONArray? {
        if (root == null) return null
        val data = root.optJSONObject("data") ?: root
        return data.optJSONArray("mlist")
            ?: data.optJSONArray("missionStageDTOList")
            ?: data.optJSONArray("missionList")
    }

    /**
     * 按 missionDefId 在任务数组中定位任务对象。
     */
    @JvmStatic
    fun findTask(root: JSONObject?, missionDefId: Long): JSONObject? {
        val array = extractTaskArray(root) ?: return null
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val defId = item.optLong("missionDefId").takeIf { it > 0 } ?: item.optLong("id")
            if (defId == missionDefId) return item
        }
        return null
    }

    /**
     * 任务展示标题：优先 pinnedTaskTitle，其次多个候选字段，最后退化为 missionDefId；
     * 标题中的 {current}/{total} 模板占位符用真实进度替换。
     */
    @JvmStatic
    fun taskTitle(task: JSONObject): String {
        val pinned = task.optJSONObject("ext")?.optJSONObject("extValue")
            ?.optJSONObject("pinnedTaskTitle")?.optString("value")
        var name = if (!pinned.isNullOrEmpty()) pinned else task.optString("missionName").ifEmpty {
            task.optString("showTitle").ifEmpty { task.optString("taskName") }
        }
        if (name.isEmpty()) name = task.optLong("missionDefId").toString()
        if (name.contains("{current}") || name.contains("{total}")) {
            val stageObj = task.optJSONObject("stage")
            val cur = stageObj?.optInt("count") ?: 0
            val total = stageObj?.optInt("targetCount")?.takeIf { it > 0 }
                ?: task.optJSONObject("actionConfig")?.optJSONObject("actionValue")
                    ?.optInt("finalStageCount")?.takeIf { it > 0 }
                ?: 0
            name = name.replace("{current}", cur.toString()).replace("{total}", total.toString())
        }
        return name
    }

    /**
     * 查询签到提醒与弹窗服务（模拟页面弹窗行为，兼容幸运星与天天免单，对齐 tb2.log Line 2268/2279）
     */
    fun querySubscribeRemind(
        cookie: String,
        sceneCode: String = "TaobaoFlashxyxqd",
        bizScene: String? = null,
        version: String? = null
    ): JSONObject? {
        val data = JSONObject().apply {
            if (!bizScene.isNullOrEmpty()) put("bizScene", bizScene)
            if (!version.isNullOrEmpty()) put("version", version)
            put("dimensionList", "[\"DEFAULT\"]")
            put("channel", "ALIPAY")
            put("sceneCode", sceneCode)
            if (bizScene == null) {
                put("spPageId", SP_PAGE_ID)
            }
            put("instance", "INNER")
        }
        return ElemeMtopUtil.send(API_SUBSCRIBE_REMIND, data.toString(), cookie, method = "GET")
    }

    /**
     * 前置营销弹窗与权益召回全链路（对齐 tb.log 第 107~140 行真实生命周期）
     */
    fun preflightMarketing(cookie: String) {
        val (lat, lng) = getCoordinates()

        // 1. 卡片营销数据召回（获取首页营销活动、弹窗 cardIds）
        try {
            val cardData = JSONObject().apply {
                put("cardIds", "[\"hPD1755590981175\",\"Dde1763974474769\",\"XHK1755590830057\",\"BFd1760926092920\",\"TzZ1755161222114\",\"pFH1765806298465\",\"yfp1766631235508\"]")
                put("bizSource", "alsc-activity")
                put("instance", "INNER")
            }
            ElemeMtopUtil.send(API_CARD_DATA_RECALL, cardData.toString(), cookie, method = "GET")
        } catch (_: Throwable) {}

        // 2. 页面权益召回 (rights.page.recall)
        try {
            val pageRecallData = JSONObject().apply {
                put("screenNum", "1")
                put("locationDTO", "{\"latitude\":\"$lat\",\"longitude\":\"$lng\"}")
                put("sceneCode", "ET_RIGHTS_CENTER")
                put("instance", "INNER")
            }
            val headers = mapOf("asac" to "alscYrvd9HqSzc56DHTYMB")
            ElemeMtopUtil.send(API_RIGHTS_PAGE_RECALL, pageRecallData.toString(), cookie, method = "POST", extraHeaders = headers)
        } catch (_: Throwable) {}
    }

    /**
     * 获取首页聚合完整数据（包括星星余额、签到配置、夺宝组件、下单抽奖等）
     */
    fun getHomepageData(cookie: String): JSONObject? {
        val (lat, lng) = getCoordinates()
        val cpnCodes = "[\"PLAY_NOTICE_CPN\",\"INTERACT_RESOURCE_CPN\",\"MORE_MENU_CPN\",\"STAR_MSG_CONTENT_CPN\",\"PLAY_RESOURCE_CPN\",\"INTERACT_CENTER_SKIN_COMPONENT\",\"INTERACT_CENTER_BUBBLE\",\"INTERACT_CENTER_DRAW_BUBBLE\",\"INTERACT_CENTER_LOTTERY\",\"INTERACT_CENTER_CDP_CONFIG\",\"INTERACT_CENTER_MODAL_TASK\"]"
        val data = JSONObject().apply {
            put("bizScene", BIZ_SCENE)
            put("version", PAGE_VERSION)
            put("modules", """["signIn","property","mdCard","orderFreeDraw","orderFreeMarquee","exchangeBarrage","exchangeV2"]""")
            put("cpnCodes", cpnCodes)
            put("latitude", lat)
            put("longitude", lng)
            put("cityName", "")
            put("channel", "ES0021178012")
            put("spPageId", SP_PAGE_ID)
            put("instance", "INNER")
        }
        // 首页聚合用于读取签到/抽奖配置：即使其他任务已命中风控，也要允许读取以完成签到/抽奖
        return ElemeMtopUtil.send(API_HOMEPAGE, data.toString(), cookie, method = "GET",
            version = "1.0", bypassRiskBlock = true)
    }

    /**
     * 幸运星打卡签到（严格对齐 幸运星.py signin 规范，支持 signinandreceive 与 recordsignin 智能降级）
     */
    fun queryLuckySignIn(cookie: String): JSONObject? {
        val (lat, lng) = getCoordinates()
        val data = JSONObject().apply {
            put("bizScene", BIZ_SCENE)
            put("latitude", lat)
            put("longitude", lng)
            put("instance", "INNER")
        }
        val headers = mapOf("asac" to ASAC_PAGEVIEW)
        return ElemeMtopUtil.send(API_SIGN_QUERY, data.toString(), cookie, method = "GET",
            version = "1.0", extraHeaders = headers, bypassRiskBlock = true)
    }

    fun signIn(
        cookie: String,
        copyId: String,
        strategy: String,
        actCode: String = "",
        sceneCode: String = "",
        prizeMark: String = "",
        signInDay: String = ""
    ): ElemeMtopUtil.MtopResult {
        val (lat, lng) = getCoordinates()
        // 严格按真机抓包构造：signinandreceive 需要 spPageId，recordsignin 不需要；
        // 两者都不发送 actCode/sceneCode/prizeMark/signInDay，否则会触发签到模式不匹配。
        fun buildData(api: String): String = JSONObject().apply {
            if (copyId.isNotEmpty()) put("copyId", copyId)
            if (actCode.isNotEmpty()) put("actCode", actCode)
            if (sceneCode.isNotEmpty()) put("sceneCode", sceneCode)
            if (prizeMark.isNotEmpty()) put("prizeMark", prizeMark)
            if (signInDay.isNotEmpty()) put("signInDay", signInDay)
            put("bizScene", BIZ_SCENE)
            put("latitude", lat)
            put("longitude", lng)
            if (api == API_SIGNIN) put("spPageId", SP_PAGE_ID)
            put("instance", "INNER")
        }.toString()

        val headers = mapOf("asac" to ASAC_SIGNIN)
        // 真机抓包：signinandreceive POST，recordsignin GET
        val order = if (strategy == "SIGNIN_AND_RECEIVE") {
            listOf(Triple(API_SIGNIN, "1.0", "POST"), Triple(API_RECORD_SIGNIN, "1.0", "GET"))
        } else {
            listOf(Triple(API_RECORD_SIGNIN, "1.0", "GET"), Triple(API_SIGNIN, "1.0", "POST"))
        }

        var primaryResult: ElemeMtopUtil.MtopResult? = null
        var lastResult = ElemeMtopUtil.MtopResult(isSuccess = false, isNotLogin = false, errorMsg = "未执行")
        for ((idx, item) in order.withIndex()) {
            val (api, ver, httpMethod) = item
            val requestData = buildData(api)
            Log.runtime(TAG, "[签到] $api v$ver $httpMethod data=$requestData")
            val res = ElemeMtopUtil.execute(api, requestData, cookie, method = httpMethod,
                version = ver, extraHeaders = headers)
            if (idx == 0) {
                primaryResult = res
            }
            lastResult = res
            if (res.isSuccess) {
                return res
            }
            val err = "${res.errorCode} ${res.errorMsg}"
            if (err.contains("已签到") || err.contains("REPEAT") || err.contains("ALREADY")) {
                return res
            }
            // 只有“接口不存在/签到模式不匹配”才值得尝试另一个接口；网络异常直接返回
            val canFallback = err.contains("API_NOT_FOUNDED") || err.contains("NOT_FOUNDED") ||
                    err.contains("REWARD_MODE") || err.contains("NOT_SIGNIN_AND_RECEIVE") || err.contains("不支持独立领奖") || err.contains("ILLEGAL_ARGUMENT")
            if (!canFallback) {
                return res
            }
        }
        // 兜底接口也失败时，优先返回主接口的真实失败原因
        if (primaryResult != null && !primaryResult.isSuccess) {
            return primaryResult
        }
        return lastResult
    }

    /**
     * 幸运星夺宝抽奖（对齐 幸运星.py draw_lottery 规范）
     */
    fun drawLottery(cookie: String, lotteryComponent: JSONObject): ElemeMtopUtil.MtopResult {
        val (lat, lng) = getCoordinates()
        val actId = lotteryComponent.optString("actId")
        val componentId = lotteryComponent.optString("componentId")
        // 对齐 幸运星.py draw_lottery：缺 actId 或 componentId 的组件不发起请求
        if (actId.isEmpty() || componentId.isEmpty()) {
            return ElemeMtopUtil.MtopResult(
                isSuccess = false, isNotLogin = false,
                errorCode = "INVALID_LOTTERY_COMPONENT",
                errorMsg = "抽奖组件缺少 actId/componentId，已跳过"
            )
        }
        val data = JSONObject().apply {
            put("actId", actId)
            put("componentId", componentId)
            put("bizScene", "INTERACT_CENTER_LOT")
            put("bizCode", "INTERACT_CENTER_LOT")
            put("longitude", lng)
            put("latitude", lat)
            put("extParams", "{\"desc\":\"幸运福利\"}")
        }
        val headers = mapOf("asac" to ASAC_LOTTERY_DRAW)
        // 真机抓包为 POST，GET 会被网关按无效请求处理
        return ElemeMtopUtil.execute(API_LOTTERY_DRAW, data.toString(), cookie, method = "POST",
            extraHeaders = headers, bypassRiskBlock = true)
    }

    /**
     * 下单免单抽奖（对齐 幸运星.py orderfree_draw 规范）
     */
    fun drawOrderFree(cookie: String, orderFreeData: JSONObject?): ElemeMtopUtil.MtopResult {
        val (lat, lng) = getCoordinates()
        val dataObj = orderFreeData?.optJSONObject("data")
        val cityId = dataObj?.optJSONObject("extInfo")?.optString("cityId").orEmpty()
        val data = JSONObject().apply {
            // 对齐 幸运星.py：payload 携带 _kj() 展开的 version 页面版本号
            put("version", PAGE_VERSION)
            put("bizScene", "order_free_draw")
            put("longitude", lng)
            put("latitude", lat)
            if (cityId.isNotEmpty()) {
                put("cityId", cityId)
            }
        }
        val headers = mapOf("asac" to ASAC_ORDER_FREE_DRAW)
        // 与 幸运星.py 一致：mtop 抽奖类请求使用 POST
        return ElemeMtopUtil.execute(API_ORDERFREE_DRAW, data.toString(), cookie, method = "POST",
            extraHeaders = headers, bypassRiskBlock = true)
    }

    /**
     * 查询幸运星资产明细（严格对齐 幸运星.py wallet() 的 property_detail 调用）。
     *
     * 该接口虽未出现在 tb.log 抓包中（抓包期间未打开明细页），但 py 实跑日志
     * 明确返回「资产:今日 +728」，证明接口真实可用，用于统计当日 GRANT 类收益。
     */
    @JvmStatic
    fun queryPropertyDetail(cookie: String, pageNo: Int = 1, pageSize: Int = 20): JSONObject? {
        val (lat, lng) = getCoordinates()
        val data = JSONObject().apply {
            put("bizScene", BIZ_SCENE)
            put("version", PAGE_VERSION)
            put("latitude", lat)
            put("longitude", lng)
            put("convertType", "INTERACT_CENTER")
            put("pageNo", pageNo)
            put("pageSize", pageSize)
        }
        return ElemeMtopUtil.send(API_PROPERTY_DETAIL, data.toString(), cookie, method = "GET", version = "1.0")
    }

    /**
     * 查询兑换商城列表（参数对齐 tb.log 抓包的 mallrecall 真实请求：
     * bizScene、version、propertyBizType=STAR、tabType=RECOMMEND、pageNo、pageSize、经纬度、spPageId、instance=INNER）
     */
    @JvmStatic
    fun queryMallList(cookie: String): JSONObject? {
        val (lat, lng) = getCoordinates()
        val data = JSONObject().apply {
            put("bizScene", BIZ_SCENE)
            put("version", PAGE_VERSION)
            put("propertyBizType", "STAR")
            put("tabType", "RECOMMEND")
            put("pageNo", 1)
            put("pageSize", 10)
            put("latitude", lat)
            put("longitude", lng)
            put("spPageId", SP_PAGE_ID)
            put("instance", "INNER")
        }
        return ElemeMtopUtil.send(API_MALL_LIST, data.toString(), cookie, method = "GET")
    }

    /**
     * 发起幸运星兑换商城商品兑换（严格对齐 幸运星.py mall_exchange 的入参集合）。
     *
     * 说明：该接口在 tb.log 抓包中未出现（抓包期间未发生兑换），实跑脚本也因星数不足未真正提交过，
     * 因此入参以 幸运星.py 为准，不额外附加 spPageId/instance，避免引入未经验证的字段。
     */
    fun mallExchange(
        cookie: String,
        actId: String,
        exchangeCollectionId: String,
        exchangeId: String,
        actCode: String
    ): ElemeMtopUtil.MtopResult {
        val (lat, lng) = getCoordinates()
        val data = JSONObject().apply {
            put("bizScene", BIZ_SCENE)
            put("version", PAGE_VERSION)
            put("latitude", lat)
            put("longitude", lng)
            if (actId.isNotEmpty()) put("actId", actId)
            if (exchangeCollectionId.isNotEmpty()) put("exchangeCollectionId", exchangeCollectionId)
            if (exchangeId.isNotEmpty()) put("exchangeId", exchangeId)
            if (actCode.isNotEmpty()) put("actCode", actCode)
            put("propertyBizType", "STAR")
        }
        val headers = mapOf("asac" to ASAC_MALL_EXCHANGE)
        return ElemeMtopUtil.execute(API_MALL_EXCHANGE, data.toString(), cookie, method = "GET", version = "1.0", extraHeaders = headers)
    }

    /**
     * 趣味话题答题/猜价格取题（对齐 幸运星.py quiz.query 规范）
     * @param actId 答题活动 ID（从任务 actionValue 或页面 URL 提取）
     * @param bizSceneSource 业务场景来源，默认 INTERACT_CENTER
     * @return 响应 data（含 copyId、questionDTO/questionList、answeredCount 等），失败返回 null
     */
    fun quizQuery(cookie: String, actId: String, bizSceneSource: String = "INTERACT_CENTER"): JSONObject? {
        val (lat, lng) = getCoordinates()
        val data = JSONObject().apply {
            put("actId", actId)
            put("bizScene", bizSceneSource)
            put("source", bizSceneSource)
            put("latitude", lat)
            put("longitude", lng)
        }
        return ElemeMtopUtil.send(API_QUIZ_QUERY, data.toString(), cookie, method = "GET", version = "1.0")
    }

    /**
     * 趣味话题答题/猜价格提交答案（对齐 幸运星.py quiz.submit 规范）
     * @param questionId 题目 ID（questionDTO.questionId）
     * @param optionId 选项 ID（optionList 第一个选项，服务端不校验对错只计次）
     */
    fun quizSubmit(
        cookie: String,
        actId: String,
        copyId: String,
        questionId: Any,
        optionId: Any,
        bizSceneSource: String = "INTERACT_CENTER"
    ): ElemeMtopUtil.MtopResult {
        val (lat, lng) = getCoordinates()
        val data = JSONObject().apply {
            put("actId", actId)
            put("bizScene", bizSceneSource)
            put("source", bizSceneSource)
            put("copyId", copyId)
            put("questionId", questionId)
            put("optionId", optionId)
            put("latitude", lat)
            put("longitude", lng)
        }
        return ElemeMtopUtil.execute(API_QUIZ_SUBMIT, data.toString(), cookie, method = "GET", version = "1.0")
    }

    /**
     * 趣味话题答题/猜价格领奖（对齐 幸运星.py quiz.award 规范）
     */
    fun quizAward(
        cookie: String,
        actId: String,
        copyId: String,
        bizSceneSource: String = "INTERACT_CENTER"
    ): ElemeMtopUtil.MtopResult {
        val (lat, lng) = getCoordinates()
        val data = JSONObject().apply {
            put("actId", actId)
            put("bizScene", bizSceneSource)
            put("source", bizSceneSource)
            put("copyId", copyId)
            put("latitude", lat)
            put("longitude", lng)
        }
        val headers = mapOf("asac" to ASAC_QUIZ_AWARD)
        return ElemeMtopUtil.execute(API_QUIZ_AWARD, data.toString(), cookie, method = "GET", version = "1.0", extraHeaders = headers)
    }

    /**
     * 查询天天免单 (ETMD) 首页配置与主会场数据（对齐 tb2.log 真实生命周期）
     * @param modules 传 ["mainPage"] 时拉取主会场抽奖卡片与机会数；传 null 时拉取初始外显与组件配置
     */
    fun queryEtmdHomepage(
        cookie: String,
        modules: String? = null,
        unionParams: String = ETMD_DEFAULT_UNION_PARAMS
    ): JSONObject? {
        val (lat, lng) = getCoordinates()
        val data = JSONObject().apply {
            put("bizScene", ETMD_BIZ_SCENE)
            put("version", ETMD_VERSION)
            if (!modules.isNullOrEmpty()) {
                put("modules", modules)
                put("unionParams", unionParams)
            } else {
                put("cpnCodes", "[\"PLAY_NOTICE_CPN\",\"PLAY_RESOURCE_CPN\",\"ETMD_MOOD_CONFIG_CPN\",\"ETMD_PENDING_CARD_COMPONENT\"]")
            }
            put("latitude", lat)
            put("longitude", lng)
            put("instance", "INNER")
        }
        val headers = mapOf("asac" to ASAC_ETMD_HOME_DRAW)
        return ElemeMtopUtil.send(API_ETMD_HOMEPAGE, data.toString(), cookie, method = "GET",
            version = "1.0", extraHeaders = headers, bypassRiskBlock = true)
    }

    /**
     * 查询天天免单签到组件信息（对齐 tb2.log Line 2271, 2283）
     * 用于提取 copyId 与今日是否已打卡
     */
    fun queryEtmdSignInfo(cookie: String): JSONObject? {
        val (lat, lng) = getCoordinates()
        val data = JSONObject().apply {
            put("bizScene", ETMD_BIZ_SCENE)
            put("latitude", lat)
            put("longitude", lng)
            put("instance", "INNER")
        }
        val headers = mapOf("asac" to ASAC_ETMD_SIGN)
        return ElemeMtopUtil.send(API_ETMD_SIGN_QUERY, data.toString(), cookie, method = "GET",
            version = "1.0", extraHeaders = headers, bypassRiskBlock = true)
    }

    /**
     * 天天免单打卡签到（对齐 tb2.log Line 2312, 2317）
     * 连续签到直接发放免单抽奖机会 (stageReward.prizeType = MD_CHANCE)
     */
    fun recordEtmdSignIn(cookie: String, copyId: String): ElemeMtopUtil.MtopResult {
        val (lat, lng) = getCoordinates()
        val data = JSONObject().apply {
            put("copyId", copyId)
            put("bizScene", ETMD_BIZ_SCENE)
            put("latitude", lat)
            put("longitude", lng)
            put("instance", "INNER")
        }
        val headers = mapOf("asac" to ASAC_ETMD_SIGN)
        return ElemeMtopUtil.execute(API_ETMD_SIGN_RECORD, data.toString(), cookie, method = "GET",
            version = "1.1", extraHeaders = headers, bypassRiskBlock = true)
    }

    /**
     * 天天免单抽奖/开奖（对齐 tb2.log Line 2359, 2364, 2385, 2391）
     * 消耗免单抽奖机会，获取免单/奶茶/大额优惠券
     */
    fun drawEtmdIcon(
        cookie: String,
        unionParams: String = ETMD_DEFAULT_UNION_PARAMS,
        token: String = ""
    ): ElemeMtopUtil.MtopResult {
        val (lat, lng) = getCoordinates()
        val actualToken = token.ifEmpty { ElemeAuth.getAppToken() }
            .ifEmpty { "" }
        val data = JSONObject().apply {
            put("bizScene", ETMD_BIZ_SCENE)
            put("version", ETMD_VERSION)
            put("unionParams", unionParams)
            put("latitude", lat)
            put("longitude", lng)
            put("cityId", 126)
            put("districtId", 0)
            put("provinceId", 0)
            put("token", actualToken)
            put("instance", "INNER")
        }
        // 真机抓包：免单开奖 icondraw 使用 POST；有次数就抽，不受其他任务风控阻断
        val headers = mapOf("asac" to ASAC_ETMD_HOME_DRAW)
        return ElemeMtopUtil.execute(API_ETMD_ICON_DRAW, data.toString(), cookie, method = "POST",
            version = "1.0", extraHeaders = headers, bypassRiskBlock = true)
    }

    data class TaskSceneResult(
        val totalTasks: Int,
        val actedCount: Int,
        val claimedCount: Int,
        val rewardTotal: Int,
        val blockedCount: Int,
        val limit405: Boolean
    )

    /**
     * 通用任务引擎（1:1 对齐 shangou_daily.js runTaskScene）：
     * 1) querytask 拉全量列表 -> 2) 第一轮仅做 PAGEVIEW / THIRD 打点触发
     * 3) 等待 2.5s 后重查 querytask -> 4) 第二轮统一按 stageState 领奖（含 FAIL 补领）
     */
    fun runTaskScene(
        cookie: String,
        bizScene: String,
        collectionId: String,
        label: String,
        rewardUnit: String
    ): TaskSceneResult {
        val firstResp = queryTaskList(cookie, collectionId = collectionId, bizScene = bizScene)
        if (firstResp == null) {
            val err = ElemeMtopUtil.lastError ?: "任务列表请求失败"
            Log.other("饿了么", "$label ❌ 获取任务列表失败: $err")
            return TaskSceneResult(0, 0, 0, 0, 0, false)
        }

        val list = extractTaskArray(firstResp)
        if (list == null || list.length() == 0) {
            Log.other("饿了么", "$label ℹ️ 当前无可执行的任务")
            return TaskSceneResult(0, 0, 0, 0, 0, false)
        }

        val riskTasks: Set<String> = ElemeTask.getElemeRiskTasks().value ?: emptySet()
        var actedCount = 0
        var claimedCount = 0
        var rewardTotal = 0
        var blockedCount = 0
        var skipped405 = 0
        var limit405 = false
        val actedTriggerInfo = mutableMapOf<Long, Pair<String, String>>()

        // 第一轮：仅做打点 / 触发
        for (i in 0 until list.length()) {
            val task = list.optJSONObject(i) ?: continue
            val missionDefId = task.optLong("missionDefId").takeIf { it > 0 } ?: task.optLong("id")
            if (missionDefId <= 0) continue

            val title = taskTitle(task)
            if (title.contains("累计")) {
                continue
            }
            val topStatus = task.optString("status")
            val receiveStatus = task.optString("receiveStatus")
            val rewardStatus = task.optString("rewardStatus")
            val hasOpenStage = hasIncompleteStage(task)
            if (rewardStatus == "SUCCESS" || rewardStatus == "RECEIVED" ||
                ((topStatus == "FINISH" || topStatus == "FINISHED" || receiveStatus == "HAVERECEIVED") && !hasOpenStage)
            ) {
                continue
            }
            if (isTaskRewardable(task) && !ElemeGashaponTask.isShlqExternalTask(task)) {
                continue
            }

            val actionConfig = task.optJSONObject("actionConfig")
            val actionType = actionConfig?.optString("actionType").orEmpty().uppercase()
            if (actionType == "ORDER" || actionType == "P2P") {
                continue
            }

            if (riskTasks.contains(missionDefId.toString()) ||
                fansirsqi.xposed.sesame.util.TaskBlacklist.isTaskInBlacklist(title) ||
                fansirsqi.xposed.sesame.util.TaskBlacklist.isTaskInBlacklist(missionDefId.toString())
            ) {
                continue
            }

            val actionValue = actionConfig?.optJSONObject("actionValue")
            val taskCollectionId = task.optString("missionCollectionId")
                .ifEmpty { task.optString("missionCollectId") }
                .ifEmpty { collectionId }

            if (actionType == "PAGEVIEW") {
                val pageSpm = actionValue?.optString("pageSpm").orEmpty()
                val stageTime = actionValue?.optInt("pageStageTime")?.takeIf { it > 0 } ?: 15
                val r = reportPageView(
                    cookie = cookie,
                    missionDefId = missionDefId,
                    pageSpm = pageSpm,
                    viewTime = stageTime,
                    instanceId = task.optString("instanceId").takeIf { it.isNotEmpty() },
                    collectionId = taskCollectionId,
                    bizScene = bizScene
                )
                if (r.isSuccess) {
                    actedCount++
                    actedTriggerInfo[missionDefId] = title to (r.rawJson?.toString() ?: "")
                    Log.other("饿了么", "$label · 打点 $title")
                } else if (r.errorCode == "405" || r.errorMsg.contains("405") || r.errorMsg.contains("行为受限")) {
                    limit405 = true
                    skipped405++
                    Log.other("饿了么", "$label · 打点限流($skipped405/20) $title: ${r.errorCode}::${r.errorMsg}")
                    if (skipped405 >= 20) {
                        Log.other("饿了么", "$label ⛔ 打点被限流 20 次，本轮停止打点")
                        break
                    }
                } else {
                    Log.other("饿了么", "$label · 打点失败 $title: ${r.errorCode}::${r.errorMsg}")
                    if (Regex("FAIL_BIZ_USER_RISK|RISK_USER|USER_RISK", RegexOption.IGNORE_CASE)
                            .containsMatchIn("${r.errorCode} ${r.errorMsg}")
                    ) {
                        skipped405++
                    }
                }
                fansirsqi.xposed.sesame.util.ThreadUtil.sleep(fansirsqi.xposed.sesame.util.RandomUtil.nextGaussianLong(3000, 5000))
                continue
            }

            if (actionType == "THIRD") {
                val scenceCode = actionValue?.optString("scenceCode").orEmpty()
                if (scenceCode == "inter_change" && ElemeGashaponTask.isShlqExternalTask(task)) {
                    val shlqRes = ElemeGashaponTask.completeShlqExternalStages(cookie, task, bizScene, label)
                    actedCount += shlqRes.actedCount
                    claimedCount += shlqRes.claimedCount
                    rewardTotal += shlqRes.rewardTotal
                    blockedCount += shlqRes.blockedCount
                    continue
                }
                val finalStage = actionValue?.optInt("finalStageCount")?.takeIf { it > 0 } ?: 1
                var curBizScene = missionDefId.toString()
                val missionXId = task.optString("missionXId")
                var done = false
                var step = 0
                var lastTriggerRaw = ""
                while (step < finalStage) {
                    val r = reportTrigger(
                        cookie = cookie,
                        missionDefId = missionDefId,
                        missionXId = missionXId,
                        bizScene = curBizScene,
                        collectionId = taskCollectionId
                    )
                    lastTriggerRaw = r.rawJson?.toString() ?: ""
                    val innerSuccess = r.data?.opt("success") != false &&
                        r.data?.optJSONObject("data")?.opt("success") != false
                    if (!r.isSuccess || !innerSuccess) {
                        val is417 = r.errorCode == "417" || r.errorMsg.contains("417")
                        if (is417 && scenceCode.isNotEmpty() && curBizScene != scenceCode) {
                            curBizScene = scenceCode
                            fansirsqi.xposed.sesame.util.ThreadUtil.sleep(2000)
                            continue
                        }
                        val errDetail = if (!r.isSuccess) "${r.errorCode}::${r.errorMsg}" else lastTriggerRaw.take(240)
                        Log.other("饿了么", "$label · 互动失败 $title: $errDetail")
                        break
                    }
                    done = true
                    step++
                    fansirsqi.xposed.sesame.util.ThreadUtil.sleep(fansirsqi.xposed.sesame.util.RandomUtil.nextGaussianLong(2200, 3500))
                }
                if (done) {
                    actedCount++
                    actedTriggerInfo[missionDefId] = title to lastTriggerRaw
                    Log.other("饿了么", "$label · 打点 $title（互动）")
                }
            }
        }

        // 等待服务端异步落库后重查
        fansirsqi.xposed.sesame.util.ThreadUtil.sleep(2500)

        val secondResp = queryTaskList(cookie, collectionId = collectionId, bizScene = bizScene)
        val freshList = extractTaskArray(secondResp) ?: list

        // 第二轮：统一按 stageState 领奖（含 FAIL 补领）
        for (i in 0 until freshList.length()) {
            val task = freshList.optJSONObject(i) ?: continue
            val missionDefId = task.optLong("missionDefId").takeIf { it > 0 } ?: task.optLong("id")
            if (missionDefId <= 0) continue

            val actionConfig = task.optJSONObject("actionConfig")
            val actionType = actionConfig?.optString("actionType").orEmpty().uppercase()
            if (actionType == "ORDER" || actionType == "P2P") continue

            val title = taskTitle(task)
            if (riskTasks.contains(missionDefId.toString()) ||
                fansirsqi.xposed.sesame.util.TaskBlacklist.isTaskInBlacklist(title) ||
                fansirsqi.xposed.sesame.util.TaskBlacklist.isTaskInBlacklist(missionDefId.toString())
            ) {
                continue
            }

            val stages = getRewardStages(task)
            val targets: List<JSONObject?> = if (stages.isNotEmpty()) {
                stages
            } else if (isTaskRewardable(task)) {
                listOf(null)
            } else {
                emptyList()
            }
            if (targets.isEmpty()) {
                val acted = actedTriggerInfo[missionDefId]
                val freshStatus = task.optString("status")
                if (acted != null && freshStatus != "FINISH" && freshStatus != "FINISHED") {
                    val scenceCode = actionConfig?.optJSONObject("actionValue")?.optString("scenceCode").orEmpty()
                    val reason = if (scenceCode == "inter_change") {
                        "属外部联动任务(inter_change)，单靠接口触发未推进进度"
                    } else {
                        "重查仍未达成领奖条件"
                    }
                    Log.other("饿了么", "$label ⚠️ 未领奖 $title: $reason")
                    Log.runtime("饿了么", "$label [未达成细节] $title triggerResp=${acted.second.take(300)}")
                }
                continue
            }

            for (stage in targets) {
                val r = receivePrize(cookie, task, stage, bizScene)
                if (r.isSuccess) {
                    claimedCount++
                    var gain = 0
                    val rewardsArr = stage?.optJSONArray("rewards")
                    if (rewardsArr != null) {
                        for (j in 0 until rewardsArr.length()) {
                            val rw = rewardsArr.optJSONObject(j) ?: continue
                            val v = rw.optDouble("value", 0.0).toInt()
                            if (v > 0) gain += v
                        }
                    }
                    if (gain == 0) gain = 1
                    rewardTotal += gain
                    val gainLabel = if (rewardUnit == "抽奖机会" || rewardUnit == "免单卡") "抽奖机会 ×$gain" else "+$gain $rewardUnit"
                    Log.other("饿了么", "$label · 领奖 $title $gainLabel")
                } else {
                    val rawStr = "${r.errorCode} ${r.errorMsg} ${r.rawJson?.toString().orEmpty()}"
                    val isAlreadyClaimed = rawStr.contains("RECEIVE_MISSION_REWARD_TARGET_HAD_RECEIVE_ERROR") ||
                        rawStr.contains("已全部领奖")
                    val isRisk = Regex("FAIL_BIZ_USER_RISK|RISK_USER|USER_RISK|NO_DECISION_ITEM|风控用户", RegexOption.IGNORE_CASE)
                        .containsMatchIn(rawStr)
                    if (isAlreadyClaimed) {
                        Log.runtime("饿了么", "$label ℹ️ 奖励已全部领取 $title: ${r.errorCode}::${r.errorMsg}")
                    } else if (isRisk) {
                        blockedCount++
                        Log.other("饿了么", "$label 🛡️ 领奖被拦 $title: ${r.errorCode}::${r.errorMsg}（继续尝试下一项）")
                    } else {
                        Log.other("饿了么", "$label ❌ 领奖失败 $title: ${r.errorCode}::${r.errorMsg}")
                        if (fansirsqi.xposed.sesame.entity.ElemeRiskTaskEntity.isTaskClosedError(r.errorCode, r.errorMsg)) {
                            fansirsqi.xposed.sesame.entity.ElemeRiskTaskEntity.recordRiskTask(
                                missionDefId.toString(), title, "任务已关闭或阶段无法达成"
                            )
                        }
                    }
                }
                fansirsqi.xposed.sesame.util.ThreadUtil.sleep(fansirsqi.xposed.sesame.util.RandomUtil.nextGaussianLong(2200, 3100))
            }
        }

        return TaskSceneResult(list.length(), actedCount, claimedCount, rewardTotal, blockedCount, limit405)
    }

    private fun hasIncompleteStage(task: JSONObject): Boolean {
        val stages = task.optJSONArray("missionStageDTOS") ?: return false
        for (i in 0 until stages.length()) {
            val st = stages.optJSONObject(i) ?: continue
            val status = st.optString("status")
            val rewardStatus = st.optString("rewardStatus")
            if (status == "RUNNING" || rewardStatus == "TODO" || rewardStatus == "WAITING_RECEIVE") {
                return true
            }
        }
        return false
    }
}
