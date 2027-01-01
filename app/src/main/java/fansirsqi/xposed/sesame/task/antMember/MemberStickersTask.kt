package fansirsqi.xposed.sesame.task.antMember

import android.annotation.SuppressLint
import fansirsqi.xposed.sesame.data.Status.Companion.hasFlagToday
import fansirsqi.xposed.sesame.data.Status.Companion.setFlagToday
import fansirsqi.xposed.sesame.data.StatusFlags
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ResChecker
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 会员贴纸自动查询与领取子任务。
 */
internal object MemberStickersTask {

    private const val TAG = "AntMember"

    @SuppressLint("DefaultLocale")
    fun queryAndCollectStickers() {
        try {
            if (hasFlagToday(StatusFlags.FLAG_ANTMEMBER_STICKER)) {
                Log.runtime(TAG, "今日已兑换贴纸，跳过")
                return
            }
            val year = SimpleDateFormat("yyyy",Locale.ENGLISH).format(Date())
            val month = SimpleDateFormat("MM",Locale.ENGLISH).format(Date())

            val queryResp = AntMemberRpcCall.queryStickerCanReceive(year, month)

            val queryJson = JSONObject(queryResp)
            if (!ResChecker.checkRes(TAG, queryJson)) {
                Log.error(TAG, "查询贴纸失败：$queryJson")
                return
            }

            val canReceivePageList = queryJson.optJSONArray("canReceivePageList") ?: return

            // 用于存储 ID -> Name 的映射
            val stickerNameMap = mutableMapOf<String, String>()
            val allStickerIds = mutableListOf<String>()

            for (i in 0 until canReceivePageList.length()) {
                val page = canReceivePageList.optJSONObject(i)
                val stickerList = page?.optJSONArray("stickerCanReceiveList") ?: continue
                for (j in 0 until stickerList.length()) {
                    val stickerObj = stickerList.optJSONObject(j) ?: continue
                    val id = stickerObj.optString("id")
                    val name = stickerObj.optString("name")
                    if (!id.isNullOrEmpty()) {
                        allStickerIds.add(id)
                        stickerNameMap[id] = name ?: "未知贴纸"
                    }
                }
            }

            if (allStickerIds.isEmpty()) {
                Log.runtime(TAG, "贴纸扫描：暂无可领取的贴纸")
                //  Status.setFlagToday(StatusFlags.FLAG_AntMember_STICKER)
                return
            }

            // 2. 领取阶段
            val collectResp = AntMemberRpcCall.receiveSticker(year, month, allStickerIds)

            val collectJson = JSONObject(collectResp)
            if (!ResChecker.checkRes(TAG, collectJson)) {
                Log.error(TAG, "领取贴纸失败：$collectJson")
                return
            }

            // 3. 结果解析与比对输出
            val specialList = collectJson.optJSONArray("specialStickerList")
            val obtainedIds = collectJson.optJSONArray("obtainedConfigId")

            Log.runtime(TAG, "贴纸领取成功，总数：${obtainedIds?.length() ?: 0}")

            if (specialList != null && specialList.length() > 0) {
                for (i in 0 until specialList.length()) {
                    val special = specialList.optJSONObject(i) ?: continue

                    // 获取领取结果中的 recordId
                    val recordId = special.optString("stickerRecordId")
                    // 从我们之前的 Map 中根据 ID 找到对应的 Name
                    val stickerName = stickerNameMap[recordId] ?: "特殊贴纸"

                    val ranking = special.optString("rankingText")

                    // 仅对特殊贴纸进行 other 输出，显示真实的贴纸名称
                    Log.other(TAG, "获得特殊贴纸 → $stickerName ($ranking)")
                }
            }

            // 标记今日完成
            setFlagToday(StatusFlags.FLAG_ANTMEMBER_STICKER)

        } catch (e: Exception) {
            Log.printStackTrace("$TAG stickerAutoCollect err", e)
        }
    }
}
