package fansirsqi.xposed.sesame.task.otherTask2;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;
import java.util.Set;

/**
 * MemberNew 无状态响应解析、限流检测与任务去重工具。
 */
final class MemberNewParsers {

    private MemberNewParsers() {
    }

    static boolean isResponseError1009(String resStr) {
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

    /**
     * 读取浏览类任务要求时长（单次封顶120秒）
     */
    static int readBrowseSeconds(JSONObject taskItem) {
        try {
            JSONObject config = taskItem.optJSONObject("taskConfigInfo");
            int s = config != null ? config.optInt("browseSeconds", 0) : 0;
            return Math.max(0, Math.min(s, 120));
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * 收集任务id用于分页去重
     */
    static void collectTaskIds(JSONArray taskArray, java.util.Set<Long> seenIds) {
        for (int i = 0; i < taskArray.length(); i++) {
            JSONObject taskItem = taskArray.optJSONObject(i);
            if (taskItem == null) continue;
            JSONObject config = taskItem.optJSONObject("taskConfigInfo");
            long id = config != null ? config.optLong("id", -1L) : -1L;
            if (id > 0) seenIds.add(id);
        }
    }

    /**
     * 按服务端字段解析浮球广告任务类型（对齐显式 adType / adTaskType / playType / openGuessPrice）
     */
    static String resolveFloatingBallAdType(JSONObject json, JSONObject root, JSONObject activeTaskInfo) {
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
}
