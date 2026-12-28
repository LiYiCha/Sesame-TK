package fansirsqi.xposed.sesame.task.sesameDog;

import org.json.JSONObject;

import java.util.Map;

import fansirsqi.xposed.sesame.hook.MtopSender;
import fansirsqi.xposed.sesame.hook.SesameDogAuth;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.StringUtil;

/**
 * 芝麻粒游乐记(芝麻狗) MTOP 接口封装。
 *
 * <p>接口 data 里的 accessToken 填 sso token; index/forward/listRecords 等请求头需带
 * alty_ext 与 alty_sso_token; forward 另需 needWua=true(wua/asac 由宿主安全 SDK 生成);
 * 接口版本统一 1.0(授权类接口 2.0)。
 */
public class SesameDogRpcCall {

    private SesameDogRpcCall() {
    }

    private static final String TAG = "SesameDogRpcCall";
    private static final String VERSION = "1.0";

    public static final String API_PAGEROUTE = "mtop.alisports.play.common.pageroute";
    public static final String API_INDEX = "mtop.alisports.play.sesamedog.index";
    public static final String API_FORWARD = "mtop.alisports.play.sesamedog.forward";
    public static final String API_LIST_RECORD = "mtop.alisports.play.sesamedog.listparticipateplayingrecord";
    public static final String API_CHANGE_RECORD = "mtop.alisports.play.sesamedog.changecurplayingrecord";
    public static final String API_QUERY_AWARD = "mtop.alisports.play.sesamedog.queryaward";
    public static final String API_TASK_PRE_DONE = "mtop.alisports.messi.taskcenter.preDone";
    public static final String API_TASK_DONE = "mtop.alisports.activity.taskcenter.done";

    /** 需要 token 的调用。 */
    public interface TokenCall {
        MtopSender.Result run(String token);
    }

    // ═══════════════════════════ 接口 ═══════════════════════════

    /** 进入活动页(判定 routeRedirectType, 兼作活动可用性探测)。 */
    public static MtopSender.Result pageroute() {
        try {
            JSONObject extra = new JSONObject();
            extra.put("chn", "");
            extra.put("version", VERSION);
            JSONObject data = new JSONObject();
            data.put("extraData", extra.toString());
            data.put("visitSource", "");
            // 该接口本身不校验 token, 拿不到也不阻断
            String token = SesameDogAuth.peekToken();
            return MtopSender.send(API_PAGEROUTE, VERSION, data.toString(), false,
                    StringUtil.isEmpty(token) ? null : authHeaders(token));
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "pageroute err:", t);
            return null;
        }
    }

    /** 活动首页: 当前城市/站点/进度, 以及本次可前进的次数依据。 */
    public static MtopSender.Result index() {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject extend = new JSONObject();
                    extend.put("exposureNum", 0);
                    extend.put("dogVersion", "3.0");
                    JSONObject data = new JSONObject();
                    data.put("accessToken", token);
                    data.put("extendData", extend.toString());
                    return MtopSender.send(API_INDEX, VERSION, data.toString(), false, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "index err:", t);
                    return null;
                }
            }
        });
    }

    /** 前进一次(消耗活动积分/加站点进度); 记录满额时返回 SESAME_DOG_DAILY_LIMIT。 */
    public static MtopSender.Result forward(final String playingKey) {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject extend = new JSONObject();
                    extend.put("chn", "");
                    JSONObject data = new JSONObject();
                    data.put("accessToken", token);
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

    /** 我参与过的游玩记录(每条记录独立计数 todayForwardCount)。 */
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

    /** 切换当前游玩记录(城市/站点), 参数名是 playingRecordId。 */
    public static MtopSender.Result changeRecord(final String playingRecordId) {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject data = new JSONObject();
                    data.put("playingRecordId", playingRecordId == null ? "" : playingRecordId);
                    return MtopSender.send(API_CHANGE_RECORD, VERSION, data.toString(), false, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "changeRecord err:", t);
                    return null;
                }
            }
        });
    }

    /** 查询可领奖的城市(顺带刷新城市列表)。 */
    public static MtopSender.Result queryAward() {
        return withToken(new TokenCall() {
            @Override
            public MtopSender.Result run(String token) {
                try {
                    JSONObject extend = new JSONObject();
                    extend.put("channelSource", "multiPlaying");
                    JSONObject data = new JSONObject();
                    data.put("extendData", extend.toString());
                    data.put("pageSize", 10);
                    return MtopSender.send(API_QUERY_AWARD, VERSION, data.toString(), false, authHeaders(token));
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "queryAward err:", t);
                    return null;
                }
            }
        });
    }

    /**
     * 完成活动内的任务弹窗（如浏览商品等）。
     * preDone 上报开始 -> 停留指定时长 -> done 上报完成。
     */
    public static boolean completePopupTask(String taskId, long waitMs) {
        if (StringUtil.isEmpty(taskId)) {
            return false;
        }
        try {
            String body = new JSONObject().put("taskId", taskId).toString();
            MtopSender.Result pre = MtopSender.send(API_TASK_PRE_DONE, VERSION, body, true, null);
            Log.runtime(TAG, "任务中心 preDone " + taskId + " -> "
                    + (pre == null ? "无响应" : pre.brief() + " | " + pre.note));
            long sleep = Math.max(0L, Math.min(waitMs, 20000L));
            if (sleep > 0) {
                Thread.sleep(sleep);
            }
            MtopSender.Result done = MtopSender.send(API_TASK_DONE, VERSION, body, true, null);
            Log.runtime(TAG, "任务中心 done " + taskId + " -> "
                    + (done == null ? "无响应" : done.brief() + " | " + done.note));
            return done != null && done.ok;
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "completePopupTask err:", t);
            return false;
        }
    }

    // ═══════════════════════════ 公共 ═══════════════════════════

    /** 芝麻狗接口统一请求头: alty_ext + alty_sso_token。 */
    public static Map<String, String> authHeaders(String token) {
        return SesameDogAuth.ssoHeaders(token);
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
