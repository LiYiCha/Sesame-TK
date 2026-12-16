package fansirsqi.xposed.sesame.hook.rpc.debug;

import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;

import fansirsqi.xposed.sesame.hook.RequestManager;
import fansirsqi.xposed.sesame.task.reserve.ReserveRpcCall;
import fansirsqi.xposed.sesame.util.GlobalThreadPools;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.ResUtil;
import fansirsqi.xposed.sesame.util.ThreadUtil;
import fansirsqi.xposed.sesame.util.ToastUtil;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Iterator;

public class DebugRpc {
    private static final String TAG = DebugRpc.class.getCanonicalName();
    //----------------------------------------------------------
    private Context context;

    public DebugRpc() {
    }

    public DebugRpc(Context context) {
        this.context = context;
        if (context == null) {
            Log.error("DebugRpc: Context is null in constructor");
        }
    }

    private static final int MAX_IPC_RESULT_CHARS = 120_000;

    private String safeIpcResult(String raw) {
        if (raw == null) return "";
        if (raw.length() <= MAX_IPC_RESULT_CHARS) return raw;
        return raw.substring(0, MAX_IPC_RESULT_CHARS)
                + "\n\n[已截断：原始响应共 " + raw.length() + " 字符，超过 IPC 安全传输阈值，完整内容请查看调试日志]";
    }

    public void sendResult(String result) {
        sendResult(result, -1);
    }

    public void sendResult(String result, int requestId) {
        if (context == null) {
            Log.error(TAG, "sendResult skipped: context is null");
            return;
        }
        Intent intent = new Intent("com.eg.android.AlipayGphone.sesame.rpcresponse");
        intent.setPackage("fansirsqi.xposed.sesame");
        intent.putExtra("result", safeIpcResult(result));
        intent.putExtra("requestId", requestId);
        context.sendBroadcast(intent);
        new Handler(Looper.getMainLooper()).post(() -> {
            try {
                ToastUtil.makeText("Rpc--自定义响应广播成功", 1).show();
            } catch (Throwable ignored) { }
        });
    }
    //----------------------------------------------------------
    public String getName() {
        return "Rpc测试";
    }
    public void start(String broadcastFun, String broadcastData, String testType) {
        start(broadcastFun, broadcastData, testType, -1);
    }
    public void start(String broadcastFun, String broadcastData, String testType, int requestId) {
        GlobalThreadPools.INSTANCE.execute(() -> {
            try {
                switch (testType != null ? testType : "") {
                    case "Rpc":
                        String s = ReserveRpcCall.queryPost(broadcastFun, broadcastData);
                        Log.debugForce("收到测试消息:\n方法:" + broadcastFun + "\n数据:" + broadcastData + "\n结果:" + s);
                        sendResult(s, requestId);
                        break;

                    case "getNewTreeItems": // 获取新树上苗🌱信息
                        getNewTreeItems();
                        break;
                    case "getTreeItems": // 🔍查询树苗余量
                        getTreeItems();
                        break;
                    case "queryAreaTrees":
                        queryAreaTrees();
                        break;
                    case "getUnlockTreeItems":
                        getUnlockTreeItems();
                        break;
                    case "walkGrid": // 走格子
                        walkGrid();
                        break;
                    default:
                        Log.debug("未知的测试类型: " + testType);
                        break;
                }
            } catch (Throwable t) {
                Log.printStackTrace(TAG, t);
                sendResult("请求执行异常: " + t.getMessage());
            }
        });
    }

