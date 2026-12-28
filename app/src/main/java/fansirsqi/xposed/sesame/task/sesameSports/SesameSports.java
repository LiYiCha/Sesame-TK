package fansirsqi.xposed.sesame.task.sesameSports;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import fansirsqi.xposed.sesame.hook.MtopSender;
import fansirsqi.xposed.sesame.hook.SesameDogAuth;
import fansirsqi.xposed.sesame.model.ModelFields;
import fansirsqi.xposed.sesame.model.ModelGroup;
import fansirsqi.xposed.sesame.model.modelFieldExt.BooleanModelField;
import fansirsqi.xposed.sesame.model.modelFieldExt.IntegerModelField;
import fansirsqi.xposed.sesame.task.ModelTask;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.StringUtil;
import fansirsqi.xposed.sesame.util.TimeUtil;

/**
 * 体育游乐记(alisports「dog」活动)自动任务。
 *
 * <p>与芝麻粒游乐记的关键差异: 接口前缀是 mtop.alisports.play.dog.common.*;
 * 前进消耗体力(singleConsumePoints=2000), 体力由活动任务中心的任务发放;
 * 跑前先 refreshPoints 刷新/结算并盘点任务中心领体力; 前置判断 obtainPlayState,
 * 只有 PLAYING 才前进。
 *
 * <p>由 ModelTask 任务线程调用, 内部均为阻塞式 MTOP 调用。
 */
public class SesameSports extends ModelTask {

    private static final String TAG = SesameSports.class.getSimpleName();

    /** 单轮前进次数的默认保护上限(每 1.2~2.6s 一次请求)。 */
    private static final int DEFAULT_FORWARD_LIMIT = 200;
    /** 保护上限的硬顶, 避免误填导致长时间连续请求 */
    private static final int HARD_FORWARD_LIMIT = 2000;
    private static final int MAX_RECORDS_PER_ROUND = 20;
    /** 每前进 N 次拉一次 index, 校准体力余额并判断该城市是否走完(省请求) */
    private static final int CALIBRATE_EVERY = 5;
    private static final long SWITCH_INTERVAL_MS = 800L;
    /** 前进之间的随机间隔, 放慢避免风控 */
    private static final long FORWARD_INTERVAL_MIN_MS = 1200L;
    private static final long FORWARD_INTERVAL_MAX_MS = 2600L;

    /** 跑前先刷新/领取体力(先领体力再跑) */
    private BooleanModelField autoSupplyPoints;
    /** 自动完成任务中心任务及天天开蚌/天天挖矿等小玩法(纯接口静默执行) */
    private BooleanModelField autoDoTasks;
    /** 自动领取任务中心里已完成但未领取的任务奖励(体力/卡币) */
    private BooleanModelField autoClaimTaskReward;
    /** 单轮最多自动完成几个任务 */
    private IntegerModelField maxTaskPerRun;
    /** 体力还有时自动切换到其他城市记录继续跑 */
    private BooleanModelField autoSwitchRecord;
    /** 单轮前进次数上限保护 */
    private IntegerModelField maxForwardPerRun;

    @Override
    public String getName() {
        return "体育游乐记";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.OTHER;
    }

    @Override
    public String getIcon() {
        return "SesameSports.png";
    }

