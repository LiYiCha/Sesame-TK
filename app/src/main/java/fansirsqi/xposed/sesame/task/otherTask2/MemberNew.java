package fansirsqi.xposed.sesame.task.otherTask2;

import android.annotation.SuppressLint;

import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.function.Supplier;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import fansirsqi.xposed.sesame.data.Status;
import fansirsqi.xposed.sesame.task.otherTask.BaseCommTask;
import fansirsqi.xposed.sesame.task.otherTask.CompletedKeyEnum;
import fansirsqi.xposed.sesame.task.common.GameCenterPlayRpcCall;
import fansirsqi.xposed.sesame.util.GlobalThreadPools;
import fansirsqi.xposed.sesame.util.JsonUtil;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.RandomUtil;
import fansirsqi.xposed.sesame.util.TimeUtil;

public class MemberNew extends BaseCommTask {

    private final String TAG = "会员积分💎";
    private static final String SUCCESS = "success";
    private static final int MAX_RETRY_TIMES = 3;
    private static final int MAX_EXECUTE_ATTEMPTS = 3;
    private static final long COOLDOWN_ERROR_MS = 3 * 60 * 60 * 1000; // 3小时冷却（任务为空或1009错误）
    private static final long COOLDOWN_SUCCESS_MS =  2 * 60 * 60 * 1000; // 2小时冷却（有任务完成）
    private static final String MEMBER_EXECUTION_COOLDOWN_FLAG = "MemberNew_LastExecution";
    private static final String GAME60S_FLAG = "MemberNew_Game60s_Completed";
    
    // 任务执行状态标记
    private boolean hasCompletedTask = false;
    private boolean hasError1009 = false;
    private boolean hasEmptyTask = true;
    
    // 线程安全控制
    private final ReentrantLock executionLock = new ReentrantLock();
    private final AtomicBoolean isRunning = new AtomicBoolean(false);
    
    public MemberNew() {
        this.displayName = "会员积分💎";
    }
    private boolean isResponseError1009(String resStr) {
        if (resStr == null || resStr.isEmpty()) return false;
        try {
            JSONObject response = new JSONObject(resStr);
            String errorMessage = response.optString("errorMessage", "");
            String resultDesc = response.optString("resultDesc", "");
            String errorTip = response.optString("errorTip", "");
            if (errorMessage.contains("人气太旺") || errorMessage.contains("请稍后再试") ||
                resultDesc.contains("人气太旺") || resultDesc.contains("请稍后再试") ||
                response.optInt("error", 0) == 1009 || "1009".equals(errorTip)) {
                return true;
            }
        } catch (Exception ignored) {}
        return false;
    }

    private boolean checkResponseError1009(JSONObject response) {
        if (response == null) return false;
        String errorMessage = response.optString("errorMessage", "");
        String resultDesc = response.optString("resultDesc", "");
        String errorTip = response.optString("errorTip", "");
        if (errorMessage.contains("人气太旺") || errorMessage.contains("请稍后再试") ||
            resultDesc.contains("人气太旺") || resultDesc.contains("请稍后再试") ||
            response.optInt("error", 0) == 1009 || "1009".equals(errorTip)) {
            hasError1009 = true;
            Log.error(TAG, "服务器限流，设置会员冷却3小时");
            Status.setTemporaryStatusWithExpiry("MemberNew_1009", 3 * 60 * 60 * 1000);
            return true;
        }
        return false;
    }

    private boolean checkBoxError1009(JSONObject response) {
        if (response == null) return false;
        String errorMessage = response.optString("errorMessage", "");
        String resultDesc = response.optString("resultDesc", "");
        String errorTip = response.optString("errorTip", "");
        String resultCode = response.optString("resultCode", "");
        if (errorMessage.contains("人气太旺") || errorMessage.contains("请稍后再试") || errorMessage.contains("系统繁忙") ||
            resultDesc.contains("人气太旺") || resultDesc.contains("请稍后再试") || resultDesc.contains("系统繁忙") ||
            "PARAM_ILLEGAL".equals(resultCode) ||
            response.optInt("error", 0) == 1009 || "1009".equals(errorTip)) {
            Log.error(TAG, "宝箱服务器限流/系统繁忙，设置宝箱冷却3小时");
            Status.setTemporaryStatusWithExpiry("MemberNew_Box_1009", 3 * 60 * 60 * 1000);
            return true;
        }
        return false;
    }

    @SuppressLint("SimpleDateFormat")
    @Override
    protected void handle() {
        // 检查冷却时间或1009服务器限流
        if (Status.hasTemporaryStatusValid(MEMBER_EXECUTION_COOLDOWN_FLAG)) {
            long remainingTime = Status.getTemporaryStatusRemainingMinutes(MEMBER_EXECUTION_COOLDOWN_FLAG);
            Log.runtime(TAG, "距离上次执行间隔，还需等待" + remainingTime + "分钟，跳过本次调用");
            return;
        }
        boolean mainCooling = Status.hasTemporaryStatusValid("MemberNew_1009");
        boolean boxCooling = Status.hasTemporaryStatusValid("MemberNew_Box_1009");
        if (mainCooling && boxCooling && Status.hasFlagToday(GAME60S_FLAG)) {
            long remainingTime = Status.getTemporaryStatusRemainingMinutes("MemberNew_1009");
            Log.runtime(TAG, "服务器限流冷却中，还需等待" + remainingTime + "分钟，跳过本次调用");
            return;
        }

        // 线程安全检查 - 防止并发执行
        if (!isRunning.compareAndSet(false, true)) {
            Log.runtime(TAG, "任务正在执行中，跳过本次调用");
            return;
        }
        
        executionLock.lock();
        try {
            Log.runtime(TAG, "开始执行会员积分任务");
            
            // 重置状态标记
            hasCompletedTask = false;
            hasError1009 = false;
            hasEmptyTask = true;
            
            boolean initSuccess = false;
            // 1. 初始化会员中心（主任务冷却时不阻塞独立的宝箱/浮球与游戏试玩）
            if (!mainCooling && initMemberCenterSafe() && !hasError1009) {
                initSuccess = true;
                // 2. 处理签到
                if (handleSignInSafe() && !hasError1009) {
                    // 3. 优先处理首页宝箱与视频浮球（避免后续任务列表触发 1009 后影响浮球领取）
                    handBox();
                    // 4. 优先执行游戏中心试玩任务（40积分，避免被任务列表 1009 阻塞）
                    handleGame60sSafe();
                    // 5. 处理任务列表
                    handleTaskListsSafe();
                } else {
                    handBox();
                    handleGame60sSafe();
                }
            } else {
                if (mainCooling) {
                    long remainingTime = Status.getTemporaryStatusRemainingMinutes("MemberNew_1009");
                    Log.runtime(TAG, "主任务限流冷却中（剩余" + remainingTime + "分钟），仅尝试独立宝箱/浮球与试玩任务");
                }
                // 会员任务限流冷却时，仍独立尝试首页宝箱/视频浮球与未完成的试玩任务
                handBox();
                if (!hasError1009) {
                    handleGame60sSafe();
                }
            }
            
            if (initSuccess && !hasError1009) {
                // 4. 处理累积奖励
                handleTaskSuccessSafe();
                // 5. 查询积分
                queryPointCertSafe(1, 8, false);
            }
            
            // 根据执行结果设置不同的冷却时间
            long cooldownTime;
            String cooldownReason;
            if (hasError1009) {
                cooldownTime = COOLDOWN_ERROR_MS;
                cooldownReason = "触发1009错误";
            } else if (mainCooling) {
                Long mainExpiry = Status.getTemporaryStatusExpiry("MemberNew_1009");
                long remainMs = mainExpiry != null ? mainExpiry - System.currentTimeMillis() : COOLDOWN_ERROR_MS;
                cooldownTime = Math.min(COOLDOWN_ERROR_MS, Math.max(remainMs, 5 * 60_000L));
                cooldownReason = "主任务限流冷却中";
            } else if (hasEmptyTask && !hasCompletedTask) {
                cooldownTime = COOLDOWN_ERROR_MS;
                cooldownReason = "任务列表为空";
            } else if (hasCompletedTask) {
                cooldownTime = COOLDOWN_SUCCESS_MS;
                cooldownReason = "有任务完成";
            } else {
                cooldownTime = COOLDOWN_ERROR_MS;
                cooldownReason = "无可执行任务";
            }

            Status.setTemporaryStatusWithExpiry(MEMBER_EXECUTION_COOLDOWN_FLAG, cooldownTime);
            Long nextAvailableTime = Status.getTemporaryStatusExpiry(MEMBER_EXECUTION_COOLDOWN_FLAG);
            if (nextAvailableTime != null) {
                Log.other(TAG, "会员积分任务执行完成（" + cooldownReason + "），下次可执行时间：" +
                          new SimpleDateFormat("HH:mm:ss").format(new java.util.Date(nextAvailableTime)));
            }

        } catch (Throwable th) {
            if (th instanceof java.util.concurrent.CancellationException || th.getCause() instanceof InterruptedException) {
                Log.runtime(TAG, "会员积分任务已停止运行");
            } else {
                Log.error(TAG, "任务执行异常: " + th.getMessage());
                sleepRandomTime();
            }
        } finally {
            isRunning.set(false);
            executionLock.unlock();
            if (!Thread.currentThread().isInterrupted()) {
                TimeUtil.sleep(this.executeIntervalInt);
            }
        }
    }



