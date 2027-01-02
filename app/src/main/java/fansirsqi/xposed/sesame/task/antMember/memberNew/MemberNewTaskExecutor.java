package fansirsqi.xposed.sesame.task.antMember.memberNew;

import java.util.Locale;
import org.json.JSONArray;
import fansirsqi.xposed.sesame.data.Status;
import fansirsqi.xposed.sesame.util.GlobalThreadPools;
import org.json.JSONObject;
import fansirsqi.xposed.sesame.task.common.GameCenterPlayRpcCall;
import fansirsqi.xposed.sesame.util.JsonUtil;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.RandomUtil;
import fansirsqi.xposed.sesame.util.TimeUtil;

/**
 * MemberNew 浏览、广告与游戏任务执行器。
 */
final class MemberNewTaskExecutor {

    private final MemberNew host;

    MemberNewTaskExecutor(MemberNew host) {
        this.host = host;
    }

    /**
     * 安全处理BROWSE类型任务
     */
    boolean doTaskSafe(JSONArray taskList) {
        boolean hasCompletedAnyTask = false;

        if (taskList == null || taskList.length() == 0) {
            return hasCompletedAnyTask;
        }

        for (int i = 0; i < taskList.length(); i++) {
            try {
                if (host.hasError1009) break;
                JSONObject taskItem = taskList.getJSONObject(i);
                if (taskItem == null) continue;

                // 处理广告任务（兼容仅携带 lightsAdExtMap 的列表项，状态过滤交由 doAdTaskSafe 统一判断）
                if (taskItem.optBoolean("adTask") || taskItem.optJSONObject("lightsAdExtMap") != null) {
                    doAdTaskSafe(taskItem);
                    continue;
                }

                // 提取任务信息
                TaskInfo taskInfo = extractTaskInfoSafe(taskItem);
                if (taskInfo == null || taskInfo.retryCount <= 0) continue;
                
                // 执行任务
                for (int attempt = 0; attempt < Math.min(taskInfo.retryCount, MemberNew.MAX_EXECUTE_ATTEMPTS); attempt++) {
                    if (host.hasError1009) break;
                    if (executeSingleTaskSafe(taskInfo, attempt)) {
                        hasCompletedAnyTask = true;
                    }
                    host.sleepRandomTime();
                }
                
                host.sleepRandomTime();
            } catch (Exception e) {
                Log.error(host.TAG, "处理任务异常: " + e.getMessage());
                TimeUtil.sleep(host.getExecuteIntervalInt());
            }
        }

        TimeUtil.sleep(host.getExecuteIntervalInt());
        return hasCompletedAnyTask;
    }