    private String test(String fun, String data) {
        return RequestManager.requestString(fun, data);
    }
    public String queryEnvironmentCertDetailList(String alias, int pageNum, String targetUserID) {
        return DebugRpcCall.queryEnvironmentCertDetailList(alias, pageNum, targetUserID);
    }
    public String sendTree(String certificateId, String friendUserId) {
        return DebugRpcCall.sendTree(certificateId, friendUserId);
    }
    private void getNewTreeItems() {
        try {
            String s = ReserveRpcCall.queryTreeItemsForExchange();
            JSONObject jo = new JSONObject(s);
            if (ResUtil.checkResultCode(jo)) {
                JSONArray ja = jo.getJSONArray("treeItems");
                for (int i = 0; i < ja.length(); i++) {
                    jo = ja.getJSONObject(i);
                    if (!jo.has("projectType")) continue;
                    if (!"TREE".equals(jo.getString("projectType"))) continue;
                    if (!"COMING".equals(jo.getString("applyAction"))) continue;
                    String projectId = jo.getString("itemId");
                    queryTreeForExchange(projectId);
                }
            } else {
                Log.runtime(TAG, jo.optString("resultDesc"));
            }
        } catch (Throwable t) {
            Log.runtime(TAG, "getTreeItems err:");
            Log.printStackTrace(TAG, t);
        }
    }
    /**
     * 查询特定项目下可交换树木的信息。
     *
     * @param projectId 项目ID
     */
    private void queryTreeForExchange(String projectId) {
        try {
            // 调用RPC方法查询树木交换信息
            String response = ReserveRpcCall.queryTreeForExchange(projectId);
            JSONObject jo = new JSONObject(response);
            // 检查RPC调用结果码是否为"SUCCESS"，表示成功
            if (ResUtil.checkResultCode(jo)) {
                // 获取可交换树木的信息
                JSONObject exchangeableTree = jo.getJSONObject("exchangeableTree");
                // 获取当前预算
                int currentBudget = exchangeableTree.getInt("currentBudget");
                // 获取区域信息
                String region = exchangeableTree.getString("region");
                // 获取树木名称
                String treeName = exchangeableTree.getString("treeName");
                // 默认提示信息为"不可合种"
                String tips = "不可合种";
                // 检查是否可以合种，如果可以，则更新提示信息
                if (exchangeableTree.optBoolean("canCoexchange", false)) {
                    // 获取合种类型信息
                    String coexchangeTypeIdList = exchangeableTree.getJSONObject("extendInfo").getString("cooperate_template_id_list");
                    tips = "可以合种-合种类型：" + coexchangeTypeIdList;
                }
                // 记录查询结果
                Log.debug("新树上苗🌱[" + region + "-" + treeName + "]#" + currentBudget + "株-" + tips);
            } else {
                // 如果RPC调用失败，记录错误描述和项目ID
                // 注意：这里应该记录projectId而不是s（响应字符串）
                Log.runtime(jo.getString("resultDesc") + " projectId: " + projectId);
            }
        } catch (JSONException e) {
            // 处理JSON解析异常
            Log.runtime(TAG, "JSON解析错误:");
            Log.printStackTrace(TAG, e);
        } catch (Throwable t) {
            // 处理其他可能的异常
            Log.runtime(TAG, "查询树木交换信息过程中发生错误:");
            Log.printStackTrace(TAG, t);
        }
    }
    /**
     * 获取可交换的树木项目列表，并对每个可用的项目查询当前预算。
     */
    private void getTreeItems() {
        try {
            // 调用RPC方法查询可交换的树木项目列表
            String response = ReserveRpcCall.queryTreeItemsForExchange();
            JSONObject jo = new JSONObject(response);
            // 检查RPC调用结果码是否为"SUCCESS"，表示成功
            if (ResUtil.checkResultCode(jo)) {
                // 获取树木项目列表
                JSONArray ja = jo.getJSONArray("treeItems");
                // 遍历项目列表
                for (int i = 0; i < ja.length(); i++) {
                    // 获取单个项目信息
                    jo = ja.getJSONObject(i);
                    // 如果项目信息中不包含"projectType"字段，则跳过当前项目
                    if (!jo.has("projectType")) continue;
                    // 如果项目的应用操作不是"AVAILABLE"，则跳过当前项目
                    if (!"AVAILABLE".equals(jo.getString("applyAction"))) continue;
                    // 获取项目ID和项目名称
                    String projectId = jo.getString("itemId");
                    String itemName = jo.getString("itemName");
                    // 对当前项目查询当前预算
                    getTreeCurrentBudget(projectId, itemName);
                    // 在查询每个项目后暂停100毫秒
                    ThreadUtil.sleep(100);
                }
            } else {
                // 如果RPC调用失败，记录错误描述
                Log.runtime(TAG, jo.getString("resultDesc"));
            }
        } catch (JSONException e) {
            // 处理JSON解析异常
            Log.runtime(TAG, "JSON解析错误:");
            Log.printStackTrace(TAG, e);
        } catch (Throwable t) {
            // 处理其他可能的异常
            Log.runtime(TAG, "获取树木项目列表过程中发生错误:");
            Log.printStackTrace(TAG, t);
        }
    }
    /**
     * 树苗查询
     *
     * @param projectId 项目ID
     * @param treeName  树木名称
     */
    private void getTreeCurrentBudget(String projectId, String treeName) {
        try {
            // 调用RPC方法查询树木交换信息
            String response = ReserveRpcCall.queryTreeForExchange(projectId);
            JSONObject jo = new JSONObject(response);
            // 检查RPC调用结果码是否为"SUCCESS"，表示成功
            if (ResUtil.checkResultCode(jo)) {
                // 获取可交换树木的信息
                JSONObject exchangeableTree = jo.getJSONObject("exchangeableTree");
                // 获取当前预算
                int currentBudget = exchangeableTree.getInt("currentBudget");
                // 获取区域信息
                String region = exchangeableTree.getString("region");
                // 记录树木查询结果
                Log.debug("树苗查询🌱[" + region + "-" + treeName + "]#剩余:" + currentBudget);
            } else {
                // 如果RPC调用失败，记录错误描述和项目ID
                Log.runtime(jo.getString("resultDesc") + " projectId: " + projectId);
            }
        } catch (JSONException e) {
            // 处理JSON解析异常
            Log.runtime(TAG, "JSON解析错误:");
            Log.printStackTrace(TAG, e);
        } catch (Throwable t) {
            // 处理其他可能的异常
            Log.runtime(TAG, "查询树木交换信息过程中发生错误:");
            Log.printStackTrace(TAG, t);
        }
    }
    /**
     * 模拟网格行走过程，处理行走中的事件，如完成迷你游戏和广告任务。
     */
    private void walkGrid() {
        try {
            // 调用RPC方法模拟网格行走
            String s = DebugRpcCall.walkGrid();
            JSONObject jo = new JSONObject(s);
            // 检查RPC调用是否成功
            if (jo.getBoolean("success")) {
                JSONObject data = jo.getJSONObject("data");
                // 检查是否有地图奖励
                if (!data.has("mapAwards")) return;
                JSONArray mapAwards = data.getJSONArray("mapAwards");
                JSONObject mapAward = mapAwards.getJSONObject(0);
                // 检查是否有迷你游戏信息
                if (mapAward.has("miniGameInfo")) {
                    JSONObject miniGameInfo = mapAward.getJSONObject("miniGameInfo");
                    String gameId = miniGameInfo.getString("gameId");
                    String key = miniGameInfo.getString("key");
                    // 模拟等待迷你游戏完成
                    ThreadUtil.sleep(4000L);
                    // 调用RPC方法完成迷你游戏
                    jo = new JSONObject(DebugRpcCall.miniGameFinish(gameId, key));
                    // 检查迷你游戏是否完成成功
                    if (jo.getBoolean("success")) {
                        JSONObject miniGamedata = jo.getJSONObject("data");
                        // 检查是否有广告任务信息
                        if (miniGamedata.has("adVO")) {
                            JSONObject adVO = miniGamedata.getJSONObject("adVO");
                            // 检查是否有广告业务编号
                            if (adVO.has("adBizNo")) {
                                String adBizNo = adVO.getString("adBizNo");
                                // 调用RPC方法完成广告任务
                                jo = new JSONObject(DebugRpcCall.taskFinish(adBizNo));
                                // 检查广告任务是否完成成功
                                if (jo.getBoolean("success")) {
                                    // 查询广告任务是否真的完成
                                    jo = new JSONObject(DebugRpcCall.queryAdFinished(adBizNo, "NEVERLAND_DOUBLE_AWARD_AD"));
                                    // 检查查询结果是否成功
                                    if (jo.getBoolean("success")) {
                                        Log.farm("完成双倍奖励🎁");
                                    }
                                }
                            }
                        }
                    }
                }
                // 获取剩余行走次数
                int leftCount = data.getInt("leftCount");
                // 如果还有剩余次数，继续行走
                if (leftCount > 0) {
                    ThreadUtil.sleep(3000L);
                    walkGrid(); // 递归调用，继续行走
                }
            } else {
                // 如果RPC调用失败，记录错误信息
                Log.runtime(jo.getString("errorMsg") + s);
            }
        } catch (JSONException e) {
            // 处理JSON解析异常
            Log.runtime(TAG, "JSON解析错误:");
            Log.printStackTrace(TAG, e);
        } catch (Throwable t) {
            // 处理其他可能的异常
            Log.runtime(TAG, "行走网格过程中发生错误:");
            Log.printStackTrace(TAG, t);
        }
    }
    private void queryAreaTrees() {
        try {
            JSONObject jo = new JSONObject(ReserveRpcCall.queryAreaTrees());
            if (!ResUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONObject areaTrees = jo.getJSONObject("areaTrees");
            JSONObject regionConfig = jo.getJSONObject("regionConfig");
            Iterator<String> regionKeys = regionConfig.keys();
            while (regionKeys.hasNext()) {
                String regionKey = regionKeys.next();
                if (!areaTrees.has(regionKey)) {
                    JSONObject region = regionConfig.getJSONObject(regionKey);
                    String regionName = region.optString("regionName");
                    Log.debug("未解锁地区🗺️[" + regionName + "]");
                }
            }
        } catch (Throwable t) {
            Log.runtime(TAG, "queryAreaTrees err:");
            Log.printStackTrace(TAG, t);
        }
    }
    private void getUnlockTreeItems() {
        try {
            JSONObject jo = new JSONObject(ReserveRpcCall.queryTreeItemsForExchange("", "project"));
            if (!ResUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONArray ja = jo.getJSONArray("treeItems");
            for (int i = 0; i < ja.length(); i++) {
                jo = ja.getJSONObject(i);
                if (!jo.has("projectType"))
                    continue;
                int certCountForAlias = jo.optInt("certCountForAlias", -1);
                if (certCountForAlias == 0) {
                    String itemName = jo.optString("itemName");
                    String region = jo.optString("region");
                    String organization = jo.optString("organization");
                    Log.debug("未解锁项目🐘[" + region + "-" + itemName + "]#" + organization);
                }
            }
        } catch (Throwable t) {
            Log.runtime(TAG, "getUnlockTreeItems err:");
            Log.printStackTrace(TAG, t);
        }
    }
}
