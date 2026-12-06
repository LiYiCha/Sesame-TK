package fansirsqi.xposed.sesame.task.otherTask;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import fansirsqi.xposed.sesame.data.Status;
import fansirsqi.xposed.sesame.hook.RequestManager;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.TaskBlacklist;
import fansirsqi.xposed.sesame.util.maps.UserMap;
import fansirsqi.xposed.sesame.util.TimeUtil;

/**
 * 余额宝体验金任务
 */
public class YebExpGold extends BaseCommTask {
    private static final String TAG = "余额宝体验金🌭";

    /** MAIN_QUERY 源任务 forward 固定 appletId 与版本 */
    private static final String MAIN_QUERY_APPLET_ID = "AP12183159";
    private static final int MAIN_QUERY_TASK_VERSION = 2;
    /** 签到 playId */
    private static final String SIGN_IN_PLAY_ID = "PLAY102253251";
    /** queryMain 渠道信息 */
    private static final String CH_INFO = "ch_url-https://render.alipay.com/p/yuyan/180020010001282160/index.html";
    /** queryMain 任务策略 */
    private static final String TASK_STRATEGY_CODE = "YEB_TRIAL_ASSET_TASK_BLOCK_REC";
    /** 兑换活动参数 */
    private static final String EXCHANGE_CAMP_ID = "CP152735172";
    private static final String EXCHANGE_PRIZE_ID = "PZ1144215101";

    private static final String SOURCE_PROMO = "PROMO";
    private static final String SOURCE_MAIN = "MAIN";

    private static final String FLAG_SIGN = "yebExpGold::sign";
    private static final String FLAG_EXCHANGE = "yebExpGold::exchange";
    /** 存在未确认的子动作时，当日完成标记延后置位，允许当天稍后重试 */
    private boolean pendingConfirmation = false;
    private static final String FLAG_VOUCHER = "yebExpGold::voucherConvertDone";
    private static final String FLAG_TASK_PREFIX = "yebExpGold::task:";

    private int executeIntervalInt;

    /**
     * 任务条目：来源 + 原始任务 JSON
     *
     * @param fingerprint title|link|prizeIds 指纹
     */
        private record TaskEntry(String taskId, String title, String source, JSONObject task,
                                 String fingerprint) {
    }

    @Override
    protected void handle() throws JSONException {
    }

    // ==================== 入口 ====================

    public void handle(int interval) {
        this.executeIntervalInt = interval;
        if (Status.hasFlagToday(CompletedKeyEnum.YebExpGold.name())) {
            return;
        }
        pendingConfirmation = false;
        try {
            boolean handledTask = false;
            List<String> manualTaskTitles = new ArrayList<>();

            // 签到（独立查询 expGold.index，并使用 expGold.sign 签到）
            boolean signHandled = trySignIn(manualTaskTitles);
            // 优先执行 expGold.index 首页任务组
            handledTask = handleExpGoldIndexTasks(manualTaskTitles) || handledTask;

            // ===== 第1轮：主查询 → 任务处理 =====
            JSONObject mainResponse = queryMain(false, null);
            if (!isSuccess(mainResponse)) {
                Log.error(TAG, "余额宝体验金任务查询失败: " + getErrorDesc(mainResponse));
                // 主查询也失败时尝试凭证处理（可能只有券可用）
                handleYebExpGoldCertVouchers();
                return;
            }

            JSONObject resultData = mainResponse.optJSONObject("resultData");
            if (resultData == null) {
                Log.error(TAG, "余额宝体验金任务查询失败: resultData 缺失");
                return;
            }

            if (signHandled) {
                handledTask = true;
            }

            // 双源任务归并执行
            handledTask = handleTasksDualSource(resultData, manualTaskTitles) || handledTask;

            // ===== 第2轮：刷新 → claimPending → 兑换 → 凭证使用 =====
            mainResponse = queryMain(false, null);
            if (isSuccess(mainResponse)) {
                resultData = mainResponse.optJSONObject("resultData");
                handledTask = claimCompleteList(resultData) || handledTask;
                handledTask = handleExchange(resultData) || handledTask;
                handledTask = handleYebExpGoldCertVouchers() || handledTask;
            } else {
                Log.error(TAG, "余额宝体验金任务刷新失败: " + getErrorDesc(mainResponse));
            }

            // ===== 兜底：激活未激活的体验金 =====
            yebTrialAsset();

            if (!handledTask && manualTaskTitles.isEmpty()) {
                Log.other(TAG, "余额宝体验金任务: 本轮未确认任务或兑换进展");
            }
            if (!manualTaskTitles.isEmpty()) {
                Log.other("余额宝体验金任务待手动完成: " + String.join("、", manualTaskTitles));
            }

            // 流程正常走完后标记今日完成，避免白天轮询重复空跑与刷屏；存在未确认子动作时延后
            if (!pendingConfirmation) {
                Status.setFlagToday(CompletedKeyEnum.YebExpGold.name());
            }
        } catch (Throwable th) {
            Log.printStackTrace(TAG, "余额宝体验金运行异常:", th);
            TimeUtil.sleep(this.executeIntervalInt);
        }
    }

    // ==================== 新版 expGold.index / expGold.sign 协议 ====================

