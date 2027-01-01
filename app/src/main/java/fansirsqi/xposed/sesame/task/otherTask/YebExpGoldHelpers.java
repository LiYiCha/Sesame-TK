package fansirsqi.xposed.sesame.task.otherTask;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 余额宝体验金任务指纹、状态归一化与属性提取纯静态工具。
 */
final class YebExpGoldHelpers {

    private YebExpGoldHelpers() {
    }

    static String buildFingerprint(String title, String link, String prizeKey) {
        String titleKey = title.trim().replaceAll("\\s+", " ");
        if (!link.isEmpty() || !prizeKey.isEmpty()) {
            return titleKey + "|" + link + "|" + prizeKey;
        }
        return titleKey;
    }

    static int getTaskScore(JSONObject task) {
        int score = 0;
        if (!getTaskTitle(task, "").isEmpty()) score += 4;
        if (!getTaskLink(task).isEmpty()) score += 3;
        if (!getButtonText(task).isEmpty()) score += 2;
        if (!runStatus(task).isEmpty()) score += 2;
        if (!getPrizeIds(task).isEmpty()) score += 2;
        if (task.optJSONObject("taskExtProps") != null || task.optJSONObject("prizeData") != null) score += 1;
        return score;
    }

    static boolean hasTrackableStatus(JSONObject task) {
        return task.has("simplifiedStatus") || !task.optString("taskProcessStatus").isEmpty();
    }

    static String runStatus(JSONObject task) {
        String simplified = task.optString("simplifiedStatus").trim().toLowerCase();
        if (!simplified.isEmpty()) return simplified;
        switch (task.optString("taskProcessStatus").trim().toUpperCase()) {
            case "RECEIVE_SUCCESS":
            case "HAS_RECEIVED":
            case "RECEIVED":
            case "DONE":
            case "COMPLETE":
            case "COMPLETED":
            case "SUCCESS":
                return "complete";
            case "NOT_DONE":
            case "WAIT_COMPLETE":
            case "SIGNUP_COMPLETE":
            case "SIGNUP_COMPLETED":
            case "PROCESSING":
                return "not_done";
            case "NONE_SIGNUP":
            case "UN_SIGNUP":
            case "SIGNUP_EXPIRED":
                return "not_sign";
            default:
                return "";
        }
    }

    static boolean isTaskReceived(JSONObject task) {
        return "complete".equals(runStatus(task))
                || "RECEIVE_SUCCESS".equalsIgnoreCase(task.optString("taskProcessStatus"));
    }

    static boolean isSuccess(JSONObject jo) {
        if (jo == null) return false;
        return jo.optBoolean("success")
                || "100".equals(jo.optString("resultCode"))
                || "100000000".equals(jo.optString("code"));
    }

    static boolean isActionSuccess(JSONObject response) {
        if (response == null) return false;
        if (isSuccess(response)) return true;
        if (response.optInt("resultStatus", Integer.MIN_VALUE) == 1) return true;
        return hasSendSuccess(response);
    }

    static boolean hasSendSuccess(JSONObject response) {
        JSONArray resultObjList = response.optJSONArray("resultObj");
        if (resultObjList != null) {
            for (int i = 0; i < resultObjList.length(); i++) {
                JSONObject resultItem = resultObjList.optJSONObject(i);
                if (resultItem == null) continue;
                JSONArray prizeSendDetails = resultItem.optJSONArray("prizeSendDetails");
                if (prizeSendDetails == null) continue;
                for (int j = 0; j < prizeSendDetails.length(); j++) {
                    JSONObject detail = prizeSendDetails.optJSONObject(j);
                    if (detail != null && "SUCCESS".equalsIgnoreCase(detail.optString("sendStatus"))) {
                        return true;
                    }
                }
            }
        }
        JSONObject result = response.optJSONObject("result");
        JSONArray prizeSendOrderList = result == null ? null : result.optJSONArray("prizeSendOrderList");
        if (prizeSendOrderList != null) {
            for (int i = 0; i < prizeSendOrderList.length(); i++) {
                JSONObject prizeOrder = prizeSendOrderList.optJSONObject(i);
                if (prizeOrder != null && "SUCCESS".equalsIgnoreCase(prizeOrder.optString("sendStatus"))) {
                    return true;
                }
            }
        }
        return false;
    }

    static String getErrorDesc(JSONObject response) {
        if (response == null) return "null";
        String desc = response.optString("resultDesc");
        if (desc.isEmpty()) desc = response.optString("resultView");
        if (desc.isEmpty()) desc = response.optString("errorMessage");
        if (desc.isEmpty()) desc = response.optString("memo");
        if (desc.isEmpty()) desc = response.optString("desc");
        if (desc.isEmpty()) desc = response.optString("message");
        if (desc.isEmpty()) desc = response.toString();
        return desc;
    }

    static String getTaskTitle(JSONObject task, String defaultTitle) {
        if (task == null) return defaultTitle;
        String title = task.optString("title");
        if (title.isEmpty()) title = task.optString("taskMainTitle");
        if (title.isEmpty()) {
            JSONObject extProps = task.optJSONObject("taskExtProps");
            if (extProps != null) title = extProps.optString("title");
        }
        return title.isEmpty() ? defaultTitle : title;
    }

    static String getButtonText(JSONObject task) {
        if (task == null) return "";
        String text = task.optString("buttonText");
        if (text.isEmpty()) {
            JSONObject extProps = task.optJSONObject("taskExtProps");
            if (extProps != null) text = extProps.optString("buttonText");
        }
        return text;
    }

    static String getTaskLink(JSONObject task) {
        if (task == null) return "";
        String link = task.optString("link");
        if (link.isEmpty()) link = task.optString("taskGotoUrl");
        if (link.isEmpty()) {
            JSONObject extProps = task.optJSONObject("taskExtProps");
            if (extProps != null) link = extProps.optString("link");
        }
        return link.trim();
    }

    static String getPrizeIds(JSONObject task) {
        if (task == null) return "";
        List<String> ids = new ArrayList<>();
        JSONObject prizeData = task.optJSONObject("prizeData");
        if (prizeData != null) {
            JSONObject baseInfo = prizeData.optJSONObject("prizeBaseInfoDTO");
            if (baseInfo != null) {
                String id = baseInfo.optString("prizeId").trim();
                if (!id.isEmpty()) ids.add(id);
            }
        }
        JSONArray validList = task.optJSONArray("validPrizeIdList");
        if (validList != null) {
            for (int i = 0; i < validList.length(); i++) {
                String id = validList.optString(i).trim();
                if (!id.isEmpty() && !ids.contains(id)) ids.add(id);
            }
        }
        JSONArray prizeList = task.optJSONArray("prizeList");
        if (prizeList != null) {
            for (int i = 0; i < prizeList.length(); i++) {
                JSONObject p = prizeList.optJSONObject(i);
                if (p != null) {
                    String id = p.optString("prizeId").trim();
                    if (!id.isEmpty() && !ids.contains(id)) ids.add(id);
                }
            }
        }
        Collections.sort(ids);
        return String.join(",", ids);
    }

    static double optDouble(JSONObject jo, String key) {
        if (jo == null) return 0.0d;
        Object v = jo.opt(key);
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof String) {
            try {
                return Double.parseDouble((String) v);
            } catch (NumberFormatException ignored) {
            }
        }
        return 0.0d;
    }
}
