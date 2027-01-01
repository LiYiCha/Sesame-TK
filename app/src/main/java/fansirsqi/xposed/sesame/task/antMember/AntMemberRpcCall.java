package fansirsqi.xposed.sesame.task.antMember;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.List;
import fansirsqi.xposed.sesame.hook.RequestManager;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.RandomUtil;
import fansirsqi.xposed.sesame.util.TimeUtil;

public class AntMemberRpcCall {
    private static final String TAG = AntMemberRpcCall.class.getSimpleName();

    private static String getUniqueId() {
        return String.valueOf(System.currentTimeMillis()) + RandomUtil.nextLong();
    }

    /* ant member point */
    public static String queryPointCert(int page, int pageSize) {
        String args1 = "[{\"page\":" + page + ",\"pageSize\":" + pageSize + "}]";
        return RequestManager.requestString("alipay.antmember.biz.rpc.member.h5.queryPointCert", args1);
    }

    public static String receivePointByUser(String certId) {
        String args1 = "[{\"certId\":" + certId + "}]";
        return RequestManager.requestString("alipay.antmember.biz.rpc.member.h5.receivePointByUser", args1);
    }

    public static String queryMemberSigninCalendar() {
        return queryMemberSigninCalendar(true);
    }

    public static String queryMemberSigninCalendar(boolean autoSignIn) {
        try {
            JSONObject args = new JSONObject();
            args.put("autoSignIn", autoSignIn);
            args.put("chInfo", "memberHomePage_ch_mytab");
            args.put("invitorUserId", "");
            args.put("sceneCode", "QUERY");
            args.put("sourcePassMap", buildMemberSourcePassMap());
            return RequestManager.requestString("com.alipay.amic.biz.rpc.signin.h5.queryMemberSigninCalendar",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /* 商家开门打卡任务 */
    public static String signIn(String activityNo) {
        return RequestManager.requestString("alipay.merchant.kmdk.signIn",
                "[{\"activityNo\":\"" + activityNo + "\"}]");
    }

    public static String signUp(String activityNo) {
        return RequestManager.requestString("alipay.merchant.kmdk.signUp",
                "[{\"activityNo\":\"" + activityNo + "\"}]");
    }

    /* 商家服务 */
    public static String transcodeCheck() {
        return RequestManager.requestString("alipay.mrchservbase.mrchbusiness.sign.transcode.check",
                "[{}]");
    }

    public static String merchantSign() {
        return RequestManager.requestString("alipay.mrchservbase.mrchpoint.sqyj.homepage.signin.v1",
                "[{\"signScene\":\"TASK_LIST_SIGN\"}]");
    }

    public static String merchantHomePage() {
        return RequestManager.requestString("alipay.mrchservbase.mrchpoint.sqyj.homepage.v5",
                "[{\"context\":{\"dispenseTaskItemCode\":\"ZDH_CONTINUE_QY_ZJ\",\"isGuide\":\"true\",\"miniAppVersion\":20260601,\"underTakeTrace\":\"NULL\"}}]");
    }

    public static String zcjSignInQuery() {
        return RequestManager.requestString("alipay.mrchservbase.zcj.view.invoke",
                "[{\"compId\":\"ZCJ_SIGN_IN_QUERY\"}]");
    }

    public static String zcjSignInExecute() {
        return RequestManager.requestString("alipay.mrchservbase.zcj.view.invoke",
                "[{\"compId\":\"ZCJ_SIGN_IN_EXECUTE\"}]");
    }

    public static String taskListQuery() {
        return taskMoreQuery("");
    }

    public static String taskMoreQuery(String orderTaskCode) {
        try {
            JSONObject args = new JSONObject();
            JSONObject paramMap = new JSONObject();
            paramMap.put("orderTaskCode", orderTaskCode == null ? "" : orderTaskCode);
            paramMap.put("platform", "Android");
            paramMap.put("version", "2.0");
            args.put("paramMap", paramMap);
            args.put("taskItemCode", "");
            return RequestManager.requestString("alipay.mrchservbase.task.more.query",
                    new JSONArray().put(args).toString());
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "taskMoreQuery err:", t);
            return "";
        }
    }

    public static String taskServiceQuery() {
        return taskServiceQuery("");
    }

    public static String taskServiceQuery(String orderTaskCode) {
        try {
            JSONObject args = new JSONObject();
            JSONObject paramMap = new JSONObject();
            paramMap.put("orderTaskCode", orderTaskCode == null ? "" : orderTaskCode);
            paramMap.put("platform", "Android");
            paramMap.put("showFinishStageTask", "true");
            paramMap.put("version", "2.0");
            args.put("paramMap", paramMap);
            args.put("taskItemCode", "");
            return RequestManager.requestString("alipay.mrchservbase.task.service.query",
                    new JSONArray().put(args).toString());
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "taskServiceQuery err:", t);
            return "";
        }
    }

    public static String queryActivity() {
        return RequestManager.requestString("alipay.merchant.kmdk.query.activity",
                "[{\"scene\":\"activityCenter\"}]");
    }

    /* 商家服务任务 */
    public static String taskFinish(String bizId) {
        return taskFinish(bizId, false);
    }

    /**
     * 广告任务完成上报
     *
     * @param includeExtendInfo 是否附带空 extInfo 字段
     */
    public static String taskFinish(String bizId, boolean includeExtendInfo) {
        return fansirsqi.xposed.sesame.task.antOrchard.XLightRpcCall.INSTANCE.adTaskFinish(bizId, includeExtendInfo);
    }

    /**
     * 广告任务浏览层配置查询
     */
    public static String adTaskApplayerQuery(String spaceCode) {
        return fansirsqi.xposed.sesame.task.antOrchard.XLightRpcCall.INSTANCE.adTaskApplayerQuery(spaceCode);
    }

    /**
     * 广告任务互动完成上报
     */
    public static String adTaskInteractionFinish(String playBizId, String source) {
        return fansirsqi.xposed.sesame.task.antOrchard.XLightRpcCall.INSTANCE.interactionFinish(playBizId, source);
    }

    public static String taskReceive(String taskCode) {
        return RequestManager.requestString("alipay.mrchservbase.sqyj.task.receive",
                "[{\"compId\":\"ZTS_TASK_RECEIVE\",\"extInfo\":{\"taskCode\":\"" + taskCode + "\"}}]");
    }

    public static String actioncode(String actionCode) {
        return RequestManager.requestString("alipay.mrchservbase.task.query.by.actioncode",
                "[{\"actionCode\":\"" + actionCode + "\"}]");
    }

    public static String produce(String actionCode) {
        return produce(actionCode, null);
    }

    public static String produce(String actionCode, String channel) {
        try {
            JSONObject args = new JSONObject();
            args.put("actionCode", actionCode);
            if (channel != null && !channel.isEmpty()) {
                args.put("channel", channel);
            }
            return RequestManager.requestString("alipay.mrchservbase.biz.task.action.produce",
                    new JSONArray().put(args).toString());
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "produce err:", t);
            return "";
        }
    }

