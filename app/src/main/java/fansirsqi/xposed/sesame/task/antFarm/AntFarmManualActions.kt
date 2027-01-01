package fansirsqi.xposed.sesame.task.antFarm

import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import org.json.JSONArray
import org.json.JSONObject

/**
 * 蚂蚁庄园手动触发动作（供 ManualTask 调用）。
 */
internal class AntFarmManualActions(
    private val tag: String,
    private val enterFarm: () -> JSONObject?,
    private val sendBackAnimal: () -> Unit,
    private val syncAnimalStatus: (String?) -> Unit,
    private val ownerFarmId: () -> String?,
    private val foodStock: () -> Int,
    private val foodStockLimit: () -> Int,
    private val gameRewardMax: () -> Int,
    private val receiveFarmAwards: suspend () -> Unit,
    private val playAllFarmGames: suspend () -> Unit,
    private val playChouChouLe: () -> Unit,
    private val isOwnerAnimalSleepy: () -> Boolean,
    private val useSpecialFood: (JSONArray, Int) -> Unit,
    private val listFarmTool: () -> List<AntFarm.FarmTool>?,
    private val hasFence: () -> Boolean
) {
    /**
     * 手动触发遣返小鸡
     */
    fun manualSendBackAnimal() {
        try {
            Log.runtime(tag, "🚀 开始执行手动遣返小鸡任务...")
            if (enterFarm() != null) {
                sendBackAnimal()
                Log.runtime(tag, "✅ 手动遣返指令执行完毕")
            } else {
                Log.runtime(tag, "❌ 进入农场失败，无法执行遣返")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(tag, "manualSendBackAnimal 异常:", t)
        }
    }

    /**
     * 手动执行庄园游戏改分逻辑（供 ManualTask 调用）
     */
    suspend fun manualFarmGameLogic() {
        try {
            Log.runtime(tag, "开始执行手动游戏改分任务...")
            if (enterFarm() != null) {
                syncAnimalStatus(ownerFarmId())
                val foodStockThreshold = foodStockLimit() - gameRewardMax()
                if (foodStock() < foodStockThreshold) {
                    receiveFarmAwards()
                }
                playAllFarmGames()
                Log.runtime(tag, "手动游戏改分任务处理完毕")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(tag, "manualFarmGameLogic err:", t)
        }
    }

    /**
     * 手动执行庄园抽抽乐逻辑（供 ManualTask 调用）
     */
    fun manualChouChouLeLogic() {
        try {
            Log.runtime(tag, "🚀 开始执行手动抽抽乐任务...")
            if (enterFarm() != null) {
                playChouChouLe()
                Log.runtime(tag, "✅ 手动抽抽乐任务处理完毕")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(tag, "manualChouChouLeLogic 异常:", t)
        }
    }

    /**
     * 手动使用特殊美食
     * @param count 期望使用的总数量（必须 > 0）
     */
    fun manualUseSpecialFood(count: Int) {
        try {
            if (count <= 0) {
                Log.runtime(tag, "⚠️ 手动使用特殊美食已拦截：必须指定大于0的使用次数")
                return
            }

            Log.runtime(tag, "🚀 开始执行手动使用特殊美食任务，目标数量: $count")
            val jo = enterFarm()
            if (jo != null) {
                val cuisineList = jo.getJSONArray("cuisineList")
                if (isOwnerAnimalSleepy()) {
                    Log.runtime(tag, "❌ 小鸡正在睡觉，无法使用美食")
                } else {
                    useSpecialFood(cuisineList, count)
                    Log.runtime(tag, "✅ 手动使用特殊美食任务处理完毕")
                }
            } else {
                Log.runtime(tag, "❌ 进入农场失败，无法执行任务")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(tag, "manualUseSpecialFood 异常:", t)
        }
    }

    /**
     * 手动使用庄园道具
     * @param toolType 道具类型：BIG_EATER_TOOL, NEWEGGTOOL, FENCETOOL
     * @param toolCount 使用数量（仅 NEWEGGTOOL 有效）
     */
    fun manualUseFarmTool(toolType: String, toolCount: Int) {
        try {
            if (enterFarm() != null) {
                syncAnimalStatus(ownerFarmId())
                Log.runtime(tag, "开始执行手动使用道具: $toolType, 计划数量: $toolCount")
                val farmTools = listFarmTool()
                if (farmTools == null || farmTools.isEmpty()) {
                    Log.runtime(tag, "❌ 获取道具列表失败或道具库为空")
                    return
                }

                val tool = farmTools.find { it.toolType?.name == toolType }
                if (tool == null) {
                    Log.runtime(tag, "❌ 道具库中没有道具: $toolType")
                    return
                }
                if (toolType == "FENCETOOL" && hasFence()) {
                    Log.runtime(tag, "❌ 手动执行拦截：篱笆卡效果正在生效中")
                    return
                }

                Log.runtime(tag, "当前道具 [${tool.toolType?.nickName()}] 余量: ${tool.toolCount}")

                val actualCount = if (toolType == "NEWEGGTOOL") {
                    if (tool.toolCount < toolCount) {
                        Log.runtime(tag, "⚠️ 道具余量不足，将用完剩余的 ${tool.toolCount} 个")
                        tool.toolCount
                    } else {
                        toolCount
                    }
                } else {
                    1
                }

                if (actualCount <= 0) {
                    Log.runtime(tag, "❌ 可用数量为0，终止操作")
                    return
                }

                repeat(actualCount) { index ->
                    val res = AntFarmRpcCall.useFarmTool(ownerFarmId(), tool.toolId, tool.toolType?.name)
                    val jo = JSONObject(res)
                    if (ResChecker.checkRes("$tag[useToolManual]", jo)) {
                        Log.farm("手动使用道具 [${tool.toolType?.nickName()}] 成功 (${index + 1}/$actualCount)")
                    } else {
                        val msg = jo.optString("memo", "未知错误")
                        Log.runtime(tag, "❌ 使用道具失败: $msg")
                        return@repeat
                    }
                    if (actualCount > 1) {
                        try {
                            Thread.sleep(1000)
                        } catch (_: InterruptedException) {
                            Thread.currentThread().interrupt()
                            return
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.runtime(tag, "❌ manualUseFarmTool 出错: ${t.message}")
            Log.printStackTrace(t)
        }
    }
}