    public SesameSports() {
        autoSupplyPoints = new BooleanModelField("autoSupplyPoints", "跑前先领体力(刷新结算)", true);
        autoDoTasks = new BooleanModelField("autoDoTasks", "自动完成任务与小玩法(后台静默)", true);
        autoClaimTaskReward = new BooleanModelField("autoClaimTaskReward",
                "自动领取任务奖励(体力/卡币)", true);
        maxTaskPerRun = new IntegerModelField("maxTaskPerRun", "单轮最多完成任务数(保护)", 30, 1, 40);
        autoSwitchRecord = new BooleanModelField("autoSwitchRecord", "体力富余时自动换城市继续跑", true);
        maxForwardPerRun = new IntegerModelField("maxForwardPerRun", "单轮前进次数上限(保护)",
                DEFAULT_FORWARD_LIMIT, 1, HARD_FORWARD_LIMIT);
    }

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(autoSupplyPoints);
        modelFields.addField(autoDoTasks);
        modelFields.addField(autoClaimTaskReward);
        modelFields.addField(maxTaskPerRun);
        modelFields.addField(autoSwitchRecord);
        modelFields.addField(maxForwardPerRun);
        return modelFields;
    }

    @Override
    protected void runJava() {
        try {
            Log.other("体育游乐记: 开始 | " + MtopSender.stateText() + " " + SesameDogAuth.stateText());

            // 0) 路由探测: 活动改版/下线就别跑了
            MtopSender.Result pageroute = SesameSportsRpcCall.pageroute();
            if (pageroute == null) {
                Log.other("体育游乐记⏸️ 活动探测失败: 无可用的授权 token");
                return;
            }
            if (!pageroute.ok) {
                Log.other("体育游乐记⏸️ 活动探测失败: " + pageroute.brief() + " | " + pageroute.note);
                return;
            }
            JSONObject routeBody = pageroute.body();
            String route = routeBody == null ? "" : routeBody.optString("routeRedirectType");
            if (!StringUtil.isEmpty(route) && !"DOG_HOME".equals(route) && !"APPLET_HOME".equals(route)) {
                Log.other("体育游乐记⏸️ 活动路由=" + route + "(非 DOG_HOME/APPLET_HOME), 本次不执行");
                return;
            }

            // 1) 活动状态: 非 PLAYING 不前进
            MtopSender.Result stateResult = SesameSportsRpcCall.playState();
            String playState = playStateOf(stateResult);
            if (StringUtil.isEmpty(playState)) {
                Log.other("体育游乐记⏸️ 活动状态读取失败: "
                        + (stateResult == null ? "无响应" : stateResult.brief() + " | " + stateResult.note));
                return;
            }
            if (!"PLAYING".equals(playState)) {
                Log.other("体育游乐记⏸️ 活动状态=" + playState + "(非 PLAYING), 本次不前进");
                return;
            }

            // 2) 首页: 当前城市/记录/节点状态/体力
            MtopSender.Result index = SesameSportsRpcCall.index();
            if (index == null) {
                Log.other("体育游乐记⏸️ 未取到 alisports 授权 token, 本轮无法前进");
                return;
            }
            if (!index.ok) {
                Log.other("体育游乐记⏸️ 首页返回失败: " + index.brief() + " | " + index.note);
                return;
            }
            JSONObject indexBody = index.body();
            JSONObject playing = indexBody == null ? null : indexBody.optJSONObject("playingIndexResult");
            String nodeState = indexBody == null ? "" : indexBody.optString("nodeState");
            String playingId = playing == null ? "" : playing.optString("playingId");
            String cityName = "";
            JSONObject city = playing == null ? null : playing.optJSONObject("playingCity");
            if (city != null) {
                cityName = city.optString("cityName");
            }
            double currentProgress = playing == null ? -1 : playing.optDouble("progress", -1);
            int points = pointsOf(indexBody);
            int unit = singleConsumeOf(indexBody);
            int pointsBefore = points;
            Log.other("体育游乐记: 当前城市=" + (StringUtil.isEmpty(cityName) ? "?" : cityName)
                    + " 记录=" + playingId + " 状态=" + nodeState
                    + " 体力=" + (points < 0 ? "?" : String.valueOf(points))
                    + " 单次消耗=" + unit
                    + (currentProgress < 0 ? "" : " 城市进度=" + percent(currentProgress)));
            if (!"PLAYING".equals(nodeState)) {
                Log.other("体育游乐记⏸️ 当前节点状态=" + nodeState + ", 本次不前进");
                return;
            }

            // 2.5) 天天开蚌 / 天天挖矿 / 周周刮刮乐(纯服务端接口)
            if (autoDoTasks.getValue()) {
                playClam();
                playMining();
                probeScratch();
            }

            // 3) 先领体力: 刷新结算 + 任务中心盘点(自动做任务+领奖)
            if (autoSupplyPoints.getValue()) {
                int supplied = supplyPoints(points, unit);
                if (supplied >= 0) {
                    points = supplied;
                }
            }
            if (points >= 0 && points < unit) {
                Log.other("体育游乐记⏸️ 体力不足(" + points + " < " + unit + "), 请先在活动页完成任务并在"
                        + "任务中心领取体力, 领取后重跑本任务");
                return;
            }

            // 4) 参与记录: 一个记录=一个城市
            List<Record> records = listRecords(playingId, cityName);
            if (records.isEmpty()) {
                Log.other("体育游乐记⏸️ 没有可用的游玩记录");
                return;
            }
            logRecords(records);

            int ceiling = maxForwardPerRun.getValue();
            int currentIndex = indexOf(records, playingId);
            List<Record> order;
            if (autoSwitchRecord.getValue()) {
                order = rotateFrom(records, currentIndex);
            } else {
                order = new ArrayList<>();
                if (currentIndex >= 0) {
                    order.add(records.get(currentIndex));
                } else {
                    order.add(records.get(0));
                }
                Log.other("体育游乐记: 自动换城市已关闭, 只跑当前城市记录");
            }

            String currentId = playingId;
            int totalForward = 0;
            int switched = 0;
            int consecutiveFail = 0;
            for (Record rec : order) {
                if (totalForward >= ceiling) {
                    Log.other("体育游乐记: 已达单轮前进保护上限(" + ceiling + " 次), 本轮结束");
                    break;
                }
                if (rec.finished) {
                    Log.other("体育游乐记: 跳过 " + rec.label() + "(该城市已走完)");
                    continue;
                }
                if (!rec.playingId.equals(currentId)) {
                    MtopSender.Result change = SesameSportsRpcCall.changeRecord(rec.playingId);
                    if (change == null || !change.ok) {
                        Log.other("体育游乐记⚠️ 切换到 " + rec.label() + " 失败: "
                                + (change == null ? "无响应" : change.brief()));
                        continue;
                    }
                    currentId = rec.playingId;
                    switched++;
                    Log.other("体育游乐记: 已切换城市 → " + rec.label());
                    TimeUtil.sleep(SWITCH_INTERVAL_MS);
                }
                DrainResult dr = drain(rec, ceiling - totalForward, unit, points);
                points = dr.balance;
                totalForward += dr.done;
                if (dr.stopByPoints) {
                    Log.other("体育游乐记: 体力耗尽, 本轮结束");
                    break;
                }
                if (dr.hardFail) {
                    if (++consecutiveFail >= 2) {
                        Log.other("体育游乐记⏸️ 接口连续失败, 本轮提前结束");
                        break;
                    }
                } else {
                    consecutiveFail = 0;
                }
            }

            // 5) 跑完切回用户原来的当前城市, 免得活动页停在最后一个被刷的城市
            if (autoSwitchRecord.getValue() && !StringUtil.isEmpty(playingId) && !playingId.equals(currentId)) {
                MtopSender.Result back = SesameSportsRpcCall.changeRecord(playingId);
                if (back != null && back.ok) {
                    Log.other("体育游乐记: 已切回原当前城市记录 " + playingId);
                }
            }

            // 6) 汇总
            if (totalForward == 0 && switched == 0) {
                Log.other("体育游乐记: 没有可前进的城市记录(体力不足或城市均已走完)");
            } else {
                Log.other("体育游乐记: 本轮完成 | 切换城市 " + switched + " 个 | 前进 " + totalForward
                        + " 次 | 体力 " + (pointsBefore < 0 ? "?" : String.valueOf(pointsBefore))
                        + " → " + (points < 0 ? "?" : String.valueOf(points)));
                Log.other("体育游乐记: 记录情况 " + remainText(records));
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "run err:", t);
        }
    }

    // ═══════════════════════════ 领体力 ═══════════════════════════

    /**
     * 跑前补给: ①refreshPoints 刷新/结算体力; ②只读盘点任务中心, 有已完成未领取的任务时
     * 视开关尝试领取, 领完再结算一次。返回结算后的体力(取不到返回 -1)。
     */
    private int supplyPoints(int points, int unit) {
        Log.other("体育游乐记: 跑前补给体力(签到+刷新结算) | 当前体力=" + (points < 0 ? "?" : String.valueOf(points)));
        int result = -1;
        MtopSender.Result s = SesameSportsRpcCall.sign();
        if (s == null) {
            Log.runtime(TAG, "签到无响应(继续用现有体力)");
        } else if (!s.ok) {
            Log.runtime(TAG, "今日签到已完成或不可用(" + s.brief() + ")");
        } else {
            JSONObject sb = s.body();
            int base = sb == null ? -1 : toInt(sb.optString("basePoints"), -1);
            String signStatus = sb == null ? "" : sb.optString("signStatus");
            if (base >= 0) {
                Log.other("体育游乐记: 每日签到 " + ("SIGNED".equals(signStatus) ? "已签到" : "完成")
                        + " | 签到体力 +" + base);
            } else {
                Log.other("体育游乐记: 每日签到已处理");
            }
        }
        claimDailySignPit();
        MtopSender.Result r = SesameSportsRpcCall.refreshPoints();
        if (r == null) {
            Log.other("体育游乐记⚠️ 刷新体力无响应(授权 token 不可用)");
        } else if (!r.ok) {
            Log.other("体育游乐记⚠️ 刷新体力失败: " + r.brief() + " | " + r.note);
        } else {
            JSONObject body = r.body();
            int p = pointsOf(body);
            int u = body == null ? unit : toInt(body.optString("singleConsumePoints"), unit);
            if (p >= 0) {
                result = p;
            }
            Log.other("体育游乐记: 刷新结算后 体力=" + (p < 0 ? "?" : String.valueOf(p))
                    + " 单次消耗=" + u
                    + (points >= 0 && p >= 0 ? "(本次结算 " + (p - points) + ")" : ""));
        }
        int afterTask = supplyByTaskCenter(result >= 0 ? result : points);
        if (afterTask >= 0) {
            result = afterTask;
        }
        return result;
    }

    /** 连签组件每日签到 */
    private void claimDailySignPit() {
        final int activityId = toInt(SesameSportsRpcCall.SIGN_ACTIVITY_DOG, -1);
        if (activityId <= 0) {
            return;
        }
        MtopSender.Result r = SesameSportsRpcCall.signPits(SesameSportsRpcCall.SIGN_ACTIVITY_DOG);
        if (r == null || !r.ok) {
            Log.runtime(TAG, "连签状态读取失败(" + (r == null ? "无响应" : r.brief()) + "), 跳过");
            return;
        }
        JSONObject d = r.body();
        if (d == null) {
            return;
        }
        int periodId = d.optInt("periodId", -1);
        if (periodId <= 0) {
            return;
        }
        boolean todaySigned = false;
        String todayTitle = "";
        JSONArray pits = d.optJSONArray("signPits");
        if (pits != null) {
            for (int i = 0; i < pits.length(); i++) {
                JSONObject p = pits.optJSONObject(i);
                if (p != null && p.optBoolean("isTodayPit", false)) {
                    todaySigned = p.optBoolean("signed", false);
                    todayTitle = p.optString("title", "");
                    break;
                }
            }
        }
        if (todaySigned) {
            Log.runtime(TAG, "连签今日已签 | " + d.optString("periodName", "")
                    + " 已签 " + d.optString("signCount", "?") + " 天");
            return;
        }
        MtopSender.Result s = SesameSportsRpcCall.doSign(activityId, periodId);
        if (s != null && s.ok) {
            JSONObject sd = s.body();
            String got = "";
            if (sd != null) {
                JSONObject benefit = sd.optJSONObject("signBenefit");
                if (benefit != null) {
                    got = benefit.optString("title", "");
                }
            }
            Log.other("体育游乐记: 连签成功 " + (got.isEmpty() ? todayTitle : got)
                    + " | " + d.optString("periodName", "") + " 第 " + (d.optInt("signCount", 0) + 1) + " 天");
        } else {
            Log.runtime(TAG, "连签失败(" + (s == null ? "无响应" : s.brief() + " | " + s.note) + ")");
        }
    }

    /** 任务中心盘点 + 自动做任务 + 领奖; 返回领取后再结算的体力, 取不到 -1。 */
    private int supplyByTaskCenter(int beforePoints) {
        MtopSender.Result r = SesameSportsRpcCall.taskModuleInfo();
        if (r == null || !r.ok) {
            Log.other("体育游乐记: 任务中心读取失败("
                    + (r == null ? "无响应" : r.brief() + " | " + r.note) + "), 跳过任务体力盘点");
            return -1;
        }
        List<SesameSportsRpcCall.TaskItem> tasks = SesameSportsRpcCall.parseTasks(r);
        if (tasks.isEmpty()) {
            Log.other("体育游乐记: 任务中心暂无任务");
            return -1;
        }
        logTaskInventory(r, tasks, "任务中心");
        List<SesameSportsRpcCall.TaskItem> beforeTasks = new ArrayList<>(tasks);

        int completedByApi = 0;
        int completedByJump = 0;
        if (autoDoTasks.getValue()) {
            java.util.Set<String> handledTaskIds = new java.util.HashSet<>();
            int maxTasks = maxTaskPerRun.getValue();
            completedByJump = completeExternalByCombo(tasks, maxTasks, handledTaskIds);
            int remainingBudget = Math.max(0, maxTasks - handledTaskIds.size());
            if (remainingBudget > 0) {
                completedByApi = completeBrowsableTasks(tasks, remainingBudget, handledTaskIds);
            }
        }
        if (completedByApi + completedByJump > 0) {
            TimeUtil.sleep(15000L);
            MtopSender.Result refreshed = SesameSportsRpcCall.taskModuleInfo();
            if (refreshed != null && refreshed.ok) {
                r = refreshed;
                tasks = SesameSportsRpcCall.parseTasks(r);
                logTaskInventory(r, tasks, "完成任务后刷新");
                logServerVerdict(beforeTasks, tasks);
            }
        }

        List<SesameSportsRpcCall.TaskItem> claimable = new ArrayList<>();
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (!task.claimed() && task.done()) {
                claimable.add(task);
            }
        }
        if (claimable.isEmpty()) {
            return -1;
        }
        if (!autoClaimTaskReward.getValue()) {
            Log.other("体育游乐记: 有 " + claimable.size() + " 个任务已完成但未领取，请在活动页点「领取」");
            return -1;
        }
        int gotPoints = 0;
        int gotKabi = 0;
        int failed = 0;
        for (SesameSportsRpcCall.TaskItem task : claimable) {
            MtopSender.Result claim = SesameSportsRpcCall.claimTaskReward(task.taskId);
            if (claim != null && claim.ok) {
                int p = SesameSportsRpcCall.claimedPoints(claim);
                int k = SesameSportsRpcCall.claimedKabi(claim);
                if (p > 0) {
                    gotPoints += p;
                }
                if (k > 0) {
                    gotKabi += k;
                }
                Log.other("体育游乐记: 已领取任务奖励 " + (p >= 0 ? p + "体力" : "?")
                        + (k > 0 ? " + " + k + "卡币" : "") + "(" + task.title + ", 任务卡面额 "
                        + task.reward + "体力; 连续任务按档发放)");
                TimeUtil.sleep(1500L);
            } else if (SesameSportsRpcCall.isAlreadyClaimed(claim)) {
                Log.other("体育游乐记: 任务已领取过, 跳过(" + task.title + ")");
            } else {
                failed++;
                Log.other("体育游乐记⚠️ 领取任务奖励失败(" + task.title + "): "
                        + (claim == null ? "无响应" : claim.brief() + " | " + claim.note));
            }
        }
        if (claimable.size() > 1) {
            Log.other("体育游乐记: 本轮领奖合计 " + gotPoints + "体力"
                    + (gotKabi > 0 ? " + " + gotKabi + "卡币" : "")
                    + (failed > 0 ? ", 失败 " + failed + " 个(详见模块日志)" : ""));
        }
        MtopSender.Result again = SesameSportsRpcCall.refreshPoints();
        if (again != null && again.ok) {
            int p = pointsOf(again.body());
            if (p >= 0) {
                Log.other("体育游乐记: 领取后再结算 体力=" + p);
                return p;
            }
        }
        if (beforePoints >= 0 && gotPoints > 0) {
            int estimated = beforePoints + gotPoints;
            Log.other("体育游乐记: 领取后再结算按领前+" + gotPoints + " 估算体力=" + estimated);
            return estimated;
        }
        return -1;
    }

    private void logTaskInventory(MtopSender.Result r, List<SesameSportsRpcCall.TaskItem> tasks, String prefix) {
        int pending = 0;
        int pendingPoints = 0;
        int claimed = 0;
        int todo = 0;
        int todoPoints = 0;
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (task.claimed()) {
                claimed++;
            } else if (task.done()) {
                pending++;
                pendingPoints += task.reward;
            } else {
                todo++;
                todoPoints += task.reward;
            }
        }
        Log.other("体育游乐记: " + prefix + " " + tasks.size() + " 个任务(今日已完成 "
                + SesameSportsRpcCall.finishedToday(r) + " 个) | 已完成待领取 " + pending + " 个(约"
                + pendingPoints + "体力) | 已领取 " + claimed + " 个 | 未完成 " + todo + " 个(约"
                + todoPoints + "体力)");
    }

    private void logServerVerdict(List<SesameSportsRpcCall.TaskItem> before,
                                  List<SesameSportsRpcCall.TaskItem> after) {
        if (before == null || after == null || before.isEmpty()) {
            return;
        }
        java.util.Map<String, SesameSportsRpcCall.TaskItem> now = new java.util.HashMap<>();
        for (SesameSportsRpcCall.TaskItem t : after) {
            now.put(t.taskId, t);
        }
        int counted = 0;
        StringBuilder list = new StringBuilder();
        for (SesameSportsRpcCall.TaskItem old : before) {
            if (old.done() || old.claimed()) {
                continue;
            }
            SesameSportsRpcCall.TaskItem cur = now.get(old.taskId);
            if (cur == null) {
                continue;
            }
            if (cur.finishCount > old.finishCount || cur.done()) {
                counted++;
                if (list.length() < 300) {
                    list.append(list.length() > 0 ? "、" : "").append(old.title);
                }
            }
        }
        if (counted > 0) {
            Log.other("体育游乐记: 服务端已计数 " + counted + " 个任务(" + list + ")");
        }
    }

    private int completeBrowsableTasks(List<SesameSportsRpcCall.TaskItem> tasks, int maxCount,
                                       java.util.Set<String> handledTaskIds) {
        int attempted = 0;
        int reported = 0;
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (!task.autoCompletable() || handledTaskIds.contains(task.taskId)) {
                continue;
            }
            if (attempted >= maxCount) {
                break;
            }
            attempted++;
            handledTaskIds.add(task.taskId);
            MtopSender.Result pre = SesameSportsRpcCall.preDoneTask(task.taskId);
            if (pre != null && pre.ok) {
                reported++;
                Log.other("体育游乐记🎯 已上报任务: " + task.title + "(" + task.taskId + ")");
            }
            TimeUtil.sleep(task.browseWaitMs());
            TimeUtil.sleep(700L);
        }
        return reported;
    }

    private int completeExternalByCombo(List<SesameSportsRpcCall.TaskItem> tasks, int maxCount,
                                        java.util.Set<String> handledTaskIds) {
        int attempted = 0;
        int reported = 0;
        for (SesameSportsRpcCall.TaskItem task : tasks) {
            if (attempted >= maxCount) {
                break;
            }
            if (!task.online || task.done() || task.claimed()) {
                continue;
            }
            if (!canJumpComplete(task)) {
                continue;
            }
            if (jumpTargets(task).isEmpty()) {
                continue;
            }
            attempted++;
            handledTaskIds.add(task.taskId);
            MtopSender.Result pre = SesameSportsRpcCall.preDoneTask(task.taskId);
            if (pre == null || !pre.ok) {
                continue;
            }
            SesameSportsRpcCall.taskModuleInfoBackward(task.taskId);
            if ("BROWSE_PAGE".equals(task.type)) {
                int apiWait = (task.browseTime > 0 ? task.browseTime : 3) * 1000 + 600;
                TimeUtil.sleep(apiWait);
                MtopSender.Result done = SesameSportsRpcCall.doneTaskWithSpm(task.taskId);
                if (done != null && done.ok) {
                    reported++;
                    Log.other("体育游乐记✅ 静默完成: " + task.title + "(" + task.taskId + ")");
                    TimeUtil.sleep(700L);
                    continue;
                }
            }
            if ("MINI_APP_INDEX_VISIT".equals(task.type)) {
                MtopSender.Result visit = SesameSportsRpcCall.miniAppIndexVisit();
                if (visit != null && visit.ok) {
                    reported++;
                    Log.other("体育游乐记✅ 静默完成(首页返回): " + task.title + "(" + task.taskId + ")");
                }
                TimeUtil.sleep(800L);
                continue;
            }
            if ("ITEM_CLICK_TASK".equals(task.type)) {
                reported += completeItemClickTask(task);
                continue;
            }
            int silentWait = (task.browseTime > 0 ? task.browseTime : 3) * 1000 + 2500;
            TimeUtil.sleep(silentWait);
            SesameSportsRpcCall.taskModuleInfoBackward(task.taskId);
            TimeUtil.sleep(900L);
            if (isTaskCounted(task.taskId)) {
                reported++;
                Log.other("体育游乐记✅ 静默完成(模拟返回): " + task.title + "(" + task.taskId + ")");
            }
        }
        return reported;
    }

    private int completeItemClickTask(SesameSportsRpcCall.TaskItem task) {
        int need = 5;
        try {
            JSONObject data = StringUtil.isEmpty(task.rawData) ? null : new JSONObject(task.rawData);
            int n = data == null ? 0 : data.optInt("onceDoneTaskNeedClickItemNum", 0);
            if (n > 0) {
                need = n;
            }
        } catch (Throwable ignore) {
        }
        JSONObject body = SesameSportsRpcCall.goodsAdBody();
        JSONArray items = body == null ? null : body.optJSONArray("goodsAdItems");
        if (items == null || items.length() == 0) {
            return 0;
        }
        String tabId = "";
        JSONObject tabList = body.optJSONObject("tabList");
        if (tabList != null) {
            tabId = tabList.optString("tabId", "");
        }
        int clicked = 0;
        for (int i = 0; i < items.length() && clicked < need; i++) {
            JSONObject item = items.optJSONObject(i);
            String itemId = item == null ? "" : item.optString("strItemId", "");
            if (StringUtil.isEmpty(itemId)) {
                continue;
            }
            SesameSportsRpcCall.goodsAdReportClick(
                    task.taskId, item, "505", tabId, "a21i0.47045326", i + 3);
            MtopSender.Result r = SesameSportsRpcCall.itemClickTask(task.taskId, itemId, "CPS");
            if (r != null && r.ok) {
                clicked++;
                TimeUtil.sleep(2200L);
            }
        }
        TimeUtil.sleep(900L);
        if (isTaskCounted(task.taskId)) {
            Log.other("体育游乐记✅ 静默完成(点商品 " + clicked + "/" + need + "): " + task.title);
            return 1;
        }
        return 0;
    }

    private boolean isTaskCounted(String taskId) {
        MtopSender.Result r = SesameSportsRpcCall.taskModuleInfo();
        for (SesameSportsRpcCall.TaskItem t : SesameSportsRpcCall.parseTasks(r)) {
            if (taskId.equals(t.taskId)) {
                return t.done();
            }
        }
        return false;
    }

    private boolean canJumpComplete(SesameSportsRpcCall.TaskItem task) {
        if (!task.online || task.done() || task.claimed()) {
            return false;
        }
        switch (task.type) {
            case "BROWSE_EXTERNAL_PAGE":
            case "BROWSE_PAGE":
            case "ITEM_CLICK_TASK":
            case "MINI_APP_INDEX_VISIT":
                return true;
            default:
                return false;
        }
    }

    private List<String> jumpTargets(SesameSportsRpcCall.TaskItem task) {
        List<String> out = new ArrayList<>();
        if ("ITEM_CLICK_TASK".equals(task.type)) {
            try {
                JSONObject data = StringUtil.isEmpty(task.rawData) ? null : new JSONObject(task.rawData);
                JSONArray shops = data == null ? null : data.optJSONArray("cartClickShops");
                if (shops != null) {
                    for (int i = 0; i < shops.length(); i++) {
                        JSONObject shop = shops.optJSONObject(i);
                        String u = shop == null ? "" : shop.optString("shopUrl", "");
                        if (!StringUtil.isEmpty(u)) {
                            out.add(u);
                        }
                    }
                }
            } catch (Throwable t) {
                Log.printStackTrace(TAG, "jumpTargets err", t);
            }
            return out;
        }
        String url = task.jumpUrl();
        if (!StringUtil.isEmpty(url)) {
            out.add(url);
        }
        return out;
    }

    private void playClam() {
        try {
            SesameSportsRpcCall.clamSignInfo();
            MtopSender.Result sign = SesameSportsRpcCall.clamSign();
            TimeUtil.sleep(900L);
            MtopSender.Result open = SesameSportsRpcCall.clamAutoOpen();
            Log.other("体育游乐记🦪 天天开蚌: 签到=" + signNote(sign) + " | 开蚌=" + resultNote(open));
            TimeUtil.sleep(900L);
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "playClam err", t);
        }
    }

    private void playMining() {
        try {
            SesameSportsRpcCall.miningIndex();
            MtopSender.Result sign = SesameSportsRpcCall.miningSign();
            TimeUtil.sleep(900L);
            MtopSender.Result real = SesameSportsRpcCall.miningRealtime();
            Log.other("体育游乐记⛏️ 天天挖矿: 签到=" + signNote(sign) + " | 收矿=" + resultNote(real));
            TimeUtil.sleep(900L);
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "playMining err", t);
        }
    }

    private void probeScratch() {
        try {
            MtopSender.Result idx = SesameSportsRpcCall.scratchIndex();
            if (idx != null && idx.ok) {
                Log.runtime(TAG, "体育游乐记🎰 周周刮刮乐状态: " + idx.body());
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "probeScratch err", t);
        }
    }

    private static String resultNote(MtopSender.Result r) {
        if (r == null) {
            return "无响应";
        }
        return r.ok ? "成功" : r.brief();
    }

    private static String signNote(MtopSender.Result r) {
        if (r == null) {
            return "无响应";
        }
        if (r.ok) {
            return "成功";
        }
        String brief = r.brief();
        if (brief != null && (brief.contains("SIGNED") || brief.contains("明日再来")
                || brief.contains("已签"))) {
            return "今日已签";
        }
        return brief;
    }

    // ═══════════════════════════ 前进 ═══════════════════════════

    /** 把一条城市记录跑到体力不足 / 城市走完 / 打满安全上限。 */
    private DrainResult drain(Record rec, int budget, int unit, int startBalance) {
        DrainResult out = new DrainResult();
        int balance = startBalance;
        for (int i = 0; i < budget; i++) {
            if (balance >= 0 && balance < unit) {
                out.stopByPoints = true;
                Log.other("体育游乐记: 体力不足(" + balance + " < " + unit + "), 停止前进");
                break;
            }
            MtopSender.Result r = SesameSportsRpcCall.forward(rec.playingId);
            if (r == null) {
                out.hardFail = true;
                Log.other("体育游乐记⚠️ " + rec.label() + " 前进失败: 无响应(授权 token 不可用)");
                break;
            }
            if (r.ok) {
                out.done++;
                rec.drained++;
                JSONObject body = r.body();
                JSONObject info = body == null ? null : body.optJSONObject("userPointsInfo");
                if (info != null) {
                    // forward 返回的 points 是「本次消耗前」的余额, 所以要再扣一次 unit
                    int before = toInt(info.optString("points"), -1);
                    if (before >= 0) {
                        balance = before - unit;
                    } else if (balance >= 0) {
                        balance -= unit;
                    }
                    String forwardPoints = info.optString("forwardPoints");
                    if (!StringUtil.isEmpty(forwardPoints)) {
                        out.lastState = "站点进度+" + forwardPoints;
                    }
                } else if (balance >= 0) {
                    balance -= unit;
                }
                if (out.done % CALIBRATE_EVERY == 0) {
                    // 周期性校准: 体力余额以服务端为准, 顺带看该城市是否走完
                    MtopSender.Result cal = SesameSportsRpcCall.index();
                    if (cal != null && cal.ok) {
                        int p = pointsOf(cal.body());
                        if (p >= 0) {
                            balance = p;
                            out.calibrated = true;
                        }
                        JSONObject calPlaying = cal.body() == null ? null
                                : cal.body().optJSONObject("playingIndexResult");
                        double progress = calPlaying == null ? -1 : calPlaying.optDouble("progress", -1);
                        String site = calPlaying == null ? "" : calPlaying.optString("currentSiteName");
                        out.lastState = "体力=" + (p < 0 ? "?" : String.valueOf(p))
                                + (StringUtil.isEmpty(site) ? "" : " 站点=" + site)
                                + (progress < 0 ? "" : " 进度=" + percent(progress));
                        if (progress >= 1.0d) {
                            rec.finished = true;
                            out.recordFinished = true;
                            Log.other("体育游乐记: " + rec.label() + " 已走完全程");
                            break;
                        }
                    }
                }
            } else if (r.isDailyLimit()) {
                out.reachedLimit = true;
                rec.finished = true;
                Log.other("体育游乐记: " + rec.label() + " 已达服务端上限(本次前进 " + out.done + " 次)");
                break;
            } else if (r.isPointsNotEnough()) {
                out.stopByPoints = true;
                Log.other("体育游乐记: " + rec.label() + " 前进被拒(体力不足): " + r.brief());
                break;
            } else {
                out.hardFail = true;
                Log.other("体育游乐记⚠️ " + rec.label() + " 前进失败: " + r.brief() + " | " + r.note);
                break;
            }
            if (i + 1 < budget) {
                TimeUtil.sleep(randomDelay());
            }
        }
        out.balance = balance;
        if (out.done > 0) {
            Log.other("体育游乐记: " + rec.label() + " 前进 " + out.done + " 次(消耗体力 " + out.done * unit
                    + ", 剩余体力约 " + (balance < 0 ? "?" : String.valueOf(balance)) + ")"
                    + (StringUtil.isEmpty(out.lastState) ? "" : " | " + out.lastState));
        }
        if (!out.reachedLimit && !out.stopByPoints && !out.hardFail && !out.recordFinished
                && out.done >= budget && budget > 0) {
            Log.other("体育游乐记⚠️ " + rec.label() + " 已达单轮保护上限(" + budget
                    + " 次)但未报上限; 需要继续请调大「单轮前进次数上限」");
        }
        return out;
    }

    // ═══════════════════════════ 记录 ═══════════════════════════

    private List<Record> listRecords(String fallbackId, String fallbackCity) {
        List<Record> list = new ArrayList<>();
        MtopSender.Result r = SesameSportsRpcCall.listRecords();
        if (r == null || !r.ok) {
            Log.other("体育游乐记⚠️ 城市记录拉取失败: "
                    + (r == null ? "无响应" : r.brief() + " | " + r.note));
        } else {
            JSONObject body = r.body();
            JSONArray array = body == null ? null : body.optJSONArray("result");
            if (array != null) {
                for (int i = 0; i < array.length() && list.size() < MAX_RECORDS_PER_ROUND; i++) {
                    JSONObject o = array.optJSONObject(i);
                    if (o == null) {
                        continue;
                    }
                    String id = o.optString("playingId");
                    if (StringUtil.isEmpty(id)) {
                        continue;
                    }
                    String siteName = o.optString("currentSiteName");
                    if (StringUtil.isEmpty(siteName)) {
                        siteName = lastSiteName(o.optJSONArray("siteConfig"));
                    }
                    Record rec = new Record(id, o.optString("cityName"), siteName,
                            o.optDouble("progress", -1), toLong(o.optString("usedPoints"), -1),
                            toLong(o.optString("unlockPoints"), -1), o.optBoolean("selectFlag", false));
                    list.add(rec);
                }
            }
        }
        if (list.isEmpty() && !StringUtil.isEmpty(fallbackId)) {
            // 列表拿不到时用首页的当前城市兜底, 至少还能跑当前记录
            list.add(new Record(fallbackId, fallbackCity, "", -1, -1, -1, true));
        }
        return list;
    }

    private void logRecords(List<Record> records) {
        Log.other("体育游乐记: 城市记录 " + records.size() + " 条 | " + remainText(records));
    }

    private static String remainText(List<Record> records) {
        StringBuilder sb = new StringBuilder();
        for (Record rec : records) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(rec.label());
            if (rec.finished) {
                sb.append("(已走完)");
            } else if (rec.progress >= 0) {
                sb.append("(").append(percent(rec.progress)).append(")");
            }
        }
        return sb.length() == 0 ? "-" : sb.toString();
    }

    private static String lastSiteName(JSONArray siteConfig) {
        if (siteConfig == null) {
            return "";
        }
        for (int i = siteConfig.length() - 1; i >= 0; i--) {
            JSONObject site = siteConfig.optJSONObject(i);
            if (site == null) {
                continue;
            }
            if (site.optBoolean("reachEndpoint", false)) {
                continue;
            }
            String name = site.optString("siteName");
            if (!StringUtil.isEmpty(name)) {
                return name;
            }
        }
        JSONObject first = siteConfig.optJSONObject(0);
        return first == null ? "" : first.optString("siteName");
    }

    private static int indexOf(List<Record> records, String playingId) {
        if (StringUtil.isEmpty(playingId)) {
            for (int i = 0; i < records.size(); i++) {
                if (records.get(i).selectFlag) {
                    return i;
                }
            }
            return records.isEmpty() ? -1 : 0;
        }
        for (int i = 0; i < records.size(); i++) {
            if (playingId.equals(records.get(i).playingId)) {
                return i;
            }
        }
        return records.isEmpty() ? -1 : 0;
    }

    private static List<Record> rotateFrom(List<Record> records, int start) {
        List<Record> out = new ArrayList<>();
        if (records.isEmpty()) {
            return out;
        }
        int size = records.size();
        int index = start < 0 ? 0 : start;
        for (int i = 0; i < size; i++) {
            out.add(records.get((index + i) % size));
        }
        return out;
    }

    // ═══════════════════════════ 取值工具 ═══════════════════════════

    /** 活动状态: data 直接是字符串 "PLAYING"。 */
    private static String playStateOf(MtopSender.Result result) {
        if (result == null || !result.ok) {
            return "";
        }
        JSONObject body = result.body();
        if (body == null) {
            return "";
        }
        Object data = body.opt("data");
        if (data instanceof String) {
            return (String) data;
        }
        String text = body.optString("data");
        if (StringUtil.isEmpty(text)) {
            text = body.optString("playState");
        }
        if (StringUtil.isEmpty(text)) {
            text = body.optString("state");
        }
        return text;
    }

    /** 体力: data.userPointsInfo.points(字符串)。 */
    private static int pointsOf(JSONObject body) {
        if (body == null) {
            return -1;
        }
        JSONObject info = body.optJSONObject("userPointsInfo");
        if (info == null) {
            return -1;
        }
        return toInt(info.optString("points"), -1);
    }

    /** 单次前进消耗的体力: data.userPointsInfo.singleConsumePoints, 缺省 2000。 */
    private static int singleConsumeOf(JSONObject body) {
        if (body == null) {
            return 2000;
        }
        JSONObject info = body.optJSONObject("userPointsInfo");
        if (info == null) {
            return 2000;
        }
        int unit = toInt(info.optString("singleConsumePoints"), 2000);
        return unit <= 0 ? 2000 : unit;
    }

    private static int toInt(String text, int def) {
        if (StringUtil.isEmpty(text)) {
            return def;
        }
        try {
            return Integer.parseInt(text.trim());
        } catch (Throwable ignore) {
            return def;
        }
    }

    private static long toLong(String text, long def) {
        if (StringUtil.isEmpty(text)) {
            return def;
        }
        try {
            return Long.parseLong(text.trim());
        } catch (Throwable ignore) {
            return def;
        }
    }

    private static String percent(double ratio) {
        if (ratio < 0) {
            return "?";
        }
        return String.format(Locale.CHINA, "%.0f%%", ratio * 100);
    }

    private static long randomDelay() {
        return FORWARD_INTERVAL_MIN_MS
                + (long) (Math.random() * (FORWARD_INTERVAL_MAX_MS - FORWARD_INTERVAL_MIN_MS));
    }

    // ═══════════════════════════ 内部模型 ═══════════════════════════

    /** 一条城市游玩记录。 */
    private static final class Record {

        final String playingId;
        final String cityName;
        final String siteName;
        /** 0~1, 字段 progress; <0 表示未知 */
        final double progress;
        final long usedPoints;
        final long unlockPoints;
        final boolean selectFlag;

        int drained;
        /** 已走完 / 已达服务端上限 */
        boolean finished;

        Record(String playingId, String cityName, String siteName, double progress, long usedPoints,
               long unlockPoints, boolean selectFlag) {
            this.playingId = playingId;
            this.cityName = cityName;
            this.siteName = siteName;
            this.progress = progress;
            this.usedPoints = usedPoints;
            this.unlockPoints = unlockPoints;
            this.selectFlag = selectFlag;
            this.finished = progress >= 1.0d || (unlockPoints > 0 && usedPoints >= unlockPoints);
        }

        String label() {
            String city = StringUtil.isEmpty(cityName) ? "未知城市" : cityName;
            return StringUtil.isEmpty(siteName) ? city + "(" + playingId + ")"
                    : city + "·" + siteName + "(" + playingId + ")";
        }
    }

    /** 一次 drain 的结果。 */
    private static final class DrainResult {
        int done;
        int balance = -1;
        boolean reachedLimit;
        boolean stopByPoints;
        boolean hardFail;
        boolean recordFinished;
        boolean calibrated;
        String lastState = "";
    }
}