    public static String merchantExamPage(String taskCode) {
        try {
            JSONObject args = new JSONObject();
            args.put("taskCode", taskCode);
            return RequestManager.requestString("alipay.mrchservbase.business.exam.page",
                    new JSONArray().put(args).toString());
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "merchantExamPage err:", t);
            return "";
        }
    }

    public static String merchantBallQuery() {
        return merchantBallQuery("undertakeVisit");
    }

    public static String merchantBallQuery(String userPath) {
        try {
            JSONObject args = new JSONObject();
            JSONObject context = new JSONObject();
            context.put("dispenseTaskItemCode", "ZDH_CONTINUE_QY_ZJ");
            context.put("isGuide", "true");
            context.put("underTakeTrace", "NULL");
            context.put("userPath", (userPath == null || userPath.isEmpty()) ? "undertakeVisit" : userPath);
            args.put("context", context);
            return RequestManager.requestString("alipay.mrchservbase.mrchpoint.ball.query.v1",
                    new JSONArray().put(args).toString());
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "merchantBallQuery err:", t);
            return "";
        }
    }

    public static String ballReceive(String ballIds) {
        return RequestManager.requestString("alipay.mrchservbase.mrchpoint.ball.receive",
                "[{\"ballIds\":[\"" + ballIds
                        + "\"],\"channel\":\"MRCH_SELF\",\"outBizNo\":\"" + getUniqueId() + "\"}]");
    }

    public static String executeTask(String bizParam, String bizSubType, String bizType, Long taskConfigId) {
        try {
            JSONObject args = new JSONObject();
            if (bizParam != null && !bizParam.isEmpty()) {
                args.put("bizParam", bizParam);
            }
            if (bizSubType != null && !bizSubType.isEmpty()) {
                args.put("bizSubType", bizSubType);
            }
            if (bizType != null && !bizType.isEmpty()) {
                args.put("bizType", bizType);
            }
            args.put("outBizNo", String.valueOf(System.currentTimeMillis()));
            args.put("sourcePassMap", buildMemberSourcePassMap());
            return RequestManager.requestString("com.alipay.amic.memtask.h5.MemTaskManagerFacade.executeTask",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    public static String queryAllStatusTaskList() {
        try {
            JSONObject args = new JSONObject();
            args.put("source", "signInAd");
            return RequestManager.requestString("com.alipay.amic.memtask.h5.MemTaskListQueryFacade.queryAllStatusTaskList",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 游戏中心签到查询
     * 对应: com.alipay.gamecenteruprod.biz.rpc.v3.querySignInBall
     */
    public static String querySignInBall() {
        return RequestManager.requestString("com.alipay.gamecenteruprod.biz.rpc.v3.querySignInBall",
                "[{\"source\":\"ch_alipaysearch__chsub_normal\"}]");
    }

    /**
     * 游戏中心签到
     * 对应: com.alipay.gamecenteruprod.biz.rpc.continueSignIn
     */
    public static String continueSignIn() {
        return RequestManager.requestString("com.alipay.gamecenteruprod.biz.rpc.continueSignIn",
                "[{\"sceneId\":\"GAME_CENTER\",\"signType\":\"NORMAL_SIGN\",\"source\":\"ch_alipaysearch__chsub_normal\"}]");
    }

    /**
     * 游戏中心任务列表
     * 对应: com.alipay.gamecenteruprod.biz.rpc.v4.queryTaskList
     */
    public static String queryGameCenterTaskList() {
        return RequestManager.requestString("com.alipay.gamecenteruprod.biz.rpc.v4.queryTaskList",
                "[{\"source\":\"ch_alipaysearch__chsub_normal\"}]");
    }

    /**
     * 游戏中心查询待领取乐豆列表
     * 对应: com.alipay.gamecenteruprod.biz.rpc.v3.queryPointBallList
     */
    public static String queryPointBallList() {
        return RequestManager.requestString("com.alipay.gamecenteruprod.biz.rpc.v3.queryPointBallList",
                "[{\"source\":\"ch_alipaysearch__chsub_normal\"}]");
    }

    /**
     * 游戏中心全部领取
     * 对应: com.alipay.gamecenteruprod.biz.rpc.v3.batchReceivePointBall
     */
    public static String batchReceivePointBall() {
        return RequestManager.requestString("com.alipay.gamecenteruprod.biz.rpc.v3.batchReceivePointBall",
                "[{}]");
    }

    /**
     * 游戏中心金币抽奖主页查询
     * 对应: com.alipay.gamecenteruprod.biz.rpc.p2e.queryHomePage
     */
    public static String queryGameCenterHomePage() {
        return RequestManager.requestString("com.alipay.gamecenteruprod.biz.rpc.p2e.queryHomePage",
                "[{\"canAddHome\":false,\"deviceLevel\":\"high\",\"screenType\":10,\"source\":\"ch_appcenter__chsub_9patch\",\"unityDeviceLevel\":\"high\"}]");
    }

    /**
     * 游戏中心金币抽奖
     * 对应: com.alipay.gamecenteruprod.biz.rpc.p2e.drawGold
     */
    public static String drawGold() {
        return RequestManager.requestString("com.alipay.gamecenteruprod.biz.rpc.p2e.drawGold",
                "[{\"canAddHome\":false,\"deviceLevel\":\"high\",\"screenType\":10,\"source\":\"ch_appcenter__chsub_9patch\",\"unityDeviceLevel\":\"high\"}]");
    }

    /**
     * 游戏中心普通平台任务完成（如貔貅任务）
     * 对应: com.alipay.gamecenteruprod.biz.rpc.v3.doTaskSend
     */
    public static String doTaskSend(String taskId) {
        return RequestManager.requestString("com.alipay.gamecenteruprod.biz.rpc.v3.doTaskSend",
                "[{\"taskId\":\"" + taskId + "\"}]");
    }

    /**
     * 游戏中心签到类平台任务完成（needSignUp = true）
     * 对应: com.alipay.gamecenteruprod.biz.rpc.v3.doTaskSignup
     */
    public static String doTaskSignup(String taskId) {
        return RequestManager.requestString("com.alipay.gamecenteruprod.biz.rpc.v3.doTaskSignup",
                "[{\"source\":\"ch_alipaysearch__chsub_normal\",\"taskId\":\"" + taskId + "\"}]");
    }

    /**
     * 芝麻信用首页
     */
    public static String queryHome() {
        return RequestManager.requestString("com.antgroup.zmxy.zmcustprod.biz.rpc.home.api.HomeV7RpcManager.queryHome",
                "[{\"invokeSource\":\"zmHome\",\"miniZmGrayInside\":\"\",\"version\":\"week\"}]");
    }

    /**
     * 芝麻信用首页（V8）
     */
    public static String queryHomeV8() {
        try {
            JSONObject args = new JSONObject();
            args.put("invokeSource", "zmHome");
            args.put("miniZmGrayInside", "");
            args.put("switchNavigation", true);
            args.put("switchNewPage", true);
            args.put("version", "week");
            return RequestManager.requestString(
                    "com.antgroup.zmxy.zmcustprod.biz.rpc.home.api.HomeV8RpcManager.queryHome",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 芝麻信用首页 - 服务卡片（含芝麻粒签到卡片）
     * 对应: com.antgroup.zmxy.zmcustprod.biz.rpc.home.api.HomeV8RpcManager.queryServiceCard
     */
    public static String queryServiceCard() {
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmcustprod.biz.rpc.home.api.HomeV8RpcManager.queryServiceCard",
                "[{}]");
    }

    /**
     * 芝麻签到 - 通用完成接口（芝麻粒/炼金等）
     * 对应: com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.CheckInTaskRpcManager.completeTask
     * @param checkInDate yyyyMMdd
     * @param sceneCode   "zml" 对应芝麻粒福利签到, "alchemy" 对应芝麻炼金签到
     */
    public static String zmCheckInCompleteTask(String checkInDate, String sceneCode) {
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.CheckInTaskRpcManager.completeTask",
                "[{\"checkInDate\":\"" + checkInDate + "\",\"sceneCode\":\"" + sceneCode + "\"}]");
    }

    /**
     * 芝麻粒福利签到任务列表查询（支持补签）
     */
    public static String zmlCheckInQueryTaskLists() {
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.CheckInTaskRpcManager.queryTaskLists",
                "[{\"monthData\":true,\"supportMakeUp\":true,\"version\":\"2025-10-22\"}]");
    }

    /** 芝麻粒瓜分活动查询 */
    public static String querySplitActivity() {
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmmemberop.biz.rpc.activity.ZmlSplitActivityRpcManager.query",
                "[{\"triggerSettle\":true}]");
    }

    /** 芝麻粒瓜分活动报名 */
    public static String signSplitActivity() {
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmmemberop.biz.rpc.activity.ZmlSplitActivityRpcManager.sign",
                "[null]");
    }

    /** 芝麻信用小目标列表 */
    public static String querySmallGoals() {
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmmemberop.biz.rpc.smallgoal.SmallGoalRpcManager.queryGoalList",
                "[{}]");
    }

    /** 加入芝麻信用小目标 */
    public static String joinSmallGoal(String goalId) {
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmmemberop.biz.rpc.smallgoal.SmallGoalRpcManager.joinGoal",
                "[{\"goalId\":\"" + goalId + "\"}]");
    }

    /** 芝麻信用小目标每日打卡 */
    public static String checkinSmallGoal(String goalId, String expectedGoalInstanceId) {
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmmemberop.biz.rpc.smallgoal.SmallGoalRpcManager.checkinGoal",
                "[{\"expectedGoalInstanceId\":\"" + expectedGoalInstanceId + "\",\"goalId\":\"" + goalId + "\"}]");
    }

    /**
     * 获取芝麻信用任务列表
     */
    public static String queryAvailableSesameTask() {
        return RequestManager.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.creditaccumulate.CreditAccumulateStrategyRpcManager.queryListV3",
                "[{\"chInfo\":\"ch_zhimahome__chsub_zml_doudi\",\"deliverStatus\":\"\",\"deliveryTemplateId\":\"\",\"sceneCode\":\"DAILY_MUST_DO_CARD\",\"searchAddToHomeTask\":true,\"searchGuidePopFlag\":true,\"searchShareAssistTask\":true,\"searchSubscribeTask\":true,\"supportJumpAuth\":true,\"version\":\"new\"}]");
    }

    /** 芝麻信用位置分组任务列表 (V4) */
    public static String queryPositionTasks(String taskDisplayPositions, String version) {
        try {
            JSONObject args = new JSONObject();
            args.put("chInfo", "");
            args.put("deliveryTemplateId", "");
            args.put("taskDisplayPositions", taskDisplayPositions);
            args.put("version", version);
            if ("new".equals(version)) {
                args.put("deliverStatus", "");
                args.put("sceneCode", "DAILY_MUST_DO_CARD");
                args.put("searchAddToHomeTask", true);
                args.put("searchGuidePopFlag", true);
                args.put("searchShareAssistTask", true);
                args.put("searchSubscribeTask", true);
                args.put("supportJumpAuth", true);
            }
            return RequestManager.requestString(
                    "com.antgroup.zmxy.zmmemberop.biz.rpc.creditaccumulate.CreditAccumulateStrategyRpcManager.queryListV4",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /** 芝麻信用小目标详情 */
    public static String querySmallGoalDetail(String goalId) {
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmmemberop.biz.rpc.smallgoal.SmallGoalRpcManager.queryGoalDetail",
                "[{\"goalId\":\"" + goalId + "\"}]");
    }

    /**
     * 芝麻信用领取任务
     */
    public static String joinSesameTask(String taskTemplateId) {
        return joinSesameTask(taskTemplateId, null);
    }

    /**
     * 芝麻信用领取任务
     *
     * @param sceneCode 可选业务场景标识，空则不携带该字段
     */
    public static String joinSesameTask(String taskTemplateId, String sceneCode) {
        try {
            JSONObject args = new JSONObject();
            args.put("chInfo", "seasameList");
            args.put("joinFromOuter", false);
            if (sceneCode != null && !sceneCode.isEmpty()) {
                args.put("sceneCode", sceneCode);
            }
            args.put("templateId", taskTemplateId);
            return RequestManager.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.promise.PromiseRpcManager.joinActivity",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 芝麻信用获取任务回调
     */
    public static String feedBackSesameTask(String taskTemplateId) {
        return feedBackSesameTask(taskTemplateId, null, null, null, null);
    }

    /**
     * 芝麻信用获取任务回调
     *
     * @param bizType         可选业务类型
     * @param sceneCode       可选业务场景标识
     * @param version         可选任务列表版本标识
     * @param changeRewardType 可选奖励变更类型
     */
    public static String feedBackSesameTask(String taskTemplateId, String bizType, String sceneCode,
                                            String version, String changeRewardType) {
        try {
            JSONObject args = new JSONObject();
            args.put("actionType", "TO_COMPLETE");
            if (bizType != null && !bizType.isEmpty()) {
                args.put("bizType", bizType);
            }
            if (sceneCode != null && !sceneCode.isEmpty()) {
                args.put("sceneCode", sceneCode);
            }
            args.put("templateId", taskTemplateId);
            if (version != null && !version.isEmpty()) {
                args.put("version", version);
            }
            if (changeRewardType != null && !changeRewardType.isEmpty()) {
                args.put("changeRewardType", changeRewardType);
            }
            return RequestManager.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.creditaccumulate.CreditAccumulateStrategyRpcManager.taskFeedback",
                    new JSONArray().put(args).toString(),
                    "zmmemberop", "taskFeedback", "CreditAccumulateStrategyRpcManager");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 芝麻信用完成任务
     */
    public static String finishSesameTask(String recordId) {
        return RequestManager.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.promise.PromiseRpcManager.pushActivity",
                "[{\"recordId\":\"" + recordId + "\"}]");
    }

    /**
     * 领取广告任务炼金次数奖励
     */
    public static String adRewardLjcs(String adTaskBizId) {
        return RequestManager.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.promise.PromiseRpcManager.adRewardLjcs",
                "[{\"adTaskBizId\":\"" + adTaskBizId + "\"}]");
    }

    /**
     * 查询最近一次被操作的芝麻任务
     */
    public static String queryLastOperateTask(String version) {
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmmemberop.biz.rpc.creditaccumulate.CreditAccumulateStrategyRpcManager.queryLastOperateTask",
                "[{\"version\":\"" + (version == null ? "" : version) + "\"}]");
    }

    /**
     * 芝麻租赁任务动作提交
     */
    public static String submitSesameRentAction() {
        try {
            JSONObject args = new JSONObject();
            args.put("chInfo", "chInfo=ch_zmzltf__chsub_zmlrw");
            args.put("type", "actionSubmit");
            return RequestManager.requestString("com.alipay.creditapollon.biz.rpc.api.rent.RentRpcService.actionSubmit",
                    new JSONArray().put(args).toString(),
                    "creditapollon", "actionSubmit", "RentRpcService");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 查询可收取的芝麻粒
     */
    public static String queryCreditFeedback() {
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmcustprod.biz.rpc.home.creditaccumulate.api.CreditAccumulateRpcManager.queryCreditFeedback",
                "[{\"queryPotential\":false,\"size\":20,\"status\":\"UNCLAIMED\"}]");
    }

    /**
     * 查询芝麻粒积分宝箱：data.hasBox=true 且 data.status=WAIT_CLAIM 时可开启
     */
    public static String queryPointTreasureBox() {
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmmemberop.biz.rpc.PointHomeRpcManager.queryTreasureBox", "[{}]");
    }

    /**
     * 开启芝麻粒积分宝箱：成功返回 data.rewardAmount，开启后状态转为 HANGING（进入冷却）
     */
    public static String openPointTreasureBox() {
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmmemberop.biz.rpc.PointHomeRpcManager.openTreasureBox", "[{}]");
    }

    /**
     * 一键收取芝麻粒
     */
    public static String collectAllCreditFeedback() {
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmcustprod.biz.rpc.home.creditaccumulate.api.CreditAccumulateRpcManager.collectCreditFeedback",
                "[{\"collectAll\":true,\"status\":\"UNCLAIMED\"}]");
    }

    /**
     * 收取芝麻粒
     *
     * @param creditFeedbackId creditFeedbackId
     */
    public static String collectCreditFeedback(String creditFeedbackId) {
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmcustprod.biz.rpc.home.creditaccumulate.api.CreditAccumulateRpcManager.collectCreditFeedback",
                "[{\"collectAll\":false,\"creditFeedbackId\":\"" + creditFeedbackId + "\",\"status\":\"UNCLAIMED\"}]");
    }

    /**
     * 获取所有可领取的保障金
     */
    public static String queryAvailableCollectInsuredGold() {
        return RequestManager.requestString("com.alipay.insgiftbff.insgiftMain.queryMultiSceneWaitToGainList",
                "[{\"entrance\":\"wealth_entry\",\"eventToWaitParamDTO\":{\"giftProdCode\":\"GIFT_UNIVERSAL_COVERAGE\",\"rightNoList\":[\"UNIVERSAL_ACCIDENT\",\"UNIVERSAL_HOSPITAL\",\"UNIVERSAL_OUTPATIENT\",\"UNIVERSAL_SERIOUSNESS\",\"UNIVERSAL_WEALTH\",\"UNIVERSAL_TRANS\",\"UNIVERSAL_FRAUD_LIABILITY\"]},\"helpChildParamDTO\":{\"giftProdCode\":\"GIFT_HEALTH_GOLD_CHILD\",\"rightNoList\":[\"UNIVERSAL_ACCIDENT\",\"UNIVERSAL_HOSPITAL\",\"UNIVERSAL_OUTPATIENT\",\"UNIVERSAL_SERIOUSNESS\",\"UNIVERSAL_WEALTH\",\"UNIVERSAL_TRANS\",\"UNIVERSAL_FRAUD_LIABILITY\"]},\"priorityChannelParamDTO\":{\"giftProdCode\":\"GIFT_UNIVERSAL_COVERAGE\",\"rightNoList\":[\"UNIVERSAL_ACCIDENT\",\"UNIVERSAL_HOSPITAL\",\"UNIVERSAL_OUTPATIENT\",\"UNIVERSAL_SERIOUSNESS\",\"UNIVERSAL_WEALTH\",\"UNIVERSAL_TRANS\",\"UNIVERSAL_FRAUD_LIABILITY\"]},\"signInParamDTO\":{\"giftProdCode\":\"GIFT_UNIVERSAL_COVERAGE\",\"rightNoList\":[\"UNIVERSAL_ACCIDENT\",\"UNIVERSAL_HOSPITAL\",\"UNIVERSAL_OUTPATIENT\",\"UNIVERSAL_SERIOUSNESS\",\"UNIVERSAL_WEALTH\",\"UNIVERSAL_TRANS\",\"UNIVERSAL_FRAUD_LIABILITY\"]}}]",
                "insgiftbff", "queryMultiSceneWaitToGainList", "insgiftMain");
    }

    /**
     * 领取保障金
     */
    public static String collectInsuredGold(JSONObject goldBallObj) {
        return RequestManager.requestString("com.alipay.insgiftbff.insgiftMain.gainMyAndFamilySumInsured",
                new JSONArray().put(goldBallObj).toString(), "insgiftbff", "gainMyAndFamilySumInsured", "insgiftMain");
    }

    // 安心豆
    public static String querySignInProcess(String appletId, String scene) {
        return RequestManager.requestString("com.alipay.insmarketingbff.bean.querySignInProcess",
                "[{\"appletId\":\"" + appletId + "\",\"scene\":\"" + scene + "\"}]");
    }

    public static String signInTrigger(String appletId, String scene) {
        return RequestManager.requestString("com.alipay.insmarketingbff.bean.signInTrigger",
                "[{\"appletId\":\"" + appletId + "\",\"scene\":\"" + scene + "\"}]");
    }

    public static String beanExchangeDetail(String itemId) {
        return RequestManager.requestString("com.alipay.insmarketingbff.onestop.planTrigger",
                "[{\"extParams\":{\"itemId\":\"" + itemId + "\"},"
                        + "\"planCode\":\"bluebean_onestop\",\"planOperateCode\":\"exchangeDetail\"}]");
    }

    public static String beanExchange(String itemId, int pointAmount) {
        return RequestManager.requestString("com.alipay.insmarketingbff.onestop.planTrigger",
                "[{\"extParams\":{\"itemId\":\"" + itemId + "\",\"pointAmount\":\"" + pointAmount + "\"},"
                        + "\"planCode\":\"bluebean_onestop\",\"planOperateCode\":\"exchange\"}]");
    }

    /**
     * 查询安心豆/积分账户信息
     * 对应: com.alipay.insmarketingbff.bean.queryAccountSummaryPoint
     * 固定参数: bizScene=POSITION, entrance=insplatform_mine_anxindou
     */
    public static String queryUserAccountInfo() {
        try {
            JSONObject args = new JSONObject();
            args.put("bizScene", "POSITION");
            args.put("entrance", "insplatform_mine_anxindou");
            return RequestManager.requestString("com.alipay.insmarketingbff.bean.queryAccountSummaryPoint",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 查询会员信息
     */
    public static String queryMemberInfo() {
        String data = "[{\"needExpirePoint\":true,\"needGrade\":true,\"needPoint\":true,\"queryScene\":\"POINT_EXCHANGE_SCENE\",\"source\":\"POINT_EXCHANGE_SCENE\",\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"\",\"unid\":\"\"}}]";
        return RequestManager.requestString("com.alipay.alipaymember.biz.rpc.member.h5.queryMemberInfo", data);
    }

    /**
     * 查询0元兑公益道具列表
     *
     * @param userId       userId
     * @param pointBalance 当前可用会员积分
     */
    public static String queryShandieEntityList(String userId, String pointBalance) {
        String uniqueId = System.currentTimeMillis() + userId + "94000SR202501061144200394000SR2025010611458003";
        String data = "[{\"blackIds\":[],\"deliveryIdList\":[\"94000SR2025010611442003\",\"94000SR2025010611458003\"],\"filterCityCode\":false,\"filterPointNoEnough\":false,\"filterStockNoEnough\":false,\"pageNum\":1,\"pageSize\":18,\"point\":" + pointBalance + ",\"previewCopyDbId\":\"\",\"queryType\":\"DELIVERY_ID_LIST\",\"source\":\"member_day\",\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"0yuandui\",\"unid\":\"\"},\"topIds\":[],\"uniqueId\":\"" + uniqueId + "\"}]";
        return RequestManager.requestString("com.alipay.alipaymember.biz.rpc.config.h5.queryShandieEntityList", data);
    }




    public static String queryDeliveryZoneDetail(List<String> deliveryIdList, int pageNum, int pageSize) {
        // 1. 处理 uniqueId 的拼接逻辑
        // 固定前缀：17665547901390and99999999INTELLIGENT_SORT92524974
        String idsJoined = String.join(",", deliveryIdList);
        String uniqueId = "17665547901390and99999999INTELLIGENT_SORT92524974" + idsJoined;

        // 2. 将 deliveryIdList 转换为 JSON 数组字符串格式
        // 这里为了简单直观使用 String.format，如果项目中有 Fastjson/Gson 建议使用序列化
        StringBuilder deliveryIdListJson = new StringBuilder("[");
        for (int i = 0; i < deliveryIdList.size(); i++) {
            deliveryIdListJson.append("\"").append(deliveryIdList.get(i)).append("\"");
            if (i < deliveryIdList.size() - 1) {
                deliveryIdListJson.append(",");
            }
        }
        deliveryIdListJson.append("]");

        // 3. 构造完整的请求 Data 字符串
        String data = "[{" +
                "\"deliveryIdList\":" + deliveryIdListJson + "," +
                "\"lowerPoint\":0," +
                "\"pageNum\":" + pageNum + "," +
                "\"pageSize\":" + pageSize + "," +
                "\"queryNoReserve\":true," +
                "\"resourceCardChannel\":\"ZERO_EXCHANGE_CHANNEL\"," +
                "\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"\",\"unid\":\"\"}," +
                "\"startPageFirstQuery\":" + (pageNum == 1) + "," +
                "\"topIdList\":[\"202412231259661040\"]," +
                "\"uniqueId\":\"" + uniqueId + "\"," +
                "\"upperPoint\":99999999," +
                "\"withPointRange\":false" +
                "}]";

        return RequestManager.requestString("com.alipay.alipaymember.biz.rpc.config.h5.queryDeliveryZoneDetail", data);
    }


    /**
     * 会员积分兑换道具（适配新请求结构）
     *
     * @param benefitId benefitId（兑换权益ID）
     * @param userId    userId（用户ID，格式如）
     * @return 接口请求结果
     */
    /*
    public static String exchangeBenefit(String benefitId, String userId) {
        // 1. 生成请求ID（前缀+当前毫秒时间戳）
        String requestId = "requestId" + System.currentTimeMillis();
        // 2. 生成唯一unid（UUID随机生成，也可使用时间戳，此处UUID更规范）
        String unid = UUID.randomUUID().toString();
        // 3. 拼接requestSourceInfo（用户ID+|0+当前毫秒时间戳）
        String requestSourceInfo = String.format("SID:%s%s|0", userId, System.currentTimeMillis());
        // 4. 构建符合新结构的请求体（移除废弃字段，新增sceneId等必填字段）
        String data = String.format("[{\"benefitId\":\"%s\",\"exchangeType\":\"POINT_PAY\",\"requestId\":\"%s\",\"requestSourceInfo\":\"%s\",\"sceneId\":\"1209\",\"sourcePassMap\":{\"bid\":\"\",\"feedsIndex\":\"0\",\"innerSource\":\"a169.b52659\",\"isCpc\":\"\",\"source\":\"\",\"unid\":\"%s\",\"uniqueId\":\"%s%s\"}]",
                benefitId,
                requestId,
                requestSourceInfo,
                unid,
                userId,
                System.currentTimeMillis());
        // 5. 发起接口请求并返回结果
        return RequestManager.requestString("com.alipay.alipaymember.biz.rpc.exchange.h5.exchangeBenefit", data);
    }*/

    /**
     * 会员积分兑换道具
     *
     * @param benefitId         benefitId（兑换权益ID）
     * @param itemId            itemId（为空时不携带该字段）
     * @param cityCode          城市编码（可为空串）
     * @param requestSourceInfo 来源信息（为空时不携带该字段）
     * @return 接口请求结果
     */
    public static String exchangeBenefit(String benefitId, String itemId, String cityCode, String requestSourceInfo) {
        try {
            JSONObject sourcePassMap = buildMemberSourcePassMap();
            sourcePassMap.put("alipayClientVersion", "10.8.20.8000");
            sourcePassMap.put("mobileOsType", "Android");
            JSONObject args = new JSONObject();
            args.put("benefitId", benefitId);
            args.put("cityCode", cityCode);
            args.put("exchangeType", "POINT_PAY");
            if (itemId != null && !itemId.isEmpty()) {
                args.put("itemId", itemId);
            }
            args.put("miniAppId", "");
            args.put("orderSource", "");
            args.put("requestId", "requestId" + System.currentTimeMillis());
            if (requestSourceInfo != null && !requestSourceInfo.isEmpty()) {
                args.put("requestSourceInfo", requestSourceInfo);
            }
            args.put("sourcePassMap", sourcePassMap);
            args.put("userOutAccount", "");
            return RequestManager.requestString("com.alipay.alipaymember.biz.rpc.exchange.h5.exchangeBenefit",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 查询单个权益详情（兑换前详情复核）
     * 对应: com.alipay.alipaymember.biz.rpc.config.h5.querySingleBenefitDetail
     */
    public static String querySingleBenefitDetail(String benefitId, String cityCode) {
        try {
            JSONObject args = new JSONObject();
            args.put("benefitId", benefitId);
            args.put("cityCode", cityCode);
            args.put("miniAppId", "");
            args.put("sourcePassMap", buildMemberSourcePassMap());
            return RequestManager.requestString(
                    "com.alipay.alipaymember.biz.rpc.config.h5.querySingleBenefitDetail",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 查询权益下单确认信息（兑换前确认页复核）
     * 对应: com.alipay.alipaymember.biz.rpc.config.h5.queryPromoBenefitOrderConfirmInfo
     */
    public static String queryPromoBenefitOrderConfirmInfo(String benefitId) {
        try {
            JSONObject args = new JSONObject();
            args.put("benefitId", benefitId);
            args.put("sourcePassMap", buildMemberSourcePassMap());
            return RequestManager.requestString(
                    "com.alipay.alipaymember.biz.rpc.config.h5.queryPromoBenefitOrderConfirmInfo",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 查询单笔兑换订单详情（兑换后结果回查）
     * 对应: com.alipay.alipaymember.biz.rpc.exchange.h5.querySingleExchangeOrderDetail
     */
    public static String querySingleExchangeOrderDetail(String benefitId, String bizType, String outBizNo) {
        try {
            JSONObject args = new JSONObject();
            args.put("benefitId", benefitId);
            args.put("bizType", bizType);
            args.put("miniAppId", "");
            args.put("outBizNo", outBizNo);
            args.put("sourcePassMap", buildMemberSourcePassMap());
            return RequestManager.requestString(
                    "com.alipay.alipaymember.biz.rpc.exchange.h5.querySingleExchangeOrderDetail",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 查询芝麻粒兑换商品列表
     * 对应接口: com.antgroup.zmxy.zmmemberop.biz.rpc.award.AwardRpcManager.queryListV2
     *
     * @param page     页码
     * @param pageSize 每页数量
     */
    public static String queryExchangeList(int page, int pageSize) {
        return queryExchangeList(page, pageSize, null);
    }

    /**
     * 查询芝麻粒兑换商品列表
     * 对应接口: com.antgroup.zmxy.zmmemberop.biz.rpc.award.AwardRpcManager.queryListV2
     *
     * @param page     页码
     * @param pageSize 每页数量
     * @param tab      可选分类标签，空则查询全部
     */
    public static String queryExchangeList(int page, int pageSize, String tab) {
        try {
            JSONArray tabList = new JSONArray();
            if (tab != null && !tab.isEmpty()) {
                tabList.put(tab);
            }
            JSONObject args = new JSONObject();
            args.put("currentPage", page);
            args.put("formDelivery", "false");
            args.put("pageSize", pageSize);
            args.put("privilegeSource", "");
            args.put("privilegeTab", "");
            args.put("tabList", tabList);
            return RequestManager.requestString(
                    "com.antgroup.zmxy.zmmemberop.biz.rpc.award.AwardRpcManager.queryListV2",
                    new JSONArray().put(args).toString()
            );
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 执行芝麻粒兑换
     * 对应接口: com.antgroup.zmxy.zmmemberop.biz.rpc.award.AwardRpcManager.obtainAward
     *
     * @param templateId 商品ID (awardTemplateId)
     */
    public static String obtainAward(String templateId) {
        // 参数构造参考抓包: [{"awardTemplateId":"245213012"}]
        String args = "[{\"awardTemplateId\":\"" + templateId + "\"}]";
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmmemberop.biz.rpc.award.AwardRpcManager.obtainAward",
                args
        );
    }

    /**
     * 查询兑换商品详情（兑换前复核）
     */
    public static String queryAwardDetail(String templateId) {
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmmemberop.biz.rpc.award.AwardRpcManager.queryDetail",
                "[{\"awardTemplateId\":\"" + templateId + "\"}]");
    }

    /**
     * 查询兑换记录详情（兑换后回查）
     *
     * @param awardId 兑换返回的 awardRecordId
     */
    public static String queryMyAwardDetail(String awardId) {
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmmemberop.biz.rpc.award.AwardRpcManager.queryMyAwardDetail",
                "[{\"awardId\":\"" + awardId + "\"}]");
    }

    // ================= 年度回顾（任务中心） =================
    public static final String ANNUAL_REVIEW_OPERATION_IDENTIFY =
            "independent_component_program2025111803036407";
    public static final String ANNUAL_REVIEW_COMPONENT_PREFIX =
            "independent_component_task_reward_v2_02888775";
    public static final String ANNUAL_REVIEW_QUERY_COMPONENT =
            ANNUAL_REVIEW_COMPONENT_PREFIX + "_independent_component_task_reward_query";
    public static final String ANNUAL_REVIEW_APPLY_COMPONENT =
            ANNUAL_REVIEW_COMPONENT_PREFIX + "_independent_component_task_reward_apply";
    public static final String ANNUAL_REVIEW_PROCESS_COMPONENT =
            ANNUAL_REVIEW_COMPONENT_PREFIX + "_independent_component_task_reward_process";
    public static final String ANNUAL_REVIEW_Get =
            ANNUAL_REVIEW_COMPONENT_PREFIX + "_independent_component_task_reward_process";
    public static final String ANNUAL_REVIEW_GET_REWARD_COMPONENT =
            ANNUAL_REVIEW_COMPONENT_PREFIX + "_independent_component_task_reward_get_reward";

    private static JSONObject buildAnnualReviewBasePayload() throws JSONException {
        JSONObject root = new JSONObject();
        root.put("channel", "share");
        root.put("cityCode", "110000");
        root.put("operationParamIdentify", ANNUAL_REVIEW_OPERATION_IDENTIFY);
        // 默认 source 为查询组件，具体请求中可覆盖
        root.put("source", ANNUAL_REVIEW_QUERY_COMPONENT);
        return root;
    }

    /**
     * 年度回顾 - 查询任务列表
     *
     * 对应文档示例：components 中携带
     *   independent_component_task_reward_v2_02888775_independent_component_task_reward_query
     */
    public static String annualReviewQueryTasks() {
        try {
            JSONObject body = buildAnnualReviewBasePayload();
            JSONObject components = new JSONObject();
            components.put(ANNUAL_REVIEW_QUERY_COMPONENT, new JSONObject());
            body.put("components", components);
            body.put("source", ANNUAL_REVIEW_QUERY_COMPONENT);

            return RequestManager.requestString(
                    "alipay.imasp.program.programInvoke",
                    new JSONArray().put(body).toString()
            );
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * 年度回顾 - 领取单个任务（apply）
     *
     * 请求示例参见文档：components 中携带
     *   independent_component_task_reward_v2_02888775_independent_component_task_reward_apply
     */
    public static String annualReviewApplyTask(String code) {
        try {
            JSONObject body = buildAnnualReviewBasePayload();

            JSONObject compBody = new JSONObject();
            compBody.put("code", code);
            compBody.put("consultAfterLuckDraw", "false");
            compBody.put("skipLuckDrawConsult", "true");

            JSONObject components = new JSONObject();
            components.put(ANNUAL_REVIEW_APPLY_COMPONENT, compBody);

            body.put("components", components);
            body.put("source", ANNUAL_REVIEW_APPLY_COMPONENT);

            return RequestManager.requestString(
                    "alipay.imasp.program.programInvoke",
                    new JSONArray().put(body).toString()
            );
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * 年度回顾 - 提交任务完成（process）
     *
     * 请求示例参见文档：components 中携带
     *   independent_component_task_reward_v2_02888775_independent_component_task_reward_process
     */
    public static String annualReviewProcessTask(String code, String recordNo) {
        try {
            JSONObject body = buildAnnualReviewBasePayload();

            JSONObject compBody = new JSONObject();
            compBody.put("code", code);
            compBody.put("recordNo", recordNo);

            JSONObject components = new JSONObject();
            components.put(ANNUAL_REVIEW_PROCESS_COMPONENT, compBody);

            body.put("components", components);
            body.put("source", ANNUAL_REVIEW_PROCESS_COMPONENT);

            return RequestManager.requestString(
                    "alipay.imasp.program.programInvoke",
                    new JSONArray().put(body).toString()
            );
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * 年度回顾 - 领取奖励（get_reward）
     *
     * 在任务完成后，根据 code + recordNo 领取成长值奖励。
     */
    public static String annualReviewGetReward(String code, String recordNo) {
        try {
            JSONObject body = buildAnnualReviewBasePayload();

            JSONObject compBody = new JSONObject();
            compBody.put("code", code);
            compBody.put("consultAfterLuckDraw", "false");
            compBody.put("recordNo", recordNo);
            compBody.put("skipLuckDrawConsult", "true");

            JSONObject components = new JSONObject();
            components.put(ANNUAL_REVIEW_GET_REWARD_COMPONENT, compBody);

            body.put("components", components);
            body.put("source", ANNUAL_REVIEW_GET_REWARD_COMPONENT);

            return RequestManager.requestString(
                    "alipay.imasp.program.programInvoke",
                    new JSONArray().put(body).toString()
            );
        } catch (Throwable e) {
            return null;
        }
    }

    // ================= 芝麻树 =================
    static final String ZHIMATREE_PLAY_INFO = "SwbtxJSo8OOUrymAU%2FHnY2jyFRc%2BkCJ3";
    static final String ZHIMATREE_CH_INFO = "ch_url-https://2021002135657012.hybrid.alipay-eco.com/index.html";
    static final String ZHIMATREE_REFER = "https://render.alipay.com/p/yuyan/180020010001288004/zmTree.html?caprMode=sync&chInfo=ch_zmzlzms__chsub_zlsy_icon";

    /**
     * 查询芝麻树首页
     */
    public static String zhimaTreeHomePage() {
        try {
            JSONObject args = new JSONObject();
            args.put("operation", "ZHIMA_TREE_HOME_PAGE");
            args.put("playInfo", ZHIMATREE_PLAY_INFO);
            args.put("refer", ZHIMATREE_REFER);
            args.put("extInfo", new JSONObject());

            return RequestManager.requestString("alipay.promoprod.play.trigger",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 净化芝麻树 (消耗净化值)
     */
    public static String zhimaTreeCleanAndPush(String treeCode, String clearArea) {
        try {
            JSONObject args = new JSONObject();
            args.put("operation", "ZHIMA_TREE_CLEAN_AND_PUSH");
            args.put("playInfo", ZHIMATREE_PLAY_INFO);
            args.put("refer", ZHIMATREE_REFER);

            JSONObject extInfo = new JSONObject();
            if (clearArea != null && !clearArea.trim().isEmpty()) {
                extInfo.put("clearArea", clearArea.trim());
            }
            extInfo.put("clickNum", "1");
            extInfo.put("treeCode", treeCode);

            args.put("extInfo", extInfo);

            return RequestManager.requestString("alipay.promoprod.play.trigger",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 查询做任务赚净化值列表
     */
    public static String queryRentGreenTaskList() {
        try {
            JSONObject args = new JSONObject();
            args.put("operation", "RENT_GREEN_TASK_LIST_QUERY");
            args.put("playInfo", ZHIMATREE_PLAY_INFO);
            args.put("refer", ZHIMATREE_REFER);

            JSONObject extInfo = new JSONObject();
            extInfo.put("chInfo", ZHIMATREE_CH_INFO);
            extInfo.put("batchId", "");
            args.put("extInfo", extInfo);

            return RequestManager.requestString("alipay.promoprod.play.trigger",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 完成/领取净化值任务
     * @param stageCode "send" 表示去完成/开始, "receive" 表示领取奖励
     */
    public static String rentGreenTaskFinish(String taskId, String stageCode) {
        return rentGreenTaskFinish(taskId, stageCode, ZHIMATREE_CH_INFO, ZHIMATREE_REFER, ZHIMATREE_PLAY_INFO, "", "");
    }

    /**
     * 完成/领取净化值任务（支持自定义跳转参数）
     */
    public static String rentGreenTaskFinish(String taskId, String stageCode, String chInfo, String refer,
                                            String playInfo, String appletId, String userId) {
        try {
            String safeChInfo = (chInfo == null || chInfo.trim().isEmpty()) ? ZHIMATREE_CH_INFO : chInfo;
            String safeRefer = (refer == null || refer.trim().isEmpty()) ? ZHIMATREE_REFER : refer;
            String safePlayInfo = (playInfo == null || playInfo.trim().isEmpty()) ? ZHIMATREE_PLAY_INFO : playInfo;
            String safeAppletId = appletId == null ? "" : appletId.trim();
            String safeUserId = userId == null ? "" : userId.trim();

            JSONObject extInfo = new JSONObject();
            extInfo.put("chInfo", safeChInfo);
            extInfo.put("taskId", taskId);
            extInfo.put("stageCode", stageCode);
            if (!safeAppletId.isEmpty()) {
                extInfo.put("appId", safeAppletId);
                extInfo.put("appletId", safeAppletId);
            }
            if (!safeUserId.isEmpty()) {
                extInfo.put("userId", safeUserId);
            }

            JSONObject args = new JSONObject();
            args.put("operation", "RENT_GREEN_TASK_FINISH");
            args.put("playInfo", safePlayInfo);
            args.put("refer", safeRefer);
            args.put("taskId", taskId);
            args.put("stageCode", stageCode);
            if (!safeAppletId.isEmpty()) {
                args.put("appId", safeAppletId);
                args.put("appletId", safeAppletId);
            }
            if (!safeUserId.isEmpty()) {
                args.put("userId", safeUserId);
            }
            args.put("extInfo", extInfo);

            return RequestManager.requestString("alipay.promoprod.play.trigger",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    // ================= 芝麻信用成就勋章 =================

    /**
     * 查询成就勋章首页（tabCode 为空时返回全部页签）
     */
    public static String queryAccomplishmentHome(String tabCode) {
        try {
            JSONObject args = new JSONObject();
            if (tabCode != null && !tabCode.isEmpty()) {
                args.put("tabCode", tabCode);
            }
            return RequestManager.requestString(
                    "com.antgroup.zmxy.zmcustprod.biz.rpc.creditidentity.api.CreditIdentityAchievementRpcManager.queryAccomplishmentHomeV2",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 查询成就勋章系列详情
     */
    public static String enterAccomplishmentDetailV2(String medalSeriesCode) {
        try {
            JSONObject args = new JSONObject();
            args.put("medalSeriesCode", medalSeriesCode);
            return RequestManager.requestString(
                    "com.antgroup.zmxy.zmcustprod.biz.rpc.creditidentity.api.CreditIdentityAchievementRpcManager.enterAccomplishmentDetailV2",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 领取成就勋章
     */
    public static String claimAccomplishmentV2(String medalSeriesCode) {
        try {
            JSONObject args = new JSONObject();
            args.put("medalSeriesCode", medalSeriesCode);
            return RequestManager.requestString(
                    "com.antgroup.zmxy.zmcustprod.biz.rpc.creditidentity.api.CreditIdentityAchievementRpcManager.claimAccomplishmentV2",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    // ================= 芝麻信用通行证 =================

    /**
     * 查询通行证场景列表
     */
    public static String queryPassageScenes() {
        try {
            JSONObject args = new JSONObject();
            args.put("queryVersion", "V3");
            return RequestManager.requestString(
                    "com.antgroup.zmxy.zmcustprod.biz.rpc.creditidentity.api.CreditIdentityPassageRpcManager.queryPassageScenes",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 查询通行证开通面板
     */
    public static String queryPassageActivationPanel(String sceneCode) {
        try {
            JSONObject args = new JSONObject();
            args.put("sceneCode", sceneCode);
            return RequestManager.requestString(
                    "com.antgroup.zmxy.zmcustprod.biz.rpc.creditidentity.api.CreditIdentityPassageRpcManager.queryPassageActivationPanel",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 激活通行证
     */
    public static String activatePassage(String sceneCode) {
        try {
            JSONObject args = new JSONObject();
            args.put("sceneCode", sceneCode);
            args.put("requestId", String.valueOf(System.currentTimeMillis()));
            return RequestManager.requestString(
                    "com.antgroup.zmxy.zmcustprod.biz.rpc.creditidentity.api.CreditIdentityPassageRpcManager.activatePassage",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }


    /**
     * [新] 福利中心首页
     */
    public static String queryWelfareHome() {
        try {
            JSONObject args = new JSONObject();
            args.put("isResume", true);
            // 接口: com.alipay.finaggexpbff.needle.welfareCenter.index
            return RequestManager.requestString("com.alipay.finaggexpbff.needle.welfareCenter.index",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * [新] 任务查询推送
     */
    public static String taskQueryPush(String taskId) {
        try {
            JSONObject args = new JSONObject();
            args.put("mode", 1); // 固定参数
            args.put("taskId", taskId);

            // 接口: com.alipay.wealthgoldtwa.needle.taskQueryPush
            return RequestManager.requestString("com.alipay.wealthgoldtwa.needle.taskQueryPush",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 签到 / 领取奖励
     * @param type "SIGN"
     */
    public static String welfareCenterTrigger(String type) {
        try {
            JSONObject args = new JSONObject();
            args.put("type", type);
            return RequestManager.requestString("com.alipay.finaggexpbff.needle.welfareCenter.trigger",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 任务触发/报名
     */
    public static String goldBillTaskTrigger(String taskId) {
        try {
            JSONObject args = new JSONObject();
            args.put("taskId", taskId);
            return RequestManager.requestString("com.alipay.wealthgoldtwa.goldbill.v4.task.trigger",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 查询黄金票提取页信息
     * 用于获取最新的可用数量、基金ID (productId) 和 赠送份数 (bonusAmount)
     */
    public static String queryConsumeHome() {
        try {
            JSONObject args = new JSONObject();
            args.put("tabBubbleDeliverParam", new JSONObject());
            args.put("tabTypeDeliverParam", new JSONObject());
            // 接口: com.alipay.wealthgoldtwa.needle.consume.query
            return RequestManager.requestString("com.alipay.wealthgoldtwa.needle.consume.query",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 提交提取黄金
     * @param amount 提取数量 (如 100, 200, 2900)
     * @param productId 基金ID
     * @param bonusAmount 额外赠送数量
     */
    public static String submitConsume(int amount, String productId, int bonusAmount) {
        try {
            JSONObject args = new JSONObject();
            args.put("exchangeAmount", amount);
            // 计算金额：100份 = 0.10元。公式：份数 / 1000.0
            args.put("exchangeMoney", String.format("%.2f", amount / 1000.0));
            args.put("prizeType", "GOLD"); // 固定为黄金
            args.put("productId", productId);
            args.put("bonusAmount", bonusAmount);
            // 接口: com.alipay.wealthgoldtwa.needle.consume.submit
            return RequestManager.requestString("com.alipay.wealthgoldtwa.needle.consume.submit",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 触发黄金票任务大奖
     */
    public static String goldTicketTriggerBigPrize() {
        try {
            return RequestManager.requestString(
                    "com.alipay.wealthgoldtwa.needle.task.triggerBigPrize",
                    "[null]");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 黄金票猜涨跌查询（chipId 为空查询当前状态，传入 chipId 领取猜中奖励）
     */
    public static String queryGoldTicketGuess(String symbol, String chipId) {
        try {
            JSONObject args = new JSONObject().put("symbol", symbol);
            if (chipId == null) {
                args.put("guessStage", "rewardStage1");
            } else {
                args.put("guessStage", "rewardStage2")
                        .put("chipId", chipId)
                        .put("refer", "goldTickets")
                        .put("source", "MODAL");
            }
            return RequestManager.requestString(
                    "com.alipay.finscbff.needle.stock.detail.predictTrend.general.query",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 提交黄金票猜涨跌
     */
    public static String submitGoldTicketGuess(String symbol, String guessDay, String direction, boolean isAdmitGoldTickets) {
        try {
            JSONObject args = new JSONObject()
                    .put("symbol", symbol)
                    .put("guessDay", guessDay)
                    .put("direction", direction)
                    .put("isAdmitGoldTickets", isAdmitGoldTickets);
            return RequestManager.requestString(
                    "com.alipay.finscbff.needle.stock.detail.predictTrend.general.guess",
                    new JSONArray().put(args).toString());
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 查询商家服务活动中心任务列表
     */
    public static String queryMerchantActivityTasks(String taskCenInfo) {
        try {
            return RequestManager.requestString(
                    "alipay.promoprod.task.listQuery",
                    new JSONArray().put(new JSONObject()
                            .put("consultAccessFlag", true)
                            .put("taskCenInfo", taskCenInfo)).toString());
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 触发商家服务活动中心任务
     */
    public static String triggerMerchantActivityTask(String taskId, String stageCode, String taskCenInfo) {
        try {
            return RequestManager.requestString(
                    "alipay.promoprod.applet.trigger",
                    new JSONArray().put(new JSONObject()
                            .put("appletId", taskId)
                            .put("outbizno", taskId + TimeUtil.getDateStr2().replace("-", ""))
                            .put("stageCode", stageCode)
                            .put("taskCenInfo", taskCenInfo)).toString());
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 查询黄金票提取结果
     *
     * @param writeOffNo 核销单号
     */
    public static String queryConsumeResult(String writeOffNo) {
        try {
            return RequestManager.requestString(
                    "com.alipay.wealthgoldtwa.goldbill.v4.consume.result",
                    "[{\"writeOffNo\":\"" + writeOffNo + "\"}]");
        } catch (Exception e) {
            return "";
        }
    }


    /**
     * @brief 查询当月是否有可领取的贴纸
     * @param year 年份
     * @param month 月份
     */
    public static String queryStickerCanReceive(String year, String month) {
        String data = "[{" +
                "\"isFirstShow\":\"false\"," +
                "\"month\":\"" + month + "\"," +
                "\"scene\":\"\"," +
                "\"year\":\"" + year + "\"" +
                "}]";
        return RequestManager.requestString("alipay.memberasset.sticker.queryStickerCanReceive", data);
    }

    /**
     * 领取指定的贴纸
     * @param stickerIds 贴纸ID集合
     */
    public static String receiveSticker(String year, String month, List<String> stickerIds) {
        if (stickerIds == null || stickerIds.isEmpty()) return null;

        // 构建 stickerIds 的 JSON 数组字符串
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < stickerIds.size(); i++) {
            sb.append("\"").append(stickerIds.get(i)).append("\"");
            if (i < stickerIds.size() - 1) sb.append(",");
        }
        sb.append("]");

        String data = "[{\"month\":\"" + month + "\",\"stickerIds\":" + sb + ",\"year\":\"" + year + "\"}]";
        return RequestManager.requestString("alipay.memberasset.sticker.receiveSticker", data);
    }


    // === 账单拼贴世界（积木世界） ===

    public static String queryBillBlockWorldHome() {
        return RequestManager.requestString("alipay.memberasset.block.queryBlockHome", "[{}]");
    }

    public static String collectBillBlockWorldBlock(String blockRecordId, int posX, int posY) {
        JSONObject args = new JSONObject();
        try {
            args.put("blockRecordId", blockRecordId);
            args.put("posX", posX);
            args.put("posY", posY);
        } catch (JSONException ignored) {}
        return RequestManager.requestString("alipay.memberasset.block.collectBlock",
                new JSONArray().put(args).toString());
    }

    public static String placeBillBlockWorldBlock(String blockRecordId, int posX, int posY) {
        JSONObject args = new JSONObject();
        try {
            args.put("blockRecordId", blockRecordId);
            args.put("posX", posX);
            args.put("posY", posY);
        } catch (JSONException ignored) {}
        return RequestManager.requestString("alipay.memberasset.block.placeBlock",
                new JSONArray().put(args).toString());
    }

    public static String syncBillBlockWorldCanvas(String seasonId, JSONArray blockPositions) {
        JSONObject args = new JSONObject();
        try {
            args.put("blockPositions", blockPositions);
            args.put("seasonId", seasonId);
        } catch (JSONException ignored) {}
        return RequestManager.requestString("alipay.memberasset.block.syncCanvas",
                new JSONArray().put(args).toString());
    }

    public static String mergeBillBlockWorldBlocks(String mainBlockId, List<String> mergedBlockIds,
                                                    int posX, int posY) {
        JSONObject args = new JSONObject();
        try {
            args.put("mainBlockId", mainBlockId);
            args.put("mergedBlockIds", new JSONArray(mergedBlockIds));
            args.put("posX", posX);
            args.put("posY", posY);
        } catch (JSONException ignored) {}
        return RequestManager.requestString("alipay.memberasset.block.mergeBlock",
                new JSONArray().put(args).toString());
    }

    public static String reclaimBillBlockWorldBlock(String blockRecordId) {
        JSONObject args = new JSONObject();
        try {
            args.put("blockRecordId", blockRecordId);
        } catch (JSONException ignored) {}
        return RequestManager.requestString("alipay.memberasset.block.reclaimBlock",
                new JSONArray().put(args).toString());
    }

    public static String advanceBillBlockWorldChapter(String chapterId) {
        JSONObject args = new JSONObject();
        try {
            args.put("chapterId", chapterId);
        } catch (JSONException ignored) {}
        return RequestManager.requestString("alipay.memberasset.block.advanceChapter",
                new JSONArray().put(args).toString());
    }

    //芝麻信誉 部分
    public static class Zmxy {
        private static final String Version="2025-10-22";
        //芝麻粒炼金

        /**
         * 信誉获取任务列表（成长任务）
         * <p>
         * 对应抓包：
         * <pre>
         *   Method: com.antgroup.zmxy.zmcustprod.biz.rpc.growthbehavior.apiGrowthBehaviorRpcManager.queryToDoList
         *   requestData: [{"guideBehaviorId":"yuebao_7d","invokeVersion":"1.0.2025.10.27","switchNewPage":true}]
         * </pre>
         * 说明：
         * <ul>
         *   <li>__apiCallStartTime / __apiNativeCallId 属于容器层元数据，不需要拼在 requestData 里</li>
         *   <li>guideBehaviorId 用来指定「引导任务」的入口，通常传 yuebao_7d 即可拉全量列表</li>
         *   <li>invokeVersion 建议保持和抓包一致，方便服务器做灰度控制</li>
         * </ul>
         *
         * @param guideBehaviorId 抓包中的 guideBehaviorId，例如 "yuebao_7d"
         * @param invokeVersion   抓包中的 invokeVersion，例如 "1.0.2025.10.27"
         */
        public static String queryGrowthGuideToDoList(String guideBehaviorId, String invokeVersion) {
            if (guideBehaviorId == null) {
                guideBehaviorId = "";
            }
            if (invokeVersion == null || invokeVersion.isEmpty()) {
                invokeVersion = "1.0.2025.10.27";
            }
            String data = "[{" +
                    "\"guideBehaviorId\":\"" + guideBehaviorId + "\"," +
                    "\"hitExperiment\":true," +
                    "\"invokeVersion\":\"" + invokeVersion + "\"," +
                    "\"newSpecialRecommend\":true," +
                    "\"switchNewPage\":true" +
                    "}]";
            return RequestManager.requestString(
                    "com.antgroup.zmxy.zmcustprod.biz.rpc.growthbehavior.apiGrowthBehaviorRpcManager.queryToDoList",
                    data
            );
        }

        /**
         * 信誉任务「领取任务 / 触发接收」接口。
         * <p>
         * 对应抓包：
         * <pre>
         *   Method: com.antgroup.zmxy.zmcustprod.biz.rpc.growthbehavior.apiGrowthBehaviorRpcManager.openBehaviorCollect
         *   requestData: [{"behaviorId":"babanongchang_7d"}]
         * </pre>
         * behaviorId 直接来自 queryToDoList 返回的 toDoList[i].behaviorId。
         */
        public static String openBehaviorCollect(String behaviorId) {
            String data = "[{\"behaviorId\":\"" + behaviorId + "\"}]";
            return RequestManager.requestString(
                    "com.antgroup.zmxy.zmcustprod.biz.rpc.growthbehavior.apiGrowthBehaviorRpcManager.openBehaviorCollect",
                    data
            );
        }

        /**
         * 查询每日答题题目（每日问答）。
         *
         * 对应抓包：
         *   Method: com.antgroup.zmxy.zmcustprod.biz.rpc.growthtask.api.GrowthTaskRpcManager.queryDailyQuiz
         *   requestData: [{"behaviorId":"meiriwenda"}]
         *
         * @param behaviorId 行为 ID（例如 "meiriwenda"）
         */
        public static String queryDailyQuiz(String behaviorId) {
            String data = "[{\"behaviorId\":\"" + behaviorId + "\"}]";
            return RequestManager.requestString(
                    "com.antgroup.zmxy.zmcustprod.biz.rpc.growthtask.api.GrowthTaskRpcManager.queryDailyQuiz",
                    data
            );
        }

        /**
         * 提交每日答题结果。
         *
         * 对应抓包：
         *   Method: com.antgroup.zmxy.zmcustprod.biz.rpc.growthtask.api.GrowthTaskRpcManager.pushDailyTask
         *   requestData: [{
         *       "behaviorId":"meiriwenda",
         *       "bizDate":1764564388751,
         *       "extInfo":{
         *           "answerId":"20250925_3_0",
         *           "answerStatus":"RIGHT",
         *           "questionId":"20250925_3"
         *       }
         *   }]
         *
         * @param behaviorId    行为 ID（meiriwenda）
         * @param bizDate       业务时间戳（直接使用 queryDailyQuiz 返回的 data.bizDate）
         * @param answerId      选中的答案 ID（data.questionVo.rightAnswer.answerId）
         * @param questionId    题目 ID（data.questionVo.questionId）
         * @param answerStatus  答案状态：RIGHT / WRONG
         */
        public static String pushDailyTask(String behaviorId, long bizDate,
                                           String answerId, String questionId,
                                           String answerStatus) {
            if (answerStatus == null || answerStatus.isEmpty()) {
                answerStatus = "RIGHT";
            }
            String data = "[{\"behaviorId\":\"" +
                    behaviorId +
                    "\",\"bizDate\":" +
                    bizDate +
                    ",\"extInfo\":{" +
                    "\"answerId\":\"" + answerId + "\"," +
                    "\"answerStatus\":\"" + answerStatus + "\"," +
                    "\"questionId\":\"" + questionId + "\"" +
                    "}}]";
            return RequestManager.requestString(
                    "com.antgroup.zmxy.zmcustprod.biz.rpc.growthtask.api.GrowthTaskRpcManager.pushDailyTask",
                    data
            );
        }

        /**
         * 提交信用知识视频答题（shipingwenda）
         *
         * 对应抓包：
         *   Method: com.antgroup.zmxy.zmcustprod.biz.rpc.growthtask.api.GrowthTaskRpcManager.pushDailyTask
         *
         * requestData:
         * [{
         *     "behaviorId": "shipingwenda",
         *     "bizDate": 1765254295706,
         *     "extInfo": {
         *         "answerId": "A",
         *         "answerStatus": "RIGHT",
         *         "questionId": "question3"
         *     }
         * }]
         *
         * @param bizDate      业务时间戳
         * @param answerId     选中的答案 ID
         * @param questionId   题目 ID
         * @param answerStatus RIGHT / WRONG，默认 RIGHT
         */
        public static String pushVideoQuizTask(long bizDate,
                                               String answerId,
                                               String questionId,
                                               String answerStatus) {

            if (answerStatus == null || answerStatus.isEmpty()) {
                answerStatus = "RIGHT";
            }

            String data = "[{" +
                    "\"behaviorId\":\"shipingwenda\"," +
                    "\"bizDate\":" + bizDate + ',' +
                    "\"extInfo\":{" +
                    "\"answerId\":\"" + answerId + "\"," +
                    "\"answerStatus\":\"" + answerStatus + "\"," +
                    "\"questionId\":\"" + questionId + "\"" +
                    "}" +
                    "}]";

            return RequestManager.requestString(
                    "com.antgroup.zmxy.zmcustprod.biz.rpc.growthtask.api.GrowthTaskRpcManager.pushDailyTask",
                    data
            );
        }

        /**
         * 查询芝麻分进度
         * 接口: com.antgroup.zmxy.zmcustprod.biz.rpc.home.api.HomeV8RpcManager.queryScoreProgress
         */
        public static String queryScoreProgress() {
            try {
                JSONObject args = new JSONObject();
                args.put("hitExperiment", true);
                args.put("needTotalProcess", "TRUE");
                args.put("queryGuideInfo", true);
                args.put("switchNewPage", true);

                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmcustprod.biz.rpc.home.api.HomeV8RpcManager.queryScoreProgress",
                        new JSONArray().put(args).toString()
                );
            } catch (Exception e) {
                e.printStackTrace();
                return null;
            }
        }

        /**
         * 领取进度球
         * 接口: com.antgroup.zmxy.zmcustprod.biz.rpc.growthbehavior.api.GrowthBehaviorRpcManager.collectProgressBall
         */
        public static String collectProgressBall(JSONArray ballIdList) {
            return collectProgressBall(ballIdList, new JSONArray());
        }

        /**
         * 批量领取进度球（按版本分字段）：
         * 新格式球ID（来自 newProgressBallIds / newProgressAggregateMap）放 newProgressBallIds；
         * 老格式球ID（来自 totalWaitProcessVO.totalProgressIdList）放 ballIdList。
         * 真实抓包仅有新格式球时 ballIdList 为空数组。
         */
        public static String collectProgressBall(JSONArray newIds, JSONArray legacyIds) {
            try {
                JSONObject args = new JSONObject();
                args.put("newProgressBallIds", newIds);
                args.put("ballIdList", legacyIds);
                args.put("hitExperiment", true);

                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmcustprod.biz.rpc.growthbehavior.apiGrowthBehaviorRpcManager.collectProgressBall",
                        new JSONArray().put(args).toString()
                );
            } catch (Exception e) {
                e.printStackTrace();
                return null;
            }
        }

        public static class Alchemy {
            /**
             * 芝麻炼金/积分首页
             */
            public static String alchemyQueryHome() {
                return RequestManager.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.AlchemyRpcManager.queryHome",
                        "[{}]");
            }

            /**
             * [日志对应] 芝麻炼金-执行炼金
             * Method: com.antgroup.zmxy.zmmemberop.biz.rpc.AlchemyRpcManager.alchemy
             * Params: [null]
             */
            public static String alchemyExecute() {
                // 日志中 requestData 为 [null]
                return RequestManager.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.AlchemyRpcManager.alchemy", "[{}]");
            }

            /**
             * [日志对应] 芝麻炼 /金-签到列表查询
             *
             *
             *      * @param checkInDate yyyyMMdd
             *      * @param sceneCode   "zml" 对应芝麻粒福利签到, "alchemy" 对应芝麻炼金签到
             *      *
             * Method: com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.CheckInTaskRpcManager.queryTaskLists
             */
            public static String alchemyQueryCheckIn(String scenecode) {
                return RequestManager.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.CheckInTaskRpcManager.queryTaskLists",
                        "[{\"sceneCode\":\""+scenecode+"\",\"version\":\""+Version+"\"}]");
            }

            /**
             * [日志对应] 芝麻炼金-时段奖励查询 (午饭/晚饭)
             * Method: com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.TimeLimitedTaskRpcManager.queryTask
             */
            public static String alchemyQueryTimeLimitedTask() {
                return RequestManager.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.TimeLimitedTaskRpcManager.queryTask",
                        "[{}]");
            }

            /**
             * [日志对应] 芝麻炼金-完成时段任务 (午饭/晚饭)
             * Method: com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.TimeLimitedTaskRpcManager.completeTask
             *
             * 请求示例:
             * {
             *     "templateId": "wujianli"
             * }
             *
             * 返回示例:
             * {
             *     "ariverRpcTraceId": "client`aBYSOR/y0xEDACWu2y9mPoqMPhTTaIz_5694806",
             *     "data": {
             *         "degrade": false,
             *         "toast": "领取成功,得10芝麻粒",
             *         "zmlNum": 10
             *     },
             *     "resultCode": "SUCCESS",
             *     "resultView": "成功",
             *     "success": true,
             *     "traceId": "21d0e34417646521077286391ee43a"
             * }
             */
            public static String alchemyCompleteTimeLimitedTask(String templateId) {
                String body = "[{\n" +
                        "    \"templateId\": \"" + templateId + "\"\n" +
                        "}]";

                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.TimeLimitedTaskRpcManager.completeTask",
                        body
                );
            }

            /**
             * [日志对应] 芝麻炼金-任务列表 V3 (参数精确匹配日志)
             * Method: com.antgroup.zmxy.zmmemberop.biz.rpc.creditaccumulate.CreditAccumulateStrategyRpcManager.queryListV3
             */
            public static String alchemyQueryListV3() {
                return RequestManager.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.creditaccumulate.CreditAccumulateStrategyRpcManager.queryListV3",
                        "[{\"chInfo\":\"ch_zmxy_lianjin__chsub_zmsy_yinxiaoentrance\",\"deliverStatus\":\"\",\"deliveryTemplateId\":\"\",\"searchSubscribeTask\":true,\"supportRewardLJCS\":true,\"version\":\"alchemy\"}]");
            }

            /**
             * 芝麻炼金-领取活动任务 (joinActivity)
             */
            public static String joinActivity(String templateId) {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.promise.PromiseRpcManager.joinActivity",
                        "[{\"chInfo\":\"seasameList\",\"joinFromOuter\":false,\"sceneCode\":\"alchemy\",\"templateId\":\"" + templateId + "\"}]");
            }

            /**
             * 芝麻炼金-任务回调（支持转换奖励类型，如获取体力药水 BOTTLE）
             */
            public static String taskFeedback(String templateId, String changeRewardType) {
                String payload;
                if (changeRewardType != null && !changeRewardType.isEmpty()) {
                    payload = "[{\"actionType\":\"TO_COMPLETE\",\"bizType\":\"LIFE_RECORD\",\"changeRewardType\":\"" + changeRewardType + "\",\"templateId\":\"" + templateId + "\"}]";
                } else {
                    payload = "[{\"actionType\":\"TO_COMPLETE\",\"templateId\":\"" + templateId + "\",\"version\":\"alchemy\"}]";
                }
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.creditaccumulate.CreditAccumulateStrategyRpcManager.taskFeedback",
                        payload);
            }

            public static String taskFeedback(String templateId) {
                return taskFeedback(templateId, null);
            }

            /**
             * 芝麻炼金-完成活动任务
             */
            public static String pushActivity(String recordId) {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.promise.PromiseRpcManager.pushActivity",
                        "[{\"recordId\":\"" + recordId + "\"}]");
            }
            /**
             * 芝麻炼金 - 领取奖励
             *
             * Method: com.antgroup.zmxy.zmmemberop.biz.rpc.AlchemyRpcManager.claimAward
             */
            public static String claimAward() {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.AlchemyRpcManager.claimAward",
                        "[{}]"
                );
            }

            /**
             * 芝麻炼金-查询宝箱进度
             */
            public static String queryTreasureBox() {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.AlchemyTreasureBoxRpcManager.query",
                        "[{}]");
            }

            /**
             * 芝麻炼金-开启宝箱
             */
            public static String openTreasureBox() {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.AlchemyTreasureBoxRpcManager.open",
                        "[null]");
            }

            /**
             * 芝麻炼金-查询可用道具(体力药水等)
             */
            public static String queryAvailableItems(String bizScene) {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.ItemRpcManager.queryAvailableItems",
                        "[{\"bizScene\":\"" + (bizScene == null ? "ALCHEMY" : bizScene) + "\"}]");
            }

            public static String queryAvailableItems() {
                return queryAvailableItems("ALCHEMY");
            }

            /**
             * 芝麻炼金-使用道具(增加体力)
             */
            public static String useItem(String itemId, String itemType) {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.ItemRpcManager.useItem",
                        "[{\"itemId\":\"" + itemId + "\",\"itemType\":\"" + itemType + "\"}]");
            }

            /**
             * 芝麻炼金-满级红包提现
             */
            public static String withdraw() {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.creditaccumulate.CreditAccumulateStrategyRpcManager.withdraw",
                        "[{}]");
            }
        }

        public static class Pigeon {
            /**
             * 芝麻大表鸽/七日挑战 首页查询
             */
            public static String queryHome() {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.pigeon.PigeonActivityRpcManager.queryHome",
                        "[{}]"
                );
            }

            /**
             * 芝麻大表鸽/七日挑战 喂食
             */
            public static String feed() {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.pigeon.PigeonActivityRpcManager.feed",
                        "[{}]"
                );
            }
        }
    }

    // ========== 会员任务 V2 方法==========

    /**
     * 查询会员任务列表
     * 对应: com.alipay.amic.memtask.h5.MemTaskListQueryFacade.queryAllStatusTaskList
     */
    public static String queryMemberTaskList() {
        try {
            JSONObject args = new JSONObject();
            args.put("source", "signInAd");
            return RequestManager.requestString(
                    "com.alipay.amic.memtask.h5.MemTaskListQueryFacade.queryAllStatusTaskList",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 签到页任务列表
     * 对应: com.alipay.amic.memtask.h5.MemTaskListQueryFacade.signPageTaskList
     */
    public static String signPageTaskList() {
        return signPageTaskList(1, java.util.UUID.randomUUID().toString());
    }

    public static String signPageTaskList(int pageNo) {
        return signPageTaskList(pageNo, java.util.UUID.randomUUID().toString());
    }

    public static String signPageTaskList(int pageNo, String session) {
        try {
            JSONObject args = new JSONObject();
            args.put("pageNo", pageNo);
            args.put("pageSize", 8);
            args.put("session", session);
            args.put("switchNormal", true);
            args.put("source", "antmember");
            args.put("sourcePassMap", buildMemberSourcePassMap());
            args.put("spaceCode", "ant_member_xlight_task");
            args.put("taskTopConfigId", "");
            return RequestManager.requestString(
                    "com.alipay.amic.memtask.h5.MemTaskListQueryFacade.signPageTaskList",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 报名任务
     * 对应: com.alipay.amic.memtask.h5.MemTaskManagerFacade.applyTask
     */
    public static String applyMemberTask(String taskConfigId) {
        try {
            JSONObject args = new JSONObject();
            args.put("alipayGrowthTask", false);
            args.put("source", "antmember");
            args.put("sourcePassMap", buildMemberSourcePassMap());
            args.put("taskConfigId", taskConfigId);
            return RequestManager.requestString(
                    "com.alipay.amic.memtask.h5.MemTaskManagerFacade.applyTask",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 查询会员任务进度列表
     * 对应: com.alipay.alipaymember.biz.rpc.membertask.h5.queryTaskList
     */
    public static String queryMemberTaskProcessList() {
        try {
            JSONObject args = new JSONObject();
            args.put("relatedChannel", "MEMBERPOINT");
            args.put("sourcePassMap", buildMemberSourcePassMap());
            return RequestManager.requestString(
                    "com.alipay.alipaymember.biz.rpc.membertask.h5.queryTaskList",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 查询单个任务进度详情
     * 对应: com.alipay.amic.memtask.h5.MemTaskListQueryFacade.querySingleTaskProcessDetail
     */
    public static String querySingleTaskProcessDetail(String taskProcessId) {
        try {
            JSONObject args = new JSONObject();
            args.put("sourcePassMap", buildMemberSourcePassMap());
            args.put("taskProcessId", taskProcessId);
            return RequestManager.requestString(
                    "com.alipay.amic.memtask.h5.MemTaskListQueryFacade.querySingleTaskProcessDetail",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 查询单个广告任务进度详情
     */
    public static String querySingleTaskProcessDetail(String adBizId, String configId, String spaceCode) {
        try {
            JSONObject args = new JSONObject();
            args.put("adBizId", adBizId);
            args.put("adTaskFlag", true);
            args.put("alipayGrowthFlag", false);
            args.put("configId", configId);
            args.put("continueComplete", false);
            args.put("sourcePassMap", buildMemberSourcePassMap());
            if (spaceCode != null && !spaceCode.isEmpty()) {
                args.put("spaceCode", spaceCode);
            }
            args.put("taskProcessId", "");
            return RequestManager.requestString(
                    "com.alipay.amic.memtask.h5.MemTaskListQueryFacade.querySingleTaskProcessDetail",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 会员任务领奖
     * 对应: com.alipay.alipaymember.biz.rpc.membertask.h5.award
     */
    public static String awardMemberTaskProcess(String awardRelatedOutBizNo, String taskProcessId) {
        try {
            JSONObject args = new JSONObject();
            args.put("awardRelatedOutBizNo", awardRelatedOutBizNo);
            args.put("taskProcessId", taskProcessId);
            args.put("sourcePassMap", buildMemberSourcePassMap());
            return RequestManager.requestString(
                    "com.alipay.alipaymember.biz.rpc.membertask.h5.award",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 查询签到浮窗
     * 对应: com.alipay.amic.biz.rpc.signin.h5.querySignFloatingBall
     */
    public static String querySignFloatingBall() {
        try {
            JSONObject args = new JSONObject();
            args.put("extMap", new JSONObject());
            args.put("sourcePassMap", buildMemberSourcePassMap());
            return RequestManager.requestString(
                    "com.alipay.amic.biz.rpc.signin.h5.querySignFloatingBall",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 触发签到浮窗
     * 对应: com.alipay.amic.biz.rpc.signin.h5.triggerSignFloatingBall
     */
    public static String triggerSignFloatingBall(String bizNo) {
        return triggerSignFloatingBallByType(bizNo, "MULTIPLE_TIMER_TASK");
    }

    /**
     * 触发签到浮窗（兼容重载，转发为标准 bizNo + taskType）
     */
    public static String triggerSignFloatingBall(String scene, String templateId) {
        return triggerSignFloatingBallByType(templateId, "MULTIPLE_TIMER_TASK");
    }

    /**
     * 按任务类型触发签到浮窗（支持 AD_VIDEO_TASK / MULTIPLE_TIMER_TASK）
     */
    public static String triggerSignFloatingBallByType(String bizNo, String taskType) {
        try {
            JSONObject args = new JSONObject();
            if (bizNo != null && !bizNo.isEmpty()) {
                args.put("bizNo", bizNo);
            }
            args.put("extMap", new JSONObject());
            args.put("sourcePassMap", buildMemberSourcePassMap());
            args.put("taskType", taskType != null && !taskType.isEmpty() ? taskType : "MULTIPLE_TIMER_TASK");
            return RequestManager.requestString(
                    "com.alipay.amic.biz.rpc.signin.h5.triggerSignFloatingBall",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 查询赚积分金刚位信息（包含开宝箱/看视频等浮球入口）
     * 对应: com.alipay.alipaymember.biz.rpc.component.h5.vajraPosition.queryEarnPointVajraPositionInfo
     */
    public static String queryEarnPointVajraPositionInfo() {
        try {
            JSONObject args = new JSONObject();
            args.put("relatedChannel", "signin");
            args.put("sourcePassMap", buildMemberSourcePassMap());
            args.put("typeList", new JSONArray());
            return RequestManager.requestString(
                    "com.alipay.alipaymember.biz.rpc.component.h5.vajraPosition.queryEarnPointVajraPositionInfo",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 查询签到浮窗广告任务
     * 对应: com.alipay.amic.biz.rpc.signin.h5.querySignFloatingBallAdTask
     */
    public static String querySignFloatingBallAdTask(String bizNo) {
        return querySignFloatingBallAdTask(bizNo, "AD_MIXED_TASK");
    }

    /**
     * 查询签到浮窗广告任务（支持自定义 adType，如 AD_MIXED_TASK / AD_VIDEO_TASK）
     */
    public static String querySignFloatingBallAdTask(String bizNo, String adType) {
        try {
            JSONObject args = new JSONObject();
            args.put("adType", adType != null && !adType.isEmpty() ? adType : "AD_MIXED_TASK");
            args.put("bizNo", bizNo);
            args.put("extMap", new JSONObject());
            args.put("sourceInfo", "signin");
            args.put("sourcePassMap", buildMemberSourcePassMap());
            return RequestManager.requestString(
                    "com.alipay.amic.biz.rpc.signin.h5.querySignFloatingBallAdTask",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 查询游戏中心入口
     * 对应: com.alipay.amic.biz.rpc.game.h5.GameCenterQueryFacade.queryGameEntranceInfo
     */
    public static String queryGameEntranceInfo() {
        try {
            JSONObject args = new JSONObject();
            args.put("sourcePassMap", buildMemberSourcePassMap());
            return RequestManager.requestString(
                    "com.alipay.amic.biz.rpc.game.h5.GameCenterQueryFacade.queryGameEntranceInfo",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    // ========== MemberPoint方法 ==========

    /**
     * 查询积分证书 V2
     * 对应: com.alipay.alipaymember.biz.rpc.pointcert.h5.queryPointCertV2
     */
    public static String queryPointCertV2(int page, int pageSize) {
        try {
            JSONObject args = new JSONObject();
            args.put("abTestInfo", new org.json.JSONArray());
            args.put("dbExpireDt", 0);
            args.put("dbId", 0);
            args.put("pageNum", page);
            args.put("pageSize", pageSize);
            args.put("sourcePassMap", buildMemberSourcePassMap());
            return RequestManager.requestString(
                    "com.alipay.alipaymember.biz.rpc.pointcert.h5.queryPointCertV2",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 一键领取所有积分
     * 对应: com.alipay.alipaymember.biz.rpc.pointcert.h5.receiveAllPointByUser
     */
    public static String receiveAllPointByUser() {
        try {
            JSONObject args = new JSONObject();
            args.put("bizSource", "mytab");
            args.put("sourcePassMap", buildMemberSourcePassMap());
            return RequestManager.requestString(
                    "com.alipay.alipaymember.biz.rpc.pointcert.h5.receiveAllPointByUser",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    // ========== Bean/安心豆方法 ==========

    /**
     * 过滤有效权益
     * 对应: com.alipay.insmarketingbff.bean.filterValidBizProperty
     */
    public static String filterValidBizProperty() {
        try {
            JSONObject args = new JSONObject();
            args.put("userAccountFilter", false);
            return RequestManager.requestString(
                    "com.alipay.insmarketingbff.bean.filterValidBizProperty",
                    "[" + args+ "]");
        } catch (Exception e) {
            return "";
        }
    }

    // ========== GoldTicket/黄金票 V2 方法 ==========

    /**
     * 黄金票收取 V2 (带自定义参数拼接)
     * 对应: com.alipay.wealthgoldtwa.goldbill.v2.index.collect
     */
    public static String goldBillCollectV2(String str) {
        return RequestManager.requestString(
                "com.alipay.wealthgoldtwa.goldbill.v2.index.collect",
                "[{" + str + "\"trigger\":\"Y\"}]");
    }

    /**
     * 黄金票收取 V2 (完整 args)
     * 对应: com.alipay.wealthgoldtwa.goldbill.v2.index.collect
     */
    public static String goldBillCollectV2(JSONObject args) {
        try {
            if (args != null) {
                args.put("trigger", "Y");
            } else {
                args = new JSONObject();
                args.put("trigger", "Y");
            }
            return RequestManager.requestString(
                    "com.alipay.wealthgoldtwa.goldbill.v2.index.collect",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    // ========== 私有辅助方法 ==========

    /**
     * 构建会员 sourcePassMap
     */
    private static JSONObject buildMemberSourcePassMap() {
        JSONObject map = new JSONObject();
        try {
            map.put("innerSource", "");
            map.put("source", "mytab");
            map.put("unid", "");
        } catch (Exception ignored) {
        }
        return map;
    }

    // ========== Bean 安心豆浏览任务 RPC ( ) ==========

    /**
     * 安心豆浏览任务触发: signup(报名) / send(发奖)
     * RPC: com.alipay.insmarketingbff.bean.taskTrigger
     * 参数: {"appletId","sceneCode","taskCenId","stageCode"}
     */
    public static String beanTaskTrigger(String appletId, String sceneCode, String taskCenterId, String stageCode) {
        try {
            JSONObject args = new JSONObject();
            args.put("appletId", appletId);
            args.put("sceneCode", sceneCode);
            args.put("taskCenId", taskCenterId);
            args.put("stageCode", stageCode);
            return RequestManager.requestString("com.alipay.insmarketingbff.bean.taskTrigger",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 安心豆任务中心查询 (用于发奖回查)
     * RPC: com.alipay.insmarketingbff.bean.taskCenterConsult
     */
    public static String beanTaskCenterConsult(String taskCenterId, String sceneCode) {
        try {
            JSONObject args = new JSONObject();
            args.put("bizData", new JSONObject());
            args.put("bizTaskSortParams", new JSONObject());
            args.put("displayTaskCount", 30);
            args.put("entrance", "insplatform_mine_anxindou");
            args.put("sceneCode", sceneCode);
            args.put("taskCenterId", taskCenterId);
            return RequestManager.requestString("com.alipay.insmarketingbff.bean.taskCenterConsult",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    // ========== MemberNew.java 兼容方法（旧签名适配 V2 路径） ==========

    public static String applyTask(String taskName, String taskId) {
        return applyMemberTask(taskId);
    }

    /**
     * applyTask2 兼容转发至 applyMemberTask
     */
    public static String applyTask2(String taskId) {
        return applyMemberTask(taskId);
    }

    public static String executeTask(String bizId, String bizType) {
        if (bizId != null && bizId.contains("#")) {
            String[] split = bizId.split("#");
            String parsedType = split.length > 0 ? split[0] : "BROWSE";
            String parsedSubType = split.length > 1 ? split[1] : "UNLIMITED";
            String parsedParam = split.length > 2 ? split[2] : (split.length > 1 ? split[1] : "");
            return executeTask(parsedParam, parsedSubType, parsedType, null);
        }
        return executeTask(bizId, "UNLIMITED", (bizType != null && !bizType.isEmpty()) ? bizType : "BROWSE", null);
    }

    /**
     * MemberNew 用的 queryAllStatusTaskListNew — 别名
     */
    public static String queryAllStatusTaskListNew() {
        return queryAllStatusTaskList();
    }

    /**
     * MemberNew 用的 receivePointAward — 对应 AG awardMemberTaskProcess
     * 参数顺序: (taskProcessId, awardRelatedOutBizNo) → AG 是 (awardRelatedOutBizNo, taskProcessId)
     */
    public static String receivePointAward(String taskProcessId, String awardRelatedOutBizNo) {
        return awardMemberTaskProcess(awardRelatedOutBizNo, taskProcessId);
    }

    /**
     * ngfeUpdate 转发至游戏/权益状态更新接口
     */
    public static String ngfeUpdate(String ngfeKey) {
        return RequestManager.requestString(
                "com.alipay.csprod.prom.camp.ngfe.update",
                "[{\"tagCode\":\"" + ngfeKey + "\"}]");
    }

    /** 贴贴币商城首页 */
    public static String queryBillCoinShop() {
        return RequestManager.requestString("alipay.memberasset.sticker.prize.coin.shop.home", "[{}]");
    }

    /** 贴贴币权益商品分页列表（只读浏览，不自动兑换） */
    public static String queryBillCoinProducts(int pageNo) {
        return RequestManager.requestString("alipay.memberasset.sticker.prize.query.product.list",
                "[{\"pageNo\":" + pageNo + ",\"pageSize\":20,\"queryType\":\"COIN\"}]");
    }

    /**
     * 广告任务完成上报
     * 对应: com.alipay.adtask.biz.mobilegw.service.task.finish
     */
    public static String adTaskFinish(String bizId) {
        return taskFinish(bizId, true);
    }

    /**
     * 浮球广告任务触发
     */
    public static String triggerAdTask(String taskBizNo) {
        return triggerSignFloatingBallByType(taskBizNo, "AD_MIXED_TASK");
    }

    /** 成就馆主页 V3 */
    public static String queryAccomplishmentHallV3(String visitId, String tabCode) {
        try {
            JSONObject args = new JSONObject();
            args.put("visitId", visitId);
            if (tabCode != null && !tabCode.isEmpty()) {
                args.put("tabCode", tabCode);
            }
            return RequestManager.requestString(
                    "com.antgroup.zmxy.zmcustprod.biz.rpc.creditidentity.api.CreditIdentityAchievementRpcManager.queryAccomplishmentHallV3",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /** 成就馆系列勋章领取 V3 */
    public static String claimAccomplishmentSeriesV3(String medalSeriesCode) {
        return RequestManager.requestString(
                "com.antgroup.zmxy.zmcustprod.biz.rpc.creditidentity.api.CreditIdentityAchievementRpcManager.claimAccomplishmentSeriesV3",
                "[{\"medalSeriesCode\":\"" + medalSeriesCode + "\"}]");
    }

    /** 新版会员广告任务专用报名接口 */
    public static String applyAdTask(String bizId, String adId, Integer awardNum, JSONObject extMap) {
        String spaceCode = extMap != null ? extMap.optString("spaceCode", "") : "";
        return applyAdTask(bizId, bizId, adId, awardNum, extMap, "TASK_WALL", "", spaceCode);
    }

    /** 新版会员广告任务专用报名接口（支持自定义场景与展位） */
    public static String applyAdTask(
            String adBizId,
            String bizNo,
            String adId,
            Integer awardNum,
            JSONObject extMap,
            String scene,
            String subScene,
            String spaceCode) {
        try {
            JSONObject safeExt = extMap != null ? extMap : new JSONObject();
            String resolvedSpaceCode = (spaceCode != null && !spaceCode.isEmpty())
                    ? spaceCode
                    : safeExt.optString("spaceCode", "");
            if (resolvedSpaceCode.isEmpty()) {
                resolvedSpaceCode = "ant_member_xlight_task";
            }
            String uid = fansirsqi.xposed.sesame.util.maps.UserMap.getCurrentUid();
            JSONObject args = new JSONObject();
            args.put("adBizId", adBizId);
            args.put("bizNo", bizNo != null && !bizNo.isEmpty() ? bizNo : adBizId);
            args.put("extMap", safeExt);
            args.put("scene", scene != null && !scene.isEmpty() ? scene : "TASK_WALL");
            args.put("sourcePassMap", buildMemberSourcePassMap());
            args.put("spaceCode", resolvedSpaceCode);
            args.put("subScene", subScene != null ? subScene : "");
            args.put("userId", uid != null ? uid : "");
            if (adId != null && !adId.isEmpty()) {
                args.put("adId", adId);
            }
            if (awardNum != null) {
                args.put("awardNum", awardNum);
            }
            return RequestManager.requestString(
                    "com.alipay.amic.memtask.h5.MemTaskAdFacade.applyAdTask",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /** 查询会员首页基础信息 */
    public static String querySimpleIndex() {
        try {
            JSONObject args = new JSONObject();
            args.put("sourcePassMap", buildMemberSourcePassMap());
            return RequestManager.requestString(
                    "com.alipay.alipaymember.biz.rpc.member.h5.querySimpleIndex",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    /** 上报会员任务曝光 */
    public static String reportMemberTaskExposure(JSONArray configIds) {
        try {
            JSONObject args = new JSONObject();
            args.put("configIds", configIds);
            args.put("sourcePassMap", buildMemberSourcePassMap());
            args.put("transScene", "TASK");
            args.put("transType", "EXPOSURE");
            return RequestManager.requestString(
                    "com.alipay.amic.biz.rpc.component.h5.UserBehaviorTransFacade.report",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }
}