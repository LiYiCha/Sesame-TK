package fansirsqi.xposed.sesame.task.jingTanBlessing;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Calendar;

import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.TimeUtil;

/**
 * 鲸探祈福挂签与静心室子任务（聚宝阁供位领取、烧香、法器互动）。
 */
final class JingTanRoomTask {

    private JingTanRoomTask() {
    }

    static void doHangStick() {
        Log.debug("鲸探祈福🎏挂签功能未实现，跳过");
    }

    static boolean doMeditation() {
        String roomResp = JingTanBlessingRpcCall.queryCottageRoom();
        if (!JingTanHelpers.isBizSuccess(roomResp)) {
            Log.runtime("鲸探祈福🎐静心室信息查询失败: " + JingTanHelpers.clipValue(roomResp));
            return false;
        }
        JSONObject jo = JingTanHelpers.parseObj(roomResp);
        int treasureClaimed = doTreasureRoomClaim(jo);
        boolean burned = doBurnIncense(jo);
        JSONObject room = jo != null ? jo.optJSONObject("cottageMediationRoom") : null;
        JSONArray artifacts = room != null ? room.optJSONArray("artifactList") : null;
        if (artifacts == null || artifacts.length() == 0) {
            Log.runtime("鲸探祈福🎐静心室无可用法器，跳过");
            return burned || treasureClaimed > 0;
        }
        int ok = 0;
        boolean enableArtifactInteract = false;
        for (int i = 0; enableArtifactInteract && i < artifacts.length(); i++) {
            if (Thread.currentThread().isInterrupted()) {
                break;
            }
            JSONObject it = artifacts.optJSONObject(i);
            if (it == null) {
                continue;
            }
            String type = it.optString("artifactType", "");
            String nftId = it.optString("nftId", "");
            String name = "MUYU".equals(type) ? "敲一敲" : ("ROSARY".equals(type) ? "盘一盘" : type);
            if (type.isEmpty() || nftId.isEmpty()) {
                Log.debug("鲸探祈福🎐" + name + "缺少 nftId 跳过");
                continue;
            }
            String infoResp = JingTanBlessingRpcCall.queryBlessArtifactInfo(type, nftId);
            if (!JingTanHelpers.isBizSuccess(infoResp)) {
                Log.debug("鲸探祈福🎐" + name + "信息查询失败: " + JingTanHelpers.clipValue(infoResp));
                continue;
            }
            JSONObject info = JingTanHelpers.parseObj(infoResp);
            JSONObject infoObj = info != null ? info.optJSONObject("blessArtifactInfo") : null;
            JSONObject rule = infoObj != null ? infoObj.optJSONObject("interactionRule") : null;
            if (rule == null && info != null) {
                rule = info.optJSONObject("interactionRule");
            }
            int curGoodwill = rule != null ? rule.optInt("curGoodwill", -1) : -1;
            int goodwillLimit = rule != null ? rule.optInt("goodwillLimit", -1) : -1;
            int curTimes = rule != null ? rule.optInt("curTimes", 0) : 0;
            if (curGoodwill >= 0 && goodwillLimit > 0 && curGoodwill >= goodwillLimit) {
                Log.runtime("鲸探祈福🎐" + name + "今日善念已达上限(" + curGoodwill + "/" + goodwillLimit
                        + "，已互动" + curTimes + "次)，跳过");
                continue;
            }
            int playTimes = JingTanHelpers.nextMilestoneDelta(rule, type);
            if (playTimes <= 0) {
                Log.runtime("鲸探祈福🎐" + name + "已过全部奖励档(curTimes=" + curTimes
                        + ")，无下一善念奖励，跳过");
                continue;
            }
            int seq = (int) (Math.random() * Integer.MAX_VALUE);
            int playMs = playTimes * 635;
            String r = JingTanBlessingRpcCall.blessPlayArtifact(
                    nftId, playTimes, 1, playMs, "HEARTBEAT", seq);
            if (JingTanHelpers.isBizSuccess(r)) {
                JSONObject rj = JingTanHelpers.parseObj(r);
                int incr = rj != null ? rj.optInt("goodwillIncr", 0) : 0;
                int cur = rj != null ? rj.optInt("curGoodwill", -1) : -1;
                int lim = rj != null ? rj.optInt("goodwillLimit", -1) : -1;
                int times = rj != null ? rj.optInt("curTimes", -1) : -1;
                if (incr > 0) {
                    ok++;
                    Log.other("鲸探祈福🎐" + name + "完成(" + playTimes + "次)，善念+" + incr
                            + "（" + cur + "/" + lim + "，累计" + times + "次）");
                } else {
                    Log.runtime("鲸探祈福🎐" + name + "无善念增量（" + cur + "/" + lim
                            + "，累计" + times + "次，已达今日上限或未到奖励档）");
                }
                TimeUtil.sleep(500);
                int endMs = 800 + (int) (Math.random() * 1200);
                String endResp = JingTanBlessingRpcCall.blessPlayArtifact(
                        nftId, 0, 0, endMs, "END_UP", (int) (Math.random() * Integer.MAX_VALUE));
                if (!JingTanHelpers.isBizSuccess(endResp)) {
                    Log.debug("鲸探祈福🎐" + name + "END_UP收尾失败: " + JingTanHelpers.clipValue(endResp));
                }
            } else {
                Log.debug("鲸探祈福🎐" + name + "互动失败: " + JingTanHelpers.clipValue(r));
            }
            TimeUtil.sleep(1500);
        }
        if (ok == 0) {
            Log.debug("鲸探祈福🎐静心室法器互动未实现，已跳过（仅烧香）");
        }
        return ok > 0 || burned || treasureClaimed > 0;
    }

