package fansirsqi.xposed.sesame.task.jingTanBlessing;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import de.robv.android.xposed.XposedHelpers;
import fansirsqi.xposed.sesame.model.ModelFields;
import fansirsqi.xposed.sesame.model.modelFieldExt.BooleanModelField;
import fansirsqi.xposed.sesame.entity.UserEntity;
import fansirsqi.xposed.sesame.hook.ApplicationHook;
import fansirsqi.xposed.sesame.hook.context.AppContext;
import fansirsqi.xposed.sesame.task.antForest.AntForestRpcCall;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.TimeUtil;
import fansirsqi.xposed.sesame.util.maps.UserMap;

/**
 * 鲸探祈福自动任务（会员模块子功能）。
 *
 * <p>四部分（均基于 antfans 抓包数据分析得出）：
 * <ol>
 *   <li><b>祈福任务</b>（开关 {@code jingTanBlessingTask}）：签到 + 任务列表 getInteractiveTasks
 *       分类处理（购买/授权/礼赠类默认不做；TRIGGER/JUMP 后台打开链接后 userTriggerTask；
 *       METHOD_CALL 按抓包分种类；可领奖状态领取奖励）+ 玩藏品/收气泡/好友交互/挂签。
 *       原 7 个子开关已合并到本开关统一处理。</li>
 *   <li><b>放生池</b>（开关 {@code jingTanBlessingPond}）：对自己的池塘喂鱼（blessFeedFish，
 *       按 feedFishInfo 的 commonFedNum/commonFeedLimit、farmFedNum/farmFeedLimit 与
 *       feedFishDetailDTOList 的 COMMON_FEED_FISH / FEED_FISH 剩余次数循环，每次善念+10）与放生
 *       （blessFreeFish，freeNum &lt; freeNumLimit 且未 bFull 时执行）。</li>
 *   <li><b>去拜访好友</b>（开关 {@code jingTanBlessingVisitFriend}）：好友榜分页取全部
 *       bBlessUser&amp;&amp;bBlessV2User&amp;&amp;!hasInteract 的好友（“去拜访”状态，日志显示昵称），
 *       逐个查 queryGuestInteractScene 与 queryGuestCottageOutside.pondInfo.interactionRule，完成
 *       「清扫」（blessGuestCottageClean，canClean 时每好友固定扫 5 次，不看操作返回的 goodwillIncr，
 *       仅 758743 当日上限停止后续好友）、
 *       「点水面」（blessGuestPlayArtifact，所有去拜访好友都点 playTimes=finishPlayTime=9 次，
 *       bSendMessage=false；抓包证明 playLeftNum=0 时服务端仍返回 10000 但善念+0，好友标记已祈福）、
 *       喂鱼（blessGuestFeedFish：canFeedFish &amp;&amp; feedFishLeftNum&gt;0 时，nftId 取
 *       pondInfo.friendGrowInfo.nftId，interactType=COMMON_FEED_FISH，善念+3）；
 *       跳过已祈福、邀请开通、送祝福等会发消息的动作。</li>
 *   <li><b>静心室</b>（开关 {@code jingTanBlessingMeditation}）：queryCottageRoom 取
 *       cottageMediationRoom.artifactList 法器（MUYU 敲一敲 / ROSARY 盘一盘），按
 *       queryBlessArtifactInfo.interactionRule 的 curGoodwill/goodwillLimit/curTimes/goodWillTimes
 *       计算到下一奖励档的次数后按 H5 抓包调 blessPlayArtifact(type=HEARTBEAT, playTimes=差值,
 *       goodwillScore=1) 得善念，再用 type=END_UP, playTimes=0 收尾；
 *       并按 cottageCenter.hasBurnIncense 与烧香时段调 blessBurnIncense 烧香（善念+3）。
 *       冥想方法未抓到包暂不执行。</li>
 * </ol>
 *
 * <p>写操作（喂鱼/玩藏品/好友互动/触发任务/领奖等）依赖 {@code jsonUa} 动态行为指纹（H5 UA SDK 混淆脚本生成），
 * 纯 Java 无法离线生成：优先用 抓包记录 捕获 H5 请求里的 jsonUa（24 小时内有效），
 * 没有捕获到时由 JingTanBlessingRpcCall 的隐藏 WebView 加载 rds.alipay.com 的 UA SDK 脚本读取
 * window.json_ua.toString() 生成并缓存（24 小时内有效）；都失败时写操作会被服务端 758304 拒绝。
 * 收集气泡 {@code collectGoodwillBubble}、好友喂鱼 {@code blessGuestFeedFish}、领奖 {@code getTaskReward}
 * 抓包实测不需要 jsonUa。
 * 不做当天标记限流：每轮检测任务列表/签到状态，有任务就完成，没有就跳过。
 *
 * <p>抓包分析：{@code 本地抓包记录}
 */
public class JingTanBlessing {

    private static final String TAG = "JingTanBlessing";

    // 祈福任务 / 静心室不做当天标记限流：每轮都检测任务列表，有任务就做，没有就跳过

    /** 「我的家园」数据就绪检测：手动点“我的家园”约需 6 秒加载完数据，这里轮询探测最多等 15 秒。 */
    /**
     * 首页加载完成后“我的家园”数据可能需要数秒才就绪；超时上限与检测间隔由 JingTanPondTask 维护。
     */

    /**
     * 去拜访好友：点水面次数从 queryGuestCottageOutside 的 pondInfo.interactionRule.finishPlayTime 读取
     * （抓包值 9），下面仅作字段缺失时的兜底默认值；点水面耗时按 9 次≈5714ms 折算（每次约 635ms）。
     */
    static final int DEFAULT_VISIT_PLAY_TIMES = JingTanFriendVisitTask.DEFAULT_VISIT_PLAY_TIMES;
    private static final int VISIT_PLAY_MS_PER_TIME = 635;
    static final boolean ENABLE_GUEST_PLAY_SUBMIT = JingTanFriendVisitTask.ENABLE_GUEST_PLAY_SUBMIT;
    /** 自己家园点水面（玩藏品 blessPlayArtifact）自动提交开关：已取消执行跳过。 */
    private static final boolean ENABLE_SELF_PLAY_ARTIFACT = false;

