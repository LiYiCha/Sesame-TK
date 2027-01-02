package fansirsqi.xposed.sesame.task.antMember.memberNew;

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

    final String TAG = "会员积分💎";
    private final MemberNewTaskExecutor taskExecutor = new MemberNewTaskExecutor(this);
    static final String SUCCESS = "success";
    private static final int MAX_RETRY_TIMES = 3;
    static final int MAX_EXECUTE_ATTEMPTS = 3;
    private static final long COOLDOWN_ERROR_MS = 3 * 60 * 60 * 1000; // 3小时冷却（任务为空或1009错误）
    private static final long COOLDOWN_SUCCESS_MS =  2 * 60 * 60 * 1000; // 2小时冷却（有任务完成）
    private static final String MEMBER_EXECUTION_COOLDOWN_FLAG = "MemberNew_LastExecution";
    private static final String GAME60S_FLAG = "MemberNew_Game60s_Completed";
    
    // 任务执行状态标记
    boolean hasCompletedTask = false;
    boolean hasError1009 = false;
    boolean hasEmptyTask = true;
    
    // 线程安全控制
    private final ReentrantLock executionLock = new ReentrantLock();
    private final AtomicBoolean isRunning = new AtomicBoolean(false);
    
    public MemberNew() {
        this.displayName = "会员积分💎";
    }

    boolean checkResponseError1009(JSONObject response) {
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
    public void handle() {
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
                          fansirsqi.xposed.sesame.util.TimeUtil.getFormattedDate("HH:mm:ss", new java.util.Date(nextAvailableTime)));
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
                () -> MemberNewRpcCall.PlayConsultFacadeConsult(), // 1. 签到页初始化
                () -> MemberNewRpcCall.queryMemberInfo(),         // 1.1 查询会员信息
                () -> MemberNewRpcCall.queryVajraPositionCarouselMessage(), // 2. 轮播消息
                () -> MemberNewRpcCall.queryVajraPositionCarouselMessageNew(), // 3. 金刚位信息
                () -> MemberNewRpcCall.commonTransFatigue(), // 4. 疲劳度查询
                () -> MemberNewRpcCall.queryReSignInCardInfo(), // 5. 补签卡查询
                () -> MemberNewRpcCall.queryCommonDeliveryInfo(), // 6. 投放配置查询
                () -> MemberNewRpcCall.batchQueryCommonDeliveryInfo(), // 7. 批量投放配置查询
                () -> MemberNewRpcCall.querySubscribeInfo(), // 8. 订阅状态查询
                () -> MemberNewRpcCall.queryGameEntranceInfo(), // 9. 游戏入口查询
                () -> MemberNewRpcCall.querySimpleIndex(), // 10. 大众会员积分查询
                () -> MemberNewRpcCall.queryGameTaskList(), // 11. 游戏中心任务列表
                () -> MemberNewRpcCall.queryMultiActivityDelivery(), // 12. 多活动投放咨询
                () -> MemberNewRpcCall.queryPointsTravelActivity(), // 13. 积分旅行咨询
                () -> MemberNewRpcCall.queryPointsJointActivity(), // 14. 积分联运咨询
                () -> MemberNewRpcCall.querySchoolPayActivity(), // 15. 支付活动咨询
                () -> MemberNewRpcCall.queryPayActivity() // 16. 支付活动咨询2
            };
            
            for (Supplier<String> task : initTasks) {
                try {
                    if (hasError1009) {
                        break;
                    }
                    String result = task.get();
                    if (MemberNewParsers.isResponseError1009(result)) {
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
                JSONObject response = new JSONObject(MemberNewRpcCall.queryMemberSigninCalendar(!signDoneToday));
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
            String res = MemberNewRpcCall.externalGameHomePage();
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
                    gameSource = MemberNewRpcCall.GAME60S_SOURCE;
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
                String completeRes = MemberNewRpcCall.externalCompleteBrowseTask(sceneExtInfo);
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
            String prizeRes = MemberNewRpcCall.externalBatchReceiveTaskPrize();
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
            JSONObject shop = new JSONObject(MemberNewRpcCall.queryBillCoinShop());
            if (!"200".equals(shop.optString("resultCode"))) {
                Log.error(TAG, "贴贴币目录查询失败: " + shop);
                return;
            }
            java.util.Set<String> seen = new java.util.HashSet<>();
            StringBuilder names = new StringBuilder();
            int pageNo = 1;
            while (pageNo <= 50) {
                TimeUtil.sleep(RandomUtil.nextInt(2000, 4000));
                JSONObject resp = new JSONObject(MemberNewRpcCall.queryBillCoinProducts(pageNo));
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
            JSONObject response = new JSONObject(MemberNewRpcCall.queryAccumulateTask());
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
                                
                                JSONObject result = new JSONObject(MemberNewRpcCall.receivePointAward(taskProcessId, awardRelatedOutBizNo));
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
    private boolean doTaskSafe(JSONArray taskList) {
        return taskExecutor.doTaskSafe(taskList);
    }

    private void doAdTaskSafe(JSONObject taskItem) {
        taskExecutor.doAdTaskSafe(taskItem);
    }

    private void doOtherTaskSafe(JSONArray taskList) {
        taskExecutor.doOtherTaskSafe(taskList);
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
                JSONObject response = new JSONObject(MemberNewRpcCall.signPageTaskList(pageNo, session));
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

                            MemberNewParsers.collectTaskIds(taskArray, seenIds);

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
     * 安全查询积分证书
     */
    public void queryPointCertSafe(int page, int pageSize, boolean isRecursive) {
        if (hasError1009) return;
        try {
            JSONObject response = new JSONObject(MemberNewRpcCall.queryPointCert(page, pageSize));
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
                            
                            JSONObject receiveResult = new JSONObject(MemberNewRpcCall.receivePointByUser(certId));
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
            JSONObject requestString = new JSONObject(MemberNewRpcCall.signPageTaskList());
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
    int getExecuteIntervalInt() {
        return this.executeIntervalInt;
    }

    String getDisplayName() {
        return this.displayName;
    }

    void sleepRandomTime() {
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
            JSONObject response = new JSONObject(MemberNewRpcCall.queryAllStatusTaskListNew());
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
            
            JSONObject response = new JSONObject(MemberNewRpcCall.signPageTaskList());
            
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

    // ==========完成宝箱任务（已抽离至 MemberNewFloatingBallExecutor）
    private void handBox() {
        new MemberNewFloatingBallExecutor(new MemberNewFloatingBallExecutor.Host() {
            @Override
            public String getTag() {
                return TAG;
            }

            @Override
            public String getDisplayName() {
                return displayName;
            }

            @Override
            public boolean isMainRateLimited() {
                return hasError1009;
            }

            @Override
            public boolean checkBoxError1009(JSONObject response) {
                return MemberNew.this.checkBoxError1009(response);
            }

            @Override
            public void executeAdTask(JSONObject adTask) {
                doAdTaskSafe(adTask);
            }

            @Override
            public void onTaskCompleted() {
                hasCompletedTask = true;
                hasEmptyTask = false;
            }
        }).run();
    }
}