    static int doTreasureRoomClaim(JSONObject roomResp) {
        if (roomResp == null) {
            return 0;
        }
        JSONObject treasure = roomResp.optJSONObject("cottageTreasureRoom");
        JSONArray shelves = treasure != null ? treasure.optJSONArray("treasureShelves") : null;
        if (shelves == null || shelves.length() == 0) {
            return 0;
        }
        JSONArray claimList = new JSONArray();
        try {
            for (int i = 0; i < shelves.length(); i++) {
                JSONObject shelf = shelves.optJSONObject(i);
                if (shelf == null) {
                    continue;
                }
                String shelfId = shelf.optString("shelfId", "");
                JSONArray slots = shelf.optJSONArray("shelfSlots");
                if (slots == null || shelfId.isEmpty()) {
                    continue;
                }
                for (int j = 0; j < slots.length(); j++) {
                    JSONObject slot = slots.optJSONObject(j);
                    if (slot == null || slot.optInt("unclaimedGoodwill", 0) <= 0) {
                        continue;
                    }
                    claimList.put(new JSONObject()
                            .put("shelfId", shelfId)
                            .put("slotIndex", slot.optInt("slotIndex", 0)));
                }
            }
        } catch (Throwable ignored) {
        }
        if (claimList.length() == 0) {
            return 0;
        }
        String resp = JingTanBlessingRpcCall.batchClaimSlotsGoodWill(claimList);
        if (!JingTanHelpers.isBizSuccess(resp)) {
            Log.debug("鲸探祈福🏺聚宝阁供位领取失败: " + JingTanHelpers.clipValue(resp));
            return 0;
        }
        JSONObject parsed = JingTanHelpers.parseObj(resp);
        int incr = parsed != null ? parsed.optInt("goodwillIncr", 0) : 0;
        Log.other("鲸探祈福🏺聚宝阁供位领取" + claimList.length() + "个，善念+" + incr);
        return incr > 0 ? incr : 1;
    }

    static boolean doBurnIncense(JSONObject roomResp) {
        if (roomResp == null) {
            return false;
        }
        JSONObject center = roomResp.optJSONObject("cottageCenter");
        if (center == null) {
            return false;
        }
        if (center.optBoolean("hasBurnIncense", false)) {
            Log.runtime("鲸探祈福🏠今日已烧香，跳过");
            return false;
        }
        int start = center.optInt("burnIncenseStartTime", 0);
        int end = center.optInt("burnIncenseEndTime", 24);
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        if (hour < start || hour >= end) {
            Log.runtime("鲸探祈福🏠当前不在烧香时段(" + start + "-" + end + "点)，跳过");
            return false;
        }
        String r = JingTanBlessingRpcCall.blessBurnIncense();
        if (JingTanHelpers.isBizSuccess(r)) {
            JSONObject rj = JingTanHelpers.parseObj(r);
            int incr = rj != null ? rj.optInt("goodwillIncr", 0) : 0;
            Log.other("鲸探祈福🏠烧香成功，善念+" + incr);
            return true;
        }
        Log.debug("鲸探祈福🏠烧香失败: " + JingTanHelpers.clipValue(r));
        return false;
    }
}
