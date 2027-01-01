package fansirsqi.xposed.sesame.task.antForest

import fansirsqi.xposed.sesame.data.Status
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import org.json.JSONObject

/**
 * 蚂蚁森林小游戏、打地鼠与手动能量雨入口执行器。
 */
internal object AntForestGamesTask {

    private val TAG: String = AntForest.TAG

    fun checkAndHandleWhackMole(
        modeIndex: Int,
        targetTime: String,
        moleCount: Int,
        configGames: Int
    ) {
        try {
            if (modeIndex == 0) return

            if (TaskTimeChecker.isTimeReached(targetTime, "0820")) {
                val whackMoleFlag = "forest::whackMole::executed"
                if (Status.hasFlagToday(whackMoleFlag)) return

                when (modeIndex) {
                    1 -> {
                        Log.runtime(TAG, "🎮 触发拼手速任务: 兼容模式")
                        WhackMole.setTotalGames(1)
                        WhackMole.setMoleCount(moleCount)
                        WhackMole.start(WhackMole.Mode.COMPATIBLE)
                    }

                    2 -> {
                        Log.runtime(TAG, "🎮 触发拼手速任务: 激进模式")
                        WhackMole.setTotalGames(configGames)
                        WhackMole.start(WhackMole.Mode.AGGRESSIVE)
                    }
                }
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, t)
        }
    }

    fun doforestgame() {
        try {
            val rights = ForestGameCenter.queryDrawRights() ?: return

            if (rights.canUse > 0) {
                Log.runtime(TAG, "正在一次性开启 ${rights.canUse} 个宝箱...")
                ForestGameCenter.openBoxes(rights.canUse)
            }

            val remainToTask = rights.remain
            if (remainToTask > 0) {
                GlobalThreadPools.execute(Dispatchers.IO) {
                    try {
                        ForestGameCenter.reportAndDraw(remainToTask)
                    } catch (_: CancellationException) {
                    } catch (e: Exception) {
                        Log.error(TAG, "森林小游戏上报异常: ${e.message}")
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "doforestgame 流程异常", t)
        }
    }

    suspend fun manualWhackMole(
        modeIndex: Int,
        games: Int,
        moleCount: Int,
        querySelfHome: () -> JSONObject?
    ) {
        try {
            val obj = querySelfHome()
            if (obj != null) {
                val mode = if (modeIndex == 2) WhackMole.Mode.AGGRESSIVE else WhackMole.Mode.COMPATIBLE
                WhackMole.setTotalGames(games)
                WhackMole.setMoleCount(moleCount)

                Log.runtime(
                    TAG,
                    "🎮 手动触发拼手速任务: ${if (mode == WhackMole.Mode.AGGRESSIVE) "激进模式" else "兼容模式"}, 目标局数: $games"
                )
                WhackMole.startSuspend(mode)
            } else {
                Log.runtime(TAG, "无法获取自己主页信息")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, t)
        }
    }

    suspend fun manualUseEnergyRain(
        exchange: Boolean,
        querySelfHome: () -> JSONObject?,
        useEnergyRainChanceCard: suspend () -> Unit
    ) {
        try {
            Log.runtime(TAG, "🚀 开始执行手动能量雨任务...")
            val obj = querySelfHome()
            if (obj != null) {
                if (exchange) {
                    Log.runtime(TAG, "尝试兑换并激活能量雨卡...")
                    useEnergyRainChanceCard()
                }
                EnergyRainCoroutine.execEnergyRainCompat()
                Log.runtime(TAG, "✅ 手动能量雨任务处理完毕")
            } else {
                Log.runtime(TAG, "无法获取自己主页信息")
            }
        } catch (t: Throwable) {
            Log.printStackTrace(TAG, "manualUseEnergyRain 异常:", t)
        }
    }
}