    /**
     * getTaskReward 对已领奖任务也会返回 bizStatusCode=10000（rewardStatus=HAS_RECEIVED + 旧的 receiveTime），
     * 只有 rewardList[].receiveTime 落在当前时间附近才视为本轮真正领到了奖励。
     */
    private static final long REWARD_FRESH_WINDOW_MS = 120000L;

    /** 本轮探测到的池塘 nftId（queryCottageOutside 返回的 growInfo.nftId）。 */
    private volatile String pondNftId = "";

    /** 已确认领过奖的 taskId 缓存（按天清理，避免每轮对同一批 COMPLETED 任务重复调 getTaskReward）。 */
    private final Set<String> claimedTaskIds = new HashSet<>();
    private volatile String claimedTaskDay = "";
    private volatile String claimedTaskUid = "";

    private final JingTanFriendVisitTask friendVisitTask = new JingTanFriendVisitTask();

    private final BooleanModelField enabled;

    // 祈福任务 / 放生池 / 去拜访好友 / 静心室开关
    private final BooleanModelField doBlessTask;
    private final BooleanModelField doPond;
    private final BooleanModelField doVisitFriend;
    //private final BooleanModelField doMeditation;

    public JingTanBlessing() {
        enabled = new BooleanModelField("jingTanBlessing", "鲸探祈福", false);
        doBlessTask = new BooleanModelField("jingTanBlessingTask", "鲸探祈福 | 祈福任务(签到/任务列表/收气泡/好友交互)", false);
        doPond = new BooleanModelField("jingTanBlessingPond", "鲸探祈福 | 放生池(喂鱼)", false);
        doVisitFriend = new BooleanModelField("jingTanBlessingVisitFriend", "鲸探祈福 | 去拜访好友(清扫)", false);
        //doMeditation = new BooleanModelField("jingTanBlessingMeditation", "鲸探祈福 | 静心室(敲一敲、盘一盘、烧香)", false);
    }

    /** 把配置项挂到会员模块配置页（由 AntMember 在「赚工分」之前调用，保证开关显示在其上方）。 */
    public void addFields(ModelFields modelFields) {
        modelFields.addField(enabled);
        modelFields.addField(doBlessTask);
        modelFields.addField(doPond);
        modelFields.addField(doVisitFriend);
        //modelFields.addField(doMeditation);
    }

    public BooleanModelField getEnabledField() {
        return enabled;
    }

    /** 注册子功能开关（供独立任务模块使用，避免重复主开关）。 */
    public void addSubFields(ModelFields modelFields) {
        modelFields.addField(doBlessTask);
        modelFields.addField(doPond);
        modelFields.addField(doVisitFriend);
    }

    /** 独立任务入口。 */
    public void runDirect() {
        try {
            runBlessingActivities();
        } catch (Throwable t) {
            Log.error(TAG, "run blessing err:");
            Log.printStackTrace(TAG, t);
        }
    }

    /** 鲸探祈福入口。 */
    public void run() {
        try {
            if (Boolean.TRUE.equals(enabled.getValue())) {
                runBlessingActivities();
            }
        } catch (Throwable t) {
            Log.error(TAG, "run blessing err:");
            Log.printStackTrace(TAG, t);
        }
    }

    // ==================== 鲸探祈福活动本体编排 ====================

    private void runBlessingActivities() {
        // 先查主页：验证调用通道 + 拿 uid/状态。失败则通道未就绪，整体跳过。
        String mainResp = JingTanBlessingRpcCall.queryBlessMainPage();
        if (mainResp == null || mainResp.isEmpty()) {
            Log.runtime("鲸探祈福🎏主页查询无响应（antfans 调用通道未就绪或网络异常），活动本体本轮跳过");
            return;
        }
        JSONObject main;
        try {
            main = new JSONObject(mainResp);
        } catch (Throwable t) {
            Log.runtime("鲸探祈福🎏主页响应解析失败");
            return;
        }
        if (!JingTanHelpers.isBizSuccess(main)) {
            Log.runtime("鲸探祈福🎏主页查询失败: " + main.optString("bizStatusMessage", mainResp));
            return;
        }
        // 未登录时主页接口同样返回 bizStatusCode=10000，但 hasLogin=false、totalGoodwill=0，必须校验 hasLogin。
        if (!main.optBoolean("hasLogin", false)) {
            Log.runtime("鲸探祈福🎏未登录（hasLogin=false），尝试重新授权登录");
            if (JingTanBlessingRpcCall.reloginJingTan()) {
                String retryResp = JingTanBlessingRpcCall.queryBlessMainPage();
                JSONObject retryMain = JingTanHelpers.parseObj(retryResp);
                if (JingTanHelpers.isBizSuccess(retryMain) && retryMain.optBoolean("hasLogin", false)) {
                    main = retryMain;
                    mainResp = retryResp;
                    Log.other("鲸探祈福🎏重新授权登录成功");
                }
            }
            if (!main.optBoolean("hasLogin", false)) {
                Log.runtime("鲸探祈福🎏未登录（hasLogin=false），登录授权未成功，本轮跳过");
                return;
            }
        }
        int totalGoodwill = main.optInt("totalGoodwill", -1);
        Log.runtime("鲸探祈福🎏通道就绪，总善念=" + totalGoodwill);

        // 新号首次进入需先选守护兽（NPC），否则家园新用户引导与后续状态不完整。
        JingTanUserProfileHelper.ensureNpcChosen();

        // 「我的家园」数据加载检测：手动点“我的家园”要 6 秒左右数据才加载完，
        // 轮询 queryCottageOutside 直到拿到池塘 nftId，再执行依赖家园数据的任务。
        pondNftId = JingTanPondTask.waitHomeReadyNftId();

        // 支付宝好友列表授权：queryCottageOutsideAsync.alipayFriendAuth=false 时自动补授权，
        // 否则好友榜/去拜访拿不到完整支付宝好友。
        JingTanFriendVisitTask.ensureAlipayFriendAuth();

        // 不用 Status 当天标记限流：祈福任务每轮查任务列表/签到状态，有任务就完成，没有就跳过。
        if (Boolean.TRUE.equals(doBlessTask.getValue())) {
            try {
                doBlessTask();
            } catch (Throwable t) {
                Log.error(TAG, "doBlessTask err:");
                Log.printStackTrace(TAG, t);
            }
        }
        if (Boolean.TRUE.equals(doPond.getValue())) {
            try {
                pondNftId = JingTanPondTask.doPond(pondNftId);
            } catch (Throwable t) {
                Log.error(TAG, "doPond err:");
                Log.printStackTrace(TAG, t);
            }
        }
        if (Boolean.TRUE.equals(doVisitFriend.getValue())) {
            try {
                friendVisitTask.doVisitFriend();
            } catch (Throwable t) {
                Log.error(TAG, "doVisitFriend err:");
                Log.printStackTrace(TAG, t);
            }
        }
        /*if (Boolean.TRUE.equals(doMeditation.getValue())) {
            try {
                doMeditation();
            } catch (Throwable t) {
                Log.error(TAG, "doMeditation err:");
                Log.printStackTrace(TAG, t);
            }
        }*/
    }



