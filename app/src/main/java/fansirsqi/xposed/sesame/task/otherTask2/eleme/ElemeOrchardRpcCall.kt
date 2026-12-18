package fansirsqi.xposed.sesame.task.otherTask2.eleme

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 饿了么果园（KB_ORCHARD / ORCHARD）MTOP 接口封装。
 * 所有 API 路径、入参与字段均对齐 zfb果园.log 真机抓包。
 */
object ElemeOrchardRpcCall {
    const val API_INDEX_BATCH_QUERY = "mtop.alsc.playgame.orchard.index.batch.query"
    const val API_BASE_INFO_QUERY = "mtop.alsc.playgame.orchard.base.info.query"
    const val API_SIGN_QUERY = "mtop.koubei.interactioncenter.orchard.sign.querySignInfo"
    const val API_SIGN_RECEIVE = "mtop.koubei.interactioncenter.orchard.sign.receiveSignInAward"
    const val API_FUTURE_WATER_QUERY = "mtop.ele.playgame.orchard.futurewater.query"
    const val API_FUTURE_WATER_RECEIVE = "mtop.ele.playgame.orchard.futurewater.receive"
    const val API_USE_PROP = "mtop.alsc.playgame.orchard.roleOperate.useProp"
    const val API_PROCESS_REWARD_RECEIVE = "mtop.koubei.interactioncenter.orchard.processreward.receive"
    const val API_POP_TASK_QUERY = "mtop.alsc.playgame.orchard.pop.window.task.query"

    // 浇水 PK 与好友接口（保留备用，不在自动任务中调用）
    const val API_WATER_PK_JOIN = "mtop.koubei.interactioncenter.orchard.addwaterpk.join"
    const val API_WATER_PK_QUERY = "mtop.koubei.interactioncenter.orchard.addwaterpk.query"
    const val API_FRIEND_LIST = "mtop.koubei.interactioncenter.orchard.friend.list"
    const val API_FRIEND_SHARE_ID = "mtop.koubei.interactioncenter.orchard.friend.shareid"

    const val BIZ_SCENE_KB_ORCHARD = "KB_ORCHARD"
    const val BIZ_SCENE_ORCHARD = "ORCHARD"
    const val BIZ_SCENE_SIGNIN = "orchard_signin"
    const val COLLECTION_ID_ORCHARD = "178"
    const val ASAC_ORCHARD_PAGEVIEW = "2A20B11WIAXCI9QYYXRIR0"
    const val PAGE_FROM_ORCHARD = "a13.b200581"
    const val DEFAULT_ACT_ID = "20200629151859103125248022"
    const val DEFAULT_COLLECTION_ID = "20210812150109893985929183"
    const val PROP_TEMPLATE_WATER = "462"
    private const val BLOCK_CODE_MAIN = "603040_6723057310"
    private const val ORCHARD_VERSION = "20261202"

    private fun latLng(): Pair<String, String> =
        LuckyStarRpcCall.getCoordinates()

    fun queryIndexBatch(cookie: String): ElemeMtopUtil.MtopResult {
        val (lat, lng) = latLng()
        val blockList = JSONArray().put(JSONObject().apply {
            put("blockCode", BLOCK_CODE_MAIN)
            put("status", "PUBLISH")
            put("tagCallWay", "SYNC")
            put("useRequestBlockTags", false)
        })
        val extData = JSONObject().apply {
            put("orchardEntrance", "chinfo=#alscexsrc=#scene=H5#task=")
            put("ORCHARD_ELE_MARK", BIZ_SCENE_KB_ORCHARD)
            put("orchardVersion", ORCHARD_VERSION)
        }
        val locArr = JSONArray().put(JSONObject().apply {
            put("latitude", lat)
            put("longitude", lng)
            put("lat", lat)
            put("lng", lng)
        })
        val data = JSONObject().apply {
            put("bizCode", "main")
            put("blockRequestList", blockList.toString())
            put("extData", extData.toString())
            put("locationInfos", locArr.toString())
            put("source", BIZ_SCENE_KB_ORCHARD)
        }
        return ElemeMtopUtil.execute(API_INDEX_BATCH_QUERY, data.toString(), cookie, method = "POST")
    }

