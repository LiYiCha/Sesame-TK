package fansirsqi.xposed.sesame.task.antSports

import android.annotation.SuppressLint
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

/**
 * 蚂蚁运动新版行走路线与自动选线执行器。
 */
internal class SportsWalkTask(private val host: AntSports) {

    private val TAG: String = AntSports.TAG

    /**
     * @brief 新版行走路线主流程 主入口
     */
    fun walk() {
        try {
            val user = JSONObject(AntSportsRpcCall.queryUser())
            if (!ResChecker.checkRes(TAG, user)) {
                Log.error(TAG, "查询用户失败: $user")
                return
            }

            val data = user.optJSONObject("data")
            val joinedPathId = data?.optString("joinedPathId") ?: ""
            if(joinedPathId.isEmpty()) {

                Log.error(TAG, "未找到有效线路: $user")
            }
            val path = queryPath(joinedPathId)

            if (path == null) {
                Log.error(TAG, "无法获取路线详情(PathId: $joinedPathId)")
                return
            }
            val userPathStep = path.getJSONObject("userPathStep")

            //如果是 JOIN 则还没走完
            if ("COMPLETED" == userPathStep.getString("pathCompleteStatus")) {
                Log.runtime(TAG, "行走路线🚶🏻‍♂️路线[${userPathStep.getString("pathName")}]已完成")
                // 获取新路线 ID：自动选线模式（themeId 为空）扫描全主题取完成次数最少，否则按配置主题
                val newPathId = if (host.walkPathThemeId.isNullOrBlank()) {
                    selectLeastCompletedRoutePathId(userPathStep.optString("pathId"))
                } else {
                    queryJoinPath(host.walkPathThemeId)    //host.walkPathThemeId 在进入walk()之前已经获取了
                }
                if (!newPathId.isNullOrEmpty()) {
                    Log.runtime(TAG, "发现新路线，准备加入: $newPathId")
                    joinPath(newPathId)
                } else {
                    Log.error(TAG, "未发现可加入的新路线，可能当前地图已全部走完")
                }
                return
            }

            val pathObj = path.getJSONObject("path")
            val minGoStepCount = pathObj.getInt("minGoStepCount")
            val pathStepCount = pathObj.getInt("pathStepCount")
            val forwardStepCount = userPathStep.getInt("forwardStepCount")
            val remainStepCount = userPathStep.getInt("remainStepCount")
            val needStepCount = pathStepCount - forwardStepCount

            if (remainStepCount >= minGoStepCount) {
                val useStepCount = min(remainStepCount, needStepCount)
                walkGo(userPathStep.getString("pathId"), useStepCount, userPathStep.getString("pathName"))
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "walk err:", t)
        }
    }

    /**
     * @brief 新版路线行走一步
     */
    private fun walkGo(pathId: String, useStepCount: Int, pathName: String) {
        try {
            val date = Date()
            @SuppressLint("SimpleDateFormat") val sdf = SimpleDateFormat("yyyy-MM-dd")
            val jo = JSONObject(AntSportsRpcCall.walkGo(sdf.format(date), pathId, useStepCount))
            if (ResChecker.checkRes(TAG, jo)) {
                Log.other(TAG, "行走路线🚶🏻‍♂️路线[$pathName]#前进了${useStepCount}步")
                queryPath(pathId)
            } else {
                Log.error(TAG, "walkGo失败： [pathId: $pathId]: $jo")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "walkGo err:", t)
        }
    }

