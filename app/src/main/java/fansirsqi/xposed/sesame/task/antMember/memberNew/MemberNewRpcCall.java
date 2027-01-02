package fansirsqi.xposed.sesame.task.antMember.memberNew;


import org.json.JSONObject;

import fansirsqi.xposed.sesame.entity.RpcEntity;
import fansirsqi.xposed.sesame.hook.ApplicationHook;
import fansirsqi.xposed.sesame.hook.RequestManager;
import fansirsqi.xposed.sesame.util.RandomUtil;
import java.util.UUID;

public class MemberNewRpcCall {
    public static String executeTask(String bizParam, String bizSubType, String bizType) {
        return executeTask(bizParam, bizSubType, bizType, null);
    }

    public static String executeTask(String bizParam, String bizSubType, String bizType, String outBizNo) {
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
            args.put("outBizNo", (outBizNo != null && !outBizNo.isEmpty()) ? outBizNo : String.valueOf(System.currentTimeMillis()));
            args.put("sourcePassMap", buildSourcePassMap());
            return RequestManager.requestString(
                    "com.alipay.amic.memtask.h5.MemTaskManagerFacade.executeTask",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    public static String executeTask(String str, String str2) {
        if (str != null && str.contains("#")) {
            String[] split = str.split("#");
            String bizType = split.length > 0 ? split[0] : "BROWSE";
            String bizSubType = split.length > 1 ? split[1] : "UNLIMITED";
            String bizParam = split.length > 2 ? split[2] : (split.length > 1 ? split[1] : "");
            return executeTask(bizParam, bizSubType, bizType);
        }
        return executeTask(str, "UNLIMITED", str2 != null && !str2.isEmpty() ? str2 : "BROWSE");
    }

    private static JSONObject buildSourcePassMap() {
        JSONObject map = new JSONObject();
        try {
            map.put("innerSource", "");
            map.put("source", "mytab");
            map.put("unid", "");
        } catch (Exception ignored) {}
        return map;
    }

    public static String queryPointCert(int i, int i2) {
        return RequestManager.requestString("alipay.antmember.biz.rpc.member.h5.queryPointCert", "[{\"page\":" + i + ",\"pageSize\":" + i2 + "}]");
    }

    public static String receivePointByUser(String str) {
        return RequestManager.requestString("alipay.antmember.biz.rpc.member.h5.receivePointByUser", "[{\"certId\":" + str + "}]");
    }

    public static String rpcCall_signIn() {
        return RequestManager.requestString("alipay.kbmemberprod.action.signIn", "[{\"sceneCode\":\"KOUBEI_INTEGRAL\",\"source\":\"ALIPAY_TAB\",\"version\":\"2.0\"}]");
    }

    public static String applyTask(String str, Long l) {
        try {
            JSONObject args = new JSONObject();
            args.put("alipayGrowthTask", false);
            args.put("source", "antmember");
            args.put("sourcePassMap", buildSourcePassMap());
            args.put("taskConfigId", String.valueOf(l));
            return RequestManager.requestString(
                    "com.alipay.amic.memtask.h5.MemTaskManagerFacade.applyTask",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    public static String applyTask2(Long l) {
        return applyTask("", l);
    }

    private static String getUniqueId() {
        return String.valueOf(System.currentTimeMillis()) + RandomUtil.nextLong();
    }

    public static String ngfeUpdate(String str) {
        return RequestManager.requestString("com.alipay.csprod.prom.camp.ngfe.update", "[{\"tagCode\":\"" + str + "\"}]");
    }

    public static String queryAllStatusTaskListNew() {
        return RequestManager.requestString("com.alipay.amic.memtask.h5.MemTaskListQueryFacade.queryAllStatusTaskList",
                "[{\"source\":\"signInAd\"}]");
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
            args.put("sourcePassMap", buildSourcePassMap());
            return RequestManager.requestString("com.alipay.amic.biz.rpc.signin.h5.queryMemberSigninCalendar",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    public static String signPageTaskList() {
        return signPageTaskList(1);
    }

    public static String signPageTaskList(int pageNo) {
        return signPageTaskList(pageNo, UUID.randomUUID().toString());
    }

    public static String signPageTaskList(int pageNo, String session) {
        try {
            JSONObject args = new JSONObject();
            args.put("pageNo", pageNo);
            args.put("pageSize", 8);
            args.put("session", session);
            args.put("source", "antmember");
            args.put("sourcePassMap", buildSourcePassMap());
            args.put("spaceCode", "ant_member_xlight_task");
            args.put("switchNormal", true);
            args.put("taskTopConfigId", "");
            return RequestManager.requestString(
                    "com.alipay.amic.memtask.h5.MemTaskListQueryFacade.signPageTaskList",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    public static String queryBillCoinShop() {
        return RequestManager.requestString("alipay.memberasset.sticker.prize.coin.shop.home", "[{}]");
    }

    public static String queryBillCoinProducts(int pageNo) {
        return RequestManager.requestString("alipay.memberasset.sticker.prize.query.product.list",
                "[{\"pageNo\":" + pageNo + ",\"pageSize\":20,\"queryType\":\"COIN\"}]");
    }

    public static String transcodeCheck() {
        return RequestManager.requestString("alipay.mrchservbase.mrchbusiness.sign.transcode.check", "[{}]");
    }

    // ：批量查询配置
    public static String batchQueryCommonDeliveryInfo() {
        return RequestManager.requestString("com.alipay.alipaymember.biz.rpc.config.h5.batchQueryCommonDeliveryInfo",
                "[{\"previewCopyDbId\":\"\",\"requestMap\":{\"MORE_POINTS_BUTTON\":{\"limit\":1,\"relatedChannel\":\"MORE_POINTS_BUTTON\",\"targetCode\":\"SIGN_GUIDE_CONFIG\"}},\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"}}]");
    }

    // ：订阅信息查询
    public static String querySubscribeInfo() {
        return RequestManager.requestString("com.alipay.alipaymember.biz.rpc.member.h5.CommonSubscribeFacade.querySubscribeInfo",
                "[{\"bizSubType\":\"MEMBER_SIGN_REMIND\",\"bizType\":\"MEMBER_SIGN\",\"source\":\"SIGN_IN_COMPLETE\",\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"}}]");
    }

    // ：游戏入口查询
    public static String queryGameEntranceInfo() {
        return RequestManager.requestString("com.alipay.amic.biz.rpc.game.h5.GameCenterQueryFacade.queryGameEntranceInfo",
                "[{\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"}}]");
    }

    // 初始化？
    public static String queryVajraPositionCarouselMessage() {
        return RequestManager.requestString("com.alipay.alipaymember.biz.rpc.component.h5.queryVajraPositionCarouselMessage",
                "[{\"relatedChannel\":\"MEMBER_POINT_ACTIVITY\",\"sceneCode\":\"\",\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"}}]");
    }

    public static String queryVajraPositionCarouselMessageNew() {
        return RequestManager.requestString("com.alipay.alipaymember.biz.rpc.config.h5.queryHomeVajraInfo",
                "[{\"extInfo\":{},\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"}}]");
    }

