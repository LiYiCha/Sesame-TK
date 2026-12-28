package fansirsqi.xposed.sesame.task.plantingFlowers;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Locale;

import fansirsqi.xposed.sesame.data.RuntimeInfo;
import fansirsqi.xposed.sesame.model.ModelFields;
import fansirsqi.xposed.sesame.model.ModelGroup;
import fansirsqi.xposed.sesame.model.modelFieldExt.StringModelField;
import fansirsqi.xposed.sesame.task.ModelTask;
import fansirsqi.xposed.sesame.task.TaskCommon;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.TimeUtil;

/**
 * 种花大作战自动任务（含签到、收花豆、除草/虫害/云朵/饲料厂、日常任务、抽奖、加速卡与预约浇水）
 */
public class PlantingFlowers extends ModelTask {

    private static final String TAG = PlantingFlowers.class.getSimpleName();
    private static final String DISPLAY_NAME = "种花大作战";

    private static final long RUN_INTERVAL = 4 * 60 * 60 * 1000L;
    private static final int TASK_TYPE_BLACK_MIN = 17;
    private static final int TASK_TYPE_BLACK_MAX = 25;

    private StringModelField manualToken;

    @Override
    public String getName() {
        return DISPLAY_NAME;
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.OTHER;
    }

    @Override
    public String getIcon() {
        return "PlantingFlowers.png";
    }

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(manualToken = new StringModelField("plantingFlowersManualToken", "种花大作战 | 手动Token(可选)", ""));
        return modelFields;
    }

    @Override
    public boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            return false;
        }
        if (PlantingFlowersRpcCall.isIllegalStopped()) {
            return false;
        }
        long executeTime = RuntimeInfo.getInstance().getLong("plantingFlowers", 0);
        return System.currentTimeMillis() - executeTime >= RUN_INTERVAL;
    }

    @Override
    protected void runJava() {
        try {
            RuntimeInfo.getInstance().put("plantingFlowers", System.currentTimeMillis());

            PlantingFlowersRpcCall.LoginSession session = PlantingFlowersRpcCall.login(manualToken.getValue());
            if (session == null) {
                Log.other(DISPLAY_NAME + " 登录失败，跳过本轮");
                return;
            }
            if (session.uid.isEmpty()) {
                Log.other(DISPLAY_NAME + " 未获取到 uid，日常任务将跳过");
            }

            doNewUserReward(session);
            if (PlantingFlowersRpcCall.isIllegalStopped()) { stoppedByIllegal(); return; }
            collectBeans(session);
            if (PlantingFlowersRpcCall.isIllegalStopped()) { stoppedByIllegal(); return; }
            doTomorrowReward(session);
            if (PlantingFlowersRpcCall.isIllegalStopped()) { stoppedByIllegal(); return; }
            doSignIn(session);
            if (PlantingFlowersRpcCall.isIllegalStopped()) { stoppedByIllegal(); return; }
            doWeeding(session);
            if (PlantingFlowersRpcCall.isIllegalStopped()) { stoppedByIllegal(); return; }
            doCloudReward(session);
            if (PlantingFlowersRpcCall.isIllegalStopped()) { stoppedByIllegal(); return; }
            doBugWormReward(session);
            if (PlantingFlowersRpcCall.isIllegalStopped()) { stoppedByIllegal(); return; }
            doFeedFactory(session);
            if (PlantingFlowersRpcCall.isIllegalStopped()) { stoppedByIllegal(); return; }
            doDailyDraw(session);
            if (PlantingFlowersRpcCall.isIllegalStopped()) { stoppedByIllegal(); return; }
            doTasks(session);
            if (PlantingFlowersRpcCall.isIllegalStopped()) { stoppedByIllegal(); return; }
            doAcceleratorCardTasks(session);
            if (PlantingFlowersRpcCall.isIllegalStopped()) { stoppedByIllegal(); return; }
            doWatering(session);
            if (PlantingFlowersRpcCall.isIllegalStopped()) { stoppedByIllegal(); return; }
            collectBeans(session);
        } catch (Throwable t) {
            Log.printStackTrace(TAG, DISPLAY_NAME + " run err:", t);
        }
    }

    private void stoppedByIllegal() {
        Log.other(DISPLAY_NAME + " 已触发访问限制，今日停止后续任务");
    }

    private void doNewUserReward(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/acceleratorCard/newUserReward", "POST",
                    new JSONObject(), session.token, session.uid);
            if (PlantingFlowersRpcCall.isOk(res)) {
                Log.other(DISPLAY_NAME + " 新人加速卡奖励已领取");
            } else {
                String msg = PlantingFlowersRpcCall.extractMessage(res);
                if (!msg.isEmpty() && !"null".equals(msg)) {
                    Log.runtime(TAG, DISPLAY_NAME + " 新人奖励: " + msg);
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "newUserReward err:", t);
        }
    }

    private void collectBeans(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/collect/goldenBeans", "POST",
                    new JSONObject(), session.token, session.uid);
            if (PlantingFlowersRpcCall.isOk(res)) {
                Log.other(DISPLAY_NAME + " 收取花豆成功");
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "collectBeans err:", t);
        }
    }

    private void doTomorrowReward(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/waterTomorrowReward/query", "GET",
                    null, session.token, session.uid);
            JSONObject obj = PlantingFlowersRpcCall.extractObj(res);
            if (obj == null) {
                return;
            }
            if (obj.optInt("yesterdayFertilizationReward") > 0 && !obj.optBoolean("todayIsReceived")) {
                JSONObject body = new JSONObject();
                body.put("rewardSource", 3);
                JSONObject rewardRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/waterTomorrowReward/receivedFeed", "POST",
                        body, session.token, session.uid);
                if (PlantingFlowersRpcCall.isOk(rewardRes)) {
                    Log.other(DISPLAY_NAME + " 昨日施肥奖励已领取");
                } else {
                    Log.other(DISPLAY_NAME + " 昨日施肥奖励领取失败: " + PlantingFlowersRpcCall.extractMessage(rewardRes));
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "tomorrowReward err:", t);
        }
    }

    private void doSignIn(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/signTask/querySignInStatus", "GET",
                    null, session.token, session.uid);
            JSONObject obj = PlantingFlowersRpcCall.extractObj(res);
            if (obj == null) {
                return;
            }
            if (obj.optBoolean("todayAlreadySign")) {
                Log.runtime(TAG, DISPLAY_NAME + " 今日已签到");
                return;
            }
            JSONObject body = new JSONObject();
            body.put("rewardSource", 3);
            JSONObject signRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/signTask/finish2", "POST",
                    body, session.token, session.uid);
            if (PlantingFlowersRpcCall.isOk(signRes)) {
                Log.other(DISPLAY_NAME + " 签到成功");
            } else {
                Log.other(DISPLAY_NAME + " 签到失败: " + PlantingFlowersRpcCall.extractMessage(signRes));
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "signIn err:", t);
        }
    }

    private void doWeeding(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject body = new JSONObject();
            body.put("taskSource", 1);
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/sendWeedingReward", "POST",
                    body, session.token, session.uid);
            if (PlantingFlowersRpcCall.isOk(res)) {
                Log.other(DISPLAY_NAME + " 除草奖励已领取");
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "weeding err:", t);
        }
    }

    private void doCloudReward(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/cloudRewardConfig", "GET",
                    null, session.token, session.uid);
            JSONArray cloudList = toArrayOrContainerArray(res);
            if (cloudList == null || cloudList.length() == 0) {
                return;
            }
            for (int i = 0; i < cloudList.length(); i++) {
                JSONObject item = cloudList.optJSONObject(i);
                if (item == null || !item.optBoolean("currently") || item.optBoolean("isFinish")) {
                    continue;
                }
                JSONObject body = new JSONObject();
                body.put("rewardType", 4);
                body.put("type", 2);
                JSONObject rewardRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/bugReward", "POST",
                        body, session.token, session.uid);
                Object rewObj = PlantingFlowersRpcCall.extractObjOrArray(rewardRes);
                int feeds = 0;
                if (rewObj instanceof JSONObject) {
                    feeds = ((JSONObject) rewObj).optInt("feeds", 0);
                }
                if (feeds > 0) {
                    Log.other(DISPLAY_NAME + " 收获云朵水滴: +" + feeds + "ml");
                }
                TimeUtil.sleep(600);
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "cloudReward err:", t);
        }
    }

    private void doBugWormReward(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/bugRewardConfig", "GET",
                    null, session.token, session.uid);
            JSONArray bugList = toArrayOrContainerArray(res);
            if (bugList == null || bugList.length() == 0) {
                return;
            }
            for (int i = 0; i < bugList.length(); i++) {
                JSONObject item = bugList.optJSONObject(i);
                if (item == null || !item.optBoolean("currently")) {
                    continue;
                }
                if (item.optInt("rewardNum") <= 0 || item.optBoolean("alreadyFinish")) {
                    continue;
                }
                JSONObject body = new JSONObject();
                body.put("rewardType", 1);
                JSONObject rewardRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/bugReward", "POST",
                        body, session.token, session.uid);
                Object rewObj = PlantingFlowersRpcCall.extractObjOrArray(rewardRes);
                int feeds = 0;
                if (rewObj instanceof JSONObject) {
                    feeds = ((JSONObject) rewObj).optInt("feeds", 0);
                }
                if (feeds > 0) {
                    Log.other(DISPLAY_NAME + " 驱赶小蜜蜂/捉虫: +" + feeds + "ml水滴");
                }
                TimeUtil.sleep(600);
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "bugWormReward err:", t);
        }
    }

    private JSONArray toArrayOrContainerArray(JSONObject res) {
        Object obj = PlantingFlowersRpcCall.extractObjOrArray(res);
        if (obj instanceof JSONArray) {
            return (JSONArray) obj;
        }
        if (obj instanceof JSONObject) {
            return ((JSONObject) obj).optJSONArray("currently");
        }
        return null;
    }

    private void doFeedFactory(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/feedFactory/info", "GET",
                    null, session.token, session.uid);
            JSONObject obj = PlantingFlowersRpcCall.extractObj(res);
            if (obj == null) {
                return;
            }
            int todayCount = obj.optInt("todayCount");
            if (todayCount < 5) {
                long endMs = parseEndTimeMs(obj.optString("endTime", ""));
                if (endMs > 0 && (endMs - System.currentTimeMillis()) <= 1000) {
                    JSONObject body = new JSONObject();
                    body.put("rewardSource", 1);
                    JSONObject rewardRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/feedFactory/reward", "POST",
                            body, session.token, session.uid);
                    Object rewObj = PlantingFlowersRpcCall.extractObjOrArray(rewardRes);
                    if (rewObj instanceof JSONObject) {
                        Log.other(DISPLAY_NAME + " 水滴加工厂生产完成: +" + ((JSONObject) rewObj).optInt("feeds", 0) + "ml水滴");
                    }
                }
            } else {
                Log.runtime(TAG, DISPLAY_NAME + " 饲料厂今日已达上限");
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "feedFactory err:", t);
        }
    }

    private long parseEndTimeMs(String endTime) {
        if (endTime == null || endTime.isEmpty()) {
            return 0;
        }
        try {
            String normalized = endTime.replace("-", "/");
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy/MM/dd HH:mm:ss", Locale.ROOT);
            return sdf.parse(normalized).getTime();
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "endTime 解析失败: " + endTime, t);
            return 0;
        }
    }

    private void doDailyDraw(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/dailyDraw/activity/info", "GET",
                    null, session.token, session.uid);
            JSONObject obj = PlantingFlowersRpcCall.extractObj(res);
            if (obj == null) {
                return;
            }
            int used = obj.optInt("activityUseNumber");
            int max = obj.optInt("activityMaxNumber");
            int remain = max - used;
            if (remain <= 0) {
                return;
            }
            int ok = 0;
            while (remain > 0) {
                JSONObject drawRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/dailyDraw/lottery", "GET",
                        null, session.token, session.uid);
                Object drawObj = PlantingFlowersRpcCall.extractObjOrArray(drawRes);
                if (PlantingFlowersRpcCall.isOk(drawRes) && drawObj instanceof JSONObject) {
                    String prizeName = ((JSONObject) drawObj).optString("awardName", "");
                    if (prizeName.isEmpty()) {
                        prizeName = ((JSONObject) drawObj).optInt("awardPrice", 0) > 0
                                ? ((JSONObject) drawObj).optInt("awardPrice") + "水滴" : "奖励";
                    }
                    Log.other(DISPLAY_NAME + " 扭蛋抽奖成功: 获得 [" + prizeName + "]");
                    ok++;
                    remain--;
                } else {
                    break;
                }
                TimeUtil.sleep(1000);
            }
            if (ok > 0) {
                Log.other(DISPLAY_NAME + " 每日抽奖完成 " + ok + " 次");
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "dailyDraw err:", t);
        }
    }

    private void doTasks(PlantingFlowersRpcCall.LoginSession session) {
        try {
            if (session.uid.isEmpty()) {
                return;
            }
            String listUrl = PlantingFlowersRpcCall.DATA_CENTER_HOST + "/dataCenter/api/task/list?mark=PLANTING_FLOWERS_JJEGG_LIST&uid="
                    + URLEncoder.encode(session.uid, StandardCharsets.UTF_8.name()) + "&versions=2";
            JSONObject res = PlantingFlowersRpcCall.requestApi(listUrl, "GET", null, session.token, session.uid);
            Object dataObj = PlantingFlowersRpcCall.extractObjOrArray(res);
            if (dataObj == null) {
                return;
            }
            String dataCenterUserId = "";
            JSONArray taskList = null;
            if (dataObj instanceof JSONArray) {
                taskList = (JSONArray) dataObj;
            } else if (dataObj instanceof JSONObject) {
                JSONObject dobj = (JSONObject) dataObj;
                dataCenterUserId = dobj.optString("userId", "");
                taskList = dobj.optJSONArray("taskList");
            }
            if (taskList == null || taskList.length() == 0) {
                return;
            }
            int done = 0;
            for (int i = 0; i < taskList.length(); i++) {
                JSONObject task = taskList.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                String taskId = task.optString("id", "");
                if (taskId.isEmpty()) {
                    taskId = task.optString("taskId", "");
                }
                int taskType = task.optInt("taskType");
                if (taskId.isEmpty() || taskType == 0) {
                    continue;
                }
                if (taskType >= TASK_TYPE_BLACK_MIN && taskType <= TASK_TYPE_BLACK_MAX) {
                    continue;
                }
                if (task.optBoolean("alreadyFinish") || task.optBoolean("finished")) {
                    continue;
                }
                JSONObject clickBody = new JSONObject();
                clickBody.put("uid", session.uid);
                clickBody.put("taskId", taskId);
                clickBody.put("mark", "PLANTING_FLOWERS_JJEGG_LIST");
                PlantingFlowersRpcCall.requestApi(PlantingFlowersRpcCall.DATA_CENTER_HOST + "/dataCenter/api/task/click", "POST",
                        clickBody, session.token, session.uid);

                int visitSec = task.optInt("visitSeconds", 2);
                if (visitSec <= 0) {
                    visitSec = 2;
                }
                TimeUtil.sleep(Math.min(visitSec, 3) * 1000L);

                String finishUrl = PlantingFlowersRpcCall.DATA_CENTER_HOST + "/dataCenter/api/task/action/finish?uid="
                        + URLEncoder.encode(session.uid, StandardCharsets.UTF_8.name())
                        + "&taskId=" + URLEncoder.encode(taskId, StandardCharsets.UTF_8.name())
                        + "&mark=" + URLEncoder.encode("PLANTING_FLOWERS_JJEGG_LIST", StandardCharsets.UTF_8.name());
                PlantingFlowersRpcCall.requestApi(finishUrl, "GET", null, session.token, session.uid);
                TimeUtil.sleep(800);

                JSONObject recordBody = new JSONObject();
                recordBody.put("isReward", true);
                recordBody.put("taskId", taskId);
                recordBody.put("taskType", taskType);
                recordBody.put("outUserId", dataCenterUserId);
                recordBody.put("positionMark", "PLANTING_FLOWERS_JJEGG_LIST");
                PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/task/record", "POST",
                        recordBody, session.token, session.uid);
                done++;
            }
            if (done > 0) {
                Log.other(DISPLAY_NAME + " 日常任务完成 " + done + " 个");
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "doTasks err:", t);
        }
    }

    private void doAcceleratorCardTasks(PlantingFlowersRpcCall.LoginSession session) {
        try {
            int[] types = {1, 2, 3};
            for (int type : types) {
                JSONObject body = new JSONObject();
                body.put("type", type);
                body.put("isFinish", false);
                JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/receive/acceleratorCard", "POST",
                        body, session.token, session.uid);
                JSONObject obj = PlantingFlowersRpcCall.extractObj(res);
                if (obj == null) {
                    continue;
                }
                if (obj.optBoolean("state") && !obj.optBoolean("alreadyFinish")) {
                    JSONObject finishBody = new JSONObject();
                    finishBody.put("type", type);
                    finishBody.put("isFinish", true);
                    JSONObject finishRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/receive/acceleratorCard", "POST",
                            finishBody, session.token, session.uid);
                    if (PlantingFlowersRpcCall.isOk(finishRes)) {
                        Log.other(DISPLAY_NAME + " 加速卡任务(type=" + type + ")完成");
                    }
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "acceleratorCardTasks err:", t);
        }
    }

    private void doWatering(PlantingFlowersRpcCall.LoginSession session) {
        try {
            JSONObject dev = queryDevelop(session);
            if (dev == null) {
                Log.other(DISPLAY_NAME + " 获取生长信息失败");
                return;
            }
            logDevelop(dev);
            if (fastCardCount(dev) > 0 && dev.optInt("isWatering") == 1) {
                JSONObject useRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/use/acceleratorCard", "POST",
                        new JSONObject(), session.token, session.uid);
                if (PlantingFlowersRpcCall.isOk(useRes)) {
                    Log.other(DISPLAY_NAME + " 已使用加速卡");
                }
                TimeUtil.sleep(1500);
                dev = queryDevelop(session);
                if (dev == null) {
                    return;
                }
            }
            int waterNum = dev.optInt("numberWater");
            int isWatering = dev.optInt("isWatering");
            long endWaterTime = dev.optLong("endWaterTime");
            if (waterNum >= 100) {
                JSONObject body = new JSONObject();
                body.put("isWaterTomorrow", true);
                JSONObject waterRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/water/coffeeTree", "POST",
                        body, session.token, session.uid);
                if (PlantingFlowersRpcCall.isOk(waterRes)) {
                    Log.other(DISPLAY_NAME + " 浇水成功，等待下一次生长");
                    collectBeans(session);
                    TimeUtil.sleep(1000);
                    JSONObject fresh = queryDevelop(session);
                    if (fresh != null) {
                        isWatering = fresh.optInt("isWatering");
                        endWaterTime = fresh.optLong("endWaterTime");
                    } else {
                        isWatering = 0;
                    }
                } else {
                    Log.other(DISPLAY_NAME + " 浇水失败: " + PlantingFlowersRpcCall.extractMessage(waterRes));
                }
            } else {
                Log.other(DISPLAY_NAME + " 水滴不足(" + waterNum + "/100)，暂不浇水");
            }
            if (isWatering == 1 && endWaterTime > 0) {
                scheduleWater(session, endWaterTime);
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "watering err:", t);
        }
    }

    private JSONObject queryDevelop(PlantingFlowersRpcCall.LoginSession session) {
        JSONObject res = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/coffeeBeans/develop", "GET",
                null, session.token, session.uid);
        return PlantingFlowersRpcCall.extractObj(res);
    }

    private void logDevelop(JSONObject dev) {
        int beans = dev.optInt("goldenBeansNumber");
        if (beans == 0) {
            beans = dev.optInt("numberCoffeeBeans");
        }
        int waterNum = dev.optInt("numberWater");
        int progress = dev.optInt("coffeeBeansProgress");
        int fastCards = fastCardCount(dev);
        Log.other(DISPLAY_NAME + " 花豆:" + beans + "颗 | 水滴:" + waterNum + "ml | 生长进度:" + progress + "% | 加速卡:" + fastCards + "张");
    }

    private int fastCardCount(JSONObject dev) {
        int count = dev.optInt("acceleratorCardNumber");
        if (count == 0) {
            count = dev.optInt("accelerateCard");
        }
        return count;
    }

    private void scheduleWater(PlantingFlowersRpcCall.LoginSession session, long endWaterTime) {
        long execTime = endWaterTime + 5000;
        String id = "PlantingWater|" + (session.uid.isEmpty() ? session.token : session.uid) + "|" + endWaterTime;
        if (hasChildTask(id)) {
            return;
        }
        addChildTask(new ChildModelTask(id, "PLANTING_WATER", () -> {
            try {
                Log.other(DISPLAY_NAME + " 预约浇水触发");
                PlantingFlowersRpcCall.LoginSession newSession = PlantingFlowersRpcCall.login(manualToken.getValue());
                if (newSession == null) {
                    Log.other(DISPLAY_NAME + " 预约浇水登录失败");
                    return;
                }
                JSONObject dev = queryDevelop(newSession);
                if (dev == null) {
                    return;
                }
                if (dev.optInt("numberWater") >= 100) {
                    JSONObject body = new JSONObject();
                    body.put("isWaterTomorrow", true);
                    JSONObject waterRes = PlantingFlowersRpcCall.requestApi("/plantingFlowers/api/water/coffeeTree", "POST",
                            body, newSession.token, newSession.uid);
                    if (PlantingFlowersRpcCall.isOk(waterRes)) {
                        Log.other(DISPLAY_NAME + " 预约浇水成功");
                        collectBeans(newSession);
                    } else {
                        Log.other(DISPLAY_NAME + " 预约浇水失败: " + PlantingFlowersRpcCall.extractMessage(waterRes));
                    }
                } else {
                    Log.other(DISPLAY_NAME + " 预约时水滴不足: " + dev.optInt("numberWater") + "/100");
                }
            } catch (Throwable t) {
                Log.printStackTrace(TAG, "预约浇水异常:", t);
            }
        }, execTime));
        Log.other(DISPLAY_NAME + " 已预约浇水(吸收结束触发)");
    }
}
