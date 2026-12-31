package fansirsqi.xposed.sesame.hook.broadcast;

import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;

import androidx.annotation.NonNull;

import java.util.Objects;

import fansirsqi.xposed.sesame.data.General;
import fansirsqi.xposed.sesame.hook.ExtendHandle;
import fansirsqi.xposed.sesame.hook.config.ConfigApplyManager;
import fansirsqi.xposed.sesame.hook.ipc.HostIpcContract;
import fansirsqi.xposed.sesame.hook.lifecycle.LifecycleManager;
import fansirsqi.xposed.sesame.hook.rpc.debug.DebugRpc;
import fansirsqi.xposed.sesame.hook.rpc.debug.RpcScheduleManager;
import fansirsqi.xposed.sesame.hook.scheduler.AlarmScheduler;
import fansirsqi.xposed.sesame.task.otherTask2.SeckillScheduler;
import fansirsqi.xposed.sesame.util.Files;
import fansirsqi.xposed.sesame.util.GlobalThreadPools;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.StringUtil;
import fansirsqi.xposed.sesame.util.XpFrameworkDetector;
import fansirsqi.xposed.sesame.util.maps.UserMap;

/**
 * 芝麻粒广播接收器
 * 负责处理应用内的广播消息
 */
public class SesameReceiver extends BroadcastReceiver {
    private static final String TAG = SesameReceiver.class.getSimpleName();

    // 回调接口
    private static BroadcastCallback callback;

    // 已注册的接收器实例，与 register/unregister 配对防止服务重建时重复注册泄漏
    private static volatile SesameReceiver registeredReceiver;

    /**
     * 广播回调接口
     */
    public interface BroadcastCallback {
        /**
         * 初始化处理器
         * @param force 是否强制初始化
         * @param reason 触发来源（broadcast_restart/broadcast_execute/wakeup_alarm）
         */
        void onInitHandler(boolean force, String reason);

        /**
         * 重新登录
         */
        void onReLogin();
    }

    /**
     * 设置广播回调
     */
    public static void setCallback(BroadcastCallback cb) {
        callback = cb;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        Log.debug("sesame 查看广播:" + action + " intent:" + intent);
        if (action != null) {
            switch (action) {
                case "com.eg.android.AlipayGphone.sesame.restart":
                    if (callback != null) {
                        callback.onInitHandler(true, "broadcast_restart");
                    }
                    break;
                case "com.eg.android.AlipayGphone.sesame.configApply":
                    // 配置热更新：原地更新配置并记录待运行模块，不启动任务
                    ConfigApplyManager.onConfigApply(intent);
                    break;
                case "com.eg.android.AlipayGphone.sesame.runChangedModules":
                    // 运行变更：仅启动待运行的模块
                    ConfigApplyManager.onRunChangedModules(intent);
                    break;
                case "com.eg.android.AlipayGphone.sesame.execute":
                    if (callback != null) {
                        callback.onInitHandler(false, "broadcast_execute");
                    }
                    break;
                case "com.eg.android.AlipayGphone.sesame.reLogin":
                    if (callback != null) {
                        callback.onReLogin();
                    }
                    break;
                case General.ACTION_STATUS_QUERY:
                    try {
                        Intent reply = new Intent(General.ACTION_STATUS_REPLY);
                        try {
                            reply.setPackage(General.MODULE_PACKAGE_NAME);
                            String env = XpFrameworkDetector.getEnvironmentSummary();
                            reply.putExtra("framework", XpFrameworkDetector.getFrameworkSummary());
                            reply.putExtra("xp_env", env);
                            Files.saveXpEnv(env);
                        } catch (Throwable ignored) {}
                        context.sendBroadcast(reply);
                    } catch (Throwable th) {
                        Log.debug(TAG, "sesame sendBroadcast status err:");
                        Log.printStackTrace(TAG, th);
                    }
                    break;
                case "com.eg.android.AlipayGphone.sesame.rpctest":
                    try {
                        String method = intent.getStringExtra("method");
                        String data = intent.getStringExtra("data");
                        String type = intent.getStringExtra("type");
                        int requestId = intent.getIntExtra("requestId", -1);
                        DebugRpc rpcInstance = new DebugRpc(context);
                        rpcInstance.start(method, data, type, requestId);
                    } catch (Throwable th) {
                        Log.debug(TAG, "sesame 测试RPC请求失败:");
                        Log.printStackTrace(TAG, th);
                    }
                    break;
                case "com.eg.android.AlipayGphone.sesame.themeOperation":
                    // 统一的主题操作广播
                    ExtendHandle.handleThemeOperation(intent);
                    break;
                case HostIpcContract.ACTION_ACCOUNT_BACKUP:
                    // 目标应用进程内免 Root 账号备份/恢复广播
                    ExtendHandle.handleAccountBackupOperation(context, intent);
                    break;
                case HostIpcContract.ACTION_ACCOUNT_SWITCH:
                    // 目标应用进程内手动读取/切换登录账号广播
                    ExtendHandle.handleAccountSwitchOperation(context, intent);
                    break;
                case "com.eg.android.AlipayGphone.sesame.rerun":
                    // 处理重新运行或继续运行逻辑
                    String actionType = intent.getStringExtra("actionType");
                    if (actionType == null) {
                        actionType = "continue"; // 默认为继续运行
                    }
                    ExtendHandle.handleReRun(actionType);
                    break;
                case "com.eg.android.AlipayGphone.sesame.memberOperation":
                    // 统一会员/秒杀操作
                    ExtendHandle.handleMemberOperation(context, intent);
                    break;
                case "com.eg.android.AlipayGphone.sesame.exactAlarm":
                    // 处理精确唤醒任务
                    String taskId = intent.getStringExtra("taskId");
                    if (taskId != null) {
                        if (taskId.startsWith("seckill_")) {
                            SeckillScheduler.executeSeckillById(context, taskId);
                        } else if (taskId.startsWith(RpcScheduleManager.ALARM_PREFIX)) {
                            RpcScheduleManager.executeTaskById(context, taskId);
                        } else {
                            AlarmScheduler.handleExactAlarmTrigger(taskId);
                            if (taskId.startsWith("WAKEUP_")) {
                                Log.debug(TAG, "⏰ 检测到内置兑换任务精确唤醒，以防内存丢失启动全局任务...");
                                if (callback != null) {
                                    callback.onInitHandler(false, "wakeup_alarm");
                                }
                            }
                        }
                    }
                    break;
                case RpcScheduleManager.ACTION_SYNC:
                    GlobalThreadPools.INSTANCE.execute(() -> RpcScheduleManager.syncTasks(context));
                    break;
                default:
                    Log.debug(TAG, "未知广播: " + action);
                    break;
            }
        }
    }