    /**
     * 安全初始化会员中心
     */
    private boolean initMemberCenterSafe() {
        try {
            // 使用数组存储初始化方法，便于维护
            @SuppressWarnings("unchecked")
            Supplier<String>[] initTasks = new Supplier[] {
                () -> AntMemberRpcCall.PlayConsultFacadeConsult(), // 1. 签到页初始化
                () -> AntMemberRpcCall.queryMemberInfo(),         // 1.1 查询会员信息
                () -> AntMemberRpcCall.queryVajraPositionCarouselMessage(), // 2. 轮播消息
                () -> AntMemberRpcCall.queryVajraPositionCarouselMessageNew(), // 3. 金刚位信息
                () -> AntMemberRpcCall.commonTransFatigue(), // 4. 疲劳度查询
                () -> AntMemberRpcCall.queryReSignInCardInfo(), // 5. 补签卡查询
                () -> AntMemberRpcCall.queryCommonDeliveryInfo(), // 6. 投放配置查询
                () -> AntMemberRpcCall.batchQueryCommonDeliveryInfo(), // 7. 批量投放配置查询
                () -> AntMemberRpcCall.querySubscribeInfo(), // 8. 订阅状态查询
                () -> AntMemberRpcCall.queryGameEntranceInfo(), // 9. 游戏入口查询
                () -> AntMemberRpcCall.querySimpleIndex(), // 10. 大众会员积分查询
                () -> AntMemberRpcCall.queryGameTaskList(), // 11. 游戏中心任务列表
                () -> AntMemberRpcCall.queryMultiActivityDelivery(), // 12. 多活动投放咨询
                () -> AntMemberRpcCall.queryPointsTravelActivity(), // 13. 积分旅行咨询
                () -> AntMemberRpcCall.queryPointsJointActivity(), // 14. 积分联运咨询
                () -> AntMemberRpcCall.querySchoolPayActivity(), // 15. 支付活动咨询
                () -> AntMemberRpcCall.queryPayActivity() // 16. 支付活动咨询2
            };
            
            for (Supplier<String> task : initTasks) {
                try {
                    if (hasError1009) {
                        break;
                    }
                    String result = task.get();
                    if (isResponseError1009(result)) {
                        hasError1009 = true;
                        Log.error(TAG, "初始化步骤触发1009限流，设置会员冷却2小时");
                        Status.setTemporaryStatusWithExpiry("MemberNew_1009", 2 * 60 * 60 * 1000);
                        break;
                    }
                    TimeUtil.sleep(RandomUtil.nextInt(1500, 3000)); // 随机延迟，模拟真实行为
                } catch (Exception e) {
                    Log.error(TAG, "初始化步骤失败: " + e.getMessage());
                }
            }
            return true;
        } catch (Exception e) {
            Log.error(TAG, "会员中心初始化失败: " + e.getMessage());
            return false;
        }
    }
    
    /**
     * 安全处理签到
     */
    private boolean handleSignInSafe() {
        if (hasError1009) return false;
        try {
            boolean signDoneToday = Status.hasFlagToday(CompletedKeyEnum.MemberSignIn.name());
            boolean rewardChecked = Status.hasFlagToday("MemberNew_SignAddRewardChecked");
            if (!signDoneToday || !rewardChecked) {
                JSONObject response = new JSONObject(AntMemberRpcCall.queryMemberSigninCalendar(!signDoneToday));
                if (SUCCESS.equalsIgnoreCase(response.optString("resultCode"))) {
                    if (!signDoneToday) {
                        Log.other(this.displayName + "签到获得✅[" + response.optString("signinPoint") +
                                "积分]#已签到" + response.optString("signinSumDay") + "天");
                        Status.setFlagToday(CompletedKeyEnum.MemberSignIn.name());
                    }
                    if (claimContinuousSignAddRewards(response)) {
                        Status.setFlagToday("MemberNew_SignAddRewardChecked");
                    }
                } else if (!signDoneToday) {
                    Log.error(TAG, "签到失败: " + response.optString("resultDesc"));
                    checkResponseError1009(response);
                    TimeUtil.sleep(this.executeIntervalInt);
                    return false;
                }
            }
            TimeUtil.sleep(RandomUtil.nextInt(4000, 7000));
            return true;
        } catch (Exception e) {
            Log.error(TAG, "签到处理异常: " + e.getMessage());
            return false;
        }
    }

    /**
     * 解析并领取连续签到限时加赠阶段奖励；返回 true 表示无可领项或全部领取成功
     */
    private boolean claimContinuousSignAddRewards(JSONObject calendarJo) {
        try {
            JSONObject addInfo = calendarJo.optJSONObject("conditionSignAddRewardsInfo");
            JSONObject taskVo = addInfo != null ? addInfo.optJSONObject("userTaskProcessVO") : null;
            if (taskVo == null) return true;
            String taskProcessId = taskVo.optString("taskProcessId");
            int currentCount = taskVo.optInt("currentCount", 0);
            JSONArray stages = taskVo.optJSONArray("stageProcessList");
            if (taskProcessId.isEmpty() || stages == null) return true;

            boolean allHandled = true;
            for (int i = 0; i < stages.length(); i++) {
                JSONObject stage = stages.optJSONObject(i);
                if (stage == null) continue;
                String status = stage.optString("stageStatus").toUpperCase();
                if ("AWARDED".equals(status)) continue;
                int targetCount = stage.optInt("stageTargetCount", 0);
                String outBizNo = stage.optString("awardRelatedOutBizNo");
                if (outBizNo.isEmpty()) continue;
                boolean ready = "FINISHED".equals(status) || "COMPLETED".equals(status)
                        || "WAIT_AWARD".equals(status) || "CAN_AWARD".equals(status)
                        || (targetCount > 0 && currentCount >= targetCount);
                if (!ready) continue;

                String awardTips = stage.optString("awardTips");
                if (awardTips.isEmpty()) {
                    JSONObject mat = stage.optJSONObject("materialMap");
                    if (mat != null) awardTips = mat.optString("awardPoint") + "积分";
                }
                TimeUtil.sleep(300);
                String resp = fansirsqi.xposed.sesame.task.antMember.AntMemberRpcCall.awardMemberTaskProcess(outBizNo, taskProcessId);
                JSONObject awardJo = (resp != null && !resp.isEmpty()) ? new JSONObject(resp) : null;
                if (awardJo != null && awardJo.optBoolean("success")) {
                    Log.other(this.displayName + "连续" + targetCount + "天加赠领取✅#" + awardTips);
                } else {
                    allHandled = false;
                    Log.error(TAG, "连续签到加赠领取失败[stage=" + targetCount + "]: " + resp);
                }
            }
            return allHandled;
        } catch (Exception e) {
            Log.error(TAG, "连续签到加赠处理异常: " + e.getMessage());
            return false;
        }
    }
    
