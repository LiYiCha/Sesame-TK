package fansirsqi.xposed.sesame.model;


import fansirsqi.xposed.sesame.hook.CaptchaHook;
import fansirsqi.xposed.sesame.hook.account.AccountLimitHook;
import fansirsqi.xposed.sesame.hook.captcha.PuzzleCaptchaHook;
import fansirsqi.xposed.sesame.hook.core.FeatureFlagBridge;
import fansirsqi.xposed.sesame.hook.skin.SkinHook;
import fansirsqi.xposed.sesame.hook.theme.ThemeHookV2;
import fansirsqi.xposed.sesame.hook.theme.ThemeManager;
import fansirsqi.xposed.sesame.model.modelFieldExt.BooleanModelField;
import fansirsqi.xposed.sesame.model.modelFieldExt.ChoiceModelField;
import fansirsqi.xposed.sesame.model.modelFieldExt.IntegerModelField;
import fansirsqi.xposed.sesame.model.modelFieldExt.ListModelField;
import fansirsqi.xposed.sesame.model.modelFieldExt.StringModelField;
import fansirsqi.xposed.sesame.util.ListUtil;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.maps.BeachMap;
import fansirsqi.xposed.sesame.util.maps.IdMapManager;
import lombok.Getter;

/**
 * 基础配置模块
 */
public class BaseModel extends Model {
    private static final String TAG = "BaseModel";

    /**
     * 是否保持唤醒状态
     */
    @Getter
    public static final BooleanModelField stayAwake = new BooleanModelField("stayAwake", "保持唤醒", true);
    /**
     * 保存配置时的生效方式：
     * false（默认）= 原逻辑，保存后全量重载并重跑任务；
     * true = 仅热更新配置，不自动重跑，需点击菜单「运行变更」启动改动过的模块
     */
    @Getter
    public static final BooleanModelField saveHotApplyOnly =
            new BooleanModelField("saveHotApplyOnly", "仅更新配置(不自动运行)", false);
    /**
     * 执行间隔时间（分钟）
     */
    @Getter
    public static final IntegerModelField.MultiplyIntegerModelField checkInterval =
            new IntegerModelField.MultiplyIntegerModelField("checkInterval", "执行间隔(分钟)", 50, 1, 12 * 60, 60_000);//此处调整至30分钟执行一次，可能会比平常耗电一点。。
    /**
     * 定时执行的时间点列表
     */
    @Getter
    public static final ListModelField.ListJoinCommaToStringModelField execAtTimeList =
            new ListModelField.ListJoinCommaToStringModelField("execAtTimeList", "定时执行(关闭:-1)", ListUtil.newArrayList(
                    "0700", "0730", "1200", "1230", "1700", "1730", "2000", "2030", "2359"
            ));
    /**
     * 定时唤醒的时间点列表
     */
    @Getter
    public static final ListModelField.ListJoinCommaToStringModelField wakenAtTimeList =
            new ListModelField.ListJoinCommaToStringModelField("wakenAtTimeList", "定时唤醒(关闭:-1)", ListUtil.newArrayList(
                    "0650", "2350"
            ));
    /**
     * 能量收集的时间范围
     */
    @Getter
    public static final ListModelField.ListJoinCommaToStringModelField energyTime =
            new ListModelField.ListJoinCommaToStringModelField("energyTime", "只收能量时间(范围|关闭:-1)", ListUtil.newArrayList("0700-0730"));

    /**
     * 模块休眠时间范围
     */
    @Getter
    public static final ListModelField.ListJoinCommaToStringModelField modelSleepTime =
            new ListModelField.ListJoinCommaToStringModelField("modelSleepTime", "模块休眠时间(范围|关闭:-1)", ListUtil.newArrayList("0100-0540"));

    /**
     * 兼容旧配置保留字段（隐藏），避免老配置文件加载失败
     */
    @Getter
    public static final IntegerModelField taskMaxConcurrency =
            new IntegerModelField("taskMaxConcurrency", "任务并发数(旧)", 2, 1, 4);
    /**
     * 单轮同时执行的模块上限（0=不限，各业务线独立并行避免慢任务阻塞其他模块）
     */
    @Getter
    public static final IntegerModelField taskParallelLimit =
            new IntegerModelField("taskParallelLimit", "并发模块上限(0不限)", 0, 0, 16);
    /**
     * 单任务连续无活动心跳的超时上限（秒，默认 0 关闭；息屏/后台受限时避免误中断）
     */
    @Getter
    public static final IntegerModelField taskIdleTimeoutSec =
            new IntegerModelField("taskIdleTimeoutSec", "单任务无响应超时(秒|0关闭)", 0, 0, 1800);
    /**
     * 定时任务模式选择
     */
    @Getter
    public static final ChoiceModelField timedTaskModel = new ChoiceModelField("timedTaskModel", "定时任务模式", TimedTaskModel.SYSTEM, TimedTaskModel.nickNames);
    /**
     * 超时是否重启
     */
    @Getter
    public static final BooleanModelField timeoutRestart = new BooleanModelField("timeoutRestart", "超时重启", true);
    /**
     * 异常发生时的等待时间（分钟）
     */
    @Getter
    public static final IntegerModelField.MultiplyIntegerModelField waitWhenException =
            new IntegerModelField.MultiplyIntegerModelField("waitWhenException", "异常等待时间(分钟)", 60, 0, 24 * 60, 60_000);
    /**
     * 异常通知开关
     */
    @Getter
    public static final BooleanModelField errNotify = new BooleanModelField("errNotify", "开启异常通知", false);

