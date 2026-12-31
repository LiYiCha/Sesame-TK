package fansirsqi.xposed.sesame.task.jingTanBlessing;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import fansirsqi.xposed.sesame.entity.UserEntity;
import fansirsqi.xposed.sesame.task.antForest.AntForestRpcCall;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.TimeUtil;
import fansirsqi.xposed.sesame.util.maps.UserMap;

/**
 * 鲸探祈福好友授权、好友榜拉取与拜访互动子任务。
 */
final class JingTanFriendVisitTask {

    private static final String TAG = "JingTanBlessing";

    static final int DEFAULT_VISIT_PLAY_TIMES = 9;
    static final int VISIT_CLEAN_TIMES = 1;
    static final boolean ENABLE_GUEST_PLAY_SUBMIT = false;
    static final int FRIEND_RANK_PAGE_SIZE = 10;
    static final int FRIEND_RANK_MAX_PAGES = 20;

    private final Map<String, String> alipayNickNames = new HashMap<>();
    private final Map<String, String> alipayAvatars = new HashMap<>();

    static class VisitFriend {
        final String uid;
        final String alipayUid;
        String name;
        String avatar;

        VisitFriend(String uid, String alipayUid, String name, String avatar) {
            this.uid = uid;
            this.alipayUid = alipayUid;
            this.name = name == null ? "" : name;
            this.avatar = avatar == null ? "" : avatar;
        }

        String display() {
            return name.isEmpty() ? uid : name;
        }
    }

