package fansirsqi.xposed.sesame.task.antMember.memberNew;

import org.json.JSONArray;
import org.json.JSONObject;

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
    static void collectTaskIds(JSONArray taskArray, Set<Long> seenIds) {
        for (int i = 0; i < taskArray.length(); i++) {
            JSONObject taskItem = taskArray.optJSONObject(i);
            if (taskItem == null) continue;
            JSONObject config = taskItem.optJSONObject("taskConfigInfo");
            long id = config != null ? config.optLong("id", -1L) : -1L;
            if (id > 0) seenIds.add(id);
        }
    }
}