    /**
     * 安全处理广告任务
     */
    void doAdTaskSafe(JSONObject taskItem) {
        if (host.hasError1009) return;
        try {
            String status = taskItem.optString("taskStatus", taskItem.optString("status")).toUpperCase(Locale.ROOT);
            if ("FINISHED".equals(status) || "AWARDED".equals(status) || "SUCCESS".equals(status) || "EXPIRED".equals(status)) {
                return;
            }
            JSONObject extInfo = taskItem.optJSONObject("extInfo");
            if (extInfo != null) {
                int cur = extInfo.optInt("PERIOD_CURRENT_COUNT", 0);
                int target = extInfo.optInt("PERIOD_TARGET_COUNT", 1);
                if (target > 0 && cur >= target) {
                    return;
                }
            }
            String bizId = JsonUtil.getValueByPath(taskItem, "lightsAdExtMap.bizId");
            String entityType = JsonUtil.getValueByPath(taskItem, "lightsAdExtMap.entityType");
            String title = JsonUtil.getValueByPath(taskItem, "simpleTaskConfig.title");
            if (title.isEmpty()) {
                title = taskItem.optString("title", JsonUtil.getValueByPath(taskItem, "lightsAdExtMap.taskTitle"));
            }

            // 跳过下单购买任务
            if ("-1".equals(entityType)) {
                return;
            }
            
            // 报名并完成广告/短剧任务
            if (!bizId.isEmpty()) {
                if (Status.hasFlagToday("MemberNew_AdDone_" + bizId)) {
                    return;
                }
                JSONObject adExt = taskItem.optJSONObject("lightsAdExtMap");
                String adId = adExt != null ? adExt.optString("adId") : "";
                int awardNum = taskItem.optInt("awardNum", adExt != null ? adExt.optInt("rewardNum", 15) : 15);
                if (adExt != null) {
                    String spaceCode = adExt.optString("spaceCode", "ant_member_xlight_task");
                    if (spaceCode.isEmpty()) spaceCode = "ant_member_xlight_task";
                    String applyRaw = fansirsqi.xposed.sesame.task.antMember.AntMemberRpcCall.applyAdTask(
                            bizId, bizId, adId, awardNum, adExt, "TASK_WALL", "", spaceCode);
                    JSONObject applyJo = (applyRaw != null && !applyRaw.isEmpty()) ? new JSONObject(applyRaw) : null;
                    if (applyJo == null) {
                        Log.error(host.TAG, "广告任务报名失败[" + title + "]: " + applyRaw);
                        return;
                    }
                    if (host.checkResponseError1009(applyJo)) {
                        return;
                    }
                    if (!applyJo.optBoolean("success", false) && !"SUCCESS".equalsIgnoreCase(applyJo.optString("resultCode"))) {
                        Log.error(host.TAG, "广告任务报名失败[" + title + "]: " + applyRaw);
                        return;
                    }
                    String actionType = adExt.optString("actionType");
                    boolean isDramaOrLong = "215".equals(actionType) || "240".equals(actionType)
                            || title.contains("短剧") || title.contains("5分钟") || title.contains("3集");
                    if (isDramaOrLong) {
                        String adPosId = adExt.optString("adPositionId", "2020081722100003449");
                        String applayerSpace = "adPosId#" + adPosId + "##duration#300##queryTask#true##taskType#280005##useCDCache#true##sceneCode#null##mediaScene#21##rewardNum#" + awardNum + "##video_status_sync#false##bizId#" + bizId + "##spaceCode#" + spaceCode + "##expCode#SHORT_DRAMA_EPISODE_TASK";
                        fansirsqi.xposed.sesame.task.antMember.AntMemberRpcCall.adTaskApplayerQuery(applayerSpace);
                        TimeUtil.sleep(RandomUtil.nextInt(30000, 45000));
                    } else {
                        TimeUtil.sleep(RandomUtil.nextInt(16000, 22000));
                    }
                } else {
                    TimeUtil.sleep(RandomUtil.nextInt(16000, 22000));
                }

                JSONObject response = new JSONObject(MemberNewRpcCall.adTaskFinish(bizId));
                
                host.sleepRandomTime();
                
                // 检查1009错误
                if (response.optInt("error", 0) == 1009) {
                    host.hasError1009 = true;
                    Log.error(host.TAG, "广告任务触发1009错误，设置会员冷却2小时");
                    Status.setTemporaryStatusWithExpiry("MemberNew_1009", 2 * 60 * 60 * 1000);
                    return;
                }
                
                if (response.optBoolean("success") || "0".equals(response.optString("errCode"))) {
                    Status.setFlagToday("MemberNew_AdDone_" + bizId);
                    String spaceCode = adExt != null ? adExt.optString("spaceCode", "ant_member_xlight_task") : "ant_member_xlight_task";
                    fansirsqi.xposed.sesame.task.antMember.AntMemberRpcCall.querySingleTaskProcessDetail(bizId, adId, spaceCode);
                    Object rewardInfo = JsonUtil.getValueByPathObject(response, "extendInfo.rewardInfo");
                    if (rewardInfo != null) {
                        JSONObject rewardData = (JSONObject) rewardInfo;
                        Log.other(host.getDisplayName() + "完成✅[" + title + "]+" + 
                                 rewardData.optString("rewardAmount") + rewardData.optString("rewardTypeName"));
                        host.hasCompletedTask = true; // 标记有任务完成
                        host.hasEmptyTask = false;
                    }
                }
            }
            GlobalThreadPools.sleep(RandomUtil.nextInt(5000, 10000));
        } catch (Exception e) {
            String detail = (e.getMessage() == null) ? "无详细信息" : e.getMessage();
            Log.error(host.TAG, "广告任务处理异常: " + e.getClass().getSimpleName() + " - " + detail);
        }
    }

    /**
     * 任务信息内部类
     */
    private static class TaskInfo {
        String taskName;
        Long taskId;
        String rewardPoints;
        String businessType;
        String businessSubType;
        String businessId;
        int retryCount;
        int currentCount;
        int targetCount;
        boolean isHybrid;
        int browseSeconds;
        GameCenterPlayRpcCall.Contract gameContract;
    }
    