    fun queryBaseInfo(cookie: String): ElemeMtopUtil.MtopResult {
        val data = JSONObject().apply {
            put("bizScene", BIZ_SCENE_KB_ORCHARD)
        }
        return ElemeMtopUtil.execute(API_BASE_INFO_QUERY, data.toString(), cookie, method = "GET")
    }

    fun querySignInfo(cookie: String): ElemeMtopUtil.MtopResult {
        val (lat, lng) = latLng()
        val data = JSONObject().apply {
            put("bizScene", BIZ_SCENE_SIGNIN)
            put("latitude", lat)
            put("longitude", lng)
        }
        return ElemeMtopUtil.execute(API_SIGN_QUERY, data.toString(), cookie, method = "GET")
    }

    fun receiveSignInAward(
        cookie: String,
        prizeNumId: String,
        signInDate: String = SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(Date())
    ): ElemeMtopUtil.MtopResult {
        val (lat, lng) = latLng()
        val extInfo = JSONObject().apply {
            put("prizeNumId", prizeNumId)
        }
        val data = JSONObject().apply {
            put("bizScene", BIZ_SCENE_SIGNIN)
            put("extInfo", extInfo.toString())
            put("latitude", lat)
            put("longitude", lng)
            put("signInDate", signInDate)
        }
        return ElemeMtopUtil.execute(API_SIGN_RECEIVE, data.toString(), cookie, method = "POST", version = "1.1")
    }

    fun queryFutureWater(cookie: String): ElemeMtopUtil.MtopResult {
        val data = JSONObject().apply {
            put("bizScene", BIZ_SCENE_KB_ORCHARD)
        }
        return ElemeMtopUtil.execute(API_FUTURE_WATER_QUERY, data.toString(), cookie, method = "GET")
    }

    fun receiveFutureWater(cookie: String): ElemeMtopUtil.MtopResult {
        val data = JSONObject().apply {
            put("bizScene", BIZ_SCENE_KB_ORCHARD)
        }
        return ElemeMtopUtil.execute(API_FUTURE_WATER_RECEIVE, data.toString(), cookie, method = "POST")
    }

    fun useWaterProp(
        cookie: String,
        roleId: String,
        actId: String = DEFAULT_ACT_ID,
        collectionId: String = DEFAULT_COLLECTION_ID,
        propertyTemplateId: String = PROP_TEMPLATE_WATER
    ): ElemeMtopUtil.MtopResult {
        val (lat, lng) = latLng()
        val extParams = JSONObject().apply {
            put("orchardVersion", ORCHARD_VERSION)
            put("popWindowVersion", "V2")
        }
        val data = JSONObject().apply {
            put("actId", actId)
            put("bizScene", BIZ_SCENE_KB_ORCHARD)
            put("collectionId", collectionId)
            put("extParams", extParams.toString())
            put("latitude", lat)
            put("longitude", lng)
            put("propertyTemplateId", propertyTemplateId)
            put("roleId", roleId)
            put("roleType", BIZ_SCENE_KB_ORCHARD)
        }
        return ElemeMtopUtil.execute(API_USE_PROP, data.toString(), cookie, method = "POST")
    }

    fun receiveProcessReward(
        cookie: String,
        roleId: String,
        rewardId: String
    ): ElemeMtopUtil.MtopResult {
        val (lat, lng) = latLng()
        val data = JSONObject().apply {
            put("bizScene", BIZ_SCENE_KB_ORCHARD)
            put("latitude", lat)
            put("longitude", lng)
            put("requestId", System.currentTimeMillis().toString())
            put("rewardId", rewardId)
            put("roleId", roleId)
        }
        return ElemeMtopUtil.execute(API_PROCESS_REWARD_RECEIVE, data.toString(), cookie, method = "POST")
    }

    fun queryOrchardTasks(cookie: String): ElemeMtopUtil.MtopResult {
        val (lat, lng) = latLng()
        val locInfo = "[\"{\\\"lng\\\":\\\"$lng\\\",\\\"lat\\\":\\\"$lat\\\"}\"]"
        val data = JSONObject().apply {
            put("missionCollectionId", COLLECTION_ID_ORCHARD)
            put("bizScene", BIZ_SCENE_ORCHARD)
            put("accountPlan", "HAVANA_COMMON")
            put("longitude", lng)
            put("latitude", lat)
            put("locationInfos", locInfo)
            put("instance", "INNER")
        }
        return ElemeMtopUtil.execute(LuckyStarRpcCall.API_QUERY_TASK, data.toString(), cookie, method = "GET")
    }

