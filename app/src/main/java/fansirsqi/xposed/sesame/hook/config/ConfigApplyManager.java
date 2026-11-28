package fansirsqi.xposed.sesame.hook.config;

import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.text.TextUtils;

import com.fasterxml.jackson.core.type.TypeReference;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import fansirsqi.xposed.sesame.data.Config;
import fansirsqi.xposed.sesame.hook.Toast;
import fansirsqi.xposed.sesame.hook.context.AppContext;
import fansirsqi.xposed.sesame.hook.lifecycle.LifecycleManager;
import fansirsqi.xposed.sesame.hook.scheduler.AlarmScheduler;
import fansirsqi.xposed.sesame.hook.scheduler.TaskScheduler;
import fansirsqi.xposed.sesame.model.BaseModel;
import fansirsqi.xposed.sesame.model.Model;
import fansirsqi.xposed.sesame.task.ModelTask;
import fansirsqi.xposed.sesame.task.TaskCommon;
import fansirsqi.xposed.sesame.task.otherTask2.SeckillScheduler;
import fansirsqi.xposed.sesame.util.JsonUtil;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.maps.UserMap;

/**
 * 配置更新管理器（运行于 hook 进程）
 *
 * 设置页关闭「保存后自动运行」时，保存后发送 sesame.configApply：
 * 在独立单线程中串行执行配置原地更新 -> 联动基础模块 -> 关闭模块停止 ->
 * 新开启模块补 prepare/boot，不启动任何任务。
 *
 * 用户在设置页选择要运行的模块后发送 sesame.runChangedModules（携带 models 列表），
 * 这里只启动被选中的模块，未选中的模块完全不受影响。
 */
public final class ConfigApplyManager {
    private static final String TAG = "ConfigApplyManager";

    /** 模块启动完成后回传，设置页据此移除待运行项 */
    public static final String ACTION_RUN_CHANGED_ACK = "com.eg.android.AlipayGphone.sesame.runChangedAck";

