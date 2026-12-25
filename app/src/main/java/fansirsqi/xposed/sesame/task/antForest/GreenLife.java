
package fansirsqi.xposed.sesame.task.antForest;

import fansirsqi.xposed.sesame.hook.MtopSender;
import fansirsqi.xposed.sesame.util.CoroutineUtils;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.Collections;
import java.util.Map;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.ResChecker;
public class GreenLife {
    public static final String TAG = GreenLife.class.getSimpleName();
    private static final String TMALL_MARKET_LIST_API = "mtop.tmall.play.task.alipay.list.query";
    private static final String TMALL_MARKET_TRIGGER_API = "mtop.tmall.play.task.alipay.trigger";
    private static final String TMALL_MARKET_AWARD_API = "mtop.tmall.play.task.alipay.award";
    private static final String TMALL_MARKET_REFERER = "https://pages.tmall.com/";
    private static final MtopSender.SendConfig TMALL_MARKET_CONFIG =
            new MtopSender.SendConfig(false, false, false, "DEFAULT_AUTH");
    /** 森林集市 */
    public static void ForestMarket(String sourceType) {
        try {
            JSONObject jo = new JSONObject(AntForestRpcCall.consultForSendEnergyByAction(sourceType));
            if (ResChecker.checkRes(TAG + "[consultSend]", jo)) {
                JSONObject data = jo.getJSONObject("data");
                if (data.optBoolean("canSendEnergy", false)) {
                    CoroutineUtils.sleepCompat(1000);
                    jo = new JSONObject(AntForestRpcCall.sendEnergyByAction(sourceType));
                    if (ResChecker.checkRes(TAG + "[sendEnergy]", jo)) {
                        data = jo.getJSONObject("data");
                        if (data.optBoolean("canSendEnergy", false)) {
                            int receivedEnergyAmount = data.getInt("receivedEnergyAmount");
                            Log.forest("集市逛街🛍[获得:能量" + receivedEnergyAmount + "g]");
                        }
                    }
                }
            } else {
                Log.runtime(TAG, jo.getJSONObject("data").getString("resultCode"));
                CoroutineUtils.sleepCompat(300);
            }
        } catch (Throwable t) {
            Log.runtime(TAG, "sendEnergyByAction err:");
            Log.printStackTrace(TAG, t);
        }
    }

    /** 森林集市绿色知识打卡：查询→完成→回查确认 */
    public static void checkIn() {
        try {
            JSONObject jo = new JSONObject(AntForestRpcCall.retrieveCurrentMarketActivity());
            if (!ResChecker.checkRes(TAG + "[checkIn]", jo)) return;
            JSONObject data = jo.optJSONObject("data");
            if (data == null || !data.has("currentActivity")) return;
            JSONObject task = data.optJSONObject("currentTask");
            if (task == null || task.optBoolean("checkInCompleted")) return;
            String taskId = task.optString("taskTemplateId");
            if (taskId.isEmpty()) return;

            CoroutineUtils.sleepCompat(1000);
            JSONObject finish = new JSONObject(AntForestRpcCall.finishCurrentMarketTask(taskId));
            if (!ResChecker.checkRes(TAG + "[finishCheckIn]", finish)) {
                Log.error(TAG, "森林集市打卡失败 raw=" + finish);
                return;
            }
            JSONArray prizes = finish.optJSONObject("data") == null ? null : finish.getJSONObject("data").optJSONArray("prizes");
            StringBuilder names = new StringBuilder();
            if (prizes != null) {
                for (int i = 0; i < prizes.length(); i++) {
                    String name = prizes.optJSONObject(i) == null ? "" : prizes.getJSONObject(i).optString("name");
                    if (!name.isEmpty()) names.append(names.length() == 0 ? name : "、" + name);
                }
            }
            Log.forest("森林集市打卡✅" + (names.length() > 0 ? " 奖励：" + names : ""));

            CoroutineUtils.sleepCompat(1000);
            JSONObject again = new JSONObject(AntForestRpcCall.retrieveCurrentMarketActivity());
            JSONObject againTask = again.optJSONObject("data") == null ? null : again.getJSONObject("data").optJSONObject("currentTask");
            if (againTask != null && !againTask.optBoolean("checkInCompleted")) {
                Log.runtime(TAG, "森林集市打卡回查未确认完成，下轮重试");
            }
        } catch (Throwable t) {
            Log.runtime(TAG, "checkIn err:");
            Log.printStackTrace(TAG, t);
        }
    }