    /**
     * 安全提取任务信息
     */
    private TaskInfo extractTaskInfoSafe(JSONObject taskItem) {
        try {
            if (taskItem == null) return null;
            
            JSONObject taskConfig = taskItem.optJSONObject("taskConfigInfo");
            if (taskConfig == null) {
                // 静默跳过非配置/广告展示项，杜绝循环中刷屏
                return null;
            }
            
            TaskInfo info = new TaskInfo();
            
            info.taskName = taskConfig.optString("name", "未知任务");
            info.taskId = taskConfig.optLong("id", -1L);
            
            JSONObject awardParam = taskConfig.optJSONObject("awardParam");
            info.rewardPoints = awardParam != null ? awardParam.optString("awardParamPoint", "0") : "0";
            
            JSONArray targetBusinessArray = taskConfig.optJSONArray("targetBusiness");
            if (targetBusinessArray != null && targetBusinessArray.length() > 0) {
                String targetBusiness = targetBusinessArray.getString(0);
                String[] split = targetBusiness.split("#");
                info.businessType = split.length > 0 ? split[0] : "BROWSE";
                info.businessSubType = split.length > 1 ? split[1] : "UNLIMITED";
                info.businessId = split.length > 2 ? split[2] : (split.length > 1 ? split[1] : "");
            }
            
            info.isHybrid = taskItem.optBoolean("hybrid", false);
            if (info.isHybrid) {
                JSONObject extInfo = taskItem.optJSONObject("extInfo");
                if (extInfo != null) {
                    info.currentCount = extInfo.optInt("PERIOD_CURRENT_COUNT", 0);
                    info.targetCount = extInfo.optInt("PERIOD_TARGET_COUNT", 0);
                    info.retryCount = Math.max(1, info.targetCount - info.currentCount);
                } else {
                    info.retryCount = 1;
                }
            } else {
                info.retryCount = 1;
            }

            info.browseSeconds = MemberNewParsers.readBrowseSeconds(taskItem);
            info.gameContract = GameCenterPlayRpcCall.INSTANCE.resolveContract(taskItem, taskConfig);

            return info;
        } catch (Exception e) {
            Log.error(host.TAG, "提取任务信息异常: " + e.getMessage());
            return null;
        }
    }
    

