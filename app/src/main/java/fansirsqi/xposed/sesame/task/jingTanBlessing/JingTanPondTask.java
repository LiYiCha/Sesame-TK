package fansirsqi.xposed.sesame.task.jingTanBlessing;

import org.json.JSONArray;
import org.json.JSONObject;

import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.TimeUtil;

/**
 * 鲸探祈福放生池任务（家园就绪探测、喂鱼、放生锦鲤）。
 */
final class JingTanPondTask {

    private static final String TAG = "JingTanBlessing";
    private static final long HOME_READY_TIMEOUT_MS = 15000L;
    private static final long HOME_READY_INTERVAL_MS = 1000L;

    private JingTanPondTask() {
    }

    /**
     * 执行放生池喂鱼与放生；返回本轮最终解析到的池塘 nftId 供上层缓存。
     */
    static String doPond(String cachedNftId) {
        String nftId = cachedNftId;
        if (nftId == null || nftId.isEmpty()) {
            nftId = waitHomeReadyNftId();
        }
        if (nftId.isEmpty()) {
            Log.runtime("鲸探祈福🐟未获取到池塘 nftId，放生池跳过");
            return "";
        }
        String infoResp = JingTanBlessingRpcCall.queryBlessArtifactInfo(nftId);
        if (!JingTanHelpers.isBizSuccess(infoResp)) {
            Log.runtime("鲸探祈福🐟放生池信息查询失败");
            return nftId;
        }
        JSONObject info;
        try {
            JSONObject jo = new JSONObject(infoResp);
            info = jo.optJSONObject("blessArtifactInfo");
            if (info == null) {
                info = jo;
            }
        } catch (Throwable t) {
            Log.runtime("鲸探祈福🐟放生池信息解析失败");
            return nftId;
        }
        JSONObject feedInfo = info.optJSONObject("feedFishInfo");
        JSONObject freeInfo = info.optJSONObject("freeFishInfo");

        int fed = 0;
        for (int i = 0; i < 20; i++) {
            if (Thread.currentThread().isInterrupted()) {
                break;
            }
            JSONObject item = JingTanHelpers.nextFeedItem(feedInfo);
            if (item == null) {
                break;
            }
            String interactType = item.optString("interactType", "COMMON_FEED_FISH");
            String foodType = item.optString("feedType", "");
            if (foodType.isEmpty()) {
                break;
            }
            String r = JingTanBlessingRpcCall.blessFeedFish(nftId, interactType, foodType);
            JSONObject jo = JingTanHelpers.parseObj(r);
            if (jo == null || !JingTanHelpers.isBizSuccess(jo)) {
                Log.runtime("鲸探祈福🐟喂鱼失败[" + interactType + "/" + foodType + "]（可能 jsonUa 未就绪）");
                break;
            }
            fed++;
            int incr = jo.optInt("goodwillIncr", 0);
            JSONObject nf = jo.optJSONObject("feedFishInfo");
            if (nf != null) {
                feedInfo = nf;
            }
            Log.other("鲸探祈福🐟喂鱼成功[" + foodType + "]善念+" + incr
                    + "（common " + feedInfo.optInt("commonFedNum", 0) + "/" + feedInfo.optInt("commonFeedLimit", 0)
                    + "，farm " + feedInfo.optInt("farmFedNum", 0) + "/" + feedInfo.optInt("farmFeedLimit", 0) + "）");
            if (nf == null) {
                break;
            }
            TimeUtil.sleep(800);
        }
        if (fed == 0) {
            Log.runtime("鲸探祈福🐟今日无可喂鱼次数或喂鱼未成功，跳过喂鱼");
        }

        if (JingTanHelpers.canFreeFish(freeInfo) && freeInfo.optInt("freePropNum", 0) > 0) {
            String[] fish = queryAvailableFishProp();
            String propId = fish[0];
            String fishName = fish[1];
            if (propId.isEmpty()) {
                Log.runtime("鲸探祈福🐟放生池可放生但背包无可放生锦鲤道具，跳过放生");
            } else {
                String fr = JingTanBlessingRpcCall.blessFreeFish(nftId, propId);
                JSONObject fj = JingTanHelpers.parseObj(fr);
                if (JingTanHelpers.isBizSuccess(fj)) {
                    int incr = fj.optInt("goodwillIncr", 0);
                    Log.other("鲸探祈福🐟放生" + (fishName.isEmpty() ? "" : "[" + fishName + "]")
                            + "成功善念+" + incr);
                } else {
                    Log.runtime("鲸探祈福🐟放生锦鲤失败: " + JingTanHelpers.clipValue(fr));
                }
            }
        } else {
            Log.debug("鲸探祈福🐟今日已放生或无可放生次数，跳过放生");
        }
        return nftId;
    }

    /**
     * 从放生池背包取可用于放生的锦鲤 {assetId, assetName}。
     */
    private static String[] queryAvailableFishProp() {
        try {
            String resp = JingTanBlessingRpcCall.pageQueryBlessBackpack();
            JSONObject jo = JingTanHelpers.parseObj(resp);
            if (!JingTanHelpers.isBizSuccess(jo)) {
                Log.debug("鲸探祈福🐟放生背包查询失败: " + JingTanHelpers.clipValue(resp));
                return new String[]{"", ""};
            }
            JSONObject page = jo.optJSONObject("backpackAssetPage");
            JSONArray list = page != null ? page.optJSONArray("backpackAssetList") : null;
            if (list == null) {
                return new String[]{"", ""};
            }
            for (int i = 0; i < list.length(); i++) {
                JSONObject it = list.optJSONObject(i);
                if (it == null || it.optInt("assetQuantity", 0) <= 0) {
                    continue;
                }
                if (!"ARTIFACT_FISH".equals(it.optString("assetType", ""))) {
                    continue;
                }
                JSONObject btn = it.optJSONObject("backpackButton");
                if (btn != null && !btn.optBoolean("clickStatus", true)) {
                    continue;
                }
                String assetId = it.optString("assetId", "");
                if (!assetId.isEmpty()) {
                    return new String[]{assetId, it.optString("assetName", "")};
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
        return new String[]{"", ""};
    }

    /**
     * 轮询 queryCottageOutside 等待「我的家园」数据就绪并返回池塘 nftId；超时或中断返回空串。
     */
    static String waitHomeReadyNftId() {
        long deadline = System.currentTimeMillis() + HOME_READY_TIMEOUT_MS;
        int attempt = 0;
        while (true) {
            if (Thread.currentThread().isInterrupted()) {
                return "";
            }
            attempt++;
            String resp = JingTanBlessingRpcCall.queryCottageOutside();
            String nftId = JingTanHelpers.parsePondNftId(resp);
            if (!nftId.isEmpty()) {
                Log.debug("鲸探祈福🏠我的家园数据就绪(第" + attempt + "次检测)，池塘nftId=" + nftId);
                return nftId;
            }
            if (System.currentTimeMillis() >= deadline) {
                Log.runtime("鲸探祈福🏠我的家园数据等待超时（" + attempt + "次检测），家园相关任务跳过");
                return "";
            }
            TimeUtil.sleep(HOME_READY_INTERVAL_MS);
        }
    }
}