    private JSONObject parseJsonSafe(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        try {
            return new JSONObject(raw);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private JSONObject queryExpGoldIndex(int modeFlag) {
        String res = RequestManager.requestString(
                "com.alipay.yebscenebff.needle.expGold.index",
                "[{\"modeFlag\":" + modeFlag + "}]");
        return parseJsonSafe(res);
    }

    private boolean handleExpGoldIndexTasks(List<String> manualTaskTitles) {
        boolean handled = false;
        try {
            JSONObject indexResp = queryExpGoldIndex(4);
            if (!isSuccess(indexResp)) return false;
            JSONObject result = indexResp.optJSONObject("result");
            if (result == null) return false;
            JSONObject taskConfig = result.optJSONObject("config") == null ? null
                    : result.optJSONObject("config").optJSONObject("taskConfig");
            JSONObject taskList = result.optJSONObject("taskList");
            if (taskConfig == null || taskList == null || !taskList.optBoolean("success", false)) {
                return false;
            }
            String playEntrance = taskConfig.optString("playEntrance");
            String triggerCode = taskConfig.optString("triggerCompleteTaskCode");
            String queryCode = taskConfig.optString("queryCompleteTaskCode");
            if (playEntrance.isEmpty() || triggerCode.isEmpty() || queryCode.isEmpty()) {
                return false;
            }
            JSONArray tasks = taskList.optJSONObject("data") == null ? null
                    : taskList.optJSONObject("data").optJSONArray("taskDetailList");
            if (tasks == null) return false;

            for (int i = 0; i < tasks.length(); i++) {
                JSONObject task = tasks.optJSONObject(i);
                if (task == null) continue;
                String taskId = task.optString("taskId");
                String title = task.optString("title", taskId);
                String status = task.optString("taskStatus", "");
                if (taskId.isEmpty() || "SIGN".equalsIgnoreCase(task.optString("taskType"))) continue;
                if ("RECEIVE_SUCCESS".equalsIgnoreCase(status) || "COMPLETED".equalsIgnoreCase(status)) {
                    Status.setFlagToday(FLAG_TASK_PREFIX + taskId);
                    continue;
                }
                if (Status.hasFlagToday(FLAG_TASK_PREFIX + taskId) || TaskBlacklist.isTaskInBlacklist(title)) {
                    continue;
                }
                if ("NOT_DONE".equalsIgnoreCase(status) || "TODO".equalsIgnoreCase(status)) {
                    JSONObject compArgs = new JSONObject()
                            .put("context", new JSONObject())
                            .put("outBizNo", taskId + "-" + System.currentTimeMillis())
                            .put("playActionCode", triggerCode)
                            .put("playEntrance", playEntrance)
                            .put("taskId", taskId);
                    String compRaw = RequestManager.requestString(
                            "com.alipay.yebscenebff.promosdk2024.task.complete",
                            new JSONArray().put(compArgs).toString());
                    JSONObject compResp = parseJsonSafe(compRaw);
                    if (!isSuccess(compResp)) {
                        Log.error(TAG, "体验金 index 任务提交失败[" + title + "]: " + compRaw);
                        continue;
                    }
                    Thread.sleep(600);
                    JSONObject qArgs = new JSONObject()
                            .put("playActionCode", queryCode)
                            .put("playEntrance", playEntrance)
                            .put("taskId", taskId);
                    String qRaw = RequestManager.requestString(
                            "com.alipay.yebscenebff.promosdk2024.task.queryCompleteTaskByTaskId",
                            new JSONArray().put(qArgs).toString());
                    JSONObject qResp = parseJsonSafe(qRaw);
                    if (isSuccess(qResp)) {
                        Log.other(TAG, "完成任务[" + title + "]");
                        Status.setFlagToday(FLAG_TASK_PREFIX + taskId);
                        handled = true;
                    } else {
                        Log.error(TAG, "体验金 index 任务确认失败[" + title + "]: " + qRaw);
                        manualTaskTitles.add(title);
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Throwable t) {
            Log.error(TAG, "处理体验金 index 任务异常: " + t.getMessage());
        }
        return handled;
    }

    // ==================== 签到 ====================

    private boolean trySignIn(List<String> manualTaskTitles) {
        try {
            if (Status.hasFlagToday(FLAG_SIGN)) {
                return false;
            }
            JSONObject indexResp = queryExpGoldIndex(2);
            if (!isSuccess(indexResp)) {
                Log.error(TAG, "余额宝体验金签到查询失败: " + getErrorDesc(indexResp));
                return false;
            }
            JSONObject signObj = indexResp.optJSONObject("result") == null ? null
                    : indexResp.optJSONObject("result").optJSONObject("sign");
            if (signObj == null || !signObj.optBoolean("success", false) || signObj.optBoolean("degraded", false)) {
                Log.error(TAG, "余额宝体验金签到组件不可用: " + indexResp);
                return false;
            }
            JSONObject signData = signObj.optJSONObject("data");
            Boolean canSign = signData != null && signData.has("canSign") ? signData.optBoolean("canSign") : null;
            if (Boolean.FALSE.equals(canSign)) {
                Status.setFlagToday(FLAG_SIGN);
                return false;
            }
            JSONObject todaySign = findTodaySignItem(indexResp);
            String signStatus = todaySign != null && todaySign.optJSONObject("signInfo") != null
                    ? todaySign.optJSONObject("signInfo").optString("signStatus").toUpperCase() : "";
            if ("SIGNED".equals(signStatus)) {
                Status.setFlagToday(FLAG_SIGN);
                return false;
            }
            String amount = signData != null ? signData.optString("prizeAmountFormat", "") : "";
            String title = amount.isEmpty() ? "余额宝体验金签到" : "余额宝体验金签到(" + amount + "元)";
            if (TaskBlacklist.isTaskInBlacklist(title)) {
                Log.error(TAG, "任务在自动跳过列表(黑名单)中，跳过[" + title + "]");
                Status.setFlagToday(FLAG_SIGN);
                return false;
            }
            String signRaw = RequestManager.requestString(
                    "com.alipay.yebscenebff.needle.expGold.sign",
                    "[null]");
            JSONObject signResponse = parseJsonSafe(signRaw);
            if (!isSuccess(signResponse)) {
                Log.error(TAG, "余额宝体验金签到失败: " + (signResponse != null ? getErrorDesc(signResponse) : signRaw));
                manualTaskTitles.add(title);
                return false;
            }
            logSignInRewards(amount, signResponse);
            // 回查签到状态：确认 canSign 为 false 或 signStatus 为 SIGNED
            boolean confirmed = false;
            JSONObject confirmedItem = findTodaySignItem(signResponse);
            if (confirmedItem != null && confirmedItem.optJSONObject("signInfo") != null
                    && "SIGNED".equalsIgnoreCase(confirmedItem.optJSONObject("signInfo").optString("signStatus"))) {
                confirmed = true;
            } else {
                JSONObject refreshed = queryExpGoldIndex(2);
                JSONObject refreshedSign = refreshed == null || refreshed.optJSONObject("result") == null ? null
                        : refreshed.optJSONObject("result").optJSONObject("sign");
                if (isSuccess(refreshed) && refreshedSign != null && refreshedSign.optBoolean("success", false)
                        && !refreshedSign.optBoolean("degraded", false)
                        && refreshedSign.optJSONObject("data") != null
                        && !refreshedSign.optJSONObject("data").optBoolean("canSign", true)) {
                    confirmed = true;
                }
            }
            if (confirmed) {
                Status.setFlagToday(FLAG_SIGN);
            } else {
                pendingConfirmation = true;
                Log.error(TAG, "余额宝体验金签到推送成功但未回查确认，稍后重试");
            }
            return confirmed;
        } catch (Throwable th) {
            TimeUtil.sleep(this.executeIntervalInt);
            return false;
        }
    }

    private static JSONObject findTodaySignItem(JSONObject resultData) {
        JSONObject signInData = resultData.optJSONObject("signInData");
        JSONArray list = signInData == null ? null : signInData.optJSONArray("list");
        if (list == null) {
            return null;
        }
        for (int i = 0; i < list.length(); i++) {
            JSONObject item = list.optJSONObject(i);
            if (item == null) {
                continue;
            }
            JSONObject signInfo = item.optJSONObject("signInfo");
            String signDateDesc = signInfo == null ? "" : signInfo.optString("signDateDesc");
            if ("TODAY".equals(signDateDesc) || item.optString("displayDate").contains("今天")) {
                return item;
            }
        }
        return null;
    }

    private void logSignInRewards(String fallbackAmount, JSONObject response) {
        try {
            JSONObject rd = response.optJSONObject("resultData");
            rd = rd == null ? null : rd.optJSONObject("resultData");
            JSONArray prizeOrderList = rd == null ? null : rd.optJSONArray("prizeOrderDTOList");
            if (prizeOrderList != null && prizeOrderList.length() > 0) {
                for (int i = 0; i < prizeOrderList.length(); i++) {
                    JSONObject order = prizeOrderList.optJSONObject(i);
                    if (order == null) continue;
                    JSONObject memo = order.optJSONObject("customMemo");
                    String amount = memo == null ? "" : memo.optString("PRIZE_AMOUNT");
                    String unit = memo == null ? "" : memo.optString("PRIZE_UNIT");
                    String prizeName = order.optString("prizeName");
                    String rewardText;
                    if (!amount.isEmpty()) {
                        rewardText = amount + (unit.isEmpty() ? "元" : unit);
                    } else if (!prizeName.isEmpty()) {
                        rewardText = prizeName;
                    } else if (!fallbackAmount.isEmpty()) {
                        rewardText = fallbackAmount + "元";
                    } else {
                        rewardText = "成功";
                    }
                    Log.other("余额宝体验金💰[签到成功]#" + rewardText);
                }
                return;
            }
            Log.other("余额宝体验金💰[签到成功]#" + (fallbackAmount.isEmpty() ? "成功" : fallbackAmount + "元"));
        } catch (Throwable ignored) {
        }
    }

    // ==================== 双源任务 ====================

    private boolean handleTasksDualSource(JSONObject resultData, List<String> manualTaskTitles) {
        try {
            // 收集手动完成任务标题（供日志输出）
            collectManualTasks(resultData, manualTaskTitles);

            Map<String, List<TaskEntry>> groups = new LinkedHashMap<>();

            // PROMO 源：promosdk2024.task.query
            JSONObject promoResponse = new JSONObject(RequestManager.requestString(
                    "com.alipay.yebpromobff.promosdk2024.task.query",
                    "[{\"needTriggerPrize\":false,\"playActionCode\":\"TASK_LIST_CONSULT\",\"playEntrance\":\"HYQ_TASK_LIST_ENTRANCE_2\"}]"));
            if (!isSuccess(promoResponse)) {
                Log.error(TAG, "余额宝体验金任务列表查询失败: " + getErrorDesc(promoResponse));
            } else {
                JSONObject promoResult = promoResponse.optJSONObject("result");
                JSONArray taskDetailList = promoResult == null ? null : promoResult.optJSONArray("taskDetailList");
                if (taskDetailList != null) {
                    for (int i = 0; i < taskDetailList.length(); i++) {
                        JSONObject task = taskDetailList.optJSONObject(i);
                        if (task != null) {
                            mergeTask(groups, task, SOURCE_PROMO);
                        }
                    }
                }
            }

            // MAIN 源：queryMain 响应树内递归收集带状态的任务节点
            collectTasks(resultData, groups, SOURCE_MAIN);

            boolean handled = false;
            for (List<TaskEntry> group : groups.values()) {
                TaskEntry action = pickAction(group);
                if (action == null || action.title.isEmpty()) continue;
                if (isGroupHandledToday(group)) continue;
                if (TaskBlacklist.isTaskInBlacklist(action.title)) {
                    Log.error(TAG, "任务在自动跳过列表(黑名单)中，跳过[" + action.title + "]");
                    markGroupHandled(group);
                    continue;
                }
                String status = runStatus(action.task);
                if (!"not_done".equals(status) && !"not_sign".equals(status) && !"sign".equals(status)) {
                    continue;
                }
                if (tryExecuteTask(action, group, status, action.title)) {
                    handled = true;
                } else {
                    manualTaskTitles.add(action.title);
                    markGroupHandled(group);
                }
                TimeUtil.sleep(500L);
            }

            // 领奖闭环：taskData.completeList
            handled = claimCompleteList(resultData, groups) || handled;

            return handled;
        } catch (Throwable th) {
            TimeUtil.sleep(this.executeIntervalInt);
            return false;
        }
    }

    /** 收集主查询中标记为手动完成的任务标题 */
    private static void collectManualTasks(JSONObject resultData, List<String> manualTaskTitles) {
        if (resultData == null) return;
        collectManualTasksRecursive(resultData, manualTaskTitles);
    }

    private static void collectManualTasksRecursive(Object node, List<String> manualTaskTitles) {
        if (node instanceof JSONObject obj) {
            String taskId = obj.optString("taskId").trim();
            if (!taskId.isEmpty() && hasTrackableStatus(obj)) {
                String status = runStatus(obj);
                if (!"complete".equals(status) && !"".equals(status)) {
                    String title = getTaskTitle(obj, taskId);
                    if (!title.isEmpty() && !manualTaskTitles.contains(title)) {
                        manualTaskTitles.add(title);
                    }
                }
            }
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                collectManualTasksRecursive(obj.opt(keys.next()), manualTaskTitles);
            }
        } else if (node instanceof JSONArray arr) {
            for (int i = 0; i < arr.length(); i++) {
                collectManualTasksRecursive(arr.opt(i), manualTaskTitles);
            }
        }
    }

    private boolean tryExecuteTask(TaskEntry entry, List<TaskEntry> group, String status, String title) {
        try {
            JSONObject response = executeTask(entry, status);
            if (isActionSuccess(response)) {
                logRewards(title, response);
                markGroupHandled(group);
                return true;
            }
            // 按源回查任务状态
            JSONObject verified = queryTaskByEntry(entry);
            if (verified != null && isTaskReceived(verified)) {
                Log.other("余额宝体验金🍿[" + title + "]已完成");
                markGroupHandled(group);
                return true;
            }
            Log.error(TAG, "余额宝体验金任务领取失败[" + title + "]: " + getErrorDesc(response));
            return false;
        } catch (Throwable th) {
            return false;
        }
    }

    /** 按源分发执行：PROMO → promosdk2024.task.complete；MAIN → promosdk.index.forward（固定 appletId） */
    private JSONObject executeTask(TaskEntry entry, String status) {
        if (SOURCE_PROMO.equals(entry.source)) {
            try {
                return new JSONObject(RequestManager.requestString(
                        "com.alipay.yebpromobff.promosdk2024.task.complete",
                        "[{\"appName\":\"yebpromobff\",\"outBizNo\":\"" + entry.taskId + "-" + System.currentTimeMillis()
                                + "-\",\"playActionCode\":\"TASK_COMPLETE\",\"playEntrance\":\"HYQ_TASK_LIST_ENTRANCE_2\",\"taskId\":\""
                                + entry.taskId + "\"}]"));
            } catch (JSONException e) {
                return null;
            }
        }
        // MAIN 源：not_sign/sign → task.trigger，其余 → task.complete
        String path = ("not_sign".equals(status) || "sign".equals(status)) ? "task.trigger" : "task.complete";
        return forwardTask(entry.taskId, path);
    }

    /** MAIN 源任务统一走 promosdk.index.forward，appletId 固定 AP12183159、version 2 */
    private JSONObject forwardTask(String taskId, String path) {
        try {
            JSONObject params = new JSONObject();
            params.put("appletId", MAIN_QUERY_APPLET_ID);
            params.put("taskId", taskId);
            params.put("version", MAIN_QUERY_TASK_VERSION);
            return new JSONObject(RequestManager.requestString("com.alipay.yebscenebff.promosdk.index.forward",
                    "[{\"params\":" + params + ",\"path\":\"" + path + "\"}]"));
        } catch (JSONException e) {
            return null;
        }
    }

    /** 按源回查任务：PROMO → queryTaskByTaskId；MAIN → queryMain(queryComplete=true, taskId) 定向查询 */
    private JSONObject queryTaskByEntry(TaskEntry entry) {
        try {
            if (SOURCE_PROMO.equals(entry.source)) {
                JSONObject response = new JSONObject(RequestManager.requestString(
                        "com.alipay.yebpromobff.promosdk2024.task.queryTaskByTaskId",
                        "[{\"appName\":\"yebpromobff\",\"playActionCode\":\"TASK_STATUS_QUERY\",\"playEntrance\":\"HYQ_TASK_LIST_ENTRANCE_2\",\"taskId\":\""
                                + entry.taskId + "\"}]"));
                if (!isSuccess(response)) return null;
                JSONObject result = response.optJSONObject("result");
                JSONArray taskDetailList = result == null ? null : result.optJSONArray("taskDetailList");
                if (taskDetailList == null) return null;
                for (int i = 0; i < taskDetailList.length(); i++) {
                    JSONObject task = taskDetailList.optJSONObject(i);
                    if (task != null && entry.taskId.equals(task.optString("taskId").trim())) {
                        return task;
                    }
                }
                return null;
            }
            // MAIN 源
            JSONObject response = queryMain(true, entry.taskId);
            if (response == null) return null;
            return findTaskByIdInNode(response.optJSONObject("resultData"), entry.taskId);
        } catch (Throwable th) {
            return null;
        }
    }

    /** 领奖闭环：处理 queryMain 响应中已完成待领取的任务（第2轮刷新后调用） */
    private boolean claimCompleteList(JSONObject resultData) {
        if (resultData == null) return false;
        Map<String, List<TaskEntry>> groups = new LinkedHashMap<>();
        // 重新收集一次 MAIN 源任务以便归并匹配
        collectTasks(resultData, groups, SOURCE_MAIN);
        return claimCompleteList(resultData, groups);
    }

    /** 领奖闭环：处理 queryMain 响应中已完成待领取的任务 */
    private boolean claimCompleteList(JSONObject resultData, Map<String, List<TaskEntry>> groups) {
        if (resultData == null) return false;
        try {
            JSONObject taskData = resultData.optJSONObject("taskData");
            JSONArray completeList = taskData == null ? null : taskData.optJSONArray("completeList");
            if (completeList == null) return false;
            boolean claimed = false;
            for (int i = 0; i < completeList.length(); i++) {
                JSONObject rewardItem = completeList.optJSONObject(i);
                if (rewardItem == null) continue;
                String rawTaskId = rewardItem.optString("taskId").trim();
                if (rawTaskId.isEmpty()) continue;

                String title = getCompletedTitle(rewardItem, null, rawTaskId);
                List<TaskEntry> group = findGroupForRewardItem(rawTaskId, rewardItem, groups);

                if (group != null && isGroupHandledToday(group)) continue;
                if (TaskBlacklist.isTaskInBlacklist(title)) {
                    Log.error(TAG, "任务在自动跳过列表(黑名单)中，跳过[" + title + "]");
                    continue;
                }

                TaskEntry action = group == null ? null : pickAction(group);
                String actionTaskId = action == null || action.taskId.isEmpty() ? rawTaskId : action.taskId;

                // 已完成待领奖：PROMO → task.complete；MAIN → task.trigger
                JSONObject response;
                if (action != null && SOURCE_PROMO.equals(action.source)) {
                    response = new JSONObject(RequestManager.requestString(
                            "com.alipay.yebpromobff.promosdk2024.task.complete",
                            "[{\"appName\":\"yebpromobff\",\"outBizNo\":\"" + actionTaskId + "-" + System.currentTimeMillis()
                                    + "-\",\"playActionCode\":\"TASK_COMPLETE\",\"playEntrance\":\"HYQ_TASK_LIST_ENTRANCE_2\",\"taskId\":\""
                                    + actionTaskId + "\"}]"));
                } else {
                    response = forwardTask(actionTaskId, "task.trigger");
                }

                if (isActionSuccess(response)) {
                    logRewards(title, response);
                    if (group != null) {
                        markGroupHandled(group);
                    } else {
                        Status.setFlagToday(FLAG_TASK_PREFIX + rawTaskId);
                    }
                    claimed = true;
                } else {
                    JSONObject verified = queryTaskByEntry(new TaskEntry(actionTaskId, title,
                            action != null ? action.source : SOURCE_MAIN, null, ""));
                    if (verified != null && isTaskReceived(verified)) {
                        Log.other("余额宝体验金🍿[" + title + "]已完成");
                        if (group != null) {
                            markGroupHandled(group);
                        } else {
                            Status.setFlagToday(FLAG_TASK_PREFIX + rawTaskId);
                        }
                        claimed = true;
                    } else {
                        Log.error(TAG, "余额宝体验金任务领取失败[" + title + "]");
                    }
                }
                TimeUtil.sleep(500L);
            }
            return claimed;
        } catch (Throwable th) {
            return false;
        }
    }

    // ==================== 兑换 ====================

    /** 余额兑换 + 激活（固定活动参数，subThreshold 门槛判断） */
    private boolean handleExchange(JSONObject resultData) {
        try {
            if (Status.hasFlagToday(FLAG_EXCHANGE)) return false;
            if (resultData == null) return false;

            String balanceText = resultData.optString("balance");
            double balance;
            try {
                balance = Double.parseDouble(balanceText);
            } catch (NumberFormatException e) {
                return false;
            }
            if (balance <= 0.0d) {
                Status.setFlagToday(FLAG_EXCHANGE);
                return false;
            }
            double threshold = optDouble(resultData, "subThreshold");
            if (threshold > 0.0d && balance < threshold) {
                Log.other("余额宝体验金未达兑换门槛: 当前" + balanceText + "，最低需" + threshold);
                Status.setFlagToday(FLAG_EXCHANGE);
                return false;
            }

            String bizOrderNo = UserMap.getCurrentUid() + System.currentTimeMillis();
            JSONObject exchangeResponse = new JSONObject(RequestManager.requestString(
                    "com.alipay.yebscenebff.expgold.index.exchange",
                    "[{\"bizOrderNo\":\"" + bizOrderNo + "\",\"campId\":\"" + EXCHANGE_CAMP_ID
                            + "\",\"exchangeAmount\":\"" + balanceText + "\",\"prizeId\":\"" + EXCHANGE_PRIZE_ID + "\"}]"));
            JSONObject exchangeResult = exchangeResponse.optJSONObject("result");
            String couponId = exchangeResult == null ? "" : exchangeResult.optString("equityNo");
            if (couponId.isEmpty()) {
                Log.error(TAG, "余额宝体验金兑换成功但缺少激活凭证");
                return false;
            }
            JSONObject activeResponse = new JSONObject(RequestManager.requestString(
                    "alipay.yebprod.promo.yebTrial.active",
                    "[{\"couponId\":\"" + couponId + "\",\"equityType\":\"voucher\",\"type\":\"YEB_TRIAL\"}]"));
            String amountText = balanceText;
            JSONObject amountObj = activeResponse.optJSONObject("amount");
            if (amountObj != null && amountObj.opt("amount") != null) {
                amountText = amountObj.opt("amount").toString();
            }
            String confirmDate = activeResponse.optString("confirmDate");
            String profitDate = activeResponse.optString("profitDate");
            StringBuilder extra = new StringBuilder();
            if (!confirmDate.isEmpty()) extra.append("[确认:").append(confirmDate).append("]");
            if (!profitDate.isEmpty()) extra.append("[收益:").append(profitDate).append("]");
            Log.other("余额宝体验金💰[兑换激活]#" + amountText + "元" + extra);
            Status.setFlagToday(FLAG_EXCHANGE);
            return true;
        } catch (Throwable th) {
            TimeUtil.sleep(this.executeIntervalInt);
            return false;
        }
    }

    /**
     * 余额宝体验金凭证自动使用，while 循环持续转换所有待使用凭证，
     * 每次转换后回查验证库存真的减少，防止服务端假成功导致白跑。
     */
    private boolean handleYebExpGoldCertVouchers() {
        try {
            if (Status.hasFlagToday(FLAG_VOUCHER)) return false;

            // 1. 查询当前可用凭证数量
            JSONObject queryResponse = new JSONObject(RequestManager.requestString(
                    "alipay.yebprod.query.queryYebTrialCertVoucher",
                    "[{\"component\":\"PROMO_ACTIVITY\",\"sortType\":\"drawTime\",\"source\":\"QIANAPP\"," +
                            "\"voucherTemplateIdList\":[\"202312260007300180780087H5IR\",\"2026011300073001807800H1558H\"]}]"));
            
            Integer pendingCount = (isSuccess(queryResponse)) ? getVoucherCount(queryResponse) : null;
            // 若查询返回数量为0或查询未匹配模板，执行一次兑换探测，避免漏领新模板卡包券
            boolean isDirectProbe = (pendingCount == null || pendingCount == 0);
            int remaining = isDirectProbe ? 1 : pendingCount;
            boolean handled = false;

            // 2. while 循环：不断转换直到没有待使用券
            while (remaining > 0) {
                JSONObject convertResponse = new JSONObject(RequestManager.requestString(
                        "com.alipay.yebscenebff.needle.yebExpGoldVoucherConvert",
                        "[{\"convertType\":\"all\",\"isShowExchangeModal\":true}]"));

                // 判断 convertResults 中是否有 fulfilled + value.success 的结果
                if (!isVoucherConvertSuccess(convertResponse)) {
                    String msg = convertResponse.optString("message", "");
                    String desc = getErrorDesc(convertResponse);
                    // 服务端返回“无有效的权益”表示卡包已无待兑换凭证，属于正常状态
                    if (msg.contains("无有效") || desc.contains("无有效")) {
                        Status.setFlagToday(FLAG_VOUCHER);
                        return handled;
                    }
                    if (!isDirectProbe) {
                        Log.error(TAG, "余额宝体验金券兑换失败: " + (desc.isEmpty() ? msg : desc));
                    }
                    break;
                }

                handled = true;
                String rewardText = getVoucherConvertText(convertResponse);
                Log.other("余额宝体验金💰[卡包券兑换]#" + (rewardText.isEmpty() ? "成功" : rewardText));

                // 3. 支持服务端返回的 delayRefreshTime 延迟
                long delayRefreshTime = convertResponse.optLong("delayRefreshTime", 0L);
                if (delayRefreshTime > 0L) {
                    TimeUtil.sleep(delayRefreshTime);
                }

                if (isDirectProbe) {
                    break;
                }

                // 4. 回查验证：再次查询确认库存真的减少
                queryResponse = new JSONObject(RequestManager.requestString(
                        "alipay.yebprod.query.queryYebTrialCertVoucher",
                        "[{\"component\":\"PROMO_ACTIVITY\",\"sortType\":\"drawTime\",\"source\":\"QIANAPP\"," +
                                "\"voucherTemplateIdList\":[\"202312260007300180780087H5IR\",\"2026011300073001807800H1558H\"]}]"));
                if (!isSuccess(queryResponse)) {
                    break;
                }
                Integer countAfter = getVoucherCount(queryResponse);
                if (countAfter == null || countAfter == 0) {
                    Status.setFlagToday(FLAG_VOUCHER);
                    return handled;
                }
                if (countAfter >= remaining) {
                    Log.error(TAG, "余额宝体验金券使用后库存未减少: " + remaining + "→" + countAfter + "，停止当前链路");
                    Status.setFlagToday(FLAG_VOUCHER);
                    return handled;
                }
                Log.other("余额宝体验金券使用后仍有待使用券: " + countAfter);
                remaining = countAfter;
            }
            Status.setFlagToday(FLAG_VOUCHER);
            return handled;
        } catch (Throwable th) {
            return false;
        }
    }

    /** 从查询响应中提取券数量：优先 totalCount，否则 certVoucherInfoList.length */
    private static Integer getVoucherCount(JSONObject response) {
        if (response == null) return null;
        if (response.has("totalCount") && !response.isNull("totalCount")) {
            try {
                return Math.max(0, response.optInt("totalCount"));
            } catch (Throwable ignored) {
            }
        }
        JSONArray list = response.optJSONArray("certVoucherInfoList");
        return list == null ? null : list.length();
    }

    /** 判断券转换是否成功：convertResults 中存在 fulfilled + value.success=true 的项 */
    private static boolean isVoucherConvertSuccess(JSONObject response) {
        if (response == null) return false;
        if (!isSuccess(response)) return false;
        JSONArray convertResults = response.optJSONArray("convertResults");
        if (convertResults == null) return false;
        for (int i = 0; i < convertResults.length(); i++) {
            JSONObject result = convertResults.optJSONObject(i);
            if (result == null) continue;
            JSONObject value = result.optJSONObject("value");
            if ("fulfilled".equalsIgnoreCase(result.optString("status"))
                    && value != null && value.optBoolean("success")) {
                return true;
            }
        }
        return false;
    }

    /** 从转换响应中提取奖励文本 */
    private static String getVoucherConvertText(JSONObject response) {
        if (response == null) return "";
        JSONArray convertResults = response.optJSONArray("convertResults");
        if (convertResults != null && convertResults.length() > 0) {
            List<String> texts = new ArrayList<>();
            for (int i = 0; i < convertResults.length(); i++) {
                JSONObject result = convertResults.optJSONObject(i);
                if (result == null) continue;
                JSONObject value = result.optJSONObject("value");
                if (value == null) continue;
                String amount = value.opt("amount") == null ? "" : value.opt("amount").toString();
                String toastView = value.optString("toastView");
                if (!amount.isEmpty()) texts.add(amount + "元");
                else if (!toastView.isEmpty()) texts.add(toastView);
            }
            if (!texts.isEmpty()) return String.join("、", texts);
        }
        JSONObject firstVoucher = response.optJSONObject("firstVoucher");
        return firstVoucher == null ? "" : firstVoucher.optString("amount");
    }

    // ==================== 激活未激活体验金（兜底） ====================

    private void yebTrialAsset() {
        try {
            JSONObject response = new JSONObject(RequestManager.requestString("alipay.yebprod.promo.yebTrialAsset", "[{}]"));
            JSONArray trialInfoList = response.optJSONArray("trialInfoList");
            if (trialInfoList == null) {
                TimeUtil.sleep(this.executeIntervalInt);
                return;
            }
            for (int i = 0; i < trialInfoList.length(); i++) {
                JSONObject item = trialInfoList.getJSONObject(i);
                if (!"A".equals(item.optString("status"))) {
                    active(item.optString("trialId"), false);
                    TimeUtil.sleep(this.executeIntervalInt);
                }
            }
            TimeUtil.sleep(this.executeIntervalInt);
        } catch (Throwable th) {
            TimeUtil.sleep(this.executeIntervalInt);
        }
    }

    private void active(String couponId, boolean withVoucherType) {
        try {
            StringBuilder sb = new StringBuilder();
            sb.append("\"couponId\":\"").append(couponId).append("\",\"type\":\"YEB_TRIAL\"");
            if (withVoucherType) sb.append(",\"equityType\":\"voucher\"");
            JSONObject response = new JSONObject(RequestManager.requestString("alipay.yebprod.promo.yebTrial.active",
                    "[{" + sb + "}]"));
            StringBuilder logText = new StringBuilder("余额宝体验金🌭成功使用[");
            JSONObject amountObj = response.optJSONObject("amount");
            logText.append(amountObj == null ? "" : amountObj.optString("amount")).append("元]");
            Log.other(logText.toString());
        } catch (Throwable ignored) {
        }
    }

    // ==================== RPC ====================

    /** queryMain（可选按 taskId 定向查询） */
    private JSONObject queryMain(boolean queryComplete, String taskId) {
        try {
            String taskPayload;
            if (taskId == null || taskId.isEmpty()) {
                taskPayload = "{\"downgrade\":false,\"queryComplete\":" + queryComplete
                        + ",\"strategyCode\":\"" + TASK_STRATEGY_CODE + "\"}";
            } else {
                taskPayload = "{\"downgrade\":false,\"queryComplete\":" + queryComplete
                        + ",\"startTime\":" + System.currentTimeMillis()
                        + ",\"strategyCode\":\"" + TASK_STRATEGY_CODE + "\",\"taskId\":\"" + taskId + "\"}";
            }
            return new JSONObject(RequestManager.requestString(
                    "com.alipay.yebscenebff.needle.yebExpGold.queryMain",
                    "[{\"chInfo\":\"" + CH_INFO + "\",\"signIn\":{\"daysOfQuerySignInData\":21,\"displaySignInTextList\":"
                            + "[{\"value\":\"持\"},{\"value\":\"续\"},{\"value\":\"签\"},{\"value\":\"到\"},{\"value\":\"可\"},{\"value\":\"领\"},{\"value\":\"\"}],"
                            + "\"downgrade\":false,\"todayRedDotText\":\"戳这里\",\"tomorrowRedDotText\":\"\"},\"task\":" + taskPayload + "}]"));
        } catch (Throwable th) {
            return null;
        }
    }

    // ==================== 归并辅助 ====================

    /** 递归收集 MAIN 源所有带状态的任务节点 */
    private static void collectTasks(Object node, Map<String, List<TaskEntry>> groups, String source) {
        if (node instanceof JSONObject obj) {
            String taskId = obj.optString("taskId").trim();
            if (!taskId.isEmpty() && hasTrackableStatus(obj)) {
                mergeTask(groups, obj, source);
            }
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                collectTasks(obj.opt(keys.next()), groups, source);
            }
        } else if (node instanceof JSONArray arr) {
            for (int i = 0; i < arr.length(); i++) {
                collectTasks(arr.opt(i), groups, source);
            }
        }
    }

    /**
     * 合并任务到分组，使用 title|link|prizeIds 指纹替代纯 title
     * 同任务多源时优先保留信息更完整的数据（评分机制）
     */
    private static void mergeTask(Map<String, List<TaskEntry>> groups, JSONObject task, String source) {
        String taskId = task.optString("taskId").trim();
        if (taskId.isEmpty()) return;

        String title = getTaskTitle(task, taskId);
        String link = getTaskLink(task);
        String prizeKey = getPrizeIds(task);
        String fingerprint = buildFingerprint(title, link, prizeKey);

        List<TaskEntry> group = groups.computeIfAbsent(fingerprint, k -> new ArrayList<>());

        // 同 taskId 已存在则替换（取评分更高的数据）
        boolean replaced = false;
        for (int i = 0; i < group.size(); i++) {
            TaskEntry existing = group.get(i);
            if (existing.taskId.equals(taskId)) {
                if (getTaskScore(task) >= getTaskScore(existing.task)) {
                    group.set(i, new TaskEntry(taskId, title, source, task, fingerprint));
                }
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            group.add(new TaskEntry(taskId, title, source, task, fingerprint));
        }
    }

    /** 构建任务指纹：title|link|prizeId1,prizeId2 或 title|appletId */
    private static String buildFingerprint(String title, String link, String prizeKey) {
        String titleKey = title.trim().replaceAll("\\s+", " ");
        if (!link.isEmpty() || !prizeKey.isEmpty()) {
            return titleKey + "|" + link + "|" + prizeKey;
        }
        return titleKey;
    }

    /** 任务数据完整性评分，分越高越优 */
    private static int getTaskScore(JSONObject task) {
        int score = 0;
        if (!getTaskTitle(task, "").isEmpty()) score += 4;
        if (!getTaskLink(task).isEmpty()) score += 3;
        if (!getButtonText(task).isEmpty()) score += 2;
        if (!runStatus(task).isEmpty()) score += 2;
        if (!getPrizeIds(task).isEmpty()) score += 2;
        if (task.optJSONObject("taskExtProps") != null || task.optJSONObject("prizeData") != null) score += 1;
        return score;
    }

    /** 执行动作优先 PROMO 源，否则取评分最高的 */
    private static TaskEntry pickAction(List<TaskEntry> group) {
        // 优先 PROMO 源
        TaskEntry promoEntry = null;
        for (TaskEntry entry : group) {
            if (SOURCE_PROMO.equals(entry.source)) {
                promoEntry = entry;
                break;
            }
        }
        if (promoEntry != null) return promoEntry;
        // 否则取评分最高的
        TaskEntry best = null;
        int bestScore = -1;
        for (TaskEntry entry : group) {
            int score = getTaskScore(entry.task);
            if (score > bestScore) {
                bestScore = score;
                best = entry;
            }
        }
        return best;
    }

    private static boolean isGroupHandledToday(List<TaskEntry> group) {
        for (TaskEntry entry : group) {
            if (Status.hasFlagToday(FLAG_TASK_PREFIX + entry.taskId)) return true;
        }
        return false;
    }

    private static void markGroupHandled(List<TaskEntry> group) {
        for (TaskEntry entry : group) {
            Status.setFlagToday(FLAG_TASK_PREFIX + entry.taskId);
        }
    }

    private static List<TaskEntry> findGroupForRewardItem(
            String taskId, JSONObject rewardItem, Map<String, List<TaskEntry>> groups) {
        // 1. 按 taskId 精确匹配
        for (List<TaskEntry> group : groups.values()) {
            for (TaskEntry entry : group) {
                if (taskId.equals(entry.taskId)) return group;
            }
        }
        // 2. 按标题模糊匹配
        String title = getCompletedTitle(rewardItem, null, taskId);
        if (title.isEmpty()) return null;
        String normalized = title.trim().replaceAll("\\s+", " ");
        for (List<TaskEntry> group : groups.values()) {
            if (!group.isEmpty()
                    && group.get(0).title.trim().replaceAll("\\s+", " ").equals(normalized)) {
                return group;
            }
        }
        return null;
    }

    private static JSONObject findTaskByIdInNode(Object node, String taskId) {
        if (node instanceof JSONObject obj) {
            if (taskId.equals(obj.optString("taskId").trim()) && hasTrackableStatus(obj)) {
                return obj;
            }
            Iterator<String> keys = obj.keys();
            while (keys.hasNext()) {
                JSONObject matched = findTaskByIdInNode(obj.opt(keys.next()), taskId);
                if (matched != null) return matched;
            }
        } else if (node instanceof JSONArray arr) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject matched = findTaskByIdInNode(arr.opt(i), taskId);
                if (matched != null) return matched;
            }
        }
        return null;
    }

    // ==================== 状态解析 ====================

    private static boolean hasTrackableStatus(JSONObject task) {
        return task.has("simplifiedStatus") || !task.optString("taskProcessStatus").isEmpty();
    }

    /** 归一化任务运行状态：complete / not_done / not_sign / sign / "" */
    private static String runStatus(JSONObject task) {
        String simplified = task.optString("simplifiedStatus").trim().toLowerCase();
        if (!simplified.isEmpty()) return simplified;
        switch (task.optString("taskProcessStatus").trim().toUpperCase()) {
            case "RECEIVE_SUCCESS":
            case "HAS_RECEIVED":
            case "RECEIVED":
            case "DONE":
            case "COMPLETE":
            case "COMPLETED":
            case "SUCCESS":
                return "complete";
            case "NOT_DONE":
            case "WAIT_COMPLETE":
            case "SIGNUP_COMPLETE":
            case "SIGNUP_COMPLETED":
            case "PROCESSING":
                return "not_done";
            case "NONE_SIGNUP":
            case "UN_SIGNUP":
            case "SIGNUP_EXPIRED":
                return "not_sign";
            default:
                return "";
        }
    }

    private static boolean isTaskReceived(JSONObject task) {
        return "complete".equals(runStatus(task))
                || "RECEIVE_SUCCESS".equalsIgnoreCase(task.optString("taskProcessStatus"));
    }

    private static boolean isSuccess(JSONObject jo) {
        if (jo == null) return false;
        return jo.optBoolean("success")
                || "100".equals(jo.optString("resultCode"))
                || "100000000".equals(jo.optString("code"));
    }

    private static boolean isActionSuccess(JSONObject response) {
        if (response == null) return false;
        if (isSuccess(response)) return true;
        if (response.optInt("resultStatus", Integer.MIN_VALUE) == 1) return true;
        return hasSendSuccess(response);
    }

    private static boolean hasSendSuccess(JSONObject response) {
        JSONArray resultObjList = response.optJSONArray("resultObj");
        if (resultObjList != null) {
            for (int i = 0; i < resultObjList.length(); i++) {
                JSONObject resultItem = resultObjList.optJSONObject(i);
                if (resultItem == null) continue;
                JSONArray prizeSendDetails = resultItem.optJSONArray("prizeSendDetails");
                if (prizeSendDetails == null) continue;
                for (int j = 0; j < prizeSendDetails.length(); j++) {
                    JSONObject detail = prizeSendDetails.optJSONObject(j);
                    if (detail != null && "SUCCESS".equalsIgnoreCase(detail.optString("sendStatus"))) {
                        return true;
                    }
                }
            }
        }
        JSONObject result = response.optJSONObject("result");
        JSONArray prizeSendOrderList = result == null ? null : result.optJSONArray("prizeSendOrderList");
        if (prizeSendOrderList != null) {
            for (int i = 0; i < prizeSendOrderList.length(); i++) {
                JSONObject prizeOrder = prizeSendOrderList.optJSONObject(i);
                if (prizeOrder != null && "SUCCESS".equalsIgnoreCase(prizeOrder.optString("sendStatus"))) {
                    return true;
                }
            }
        }
        return false;
    }

    // ==================== 任务属性提取 ====================

    private static String getErrorDesc(JSONObject response) {
        if (response == null) return "null";
        String desc = response.optString("resultDesc");
        if (desc.isEmpty()) desc = response.optString("resultView");
        if (desc.isEmpty()) desc = response.optString("errorMessage");
        if (desc.isEmpty()) desc = response.optString("memo");
        if (desc.isEmpty()) desc = response.optString("desc");
        if (desc.isEmpty()) desc = response.optString("message");
        if (desc.isEmpty()) desc = response.toString();
        return desc;
    }

    private static String getTaskTitle(JSONObject task, String defaultTitle) {
        if (task == null) return defaultTitle;
        String title = task.optString("title");
        if (title.isEmpty()) title = task.optString("taskMainTitle");
        if (title.isEmpty()) {
            JSONObject extProps = task.optJSONObject("taskExtProps");
            if (extProps != null) title = extProps.optString("title");
        }
        return title.isEmpty() ? defaultTitle : title;
    }

    private static String getButtonText(JSONObject task) {
        if (task == null) return "";
        String text = task.optString("buttonText");
        if (text.isEmpty()) {
            JSONObject extProps = task.optJSONObject("taskExtProps");
            if (extProps != null) text = extProps.optString("buttonText");
        }
        return text;
    }

    private static String getTaskLink(JSONObject task) {
        if (task == null) return "";
        String link = task.optString("link");
        if (link.isEmpty()) link = task.optString("taskGotoUrl");
        if (link.isEmpty()) {
            JSONObject extProps = task.optJSONObject("taskExtProps");
            if (extProps != null) link = extProps.optString("link");
        }
        return link.trim();
    }

    /** 收集任务相关的所有 prizeId，逗号分隔排序 */
    private static String getPrizeIds(JSONObject task) {
        if (task == null) return "";
        List<String> ids = new ArrayList<>();
        // prizeData.prizeBaseInfoDTO.prizeId
        JSONObject prizeData = task.optJSONObject("prizeData");
        if (prizeData != null) {
            JSONObject baseInfo = prizeData.optJSONObject("prizeBaseInfoDTO");
            if (baseInfo != null) {
                String id = baseInfo.optString("prizeId").trim();
                if (!id.isEmpty()) ids.add(id);
            }
        }
        // validPrizeIdList
        JSONArray validList = task.optJSONArray("validPrizeIdList");
        if (validList != null) {
            for (int i = 0; i < validList.length(); i++) {
                String id = validList.optString(i).trim();
                if (!id.isEmpty() && !ids.contains(id)) ids.add(id);
            }
        }
        // prizeList[].prizeId
        JSONArray prizeList = task.optJSONArray("prizeList");
        if (prizeList != null) {
            for (int i = 0; i < prizeList.length(); i++) {
                JSONObject p = prizeList.optJSONObject(i);
                if (p != null) {
                    String id = p.optString("prizeId").trim();
                    if (!id.isEmpty() && !ids.contains(id)) ids.add(id);
                }
            }
        }
        java.util.Collections.sort(ids);
        return String.join(",", ids);
    }

    private static String getCompletedTitle(JSONObject rewardItem, List<TaskEntry> group, String defaultTitle) {
        if (rewardItem != null) {
            JSONObject ext = rewardItem.optJSONObject("ext");
            JSONObject morpho = ext == null ? null : ext.optJSONObject("TASK_MORPHO_DETAIL");
            if (morpho != null) {
                String title = morpho.optString("title");
                if (title.isEmpty()) title = morpho.optString("taskMainTitle");
                if (!title.isEmpty()) return title;
            }
        }
        if (group != null && !group.isEmpty()) return group.get(0).title;
        return defaultTitle;
    }

    private static double optDouble(JSONObject jo, String key) {
        if (jo == null) return 0.0d;
        Object v = jo.opt(key);
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof String) {
            try { return Double.parseDouble((String) v); } catch (NumberFormatException ignored) {}
        }
        return 0.0d;
    }

    private void logRewards(String title, JSONObject response) {
        try {
            if (response == null) {
                Log.other("余额宝体验金💰[" + title + "]");
                return;
            }
            JSONArray resultObjList = response.optJSONArray("resultObj");
            if (resultObjList != null && resultObjList.length() > 0) {
                List<String> rewardNames = new ArrayList<>();
                for (int i = 0; i < resultObjList.length(); i++) {
                    JSONObject resultItem = resultObjList.optJSONObject(i);
                    if (resultItem == null) continue;
                    JSONArray prizeSendDetails = resultItem.optJSONArray("prizeSendDetails");
                    if (prizeSendDetails == null) continue;
                    for (int j = 0; j < prizeSendDetails.length(); j++) {
                        JSONObject detail = prizeSendDetails.optJSONObject(j);
                        if (detail == null) continue;
                        String prizeName = "";
                        JSONObject prizeBaseInfo = detail.optJSONObject("prizeBaseInfo");
                        if (prizeBaseInfo != null) prizeName = prizeBaseInfo.optString("prizeName");
                        if (prizeName.isEmpty()) {
                            JSONObject extInfo = detail.optJSONObject("extInfo");
                            if (extInfo != null) {
                                prizeName = extInfo.optString("promoPrizeName");
                                if (prizeName.isEmpty()) prizeName = extInfo.optString("title");
                            }
                        }
                        if (!prizeName.isEmpty()) rewardNames.add(prizeName);
                    }
                }
                if (!rewardNames.isEmpty()) {
                    for (String prizeName : rewardNames) {
                        Log.other("余额宝体验金💰[" + title + "]#" + prizeName);
                    }
                    return;
                }
            }
            JSONObject result = response.optJSONObject("result");
            JSONArray prizeSendOrderList = result == null ? null : result.optJSONArray("prizeSendOrderList");
            if (prizeSendOrderList != null && prizeSendOrderList.length() > 0) {
                for (int i = 0; i < prizeSendOrderList.length(); i++) {
                    JSONObject prizeOrder = prizeSendOrderList.optJSONObject(i);
                    if (prizeOrder == null) continue;
                    String prizeName = prizeOrder.optString("prizeName");
                    if (!prizeName.isEmpty()) {
                        Log.other("余额宝体验金💰[" + title + "]#" + prizeName);
                    } else {
                        Log.other("余额宝体验金💰[" + title + "]");
                    }
                }
                return;
            }
            Log.other("余额宝体验金💰[" + title + "]");
        } catch (Throwable ignored) {
        }
    }
}
