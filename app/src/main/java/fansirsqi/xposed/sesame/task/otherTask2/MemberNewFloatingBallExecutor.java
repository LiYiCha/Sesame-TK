package fansirsqi.xposed.sesame.task.otherTask2;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import fansirsqi.xposed.sesame.task.antMember.AntMemberRpcCall;
import fansirsqi.xposed.sesame.task.common.MemberFloatingBallSupport;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.RandomUtil;
import fansirsqi.xposed.sesame.data.Status;
import fansirsqi.xposed.sesame.util.TimeUtil;

/**
 * MemberNew 宝箱/视频浮球与广告任务执行器。
 */
final class MemberNewFloatingBallExecutor {

    private static final String BOX_COOLDOWN_KEY = "MemberNew_Box_1009";

    interface Host {
        String getTag();
        String getDisplayName();
        boolean isMainRateLimited();
        boolean checkBoxError1009(JSONObject response);
        void executeAdTask(JSONObject adTask);
        void onTaskCompleted();
    }

    private final Host host;

    MemberNewFloatingBallExecutor(Host host) {
        this.host = host;
    }

    /**
     * 处理宝箱任务（开宝箱 + 视频浮球 + 广告任务，补充查询金刚位浮球确保双入口全覆盖）。
     */
    void run() {
        String tag = host.getTag();
        if (Status.hasTemporaryStatusValid(BOX_COOLDOWN_KEY)) {
            Log.runtime(tag, "宝箱限流冷却中，跳过宝箱任务");
            return;
        }
        try {
            List<JSONObject> ballObjects = new ArrayList<>();
            Set<String> seenBallKeys = new HashSet<>();

            String queryResponse = fansirsqi.xposed.sesame.task.otherTask2.AntMemberRpcCall.querySignFloatingBall();
            JSONObject json = (queryResponse != null && !queryResponse.isEmpty())
                    ? new JSONObject(queryResponse) : null;
            if (json != null) {
                if (host.checkBoxError1009(json)) {
                    return;
                }
                if (json.optBoolean("success")) {
                    MemberFloatingBallSupport.collectCandidate(json, ballObjects, seenBallKeys);
                } else {
                    Log.runtime(tag, "querySignFloatingBall 未成功: " + json.optString("resultDesc", queryResponse));
                }
            }

            if (!host.isMainRateLimited() && !Status.hasTemporaryStatusValid(BOX_COOLDOWN_KEY)) {
                String vajraRaw = AntMemberRpcCall.queryEarnPointVajraPositionInfo();
                if (vajraRaw != null && !vajraRaw.isEmpty()) {
                    JSONObject vajraJo = new JSONObject(vajraRaw);
                    if (host.checkBoxError1009(vajraJo)) {
                        return;
                    }
                    if (vajraJo.optBoolean("success")) {
                        MemberFloatingBallSupport.collectVajraCandidates(vajraJo, ballObjects, seenBallKeys);
                    }
                }
            }

            if (ballObjects.isEmpty()) {
                Log.runtime(tag, "宝箱/视频浮球任务信息为空");
                return;
            }
            for (JSONObject ball : ballObjects) {
                if (Thread.currentThread().isInterrupted()
                        || host.isMainRateLimited()
                        || Status.hasTemporaryStatusValid(BOX_COOLDOWN_KEY)) {
                    break;
                }
                processSingleFloatingBall(ball);
            }
        } catch (Exception e) {
            Log.error(tag, "处理宝箱任务异常: " + e.getMessage());
            Log.printStackTrace(tag, e);
        }
    }

