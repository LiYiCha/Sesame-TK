package fansirsqi.xposed.sesame.task.antForest

import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * 蚂蚁森林巡护、伙伴派遣与动物碎片合成子任务。
 */
internal object AntForestPatrolTask {

    private const val TAG = "AntForest"

    fun queryUserPatrol() {
        val waitTime = 300L
        try {
            do {
                if (Thread.currentThread().isInterrupted) break
                var jo = JSONObject(AntForestRpcCall.queryUserPatrol())
                if (ResChecker.checkRes(TAG + "查询巡护任务失败:", jo)) {
                    var resData = JSONObject(AntForestRpcCall.queryMyPatrolRecord())
                    if (resData.optBoolean("canSwitch")) {
                        val records = resData.getJSONArray("records")
                        for (i in 0..<records.length()) {
                            val record = records.getJSONObject(i)
                            val userPatrol = record.getJSONObject("userPatrol")
                            if (userPatrol.getInt("unreachedNodeCount") > 0) {
                                if ("silent" == userPatrol.getString("mode")) {
                                    val patrolConfig = record.getJSONObject("patrolConfig")
                                    val patrolId = patrolConfig.getString("patrolId")
                                    resData = JSONObject(AntForestRpcCall.switchUserPatrol(patrolId))
                                    GlobalThreadPools.sleepCompat(waitTime)
                                    if (ResChecker.checkRes(TAG + "切换巡护地图失败:", resData)) {
                                        Log.forest("巡护⚖️-切换地图至$patrolId")
                                    }
                                    continue
                                }
                                break
                            }
                        }
                    }
                    val userPatrol = jo.getJSONObject("userPatrol")
                    val currentNode = userPatrol.getInt("currentNode")
                    val currentStatus = userPatrol.getString("currentStatus")
                    val patrolId = userPatrol.getInt("patrolId")
                    val chance = userPatrol.getJSONObject("chance")
                    val leftChance = chance.getInt("leftChance")
                    val leftStep = chance.getInt("leftStep")
                    val usedStep = chance.getInt("usedStep")
                    if ("STANDING" == currentStatus) {
                        if (leftChance > 0) {
                            jo = JSONObject(AntForestRpcCall.patrolGo(currentNode, patrolId))
                            GlobalThreadPools.sleepCompat(waitTime)
                            patrolKeepGoing(jo.toString(), currentNode, patrolId)
                            continue
                        } else if (leftStep >= 2000 && usedStep < 10000) {
                            jo = JSONObject(AntForestRpcCall.exchangePatrolChance(leftStep))
                            if (ResChecker.checkRes(TAG + "兑换巡护次数失败:", jo)) {
                                val addedChance = jo.optInt("addedChance", 0)
                                Log.forest("步数兑换⚖️[巡护次数*$addedChance]")
                                continue
                            } else {
                                Log.runtime(TAG, jo.getString("resultDesc"))
                            }
                        }
                    } else if ("GOING" == currentStatus) {
                        patrolKeepGoing(null, currentNode, patrolId)
                    }
                } else {
                    Log.runtime(TAG, jo.getString("resultDesc"))
                }
                break
            } while (true)
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryUserPatrol err", t)
        }
    }

