package fansirsqi.xposed.sesame.task.antMember

import fansirsqi.xposed.sesame.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * 账单拼贴世界（积木世界）子任务：放置贴纸、合成升级、章节领奖与画布同步。
 */
internal object MemberBlockWorldTask {

    private const val TAG = "AntMember"

    internal data class BwCanvas(val chapterId: String, val seasonId: String, val width: Int, val length: Int)

    internal data class BwBlock(
        val recordId: String,
        val configId: String,
        val level: Int,
        val width: Int,
        val length: Int,
        val posX: Int?,
        val posY: Int?
    ) {
        val hasValidPos get() = posX != null && posY != null
    }

    internal data class BwChapter(val id: String, val isCompleted: Boolean, val isRewarded: Boolean)

    internal data class BwHome(
        val canvas: BwCanvas,
        val chapters: List<BwChapter>,
        val pendingBlocks: List<BwBlock>,
        val placedBlocks: List<BwBlock>
    )

    fun run() {
        try {
            var home = queryHome() ?: return
            var attempts = 0
            while (attempts++ < 30) {
                if (Thread.currentThread().isInterrupted) return
                if (home.pendingBlocks.isNotEmpty()) {
                    val block = home.pendingBlocks.first()
                    val pos = findFreePos(home, block) ?: run {
                        Log.runtime(TAG, "账单拼贴世界⏭️无法放置贴纸")
                        return
                    }
                    if (!collectBlock(block.recordId, pos.first, pos.second)) return
                    home = queryHome() ?: return
                    continue
                }
                val mergePair = findMergePair(home)
                if (mergePair != null) {
                    val (main, merged) = mergePair
                    if (!mergeBlocks(main.recordId, listOf(merged.recordId),
                            merged.posX ?: 0, merged.posY ?: 0)) return
                    home = queryHome() ?: return
                    continue
                }
                val chapter = home.chapters.firstOrNull { it.id == home.canvas.chapterId }
                if (chapter != null && chapter.isCompleted && !chapter.isRewarded) {
                    if (!advanceChapter(chapter.id)) return
                    home = queryHome() ?: return
                    continue
                }
                if (home.placedBlocks.any { it.hasValidPos }) {
                    syncCanvas(home)
                }
                Log.runtime(TAG, "账单拼贴世界✅处理完成")
                return
            }
        } catch (e: Exception) {
            Log.printStackTrace("$TAG runBillBlockWorld err", e)
        }
    }

    internal fun findFreePos(home: BwHome, block: BwBlock): Pair<Int, Int>? {
        if (block.width <= 0 || block.length <= 0) return null
        val maxX = home.canvas.width - block.width
        val maxY = home.canvas.length - block.length
        if (maxX < 0 || maxY < 0) return null
        val occupied = mutableSetOf<Pair<Int, Int>>()
        home.placedBlocks.forEach { b ->
            val px = b.posX ?: return@forEach
            val py = b.posY ?: return@forEach
            for (x in px until px + b.width) for (y in py until py + b.length) occupied.add(x to y)
        }
        var best: Pair<Int, Int>? = null
        var bestArea = Int.MAX_VALUE
        for (x in 0..maxX) for (y in 0..maxY) {
            var overlaps = false
            for (dx in 0 until block.width) for (dy in 0 until block.length) {
                if ((x + dx to y + dy) in occupied) { overlaps = true; break }
            }
            if (overlaps) continue
            val area = (x + block.width) * (y + block.length)
            if (area < bestArea) { best = x to y; bestArea = area }
        }
        return best
    }

    internal fun findMergePair(home: BwHome): Pair<BwBlock, BwBlock>? {
        val valid = home.placedBlocks.filter { it.configId.isNotBlank() && it.level > 0 && it.hasValidPos }
        for (i in valid.indices) for (j in i + 1 until valid.size) {
            if (valid[i].configId == valid[j].configId && valid[i].level == valid[j].level) return valid[i] to valid[j]
        }
        return null
    }

    private fun queryHome(): BwHome? {
        val res = JSONObject(AntMemberRpcCall.queryBillBlockWorldHome())
        if (!isSuccess(res)) return null
        val data = res.optJSONObject("data") ?: return null
        val cj = data.optJSONObject("canvas") ?: return null
        val canvas = BwCanvas(
            cj.optString("currentChapterId"),
            cj.optString("seasonId"),
            cj.optInt("canvasWidth"),
            cj.optInt("canvasLength")
        )
        if (canvas.chapterId.isBlank() || canvas.seasonId.isBlank()) return null
        return BwHome(
            canvas,
            chapters = parseChapters(data.optJSONArray("chapterTasks")),
            pendingBlocks = parseBlocks(data.optJSONArray("pendingBlocks"), false),
            placedBlocks = parseBlocks(data.optJSONArray("placedBlocks"), true)
        )
    }

    private fun parseChapters(arr: JSONArray?): List<BwChapter> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val c = arr.optJSONObject(i) ?: return@mapNotNull null
            BwChapter(
                c.optString("chapterId"),
                c.optBoolean("completed") || c.optString("status").uppercase() in setOf("COMPLETED", "REWARDED"),
                c.optString("status").uppercase() == "REWARDED"
            )
        }
    }

    private fun parseBlocks(arr: JSONArray?, includePos: Boolean): List<BwBlock> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val b = arr.optJSONObject(i) ?: return@mapNotNull null
            val rid = b.optString("blockRecordId")
            if (rid.isBlank()) return@mapNotNull null
            BwBlock(
                rid,
                b.optString("blockConfigId"),
                b.optInt("level"),
                b.optInt("width"),
                b.optInt("length"),
                if (includePos && b.has("posX")) b.optInt("posX") else null,
                if (includePos && b.has("posY")) b.optInt("posY") else null
            )
        }
    }

    private fun collectBlock(recordId: String, posX: Int, posY: Int): Boolean {
        val res = JSONObject(AntMemberRpcCall.collectBillBlockWorldBlock(recordId, posX, posY))
        return isSuccess(res).also { if (!it) Log.runtime(TAG, "账单拼贴世界❌放置贴纸失败") }
    }

    private fun mergeBlocks(mainId: String, mergedIds: List<String>, posX: Int, posY: Int): Boolean {
        val res = JSONObject(AntMemberRpcCall.mergeBillBlockWorldBlocks(mainId, mergedIds, posX, posY))
        return isSuccess(res)
    }

    private fun syncCanvas(home: BwHome) {
        val positions = JSONArray()
        home.placedBlocks.filter { it.hasValidPos }.forEach { b ->
            positions.put(JSONObject().put("blockRecordId", b.recordId).put("posX", b.posX).put("posY", b.posY))
        }
        AntMemberRpcCall.syncBillBlockWorldCanvas(home.canvas.seasonId, positions)
    }

    private fun advanceChapter(chapterId: String): Boolean {
        val res = JSONObject(AntMemberRpcCall.advanceBillBlockWorldChapter(chapterId))
        return isSuccess(res)
    }

    private fun isSuccess(res: JSONObject): Boolean =
        res.optBoolean("success") && res.optInt("resultCode", -1) == 200
}