    private void processSingleFloatingBall(JSONObject json) throws Exception {
        String tag = host.getTag();
        String displayName = host.getDisplayName();
        JSONObject root = json.optJSONObject("data") != null ? json.optJSONObject("data") : json;
        String bizNo = json.optString("bizNo");
        if (bizNo.isEmpty()) bizNo = root.optString("bizNo");
        if (bizNo.isEmpty()) bizNo = root.optString("templateId");
        JSONObject currentTaskInfo = root.optJSONObject("currentTaskInfo");
        if (currentTaskInfo == null) currentTaskInfo = json.optJSONObject("currentTaskInfo");
        if (currentTaskInfo == null) currentTaskInfo = root.optJSONObject("nextTaskInfo");
        JSONObject currentVideoTaskInfo = root.optJSONObject("currentVideoTaskInfo");
        if (currentVideoTaskInfo == null) currentVideoTaskInfo = json.optJSONObject("currentVideoTaskInfo");
        if (currentVideoTaskInfo == null) currentVideoTaskInfo = root.optJSONObject("videoTaskInfo");
        if (currentVideoTaskInfo == null) currentVideoTaskInfo = json.optJSONObject("videoTaskInfo");
        if (currentVideoTaskInfo == null) currentVideoTaskInfo = root.optJSONObject("nextVideoTaskInfo");
        if (bizNo.isEmpty() && currentTaskInfo != null) {
            bizNo = currentTaskInfo.optString("bizNo");
        }
        if (bizNo.isEmpty() && currentVideoTaskInfo != null) {
            bizNo = currentVideoTaskInfo.optString("bizNo");
        }

        if (json.optBoolean("allTaskCompleted", false) || root.optBoolean("allTaskCompleted", false)) {
            Log.runtime(tag, "宝箱/视频浮球任务今日已全部完成");
            return;
        }
        if (currentTaskInfo == null && currentVideoTaskInfo == null && bizNo.isEmpty()) {
            return;
        }
        String resolvedAdType = MemberFloatingBallSupport.resolveAdType(
                json, root, currentTaskInfo != null ? currentTaskInfo : currentVideoTaskInfo);

        String playType = root.optString("playType", json.optString("playType"));
        String rootTaskType = root.optString("taskType", json.optString("taskType"));
        boolean isVideoBall = "video".equalsIgnoreCase(playType)
                || "AD_VIDEO_TASK".equalsIgnoreCase(rootTaskType)
                || (currentVideoTaskInfo != null && !"treasure".equalsIgnoreCase(playType));

        if (isVideoBall) {
            String videoStatus = currentVideoTaskInfo != null ? currentVideoTaskInfo.optString("taskStatus") : "PROCESSING";
            long videoEndDt = currentVideoTaskInfo != null ? currentVideoTaskInfo.optLong("endDt", 0L) : 0L;
            if (!"SUCCESS".equalsIgnoreCase(videoStatus) && !"FINISHED".equalsIgnoreCase(videoStatus)
                    && !"RECEIVED".equalsIgnoreCase(videoStatus)) {
                if (videoEndDt > System.currentTimeMillis()) {
                    Log.runtime(tag, "视频浮球倒计时未结束，跳过提前触发");
                } else {
                    String videoBizNo = currentVideoTaskInfo != null ? currentVideoTaskInfo.optString("bizNo", bizNo) : bizNo;
                    Set<String> visitedVideoBizNos = new HashSet<>();
                    for (int round = 1; round <= 20; round++) {
                        if (Thread.currentThread().isInterrupted()) break;
                        if (videoBizNo.isEmpty() || !visitedVideoBizNos.add(videoBizNo)) break;
                        String adStr = AntMemberRpcCall.querySignFloatingBallAdTask(videoBizNo, "AD_VIDEO_TASK");
                        if (adStr == null || adStr.isEmpty()) break;
                        JSONObject adJo = new JSONObject(adStr);
                        if (host.checkBoxError1009(adJo) || !adJo.optBoolean("success")) break;
                        if (adJo.optBoolean("allTaskCompleted", false)) {
                            Log.runtime(tag, "视频浮球任务今日已全部完成");
                            break;
                        }
                        JSONObject adTask = adJo.optJSONObject("adTask");
                        if (adTask != null && adTask.optJSONObject("lightsAdExtMap") != null) {
                            host.executeAdTask(adTask);
                            TimeUtil.sleep(1500);
                        } else {
                            JSONObject subTask = adJo.optJSONObject("videoTaskInfo");
                            if (subTask == null) subTask = adJo.optJSONObject("currentVideoTaskInfo");
                            if (subTask == null) subTask = adJo.optJSONObject("taskInfo");
                            if (subTask == null) subTask = adJo.optJSONObject("currentTaskInfo");
                            String subStatus = subTask != null ? subTask.optString("taskStatus").toUpperCase() : "";
                            String subBizNo = subTask != null ? subTask.optString("bizNo") : "";
                            if (subBizNo.isEmpty() || "PROCESSING".equals(subStatus) || "RUNNING".equals(subStatus)
                                    || "IN_PROGRESS".equals(subStatus) || "PENDING".equals(subStatus)
                                    || "WAITING".equals(subStatus) || "WAIT_COMPLETE".equals(subStatus)
                                    || "SUCCESS".equals(subStatus) || "FINISHED".equals(subStatus)
                                    || "RECEIVED".equals(subStatus)) {
                                Log.runtime(tag, "视频浮球广告处于" + (subStatus.isEmpty() ? "未就绪" : subStatus) + "状态，跳过触发");
                                break;
                            }
                            videoBizNo = subBizNo;
                        }
                        String trigStr = AntMemberRpcCall.triggerSignFloatingBallByType(videoBizNo, "AD_VIDEO_TASK");
                        if (trigStr == null || trigStr.isEmpty()) break;
                        JSONObject trigJo = new JSONObject(trigStr);
                        if (host.checkBoxError1009(trigJo) || !trigJo.optBoolean("success")) break;
                        JSONObject curVid = trigJo.optJSONObject("currentVideoTaskInfo");
                        int awardNum = curVid != null ? curVid.optInt("awardNum", 8) : 8;
                        Log.other(displayName + "视频浮球✅[第" + round + "轮]#" + awardNum + "积分");
                        host.onTaskCompleted();
                        JSONObject nextVid = trigJo.optJSONObject("nextVideoTaskInfo");
                        String nextBizNo = nextVid != null ? nextVid.optString("bizNo") : "";
                        String nextStatus = nextVid != null ? nextVid.optString("taskStatus") : "";
                        if (!nextBizNo.isEmpty() && !"SUCCESS".equals(nextStatus)) {
                            videoBizNo = nextBizNo;
                        } else {
                            break;
                        }
                    }
                }
            }
            return;
        }

        if (currentTaskInfo != null) {
            String taskStatus = currentTaskInfo.optString("taskStatus");
            long endDt = currentTaskInfo.optLong("endDt", 0L);
            if (!"SUCCESS".equalsIgnoreCase(taskStatus) && !"FINISHED".equalsIgnoreCase(taskStatus)
                    && !"RECEIVED".equalsIgnoreCase(taskStatus)) {
                if (endDt > System.currentTimeMillis()) {
                    Log.runtime(tag, "宝箱浮球倒计时未结束，跳过提前触发");
                } else {
                    String taskBizNo = currentTaskInfo.optString("bizNo", bizNo);
                    int awardNum = currentTaskInfo.optInt("awardNum");

                    JSONObject triggerResult = new JSONObject(
                            fansirsqi.xposed.sesame.task.otherTask2.AntMemberRpcCall.triggerSignFloatingBall(taskBizNo));

                    if (host.checkBoxError1009(triggerResult)) {
                        Log.error(tag, "开宝箱触发1009错误");
                        return;
                    }

                    if (triggerResult.optBoolean("success")) {
                        Log.other(displayName + "开宝箱✅获得#" + awardNum + "积分");
                        host.onTaskCompleted();
                    } else {
                        Log.error(tag, "开宝箱失败: " + triggerResult);
                    }

                    TimeUtil.sleep(RandomUtil.nextInt(2000, 4000));
                }
            }
        }

        if (!bizNo.isEmpty()) {
            handleAdBoxTasks(bizNo, resolvedAdType);
        }
    }