    /** 绿色租赁：查询浏览奖励资格→领取能量→回查 */
    public static void collectRentEnergy() {
        try {
            JSONObject chance = new JSONObject(AntForestRpcCall.checkUserSecondSceneChance());
            if (!ResChecker.checkRes(TAG + "[rentChance]", chance)) return;
            JSONObject resultObject = chance.optJSONObject("resultObject");
            if (resultObject != null && resultObject.has("canSendEnergy") && !resultObject.optBoolean("canSendEnergy")) return;

            CoroutineUtils.sleepCompat(1000);
            JSONObject response = new JSONObject(AntForestRpcCall.generateRentEnergy());
            if (!ResChecker.checkRes(TAG + "[rentEnergy]", response)) return;
            JSONObject genObject = response.optJSONObject("resultObject");
            int amount = genObject != null && genObject.optJSONObject("energyGenerated") != null
                    ? genObject.getJSONObject("energyGenerated").optInt("zulinshangpinliulan", 0) : 0;
            Log.forest(amount > 0 ? "绿色租赁浏览产生能量 " + amount + "g" : "绿色租赁浏览已受理，回查奖励资格");

            CoroutineUtils.sleepCompat(1000);
            JSONObject refreshed = new JSONObject(AntForestRpcCall.checkUserSecondSceneChance());
            ResChecker.checkRes(TAG + "[rentRecheck]", refreshed);
        } catch (Throwable t) {
            Log.runtime(TAG, "collectRentEnergy err:");
            Log.printStackTrace(TAG, t);
        }
    }

    /** 天猫森林集市：按服务端 taskBizType / taskStatus 推进浏览与商品点击任务并领奖 */
    public static void TmallForestMarket() {
        try {
            JSONObject listData = new JSONObject()
                    .put("channelCode", "antForest")
                    .put("sceneId", "8438");
            JSONObject listed = callTmallMarket(TMALL_MARKET_LIST_API, listData);
            JSONArray tasks = extractTmallTasks(listed);
            if (tasks == null || tasks.length() == 0) {
                logTmallMarketFailure(TMALL_MARKET_LIST_API, listed);
                return;
            }
            boolean acted = false;
            for (int i = 0; i < tasks.length(); i++) {
                if (Thread.currentThread().isInterrupted()) return;
                JSONObject task = tasks.optJSONObject(i);
                if (task != null && advanceTmallTask(task)) {
                    acted = true;
                }
            }
            if (acted) {
                JSONObject refreshed = callTmallMarket(TMALL_MARKET_LIST_API, listData);
                JSONArray latest = extractTmallTasks(refreshed);
                StringBuilder summary = new StringBuilder();
                if (latest != null) {
                    for (int i = 0; i < latest.length(); i++) {
                        JSONObject t = latest.optJSONObject(i);
                        if (t == null) continue;
                        if (summary.length() > 0) summary.append("、");
                        String type = t.optString("taskBizType");
                        String status = t.optString("taskStatus");
                        JSONObject progress = t.optJSONObject("taskProgress");
                        int times = progress != null ? progress.optInt("times", -1) : -1;
                        summary.append(type).append("=").append(status).append("(").append(times).append(")");
                    }
                }
                Log.forest("天猫森林集市回查：" + (summary.length() > 0 ? summary : "未返回任务"));
            }
        } catch (Throwable t) {
            if (t instanceof InterruptedException) {
                Thread.currentThread().interrupt();
                return;
            }
            Log.error(TAG, "天猫森林集市执行失败：" + t.getMessage());
        }
    }

    private static JSONObject callTmallMarket(String api, JSONObject data) {
        Map<String, String> headers = Collections.singletonMap("referer", TMALL_MARKET_REFERER);
        MtopSender.Result result = MtopSender.sendWithConfig(
                api, "1.0", data.toString(), false, headers, TMALL_MARKET_CONFIG);
        if (result == null || result.data == null) {
            String reason = result != null && !result.failReason.isEmpty() ? result.failReason : "返回为空";
            Log.runtime(TAG, "天猫森林集市[" + api + "]调用未成功: " + reason);
            return null;
        }
        return result.data;
    }

    private static boolean isTmallSuccess(JSONObject response) {
        JSONArray ret = response.optJSONArray("ret");
        if (ret != null) {
            for (int i = 0; i < ret.length(); i++) {
                if (ret.optString(i).startsWith("SUCCESS::")) return true;
            }
            return false;
        }
        return !response.optString("api").isEmpty() && response.optJSONObject("data") != null;
    }

    private static JSONArray extractTmallTasks(JSONObject response) {
        if (response == null || !isTmallSuccess(response)) return null;
        JSONObject data = response.optJSONObject("data");
        return data != null ? data.optJSONArray("result") : null;
    }

    private static JSONObject extractTmallTask(JSONObject response) {
        if (response == null || !isTmallSuccess(response)) return null;
        JSONObject data = response.optJSONObject("data");
        if (data == null) return null;
        JSONArray result = data.optJSONArray("result");
        if (result != null) return result.optJSONObject(0);
        if (!data.optString("taskId").isEmpty() || !data.optString("taskStatus").isEmpty()) return data;
        JSONObject task = data.optJSONObject("task");
        return task != null ? task : data.optJSONObject("taskInfo");
    }