    /**
     * 检查并补齐「允许读取支付宝好友列表」授权。
     */
    static void ensureAlipayFriendAuth() {
        try {
            String resp = JingTanBlessingRpcCall.queryCottageOutsideAsync();
            JSONObject jo = JingTanHelpers.parseObj(resp);
            if (!JingTanHelpers.isBizSuccess(jo)) {
                Log.debug("鲸探祈福🔐好友列表授权状态查询失败: " + JingTanHelpers.clipValue(resp));
                return;
            }
            boolean auth = jo.optBoolean("alipayFriendAuth", true);
            if (auth) {
                Log.debug("鲸探祈福🔐支付宝好友列表已授权");
                return;
            }
            Log.runtime("鲸探祈福🔐未授权读取支付宝好友列表(alipayFriendAuth=false)，尝试自动授权");
            String r = JingTanBlessingRpcCall.updateUserInfoAuth();
            if (JingTanHelpers.isBizSuccess(r)) {
                Log.other("鲸探祈福🔐支付宝好友列表授权成功");
            } else {
                Log.runtime("鲸探祈福🔐支付宝好友列表授权失败: " + JingTanHelpers.clipValue(r));
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }

    void doVisitFriend() {
        List<VisitFriend> friends = queryVisitFriendUids();
        if (friends.isEmpty()) {
            Log.runtime("鲸探祈福👣好友列表无可拜访好友（均为已祈福/送祝福未开通），跳过拜访");
            return;
        }
        Log.runtime("鲸探祈福👣好友列表待拜访" + friends.size() + "位");
        int visited = 0, cleaned = 0, played = 0, playGoodwill = 0, fed = 0, feedGoodwill = 0;
        boolean playRiskBlocked = false;
        boolean playPauseLogged = false;
        for (VisitFriend friend : friends) {
            if (Thread.currentThread().isInterrupted()) {
                Log.runtime("鲸探祈福👣任务已中断，停止后续好友拜访");
                break;
            }
            visited++;
            String friendUid = friend.uid;
            Log.debug("鲸探祈福👣去拜访好友(" + visited + "/" + friends.size() + ") " + friend.display());
            JSONObject scene = null;
            String interactScene = "";
            String sceneResp = JingTanBlessingRpcCall.queryGuestInteractScene(friendUid);
            if (JingTanHelpers.isBizSuccess(sceneResp)) {
                JSONObject jo = JingTanHelpers.parseObj(sceneResp);
                scene = jo != null ? jo.optJSONObject("guestInteractScene") : null;
                if (scene != null) {
                    interactScene = scene.optString("interactScene", "");
                }
            }
            boolean cleanScene = interactScene.contains("CleanRoom");
            JSONObject root;
            JSONObject pondInfo = null;
            JSONObject rule;
            JSONObject userInfo;
            if (cleanScene) {
                String roomResp = JingTanBlessingRpcCall.queryGuestCottageRoom(friendUid);
                if (!JingTanHelpers.isBizSuccess(roomResp)) {
                    Log.runtime("鲸探祈福👣进入好友小屋失败[" + friend.display() + "]");
                    TimeUtil.sleep(500);
                    continue;
                }
                root = JingTanHelpers.parseObj(roomResp);
                rule = root != null ? root.optJSONObject("interactionRule") : null;
                userInfo = root != null ? root.optJSONObject("userInfo") : null;
            } else {
                String outsideResp = JingTanBlessingRpcCall.queryGuestCottageOutside(friendUid, friend.avatar);
                if (!JingTanHelpers.isBizSuccess(outsideResp)) {
                    Log.runtime("鲸探祈福👣进入好友家园失败[" + friend.display() + "]");
                    TimeUtil.sleep(500);
                    continue;
                }
                root = JingTanHelpers.parseObj(outsideResp);
                pondInfo = root != null ? root.optJSONObject("pondInfo") : null;
                rule = pondInfo != null ? pondInfo.optJSONObject("interactionRule") : null;
                if (rule == null && root != null) {
                    rule = root.optJSONObject("interactionRule");
                }
                userInfo = root != null ? root.optJSONObject("userInfo") : null;
            }
            if (userInfo != null) {
                String nick = userInfo.optString("nickname", "");
                if (!nick.isEmpty() && friend.name.isEmpty()) {
                    friend.name = nick;
                }
                String av = userInfo.optString("avatar", "");
                if (!av.isEmpty()) {
                    friend.avatar = av;
                }
            }
            String disp = friend.display();
            boolean canClean = rule != null && rule.has("canClean")
                    ? rule.optBoolean("canClean", false)
                    : (scene != null && scene.optBoolean("canClean", false));
            boolean canPlay = rule != null && rule.has("canPlay")
                    ? rule.optBoolean("canPlay", false)
                    : (scene != null && scene.optBoolean("canPlay", false));
            int playLeft = rule != null && rule.has("playLeftNum")
                    ? rule.optInt("playLeftNum", 0)
                    : (canPlay ? 1 : 0);
            int playTimes = DEFAULT_VISIT_PLAY_TIMES;
            if (rule != null && rule.has("finishPlayTime")) {
                playTimes = rule.optInt("finishPlayTime", DEFAULT_VISIT_PLAY_TIMES);
            } else if (scene != null && scene.has("finishPlayTime")) {
                playTimes = scene.optInt("finishPlayTime", DEFAULT_VISIT_PLAY_TIMES);
            }
            if (playTimes <= 0) {
                playTimes = DEFAULT_VISIT_PLAY_TIMES;
            }
            String friendPondNftId = "";
            JSONObject friendGrow = pondInfo != null ? pondInfo.optJSONObject("friendGrowInfo") : null;
            if (friendGrow == null && pondInfo != null) {
                friendGrow = pondInfo.optJSONObject("growInfo");
            }
            if (friendGrow != null) {
                friendPondNftId = friendGrow.optString("nftId", "");
            }
            boolean canFeedFish = rule != null && rule.has("canFeedFish")
                    ? rule.optBoolean("canFeedFish", false)
                    : (scene != null && scene.optBoolean("canFeedFish", false));
            int feedLeft = rule != null ? rule.optInt("feedFishLeftNum", 0) : 0;
            String feedFoodType = JingTanHelpers.pickGuestFeedFoodType(rule);

            int cleanIncr = 0;
            int cleanTimes = 0;
            boolean shouldClean = cleanScene || (interactScene.isEmpty() && canClean);
            if (shouldClean && canClean) {
                for (int attempt = 0; attempt < VISIT_CLEAN_TIMES; attempt++) {
                    String r = JingTanBlessingRpcCall.blessGuestCottageClean(friendUid);
                    JSONObject jo = JingTanHelpers.parseObj(r);
                    if (!JingTanHelpers.isBizSuccess(jo)) {
                        int code = jo != null ? jo.optInt("bizStatusCode", 0) : 0;
                        Log.debug("鲸探祈福🧹好友[" + disp + "]清扫失败 code=" + code + " " + JingTanHelpers.clipValue(r));
                        TimeUtil.sleep(800);
                        continue;
                    }
                    int incr = jo.optInt("goodwillIncr", 0);
                    cleanTimes++;
                    cleanIncr += incr;
                    cleaned++;
                    Log.debug("鲸探祈福🧹好友[" + disp + "]清扫成功，善念+" + incr);
                    TimeUtil.sleep(800);
                }
            }

            int playIncr = 0;
            boolean playSuccess = false;
            boolean shouldPlay = interactScene.isEmpty() ? canPlay : !cleanScene;
            if (shouldPlay && canPlay && !ENABLE_GUEST_PLAY_SUBMIT) {
                if (!playPauseLogged) {
                    playPauseLogged = true;
                    Log.debug("鲸探祈福👣点水面自动提交已暂停（避免758304触发账号风控）");
                }
            } else if (shouldPlay && canPlay && playRiskBlocked) {
                Log.debug("鲸探祈福👣好友[" + disp + "]本轮点水面已停止，跳过剩余好友点水面");
            } else if (shouldPlay && canPlay) {
                int playMs = Math.max(2800, playTimes * (350 + (int) (Math.random() * 1300)));
                int seq = new Random().nextInt();
                String pr = JingTanBlessingRpcCall.blessGuestPlayArtifact(
                        friendUid, playTimes, playMs, seq, JingTanHelpers.normalizePlayAvatar(friend.avatar));
                if (pr == null || pr.isEmpty()) {
                    playRiskBlocked = true;
                    Log.debug("鲸探祈福👣未检测到已打开的鲸探H5页面，本轮跳过点水面（不拉起页面、不发请求）");
                } else {
                    JSONObject pj = JingTanHelpers.parseObj(pr);
                    if (JingTanHelpers.isBizSuccess(pj)) {
                        playIncr = pj.optInt("goodwillIncr", 0);
                        playSuccess = true;
                        played++;
                        playGoodwill += playIncr;
                        Log.debug("鲸探祈福👣好友[" + disp + "]点水面成功(playTimes=" + playTimes
                                + ",playMs=" + playMs + ")，善念+" + playIncr);
                    } else {
                        int code = pj != null ? pj.optInt("bizStatusCode", 0) : 0;
                        Log.debug("鲸探祈福👣好友[" + disp + "]点水面失败 code=" + code + " " + JingTanHelpers.clipValue(pr));
                        if (code == 758304) {
                            playRiskBlocked = true;
                            Log.runtime("鲸探祈福👣点水面返回758304，本轮停止继续点水面（避免连续触发风控）");
                        }
                    }
                }
                TimeUtil.sleep(800);
            } else if (cleanScene && interactScene.contains("CleanRoom")) {
                Log.debug("鲸探祈福👣好友[" + disp + "]场景=" + interactScene + "，仅清扫不点水面");
            }

            int feedIncr = 0;
            if (!cleanScene && canFeedFish && feedLeft > 0
                    && !friendPondNftId.isEmpty() && !feedFoodType.isEmpty()) {
                String fr = JingTanBlessingRpcCall.blessGuestFeedFish(
                        friendUid, friendPondNftId, "COMMON_FEED_FISH", feedFoodType);
                if (JingTanHelpers.isBizSuccess(fr)) {
                    JSONObject fj = JingTanHelpers.parseObj(fr);
                    feedIncr = fj != null ? fj.optInt("goodwillIncr", 0) : 0;
                    if (feedIncr > 0) {
                        fed++;
                        feedGoodwill += feedIncr;
                    }
                } else {
                    Log.debug("鲸探祈福👣好友[" + disp + "]喂鱼失败: " + JingTanHelpers.clipValue(fr));
                }
                TimeUtil.sleep(800);
            }

            StringBuilder acts = new StringBuilder();
            if (cleanTimes > 0) {
                acts.append("清扫成功善念+").append(cleanIncr);
            }
            if (playSuccess) {
                if (acts.length() > 0) {
                    acts.append("，");
                }
                acts.append("点水面").append(playTimes).append("次善念+").append(playIncr);
            }
            if (feedIncr > 0) {
                if (acts.length() > 0) {
                    acts.append("，");
                }
                acts.append("喂鱼[").append(feedFoodType).append("]善念+").append(feedIncr);
            }
            if (acts.length() > 0 && (cleanIncr > 0 || playIncr > 0 || feedIncr > 0)) {
                Log.other("鲸探祈福👣拜访好友[" + disp + "]" + acts);
            } else if (acts.length() > 0) {
                Log.runtime("鲸探祈福👣拜访好友[" + disp + "]" + acts
                        + "（今日善念次数已用完，已标记已祈福）");
            } else {
                Log.debug("鲸探祈福👣好友[" + disp + "]未完成(canClean=" + canClean
                        + ",canPlay=" + canPlay + ",playLeftNum=" + playLeft
                        + ",canFeedFish=" + canFeedFish + ",feedFishLeftNum=" + feedLeft
                        + ",foodType=" + feedFoodType + ",nftId=" + friendPondNftId + ")");
            }
            TimeUtil.sleep(500);
        }
        Log.runtime("鲸探祈福👣好友列表处理完毕：拜访" + visited + "位，清扫" + cleaned + "位，点水面"
                + played + "位(善念+" + playGoodwill + ")，喂鱼" + fed + "次(善念+" + feedGoodwill + ")");
    }

    private List<VisitFriend> queryVisitFriendUids() {
        List<VisitFriend> friends = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        JSONArray alipayUids = queryAlipayFriendUids();
        if (alipayUids.length() == 0) {
            return friends;
        }
        int total = 0, alreadyInteracted = 0, sendWish = 0, otherSkipped = 0;
        try {
            for (int page = 1; page <= FRIEND_RANK_MAX_PAGES; page++) {
                if (Thread.currentThread().isInterrupted()) {
                    break;
                }
                String resp = JingTanBlessingRpcCall.pageQueryBlessFriendRank(
                        alipayUids, page, FRIEND_RANK_PAGE_SIZE);
                if (!JingTanHelpers.isBizSuccess(resp)) {
                    Log.debug("鲸探祈福👣好友榜第" + page + "页查询失败: " + JingTanHelpers.clipValue(resp));
                    break;
                }
                JSONObject jo = JingTanHelpers.parseObj(resp);
                JSONArray arr = jo != null ? jo.optJSONArray("friendList") : null;
                if (arr == null || arr.length() == 0) {
                    break;
                }
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject it = arr.optJSONObject(i);
                    if (it == null) {
                        continue;
                    }
                    String id = it.optString("userId", "");
                    if (id.isEmpty() || !seen.add(id)) {
                        continue;
                    }
                    total++;
                    String alipayUid = it.optString("alipayUserId", "");
                    String name = alipayNickNames.get(alipayUid);
                    String avatar = alipayAvatars.get(alipayUid);
                    String disp = (name == null || name.isEmpty()) ? id : name;
                    String friendType = it.optString("friendType", "");
                    boolean bBlessUser = it.optBoolean("bBlessUser", false);
                    boolean bBlessV2User = it.optBoolean("bBlessV2User", false);
                    boolean hasInteract = it.optBoolean("hasInteract", false);
                    boolean blessFriend = "BLESS_FRIEND".equals(friendType) || (bBlessUser && bBlessV2User);
                    if (!blessFriend) {
                        sendWish++;
                        Log.debug("鲸探祈福👣跳过送祝福/未开通好友[" + disp + "](friendType=" + friendType
                                + ",bBlessUser=" + bBlessUser + ",bBlessV2User=" + bBlessV2User + ")");
                        continue;
                    }
                    if (hasInteract) {
                        alreadyInteracted++;
                        continue;
                    }
                    if (!bBlessUser || !bBlessV2User) {
                        otherSkipped++;
                        Log.debug("鲸探祈福👣跳过好友[" + disp + "](friendType=" + friendType
                                + ",bBlessUser=" + bBlessUser + ",bBlessV2User=" + bBlessV2User
                                + ",hasInteract=" + hasInteract + ")");
                        continue;
                    }
                    friends.add(new VisitFriend(id, alipayUid, name, avatar));
                }
                if (!jo.optBoolean("hasNext", false)) {
                    break;
                }
                TimeUtil.sleep(300);
            }
            Log.runtime("鲸探祈福👣好友榜识别：共" + total + "位，去拜访" + friends.size()
                    + "位，已祈福" + alreadyInteracted + "位，送祝福/未开通" + sendWish
                    + "位" + (otherSkipped > 0 ? "，其他跳过" + otherSkipped + "位" : ""));
            if (friends.isEmpty()) {
                String resp2 = JingTanBlessingRpcCall.queryGuideInteractFriend("cottage", alipayUids);
                if (JingTanHelpers.isBizSuccess(resp2)) {
                    JSONObject root = JingTanHelpers.parseObj(resp2);
                    JSONObject bf = root != null ? root.optJSONObject("blessFriend") : null;
                    String id = bf != null ? bf.optString("userId", "") : "";
                    String alipayUid = bf != null ? bf.optString("alipayUserId", "") : "";
                    if (!id.isEmpty()) {
                        friends.add(new VisitFriend(id, alipayUid,
                                alipayNickNames.get(alipayUid), alipayAvatars.get(alipayUid)));
                    }
                } else {
                    Log.debug("鲸探祈福👣引导好友查询失败: " + JingTanHelpers.clipValue(resp2));
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
        return friends;
    }

    private JSONArray queryAlipayFriendUids() {
        JSONArray arr = new JSONArray();
        alipayNickNames.clear();
        alipayAvatars.clear();
        try {
            String selfUid = UserMap.currentUid;
            Set<String> seenUids = new HashSet<>();
            try {
                for (UserEntity user : UserMap.getUserEntityCollection()) {
                    if (user == null) {
                        continue;
                    }
                    String uid = user.getUserId();
                    if (uid == null || uid.isEmpty() || uid.equals(selfUid)) {
                        continue;
                    }
                    String name = user.getShowName();
                    if (name == null || name.isEmpty()) {
                        name = user.getNickName();
                    }
                    if (name != null && !name.isEmpty()) {
                        alipayNickNames.put(uid, name);
                    }
                    if (arr.length() >= 1000) {
                        break;
                    }
                    if (seenUids.add(uid)) {
                        arr.put(uid);
                    }
                }
            } catch (Throwable t) {
                Log.printStackTrace(TAG, t);
            }
            if (arr.length() > 0) {
                Log.debug("鲸探祈福👣支付宝好友uid数=" + arr.length());
                return arr;
            }
            String resp = AntForestRpcCall.queryFriendsEnergyRanking();
            if (resp == null || resp.isEmpty()) {
                return arr;
            }
            JSONObject jo = new JSONObject(resp);
            JSONArray list = jo.optJSONArray("totalDatas");
            if (list == null) {
                list = jo.optJSONArray("friendRanking");
            }
            if (list != null) {
                for (int i = 0; i < list.length() && arr.length() < 500; i++) {
                    JSONObject it = list.optJSONObject(i);
                    if (it == null) {
                        continue;
                    }
                    String uid = it.optString("userId", "");
                    if (uid.isEmpty() || uid.equals(selfUid)) {
                        continue;
                    }
                    if (seenUids.add(uid)) {
                        arr.put(uid);
                    }
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
        return arr;
    }
}