    /**
     * 安全执行单个任务
     */
    private boolean executeSingleTaskSafe(TaskInfo taskInfo, int attempt) {
        if (host.hasError1009) return false;
        try {
            if (taskInfo == null) return false;
            
            // 申请任务
            JSONObject applyResult = new JSONObject(MemberNewRpcCall.applyTask(taskInfo.taskName, taskInfo.taskId));
            
            // 检查1009错误
            if (applyResult.optInt("error", 0) == 1009) {
                host.hasError1009 = true;
                Log.error(host.TAG, "申请任务触发1009错误，设置会员冷却2小时");
                Status.setTemporaryStatusWithExpiry("MemberNew_1009", 2 * 60 * 60 * 1000);
                return false;
            }
            
            if (!MemberNew.SUCCESS.equalsIgnoreCase(applyResult.optString("resultCode"))) {
                Log.error(host.TAG, "申请任务失败: " + applyResult.optString("resultDesc"));
                TimeUtil.sleep(RandomUtil.nextInt(5000, 7000));
                return false;
            }

            // 动态从 applyResult 回传的 taskProcessVO 提取或校准 targetBusiness
            try {
                JSONObject resultData = applyResult.optJSONObject("resultData");
                JSONObject taskProcessVO = resultData != null ? resultData.optJSONObject("taskProcessVO") : null;
                if (taskProcessVO != null) {
                    JSONArray tbArray = taskProcessVO.optJSONArray("targetBusiness");
                    if (tbArray != null && tbArray.length() > 0) {
                        String tb = tbArray.getString(0);
                        String[] split = tb.split("#");
                        if (split.length > 0 && (taskInfo.businessType == null || taskInfo.businessType.isEmpty())) {
                            taskInfo.businessType = split[0];
                        }
                        if (split.length > 1 && (taskInfo.businessSubType == null || taskInfo.businessSubType.isEmpty())) {
                            taskInfo.businessSubType = split[1];
                        }
                        if (split.length > 2 && (taskInfo.businessId == null || taskInfo.businessId.isEmpty())) {
                            taskInfo.businessId = split[2];
                        }
                    }
                }
            } catch (Exception ignored) {}

            // 浏览类任务等待服务端要求时长（分段，单段不超过30秒）
            if (taskInfo.browseSeconds > 0) {
                Log.runtime(host.TAG, "浏览等待[" + taskInfo.taskName + "]#" + taskInfo.browseSeconds + "秒");
                int waited = 0;
                while (waited < taskInfo.browseSeconds) {
                    if (host.hasError1009) return false;
                    int chunk = Math.min(30, taskInfo.browseSeconds - waited);
                    TimeUtil.sleep(chunk * 1000);
                    waited += chunk;
                }
            }

            // 若为小游戏时长任务，上报小游戏时长
            if (taskInfo.gameContract != null) {
                try {
                    Log.other(host.TAG, "会员任务检测到小游戏[" + taskInfo.taskName + "]，开始上报时长(" + taskInfo.gameContract.getPlayTime() + "s)...");
                    GameCenterPlayRpcCall.INSTANCE.submitForAck(taskInfo.gameContract);
                    TimeUtil.sleep(1500);
                } catch (Throwable t) {
                    Log.error(host.TAG, "会员任务上报小游戏时长失败: " + t.getMessage());
                }
            }

            // 执行任务
            String bizParam = taskInfo.businessId;
            String bizSubType = (taskInfo.businessSubType != null && !taskInfo.businessSubType.isEmpty()) ? taskInfo.businessSubType : "UNLIMITED";
            String bizType = (taskInfo.businessType != null && !taskInfo.businessType.isEmpty()) ? taskInfo.businessType : "BROWSE";
            JSONObject executeResult = new JSONObject(MemberNewRpcCall.executeTask(bizParam, bizSubType, bizType));
            
            // 检查1009错误
            if (executeResult.optInt("error", 0) == 1009) {
                host.hasError1009 = true;
                Log.error(host.TAG, "执行任务触发1009错误，设置会员冷却2小时");
                Status.setTemporaryStatusWithExpiry("MemberNew_1009", 2 * 60 * 60 * 1000);
                return false;
            }
            
            if (MemberNew.SUCCESS.equalsIgnoreCase(executeResult.optString("resultCode"))) {
                String progress = taskInfo.isHybrid ? 
                    String.format(Locale.CHINA, "(%d/%d)", taskInfo.currentCount + attempt + 1, taskInfo.targetCount) : "";
                Log.other(host.getDisplayName() + "完成✅[" + taskInfo.taskName + progress + "]#" + taskInfo.rewardPoints + "积分");
                host.hasCompletedTask = true; // 标记有任务完成
                host.hasEmptyTask = false;
                return true;
            } else {
                Log.error(host.TAG, "执行任务失败: " + executeResult.optString("resultDesc"));
            }
        } catch (Exception e) {
            Log.error(host.TAG, "执行任务异常: " + e.getMessage());
        }
        return false;
    }


    /**
     * 安全处理OTHERS类型任务
     */
    void doOtherTaskSafe(JSONArray taskList) {
        if (taskList == null || taskList.length() == 0) {
            Log.other(host.TAG, "OTHERS任务列表为空");
            return;
        }

        for (int i = 0; i < taskList.length(); i++) {
            try {
                if (host.hasError1009) break;
                JSONObject taskItem = taskList.optJSONObject(i);
                if (taskItem == null) continue;

                OtherTaskInfo taskInfo = extractOtherTaskInfoSafe(taskItem);
                if (taskInfo == null || taskInfo.needExecuteTimes <= 0) continue;
                
                // 只处理 uvChangeBusinessType 类型任务
                if ("uvChangeBusinessType".equalsIgnoreCase(taskInfo.businessType)) {
                    handleGameTaskSafe(taskInfo.taskName, taskInfo.taskId, taskInfo.awardPoint, taskInfo.targetBusinessArray);
                }
                
            } catch (Exception e) {
                Log.error(host.TAG, "Others任务处理异常: " + e.getMessage());
            }
            
            TimeUtil.sleep(host.getExecuteIntervalInt());
        }
    }
    
    /**
     * OTHERS任务信息内部类
     */
    private static class OtherTaskInfo {
        String taskName;
        Long taskId;
        String awardPoint;
        String businessType;
        JSONArray targetBusinessArray;
        int needExecuteTimes;
    }
    
