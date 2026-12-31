package fansirsqi.xposed.sesame.task.jingTanBlessing;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Field;
import java.util.Locale;

import de.robv.android.xposed.XposedHelpers;

/**
 * 鲸探祈福无状态 JSON 解析、任务分类与参数归一化工具。
 */
final class JingTanHelpers {

    private static final int DEFAULT_MEDITATION_MUYU_PLAY_TIMES = 45;
    private static final int DEFAULT_MEDITATION_ROSARY_PLAY_TIMES = 1;

    private JingTanHelpers() {
    }

    static boolean isBizSuccess(JSONObject jo) {
        return jo != null && jo.optInt("bizStatusCode", -1) == 10000;
    }

    static boolean isBizSuccess(String resp) {
        if (resp == null || resp.isEmpty()) {
            return false;
        }
        try {
            return isBizSuccess(new JSONObject(resp));
        } catch (Throwable t) {
            return false;
        }
    }

    /** 可领奖状态：REWARDING（就绪）/ COMPLETED（已完成，可能已领）/ FINISHED / REWARD。 */
    static boolean canReward(String status) {
        return "REWARDING".equals(status) || "COMPLETED".equals(status)
                || "FINISHED".equals(status) || "REWARD".equals(status);
    }

    /** 购买类任务：PURCHASE_NFT 或跳商品页（trade_commodity / anchor=gift）。默认不完成。 */
    static boolean isPurchaseTask(String taskType, String actionValue) {
        if ("PURCHASE_NFT".equals(taskType)) {
            return true;
        }
        if (actionValue == null) {
            return false;
        }
        return actionValue.contains("trade_commodity") || actionValue.contains("anchor=gift");
    }

    /** 需授权 / 礼赠类：SUBSCRIBE_* 、GIFT_GIVING_TASK。默认不做。 */
    static boolean isAuthOrGiftTask(String taskType) {
        if (taskType == null) {
            return false;
        }
        return taskType.startsWith("SUBSCRIBE") || "GIFT_GIVING_TASK".equals(taskType);
    }

    static String clipValue(String v) {
        if (v == null) {
            return "";
        }
        return v.length() > 80 ? v.substring(0, 80) + "..." : v;
    }

    /**
     * 从 feedFishInfo 找下一条可喂的喂鱼档位（feedNumLeft&gt;0 且对应当日次数未达上限），
     * 返回 feedFishDetailDTOList 里的条目（含 interactType / feedType）。
     * COMMON_FEED_FISH 受 commonFedNum/commonFeedLimit 限制，FEED_FISH 受 farmFedNum/farmFeedLimit 限制。
     */
    static JSONObject nextFeedItem(JSONObject feedFishInfo) {
        if (feedFishInfo == null) {
            return null;
        }
        JSONArray list = feedFishInfo.optJSONArray("feedFishDetailDTOList");
        if (list == null) {
            return null;
        }
        int commonFed = feedFishInfo.optInt("commonFedNum", 0);
        int commonLimit = feedFishInfo.optInt("commonFeedLimit", 0);
        int farmFed = feedFishInfo.optInt("farmFedNum", 0);
        int farmLimit = feedFishInfo.optInt("farmFeedLimit", 0);
        for (int i = 0; i < list.length(); i++) {
            JSONObject it = list.optJSONObject(i);
            if (it == null || it.optInt("feedNumLeft", 0) <= 0) {
                continue;
            }
            String interactType = it.optString("interactType", "");
            if ("COMMON_FEED_FISH".equals(interactType)) {
                if (commonLimit <= 0 || commonFed < commonLimit) {
                    return it;
                }
            } else if ("FEED_FISH".equals(interactType)) {
                if (farmLimit <= 0 || farmFed < farmLimit) {
                    return it;
                }
            }
        }
        return null;
    }

    /** freeFishInfo：未满(bFull=false) 且 freeNum < freeNumLimit、且有放生鱼道具(freePropNum>0) 才可放生。 */
    static boolean canFreeFish(JSONObject freeFishInfo) {
        if (freeFishInfo == null || freeFishInfo.optBoolean("bFull", false)) {
            return false;
        }
        if (freeFishInfo.optInt("freePropNum", 0) <= 0) {
            return false;
        }
        return freeFishInfo.optInt("freeNum", 0) < freeFishInfo.optInt("freeNumLimit", 0);
    }