    fun reportOrchardPageView(
        cookie: String,
        missionId: String,
        missionXId: String,
        viewTime: String = "5"
    ): ElemeMtopUtil.MtopResult {
        val data = JSONObject().apply {
            put("accountPlan", "HAVANA_COMMON")
            put("actionCode", "PAGEVIEW")
            put("asac", ASAC_ORCHARD_PAGEVIEW)
            put("bizScene", BIZ_SCENE_ORCHARD)
            put("collectionId", COLLECTION_ID_ORCHARD)
            put("missionId", missionId)
            if (missionXId.isNotEmpty()) put("missionXId", missionXId)
            put("pageFrom", PAGE_FROM_ORCHARD)
            put("sync", "false")
            put("viewTime", viewTime)
        }
        return ElemeMtopUtil.execute(
            api = LuckyStarRpcCall.API_PAGEVIEW,
            dataJson = data.toString(),
            cookie = cookie,
            method = "GET",
            extraHeaders = mapOf("asac" to ASAC_ORCHARD_PAGEVIEW)
        )
    }

    fun receiveOrchardTaskPrize(
        cookie: String,
        missionId: String,
        missionXId: String,
        instanceId: String = "",
        count: Int = 1,
        collectionId: String = COLLECTION_ID_ORCHARD,
        stageSum: Any? = null
    ): ElemeMtopUtil.MtopResult {
        val (lat, lng) = latLng()
        val locInfo = "[\"{\\\"lng\\\":\\\"$lng\\\",\\\"lat\\\":\\\"$lat\\\"}\"]"
        val data = JSONObject().apply {
            put("accountPlan", "HAVANA_COMMON")
            put("bizScene", BIZ_SCENE_ORCHARD)
            put("count", count.toString())
            if (stageSum != null) put("sum", stageSum)
            if (instanceId.isNotEmpty()) put("instanceId", instanceId)
            put("locationInfos", locInfo)
            put("missionCollectionId", collectionId.ifEmpty { COLLECTION_ID_ORCHARD })
            put("missionId", missionId)
            if (missionXId.isNotEmpty()) put("missionXId", missionXId)
            put("longitude", lng)
            put("latitude", lat)
        }
        return ElemeMtopUtil.execute(LuckyStarRpcCall.API_RECEIVE_PRIZE, data.toString(), cookie, method = "GET")
    }

    // ---------- 浇水 PK & 好友（仅保留接口定义，不在任务中调用） ----------

    fun joinWaterPk(cookie: String): ElemeMtopUtil.MtopResult {
        val data = JSONObject().apply {
            put("bizScene", "WATER_PK")
            put("requestId", System.currentTimeMillis().toString())
        }
        return ElemeMtopUtil.execute(API_WATER_PK_JOIN, data.toString(), cookie, method = "POST")
    }

    fun queryWaterPk(cookie: String): ElemeMtopUtil.MtopResult {
        val data = JSONObject().apply {
            put("bizScene", "WATER_PK")
            put("requestId", System.currentTimeMillis().toString())
        }
        return ElemeMtopUtil.execute(API_WATER_PK_QUERY, data.toString(), cookie, method = "GET")
    }

    fun queryFriendList(cookie: String, pageNo: Int = 1, pageSize: Int = 10): ElemeMtopUtil.MtopResult {
        val extParams = JSONObject().apply {
            put("SUB_SCENE", "MAIN")
            put("orchardVersion", ORCHARD_VERSION)
        }
        val data = JSONObject().apply {
            put("bizScene", BIZ_SCENE_KB_ORCHARD)
            put("extParams", extParams.toString())
            put("pageNo", pageNo.toString())
            put("pageSize", pageSize.toString())
        }
        return ElemeMtopUtil.execute(API_FRIEND_LIST, data.toString(), cookie, method = "GET")
    }

    fun queryFriendShareId(cookie: String): ElemeMtopUtil.MtopResult {
        val data = JSONObject().apply {
            put("bizScene", BIZ_SCENE_KB_ORCHARD)
        }
        return ElemeMtopUtil.execute(API_FRIEND_SHARE_ID, data.toString(), cookie, method = "GET")
    }
}