    /**
     * 安全提取OTHERS任务信息
     */
    private OtherTaskInfo extractOtherTaskInfoSafe(JSONObject taskItem) {
        try {
            if (taskItem == null) return null;
            
            JSONObject config = taskItem.optJSONObject("taskConfigInfo");
            if (config == null) {
                // 静默跳过非任务配置项（如 Banner、广告位）
                return null;
            }

            OtherTaskInfo info = new OtherTaskInfo();
            info.taskName = config.optString("name", "未知任务");
            info.taskId = config.optLong("id", -1L);
            info.businessType = config.optString("businessType", "");
            
            // 获取奖励积分
            JSONObject awardParam = config.optJSONObject("awardParam");
            info.awardPoint = awardParam != null ? awardParam.optString("awardParamPoint", "0") : "0";
            
            // 获取目标业务数组
            info.targetBusinessArray = config.optJSONArray("targetBusiness");
            if (info.targetBusinessArray == null || info.targetBusinessArray.length() == 0) {
                // 非目标可执行业务，静默跳过
                return null;
            }
            
            // 计算需要执行的次数
            boolean isHybrid = taskItem.optBoolean("hybrid", false);
            if (isHybrid) {
                JSONObject extInfo = taskItem.optJSONObject("extInfo");
                if (extInfo != null) {
                    int currentCount = extInfo.optInt("PERIOD_CURRENT_COUNT", 0);
                    int targetCount = extInfo.optInt("PERIOD_TARGET_COUNT", 0);
                    info.needExecuteTimes = Math.max(0, targetCount - currentCount);
                }
            } else {
                info.needExecuteTimes = 1;
            }
            
            return info;
        } catch (Exception e) {
            Log.error(host.TAG, "Others任务数据解析失败: " + e.getMessage());
            return null;
        }
    }



    /**
     * 安全处理游戏任务
     */
    private void handleGameTaskSafe(String taskName, Long taskId, String awardPoint, JSONArray targetBusinessArray) {
        if (host.hasError1009) return;
        try {
            if (targetBusinessArray == null || targetBusinessArray.length() == 0) {
                Log.error(host.TAG, "游戏任务目标业务数组为空");
                return;
            }
            
            String[] split = targetBusinessArray.getString(0).split("#");
            String ngfeKey = split.length > 1 ? split[0] : "";
            
            for (int i = 0; i < Math.min(1, MemberNew.MAX_EXECUTE_ATTEMPTS); i++) {
                try {
                    if (host.hasError1009) break;
                    // 申请任务
                    String applyRes = MemberNewRpcCall.applyTask(taskName, taskId);
                    if (MemberNewParsers.isResponseError1009(applyRes)) {
                        host.hasError1009 = true;
                        Log.error(host.TAG, "申请游戏任务触发1009错误");
                        break;
                    }
                    JSONObject applyResult = new JSONObject(applyRes);
                    TimeUtil.sleep(host.getExecuteIntervalInt());

                    if (!MemberNew.SUCCESS.equalsIgnoreCase(applyResult.optString("resultCode"))) {
                        Log.error(host.TAG, "游戏任务申请失败: " + applyResult.optString("resultDesc"));
                    } else {
                        if (host.hasError1009) break;
                        Log.runtime(host.TAG, "使用applyTask2申请游戏任务");
                        String applyRes2 = MemberNewRpcCall.applyTask2(taskId);
                        if (MemberNewParsers.isResponseError1009(applyRes2)) {
                            host.hasError1009 = true;
                            Log.error(host.TAG, "申请2游戏任务触发1009错误");
                            break;
                        }
                        JSONObject applyResult2 = new JSONObject(applyRes2);
                        TimeUtil.sleep(host.getExecuteIntervalInt());
                    }

                    if (host.hasError1009) break;
                    // 执行NGFE更新
                    String executeRes = MemberNewRpcCall.ngfeUpdate(ngfeKey);
                    if (MemberNewParsers.isResponseError1009(executeRes)) {
                        host.hasError1009 = true;
                        Log.error(host.TAG, "执行游戏任务触发1009错误");
                        break;
                    }
                    JSONObject executeResult = new JSONObject(executeRes);
                    TimeUtil.sleep(host.getExecuteIntervalInt());

                    if (executeResult.optBoolean("success")) {
                        Log.other(host.getDisplayName() + "完成✅[" + taskName + "]#" + awardPoint + "积分");
                        break; // 成功后退出循环
                    } else {
                        Log.error(host.TAG, "NGFE更新失败: " + executeResult);
                    }
                } catch (Exception e) {
                    Log.error(host.TAG, "游戏任务执行异常: " + e.getMessage());
                }
            }
        } catch (Exception e) {
            Log.error(host.TAG, "处理游戏任务异常: " + e.getMessage());
        }
    }



}