    private static void logTmallMarketFailure(String api, JSONObject response) {
        if (response == null) return;
        JSONArray retArr = response.optJSONArray("ret");
        StringBuilder ret = new StringBuilder();
        if (retArr != null) {
            for (int i = 0; i < retArr.length(); i++) {
                if (ret.length() > 0) ret.append(",");
                ret.append(retArr.optString(i));
            }
        }
        String message = response.optString("desc");
        if (message.isEmpty()) message = response.optString("message");
        if (message.isEmpty()) message = response.optString("resultDesc");
        Log.runtime(TAG, "天猫森林集市[" + api + "]未返回任务：ret=" + ret + (!message.isEmpty() ? " msg=" + message : ""));
    }

    private static boolean advanceTmallTask(JSONObject task) {
        String type = task.optString("taskBizType");
        String status = task.optString("taskStatus");
        if ("AWARDING".equals(status)) return awardTmallTask(task);
        if ("COMPLETE".equals(status) || "RECEIVED".equals(status) || "DONE".equals(status)) return false;
        if (!"ACCEPTED".equals(status) && !"CURRENT_COMPLETE".equals(status) && !"TODO".equals(status)) {
            Log.runtime(TAG, "天猫森林集市[" + type + "]状态" + status + "未处理");
            return false;
        }
        if (!"VISIT".equals(type) && !"GOODS_CLICK".equals(type)) {
            Log.runtime(TAG, "天猫森林集市[" + type + "]暂无可确认动作");
            return false;
        }
        JSONObject initProgress = task.optJSONObject("taskProgress");
        int lastTimes = initProgress != null ? initProgress.optInt("times", -1) : -1;
        int need = initProgress != null ? initProgress.optInt("needTimes", -1) : -1;
        int max = initProgress != null ? initProgress.optInt("maxTimes", 1) : 1;
        int limit = need > 0 ? need : (max > 0 ? max : ("GOODS_CLICK".equals(type) ? 3 : 1));
        if (limit < 1) limit = 1;
        if (limit > 10) limit = 10;

        JSONObject current = task;
        boolean acted = false;
        int attempts = 0;
        while (attempts < limit) {
            if (Thread.currentThread().isInterrupted()) break;
            JSONObject param = current.optJSONObject("taskQueryParam");
            if (param == null) break;
            JSONObject triggered;
            try {
                triggered = callTmallMarket(TMALL_MARKET_TRIGGER_API, new JSONObject(param.toString()));
            } catch (Throwable t) {
                Log.runtime(TAG, "天猫森林集市[" + type + "]参数解析失败: " + t.getMessage());
                break;
            }
            JSONObject next = extractTmallTask(triggered);
            if (next == null) {
                logTmallMarketFailure(TMALL_MARKET_TRIGGER_API, triggered);
                break;
            }
            acted = true;
            attempts++;
            current = next;
            String nextStatus = current.optString("taskStatus");
            if ("AWARDING".equals(nextStatus)) {
                return awardTmallTask(current) || acted;
            }
            if ("COMPLETE".equals(nextStatus) || "RECEIVED".equals(nextStatus) || "DONE".equals(nextStatus)) {
                return true;
            }
            JSONObject nextProgress = current.optJSONObject("taskProgress");
            int times = nextProgress != null ? nextProgress.optInt("times", -1) : -1;
            if ("VISIT".equals(type) && times <= lastTimes) break;
            if (times >= 0 && lastTimes >= 0 && times <= lastTimes) break;
            if (times >= 0) lastTimes = times;
            if (!"ACCEPTED".equals(nextStatus) && !"CURRENT_COMPLETE".equals(nextStatus) && !"TODO".equals(nextStatus)) {
                break;
            }
            CoroutineUtils.sleepCompat(800);
        }
        return acted;
    }

    private static boolean awardTmallTask(JSONObject task) {
        JSONObject param = task.optJSONObject("taskQueryParam");
        if (param == null) return false;
        JSONObject awarded;
        try {
            awarded = callTmallMarket(TMALL_MARKET_AWARD_API, new JSONObject(param.toString()));
        } catch (Throwable t) {
            Log.runtime(TAG, "天猫森林集市领奖参数解析失败: " + t.getMessage());
            return false;
        }
        JSONObject next = extractTmallTask(awarded);
        if (next == null) {
            logTmallMarketFailure(TMALL_MARKET_AWARD_API, awarded);
            return false;
        }
        String status = next.optString("taskStatus");
        JSONArray rewards = next.optJSONArray("rewards");
        StringBuilder rewardText = new StringBuilder();
        if (rewards != null) {
            for (int i = 0; i < rewards.length(); i++) {
                JSONObject r = rewards.optJSONObject(i);
                JSONObject resObj = r != null ? r.optJSONObject("result") : null;
                String desc = resObj != null ? resObj.optString("amountDesc") : "";
                if (!desc.isEmpty()) {
                    if (rewardText.length() > 0) rewardText.append("、");
                    rewardText.append(desc);
                }
            }
        }
        Log.forest("天猫森林集市" + next.optString("taskBizType") + "领奖回查：" + status
                + (rewardText.length() > 0 ? " 奖励" + rewardText : ""));
        return "COMPLETE".equals(status) || "RECEIVED".equals(status) || "DONE".equals(status);
    }
}