    static JSONObject parseObj(String resp) {
        if (resp == null || resp.isEmpty()) {
            return null;
        }
        try {
            return new JSONObject(resp);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 从 queryCottageOutside / queryBlessArtifactInfo 响应中取池塘 nftId：
     * queryCottageOutside 的池塘信息在 pondInfo.growInfo.nftId；
     * queryBlessArtifactInfo 在 blessArtifactInfo.growInfo.nftId（也兼容顶层 growInfo）。
     */
    static String parsePondNftId(String resp) {
        if (!isBizSuccess(resp)) {
            return "";
        }
        try {
            JSONObject jo = new JSONObject(resp);
            JSONObject grow = jo.optJSONObject("growInfo");
            if (grow != null) {
                String id = grow.optString("nftId", "");
                if (!id.isEmpty()) {
                    return id;
                }
            }
            JSONObject pond = jo.optJSONObject("pondInfo");
            if (pond != null) {
                grow = pond.optJSONObject("growInfo");
                if (grow != null) {
                    String id = grow.optString("nftId", "");
                    if (!id.isEmpty()) {
                        return id;
                    }
                }
            }
            JSONObject info = jo.optJSONObject("blessArtifactInfo");
            if (info != null) {
                grow = info.optJSONObject("growInfo");
                if (grow != null) {
                    return grow.optString("nftId", "");
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    static JSONArray firstArray(JSONObject jo, String... keys) {
        for (String k : keys) {
            JSONArray a = jo.optJSONArray(k);
            if (a != null && a.length() > 0) {
                return a;
            }
        }
        return null;
    }

    static String readGenderFromObject(Object obj) {
        if (obj == null) {
            return "";
        }
        // MyAccountInfoModel.gender 为 public 字段（反编译确认），优先直接读取
        try {
            Object v = XposedHelpers.getObjectField(obj, "gender");
            String g = normalizeGender(v == null ? null : String.valueOf(v));
            if (!g.isEmpty()) {
                return g;
            }
        } catch (Throwable ignored) {
        }
        for (String method : new String[]{"getGender", "getSex", "gender", "sex"}) {
            String g = normalizeGender(readStringField(obj, method));
            if (!g.isEmpty()) {
                return g;
            }
        }
        try {
            for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    String name = f.getName().toLowerCase(Locale.ROOT);
                    if ("gender".equals(name) || "sex".equals(name) || name.endsWith("gender")) {
                        f.setAccessible(true);
                        String g = normalizeGender(String.valueOf(f.get(obj)));
                        if (!g.isEmpty()) {
                            return g;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    static String readStringField(Object obj, String method) {
        if (obj == null) {
            return "";
        }
        try {
            Object v = XposedHelpers.callMethod(obj, method);
            return v == null ? "" : String.valueOf(v);
        } catch (Throwable ignored) {
            return "";
        }
    }

    static String normalizeGender(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim().toLowerCase(Locale.ROOT);
        if ("f".equals(s) || "female".equals(s) || s.contains("女")) {
            return "f";
        }
        if ("m".equals(s) || "male".equals(s) || s.contains("男")) {
            return "m";
        }
        return "";
    }

    /**
     * 点水面提交的 alipayAvatar 对齐 H5 抓包格式：好友头像取 160x160 缩略图、http 协议
     * （手动成功请求为 http://tfs.alipayobjects.com/images/partner/xxx_160X160）。
     * 不改写非支付宝域名头像，避免拼出无效地址。
     */
    static String normalizePlayAvatar(String url) {
        if (url == null || url.isEmpty()) {
            return "";
        }
        String s = url;
        if (s.startsWith("https://tfs.alipayobjects.com/")) {
            s = "http://" + s.substring("https://".length());
        } else if (s.startsWith("https://tfs.alipay.com/")) {
            s = "http://" + s.substring("https://".length());
        }
        if ((s.startsWith("http://tfs.alipayobjects.com/") || s.startsWith("http://tfs.alipay.com/"))
                && !s.contains("_160X160")) {
            s = s + "_160X160";
        }
        return s;
    }

    /**
     * 好友家喂鱼选鱼食档位：interactionRule 的 small/middle/bigFeedNumCount（及限时档位）>0 即可用，
     * 优先普通 SMALL/MIDDLE/BIG（抓包手动喂鱼用 SMALL）。
     */
    static String pickGuestFeedFoodType(JSONObject rule) {
        if (rule == null) {
            return "";
        }
        if (rule.optInt("smallFeedNumCount", 0) > 0) {
            return "SMALL";
        }
        if (rule.optInt("middleFeedNumCount", 0) > 0) {
            return "MIDDLE";
        }
        if (rule.optInt("bigFeedNumCount", 0) > 0) {
            return "BIG";
        }
        if (rule.optInt("smallTimeLimitedFeedNumCount", 0) > 0) {
            return "SMALL_TIME_LIMIT";
        }
        if (rule.optInt("middleTimeLimitedFeedNumCount", 0) > 0) {
            return "MIDDLE_TIME_LIMIT";
        }
        if (rule.optInt("bigTimeLimitedFeedNumCount", 0) > 0) {
            return "BIG_TIME_LIMIT";
        }
        return "";
    }

    /**
     * 按 interactionRule.goodWillTimes（奖励档次数数组）与 curTimes 算到下一档还差几次；
     * 缺少 goodWillTimes 时按法器类型用兜底次数（木鱼 45 次、念珠 1 次）；已过全部档位返回 0。
     */
    static int nextMilestoneDelta(JSONObject rule, String type) {
        if (rule != null) {
            int curTimes = rule.optInt("curTimes", 0);
            JSONArray times = rule.optJSONArray("goodWillTimes");
            if (times != null && times.length() > 0) {
                for (int i = 0; i < times.length(); i++) {
                    int t = times.optInt(i, 0);
                    if (t > curTimes) {
                        return t - curTimes;
                    }
                }
                return 0;
            }
        }
        return "ROSARY".equals(type) ? DEFAULT_MEDITATION_ROSARY_PLAY_TIMES : DEFAULT_MEDITATION_MUYU_PLAY_TIMES;
    }
}