    /** 串行执行线程：apply 与 run 按到达顺序执行，天然避免并发修改配置 */
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "SesameConfigApply");
        t.setDaemon(true);
        return t;
    });

    private static final Object LOCK = new Object();

    /** 已应用的最新版本，用于 version 去重 */
    private static volatile long lastAppliedVersion = 0L;

    /** 正在执行配置更新/运行模块：与 TaskScheduler 的定时全量调度互斥 */
    private static final AtomicBoolean applying = new AtomicBoolean(false);

    private ConfigApplyManager() {
    }

    public static boolean isApplying() {
        return applying.get();
    }

    /**
     * 处理配置更新广播
     */
    public static void onConfigApply(Intent intent) {
        if (intent == null) {
            return;
        }
        final String userId = intent.getStringExtra("userId");
        final long version = intent.getLongExtra("version", 0L);
        final String changedJson = intent.getStringExtra("changedJson");
        EXECUTOR.execute(() -> {
            applying.set(true);
            try {
                // 与 LifecycleManager 的初始化/销毁互斥，避免在初始化过程中读写模型
                synchronized (LifecycleManager.class) {
                    applyConfig(userId, version, changedJson);
                }
            } catch (Throwable t) {
                // 配置已由设置页写入磁盘，这里不再回退全量重载，
                // 避免“保存后自动全量运行”，等下一次正常初始化时读取新配置即可
                Log.printStackTrace(TAG, "配置更新失败，已保存的配置将在下次初始化生效", t);
            } finally {
                applying.set(false);
            }
        });
    }

    /**
     * 处理「运行修改的模块」广播：models 为逗号分隔的 modelCode，只运行这些模块
     */
    public static void onRunChangedModules(Intent intent) {
        if (intent == null) {
            return;
        }
        final String userId = intent.getStringExtra("userId");
        final long version = intent.getLongExtra("version", 0L);
        // 手动单次运行不强制重启正在执行的任务；变更模块补跑仍使用重启语义
        final boolean manual = intent.getBooleanExtra("manual", false);
        final List<String> modelCodes = parseModels(intent.getStringExtra("models"));
        EXECUTOR.execute(() -> {
            applying.set(true);
            try {
                // 与 LifecycleManager 的初始化/销毁互斥，避免在初始化过程中启动任务
                synchronized (LifecycleManager.class) {
                    // 广播乱序兜底：本轮配置尚未应用时先应用，再运行
                    if (version > 0 && version > lastAppliedVersion) {
                        applyConfigInternal(userId, version, null);
                    }
                    List<String> submitted = runModels(userId, modelCodes, manual);
                    sendRunAck(userId, submitted);
                }
            } catch (Throwable t) {
                Log.printStackTrace(TAG, "运行模块失败", t);
            } finally {
                applying.set(false);
            }
        });
    }

    private static void applyConfig(String userId, long version, String changedJson) {
        if (!applyConfigInternal(userId, version, changedJson)) {
            return;
        }
        Toast.show("已保存（未运行）");
    }

    /**
     * 执行配置更新
     *
     * @return 是否真正执行了应用流程
     */
    private static boolean applyConfigInternal(String userId, long version, String changedJson) {
        synchronized (LOCK) {
            if (version > 0 && version <= lastAppliedVersion) {
                Log.runtime(TAG, "忽略重复的配置更新 version=" + version);
                return false;
            }
            if (!LifecycleManager.isInit()) {
                // 不触发全量初始化：初始化会顺带启动全部任务，违背“保存后不自动运行”的约定。
                // 配置已落盘，下一次正常初始化时会自然读取生效。
                Log.runtime(TAG, "模块尚未初始化，配置将在下次初始化时生效");
                return false;
            }
            String currentUid = UserMap.getCurrentUid();
            if (userId != null && !userId.equals(currentUid)) {
                // 配置属于其他账号：保留磁盘配置，等该账号登录时再加载，避免误重载当前账号的全部任务
                Log.runtime(TAG, "配置用户与当前用户不一致，配置将在对应账号登录时生效");
                return false;
            }
            Map<String, List<String>> changed = parseChanged(changedJson);
            if (changed == null || changed.isEmpty()) {
                // 无法拿到设置页 diff（广播乱序兜底/解析失败）时，用当前内存与磁盘配置自行比较
                changed = Config.diffWithSavedConfig(userId);
            }
            // 快照旧开关状态，用于识别新开启/新关闭的模块
            Map<String, Boolean> oldEnable = new HashMap<>();
            for (Model model : Model.getModelArray()) {
                if (model != null) {
                    oldEnable.put(model.getClass().getSimpleName(), model.isEnable());
                }
            }

            Config.load(userId);
            // 配置真正加载成功后才记为已应用，避免跳过/失败时后续同版本请求不再重试
            if (version > 0) {
                lastAppliedVersion = version;
            }

            BaseModel baseModel = Model.getModel(BaseModel.class);
            if (baseModel == null || !baseModel.isEnable()) {
                // 总开关关闭：与原来的保存逻辑保持一致，停掉执行器与全部任务并卸载配置，
                // 由下一次初始化重新按配置决定是否恢复，避免定时调度把任务重新拉起
                Log.runtime(TAG, "芝麻粒总开关已关闭，停止全部任务");
                Toast.show("芝麻粒已禁用，已停止全部任务");
                try {
                    LifecycleManager.destroyHandler(true);
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "停止全部任务失败", t);
                }
                return false;
            }

            if (changed.containsKey("BaseModel")) {
                syncBaseModel();
            }

            int newlyEnabled = 0;
            int disabled = 0;
            for (Model model : Model.getModelArray()) {
                if (model == null) {
                    continue;
                }
                String modelCode = model.getClass().getSimpleName();
                boolean wasEnabled = Boolean.TRUE.equals(oldEnable.get(modelCode));
                boolean nowEnabled = model.isEnable();

                if (wasEnabled && !nowEnabled) {
                    // 关闭的模块：停止其任务
                    if (model instanceof ModelTask) {
                        try {
                            ((ModelTask) model).stopTask();
                        } catch (Throwable t) {
                            Log.printStackTrace(TAG, "停止模块失败: " + modelCode, t);
                        }
                    }
                    disabled++;
                    continue;
                }

                if (!wasEnabled && nowEnabled) {
                    // 新开启的模块：补齐执行环境（任务模块 prepare，普通模块 boot）
                    try {
                        model.prepare();
                    } catch (Throwable t) {
                        Log.printStackTrace(TAG, "prepare 模块失败: " + modelCode, t);
                    }
                    try {
                        model.boot(AppContext.getClassLoader());
                    } catch (Throwable t) {
                        Log.printStackTrace(TAG, "boot 模块失败: " + modelCode, t);
                    }
                    newlyEnabled++;
                }
            }

            Log.runtime(TAG, "配置更新完成: 新开启=" + newlyEnabled + ", 关闭=" + disabled);
            return true;
        }
    }

    /**
     * 运行用户选中的模块（只运行这些模块，其余模块完全不受影响）
     *
     * @param manual true=设置页手动单次运行，运行中的模块跳过；false=变更模块补跑，运行中则重启
     */
    private static List<String> runModels(String userId, List<String> modelCodes, boolean manual) {
        if (modelCodes == null || modelCodes.isEmpty()) {
            Log.runtime(TAG, "未指定要运行的模块");
            Toast.show("未指定要运行的模块");
            return Collections.emptyList();
        }
        if (TaskScheduler.isStopped()) {
            Log.runtime(TAG, "任务已被用户停止，跳过运行模块");
            Toast.show("任务已停止，未运行模块");
            return Collections.emptyList();
        }
        if (!LifecycleManager.isInit()) {
            // 未初始化时不能只运行选中模块；回退全量初始化会误跑全部任务，这里直接跳过
            Log.runtime(TAG, "模块尚未初始化，暂不运行选中模块");
            Toast.show("模块尚未初始化，暂未运行");
            return Collections.emptyList();
        }
        String currentUid = UserMap.getCurrentUid();
        if (userId != null && !userId.equals(currentUid)) {
            Log.runtime(TAG, "运行模块的用户与当前用户不一致，忽略");
            return Collections.emptyList();
        }
        Model baseModel = Model.getModel(BaseModel.class);
        if (baseModel == null || !baseModel.isEnable()) {
            Log.runtime(TAG, "芝麻粒已禁用，跳过运行模块");
            Toast.show("芝麻粒已禁用，未运行模块");
            return Collections.emptyList();
        }

        int submitted = 0;
        int skippedRunning = 0;
        int skippedDisabled = 0;
        List<String> submittedCodes = new ArrayList<>();
        for (String modelCode : modelCodes) {
            if (TaskScheduler.isStopped()) {
                break;
            }
            Model model = findModel(modelCode);
            if (!(model instanceof ModelTask)) {
                continue;
            }
            ModelTask task = (ModelTask) model;
            // 运行前重新校验模块开关（以 hook 进程已保存的配置为准）
            if (!task.isEnable()) {
                skippedDisabled++;
                continue;
            }
            if (task.isTaskRunning()) {
                if (manual) {
                    // 手动单次运行不打断正在执行的任务
                    skippedRunning++;
                    continue;
                }
                // 变更模块补跑：当前卡在旧协程/旧配置上，停旧后等其真正退出再启动
                try {
                    task.safeRestartTask(1);
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "重启模块失败: " + modelCode, t);
                    continue;
                }
            } else {
                try {
                    task.startTask(false, 1);
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, "启动模块失败: " + modelCode, t);
                    continue;
                }
            }
            submitted++;
            submittedCodes.add(modelCode);
        }
        Log.runtime(TAG, "运行模块完成，已提交 " + submitted + " 个，跳过运行中 " + skippedRunning
                + " 个，未启用 " + skippedDisabled + " 个");
        if (submitted > 0) {
            Toast.show(skippedRunning > 0
                    ? "已提交 " + submitted + " 个模块，" + skippedRunning + " 个运行中已跳过"
                    : "已提交 " + submitted + " 个模块");
        } else if (skippedRunning > 0) {
            Toast.show("模块正在运行，已跳过");
        } else if (skippedDisabled > 0) {
            Toast.show("模块尚未启用，请先保存配置");
        } else {
            Toast.show("没有可运行的模块");
        }
        return submittedCodes;
    }

    /**
     * 通知设置页：这些模块已提交启动，可以从待运行列表中移除
     */
    private static void sendRunAck(String userId, List<String> codes) {
        if (codes == null || codes.isEmpty()) {
            return;
        }
        try {
            Context context = AppContext.getContext();
            if (context == null) {
                return;
            }
            Intent ack = new Intent(ACTION_RUN_CHANGED_ACK);
            ack.setPackage("fansirsqi.xposed.sesame");
            ack.putExtra("userId", userId);
            ack.putExtra("models", TextUtils.join(",", codes));
            context.sendBroadcast(ack);
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "发送运行确认失败", t);
        }
    }

    private static List<String> parseModels(String raw) {
        List<String> codes = new ArrayList<>();
        if (raw == null) {
            return codes;
        }
        for (String item : raw.split(",")) {
            String code = item.trim();
            if (!code.isEmpty() && !codes.contains(code)) {
                codes.add(code);
            }
        }
        return codes;
    }

    private static Model findModel(String modelCode) {
        for (Model model : Model.getModelArray()) {
            if (model != null && model.getClass().getSimpleName().equals(modelCode)) {
                return model;
            }
        }
        return null;
    }

    /**
     * 基础配置联动：睡眠/能量时间、定时唤醒、唤醒锁、秒杀排期、基础 Hook
     */
    private static void syncBaseModel() {
        try {
            TaskCommon.update();
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "同步任务时间配置失败", t);
        }
        try {
            AlarmScheduler.setWakenAtTimeAlarm();
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "同步定时唤醒失败", t);
        }
        try {
            LifecycleManager.syncStayAwake();
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "同步唤醒锁失败", t);
        }
        try {
            Service service = AppContext.getService();
            if (service != null) {
                SeckillScheduler.syncTasks(service);
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "同步秒杀排期失败", t);
        }
        try {
            BaseModel baseModel = Model.getModel(BaseModel.class);
            if (baseModel != null && baseModel.isEnable()) {
                baseModel.boot(AppContext.getClassLoader());
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "同步基础模块 Hook 失败", t);
        }
    }

    private static Map<String, List<String>> parseChanged(String changedJson) {
        if (changedJson == null || changedJson.trim().isEmpty()) {
            return null;
        }
        try {
            return JsonUtil.parseObject(changedJson,
                    new TypeReference<Map<String, List<String>>>() {
                    });
        } catch (Throwable t) {
            Log.printStackTrace(TAG, "解析变更集失败", t);
            return null;
        }
    }

}