    private fun patrolKeepGoing(s: String?, nodeIndex: Int, patrolId: Int) {
        var current = s
        try {
            do {
                if (Thread.currentThread().isInterrupted) return
                if (current == null) {
                    current = AntForestRpcCall.patrolKeepGoing(nodeIndex, patrolId, "image")
                }
                val jo: JSONObject = try {
                    JSONObject(current)
                } catch (e: JSONException) {
                    Log.printStackTrace(TAG, "JSON解析错误: " + e.message, e)
                    return
                }
                if (!ResChecker.checkRes("$TAG[queryPropEvent]", jo)) {
                    Log.runtime(TAG, jo.getString("resultDesc"))
                    break
                }
                val events = jo.optJSONArray("events")
                if (events == null || events.length() == 0) {
                    return
                }
                val event = events.getJSONObject(0)
                val userPatrol = jo.getJSONObject("userPatrol")
                val currentNode = userPatrol.getInt("currentNode")
                val rewardInfo = event.optJSONObject("rewardInfo")
                if (rewardInfo != null) {
                    val animalProp = rewardInfo.optJSONObject("animalProp")
                    if (animalProp != null) {
                        val animal = animalProp.optJSONObject("animal")
                        if (animal != null) {
                            Log.forest("巡护森林🏇🏻[" + animal.getString("name") + "碎片]")
                        }
                    }
                }
                if ("GOING" != jo.getString("currentStatus")) {
                    return
                }
                val materialInfo = event.getJSONObject("materialInfo")
                val materialType = materialInfo.optString("materialType", "image")
                current = AntForestRpcCall.patrolKeepGoing(currentNode, patrolId, materialType)
                GlobalThreadPools.sleepCompat(100)
            } while (true)
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "patrolKeepGoing err", t)
        }
    }

    fun queryAndConsumeAnimal() {
        try {
            var jo = JSONObject(AntForestRpcCall.queryAnimalPropList())
            if (!ResChecker.checkRes("$TAG[queryAnimalProp]", jo)) {
                Log.runtime(TAG, jo.getString("resultDesc"))
                return
            }
            val animalProps = jo.getJSONArray("animalProps")
            var bestAnimalProp: JSONObject? = null
            for (i in 0..<animalProps.length()) {
                jo = animalProps.getJSONObject(i)
                if (bestAnimalProp == null || jo.getJSONObject("main")
                        .getInt("holdsNum") > bestAnimalProp.getJSONObject("main")
                        .getInt("holdsNum")
                ) {
                    bestAnimalProp = jo
                }
            }
            consumeAnimalProp(bestAnimalProp)
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryAnimalPropList err", t)
        }
    }

    private fun consumeAnimalProp(animalProp: JSONObject?) {
        if (animalProp == null) return
        try {
            val propGroup = animalProp.getJSONObject("main").getString("propGroup")
            val propType = animalProp.getJSONObject("main").getString("propType")
            val name = animalProp.getJSONObject("partner").getString("name")
            val jo = JSONObject(AntForestRpcCall.consumeProp(propGroup, "", propType, false))
            if (ResChecker.checkRes(TAG + "巡护派遣失败:", jo)) {
                Log.forest("巡护派遣🐆[$name]")
            } else {
                Log.runtime(TAG, jo.getString("resultDesc"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "consumeAnimalProp err", t)
        }
    }

    fun queryAnimalAndPiece() {
        try {
            val response = JSONObject(AntForestRpcCall.queryAnimalAndPiece(0))
            val resultCode = response.optString("resultCode")
            if ("SUCCESS" != resultCode) {
                Log.runtime(TAG, "查询失败: " + response.optString("resultDesc"))
                return
            }
            val animalProps = response.optJSONArray("animalProps")
            if (animalProps == null || animalProps.length() == 0) {
                Log.runtime(TAG, "动物属性列表为空")
                return
            }
            for (i in 0..<animalProps.length()) {
                val animalObject = animalProps.optJSONObject(i) ?: continue
                val pieces = animalObject.optJSONArray("pieces")
                if (pieces == null || pieces.length() == 0) {
                    Log.runtime(TAG, "动物碎片列表为空")
                    continue
                }
                val animalId = animalObject.optJSONObject("animal")?.optInt("id", -1) ?: -1
                if (animalId == -1) {
                    Log.runtime(TAG, "动物ID缺失")
                    continue
                }
                if (canCombinePieces(pieces)) {
                    combineAnimalPiece(animalId)
                }
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "queryAnimalAndPiece err", e)
        }
    }

    private fun canCombinePieces(pieces: JSONArray): Boolean {
        for (j in 0..<pieces.length()) {
            val pieceObject = pieces.optJSONObject(j)
            if (pieceObject == null || pieceObject.optInt("holdsNum", 0) <= 0) {
                return false
            }
        }
        return true
    }

    private fun combineAnimalPiece(animalId: Int) {
        var currentId = animalId
        try {
            while (true) {
                if (Thread.currentThread().isInterrupted) break
                val response = JSONObject(AntForestRpcCall.queryAnimalAndPiece(currentId))
                var resultCode = response.optString("resultCode")
                if ("SUCCESS" != resultCode) {
                    Log.runtime(TAG, "查询失败: " + response.optString("resultDesc"))
                    break
                }
                val animalProps = response.optJSONArray("animalProps")
                if (animalProps == null || animalProps.length() == 0) {
                    Log.runtime(TAG, "动物属性数据为空")
                    break
                }
                val animalProp = animalProps.getJSONObject(0)
                val animal: JSONObject = checkNotNull(animalProp.optJSONObject("animal"))
                val id = animal.optInt("id", -1)
                val name = animal.optString("name", "未知动物")
                val pieces = animalProp.optJSONArray("pieces")
                if (pieces == null || pieces.length() == 0) {
                    Log.runtime(TAG, "碎片数据为空")
                    break
                }
                var canCombine = true
                val piecePropIds = JSONArray()
                for (j in 0..<pieces.length()) {
                    val piece = pieces.optJSONObject(j)
                    if (piece == null || piece.optInt("holdsNum", 0) <= 0) {
                        canCombine = false
                        Log.runtime(TAG, "碎片不足，无法合成动物")
                        break
                    }
                    piece.optJSONArray("propIdList")?.optString(0, "")?.let { propId ->
                        piecePropIds.put(propId)
                    }
                }
                if (canCombine) {
                    val combineResponse = JSONObject(AntForestRpcCall.combineAnimalPiece(id, piecePropIds.toString()))
                    resultCode = combineResponse.optString("resultCode")
                    if ("SUCCESS" == resultCode) {
                        Log.forest("成功合成动物💡[$name]")
                        currentId = id
                        GlobalThreadPools.sleepCompat(100)
                        continue
                    } else {
                        Log.runtime(TAG, "合成失败: " + combineResponse.optString("resultDesc"))
                    }
                }
                break
            }
        } catch (e: Exception) {
            Log.printStackTrace(TAG, "combineAnimalPiece err", e)
        }
    }
}