    // 攒积分赚现金活动投放
    public static String PlayConsultFacadeConsult() {
        return RequestManager.requestString("com.alipay.amic.biz.rpc.activity.h5.PlayConsultFacade.consult",
                "[{\"operation\":\"consultSignInVersion\",\"playId\":\"PLAY202412061191152295\",\"source\":\"alipaymember\",\"sourcePassMap\":{\"innerSource\":\"\",\"passInfo\":\"{\\\"tc\\\":\\\"SIGN_POINT\\\"}\",\"source\":\"mytab\",\"unid\":\"\"}}]");
    }

    public static String commonTransFatigue() {
        return RequestManager.requestString("com.alipay.alipaymember.biz.rpc.component.h5.commonTrans.fatigue",
                "[{\"sceneCode\":\"FAMY0I925T\",\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"}}]");
    }
    public static String queryMemberInfo(){
        return RequestManager.requestString("com.alipay.alipaymember.biz.rpc.member.h5.queryMemberInfo",
                "[{\"needExpirePoint\":true,\"needGrade\":true,\"needPoint\":true,\"queryScene\":\"POINT_EXCHANGE_SCENE\",\"source\":\"POINT_EXCHANGE_SCENE\",\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"\",\"unid\":\"\"}}]");
    }

    public static String queryReSignInCardInfo() {
        return RequestManager.requestString("com.alipay.amic.biz.rpc.signin.h5.queryReSignInCardInfo",
                "[{\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"}}]");
    }

    public static String queryCommonDeliveryInfo() {
        return RequestManager.requestString("com.alipay.alipaymember.biz.rpc.config.h5.queryCommonDeliveryInfo",
                "[{\"limit\":1,\"relatedChannel\":\"point-sign-in\",\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"},\"targetCode\":\"H5_PAGE_CONFIG\"}]");
    }

    public static String queryTaskList() {
        return RequestManager.requestString("com.alipay.amic.memtask.h5.MemTaskListQueryFacade.queryTaskList",
                "[{\"source\":\"antmember_wish_pool\",\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"}}]");
    }

    // querySimpleIndex
    public static String querySimpleIndex() {
        return RequestManager.requestString("com.alipay.alipaymember.biz.rpc.member.h5.querySimpleIndex",
                "[{\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"}}]");
    }

    // 游戏任务
    public static String queryGameTaskList() {
        return RequestManager.requestString("com.alipay.amic.biz.rpc.activity.h5.PlayConsultFacade.consult",
                "[{\"operation\":\"consultGameCenter\",\"params\":{\"deviceLevel\":\"high\",\"unityDeviceLevel\":\"high\"},\"playId\":\"PLAY202404281383002382\",\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"}}]");
    }

    // ：多活动投放咨询
    public static String queryMultiActivityDelivery() {
        return RequestManager.requestString("com.alipay.amic.biz.rpc.activity.h5.MultiActivityDeliveryFacade.consult",
                "[{\"deliveryScene\":\"MEMBER_HOME\",\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"}}]");
    }

    // ：积分旅行咨询
    public static String queryPointsTravelActivity() {
        return RequestManager.requestString("com.alipay.amic.biz.rpc.activity.h5.PointsTravelActivityFacade.consult",
                "[{\"activityType\":\"TRAVEL_ACTIVITY\",\"sourceChannel\":\"MEMBER_HOME\",\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"}}]");
    }

    // ：积分联运咨询
    public static String queryPointsJointActivity() {
        return RequestManager.requestString("com.alipay.amic.biz.rpc.activity.h5.PointsJointActivityFacade.consult",
                "[{\"activityType\":\"FOOD_CARD_ACTIVITY\",\"sourceChannel\":\"MEMBER_HOME\",\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"}}]");
    }

    // ：支付活动咨询 (SCHOOL_PAY_ACTIVITY)
    public static String querySchoolPayActivity() {
        return RequestManager.requestString("com.alipay.amic.biz.rpc.activity.h5.PayActivityFacade.consult",
                "[{\"activitySceneType\":\"SCHOOL_PAY_ACTIVITY\",\"scene\":\"MEMBER_HOME\",\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"}}]");
    }

    // ：支付活动咨询 (PAY_ACTIVITY)
    public static String queryPayActivity() {
        return RequestManager.requestString("com.alipay.amic.biz.rpc.activity.h5.PayActivityFacade.consult",
                "[{\"activitySceneType\":\"PAY_ACTIVITY\",\"scene\":\"MEMBER_HOME\",\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"}}]");
    }

    // 累积任务
    public static String queryAccumulateTask() {
        return RequestManager.requestString("com.alipay.alipaymember.biz.rpc.membertask.h5.queryTaskList",
                "[{\"relatedChannel\":\"MEMBERPOINT\",\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"\",\"unid\":\"\"}}]");
    }

    //领取累积任务积分
    public static String receivePointAward(String taskProcessId, String awardRelatedOutBizNo) {
        return RequestManager.requestString("com.alipay.alipaymember.biz.rpc.membertask.h5.award",
                "[{\"awardRelatedOutBizNo\":\"" + awardRelatedOutBizNo + "\"," +
                        "\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"\",\"unid\":\"\"}," +
                        "\"taskProcessId\":\"" + taskProcessId + "\"}]");
    }

    // 广告任务完成
    public static String adTaskFinish(String bizId) {
        return RequestManager.requestString("com.alipay.adtask.biz.mobilegw.service.task.finish",
                "[{\"bizId\":\"" + bizId + "\",\"extendInfo\":{}}]");
    }

    //=================会员宝箱
    public static String querySignFloatingBall() {
        return RequestManager.requestString("com.alipay.amic.biz.rpc.signin.h5.querySignFloatingBall",
                "[{\"extMap\":{},\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"}}]");
    }

    public static String triggerSignFloatingBall(String bizNo) {
        return RequestManager.requestString("com.alipay.amic.biz.rpc.signin.h5.triggerSignFloatingBall",
                "[{\"bizNo\":\""+bizNo+"\",\"extMap\":{},\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"},\"taskType\":\"MULTIPLE_TIMER_TASK\"}]");
    }


    // 查询宝箱广告任务
    public static String querySignFloatingBallAdTask(String bizNo) {
        return RequestManager.requestString("com.alipay.amic.biz.rpc.signin.h5.querySignFloatingBallAdTask",
                "[{\"adType\":\"AD_MIXED_TASK\",\"bizNo\":\""+bizNo+"\",\"extMap\":{},\"sourceInfo\":\"signin\",\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"}}]");
    }
    // 完成宝箱广告任务
    public static String triggerAdTask(String bizNo) {
        return triggerAdTask(bizNo, "AD_MIXED_TASK");
    }
    public static String triggerAdTask(String bizNo, String taskType) {
        String type = (taskType == null || taskType.isEmpty()) ? "AD_MIXED_TASK" : taskType;
        return RequestManager.requestString("com.alipay.amic.biz.rpc.signin.h5.triggerSignFloatingBall",
                "[{\"bizNo\":\""+bizNo+"\",\"extMap\":{},\"sourcePassMap\":{\"innerSource\":\"\",\"source\":\"mytab\",\"unid\":\"\"},\"taskType\":\"" + type + "\"}]");
    }

    // ================= 游戏中心 60 秒召回任务 =================
    private static final String GAME60S_SCENE_ID = "xlyy_WJCNJT";
    static final String GAME60S_SOURCE = "zfbhy_mc_wkenoz66";
    private static final String GAME60S_GIT = "9e159d58cce04c13a";

    // 游戏中心 60 秒召回任务首页（浏览任务 sceneExtInfo 下发入口）
    public static String externalGameHomePage() {
        return RequestManager.requestString(
                "com.alipay.gamecenteruprod.biz.rpc.external.gamecenter.queryHomePage",
                "[{\"__git\":\"" + GAME60S_GIT + "\",\"channelTaskPassThrough\":\"\",\"deviceLevel\":\"high\"," +
                        "\"guideType\":\"\",\"moduleId\":\"\",\"sceneId\":\"" + GAME60S_SCENE_ID + "\"," +
                        "\"source\":\"" + GAME60S_SOURCE + "\",\"unityDeviceLevel\":\"high\"}]");
    }

    // 游戏中心 60 秒召回任务-完成浏览（sceneExtInfo 原样回传）
    public static String externalCompleteBrowseTask(String sceneExtInfo) {
        try {
            JSONObject args = new JSONObject();
            args.put("sceneExtInfo", sceneExtInfo);
            args.put("sceneId", GAME60S_SCENE_ID);
            return RequestManager.requestString(
                    "com.alipay.gamecenteruprod.biz.rpc.external.gamecenter.completeBrowseTask",
                    "[" + args + "]");
        } catch (Exception e) {
            return "";
        }
    }

    // 游戏中心 60 秒召回任务-领取奖励
    public static String externalBatchReceiveTaskPrize() {
        return RequestManager.requestString(
                "com.alipay.gamecenteruprod.biz.rpc.external.gamecenter.batchReceiveTaskPrize",
                "[{\"__git\":\"" + GAME60S_GIT + "\",\"deviceLevel\":\"high\",\"sceneId\":\"" + GAME60S_SCENE_ID + "\"," +
                        "\"source\":\"" + GAME60S_SOURCE + "\",\"unityDeviceLevel\":\"high\"}]");
    }

    // ================= 芝麻信用 Zmxy =================
    public static class Zmxy {
        private static final String VERSION = "2025-10-22";

        // 芝麻粒炼金
        public static class Alchemy {
            /**
             * 芝麻炼金/积分首页
             */
            public static String alchemyQueryHome() {
                return RequestManager.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.AlchemyRpcManager.queryHome",
                        "[{}]");
            }

            /**
             * 芝麻炼金-查询金豆累计（进入金豆页面时自动触发，页面会自动领取已累计金豆）
             * 响应 data: {"maxAccumulated":100,"pendingBeans":0,"status":"SPROUT"}
             */
            public static String queryGoldenBean() {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.AlchemyRpcManager.queryGoldenBean",
                        "[{}]");
            }

            /**
             * 芝麻炼金-进入金豆页面（服务端自动领取待领取金豆）
             * 与农场金豆夺宝同接口，仅 bizType/source 不同；响应结构与农场一致
             */
            public static String goldenBeanIndex() {
                return RequestManager.requestString(
                        "com.alipay.goldenbean.index",
                        "[{\"bizType\":\"ZHIMA\",\"darwinSceneList\":[\"indexLayoutTwo\",\"indexPreRequestCacheAB\",\"taskFlowHandGuide\"],\"source\":\"lianjin\",\"version\":\"20260901.01\"}]");
            }

            /**
             * 芝麻炼金-执行炼金
             */
            public static String alchemyExecute() {
                return RequestManager.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.AlchemyRpcManager.alchemy", "[{}]");
            }

            /**
             * 芝麻炼金-签到列表查询
             * @param sceneCode "zml" 对应芝麻粒福利签到, "alchemy" 对应芝麻炼金签到
             */
            public static String alchemyQueryCheckIn(String sceneCode) {
                return RequestManager.requestString("com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.CheckInTaskRpcManager.queryTaskLists",
                        "[{\"sceneCode\":\"" + sceneCode + "\",\"version\":\"" + VERSION + "\"}]");
            }

            /**
             * 芝麻炼金-查询时段任务 (午饭/晚饭)
             */
            public static String queryTimeLimitedTask() {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.TimeLimitedTaskRpcManager.queryTask",
                        "[{}]");
            }

            /**
             * 芝麻炼金-完成时段任务 (午饭/晚饭)
             */
            public static String completeTimeLimitedTask(String templateId) {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.TimeLimitedTaskRpcManager.completeTask",
                        "[{\"templateId\":\"" + templateId + "\"}]");
            }

            /**
             * 芝麻炼金-查询信用反馈
             */
            public static String queryCreditFeedback() {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmcustprod.biz.rpc.home.creditaccumulate.api.CreditAccumulateRpcManager.queryCreditFeedback",
                        "[{\"queryPotential\":false,\"size\":20,\"status\":\"UNCLAIMED\"}]");
            }

            /**
             * 芝麻炼金-收集信用反馈（一键领取）
             */
            public static String collectCreditFeedback() {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmcustprod.biz.rpc.home.creditaccumulate.api.CreditAccumulateRpcManager.collectCreditFeedback",
                        "[{\"collectAll\":true,\"status\":\"UNCLAIMED\"}]");
            }

            /**
             * 芝麻炼金-查询上次操作任务
             */
            public static String queryLastOperateTask() {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.creditaccumulate.CreditAccumulateStrategyRpcManager.queryLastOperateTask",
                        "[{\"version\":\"alchemy\"}]");
            }

            /**
             * 芝麻炼金-查询入口列表
             */
            public static String queryEntryList(String version) {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.AlchemyRpcManager.queryEntryList",
                        "[{\"version\":\"" + version + "\"}]");
            }

            /**
             * 芝麻炼金-签到任务完成
             * @param checkInDate yyyyMMdd格式日期
             * @param sceneCode "zml" 或 "alchemy"
             */
            public static String completeCheckInTask(String checkInDate, String sceneCode) {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.pointtask.CheckInTaskRpcManager.completeTask",
                        "[{\"checkInDate\":\"" + checkInDate + "\",\"sceneCode\":\"" + sceneCode + "\"}]");
            }

            /**
             * 芝麻炼金-查询任务列表V3
             */
            public static String queryListV3() {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.creditaccumulate.CreditAccumulateStrategyRpcManager.queryListV3",
                        "[{\"chInfo\":\"ch_zmxy_lianjin__chsub_zmsy_yinxiaoentrance\",\"deliverStatus\":\"\",\"deliveryTemplateId\":\"\",\"deviceLevel\":\"high\",\"searchSubscribeTask\":true,\"supportRewardLJCS\":true,\"unityDeviceLevel\":\"high\",\"version\":\"alchemy\"}]");
            }

            /**
             * 芝麻炼金-参加活动（领取任务）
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
             * 芝麻炼金-领取奖励
             */
            public static String claimAward() {
                return RequestManager.requestString(
                        "com.antgroup.zmxy.zmmemberop.biz.rpc.AlchemyRpcManager.claimAward",
                        "[{}]");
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
        }
    }
}