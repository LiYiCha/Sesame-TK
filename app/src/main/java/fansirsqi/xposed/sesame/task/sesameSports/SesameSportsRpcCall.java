package fansirsqi.xposed.sesame.task.sesameSports;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import fansirsqi.xposed.sesame.hook.MtopSender;
import fansirsqi.xposed.sesame.hook.SesameDogAuth;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.StringUtil;

/**
 * 体育游乐记(alisports「dog」活动, appId=2018073060792690) MTOP 接口封装。
 *
 * <p>与芝麻粒游乐记的差异: 接口前缀是 mtop.alisports.play.dog.common.*;
 * 请求头必须带 alty_ext 与 alty_sso_token; data 里没有 accessToken 字段, 鉴权只靠请求头;
 * forward / refreshPoints / claimTaskReward 需要 needWua=true; 接口版本统一 1.0。
 */
public class SesameSportsRpcCall {

    private SesameSportsRpcCall() {
    }

    private static final String TAG = "SesameSportsRpcCall";
    private static final String VERSION = "1.0";

    /** 渠道号(请求 extendData.chn)。 */
    public static final String CHN = "alipay.zfbsy.gg";
    /** 活动任务中心 id(getTaskModuleInfo 参数)。 */
    public static final String TASK_ACTIVITY_ID = "13278";

    public static final String API_PAGEROUTE = "mtop.alisports.play.common.pageroute";
    public static final String API_PLAY_STATE = "mtop.alisports.play.dog.common.obtainPlayState";
    public static final String API_INDEX = "mtop.alisports.play.dog.common.index";
    public static final String API_FORWARD = "mtop.alisports.play.dog.common.forward";
    public static final String API_REFRESH_POINTS = "mtop.alisports.play.dog.common.refreshPoints";
    public static final String API_SIGN = "mtop.alisports.play.dog.common.sign";
    public static final String API_SIGN_PITS = "mtop.alisports.messi.sign.getUserSignPits";
    public static final String API_SIGN_DO = "mtop.alisports.messi.sign.sign";
    public static final String SIGN_ACTIVITY_DOG = "215";
    public static final String API_LIST_RECORD = "mtop.alisports.play.dog.common.listplayingrecord";
    public static final String API_CHANGE_RECORD = "mtop.alisports.play.dog.common.changeplayingrecord";
    public static final String API_QUERY_AWARD = "mtop.alisports.play.dog.common.queryAward";
    public static final String API_CHOOSE_AWARD = "mtop.alisports.play.dog.common.chooseAwardPlay";
    public static final String API_TASK_MODULE = "mtop.alisports.messi.taskcenter.getTaskModuleInfo";
    public static final String API_TASK_PRE_DONE = "mtop.alisports.messi.taskcenter.preDone";
    public static final String API_TASK_DONE = "mtop.alisports.activity.taskcenter.done";
    public static final String API_TASK_DONE_MESSI = "mtop.alisports.messi.taskcenter.done";
    public static final String API_TASK_DETAIL = "mtop.alisports.messi.taskcenter.queryUserTaskDetail";
    public static final String API_ITEM_CLICK = "mtop.alisports.messi.taskcenter.itemclick";
    public static final String API_MINI_APP_INDEX_VISIT = "mtop.alisports.activity.quest.quest.miniAppIndexVisit";
    public static final String API_GOODS_AD = "mtop.alisports.club.goodsad.getAds";
    public static final String API_GOODS_AD_CLICK = "mtop.alisports.club.goodsad.report.click";
    /** 任务奖励(体力/卡币)领取: 请求体只有 taskId, ret=SUCCESS::调用成功。 */
    public static final String API_CLAIM_TASK = "mtop.alisports.messi.taskcenter.grant";
    public static final String API_CLAM_INDEX = "mtop.alisports.play.clam.indexinfo";
    public static final String API_CLAM_SIGN_INFO = "mtop.alisports.play.clam.signInfo";
    public static final String API_CLAM_SIGN = "mtop.alisports.play.clam.sign";
    public static final String API_CLAM_OPEN = "mtop.alisports.play.clam.autoopen";
    public static final String API_MINING_INDEX = "mtop.alisports.play.mining.index";
    public static final String API_MINING_SIGN_INFO = "mtop.alisports.play.mining.signInfo";
    public static final String API_MINING_SIGN = "mtop.alisports.play.mining.sign";
    public static final String API_MINING_REALTIME = "mtop.alisports.play.mining.realtimeinfo";
    public static final String API_SCRATCH_INDEX = "mtop.alisports.play.scratch.index";