    @Getter
    public static final IntegerModelField setMaxErrorCount = new IntegerModelField("setMaxErrorCount", "异常次数阈值", 8);
    /**
     * 是否申请支付宝的后台运行权限
     */
    @Getter
    public static final BooleanModelField batteryPerm = new BooleanModelField("batteryPerm", "为目标应用申请后台运行权限", true);

    /**
     * 验证码UI层拦截（阻止对话框显示）
     */
    @Getter
    public static final BooleanModelField enableCaptchaUIHook = new BooleanModelField("enableCaptchaUIHook", "🛡️拒绝访问VPN弹窗拦截", false);

    /**
     * 高版本拼图滑块自动验证（默认关闭，开启后自动识别缺口并派发触摸滑动）
     */
    @Getter
    public static final BooleanModelField enableAutoPuzzleCaptcha = new BooleanModelField("enableAutoPuzzleCaptcha", "自动验证(拼图与滑块)", false);

    /**
     * 解除支付宝本地登录账号数量上限（超过5个账号不被裁剪，默认关闭）
     */
    @Getter
    public static final BooleanModelField enableUnlockAccountLimit = new BooleanModelField("enableUnlockAccountLimit", "解除登录账号数限制", false);

    /**
     * 皮肤模块开关
     */
    @Getter
    public static final BooleanModelField enableSkinModule = new BooleanModelField("enableSkinModule", "启用皮肤模块", false);

    /**
     * 是否记录日志
     */
    @Getter
    public static final BooleanModelField recordLog = new BooleanModelField("recordLog", "全部 | 记录日志", true);
    /**
     * 调试日志：开启后写入 debug 日志及 Hook、主题、生命周期等详细启动日志，默认关闭
     */
    @Getter
    public static final BooleanModelField testLog =
            new BooleanModelField("testLog", "调试日志", false);
    /**
     * 是否显示气泡提示
     */
    @Getter
    public static final BooleanModelField showToast = new BooleanModelField("showToast", "气泡提示", true);
    /**
     * 气泡提示的纵向偏移量
     */
    @Getter
    public static final IntegerModelField toastOffsetY = new IntegerModelField("toastOffsetY", "气泡纵向偏移", 99);
    /**
     * 只显示中文并设置时区
     */
    @Getter
    public static final BooleanModelField languageSimplifiedChinese = new BooleanModelField("languageSimplifiedChinese", "只显示中文并设置时区", true);
    /**
     * 是否开启状态栏禁删
     */
    @Getter
    public static final BooleanModelField enableOnGoing = new BooleanModelField("enableOnGoing", "开启状态栏禁删", false);

    @Getter
    public static final BooleanModelField sendHookData = new BooleanModelField("sendHookData", "启用Hook数据转发", false);
    @Getter
    public static final StringModelField sendHookDataUrl = new StringModelField("sendHookDataUrl", "Hook数据转发地址", "http://127.0.0.1:9527/hook");

    @Override
    public String getName() {
        return "基础";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.BASE;
    }

    @Override
    public String getIcon() {
        return "BaseModel.png";
    }

    @Override
    public String getEnableFieldName() {
        return "启用模块";
    }

