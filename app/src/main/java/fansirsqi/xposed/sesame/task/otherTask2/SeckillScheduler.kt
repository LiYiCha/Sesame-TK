package fansirsqi.xposed.sesame.task.otherTask2

import android.content.Context
import android.content.Intent
import android.net.Uri
import fansirsqi.xposed.sesame.hook.RequestManager
import fansirsqi.xposed.sesame.hook.resource.WakeLockManager
import fansirsqi.xposed.sesame.hook.scheduler.AlarmScheduler
import fansirsqi.xposed.sesame.hook.scheduler.TaskScheduler
import fansirsqi.xposed.sesame.util.Files
import fansirsqi.xposed.sesame.util.GlobalThreadPools
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.TimeUtil
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

object SeckillScheduler {
    private const val TAG = "SeckillScheduler"
    private const val CONFIG_FILE_NAME = "seckill_tasks.json"

    // 秒杀发包唤醒锁超时兜底
    private const val SECKILL_RPC_WAKELOCK_MS = 10 * 60 * 1000L

    @JvmStatic
    fun getSeckillTasksFile(): File {
        val dir = File(Files.CONFIG_DIR, "seckill")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return File(dir, CONFIG_FILE_NAME)
    }

    @JvmStatic
    fun syncTasks(context: Context) {
        try {
            val file = getSeckillTasksFile()
            if (!file.exists()) return
            val content = Files.readFromFile(file)
            if (content.isNullOrEmpty()) return

            val ja = JSONArray(content)
            val now = System.currentTimeMillis()
            val activeTasks = JSONArray()
            var hasExpired = false

            for (i in 0 until ja.length()) {
                val jo = ja.optJSONObject(i) ?: continue
                val itemId = jo.optString("itemId")
                jo.optString("skuId", "-1")
                jo.optInt("points")
                jo.optString("seckillTime")
                val timeMillis = jo.optLong("timeMillis", 0)
                val type = jo.optString("type", "RPC")
                val name = jo.optString("name", "未知商品")

                if (type.equals("H5", ignoreCase = true)) {
                    Log.runtime(TAG, "已跳过旧版 H5 排期任务【$name】：前台 H5 秒杀已停用，请改用 RPC 排期")
                    hasExpired = true
                    continue
                }

                // 提前 10 秒唤醒，唤醒后再精确校准发包时间
                val offset = 10000L
                val alarmTriggerTime = timeMillis - offset

                if (alarmTriggerTime > now) {
                    activeTasks.put(jo)
                    val taskId = "seckill_${itemId}_${timeMillis}"
                    
                    // Register alarm in system
                    AlarmScheduler.scheduleExactAlarm(taskId, alarmTriggerTime) {
                        executeSeckillById(context, taskId)
                    }
                    Log.runtime(TAG, "⏰ 已排期 [${type}] 秒杀任务:【$name】，将在 [${TimeUtil.getCommonDate(alarmTriggerTime)}] 唤醒")
                } else {
                    hasExpired = true
                }
            }

            if (hasExpired) {
                Files.write2File(activeTasks.toString(), file)
                Log.runtime(TAG, "🧹 已自动清理过期秒杀任务")
            }
        } catch (e: Exception) {
            Log.error(TAG, "同步秒杀任务失败: ${e.message}")
        }
    }