    private void handleAdBoxTasks(String bizNo, String adType) {
        String tag = host.getTag();
        String displayName = host.getDisplayName();
        try {
            int completedCount = 0;
            String currentBizNo = bizNo;
            String effectiveAdType = (adType != null && !adType.isEmpty()) ? adType : "AD_MIXED_TASK";
            Set<String> visitedChestAdBizIds = new HashSet<>();

            while (currentBizNo != null && !currentBizNo.isEmpty()) {
                if (Thread.currentThread().isInterrupted()) {
                    break;
                }
                String queryStr = AntMemberRpcCall.querySignFloatingBallAdTask(currentBizNo, effectiveAdType);
                if (queryStr == null || queryStr.trim().isEmpty()) {
                    Log.error(tag, "查询宝箱广告任务返回为空");
                    break;
                }
                JSONObject queryResult = new JSONObject(queryStr);
                if (host.checkBoxError1009(queryResult)) {
                    break;
                }
                if (!queryResult.optBoolean("success")) {
                    Log.error(tag, "查询宝箱广告任务失败: " + queryResult);
                    break;
                }

                if (queryResult.optBoolean("allTaskCompleted", false)) {
                    Log.runtime(tag, "宝箱广告任务今日已全部完成");
                    break;
                }
                JSONObject adTask = queryResult.optJSONObject("adTask");
                if (adTask != null) {
                    JSONObject adExt = adTask.optJSONObject("lightsAdExtMap");
                    JSONObject extInfo = adTask.optJSONObject("extInfo");
                    String adBizId = extInfo != null ? extInfo.optString("ad_biz_id") : "";
                    if (adBizId.isEmpty() && adExt != null) adBizId = adExt.optString("bizId");
                    String adId = extInfo != null ? extInfo.optString("AD_ID") : "";
                    if (adId.isEmpty() && adExt != null) adId = adExt.optString("adId");
                    int awardNum = adTask.optInt("awardNum", 8);
                    String spaceCode = adExt != null && !adExt.optString("spaceCode").isEmpty()
                            ? adExt.optString("spaceCode") : "HYBXCJG_REWARD_LIST_20260413155741";
                    if (!adBizId.isEmpty() && adExt != null && visitedChestAdBizIds.add(adBizId)) {
                        String applyRaw = AntMemberRpcCall.applyAdTask(
                                adBizId, adBizId, adId, awardNum, adExt, "TASK_WALL", "", spaceCode);
                        JSONObject applyJo = (applyRaw != null && !applyRaw.isEmpty()) ? new JSONObject(applyRaw) : null;
                        if (applyJo != null && applyJo.optBoolean("success")) {
                            TimeUtil.sleep(RandomUtil.nextInt(16000, 22000));
                            JSONObject finishJo = new JSONObject(
                                    fansirsqi.xposed.sesame.task.otherTask2.AntMemberRpcCall.adTaskFinish(adBizId));
                            if (finishJo.optBoolean("success") || "0".equals(finishJo.optString("errCode"))) {
                                completedCount++;
                                Log.other(displayName + "完成✅[宝箱广告" + completedCount + "]#" + awardNum + "积分");
                                host.onTaskCompleted();
                                AntMemberRpcCall.querySingleTaskProcessDetail(adBizId, adId, spaceCode);
                                if (completedCount >= 10) break;
                                continue;
                            }
                        }
                    }
                }

                JSONObject videoTaskInfo = queryResult.optJSONObject("videoTaskInfo");
                if (videoTaskInfo == null) {
                    videoTaskInfo = queryResult.optJSONObject("adTaskInfo");
                }
                if (videoTaskInfo == null) {
                    videoTaskInfo = queryResult.optJSONObject("currentTaskInfo");
                }
                if (videoTaskInfo == null) {
                    videoTaskInfo = queryResult.optJSONObject("taskInfo");
                }
                if (videoTaskInfo == null) {
                    Log.runtime(tag, "宝箱广告任务信息为空,当前无广告");
                    break;
                }

                String taskStatus = videoTaskInfo.optString("taskStatus");
                String taskBizNo = videoTaskInfo.optString("bizNo", "");
                int awardNum = videoTaskInfo.optInt("awardNum");
                String taskType = videoTaskInfo.optString("taskType", "AD_MIXED_TASK");

                if ("PROCESSING".equalsIgnoreCase(taskStatus) || "RUNNING".equalsIgnoreCase(taskStatus)
                        || "IN_PROGRESS".equalsIgnoreCase(taskStatus) || "PENDING".equalsIgnoreCase(taskStatus)
                        || "WAITING".equalsIgnoreCase(taskStatus) || "WAIT_COMPLETE".equalsIgnoreCase(taskStatus)
                        || taskBizNo.isEmpty()) {
                    Log.runtime(tag, "宝箱广告任务处于" + taskStatus + "状态，跳过直接触发");
                    break;
                }

                int waitTime = RandomUtil.nextInt(16000, 31000);
                TimeUtil.sleep(waitTime);

                String triggerStr = fansirsqi.xposed.sesame.task.otherTask2.AntMemberRpcCall
                        .triggerAdTask(taskBizNo, taskType);
                if (triggerStr == null || triggerStr.trim().isEmpty()) {
                    Log.error(tag, "触发宝箱广告任务返回为空");
                    break;
                }
                JSONObject triggerResult = new JSONObject(triggerStr);

                if (host.checkBoxError1009(triggerResult)) {
                    Log.error(tag, "宝箱广告任务触发1009错误");
                    break;
                }

                if (triggerResult.optBoolean("success")) {
                    completedCount++;
                    Log.other(displayName + "完成✅[宝箱广告" + completedCount + "]#" + awardNum + "积分");
                    host.onTaskCompleted();

                    JSONObject nextVideoTaskInfo = triggerResult.optJSONObject("nextVideoTaskInfo");
                    if (nextVideoTaskInfo == null) {
                        nextVideoTaskInfo = triggerResult.optJSONObject("nextTaskInfo");
                    }
                    if (nextVideoTaskInfo == null) {
                        nextVideoTaskInfo = triggerResult.optJSONObject("currentTaskInfo");
                    }
                    if (nextVideoTaskInfo != null) {
                        String nextTaskStatus = nextVideoTaskInfo.optString("taskStatus");
                        String nextBizNo = nextVideoTaskInfo.optString("bizNo");

                        if ("PROCESSING".equals(nextTaskStatus) && !nextBizNo.isEmpty()) {
                            currentBizNo = nextBizNo;
                        } else {
                            break;
                        }
                    } else {
                        break;
                    }
                } else {
                    Log.error(tag, "完成宝箱广告任务失败: " + triggerResult.optString("resultDesc"));
                    break;
                }

                if (completedCount >= 10) {
                    Log.runtime(tag, "已完成10个宝箱广告任务，停止处理");
                    break;
                }
            }

            if (completedCount > 0) {
                Log.runtime(tag, "宝箱广告任务处理完成，共完成" + completedCount + "个任务");
            }
        } catch (Exception e) {
            Log.error(tag, "处理宝箱广告任务异常: " + e.getMessage());
            Log.printStackTrace(tag, e);
        }
    }
}