    /**
     * 安全处理任务列表
     */
    private void handleTaskListsSafe() {
        try {
            // 签到页任务列表
            signPageTaskListSafe();
            
            if (hasError1009) return;
            
            TimeUtil.sleep(RandomUtil.nextInt(4000, 7000));
            
            // 全部状态任务列表
            if (!Status.hasFlagToday("queryAllStatusTaskList")) {
                queryAllStatusTaskListSafe();
            }
            
            TimeUtil.sleep(RandomUtil.nextInt(4000, 7000));
            
            // 会员任务列表
            if (!Status.hasFlagToday("memTaskListQueryFacade")) {
                memTaskListQueryFacadeSafe();
            }

            // // 贴贴币权益目录（只读浏览，每日一次）
            // if (!Status.hasFlagToday("memberBillCoinBrowse")) {
            //     billCoinBrowseSafe();
            // }
        } catch (Exception e) {
            Log.error(TAG, "任务列表处理异常: " + e.getMessage());
        }
    }

    /**
     * 游戏中心试玩浏览任务：按任务要求时长分段上报并领奖
     */
    private void handleGame60sSafe() {
        if (hasError1009 || Status.hasFlagToday(GAME60S_FLAG)) return;
        try {
            String res = AntMemberRpcCall.externalGameHomePage();
            JSONObject response;
            try {
                response = new JSONObject(res);
            } catch (Exception e) {
                Log.error(TAG, "游戏试玩任务首页响应解析失败");
                return;
            }
            if (!response.optBoolean("success")) {
                Log.error(TAG, "游戏试玩任务首页查询失败: " + res);
                return;
            }
            JSONObject browseTask = response.optJSONObject("data") == null
                    ? null : response.optJSONObject("data").optJSONObject("browseTaskVO");
            if (browseTask == null) {
                Status.setFlagToday(GAME60S_FLAG);
                Log.runtime(TAG, "游戏试玩任务未下发，跳过");
                return;
            }

            String taskStatus = browseTask.optString("taskStatus").toUpperCase(Locale.ROOT);
            if ("RECEIVED".equals(taskStatus)) {
                Status.setFlagToday(GAME60S_FLAG);
                return;
            }

            String title = browseTask.optString("taskTitle");
            JSONObject floatingBall = browseTask.optJSONObject("floatingBallVO");
            int playSeconds = floatingBall != null ? floatingBall.optInt("timeSeconds", 0) : 0;
            if (playSeconds <= 0) {
                Integer parsed = GameCenterPlayRpcCall.INSTANCE.parseDurationSeconds(title);
                playSeconds = (parsed != null && parsed > 0) ? parsed : 60;
            }
            if (title.isEmpty()) {
                title = "试玩游戏" + playSeconds + "秒";
            }

            boolean alreadyFinished = "FINISHED".equals(taskStatus)
                    || "DONE".equals(taskStatus)
                    || "COMPLETED".equals(taskStatus);

            if (!alreadyFinished) {
                String appId = browseTask.optString("appId");
                String sceneExtInfo = browseTask.optString("sceneExtInfo");
                if (appId.isEmpty() || sceneExtInfo.isEmpty()) {
                    Log.error(TAG, "游戏试玩任务字段缺失 appId=" + (appId.isEmpty() ? "空" : "有")
                            + " sceneExtInfo=" + (sceneExtInfo.isEmpty() ? "空" : "有"));
                    return;
                }

                String gameSource = "";
                String gameJumpUrl = browseTask.optString("gameJumpUrl");
                if (!gameJumpUrl.isEmpty()) {
                    try {
                        android.net.Uri uri = android.net.Uri.parse(gameJumpUrl);
                        if (uri != null && uri.isHierarchical()) {
                            String chInfo = uri.getQueryParameter("chInfo");
                            if (chInfo != null && !chInfo.isEmpty()) {
                                gameSource = chInfo;
                            }
                        }
                    } catch (Exception ignored) {
                    }
                }
                if (gameSource.isEmpty()) {
                    gameSource = AntMemberRpcCall.GAME60S_SOURCE;
                }

                TimeUtil.sleep(RandomUtil.nextInt(1500, 3000));
                if (Thread.currentThread().isInterrupted()) return;
                Log.other(TAG, "开始执行游戏试玩任务(" + playSeconds + "秒)#" + title);

                int reported = 0;
                while (reported < playSeconds) {
                    if (Thread.currentThread().isInterrupted()) return;
                    int chunk = Math.min(30, playSeconds - reported);
                    TimeUtil.sleep(chunk * 1000L + RandomUtil.nextInt(300, 800));
                    if (Thread.currentThread().isInterrupted()) return;
                    boolean isLastChunk = (reported + chunk >= playSeconds);
                    int reportSec = isLastChunk ? chunk + 1 : chunk;
                    GameCenterPlayRpcCall.DurationAck ack = GameCenterPlayRpcCall.INSTANCE.submitForAck(
                            new GameCenterPlayRpcCall.Contract(appId, reportSec, gameSource));
                    if (!ack.getAccepted()) {
                        Log.error(TAG, "游戏试玩时长上报失败(" + (reported + chunk) + "/" + playSeconds + "s): " + ack.getRaw());
                        Log.other(TAG, "游戏试玩任务中断❌#" + title + "（时长上报失败）");
                        return;
                    }
                    reported += chunk;
                    if (!isLastChunk) {
                        TimeUtil.sleep(RandomUtil.nextInt(800, 1500));
                    }
                }

                TimeUtil.sleep(RandomUtil.nextInt(1500, 3000));
                if (Thread.currentThread().isInterrupted()) return;
                String completeRes = AntMemberRpcCall.externalCompleteBrowseTask(sceneExtInfo);
                JSONObject completeResponse;
                try {
                    completeResponse = new JSONObject(completeRes);
                } catch (Exception e) {
                    Log.error(TAG, "游戏试玩完成响应解析失败");
                    Log.other(TAG, "游戏试玩任务未完成⚠️#" + title);
                    return;
                }
                if (!completeResponse.optBoolean("success")) {
                    String errMsg = completeResponse.optString("desc");
                    if (errMsg.isEmpty()) errMsg = completeResponse.optString("resultDesc");
                    if (errMsg.isEmpty()) errMsg = completeResponse.optString("errorMsg");
                    if (errMsg.isEmpty()) errMsg = completeResponse.optString("resultCode");
                    if (errMsg.isEmpty()) errMsg = completeResponse.optString("code");
                    Log.error(TAG, "游戏试玩任务完成失败: " + completeResponse);
                    Log.other(TAG, "游戏试玩任务未完成⚠️#" + title + (errMsg.isEmpty() ? "" : "#" + errMsg));
                    return;
                }
            }

            TimeUtil.sleep(RandomUtil.nextInt(1500, 3000));
            if (Thread.currentThread().isInterrupted()) return;
            String prizeRes = AntMemberRpcCall.externalBatchReceiveTaskPrize();
            JSONObject prizeResponse;
            try {
                prizeResponse = new JSONObject(prizeRes);
            } catch (Exception e) {
                Log.error(TAG, "游戏试玩领奖响应解析失败");
                return;
            }
            if (!prizeResponse.optBoolean("success")) {
                String errorCode = prizeResponse.optString("errorCode");
                String errMsg = prizeResponse.optString("desc");
                if (errMsg.isEmpty()) errMsg = prizeResponse.optString("resultDesc");
                if (errMsg.isEmpty()) errMsg = prizeResponse.optString("errorMsg");
                if (errMsg.isEmpty()) errMsg = prizeResponse.optString("resultCode");
                if (errMsg.isEmpty()) errMsg = prizeResponse.optString("code");
                if ("ALREADY_CLAIMED_REWARD".equals(errorCode) || errMsg.contains("奖励已全部领取")) {
                    Status.setFlagToday(GAME60S_FLAG);
                    Log.runtime(TAG, "游戏试玩任务今日奖励已全部领取#" + title);
                    return;
                }
                Log.error(TAG, "游戏试玩任务领奖失败: " + prizeRes);
                Log.other(TAG, "游戏试玩任务领奖失败⚠️#" + title + (errMsg.isEmpty() ? "" : "#" + errMsg));
                return;
            }
            Status.setFlagToday(GAME60S_FLAG);
            Log.other(TAG, "游戏试玩任务完成✅(" + playSeconds + "秒)#" + title);
        } catch (Exception e) {
            Log.error(TAG, "游戏试玩任务异常: " + e.getMessage());
        }
    }