    @JvmStatic
    fun executeSeckillById(context: Context, taskId: String) {
        // 停止闸门：用户已停止任务时，闹钟在途广播不应再执行秒杀
        if (TaskScheduler.isStopped()) {
            Log.runtime(TAG, "⏸ 任务已被用户停止，跳过秒杀任务: $taskId")
            return
        }
        try {
            val file = getSeckillTasksFile()
            if (!file.exists()) return
            val content = Files.readFromFile(file)
            if (content.isNullOrEmpty()) return

            val ja = JSONArray(content)
            var targetIndex = -1
            var targetTask: JSONObject? = null

            for (i in 0 until ja.length()) {
                val jo = ja.optJSONObject(i) ?: continue
                val itemId = jo.optString("itemId")
                val timeMillis = jo.optLong("timeMillis", 0)
                val expectedTaskId = "seckill_${itemId}_${timeMillis}"
                if (expectedTaskId == taskId) {
                    targetIndex = i
                    targetTask = jo
                    break
                }
            }

            if (targetTask != null) {
                val benefitId = targetTask.optString("benefitId", "")
                val itemId = targetTask.optString("itemId")
                val skuId = targetTask.optString("skuId", "-1")
                val points = targetTask.optInt("points")
                val type = targetTask.optString("type", "RPC")
                val name = targetTask.optString("name", "未知商品")
                val timeMillis = targetTask.optLong("timeMillis")
                val number = targetTask.optInt("number", 1)

                // Execute the seckill task
                executeSeckill(context, benefitId, itemId, skuId, points, type, name, timeMillis, number)

                // Delete executed task from config
                val newList = mutableListOf<JSONObject>()
                for (j in 0 until ja.length()) {
                    if (j != targetIndex) {
                        val jo = ja.optJSONObject(j)
                        if (jo != null) newList.add(jo)
                    }
                }
                val newJa = JSONArray()
                newList.forEach { newJa.put(it) }
                Files.write2File(newJa.toString(), file)

                // Re-sync remaining tasks
                syncTasks(context)
            }
        } catch (e: Exception) {
            Log.error(TAG, "根据TaskId执行秒杀任务异常: ${e.message}")
        }
    }

    private fun executeSeckill(
        context: Context,
        benefitId: String,
        itemId: String,
        skuId: String,
        points: Int,
        type: String,
        name: String,
        timeMillis: Long,
        number: Int = 1
    ) {
        Log.runtime(TAG, "秒杀唤醒成功，正在执行【$name】任务，类型: $type")
        if (type.equals("H5", ignoreCase = true)) {
            Log.runtime(TAG, "旧版前台 H5 秒杀已停用，跳过【$name】")
            return
        }
        // 后台 RPC 模式：获取唤醒锁，高精度校准时间后并发发包
        GlobalThreadPools.execute {
            val wakeLease = WakeLockManager.acquire(context, SECKILL_RPC_WAKELOCK_MS, "Seckill_RPC_$itemId")
            try {
                // 提前 50ms 发包以抵消网络往返延迟
                val fireTime = timeMillis - 50L
                Log.runtime(TAG, "后台 RPC 秒杀已保活唤醒，发包校准目标时间: ${TimeUtil.getCommonDate(fireTime)}")

                while (true) {
                    val remain = fireTime - System.currentTimeMillis()
                    if (remain <= 0) break
                    if (remain > 1000) {
                        Thread.sleep(100)
                    } else if (remain > 100) {
                        Thread.sleep(10)
                    } else if (remain > 10) {
                        Thread.sleep(1)
                    }
                }

                Log.runtime(TAG, "并发发送 5 次兑换 RPC 请求")

                for (i in 1..5) {
                    val requestUnid = UUID.randomUUID().toString()
                    val params = "[{\"bizType\":\"MEMBER\",\"sourceId\":\"$benefitId\",\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"myTab\",\"unid\":\"$requestUnid\"},\"sourceType\":\"ALIYUN\"}]"
                    GlobalThreadPools.execute {
                        try {
                            val res = RequestManager.requestString(
                                "com.alipay.alipaymember.biz.rpc.component.h5.commonlimit.commonLimit",
                                params
                            )
                            Log.runtime(TAG, "并发 RPC #$i 返回结果: $res")
                        } catch (err: Exception) {
                            Log.error(TAG, "并发 RPC #$i 发包失败: ${err.message}")
                        }
                    }
                }
            } catch (e: Exception) {
                Log.error(TAG, "后台 RPC 秒杀异常: ${e.message}")
            } finally {
                wakeLease.close()
            }
        }
    }
}