    // ---------- 祈福任务总入口 ----------

    /**
     * 祈福任务统一编排（原 7 个子开关合并）：
     * 签到 → 任务列表分类处理+领奖 → 收气泡 → 玩藏品 → 挂签。
     * 喂鱼/放生已拆到「放生池」开关（doPond），好友清扫/点水面已拆到「去拜访好友」开关（doVisitFriend）。
     * 各子步骤独立 try，互不影响。
     */
    private boolean doBlessTask() {
        boolean signOk = false;
        boolean taskOk = false;
        try {
            signOk = doSignIn();
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
        try {
            taskOk = processInteractiveTasks();
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
        try {
            doCollectBubble();
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
        // 玩藏品(blessPlayArtifact)在 12-28 中午前 record 日志中 29 次全部失败，按未实现先停用。
        try {
            JingTanRoomTask.doHangStick();
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
        // 以核心查询（签到状态 + 任务列表）都拿到正常响应作为本轮成功标准。
        boolean ok = signOk && taskOk;
        if (ok) {
            Log.runtime("鲸探祈福🎏祈福任务本轮处理完毕");
        } else {
            Log.runtime("鲸探祈福🎏祈福任务本轮未完整执行（签到状态=" + signOk + "，任务列表=" + taskOk + "）");
        }
        return ok;
    }

    // ---------- 签到 ----------

    /** @return 签到状态查询成功（含今日已签到/已发起签到）返回 true；查询失败返回 false。 */
    private boolean doSignIn() {
        // 先查签到状态
        String resp = JingTanBlessingRpcCall.queryCottageOutsideAsync();
        if (!JingTanHelpers.isBizSuccess(resp)) {
            Log.runtime("鲸探祈福🎏签到状态查询失败");
            return false;
        }
        try {
            JSONObject jo = new JSONObject(resp);
            JSONObject popup = jo.optJSONObject("blessSignInPopupDTO");
            boolean signed = popup != null && popup.optBoolean("bSigned", false);
            if (signed) {
                Log.runtime("鲸探祈福🎏今日已签到");
                return true;
            }
        } catch (Throwable ignored) {
        }
        // blessSignIn 抓包确认 data[0] 无业务入参，直接调；写操作需 jsonUa，未就绪时会失败。
        String r = JingTanBlessingRpcCall.blessSignIn();
        if (JingTanHelpers.isBizSuccess(r)) {
            Log.other("鲸探祈福🎏签到成功");
        } else {
            Log.runtime("鲸探祈福🎏签到失败（可能 jsonUa 未就绪）");
        }
        return true;
    }

    // ---------- 任务列表分类处理 ----------

    /**
     * 拉取 getInteractiveTasks，遍历 mainTaskList：
     * <ul>
     *   <li>可领奖状态（REWARDING/COMPLETED/FINISHED/REWARD）→ getTaskReward</li>
     *   <li>购买类（PURCHASE_NFT / trade_commodity / anchor=gift）→ 不做</li>
     *   <li>需授权 / 礼赠（SUBSCRIBE_* / GIFT_GIVING_TASK）→ 不做</li>
     *   <li>INIT 未接受 → acceptTask(taskDepId) 后下轮再处理</li>
     *   <li>TRIGGER / JUMP 非购买 → 后台直接 userTriggerTask（不开前台页面，避免弹会员/游戏中心等页面）</li>
     *   <li>METHOD_CALL → 按 actionValue 分种类（见 handleMethodCallTask）</li>
     *   <li>CLOSE（ARTIFACT_GOODWILL）→ 由基线喂鱼/玩藏品推进，此处跳过</li>
     * </ul>
     */
    private boolean processInteractiveTasks() {
        String resp = JingTanBlessingRpcCall.getInteractiveTasks();
        if (!JingTanHelpers.isBizSuccess(resp)) {
            Log.runtime("鲸探祈福🎏任务列表查询失败");
            return false;
        }
        int rewarded = 0, triggered = 0, skipped = 0, alreadyClaimed = 0;
        boolean guideActionDone = false;
        try {
            // 按天且按账号清理已领奖 taskId 缓存（跨天或切号时重新检测）
            String today = TimeUtil.getDateStr();
            String currentUid = UserMap.currentUid == null ? "" : UserMap.currentUid;
            if (!today.equals(claimedTaskDay) || !currentUid.equals(claimedTaskUid)) {
                claimedTaskDay = today;
                claimedTaskUid = currentUid;
                claimedTaskIds.clear();
            }
            JSONObject jo = new JSONObject(resp);
            JSONArray list = jo.optJSONArray("mainTaskList");
            if (list == null || list.length() == 0) {
                Log.runtime("鲸探祈福🎏任务列表为空");
                return true;
            }
            for (int i = 0; i < list.length(); i++) {
                if (Thread.currentThread().isInterrupted()) {
                    Log.runtime("鲸探祈福🎏任务已中断，停止后续任务处理");
                    break;
                }
                JSONObject task = list.optJSONObject(i);
                if (task == null) {
                    continue;
                }
                String title = task.optString("title", "");
                String taskType = task.optString("taskType", "");
                String actionType = task.optString("actionType", "");
                String actionValue = task.optString("actionValue", "");
                String status = task.optString("status", "");
                boolean bAccept = task.optBoolean("bAccept", false);
                String taskId = task.optString("taskId", "");
                String taskDepId = task.optString("taskDepId", "");
                Log.debug("鲸探祈福🎏任务[" + title + "] type=" + taskType + " act=" + actionType
                        + " status=" + status + " accept=" + bAccept + " val=" + JingTanHelpers.clipValue(actionValue));

                // 1) 可领奖 → 领奖（必须在任何跳过规则之前：已完成的大爱日历/祈福广场任务也要能领）
                // 注意：任务完成后 status 会一直是 COMPLETED（H5 领完奖也不会变），
                // 对已领奖任务再次调 getTaskReward 服务端仍返回 10000 + rewardStatus=HAS_RECEIVED + 旧 receiveTime。
                // 因此用 receiveTime 是否接近当前时间判断本轮是否真正领到奖，并把已领 taskId 记入当天缓存，
                // 后续轮次不再重复请求/打印“领取奖励”。
                if (JingTanHelpers.canReward(status)) {
                    if (!taskId.isEmpty()) {
                        int res = claimTaskReward(title, taskId);
                        if (res == 1) {
                            rewarded++;
                        } else if (res == 0) {
                            alreadyClaimed++;
                        }
                        TimeUtil.sleep(600);
                    }
                    continue;
                }

                // 2) 每日引导任务：按 2026-12-29 抓包用真实查询/互动触发完成
                if ("VISIT_MY_COTTAGE_ROOM".equals(taskType)) {
                    if ("INIT".equals(status) && !bAccept && !taskDepId.isEmpty()) {
                        JingTanBlessingRpcCall.acceptTask(taskDepId);
                        Log.other("鲸探祈福🎏接受任务[" + title + "]");
                        TimeUtil.sleep(400);
                    }
                    if (doGuideCottageRoom()) {
                        guideActionDone = true;
                    }
                    continue;
                }
                if ("VISIT_BLESS_CALENDAR".equals(taskType)) {
                    if ("INIT".equals(status) && !bAccept && !taskDepId.isEmpty()) {
                        JingTanBlessingRpcCall.acceptTask(taskDepId);
                        Log.other("鲸探祈福🎏接受任务[" + title + "]");
                        TimeUtil.sleep(400);
                    }
                    if (doGuideCalendar()) {
                        guideActionDone = true;
                    }
                    continue;
                }
                // 访问祈福广场：2026-12-30 手动抓包确认，对 INIT/未接取任务直接调 queryBlessDojo
                // 即可让服务端把任务置为已接取+REWARDING（无需 acceptTask），随后刷新任务列表领奖。
                if ("VISIT_BLESS_DOJO".equals(taskType)) {
                    if (doGuideDojo()) {
                        guideActionDone = true;
                    }
                    continue;
                }
                // 走出山门拜访：2026-12-30 手动抓包确认流程
                // queryRecommendStranger 取陌生人 → queryGuestInteractScene(userId/friendUid/type=1)
                // → 按 interactScene 进陌生人小屋/池塘互动（点水面/清扫），按 metrics-completingMetrics 补次数。
                if ("VISIT_STRANGER_COTTAGE".equals(taskType) || "openStranger".equals(actionValue)) {
                    if ("INIT".equals(status) && !bAccept && !taskDepId.isEmpty()) {
                        JingTanBlessingRpcCall.acceptTask(taskDepId);
                        Log.other("鲸探祈福🎏接受任务[" + title + "]");
                        TimeUtil.sleep(400);
                    }
                    int need = task.optInt("metrics", 1) - task.optInt("completingMetrics", 0);
                    if (need <= 0) {
                        need = 1;
                    }
                    if (doVisitStranger(need)) {
                        guideActionDone = true;
                    }
                    continue;
                }
                // 3) 购买类 → 不做
                if (JingTanHelpers.isPurchaseTask(taskType, actionValue)) {
                    skipped++;
                    continue;
                }
                // 3) 需授权 / 礼赠 → 不做
                if (JingTanHelpers.isAuthOrGiftTask(taskType)) {
                    skipped++;
                    continue;
                }
                // 4) 未接受 → 先接受（下一轮再处理）
                if ("INIT".equals(status) && !bAccept && !taskDepId.isEmpty()) {
                    JingTanBlessingRpcCall.acceptTask(taskDepId);
                    Log.other("鲸探祈福🎏接受任务[" + title + "]");
                    TimeUtil.sleep(500);
                    continue;
                }
                // 5) 已完成但不可领 / 处理中 → 跳过
                if ("COMPLETED".equals(status) || "REWARDING".equals(status)) {
                    continue;
                }
                // 6) TRIGGER / JUMP 非购买 → 后台直接调 userTriggerTask（不打开前台页面，避免弹会员/游戏中心等页面）
                if ("TRIGGER".equals(actionType) || "JUMP".equals(actionType)) {
                    if (!taskId.isEmpty()) {
                        String tr = JingTanBlessingRpcCall.userTriggerTask(taskId, System.currentTimeMillis());
                        if (JingTanHelpers.isBizSuccess(tr)) {
                            triggered++;
                            Log.other("鲸探祈福🎏触发任务[" + title + "]");
                            // 对齐 H5：userTriggerTask 成功后立即 getTaskReward 领奖（如逛一逛类任务）
                            int res = claimTaskReward(title, taskId);
                            if (res == 1) {
                                rewarded++;
                            } else if (res == 0) {
                                alreadyClaimed++;
                            }
                            TimeUtil.sleep(600);
                        } else {
                            Log.debug("鲸探祈福🎏触发任务[" + title + "]失败: " + JingTanHelpers.clipValue(tr));
                        }
                    }
                    TimeUtil.sleep(800);
                    continue;
                }
                // 7) METHOD_CALL → 按 actionValue 分种类
                if ("METHOD_CALL".equals(actionType)) {
                    handleMethodCallTask(task, taskType, actionValue);
                    continue;
                }
                // 8) CLOSE（ARTIFACT_GOODWILL，actionValue 空）→ 基线喂鱼/玩藏品推进
            }
            // 引导任务动作完成后服务端状态变为 REWARDING，立即再拉一次任务列表把奖励领掉
            if (guideActionDone) {
                String resp2 = JingTanBlessingRpcCall.getInteractiveTasks();
                JSONObject jo2 = JingTanHelpers.parseObj(resp2);
                JSONArray list2 = jo2 != null ? jo2.optJSONArray("mainTaskList") : null;
                if (JingTanHelpers.isBizSuccess(jo2) && list2 != null) {
                    for (int i = 0; i < list2.length(); i++) {
                        JSONObject task2 = list2.optJSONObject(i);
                        if (task2 == null) {
                            continue;
                        }
                        String status2 = task2.optString("status", "");
                        String taskId2 = task2.optString("taskId", "");
                        if (JingTanHelpers.canReward(status2) && !taskId2.isEmpty()) {
                            String title2 = task2.optString("title", "");
                            int res = claimTaskReward(title2, taskId2);
                            if (res == 1) {
                                rewarded++;
                            } else if (res == 0) {
                                alreadyClaimed++;
                            }
                            TimeUtil.sleep(600);
                        }
                    }
                } else {
                    Log.debug("鲸探祈福🎏引导任务完成后刷新任务列表失败: " + JingTanHelpers.clipValue(resp2));
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
        Log.runtime("鲸探祈福🎏任务列表处理：领奖" + rewarded + "项，此前已领" + alreadyClaimed + "项，触发" + triggered + "项，跳过(购买/授权)" + skipped + "项");
        return true;
    }

    /**
     * 调 getTaskReward 并判断是否本轮真正领到奖励：
     * 返回 1=本轮新领取，0=此前已领取（服务端幂等返回 10000 + HAS_RECEIVED + 旧 receiveTime），-1=请求失败。
     * 服务端对已领奖任务不会改变 status（一直 COMPLETED），也不会在列表里给出领奖标记，
     * 所以这里用 rewardList[].receiveTime 是否接近当前时间区分新领/已领，并把已确认领过的 taskId
     * 记入 claimedTaskIds（按天清理），后续轮次不再重复请求、不再重复打印“领取奖励”。
     */
    private int claimTaskReward(String title, String taskId) {
        if (taskId == null || taskId.isEmpty()) {
            return -1;
        }
        if (claimedTaskIds.contains(taskId)) {
            Log.debug("鲸探祈福🎏任务[" + title + "]奖励今日已领取，跳过");
            return 0;
        }
        String rr = JingTanBlessingRpcCall.getTaskReward(taskId);
        JSONObject rj = JingTanHelpers.parseObj(rr);
        if (rj == null || !JingTanHelpers.isBizSuccess(rj)) {
            Log.debug("鲸探祈福🎏领取奖励[" + title + "]失败: " + JingTanHelpers.clipValue(rr));
            return -1;
        }
        long latestReceiveTime = 0;
        JSONArray rewards = rj.optJSONArray("rewardList");
        if (rewards != null) {
            for (int r = 0; r < rewards.length(); r++) {
                JSONObject rw = rewards.optJSONObject(r);
                if (rw != null) {
                    latestReceiveTime = Math.max(latestReceiveTime, rw.optLong("receiveTime", 0));
                }
            }
        }
        if (latestReceiveTime <= 0) {
            Log.debug("鲸探祈福🎏领取奖励[" + title + "]未返回有效 receiveTime，下轮重试");
            return -1;
        }
        claimedTaskIds.add(taskId);
        boolean newlyClaimed = Math.abs(System.currentTimeMillis() - latestReceiveTime) <= REWARD_FRESH_WINDOW_MS;
        if (newlyClaimed) {
            Log.other("鲸探祈福🎏领取奖励[" + title + "]");
            return 1;
        }
        Log.debug("鲸探祈福🎏任务[" + title + "]奖励此前已领取(receiveTime=" + latestReceiveTime + ")，跳过");
        return 0;
    }





    /**
     * METHOD_CALL 类按 actionValue / taskType 分种类完成（入参已确认的直接调，未确认的 TODO 跳过）：
     * <ul>
     *   <li>openFriendList?scene=roomClean / GUEST_CLEAN_COTTAGE → 由「去拜访好友」doVisitFriend 推进</li>
     *   <li>openFriendList?scene=pondFree / GUEST_FREE_FISH → blessFreeFish 入参未确认 TODO</li>
     *   <li>openFriendList?scene=pondFeed / GUEST_FEED_FISH → blessGuestFeedFish 入参未确认 TODO</li>
     *   <li>openStranger / VISIT_STRANGER_COTTAGE → 拜访方法未抓到 TODO</li>
     * </ul>
     */
    private void handleMethodCallTask(JSONObject task, String taskType, String actionValue) {
        String title = task.optString("title", "");
        if (actionValue == null) {
            actionValue = "";
        }
        if (actionValue.startsWith("openFriendList?scene=roomClean")
                || "GUEST_CLEAN_COTTAGE".equals(taskType)) {
            // 由「去拜访好友」doVisitFriend 推进
            Log.debug("鲸探祈福🎏[" + title + "]交由去拜访好友处理(清扫小屋)");
            return;
        }
        if (actionValue.startsWith("openFriendList?scene=pondFree")
                || "GUEST_FREE_FISH".equals(taskType)) {
            // TODO blessFreeFish 入参待补抓包
            Log.debug("鲸探祈福🎏[" + title + "]放生方法(blessFreeFish)入参未确认，跳过");
            return;
        }
        if (actionValue.startsWith("openFriendList?scene=pondFeed")
                || "GUEST_FEED_FISH".equals(taskType)) {
            // TODO blessGuestFeedFish 入参待补抓包
            Log.debug("鲸探祈福🎏[" + title + "]喂好友鱼方法(blessGuestFeedFish)入参未确认，跳过");
            return;
        }
        if ("openStranger".equals(actionValue) || "VISIT_STRANGER_COTTAGE".equals(taskType)) {
            // 由 processInteractiveTasks 的陌生人拜访流程处理
            Log.debug("鲸探祈福🎏[" + title + "]交由陌生人拜访流程处理");
            return;
        }
        Log.debug("鲸探祈福🎏[" + title + "]METHOD_CALL 未匹配处理规则，跳过(type=" + taskType + ")");
    }

    /** 引导任务「去小筑室内逛一逛」：抓包进入小筑时页面调用 queryCottageRoom()。 */
    private boolean doGuideCottageRoom() {
        String r = JingTanBlessingRpcCall.queryCottageRoom();
        if (JingTanHelpers.isBizSuccess(r)) {
            Log.runtime("鲸探祈福🏠引导任务[去小筑室内逛一逛]已进入小筑");
            return true;
        }
        Log.runtime("鲸探祈福🏠引导任务[去小筑室内逛一逛]失败: " + JingTanHelpers.clipValue(r));
        return false;
    }

    /**
     * 引导任务「看一看大爱日历」：抓包进入日历页调用 queryBlessCalendarMainPage(querySource="courtyard")，
     * 并根据页面状态参与未祈福主题（participateBlessSubject）、打开当日许愿（openCalendarDailyWish）。
     */
    private boolean doGuideCalendar() {
        String r = JingTanBlessingRpcCall.queryBlessCalendarMainPage("courtyard");
        JSONObject jo = JingTanHelpers.parseObj(r);
        if (!JingTanHelpers.isBizSuccess(jo)) {
            Log.runtime("鲸探祈福🌙引导任务[看一看大爱日历]查询失败: " + JingTanHelpers.clipValue(r));
            return false;
        }
        int joined = 0;
        try {
            JSONObject selected = jo.optJSONObject("selectedDay");
            JSONObject wish = selected != null ? selected.optJSONObject("dailyWish") : null;
            if (wish != null && !wish.optBoolean("bOpen", false)) {
                String wr = JingTanBlessingRpcCall.openCalendarDailyWish("calendar");
                if (JingTanHelpers.isBizSuccess(wr)) {
                    Log.other("鲸探祈福🌙大爱日历每日许愿成功");
                } else {
                    Log.debug("鲸探祈福🌙大爱日历每日许愿失败: " + JingTanHelpers.clipValue(wr));
                }
                TimeUtil.sleep(500);
            }
            JSONArray subjects = jo.optJSONArray("blessSubjectList");
            if (subjects != null) {
                for (int i = 0; i < subjects.length(); i++) {
                    JSONObject sub = subjects.optJSONObject(i);
                    if (sub == null || sub.optBoolean("blessed", false)) {
                        continue;
                    }
                    String subjectId = sub.optString("subjectId", "");
                    if (subjectId.isEmpty()) {
                        continue;
                    }
                    String sr = JingTanBlessingRpcCall.participateBlessSubject(subjectId);
                    if (JingTanHelpers.isBizSuccess(sr)) {
                        joined++;
                    } else {
                        Log.debug("鲸探祈福🌙参与祈福主题失败[" + subjectId + "]: " + JingTanHelpers.clipValue(sr));
                    }
                    TimeUtil.sleep(500);
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
        Log.runtime("鲸探祈福🌙引导任务[看一看大爱日历]已进入日历页"
                + (joined > 0 ? "，参与祈福主题" + joined + "个" : ""));
        return true;
    }

    /**
     * 引导任务「访问祈福广场」：2026-12-30 手动抓包确认，打开祈福广场页面会调用 queryBlessDojo()，
     * 服务端随后把 VISIT_BLESS_DOJO（INIT 未接取）自动置为已接取+REWARDING，再刷新任务列表即可领奖。
     */
    private boolean doGuideDojo() {
        String r = JingTanBlessingRpcCall.queryBlessDojo();
        if (JingTanHelpers.isBizSuccess(r)) {
            Log.runtime("鲸探祈福🏯引导任务[访问祈福广场]已完成访问");
            return true;
        }
        Log.runtime("鲸探祈福🏯引导任务[访问祈福广场]失败: " + JingTanHelpers.clipValue(r));
        return false;
    }

    /**
     * 引导任务「走出山门拜访」：2026-12-30 手动抓包确认流程：
     * 1) queryRecommendStranger() 取一个陌生人 strangerUid（多次调用会返回不同陌生人）；
     * 2) queryStrangerInteractScene(strangerUid)（请求带 userId=自己 uid、friendUid、type="1"），
     *    响应 guestInteractScene.interactScene 为 strangerPondClick / strangerCleanRoom，
     *    并返回 canStrangerPlay / canStrangerCottageClean；
     * 3) strangerPondClick：queryGuestCottageOutside → 点水面 blessGuestPlayArtifact(playTimes=9, 头像/昵称空)
     *    → queryGuestCottageRoom → 清扫 blessGuestCottageClean；
     *    strangerCleanRoom：queryGuestCottageRoom → blessGuestCottageClean。
     * 每次成功互动一位陌生人任务进度 +1（completingMetrics），按 metrics-completingMetrics 循环补齐。
     */
    private boolean doVisitStranger(int need) {
        if (need <= 0) {
            return false;
        }
        int done = 0;
        Set<String> used = new HashSet<>();
        int maxAttempts = Math.min(need + 2, 4);
        for (int attempt = 0; attempt < maxAttempts && done < need; attempt++) {
            String recResp = JingTanBlessingRpcCall.queryRecommendStranger();
            JSONObject recObj = JingTanHelpers.parseObj(recResp);
            if (!JingTanHelpers.isBizSuccess(recObj)) {
                Log.debug("鲸探祈福⛩️陌生人推荐查询失败: " + JingTanHelpers.clipValue(recResp));
                break;
            }
            String strangerUid = recObj.optString("strangerUid", "");
            if (strangerUid.isEmpty() || !used.add(strangerUid)) {
                Log.debug("鲸探祈福⛩️陌生人推荐为空或重复(" + strangerUid + ")，跳过");
                continue;
            }
            String sceneResp = JingTanBlessingRpcCall.queryStrangerInteractScene(strangerUid);
            JSONObject sceneObj = JingTanHelpers.parseObj(sceneResp);
            if (!JingTanHelpers.isBizSuccess(sceneObj)) {
                Log.debug("鲸探祈福⛩️陌生人[" + strangerUid + "]场景查询失败: " + JingTanHelpers.clipValue(sceneResp));
                continue;
            }
            JSONObject scene = sceneObj.optJSONObject("guestInteractScene");
            String interactScene = scene != null ? scene.optString("interactScene", "") : "";
            boolean canPlay = scene != null && scene.optBoolean("canStrangerPlay", false);
            boolean canClean = scene != null && scene.optBoolean("canStrangerCottageClean", false);
            boolean pondClick = interactScene.contains("PondClick");
            boolean cleanRoom = interactScene.contains("CleanRoom");
            int goodwill = 0;
            boolean acted = false;
            if (pondClick && ENABLE_GUEST_PLAY_SUBMIT) {
                String outsideResp = JingTanBlessingRpcCall.queryGuestCottageOutside(strangerUid);
                if (!JingTanHelpers.isBizSuccess(outsideResp)) {
                    Log.debug("鲸探祈福⛩️陌生人[" + strangerUid + "]家园查询失败: " + JingTanHelpers.clipValue(outsideResp));
                    continue;
                }
                if (canPlay) {
                    int playMs = Math.max(2800, DEFAULT_VISIT_PLAY_TIMES
                            * (350 + (int) (Math.random() * 1300)));
                    int seq = new java.util.Random().nextInt();
                    String pr = JingTanBlessingRpcCall.blessGuestPlayArtifact(
                            strangerUid, DEFAULT_VISIT_PLAY_TIMES, playMs, seq, "");
                    JSONObject pj = JingTanHelpers.parseObj(pr);
                    if (JingTanHelpers.isBizSuccess(pj)) {
                        int incr = pj.optInt("goodwillIncr", 0);
                        goodwill += incr;
                        acted = true;
                        Log.other("鲸探祈福⛩️拜访陌生人[" + strangerUid + "]点水面成功，善念+" + incr);
                    } else {
                        int code = pj != null ? pj.optInt("bizStatusCode", 0) : 0;
                        Log.debug("鲸探祈福⛩️陌生人[" + strangerUid + "]点水面失败 code=" + code
                                + " " + JingTanHelpers.clipValue(pr));
                    }
                    TimeUtil.sleep(800);
                }
            } else if (pondClick && canPlay) {
                Log.debug("鲸探祈福⛩️陌生人[" + strangerUid + "]点水面已取消执行，跳过");
            }
            if (canClean && (pondClick || cleanRoom || interactScene.isEmpty())) {
                String roomResp = JingTanBlessingRpcCall.queryGuestCottageRoom(strangerUid);
                if (JingTanHelpers.isBizSuccess(roomResp)) {
                    String cr = JingTanBlessingRpcCall.blessGuestCottageClean(strangerUid);
                    JSONObject cj = JingTanHelpers.parseObj(cr);
                    if (JingTanHelpers.isBizSuccess(cj)) {
                        int incr = cj.optInt("goodwillIncr", 0);
                        goodwill += incr;
                        acted = true;
                        Log.other("鲸探祈福⛩️拜访陌生人[" + strangerUid + "]清扫成功，善念+" + incr);
                    } else {
                        Log.debug("鲸探祈福⛩️陌生人[" + strangerUid + "]清扫失败: " + JingTanHelpers.clipValue(cr));
                    }
                    TimeUtil.sleep(800);
                } else {
                    Log.debug("鲸探祈福⛩️陌生人[" + strangerUid + "]小屋查询失败: " + JingTanHelpers.clipValue(roomResp));
                }
            }
            if (acted) {
                done++;
                Log.debug("鲸探祈福⛩️陌生人拜访进度 " + done + "/" + need + "，善念+" + goodwill);
            }
        }
        if (done == 0) {
            Log.runtime("鲸探祈福⛩️引导任务[走出山门拜访]未完成（未成功拜访陌生人）");
            return false;
        }
        return true;
    }

    // ---------- 收善意气泡 ----------

    /**
     * 收集善意气泡：抓包确认可收集气泡不在 queryTaskBubble（那是任务气泡 taskBubbleList），
     * 而在 queryCottageOutsideAsync 响应的 goodwillBubble.goodwillBubbleBlockInfo 里，
     * 五个列表 blessGiftBubbleList/charityBubbleList/nftGiftTransferBubbleList/
     * publicDonateBubbleList/socialBubbleList，元素含 bubbleId/goodwill/title。
     * collectGoodwillBubble 入参 bubbleIdList，H5 请求不带 jsonUa。
     */
    private void doCollectBubble() {
        String resp = JingTanBlessingRpcCall.queryCottageOutsideAsync();
        if (!JingTanHelpers.isBizSuccess(resp)) {
            Log.runtime("鲸探祈福🫧气泡查询失败: " + JingTanHelpers.clipValue(resp));
            return;
        }
        try {
            JSONObject jo = JingTanHelpers.parseObj(resp);
            JSONObject gb = jo != null ? jo.optJSONObject("goodwillBubble") : null;
            JSONObject block = gb != null ? gb.optJSONObject("goodwillBubbleBlockInfo") : null;
            if (block == null) {
                Log.runtime("鲸探祈福🫧暂无可收集善意气泡");
                return;
            }
            List<String> ids = new ArrayList<>();
            List<Integer> goodwills = new ArrayList<>();
            Iterator<String> keys = block.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                JSONArray arr = block.optJSONArray(key);
                if (arr == null) {
                    continue;
                }
                for (int i = 0; i < arr.length(); i++) {
                    Object b = arr.opt(i);
                    String id = "";
                    int goodwill = 0;
                    if (b instanceof JSONObject) {
                        JSONObject bo = (JSONObject) b;
                        id = bo.optString("bubbleId", "");
                        goodwill = bo.optInt("goodwill", 0);
                    } else if (b != null) {
                        id = String.valueOf(b);
                    }
                    if (!id.isEmpty() && !ids.contains(id)) {
                        ids.add(id);
                        goodwills.add(goodwill);
                    }
                }
            }
            if (ids.isEmpty()) {
                Log.runtime("鲸探祈福🫧暂无可收集善意气泡");
                return;
            }
            int collected = 0;
            int collectedGoodwill = 0;
            // H5 抓包（12-27 17:08、12-28 19:42）每次只提交 3 个 bubbleId；一次提交全部 12 个实测 10001 信息非法
            final int bubbleBatchSize = 3;
            for (int start = 0; start < ids.size(); start += bubbleBatchSize) {
                if (Thread.currentThread().isInterrupted()) {
                    break;
                }
                JSONArray batch = new JSONArray();
                int batchGoodwill = 0;
                for (int i = start; i < ids.size() && i < start + bubbleBatchSize; i++) {
                    batch.put(ids.get(i));
                    batchGoodwill += goodwills.get(i);
                }
                String r = JingTanBlessingRpcCall.collectGoodwillBubble(batch);
                if (JingTanHelpers.isBizSuccess(r)) {
                    collected += batch.length();
                    collectedGoodwill += batchGoodwill;
                } else {
                    Log.runtime("鲸探祈福🫧收集气泡失败: " + JingTanHelpers.clipValue(r));
                    break;
                }
                TimeUtil.sleep(500);
            }
            if (collected > 0) {
                Log.other("鲸探祈福🫧收集善意气泡" + collected + "个，善念+" + collectedGoodwill);
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
    }

    // ---------- 放生池（已抽离至 JingTanPondTask） ----------

    /** 取池塘 nftId：优先用本轮就绪检测缓存，没有则探测一次。 */
    private String queryPondNftId() {
        if (pondNftId != null && !pondNftId.isEmpty()) {
            return pondNftId;
        }
        pondNftId = JingTanPondTask.waitHomeReadyNftId();
        return pondNftId;
    }

    // ---------- 玩藏品 ----------

    private void doPlayArtifact() {
        if (!ENABLE_SELF_PLAY_ARTIFACT) {
            Log.debug("鲸探祈福🎏自己家园点水面(玩藏品)已取消执行，跳过");
            return;
        }
        List<String> nftIds = queryArtifactNftIds();
        if (nftIds.isEmpty()) {
            Log.runtime("鲸探祈福🎏未获取到藏品列表，跳过玩藏品");
            return;
        }
        int ok = 0;
        for (String nftId : nftIds) {
            // 模拟一次玩法：type=END_UP，随机 sequence，耗时随机
            int seq = (int) (Math.random() * Integer.MAX_VALUE);
            int playMs = 5000 + (int) (Math.random() * 10000);
            String r = JingTanBlessingRpcCall.blessPlayArtifact(nftId, 0, 0, playMs, "END_UP", seq);
            if (JingTanHelpers.isBizSuccess(r)) {
                ok++;
                Log.other("鲸探祈福🎏玩藏品成功[" + nftId + "]");
            }
            TimeUtil.sleep(1000);
        }
        if (ok > 0) {
            Log.other("鲸探祈福🎏玩藏品完成，成功" + ok + "/" + nftIds.size());
        } else {
            Log.runtime("鲸探祈福🎏玩藏品全部失败（可能 jsonUa 未就绪）");
        }
    }

    /** 取藏品 nftId 列表：优先 queryBlessArtifactInfo(池塘 nftId)，兜底用池塘 nftId。 */
    private List<String> queryArtifactNftIds() {
        List<String> ids = new ArrayList<>();
        String pond = queryPondNftId();
        try {
            String resp = pond.isEmpty() ? null : JingTanBlessingRpcCall.queryBlessArtifactInfo(pond);
            if (JingTanHelpers.isBizSuccess(resp)) {
                JSONObject jo = new JSONObject(resp);
                // 藏品列表字段名待运行时确认，尝试常见字段
                JSONArray arr = JingTanHelpers.firstArray(jo, "artifactList", "list", "nftList", "items");
                if (arr != null) {
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject it = arr.optJSONObject(i);
                        if (it != null) {
                            String id = it.optString("nftId", "");
                            if (!id.isEmpty() && !ids.contains(id)) {
                                ids.add(id);
                            }
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
        if (ids.isEmpty() && pond != null && !pond.isEmpty()) {
            ids.add(pond);
        }
        return ids;
    }


    /**
     * 新号首次进入祈福需先选择守护兽（NPC）：
     * queryCottageOutside 的 newUserBlock.hasChooseNpc=false 时，
     * 使用服务端下发的 newUserBlock.npcConfig 第一项（npcType/npcName 均不写死）调 chooseNpcActor，
     * 成功后该标记变 true。
     */
    // ---------- 选角与账号性别读取（已抽离至 JingTanUserProfileHelper） ----------




    // ---------- 好友授权与去拜访好友（已抽离至 JingTanFriendVisitTask） ----------

    // ---------- 挂签与静心室（已抽离至 JingTanRoomTask） ----------

}