    /**
     * 只读浏览贴贴币权益目录（不自动兑换）
     */
    private void billCoinBrowseSafe() {
        try {
            JSONObject shop = new JSONObject(AntMemberRpcCall.queryBillCoinShop());
            if (!"200".equals(shop.optString("resultCode"))) {
                Log.error(TAG, "贴贴币目录查询失败: " + shop);
                return;
            }
            java.util.Set<String> seen = new java.util.HashSet<>();
            StringBuilder names = new StringBuilder();
            int pageNo = 1;
            while (pageNo <= 50) {
                TimeUtil.sleep(RandomUtil.nextInt(2000, 4000));
                JSONObject resp = new JSONObject(AntMemberRpcCall.queryBillCoinProducts(pageNo));
                if (!resp.optBoolean("success")) {
                    Log.error(TAG, "贴贴币商品列表查询失败: " + resp);
                    return;
                }
                JSONObject data = resp.optJSONObject("data");
                JSONArray productList = data == null ? null : data.optJSONArray("productList");
                if (productList != null) {
                    for (int i = 0; i < productList.length(); i++) {
                        JSONObject product = productList.optJSONObject(i);
                        if (product == null) continue;
                        String prizeId = product.optString("prizeId");
                        if (prizeId.isEmpty() || !seen.add(prizeId)) continue;
                        String name = product.optString("productName", product.optString("name", prizeId));
                        if (names.length() > 0) names.append("、");
                        if (names.length() < 120) names.append(name);
                    }
                }
                if (data == null || !data.optBoolean("hasNextPage")) break;
                pageNo++;
            }
            Status.setFlagToday("memberBillCoinBrowse");
            Log.other(TAG, "贴贴币权益目录✅[" + seen.size() + "件] " + names);
        } catch (Exception e) {
            Log.error(TAG, "贴贴币目录浏览异常: " + e.getMessage());
        }
    }
    
    /**
     * 安全处理累积任务奖励
     */
    private void handleTaskSuccessSafe() {
        if (hasError1009) return;
        try {
            JSONObject response = new JSONObject(AntMemberRpcCall.queryAccumulateTask());
            if (response.optBoolean("success")) {
                JSONArray availableTaskProcessList = response.optJSONArray("availableTaskProcessList");
                if (availableTaskProcessList == null || availableTaskProcessList.length() == 0) {
                    return;
                }
                
                JSONObject processList = availableTaskProcessList.getJSONObject(0);
                String taskProcessId = String.valueOf(processList.optLong("taskProcessId"));
                int currentCount = processList.optInt("currentCount");
                int targetCount = processList.optInt("targetCount");
                JSONArray stageProcessList = processList.optJSONArray("stageProcessList");
                
                if (stageProcessList != null) {
                    for (int i = 0; i < stageProcessList.length(); i++) {
                        try {
                            if (hasError1009) break;
                            JSONObject stageProcess = stageProcessList.getJSONObject(i);
                            String stageStatus = stageProcess.optString("stageStatus");
                            
                            if ("COMPLETE".equals(stageStatus)) {
                                String awardRelatedOutBizNo = stageProcess.optString("awardRelatedOutBizNo");
                                int awardPoint = stageProcess.optInt("awardPoint");
                                
                                JSONObject result = new JSONObject(AntMemberRpcCall.receivePointAward(taskProcessId, awardRelatedOutBizNo));
                                if (result.optBoolean("success")) {
                                    Log.other(this.displayName + "当前进度[" + currentCount + "/" + targetCount + "]处理阶段奖励");
                                    Log.other(this.displayName + "领取奖励✅+" + awardPoint + "积分");
                                } else {
                                    Log.error(TAG, "领取奖励失败: " + result);
                                }
                            }
                            TimeUtil.sleep(2354);
                        } catch (Exception e) {
                            Log.error(TAG, "处理阶段奖励异常: " + e.getMessage());
                        }
                    }
                }
            } else {
                Log.error(TAG, "查询累积任务失败: " + response);
            }
        } catch (Exception e) {
            Log.error(TAG, "处理累积任务异常: " + e.getMessage());
        }
    }
    /**
     * 安全处理BROWSE类型任务
     */
    private boolean doTaskSafe(JSONArray taskList) {
        boolean hasCompletedAnyTask = false;

        if (taskList == null || taskList.length() == 0) {
            return hasCompletedAnyTask;
        }

        for (int i = 0; i < taskList.length(); i++) {
            try {
                if (hasError1009) break;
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
                for (int attempt = 0; attempt < Math.min(taskInfo.retryCount, MAX_EXECUTE_ATTEMPTS); attempt++) {
                    if (hasError1009) break;
                    if (executeSingleTaskSafe(taskInfo, attempt)) {
                        hasCompletedAnyTask = true;
                    }
                    sleepRandomTime();
                }
                
                sleepRandomTime();
            } catch (Exception e) {
                Log.error(TAG, "处理任务异常: " + e.getMessage());
                TimeUtil.sleep(this.executeIntervalInt);
            }
        }

        TimeUtil.sleep(this.executeIntervalInt);
        return hasCompletedAnyTask;
    }