    /**
     * @brief 查询世界地图
     */
    private fun queryWorldMap(themeId: String?): JSONObject? {
        var theme: JSONObject? = null
        if (themeId.isNullOrEmpty()) return null
        try {
            val jo = JSONObject(AntSportsRpcCall.queryWorldMap(themeId))
            if (ResChecker.checkRes(TAG + "queryWorldMap失败： [ThemeID: $themeId]: ", jo)) {
                theme = jo.getJSONObject("data")
            } else {
                Log.error(TAG, "queryWorldMap失败： [ThemeID: $themeId]: $jo")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryWorldMap err:", t)
        }
        return theme
    }

    /**
     * @brief 查询指定城市的路线详情
     * @param cityId 城市 ID
     */
    private fun queryCityPath(cityId: String): JSONObject? {
        var city: JSONObject? = null
        try {
            val jo = JSONObject(AntSportsRpcCall.queryCityPath(cityId))
            if (ResChecker.checkRes(TAG, jo)) {
                city = jo.getJSONObject("data")
            } else {
                Log.error(TAG, "queryCityPath失败： [CityID: $cityId]$jo")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryCityPath err:", t)
        }
        return city
    }

    /**
     * @brief 查询路线详情（同时触发宝箱领取）
     */
    /*
    private fun queryPath(pathId: String): JSONObject? {
        var path: JSONObject? = null
        try {
            val date = Date()
            @SuppressLint("SimpleDateFormat") val sdf = SimpleDateFormat("yyyy-MM-dd")
            val jo = JSONObject(AntSportsRpcCall.queryPath(sdf.format(date), pathId))
            if (ResChecker.checkRes(TAG, jo)) {
                path = jo.getJSONObject("data")
                val ja = jo.getJSONObject("data").getJSONArray("treasureBoxList")
                for (i in 0 until ja.length()) {
                    val treasureBox = ja.getJSONObject(i)
                    receiveEvent(treasureBox.getString("boxNo"))
                }
            } else {
                Log.error(TAG, "queryPath失败： $jo")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryPath err:", t)
        }
        return path
    }*/


    //这里会返回路线详情
    private fun queryPath(pathId: String): JSONObject? {
        try {
            val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
            val response = AntSportsRpcCall.queryPath(dateStr, pathId)
            val jo = JSONObject(response)

            if (!ResChecker.checkRes(TAG, jo)) {
                Log.error(TAG, "queryPath 请求失败: $response")
                return null
            }

            // 2. 检查数据节点是否存在
            val data = jo.optJSONObject("data")
            if (data == null) {
                Log.error(TAG, "queryPath 响应成功但 data 节点为空: $response")
                return null
            }

            // --- 逻辑处理 ---
            val userPath = data.optJSONObject("userPathStep")
            Log.runtime(TAG, "路线: ${userPath?.optString("pathName")}, 进度: ${userPath?.optInt("pathProgress")}%")

            val boxList = data.optJSONArray("treasureBoxList")
            if (boxList != null && boxList.length() > 0) {
                for (i in 0 until boxList.length()) {
                    val boxNo = boxList.optJSONObject(i)?.optString("boxNo")
                    if (!boxNo.isNullOrEmpty()) receiveEvent(boxNo)
                }
            }

            return data
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryPath 过程中发生崩溃", t)
        }
        return null
    }

    /**
     * @brief 新版路线开启宝箱并打印奖励
     */
    private fun receiveEvent(eventBillNo: String) {
        try {
            val jo = JSONObject(AntSportsRpcCall.receiveEvent(eventBillNo))
            if (!ResChecker.checkRes(TAG, jo)) return

            val ja = jo.getJSONObject("data").getJSONArray("rewards")
            for (i in 0 until ja.length()) {
                val reward = ja.getJSONObject(i)
                Log.runtime(
                    TAG,
                    "行走路线🎁开启宝箱[${reward.getString("rewardName")}]*${reward.getInt("count")}"
                )
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "receiveEvent err:", t)
        }
    }

    /**
     * @brief 根据主题 ID 挑选可加入的 pathId
     */
    private fun queryJoinPath(themeId: String?): String? {
        if (host.walkCustomPath.value) {
            return host.walkCustomPathId.value
        }
        var pathId: String? = null
        try {
            val theme = queryWorldMap(host.walkPathThemeId)
            if (theme == null) {
                Log.error(TAG, "queryJoinPath-> theme 失败：$theme")
                return null
            }
            val cityList = theme.getJSONArray("cityList")
            for (i in 0 until cityList.length()) {
                val cityId = cityList.getJSONObject(i).getString("cityId")
                val city = queryCityPath(cityId) ?: continue
                val cityPathList = city.getJSONArray("cityPathList")
                for (j in 0 until cityPathList.length()) {
                    val cityPath = cityPathList.getJSONObject(j)
                    pathId = cityPath.getString("pathId")
                    if ("COMPLETED" != cityPath.getString("pathCompleteStatus")) {
                        return pathId
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "queryJoinPath err:", t)
        }
        return pathId
    }

    /**
     * 自动选线：扫描全部主题，优先返回今日完成次数最少的未完成路线
     *
     * @param excludePathId 需要排除的路线（一般是刚走完的当前路线）
     */
    private fun selectLeastCompletedRoutePathId(excludePathId: String?): String? {
        var bestPathId: String? = null
        var bestCount = Int.MAX_VALUE
        try {
            val themeResp = JSONObject(AntSportsRpcCall.queryThemeList())
            val themeList = themeResp.optJSONArray("themeList")
                ?: themeResp.optJSONObject("data")?.optJSONArray("themeList")
                ?: return null
            for (i in 0 until themeList.length()) {
                val themeId = themeList.optJSONObject(i)?.optString("themeId") ?: continue
                if (themeId.isBlank()) continue
                val world = queryWorldMap(themeId) ?: continue
                val cityList = world.optJSONArray("cityList") ?: continue
                for (j in 0 until cityList.length()) {
                    val cityId = cityList.optJSONObject(j)?.optString("cityId") ?: continue
                    if (cityId.isBlank()) continue
                    val city = queryCityPath(cityId) ?: continue
                    val cityPathList = city.optJSONArray("cityPathList") ?: continue
                    for (k in 0 until cityPathList.length()) {
                        val cityPath = cityPathList.optJSONObject(k) ?: continue
                        val pathId = cityPath.optString("pathId")
                        if (pathId.isBlank() || pathId == excludePathId) continue
                        if ("COMPLETED" == cityPath.optString("pathCompleteStatus")) continue
                        if (cityPath.optBoolean("locked", false)) continue
                        val count = cityPath.optInt("completeCount", 0)
                        if (count < bestCount) {
                            bestCount = count
                            bestPathId = pathId
                        }
                    }
                }
            }
            if (bestPathId != null) {
                Log.runtime(TAG, "自动选线🚶🏻‍♂️完成次数最少($bestCount 次)：$bestPathId")
            } else {
                Log.error(TAG, "自动选线未找到可加入的路线")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "selectLeastCompletedRoutePathId err:", t)
        }
        return bestPathId
    }

    /**
     * @brief 加入新版路线
     */
    private fun joinPath(pathId: String?) {
        var realPathId = pathId
        if (realPathId == null) {
            // 默认龙年祈福线
            realPathId = "p0002023122214520001"
        }
        try {
            val jo = JSONObject(AntSportsRpcCall.joinPath(realPathId))
            if (ResChecker.checkRes(TAG, jo)) {
                val path = queryPath(realPathId)
                Log.runtime(TAG, "行走路线🚶🏻‍♂️路线[${path?.getJSONObject("path")?.getString("name")}]已加入")
            } else {
                Log.error(TAG, "行走路线🚶🏻‍♂️路线[$realPathId]有误，无法加入！")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "joinPath err:", t)
        }
    }

    /**
     * @brief 根据配置索引同步更新路线主题 ID
     */
    fun getWalkPathThemeIdOnConfig() {
        val index = host.walkPathTheme.value
        if (index >= 0 && index < AntSports.WalkPathTheme.themeIds.size) {
            host.walkPathThemeId = AntSports.WalkPathTheme.themeIds[index]
        } else {
            Log.error(TAG, "非法的路线主题索引: $index，已回退至默认主题")
            host.walkPathThemeId = AntSports.WalkPathTheme.themeIds[AntSports.WalkPathTheme.DA_MEI_ZHONG_GUO]
        }
    }
}