    @Override
    public void boot(ClassLoader classLoader) {
        // 同步跨进程 Hook 开关并按需挂载
        try {
            FeatureFlagBridge.syncFromModel(
                    enableAutoPuzzleCaptcha.value,
                    enableUnlockAccountLimit.value
            );
            if (classLoader != null) {
                if (enableAutoPuzzleCaptcha.value) {
                    PuzzleCaptchaHook.install(classLoader);
                }
                if (enableUnlockAccountLimit.value) {
                    AccountLimitHook.install(classLoader);
                }
            }
        } catch (Throwable t) {
            Log.error(TAG, "❌ Hook 开关同步失败");
            Log.printStackTrace(TAG, t);
        }

        // 配置已加载，更新验证码Hook状态
        try {
            CaptchaHook.INSTANCE.updateHooks(
                    enableCaptchaUIHook.value
            );
        } catch (Throwable t) {
            Log.error(TAG, "❌ 验证码Hook配置同步失败");
            Log.printStackTrace(TAG, t);
        }

        // 配置已加载，更新皮肤模块Hook状态
        try {
            SkinHook.updateHooks(
                    enableSkinModule.value
            );
        } catch (Throwable t) {
            Log.error(TAG, "❌ 皮肤模块Hook配置同步失败");
            Log.printStackTrace(TAG, t);
        }

        // 应用主题Hook模块（动态版本）
        try {
            ThemeHookV2.applyHooks(
                    enableSkinModule.value  // 复用皮肤模块的开关
            );
        } catch (Throwable t) {
            Log.error(TAG, "❌ 主题Hook模块配置同步失败");
            Log.printStackTrace(TAG, t);
        }
    }
    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(stayAwake);//是否保持唤醒状态
        // 「保存后自动运行」由设置页右上角菜单承载，不在基础设置页单独展示
        saveHotApplyOnly.setHidden(true);
        modelFields.addField(saveHotApplyOnly);
        modelFields.addField(checkInterval);//执行间隔时间
        taskMaxConcurrency.setHidden(true);
        modelFields.addField(taskMaxConcurrency);//旧字段兼容保留
        modelFields.addField(taskParallelLimit);//并发模块上限(0不限)
        modelFields.addField(taskIdleTimeoutSec);//单任务无响应超时
        modelFields.addField(modelSleepTime);//模块休眠时间范围
        modelFields.addField(execAtTimeList);//定时执行的时间点列表
        modelFields.addField(wakenAtTimeList);//定时唤醒的时间点列表
        modelFields.addField(energyTime);//能量收集的时间范围
        modelFields.addField(timedTaskModel);//定时任务模式选择
        modelFields.addField(timeoutRestart);//超时是否重启
        modelFields.addField(waitWhenException);//异常发生时的等待时间
        modelFields.addField(errNotify);//异常通知开关
//        modelFields.addField(setMaxErrorCount);//异常次数阈值
        modelFields.addField(enableSkinModule);//是否启用皮肤模块
        modelFields.addField(sendHookData);//启用Hook数据转发
        modelFields.addField(sendHookDataUrl);//Hook数据转发地址
        modelFields.addField(batteryPerm);//是否申请支付宝的后台运行权限
        modelFields.addField(enableCaptchaUIHook);//验证码UI层拦截
        modelFields.addField(enableAutoPuzzleCaptcha);//高版本自动拼图滑块验证
        modelFields.addField(enableUnlockAccountLimit);//解除登录账号数量上限
//        modelFields.addField(enableCaptchaRPCHook);//验证码RPC层拦截
        modelFields.addField(recordLog);//是否记录日志
        modelFields.addField(testLog);//调试日志
        modelFields.addField(showToast);//是否显示气泡提示
        modelFields.addField(enableOnGoing);//是否开启状态栏禁删
        modelFields.addField(languageSimplifiedChinese);//是否只显示中文并设置时区
        modelFields.addField(toastOffsetY);//气泡提示的纵向偏移量
        return modelFields;
    }


    /**
     * 清理数据，在模块销毁时调用，清空 Reserve 和 Beach 数据。
     */
    public static void destroyData() {
        try {
            Log.runtime(TAG, "🧹清理所有数据");
            IdMapManager.getInstance(BeachMap.class).clear();
//            IdMapManager.getInstance(ReserveaMap.class).clear();
//            IdMapManager.getInstance(CooperateMap.class).clear();
//            IdMapManager.getInstance(MemberBenefitsMap.class).clear();
//            IdMapManager.getInstance(ParadiseCoinBenefitIdMap.class).clear();
//            IdMapManager.getInstance(VitalityRewardsMap.class).clear();
            //其他也可以清理清理
        } catch (Exception e) {
            Log.printStackTrace(e);
        }
    }


    public interface TimedTaskModel {
        int SYSTEM = 0;
        int PROGRAM = 1;
        String[] nickNames = {"🤖系统计时", "📦程序计时"};
    }

    static {
        fansirsqi.xposed.sesame.util.RuntimeHooks.registerLogPolicy(
                () -> Boolean.TRUE.equals(recordLog.getValue()),
                () -> Boolean.TRUE.equals(testLog.getValue()),
                () -> Boolean.TRUE.equals(errNotify.value)
        );
        fansirsqi.xposed.sesame.util.RuntimeHooks.registerUiPolicy(
                () -> Boolean.TRUE.equals(languageSimplifiedChinese.getValue()),
                () -> toastOffsetY.getValue() != null ? toastOffsetY.getValue() : 0,
                () -> Boolean.TRUE.equals(enableOnGoing.value)
        );
    }
}
