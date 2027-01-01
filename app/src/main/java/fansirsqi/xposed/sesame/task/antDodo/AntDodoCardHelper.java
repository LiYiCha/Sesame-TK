package fansirsqi.xposed.sesame.task.antDodo;

import java.util.Objects;
import org.json.JSONArray;
import org.json.JSONObject;
import fansirsqi.xposed.sesame.util.GlobalThreadPools;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.ResChecker;
import fansirsqi.xposed.sesame.util.maps.UserMap;

/**
 * 神奇物种卡片赠送、帮好友抽卡与万能卡目标图鉴选择辅助类。
 */
final class AntDodoCardHelper {

    private final AntDodo host;

    AntDodoCardHelper(AntDodo host) {
        this.host = host;
    }

    /**
     * 发送神奇物种卡片
     * @param bookId 卡片图鉴ID
     * @param targetUser 目标用户ID
     */
    void sendAntDodoCard(String bookId, String targetUser) {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.queryBookInfo(bookId));
            if (ResChecker.checkRes(AntDodo.TAG,jo)) {
                JSONArray animalForUserList = jo.getJSONObject("data").optJSONArray("animalForUserList");
                for (int i = 0; i < Objects.requireNonNull(animalForUserList).length(); i++) {
                    JSONObject animalForUser = animalForUserList.getJSONObject(i);
                    int count = animalForUser.getJSONObject("collectDetail").optInt("count");
                    if (count <= 0)
                        continue;
                    JSONObject animal = animalForUser.getJSONObject("animal");
                    for (int j = 0; j < count; j++) {
                        sendCard(animal, targetUser);
                        GlobalThreadPools.sleepCompat(500L);
                    }
                }
            }
        } catch (Throwable th) {
            Log.printStackTrace(AntDodo.TAG, "AntDodo SendAntDodoCard err:",th);
        }
    }
    void sendCard(JSONObject animal, String targetUser) {
        try {
            String animalId = animal.getString("animalId");
            String ecosystem = animal.getString("ecosystem");
            String name = animal.getString("name");
            JSONObject jo = new JSONObject(AntDodoRpcCall.social(animalId, targetUser));
            if (ResChecker.checkRes(AntDodo.TAG,jo)) {
                Log.forest("赠送卡片🦕[" + UserMap.getMaskName(targetUser) + "]#" + ecosystem + "-" + name);
            } else {
                Log.runtime(AntDodo.TAG, "sendCard错误"+jo.getString("resultDesc"));
            }
        } catch (Throwable th) {
            Log.printStackTrace(AntDodo.TAG, "AntDodo SendCard err:",th);
        }
    }
    void collectToFriend() {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.queryFriend());
            if (!ResChecker.checkRes(AntDodo.TAG, jo)) {
                Log.error(AntDodo.TAG, "神奇物种帮好友抽卡失败："+jo.getString("resultDesc"));
                return;
            }

            // 获取可用次数
            int count = 0;
            JSONArray limitList = jo.getJSONObject("data").getJSONObject("extend").getJSONArray("limit");
            for (int i = 0; i < limitList.length(); i++) {
                JSONObject limit = limitList.getJSONObject(i);
                if ("COLLECT_TO_FRIEND".equals(limit.getString("actionCode"))) {
                    // 检查是否有开始时间限制
                    if (limit.has("startTime") && limit.getLong("startTime") > System.currentTimeMillis()) {
                        Log.runtime("神奇物种🦕帮好友抽卡未到开放时间: " + limit.getString("startTimeStr"));
                        return;
                    }
                    count = limit.getInt("leftLimit");
                    break;
                }
            }

            if (count <= 0) {
                Log.runtime("神奇物种🦕帮好友抽卡次数已用完");
                return;
            }

            // 遍历好友列表
            JSONArray friendList = jo.getJSONObject("data").getJSONArray("friends");
            for (int i = 0; i < friendList.length() && count > 0; i++) {
                JSONObject friend = friendList.getJSONObject(i);

                // 跳过今日已帮助的好友
                if (friend.getBoolean("dailyCollect")) {
                    continue;
                }

                String userId = friend.getString("userId");

                // 判断是否应该帮助该好友
                boolean inList = host.collectToFriendList.getValue().contains(userId);
                boolean shouldCollect = (host.collectToFriendType.getValue() == AntDodo.CollectToFriendType.COLLECT) == inList;

                if (!shouldCollect) {
                    continue;
                }

                // 执行抽卡
                jo = new JSONObject(AntDodoRpcCall.collecttarget(userId));
                if (ResChecker.checkRes(AntDodo.TAG, jo)) {
                    String ecosystem = jo.getJSONObject("data").getJSONObject("animal").getString("ecosystem");
                    String name = jo.getJSONObject("data").getJSONObject("animal").getString("name");
                    String userName = UserMap.getMaskName(userId);
                    Log.forest("神奇物种🦕帮好友[" + userName + "]抽卡[" + ecosystem + "]#" + name);
                    count--;
                } else {
                    Log.runtime(AntDodo.TAG, "collecttarget错误"+jo.getString("resultDesc"));
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(AntDodo.TAG, "AntDodo CollectHelpFriend err:",t);
        }
    }


    /**
     * 辅助逻辑：获取万能卡要兑换的精准动物ID
     */
    String getTargetAnimalIdForUniversalCard() {
        try {
            JSONArray allBooks = AntDodo.getAllBookList();
            if (allBooks == null || allBooks.length() == 0) {
                Log.runtime(AntDodo.TAG, "万能卡：未获取到任何图鉴数据");
                return "";
            }

            String targetBookId = "";
            int strategy = host.usePropUNIVERSALCARDType.getValue();

            String currentDoingBookId = "";
            String bestOtherBookId = "";
            double maxOtherRate = -1.0;

            String bestOverallBookId = "";
            double maxOverallRate = -1.0;

            for (int i = 0; i < allBooks.length(); i++) {
                JSONObject book = allBooks.optJSONObject(i); // 使用 opt 防止 null
                if (book == null || isBookFinished(book)) continue;

                JSONObject result = book.optJSONObject("animalBookResult");
                if (result == null) continue;

                String bookId = result.optString("bookId");
                String status = book.optString("bookStatus");

                // --- 进度解析与计算 ---
                String prog = book.optString("collectProgress", "0/0");
                double rate = 0;
                try {
                    String[] p = prog.split("/");
                    if (p.length == 2) {
                        double current = Double.parseDouble(p[0]);
                        double total = Double.parseDouble(p[1]);
                        if (total > 0) {
                            rate = current / total;
                        }
                    }
                } catch (Exception ignored) {}

                // --- 策略分类收集 ---
                // 1. 识别当前正在进行的 (DOING)
                if ("DOING".equals(status)) {
                    currentDoingBookId = bookId;
                } else {
                    // 2. 识别非当前图鉴中进度最高的
                    if (rate > maxOtherRate) {
                        maxOtherRate = rate;
                        bestOtherBookId = bookId;
                    }
                }

                // 3. 识别全局进度最高的
                if (rate > maxOverallRate) {
                    maxOverallRate = rate;
                    bestOverallBookId = bookId;
                }
            }

            // --- 逻辑分支匹配 ---
            if (strategy == AntDodo.UniversalCardUseType.EXCLUDE_CURRENT) {
                targetBookId = bestOtherBookId;
                Log.runtime(AntDodo.TAG, "万能卡策略 [排除当前]: 选中非DOING最高进度图鉴 " + targetBookId);
            }
            else if (strategy == AntDodo.UniversalCardUseType.PRIORITY_MAX_PROGRESS) {
                targetBookId = bestOverallBookId;
                Log.runtime(AntDodo.TAG, "万能卡策略 [进度优先]: 选中全局最高进度图鉴 " + targetBookId);
            }
            else {
                // 模式：所有。优先进行中，进行中已满则选最高进度
                targetBookId = !currentDoingBookId.isEmpty() ? currentDoingBookId : bestOverallBookId;
                Log.runtime(AntDodo.TAG, "万能卡策略 [全部]: 优先进行中图鉴 " + targetBookId);
            }

            if (targetBookId.isEmpty()) return "";

            // --- 查询具体缺失卡片 ---
            String detailJson = AntDodoRpcCall.queryBookInfo(targetBookId);
            JSONObject detailObj = new JSONObject(detailJson);

            // 增加对 detail 接口返回结果的校验
            if (detailObj.optBoolean("success", false) || "SUCCESS".equals(detailObj.optString("resultCode"))) {
                JSONObject data = detailObj.optJSONObject("data");
                JSONArray animals = (data != null) ? data.optJSONArray("animalForUserList") : null;

                if (animals != null) {
                    for (int i = 0; i < animals.length(); i++) {
                        JSONObject item = animals.optJSONObject(i);
                        if (item == null) continue;

                        JSONObject collectDetail = item.optJSONObject("collectDetail");
                        // 只有 collect 为 false 才说明是缺的
                        if (collectDetail != null && !collectDetail.optBoolean("collect", false)) {
                            JSONObject animalInfo = item.optJSONObject("animal");
                            if (animalInfo != null) {
                                String animalId = animalInfo.optString("animalId");
                                String name = animalInfo.optString("name");
                                Log.runtime(AntDodo.TAG, "万能卡目标锁定: " + name + " (" + animalId + ")");
                                return animalId;
                            }
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.runtime(AntDodo.TAG, "万能卡逻辑执行失败: " + e.getMessage());
        }
        return "";
    }


    /**
     * 判断某个图鉴是否已经“完成” (不需要再投入万能卡)
     */
    static boolean isBookFinished(JSONObject book) {
        if (book == null) return true;

        // 1. 优先判断合成状态：如果已经可以合成或者已经合成，则认为该图鉴已完成
        String medalStatus = book.optString("medalGenerationStatus");
        if ("CAN_GENERATE".equals(medalStatus) || "GENERATED".equals(medalStatus)) {
            return true;
        }

        // 2. 判断数字进度：例如 "10/10"
        String progress = book.optString("collectProgress", "");
        if (progress.contains("/")) {
            try {
                String[] parts = progress.split("/");
                if (parts.length == 2) {
                    int current = Integer.parseInt(parts[0].trim());
                    int total = Integer.parseInt(parts[1].trim());
                    return current >= total; // 只要现有的不小于总数，就不需要万能卡
                }
            } catch (Exception e) {
                return false;
            }
        }

        return false;
    }


}