    /** 需要 token 的调用。 */
    public interface TokenCall {
        MtopSender.Result run(String token);
    }

    // ═══════════════════════════ 链路接口 ═══════════════════════════

    /** 进入活动页(判定 routeRedirectType, 兼作活动可用性探测)。 */
    public static MtopSender.Result pageroute() {
        try {
            JSONObject extra = new JSONObject();
            extra.put("chn", CHN);
            extra.put("version", VERSION);
            extra.put("entranceFlag", true);
            JSONObject data = new JSONObject();
            data.put("extraData", extra.toString());
            // 该接口本身不校验 token, 拿不到也不阻断
            String token = SesameDogAuth.peekToken();
            return MtopSender.send(API_PAGEROUTE, VERSION, data.toString(), false,
                    StringUtil.isEmpty(token) ? null : authHeaders(token));
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "pageroute err:", t);
            return null;
        }
    }

    /** 活动状态: 返回 PLAYING 才能前进(前置判断, data 直接是字符串 "PLAYING")。 */
    public static MtopSender.Result playState() {
        try {
            JSONObject data = new JSONObject();
            String token = SesameDogAuth.peekToken();
            return MtopSender.send(API_PLAY_STATE, VERSION, data.toString(), false,
                    StringUtil.isEmpty(token) ? null : authHeaders(token));
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "playState err:", t);
            return null;
        }
    }

    /** 活动首页: 当前城市/记录/节点状态, 体力余额(points)与单次消耗(singleConsumePoints)。 */
    public static MtopSender.Result index() {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject extend = new JSONObject();
                    extend.put("exposureNum", 0);
                    extend.put("chn", CHN);
                    extend.put("dogVersion", "3.0");
                    JSONObject data = new JSONObject();
                    data.put("extendData", extend.toString());
                    return MtopSender.send(API_INDEX, VERSION, data.toString(), false, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "index err:", t);
                    return null;
                }
            }
        });
    }

    /** 刷新/结算体力(活动页点体力条即打此接口); needWua=true, 返回 points 与 singleConsumePoints。 */
    public static MtopSender.Result refreshPoints() {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    return MtopSender.send(API_REFRESH_POINTS, VERSION, "{}", true, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "refreshPoints err:", t);
                    return null;
                }
            }
        });
    }

    /** 每日签到领体力 */
    public static MtopSender.Result sign() {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    return MtopSender.send(API_SIGN, VERSION, "{\"extendData\":\"{\\\"chn\\\":\\\"\\\"}\"}",
                            false, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "sign err:", t);
                    return null;
                }
            }
        });
    }

    /** 查连签位信息 */
    public static MtopSender.Result signPits(final String activityId) {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("activityId", activityId);
                    return MtopSender.send(API_SIGN_PITS, VERSION, data.toString(), false, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "signPits err:", t);
                    return null;
                }
            }
        });
    }

    /** 执行连签 */
    public static MtopSender.Result doSign(final int activityId, final int periodId) {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("activityId", activityId);
                    data.put("periodId", periodId);
                    return MtopSender.send(API_SIGN_DO, VERSION, data.toString(), false, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "doSign err:", t);
                    return null;
                }
            }
        });
    }

    private static MtopSender.Result chnCall(final String api) {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("chn", CHN);
                    return MtopSender.send(api, VERSION, data.toString(), false, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "chn call err:" + api, t);
                    return null;
                }
            }
        });
    }

    private static MtopSender.Result emptyCall(final String api) {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    return MtopSender.send(api, VERSION, "{}", false, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "empty call err:" + api, t);
                    return null;
                }
            }
        });
    }

    public static MtopSender.Result clamIndex() {
        return chnCall(API_CLAM_INDEX);
    }

    public static MtopSender.Result clamSignInfo() {
        return chnCall(API_CLAM_SIGN_INFO);
    }

    public static MtopSender.Result clamSign() {
        return chnCall(API_CLAM_SIGN);
    }

    public static MtopSender.Result clamAutoOpen() {
        return chnCall(API_CLAM_OPEN);
    }

    public static MtopSender.Result miningIndex() {
        return emptyCall(API_MINING_INDEX);
    }

    public static MtopSender.Result miningSignInfo() {
        return emptyCall(API_MINING_SIGN_INFO);
    }

    public static MtopSender.Result miningSign() {
        return emptyCall(API_MINING_SIGN);
    }

    public static MtopSender.Result miningRealtime() {
        return emptyCall(API_MINING_REALTIME);
    }

    public static MtopSender.Result scratchIndex() {
        return chnCall(API_SCRATCH_INDEX);
    }

    /** 前进一次(消耗 singleConsumePoints 体力, 涨站点进度)。 */
    public static MtopSender.Result forward(final String playingKey) {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject extend = new JSONObject();
                    extend.put("chn", CHN);
                    extend.put("dogVersion", "3.1");
                    extend.put("exposureNum", JSONObject.NULL);
                    JSONObject data = new JSONObject();
                    data.put("extendData", extend.toString());
                    data.put("playingKey", playingKey == null ? "" : playingKey);
                    return MtopSender.send(API_FORWARD, VERSION, data.toString(), true, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "forward err:", t);
                    return null;
                }
            }
        });
    }

    /** 我参与过的城市游玩记录(含 progress / usedPoints / siteConfig)。 */
    public static MtopSender.Result listRecords() {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    return MtopSender.send(API_LIST_RECORD, VERSION, "{}", false, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "listRecords err:", t);
                    return null;
                }
            }
        });
    }

    /** 切换当前游玩记录(城市), 参数名是 playingRecordId(数值型)。 */
    public static MtopSender.Result changeRecord(final String playingRecordId) {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("playingRecordId", recordIdValue(playingRecordId));
                    return MtopSender.send(API_CHANGE_RECORD, VERSION, data.toString(), false, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "changeRecord err:", t);
                    return null;
                }
            }
        });
    }

    /** 可领奖城市列表(切换城市前的选奖页)。 */
    public static MtopSender.Result queryAward() {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject extend = new JSONObject();
                    extend.put("channelSource", "multiPlaying");
                    JSONObject data = new JSONObject();
                    data.put("extendData", extend.toString());
                    data.put("pageSize", 20);
                    return MtopSender.send(API_QUERY_AWARD, VERSION, data.toString(), false, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "queryAward err:", t);
                    return null;
                }
            }
        });
    }

    /** 选定某城市的奖励(切城市流程里的最后一步)。 */
    public static MtopSender.Result chooseAwardPlay(final String awardKey) {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject extend = new JSONObject();
                    extend.put("chn", CHN);
                    JSONObject data = new JSONObject();
                    data.put("awardKey", awardKey == null ? "" : awardKey);
                    data.put("extendData", extend.toString());
                    return MtopSender.send(API_CHOOSE_AWARD, VERSION, data.toString(), false, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "chooseAwardPlay err:", t);
                    return null;
                }
            }
        });
    }

    /** 活动任务中心: 任务清单与完成/领取状态(奖励体力 DOG_POINT)。 */
    public static MtopSender.Result taskModuleInfo() {
        return taskModuleInfo(TASK_ACTIVITY_ID);
    }

    public static MtopSender.Result taskModuleInfo(final String activityId) {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("taskActivityId", activityId == null ? "" : activityId);
                    return MtopSender.send(API_TASK_MODULE, VERSION, data.toString(), false, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "taskModuleInfo err:", t);
                    return null;
                }
            }
        });
    }

    /** 带 backwardTaskId 拉任务中心，标记正在做该任务 */
    public static MtopSender.Result taskModuleInfoBackward(final String taskId) {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject ep = new JSONObject();
                    ep.put("backwardTaskId", taskId == null ? "" : taskId);
                    ep.put("lbsAuthStatus", 0);
                    JSONObject data = new JSONObject();
                    data.put("extendParams", ep.toString());
                    data.put("taskActivityId", TASK_ACTIVITY_ID);
                    return MtopSender.send(API_TASK_MODULE, VERSION, data.toString(), true, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "taskModuleInfoBackward err:", t);
                    return null;
                }
            }
        });
    }

    public static String taskExtendParams() {
        try {
            JSONObject ep = new JSONObject();
            ep.put("chn", CHN);
            ep.put("dis-point", "a21bke.alipay_zfbsy_gg.0.0");
            return ep.toString();
        } catch (Throwable t) {
            return "{\"chn\":\"" + CHN + "\",\"dis-point\":\"a21bke.alipay_zfbsy_gg.0.0\"}";
        }
    }

    /** 上报开始做任务 */
    public static MtopSender.Result preDoneTask(final String taskId) {
        return taskStateCall(API_TASK_PRE_DONE, taskId, taskExtendParams());
    }

    private static MtopSender.Result taskStateCall(final String api, final String taskId,
                                                   final String extendParams) {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("taskId", taskId == null ? "" : taskId);
                    if (!StringUtil.isEmpty(extendParams)) {
                        data.put("extendParams", extendParams);
                    }
                    return MtopSender.send(api, VERSION, data.toString(), true, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "taskStateCall err:" + api, t);
                    return null;
                }
            }
        });
    }

    /** 按宿主真实格式上报任务完成 */
    public static MtopSender.Result doneTaskWithSpm(final String taskId) {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject ep = new JSONObject();
                    ep.put("chn", CHN);
                    ep.put("dis-point", "a21i0.28763914.tasklist." + taskId);
                    JSONObject data = new JSONObject();
                    data.put("extendParams", ep.toString());
                    data.put("taskId", Long.parseLong(taskId.trim()));
                    return MtopSender.send(API_TASK_DONE, VERSION, data.toString(), true, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "doneTaskWithSpm err:", t);
                    return null;
                }
            }
        });
    }

    /** 从支付宝首页回来任务静默完成 */
    public static MtopSender.Result miniAppIndexVisit() {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject ep = new JSONObject();
                    ep.put("fromChannel", CHN);
                    JSONObject data = new JSONObject();
                    data.put("extendParams", ep.toString());
                    return MtopSender.send(API_MINI_APP_INDEX_VISIT, VERSION, data.toString(), true, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "miniAppIndexVisit err:", t);
                    return null;
                }
            }
        });
    }

    /** 购物车点商品任务上报 */
    public static MtopSender.Result itemClickTask(final String taskId, final String itemId,
                                                  final String itemType) {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject ep = new JSONObject();
                    ep.put("chn", CHN);
                    ep.put("dis-point", "a21i0.28763914.tasklist." + taskId);
                    JSONObject data = new JSONObject();
                    data.put("extendParams", ep.toString());
                    data.put("itemId", itemId == null ? "" : itemId);
                    data.put("itemType", StringUtil.isEmpty(itemType) ? "CPS" : itemType);
                    data.put("taskId", Long.parseLong(taskId.trim()));
                    return MtopSender.send(API_ITEM_CLICK, VERSION, data.toString(), true, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "itemClickTask err:", t);
                    return null;
                }
            }
        });
    }

    /** 拉购物车商品列表 */
    public static JSONObject goodsAdBody() {
        MtopSender.Result r = withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("apiVersion", VERSION);
                    data.put("deviceOs", "android");
                    data.put("moduleId", 505);
                    data.put("pageNo", 1);
                    data.put("pageSize", 10);
                    data.put("spm", "a21i0.47045326");
                    data.put("tabId", "");
                    return MtopSender.send(API_GOODS_AD, VERSION, data.toString(), false, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "goodsAdBody err:", t);
                    return null;
                }
            }
        });
        if (r == null || !r.ok) {
            Log.runtime(TAG, "购物车商品列表拉取失败(" + (r == null ? "无响应" : r.brief()) + ")");
            return new JSONObject();
        }
        JSONObject body = r.body();
        return body == null ? new JSONObject() : body;
    }

    /** 购物车商品点击埋点 */
    public static MtopSender.Result goodsAdReportClick(final String taskId, final JSONObject item,
                                                       final String moduleId, final String tabId,
                                                       final String spm, final int goodsFallIdx) {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject re = item == null ? null : item.optJSONObject("reportExt");
                    if (re == null) {
                        re = new JSONObject();
                    }
                    JSONObject ext = new JSONObject();
                    ext.put("catid", re.optString("catid", ""));
                    ext.put("p_dp", re.optString("p_dp", ""));
                    ext.put("p_ir", re.optString("p_ir", ""));
                    ext.put("p_mp", re.optString("p_mp", ""));
                    ext.put("p_tp", re.optString("p_tp", ""));
                    ext.put("p_up", re.optString("p_up", ""));
                    ext.put("p_ca", re.optString("p_ca", ""));
                    ext.put("pict", re.optString("pict", ""));
                    ext.put("pid", re.optString("pid", ""));
                    ext.put("sig", re.optString("sig", ""));
                    ext.put("module_id", "M_" + moduleId);
                    ext.put("tab_id", "T_" + tabId);
                    ext.put("version", "0.1.23");
                    long now = System.currentTimeMillis();
                    ext.put("req_session_id", now);
                    ext.put("tab_session_id", now);
                    ext.put("taskId", taskId);
                    ext.put("taskType", "ITEM_CLICK_TASK");
                    ext.put("kw_input_type", "");
                    ext.put("keyword", "");
                    ext.put("auto_clk_hide", true);
                    ext.put("type", "CPS");
                    ext.put("cna", cnaOf());
                    ext.put("chn", CHN);
                    ext.put("spm", "a21i0.28763914.tasklist." + taskId);

                    JSONObject data = new JSONObject();
                    data.put("ext", ext.toString());
                    data.put("moduleId", Integer.parseInt(moduleId));
                    data.put("spmId", spm + ".goods-fall." + goodsFallIdx);
                    data.put("strItemId", item == null ? "" : item.optString("strItemId", ""));
                    data.put("tabId", tabId);
                    return MtopSender.send(API_GOODS_AD_CLICK, VERSION, data.toString(), true, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "goodsAdReportClick err:", t);
                    return null;
                }
            }
        });
    }

    private static String cnaOf() {
        try {
            String ck = android.webkit.CookieManager.getInstance().getCookie("https://www.alipay.com");
            if (ck != null) {
                for (String part : ck.split(";")) {
                    String[] kv = part.trim().split("=", 2);
                    if (kv.length == 2 && "cna".equals(kv[0].trim())) {
                        return kv[1].trim();
                    }
                }
            }
        } catch (Throwable ignore) {
        }
        return "";
    }

    /** 领取已完成任务的奖励(请求体只有 taskId, 必须带 wua 签名)。 */
    public static MtopSender.Result claimTaskReward(final String taskId) {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("taskId", taskId == null ? "" : taskId);
                    return MtopSender.send(API_CLAIM_TASK, VERSION, data.toString(), true, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "claimTaskReward err:", t);
                    return null;
                }
            }
        });
    }

    /** 领奖返回里实际到手的体力(grantResult.pointNum), 解析不到返回 -1。 */
    public static int claimedPoints(MtopSender.Result result) {
        JSONObject grant = grantResultOf(result);
        return grant == null ? -1 : toInt(grant.optString("pointNum"), -1);
    }

    /** 领奖返回里实际到手的卡币(grantResult.kabiNum, 部分任务没有), 解析不到返回 -1。 */
    public static int claimedKabi(MtopSender.Result result) {
        JSONObject grant = grantResultOf(result);
        return grant == null ? -1 : toInt(grant.optString("kabiNum"), -1);
    }

    private static JSONObject grantResultOf(MtopSender.Result result) {
        if (result == null || !result.ok) {
            return null;
        }
        JSONObject body = result.body();
        return body == null ? null : body.optJSONObject("grantResult");
    }

    /** 「该任务已领过」属于可忽略的幂等结果, 不当报错记。 */
    public static boolean isAlreadyClaimed(MtopSender.Result result) {
        if (result == null || result.ok) {
            return false;
        }
        String s = (result.retText + " " + result.retCode + " " + result.failReason).toUpperCase(Locale.ROOT);
        return s.contains("已领取") || s.contains("HAVE_RECEIVE") || s.contains("HAS_RECEIVE")
                || s.contains("HASRECEIVE") || s.contains("ALREADY_RECEIVE") || s.contains("REPEAT");
    }

    // ═══════════════════════════ 任务中心解析 ═══════════════════════════

    /** 任务中心任务: 奖励体力值从 subAddInfo("1000体力") 里取。 */
    public static final class TaskItem {

        public final String taskId;
        public final String pitId;
        public final String type;
        public final String title;
        public final String subHead;
        public final String status;
        public final int reward;
        public final int finishCount;
        public final int goalFinishCount;
        public final int browseTime;
        public final boolean online;
        public final String rawData;
        public final String rawTask;
        public final String jumpLink;

        TaskItem(String taskId, String pitId, String type, String title, String subHead, String status, int reward,
                 int finishCount, int goalFinishCount, int browseTime, boolean online, String rawData,
                 String rawTask, String jumpLink) {
            this.taskId = taskId;
            this.pitId = pitId;
            this.type = type;
            this.title = title;
            this.subHead = subHead;
            this.status = status;
            this.reward = reward;
            this.finishCount = finishCount;
            this.goalFinishCount = goalFinishCount;
            this.browseTime = browseTime;
            this.online = online;
            this.rawData = rawData;
            this.rawTask = rawTask;
            this.jumpLink = jumpLink == null ? "" : jumpLink;
        }

        public String jumpUrl() {
            if (!StringUtil.isEmpty(jumpLink)) {
                return jumpLink;
            }
            return jumpUrlOf(rawData);
        }

        /** 任务目标是否已达(与领取无关)。 */
        public boolean done() {
            return goalFinishCount > 0 && finishCount >= goalFinishCount;
        }

        /** status=2 表示已完成并已领取。 */
        public boolean claimed() {
            return "2".equals(status);
        }

        /** 已完成但还没领: 需要去活动页点「领取」的那类。 */
        public boolean claimable() {
            return done() && !claimed() && online;
        }

        public boolean autoCompletable() {
            if (!online || done() || claimed()) {
                return false;
            }
            return "BROWSE_PAGE".equals(type) || "LINK_CLICK".equals(type);
        }

        public long browseWaitMs() {
            int seconds = browseTime > 0 ? browseTime : 3;
            return seconds * 1000L + 800L;
        }

        @Override
        public String toString() {
            return title + "[" + type + ", " + reward + "体力, 完成 " + finishCount + "/" + goalFinishCount
                    + ", status=" + status + ", 浏览=" + browseTime + "s]";
        }
    }

    /** 解析任务中心返回的任务列表(失败返回空表)。 */
    public static List<TaskItem> parseTasks(MtopSender.Result result) {
        List<TaskItem> list = new ArrayList<>();
        if (result == null || !result.ok) {
            return list;
        }
        JSONObject body = result.body();
        JSONArray groups = body == null ? null : body.optJSONArray("groups");
        if (groups == null) {
            return list;
        }
        for (int i = 0; i < groups.length(); i++) {
            JSONObject group = groups.optJSONObject(i);
            JSONArray tasks = group == null ? null : group.optJSONArray("tasks");
            if (tasks == null) {
                continue;
            }
            for (int j = 0; j < tasks.length(); j++) {
                JSONObject task = tasks.optJSONObject(j);
                if (task == null) {
                    continue;
                }
                String id = task.optString("taskId");
                if (StringUtil.isEmpty(id)) {
                    continue;
                }
                String sub = task.optString("subAddInfo");
                JSONObject taskData = task.optJSONObject("taskData");
                int browseTime = taskData == null ? 0 : toInt(taskData.optString("browseTime"), 0);
                String notFinishLink = task.optString("notFinishLink");
                String finishLink = task.optString("finishLink");
                list.add(new TaskItem(id, task.optString("pitId"), task.optString("taskType"),
                        task.optString("taskMainHead"), task.optString("taskSubHead"), task.optString("status"),
                        rewardOf(sub), toInt(task.optString("finishCount"), 0),
                        toInt(task.optString("goalFinishCount"), 0), browseTime,
                        "1".equals(task.optString("taskOnlineStatus")),
                        taskData == null ? "" : taskData.toString(), task.toString(),
                        StringUtil.isEmpty(notFinishLink) ? finishLink : notFinishLink));
            }
        }
        return list;
    }

    private static String jumpUrlOf(String raw) {
        if (StringUtil.isEmpty(raw)) {
            return "";
        }
        try {
            JSONObject data = new JSONObject(raw);
            java.util.Iterator<String> it = data.keys();
            while (it.hasNext()) {
                String key = it.next();
                String v = data.optString(key);
                if (looksLikeUrl(v)) {
                    return v;
                }
            }
            return "";
        } catch (Throwable ignore) {
            return "";
        }
    }

    private static boolean looksLikeUrl(String v) {
        if (StringUtil.isEmpty(v) || v.length() < 10) {
            return false;
        }
        String s = v.trim().toLowerCase(Locale.ROOT);
        return s.startsWith("http://") || s.startsWith("https://") || s.startsWith("alipays://");
    }

    /** 今日已完成的任务数(任务中心字段 taskFinishedCountToday)。 */
    public static int finishedToday(MtopSender.Result result) {
        if (result == null || !result.ok) {
            return -1;
        }
        JSONObject body = result.body();
        return body == null ? -1 : toInt(body.optString("taskFinishedCountToday"), -1);
    }

    /** 从 "3000体力" 这类文案里抠出体力数。 */
    private static int rewardOf(String subAddInfo) {
        if (StringUtil.isEmpty(subAddInfo)) {
            return 0;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < subAddInfo.length(); i++) {
            char c = subAddInfo.charAt(i);
            if (c >= '0' && c <= '9') {
                sb.append(c);
            } else if (sb.length() > 0) {
                break;
            }
        }
        return toInt(sb.toString(), 0);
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

    // ═══════════════════════════ 公共 ═══════════════════════════

    /** 体育游乐记接口统一请求头: alty_ext + alty_sso_token。 */
    public static Map<String, String> authHeaders(String token) {
        return SesameDogAuth.ssoHeaders(token);
    }

    /** playingRecordId 是数值, 能转数值就按数值发, 避免服务端类型校验失败。 */
    private static Object recordIdValue(String id) {
        if (StringUtil.isEmpty(id)) {
            return "";
        }
        try {
            return Long.parseLong(id.trim());
        } catch (Throwable ignore) {
            return id;
        }
    }

    /**
     * 取 token 调接口; 若是 token 失效类失败, 作废缓存后强刷一次再试。
     * 返回 null 表示无法执行(没有任何可用 token)。
     */
    private static MtopSender.Result withToken(TokenCall call) {
        MtopSender.Result last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            String token = SesameDogAuth.ensureToken(attempt > 0);
            if (StringUtil.isEmpty(token)) {
                return last;
            }
            last = call.run(token);
            if (last == null || last.ok || !last.isAuthExpired()) {
                return last;
            }
            Log.runtime(TAG, "接口返回 " + last.brief() + ", 作废 token 后重试一次");
            SesameDogAuth.invalidate();
        }
        return last;
    }
}