    /**
     * 注册广播接收器以监听支付宝相关动作
     *
     * @param context 应用程序上下文
     * @param callback 广播回调接口
     */
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    public static void register(Context context, BroadcastCallback callback) {
        try {
            setCallback(callback);
            IntentFilter intentFilter = getIntentFilter();
            SesameReceiver receiver = new SesameReceiver();
            registeredReceiver = receiver;

            // 根据Android SDK版本注册广播接收器
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                // 在Android 13及以上版本，注册广播接收器并指定其可以被其他应用发送的广播触发
                context.registerReceiver(receiver, intentFilter, Context.RECEIVER_EXPORTED);
            } else {
                // 在Android 13以下版本，注册广播接收器
                context.registerReceiver(receiver, intentFilter);
            }
            Log.debug("注册广播成功");
            Log.debug(TAG, "hook registerBroadcastReceiver successfully");
            GlobalThreadPools.INSTANCE.execute(() -> RpcScheduleManager.syncTasks(context));
        } catch (Throwable th) {
            Log.error("注册广播失败");
            Log.debug(TAG, "hook registerBroadcastReceiver err:");
            Log.printStackTrace(TAG, th);
        }
    }

    /**
     * 注销广播接收器，与 register 配对调用
     *
     * @param context 注册时使用的上下文
     */
    public static synchronized void unregister(Context context) {
        SesameReceiver receiver = registeredReceiver;
        registeredReceiver = null;
        if (receiver != null && context != null) {
            try {
                context.unregisterReceiver(receiver);
                Log.debug(TAG, "unregisterBroadcastReceiver successfully");
            } catch (Throwable th) {
                Log.debug(TAG, "unregisterBroadcastReceiver err:");
                Log.printStackTrace(TAG, th);
            }
        }
    }

    /**
     * 获取 IntentFilter
     */
    @NonNull
    private static IntentFilter getIntentFilter() {
        IntentFilter intentFilter = new IntentFilter();
        intentFilter.addAction("com.eg.android.AlipayGphone.sesame.restart"); // 重启支付宝服务的动作
        intentFilter.addAction("com.eg.android.AlipayGphone.sesame.configApply"); // 配置热更新
        intentFilter.addAction("com.eg.android.AlipayGphone.sesame.runChangedModules"); // 运行变更模块
        intentFilter.addAction("com.eg.android.AlipayGphone.sesame.execute"); // 执行特定命令的动作
        intentFilter.addAction("com.eg.android.AlipayGphone.sesame.reLogin"); // 重新登录支付宝的动作
        intentFilter.addAction(General.ACTION_STATUS_QUERY); // 查询支付宝状态的动作
        intentFilter.addAction("com.eg.android.AlipayGphone.sesame.rpctest"); // 调试RPC的动作
        intentFilter.addAction("com.eg.android.AlipayGphone.sesame.rpcresponse"); // 调试RPC的动作
        intentFilter.addAction("com.eg.android.AlipayGphone.sesame.rerun"); // 重新执行任务
        intentFilter.addAction("com.eg.android.AlipayGphone.sesame.exactAlarm"); // 精确唤醒任务
        intentFilter.addAction("com.eg.android.AlipayGphone.sesame.memberOperation"); // 统一会员/秒杀操作
        intentFilter.addAction("com.eg.android.AlipayGphone.sesame.themeOperation"); // 主题操作（导出/删除/更新，IPC广播）
        intentFilter.addAction(HostIpcContract.ACTION_ACCOUNT_BACKUP); // 账号数据备份/恢复（IPC广播）
        intentFilter.addAction(HostIpcContract.ACTION_ACCOUNT_SWITCH); // 手动账号切换（IPC广播）
        intentFilter.addAction(RpcScheduleManager.ACTION_SYNC); // 同步定时RPC任务
        return intentFilter;
    }
}