    /**
     * 安全处理广告任务
     */
    private void doAdTaskSafe(JSONObject taskItem) {
        if (hasError1009) return;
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
                        Log.error(TAG, "广告任务报名失败[" + title + "]: " + applyRaw);
                        return;
                    }
                    if (checkResponseError1009(applyJo)) {
                        return;
                    }
                    if (!applyJo.optBoolean("success", false) && !"SUCCESS".equalsIgnoreCase(applyJo.optString("resultCode"))) {
                        Log.error(TAG, "广告任务报名失败[" + title + "]: " + applyRaw);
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

                JSONObject response = new JSONObject(AntMemberRpcCall.adTaskFinish(bizId));
                
                sleepRandomTime();
                
                // 检查1009错误
                if (response.optInt("error", 0) == 1009) {
                    hasError1009 = true;
                    Log.error(TAG, "广告任务触发1009错误，设置会员冷却2小时");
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
                        Log.other(this.displayName + "完成✅[" + title + "]+" + 
                                 rewardData.optString("rewardAmount") + rewardData.optString("rewardTypeName"));
                        hasCompletedTask = true; // 标记有任务完成
                        hasEmptyTask = false;
                    }
                }
            }
            GlobalThreadPools.sleep(RandomUtil.nextInt(5000, 10000));
        } catch (Exception e) {
            String detail = (e.getMessage() == null) ? "无详细信息" : e.getMessage();
            Log.error(TAG, "广告任务处理异常: " + e.getClass().getSimpleName() + " - " + detail);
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

            info.browseSeconds = readBrowseSeconds(taskItem);
            info.gameContract = GameCenterPlayRpcCall.INSTANCE.resolveContract(taskItem, taskConfig);

            return info;
        } catch (Exception e) {
            Log.error(TAG, "提取任务信息异常: " + e.getMessage());
            return null;
        }
    }
    
    /**
     * 读取浏览类任务要求时长（单次封顶120秒）
     */
    private int readBrowseSeconds(JSONObject taskItem) {
        try {
            JSONObject config = taskItem.optJSONObject("taskConfigInfo");
            int s = config != null ? config.optInt("browseSeconds", 0) : 0;
            return Math.max(0, Math.min(s, 120));
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * 安全执行单个任务
     */
    private boolean executeSingleTaskSafe(TaskInfo taskInfo, int attempt) {
        if (hasError1009) return false;
        try {
            if (taskInfo == null) return false;
            
            // 申请任务
            JSONObject applyResult = new JSONObject(AntMemberRpcCall.applyTask(taskInfo.taskName, taskInfo.taskId));
            
            // 检查1009错误
            if (applyResult.optInt("error", 0) == 1009) {
                hasError1009 = true;
                Log.error(TAG, "申请任务触发1009错误，设置会员冷却2小时");
                Status.setTemporaryStatusWithExpiry("MemberNew_1009", 2 * 60 * 60 * 1000);
                return false;
            }
            
            if (!SUCCESS.equalsIgnoreCase(applyResult.optString("resultCode"))) {
                Log.error(TAG, "申请任务失败: " + applyResult.optString("resultDesc"));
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
                Log.runtime(TAG, "浏览等待[" + taskInfo.taskName + "]#" + taskInfo.browseSeconds + "秒");
                int waited = 0;
                while (waited < taskInfo.browseSeconds) {
                    if (hasError1009) return false;
                    int chunk = Math.min(30, taskInfo.browseSeconds - waited);
                    TimeUtil.sleep(chunk * 1000);
                    waited += chunk;
                }
            }

            // 若为小游戏时长任务，上报小游戏时长
            if (taskInfo.gameContract != null) {
                try {
                    Log.other(TAG, "会员任务检测到小游戏[" + taskInfo.taskName + "]，开始上报时长(" + taskInfo.gameContract.getPlayTime() + "s)...");
                    GameCenterPlayRpcCall.INSTANCE.submitForAck(taskInfo.gameContract);
                    TimeUtil.sleep(1500);
                } catch (Throwable t) {
                    Log.error(TAG, "会员任务上报小游戏时长失败: " + t.getMessage());
                }
            }

            // 执行任务
            String bizParam = taskInfo.businessId;
            String bizSubType = (taskInfo.businessSubType != null && !taskInfo.businessSubType.isEmpty()) ? taskInfo.businessSubType : "UNLIMITED";
            String bizType = (taskInfo.businessType != null && !taskInfo.businessType.isEmpty()) ? taskInfo.businessType : "BROWSE";
            JSONObject executeResult = new JSONObject(AntMemberRpcCall.executeTask(bizParam, bizSubType, bizType));
            
            // 检查1009错误
            if (executeResult.optInt("error", 0) == 1009) {
                hasError1009 = true;
                Log.error(TAG, "执行任务触发1009错误，设置会员冷却2小时");
                Status.setTemporaryStatusWithExpiry("MemberNew_1009", 2 * 60 * 60 * 1000);
                return false;
            }
            
            if (SUCCESS.equalsIgnoreCase(executeResult.optString("resultCode"))) {
                String progress = taskInfo.isHybrid ? 
                    String.format(Locale.CHINA, "(%d/%d)", taskInfo.currentCount + attempt + 1, taskInfo.targetCount) : "";
                Log.other(this.displayName + "完成✅[" + taskInfo.taskName + progress + "]#" + taskInfo.rewardPoints + "积分");
                hasCompletedTask = true; // 标记有任务完成
                hasEmptyTask = false;
                return true;
            } else {
                Log.error(TAG, "执行任务失败: " + executeResult.optString("resultDesc"));
            }
        } catch (Exception e) {
            Log.error(TAG, "执行任务异常: " + e.getMessage());
        }
        return false;
    }


    /**
     * 安全处理OTHERS类型任务
     */
    private void doOtherTaskSafe(JSONArray taskList) {
        if (taskList == null || taskList.length() == 0) {
            Log.other(TAG, "OTHERS任务列表为空");
            return;
        }

        for (int i = 0; i < taskList.length(); i++) {
            try {
                if (hasError1009) break;
                JSONObject taskItem = taskList.optJSONObject(i);
                if (taskItem == null) continue;

                OtherTaskInfo taskInfo = extractOtherTaskInfoSafe(taskItem);
                if (taskInfo == null || taskInfo.needExecuteTimes <= 0) continue;
                
                // 只处理 uvChangeBusinessType 类型任务
                if ("uvChangeBusinessType".equalsIgnoreCase(taskInfo.businessType)) {
                    handleGameTaskSafe(taskInfo.taskName, taskInfo.taskId, taskInfo.awardPoint, taskInfo.targetBusinessArray);
                }
                
            } catch (Exception e) {
                Log.error(TAG, "Others任务处理异常: " + e.getMessage());
            }
            
            TimeUtil.sleep(this.executeIntervalInt);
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
            Log.error(TAG, "Others任务数据解析失败: " + e.getMessage());
            return null;
        }
    }



    /**
     * 安全处理游戏任务
     */
    private void handleGameTaskSafe(String taskName, Long taskId, String awardPoint, JSONArray targetBusinessArray) {
        if (hasError1009) return;
        try {
            if (targetBusinessArray == null || targetBusinessArray.length() == 0) {
                Log.error(TAG, "游戏任务目标业务数组为空");
                return;
            }
            
            String[] split = targetBusinessArray.getString(0).split("#");
            String ngfeKey = split.length > 1 ? split[0] : "";
            
            for (int i = 0; i < Math.min(1, MAX_EXECUTE_ATTEMPTS); i++) {
                try {
                    if (hasError1009) break;
                    // 申请任务
                    String applyRes = AntMemberRpcCall.applyTask(taskName, taskId);
                    if (isResponseError1009(applyRes)) {
                        hasError1009 = true;
                        Log.error(TAG, "申请游戏任务触发1009错误");
                        break;
                    }
                    JSONObject applyResult = new JSONObject(applyRes);
                    TimeUtil.sleep(this.executeIntervalInt);

                    if (!SUCCESS.equalsIgnoreCase(applyResult.optString("resultCode"))) {
                        Log.error(TAG, "游戏任务申请失败: " + applyResult.optString("resultDesc"));
                    } else {
                        if (hasError1009) break;
                        Log.runtime(TAG, "使用applyTask2申请游戏任务");
                        String applyRes2 = AntMemberRpcCall.applyTask2(taskId);
                        if (isResponseError1009(applyRes2)) {
                            hasError1009 = true;
                            Log.error(TAG, "申请2游戏任务触发1009错误");
                            break;
                        }
                        JSONObject applyResult2 = new JSONObject(applyRes2);
                        TimeUtil.sleep(this.executeIntervalInt);
                    }

                    if (hasError1009) break;
                    // 执行NGFE更新
                    String executeRes = AntMemberRpcCall.ngfeUpdate(ngfeKey);
                    if (isResponseError1009(executeRes)) {
                        hasError1009 = true;
                        Log.error(TAG, "执行游戏任务触发1009错误");
                        break;
                    }
                    JSONObject executeResult = new JSONObject(executeRes);
                    TimeUtil.sleep(this.executeIntervalInt);

                    if (executeResult.optBoolean("success")) {
                        Log.other(this.displayName + "完成✅[" + taskName + "]#" + awardPoint + "积分");
                        break; // 成功后退出循环
                    } else {
                        Log.error(TAG, "NGFE更新失败: " + executeResult);
                    }
                } catch (Exception e) {
                    Log.error(TAG, "游戏任务执行异常: " + e.getMessage());
                }
            }
        } catch (Exception e) {
            Log.error(TAG, "处理游戏任务异常: " + e.getMessage());
        }
    }



    /**
     * 安全查询签到页任务列表并执行（分页拉全，同一轮共用一个 session）
     */
    private void signPageTaskListSafe() {
        java.util.Set<Long> seenIds = new java.util.HashSet<>();
        String session = java.util.UUID.randomUUID().toString();
        int pageNo = 1;
        int retryCount = 0;
        while (retryCount < MAX_RETRY_TIMES && pageNo <= 64) {
            try {
                TimeUtil.sleep(RandomUtil.nextInt(5000, 7000));
                JSONObject response = new JSONObject(AntMemberRpcCall.signPageTaskList(pageNo, session));
                TimeUtil.sleep(RandomUtil.nextInt(3000, 5000));

                if (response.optBoolean("success")) {
                    JSONObject resultData = response.optJSONObject("resultData");
                    if (resultData == null) {
                        retryCount++;
                        continue;
                    }

                    JSONArray categoryTaskList = resultData.optJSONArray("categoryTaskList");
                    if (categoryTaskList == null) {
                        retryCount++;
                        continue;
                    }

                    int beforeCount = seenIds.size();
                    for (int i = 0; i < categoryTaskList.length(); i++) {
                        try {
                            JSONObject category = categoryTaskList.getJSONObject(i);
                            JSONArray taskArray = category.optJSONArray("taskProcessVOList");
                            String type = category.optString("type");

                            if (taskArray == null || taskArray.length() == 0) {
                                continue;
                            }

                            collectTaskIds(taskArray, seenIds);

                            if ("OTHERS".equalsIgnoreCase(type)) {
                                doOtherTaskSafe(taskArray);
                            } else if ("BROWSE".equalsIgnoreCase(type)) {
                                doTaskSafe(taskArray);
                            }
                        } catch (Exception e) {
                            Log.error(TAG, "处理任务分类异常: " + e.getMessage());
                        }
                    }

                    JSONArray topAdTaskList = resultData.optJSONArray("adTaskList");
                    if (topAdTaskList != null && topAdTaskList.length() > 0) {
                        for (int k = 0; k < topAdTaskList.length(); k++) {
                            JSONObject adItem = topAdTaskList.optJSONObject(k);
                            if (adItem != null) {
                                doAdTaskSafe(adItem);
                            }
                        }
                    }
                    JSONArray topPureTaskList = resultData.optJSONArray("pureTaskList");
                    if (topPureTaskList != null && topPureTaskList.length() > 0) {
                        doTaskSafe(topPureTaskList);
                    }

                    TimeUtil.sleep(RandomUtil.nextInt(1000, 2000));
                    // 本页没有新任务，说明已拉全
                    if (seenIds.size() == beforeCount) {
                        break;
                    }
                    pageNo++;
                } else {
                    Log.error(TAG, "签到页任务列表请求失败: " + response);
                    if (checkResponseError1009(response)) {
                        break;
                    }
                    retryCount++;
                }

            } catch (Exception e) {
                Log.error(TAG, "签到页任务列表处理异常: " + e.getMessage());
                retryCount++;
            }

            if (retryCount < MAX_RETRY_TIMES) {
                TimeUtil.sleep(this.executeIntervalInt);
            }
        }

        if (retryCount >= MAX_RETRY_TIMES) {
            Log.error(TAG, "签到页任务列表处理重试次数已达上限");
        }

        sleepRandomTime();
    }

    /**
     * 收集任务id用于分页去重
     */
    private void collectTaskIds(JSONArray taskArray, java.util.Set<Long> seenIds) {
        for (int i = 0; i < taskArray.length(); i++) {
            JSONObject taskItem = taskArray.optJSONObject(i);
            if (taskItem == null) continue;
            JSONObject config = taskItem.optJSONObject("taskConfigInfo");
            long id = config != null ? config.optLong("id", -1L) : -1L;
            if (id > 0) seenIds.add(id);
        }
    }


    /**
     * 安全查询积分证书
     */
    public void queryPointCertSafe(int page, int pageSize, boolean isRecursive) {
        if (hasError1009) return;
        try {
            JSONObject response = new JSONObject(AntMemberRpcCall.queryPointCert(page, pageSize));
            TimeUtil.sleep(RandomUtil.nextInt(3000, 5000));
            
            if (SUCCESS.equalsIgnoreCase(response.optString("resultCode"))) {
                boolean hasNextPage = response.optBoolean("hasNextPage");
                JSONArray certList = response.optJSONArray("certList");
                
                if (certList != null) {
                    for (int i = 0; i < certList.length(); i++) {
                        try {
                            if (hasError1009) break;
                            JSONObject cert = certList.getJSONObject(i);
                            String bizTitle = cert.optString("bizTitle");
                            String certId = cert.optString("id");
                            int pointAmount = cert.optInt("pointAmount");
                            
                            TimeUtil.sleep(this.executeIntervalInt);
                            
                            JSONObject receiveResult = new JSONObject(AntMemberRpcCall.receivePointByUser(certId));
                            if (SUCCESS.equalsIgnoreCase(receiveResult.optString("resultCode"))) {
                                Log.other(this.displayName + "领取奖励✅[" + bizTitle + "]#" + pointAmount + "积分");
                            } else {
                                Log.error(TAG, "领取积分失败: " + receiveResult.optString("resultDesc"));
                            }
                        } catch (Exception e) {
                            Log.error(TAG, "处理积分证书异常: " + e.getMessage());
                        }
                    }
                }
                
                if (hasNextPage && isRecursive) {
                    queryPointCertSafe(page + 1, pageSize, isRecursive);
                }
                
                TimeUtil.sleep(this.executeIntervalInt);
            } else {
                Log.error(TAG, "查询积分证书失败: " + response.optString("resultDesc"));
                TimeUtil.sleep(this.executeIntervalInt);
            }
        } catch (Exception e) {
            Log.error(TAG, "查询积分证书异常: " + e.getMessage());
            TimeUtil.sleep(this.executeIntervalInt);
        }
    }

    public void memTaskListQueryFacade() {
        try {
            if (Status.hasFlagToday("memTaskListQueryFacade")) {
                return;
            }
            long time = System.currentTimeMillis();
            JSONObject requestString = new JSONObject(AntMemberRpcCall.signPageTaskList());
            if (!requestString.optBoolean("success")) {
                Status.setFlagToday("memTaskListQueryFacade");
                Log.error(TAG,"signPageTaskList任务列表出错❌:"+requestString);
                GlobalThreadPools.sleep(RandomUtil.nextInt(1000, 2000));
                return;
            }
            JSONArray jSONArray = requestString.getJSONObject("resultData").getJSONArray("adTaskList");
            for (int i = 0; i < jSONArray.length(); i++) {
                JSONObject jSONObject = jSONArray.optJSONObject(i);
                if (jSONObject == null) continue;
                doAdTaskSafe(jSONObject);
                GlobalThreadPools.sleep(RandomUtil.nextInt(5000, 10000));
            }
            GlobalThreadPools.sleep(RandomUtil.nextInt(2000, 3000));
        } catch (Exception e) {
            Log.error(TAG+"memTaskListQueryFacade err :" + e);
            GlobalThreadPools.sleep(RandomUtil.nextInt(2000, 3000));
        }finally {
            Status.setFlagToday("memTaskListQueryFacade");
        }
    }

    /**
     * 安全随机休眠
     */
    private void sleepRandomTime() {
        try {
            int sleepTime = RandomUtil.nextInt(15000, 20000);
            if (sleepTime > 0) {
                TimeUtil.sleep(sleepTime);
            } else {
                TimeUtil.sleep(15254);
            }
        } catch (Exception e) {
            Log.error(TAG, "随机休眠异常: " + e.getMessage());
        }
    }

    /**
     * 安全查询全部状态任务列表
     */
    private void queryAllStatusTaskListSafe() {
        queryAllStatusTaskListSafe(0);
    }

    private void queryAllStatusTaskListSafe(int depth) {
        if (depth >= 3) return;
        try {
            JSONObject response = new JSONObject(AntMemberRpcCall.queryAllStatusTaskListNew());
            if (response.optBoolean("success")) {
                // 只有成功返回后，才设置今日已完成标记
                Status.setFlagToday("queryAllStatusTaskList");
                JSONObject resultData = response.optJSONObject("resultData");
                if (resultData != null) {
                    boolean didAny = false;
                    JSONArray availableTaskList = resultData.optJSONArray("availableTaskList");
                    if (availableTaskList != null && availableTaskList.length() > 0) {
                        didAny |= doTaskSafe(availableTaskList);
                    }
                    for (String arrKey : new String[] { "taskProcessVOList", "pureTaskList", "adTaskList" }) {
                        JSONArray extraArr = resultData.optJSONArray(arrKey);
                        if (extraArr != null && extraArr.length() > 0) {
                            didAny |= doTaskSafe(extraArr);
                        }
                    }
                    if (didAny) {
                        queryAllStatusTaskListSafe(depth + 1);
                    }
                    sleepRandomTime();
                    return;
                }
            } else {
                Log.error(TAG, "查询全部状态任务列表失败: " + response);
                checkResponseError1009(response);
                // 失败时不设置今日已完成标记，以便下次重新尝试
            }
            sleepRandomTime();
        } catch (Exception e) {
            Log.error(TAG, "查询全部状态任务列表异常: " + e.getMessage());
            TimeUtil.sleep(this.executeIntervalInt);
        }
    }

    /**
     * 安全查询会员任务列表
     */
    public void memTaskListQueryFacadeSafe() {
        try {
            if (Status.hasFlagToday("memTaskListQueryFacade")) {
                return;
            }
            
            JSONObject response = new JSONObject(AntMemberRpcCall.signPageTaskList());
            
            if (!response.optBoolean("success")) {
                Log.error(TAG, "会员任务列表请求失败: " + response);
                checkResponseError1009(response);
                GlobalThreadPools.sleep(RandomUtil.nextInt(1000, 2000));
                return;
            }
            
            // 成功请求，设置今日已完成标记
            Status.setFlagToday("memTaskListQueryFacade");
            
            JSONObject resultData = response.optJSONObject("resultData");
            if (resultData == null) {
                Log.error(TAG, "会员任务结果数据为空");
                return;
            }
            
            JSONArray adTaskList = resultData.optJSONArray("adTaskList");
            if (adTaskList == null) {
                Log.error(TAG, "广告任务列表为空");
                return;
            }
            
            for (int i = 0; i < adTaskList.length(); i++) {
                try {
                    if (hasError1009) break;
                    JSONObject adTask = adTaskList.optJSONObject(i);
                    if (adTask == null) continue;
                    doAdTaskSafe(adTask);
                    GlobalThreadPools.sleep(RandomUtil.nextInt(5000, 10000));
                } catch (Exception e) {
                    Log.error(TAG, "处理广告任务异常: " + e.getMessage());
                }
            }
            
            GlobalThreadPools.sleep(RandomUtil.nextInt(2000, 3000));
        } catch (Exception e) {
            Log.error(TAG, "会员任务列表查询异常: " + e.getMessage());
            GlobalThreadPools.sleep(RandomUtil.nextInt(2000, 3000));
        }
    }

    // ==========完成宝箱任务
    /**
     * 处理宝箱任务（开宝箱 + 视频浮球 + 广告任务，补充查询金刚位浮球确保双入口全覆盖）
     */
    private void handBox() {
        if (Status.hasTemporaryStatusValid("MemberNew_Box_1009")) {
            Log.runtime(TAG, "宝箱限流冷却中，跳过宝箱任务");
            return;
        }
        try {
            java.util.List<JSONObject> ballObjects = new java.util.ArrayList<>();
            java.util.Set<String> seenBallKeys = new java.util.HashSet<>();

            String queryResponse = AntMemberRpcCall.querySignFloatingBall();
            JSONObject json = (queryResponse != null && !queryResponse.isEmpty())
                    ? new JSONObject(queryResponse) : null;
            if (json != null) {
                if (checkBoxError1009(json)) {
                    return;
                }
                if (json.optBoolean("success")) {
                    collectFloatingBallCandidate(json, ballObjects, seenBallKeys);
                } else {
                    Log.runtime(TAG, "querySignFloatingBall 未成功: " + json.optString("resultDesc", queryResponse));
                }
            }

            if (!hasError1009 && !Status.hasTemporaryStatusValid("MemberNew_Box_1009")) {
                String vajraRaw = fansirsqi.xposed.sesame.task.antMember.AntMemberRpcCall
                        .queryEarnPointVajraPositionInfo();
                if (vajraRaw != null && !vajraRaw.isEmpty()) {
                    JSONObject vajraJo = new JSONObject(vajraRaw);
                    if (checkBoxError1009(vajraJo)) {
                        return;
                    }
                    if (vajraJo.optBoolean("success")) {
                        JSONArray infoList = vajraJo.optJSONArray("infoList");
                        if (infoList != null) {
                            for (int i = 0; i < infoList.length(); i++) {
                                JSONObject item = infoList.optJSONObject(i);
                                JSONObject ballInfo = item != null ? item.optJSONObject("floatingBallInfo") : null;
                                if (ballInfo != null) {
                                    collectFloatingBallCandidate(ballInfo, ballObjects, seenBallKeys);
                                }
                            }
                        }
                    }
                }
            }

            if (ballObjects.isEmpty()) {
                Log.runtime(TAG, "宝箱/视频浮球任务信息为空");
                return;
            }
            for (JSONObject ball : ballObjects) {
                if (hasError1009 || Status.hasTemporaryStatusValid("MemberNew_Box_1009")) {
                    break;
                }
                processSingleFloatingBall(ball);
            }
        } catch (Exception e) {
            Log.error(TAG, "处理宝箱任务异常: " + e.getMessage());
            Log.printStackTrace(TAG, e);
        }
    }

    private void collectFloatingBallCandidate(
            JSONObject candidate,
            java.util.List<JSONObject> target,
            java.util.Set<String> seenKeys) {
        if (candidate == null) return;
        JSONObject data = candidate.optJSONObject("data");
        JSONObject effective = (data != null && (data.has("currentTaskInfo") || data.has("playType") || data.has("bizNo")))
                ? data : candidate;
        JSONObject cur = effective.optJSONObject("currentTaskInfo");
        JSONObject nxt = effective.optJSONObject("nextTaskInfo");
        JSONObject vid = effective.optJSONObject("currentVideoTaskInfo");
        if (vid == null) vid = effective.optJSONObject("videoTaskInfo");
        String key = cur != null ? cur.optString("bizNo") : "";
        if (key.isEmpty() && vid != null) key = vid.optString("bizNo");
        if (key.isEmpty()) key = effective.optString("bizNo");
        if (key.isEmpty()) key = candidate.optString("bizNo");
        if (key.isEmpty() && nxt != null) key = nxt.optString("bizNo");
        if (!key.isEmpty() && seenKeys.add(key)) {
            target.add(candidate);
        }
    }

    private void processSingleFloatingBall(JSONObject json) throws Exception {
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
            Log.runtime(TAG, "宝箱/视频浮球任务今日已全部完成");
            return;
        }
        if (currentTaskInfo == null && currentVideoTaskInfo == null && bizNo.isEmpty()) {
            return;
        }
        String resolvedAdType = resolveFloatingBallAdType(json, root,
                currentTaskInfo != null ? currentTaskInfo : currentVideoTaskInfo);

        // 处理开宝箱或视频浮球触发（video 入口也返回 MULTIPLE_TIMER_TASK/currentTaskInfo，严禁混走宝箱分支）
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
                    Log.runtime(TAG, "视频浮球倒计时未结束，跳过提前触发");
                } else {
                    String videoBizNo = currentVideoTaskInfo != null ? currentVideoTaskInfo.optString("bizNo", bizNo) : bizNo;
                    java.util.Set<String> visitedVideoBizNos = new java.util.HashSet<>();
                    for (int round = 1; round <= 20; round++) {
                        if (videoBizNo.isEmpty() || !visitedVideoBizNos.add(videoBizNo)) break;
                        String adStr = fansirsqi.xposed.sesame.task.antMember.AntMemberRpcCall
                                .querySignFloatingBallAdTask(videoBizNo, "AD_VIDEO_TASK");
                        if (adStr == null || adStr.isEmpty()) break;
                        JSONObject adJo = new JSONObject(adStr);
                        if (checkBoxError1009(adJo) || !adJo.optBoolean("success")) break;
                        if (adJo.optBoolean("allTaskCompleted", false)) {
                            Log.runtime(TAG, "视频浮球任务今日已全部完成");
                            break;
                        }
                        JSONObject adTask = adJo.optJSONObject("adTask");
                        if (adTask != null && adTask.optJSONObject("lightsAdExtMap") != null) {
                            doAdTaskSafe(adTask);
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
                                Log.runtime(TAG, "视频浮球广告处于" + (subStatus.isEmpty() ? "未就绪" : subStatus) + "状态，跳过触发");
                                break;
                            }
                            videoBizNo = subBizNo;
                        }
                        String trigStr = fansirsqi.xposed.sesame.task.antMember.AntMemberRpcCall
                                .triggerSignFloatingBallByType(videoBizNo, "AD_VIDEO_TASK");
                        if (trigStr == null || trigStr.isEmpty()) break;
                        JSONObject trigJo = new JSONObject(trigStr);
                        if (checkBoxError1009(trigJo) || !trigJo.optBoolean("success")) break;
                        JSONObject curVid = trigJo.optJSONObject("currentVideoTaskInfo");
                        int awardNum = curVid != null ? curVid.optInt("awardNum", 8) : 8;
                        Log.other(this.displayName + "视频浮球✅[第" + round + "轮]#" + awardNum + "积分");
                        hasCompletedTask = true;
                        hasEmptyTask = false;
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
                    Log.runtime(TAG, "宝箱浮球倒计时未结束，跳过提前触发");
                } else {
                    String taskBizNo = currentTaskInfo.optString("bizNo", bizNo);
                    int awardNum = currentTaskInfo.optInt("awardNum");

                    JSONObject triggerResult = new JSONObject(AntMemberRpcCall.triggerSignFloatingBall(taskBizNo));

                    // 检查1009错误
                    if (checkBoxError1009(triggerResult)) {
                        Log.error(TAG, "开宝箱触发1009错误");
                        return;
                    }

                    if (triggerResult.optBoolean("success")) {
                        Log.other(this.displayName + "开宝箱✅获得#" + awardNum + "积分");
                        hasCompletedTask = true;
                        hasEmptyTask = false;
                    } else {
                        Log.error(TAG, "开宝箱失败: " + triggerResult);
                    }

                    TimeUtil.sleep(RandomUtil.nextInt(2000, 4000));
                }
            }
        }

        // 处理宝箱广告任务（循环完成所有可用任务，按服务端字段决定 adType）
        if (!bizNo.isEmpty()) {
            handleAdBoxTasks(bizNo, resolvedAdType);
        }
    }

    /**
     * 按服务端字段解析浮球广告任务类型（对齐显式 adType / adTaskType / playType / openGuessPrice）
     */
    private String resolveFloatingBallAdType(JSONObject json, JSONObject root, JSONObject activeTaskInfo) {
        String[] candidates = new String[] {
                activeTaskInfo != null ? activeTaskInfo.optString("adType") : "",
                activeTaskInfo != null ? activeTaskInfo.optString("adTaskType") : "",
                root != null ? root.optString("adType") : "",
                root != null ? root.optString("adTaskType") : "",
                json != null ? json.optString("adType") : "",
                json != null ? json.optString("adTaskType") : ""
        };
        for (String c : candidates) {
            if (c != null && !c.trim().isEmpty()) {
                return c.trim();
            }
        }
        String playType = root != null ? root.optString("playType") : "";
        if (playType.isEmpty() && json != null) {
            playType = json.optString("playType");
        }
        if ("treasure".equalsIgnoreCase(playType)) {
            return "AD_MIXED_TASK";
        }
        if ("video".equalsIgnoreCase(playType)) {
            return "AD_VIDEO_TASK";
        }
        boolean openGuessPrice = (root != null && root.optBoolean("openGuessPrice", false))
                || (json != null && json.optBoolean("openGuessPrice", false));
        return openGuessPrice ? "AD_MIXED_TASK" : "AD_VIDEO_TASK";
    }

    /**
     * 处理宝箱广告任务（循环完成所有可用任务）
     */
    private void handleAdBoxTasks(String bizNo, String adType) {
        try {
            int completedCount = 0;
            String currentBizNo = bizNo;
            String effectiveAdType = (adType != null && !adType.isEmpty()) ? adType : "AD_MIXED_TASK";
            java.util.Set<String> visitedChestAdBizIds = new java.util.HashSet<>();
            
            while (currentBizNo != null && !currentBizNo.isEmpty()) {
                // 查询广告任务情况
                String queryStr = fansirsqi.xposed.sesame.task.antMember.AntMemberRpcCall
                        .querySignFloatingBallAdTask(currentBizNo, effectiveAdType);
                if (queryStr == null || queryStr.trim().isEmpty()) {
                    Log.error(TAG, "查询宝箱广告任务返回为空");
                    break;
                }
                JSONObject queryResult = new JSONObject(queryStr);
                if (checkBoxError1009(queryResult)) {
                    break;
                }
                if (!queryResult.optBoolean("success")) {
                    Log.error(TAG, "查询宝箱广告任务失败: " + queryResult);
                    break;
                }
                
                if (queryResult.optBoolean("allTaskCompleted", false)) {
                    Log.runtime(TAG, "宝箱广告任务今日已全部完成");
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
                        String applyRaw = fansirsqi.xposed.sesame.task.antMember.AntMemberRpcCall.applyAdTask(
                                adBizId, adBizId, adId, awardNum, adExt, "TASK_WALL", "", spaceCode);
                        JSONObject applyJo = (applyRaw != null && !applyRaw.isEmpty()) ? new JSONObject(applyRaw) : null;
                        if (applyJo != null && applyJo.optBoolean("success")) {
                            TimeUtil.sleep(RandomUtil.nextInt(16000, 22000));
                            JSONObject finishJo = new JSONObject(AntMemberRpcCall.adTaskFinish(adBizId));
                            if (finishJo.optBoolean("success") || "0".equals(finishJo.optString("errCode"))) {
                                completedCount++;
                                Log.other(this.displayName + "完成✅[宝箱广告" + completedCount + "]#" + awardNum + "积分");
                                hasCompletedTask = true;
                                hasEmptyTask = false;
                                fansirsqi.xposed.sesame.task.antMember.AntMemberRpcCall.querySingleTaskProcessDetail(
                                        adBizId, adId, spaceCode);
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
                    Log.runtime(TAG, "宝箱广告任务信息为空,当前无广告");
                    break;
                }
                
                String taskStatus = videoTaskInfo.optString("taskStatus");
                String taskBizNo = videoTaskInfo.optString("bizNo", "");
                int awardNum = videoTaskInfo.optInt("awardNum");
                String taskType = videoTaskInfo.optString("taskType", "AD_MIXED_TASK");
                
                // PROCESSING 表示需客户端观看广告，未确认完成时禁止直接触发以免 PARAM_ILLEGAL
                if ("PROCESSING".equalsIgnoreCase(taskStatus) || "RUNNING".equalsIgnoreCase(taskStatus)
                        || "IN_PROGRESS".equalsIgnoreCase(taskStatus) || "PENDING".equalsIgnoreCase(taskStatus)
                        || "WAITING".equalsIgnoreCase(taskStatus) || "WAIT_COMPLETE".equalsIgnoreCase(taskStatus)
                        || taskBizNo.isEmpty()) {
                    Log.runtime(TAG, "宝箱广告任务处于" + taskStatus + "状态，跳过直接触发");
                    break;
                }
                
                // 随机等待16-31秒，模拟真实观看广告
                int waitTime = RandomUtil.nextInt(16000, 31000);
                TimeUtil.sleep(waitTime);
                
                // 触发广告任务完成
                String triggerStr = AntMemberRpcCall.triggerAdTask(taskBizNo, taskType);
                if (triggerStr == null || triggerStr.trim().isEmpty()) {
                    Log.error(TAG, "触发宝箱广告任务返回为空");
                    break;
                }
                JSONObject triggerResult = new JSONObject(triggerStr);
                
                // 检查1009错误
                if (checkBoxError1009(triggerResult)) {
                    Log.error(TAG, "宝箱广告任务触发1009错误");
                    break;
                }
                
                if (triggerResult.optBoolean("success")) {
                    completedCount++;
                    Log.other(this.displayName + "完成✅[宝箱广告" + completedCount + "]#" + awardNum + "积分");
                    hasCompletedTask = true;
                    hasEmptyTask = false;
                    
                    // 检查是否有下一个任务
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
                            // 继续循环处理下一个任务
                        } else {
                            break;
                        }
                    } else {
                        break;
                    }
                } else {
                    Log.error(TAG, "完成宝箱广告任务失败: " + triggerResult.optString("resultDesc"));
                    break;
                }
                
                // 防止无限循环，最多处理10个任务
                if (completedCount >= 10) {
                    Log.runtime(TAG, "已完成10个宝箱广告任务，停止处理");
                    break;
                }
            }
            
            if (completedCount > 0) {
                Log.runtime(TAG, "宝箱广告任务处理完成，共完成" + completedCount + "个任务");
            }
            
        } catch (Exception e) {
            Log.error(TAG, "处理宝箱广告任务异常: " + e.getMessage());
            Log.printStackTrace(TAG, e);
        }
    }
}