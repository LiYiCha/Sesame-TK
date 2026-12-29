package fansirsqi.xposed.sesame.task.otherTask;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import fansirsqi.xposed.sesame.data.Status;
import fansirsqi.xposed.sesame.hook.scheduler.TaskScheduler;
import fansirsqi.xposed.sesame.model.BaseModel;
import fansirsqi.xposed.sesame.model.ModelFields;
import fansirsqi.xposed.sesame.model.ModelGroup;
import fansirsqi.xposed.sesame.model.modelFieldExt.BooleanModelField;
import fansirsqi.xposed.sesame.model.modelFieldExt.IntegerModelField;
import fansirsqi.xposed.sesame.model.modelFieldExt.StringModelField;
import fansirsqi.xposed.sesame.task.ModelTask;
import fansirsqi.xposed.sesame.task.TaskCommon;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.RandomUtil;
import fansirsqi.xposed.sesame.util.ThreadUtil;
import lombok.Getter;

public class OtherTask extends ModelTask {
    private static final String TAG = "🔥其他任务🔥";
    // 固定大小线程池（根据设备CPU核心数调整，懒创建，stopTask 时销毁）
    private static final int CORE_POOL_SIZE = Math.max(2, Runtime.getRuntime().availableProcessors() - 1);
    private volatile ExecutorService executor;
    // 跟踪所有已提交的 Future，stopTask 时统一中断
    private final List<Future<?>> allFutures = new CopyOnWriteArrayList<>();



    @Override
    public String getName() {
        return "其他任务1";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.OTHER;
    }

    @Override
    public String getIcon() {
        return "AntSports.png";
    }

    protected Integer executeIntervalInt = 5000;  // 执行间隔
    private final StringModelField startTime = new StringModelField("startTime", "开始执行时间(关闭:-1)", "0600");
    private final IntegerModelField executeInterval = new IntegerModelField("executeInterval", "执行间隔(毫秒)", executeIntervalInt);
    public final BooleanModelField executePair = new BooleanModelField("executePair", "并行执行", false);
    @Getter
    private final BooleanModelField yebExpGold = new BooleanModelField("yebExpGold", "体验金", false);
    private final BooleanModelField neverland = new BooleanModelField("neverland", "悦动健康岛", false);
    @Getter
    private final static BooleanModelField neverLandJump = new BooleanModelField("neverLandJump", "悦动健康岛|自动跳一跳", false);
    @Getter
    private final static IntegerModelField neverLandJumpTIme = new IntegerModelField("neverLandJumpTIme", "健康岛|次数", 0);
    @Getter
    private final static BooleanModelField neverLandJumpLess = new BooleanModelField("neverLandJumpLess", "健康岛|不设置完成状态", false);
    private final BooleanModelField goldenBeanPark = new BooleanModelField("goldenBeanPark", "金豆夺宝", false);
    private final IntegerModelField goldenBeanManureExchangeAmount = new IntegerModelField("goldenBeanManureExchangeAmount", "金豆夺宝 | 肥料换豆量(0关/-1全换)", 0);
    public static final IntegerModelField goldenBeanSesameExchangeAmount = new IntegerModelField("goldenBeanSesameExchangeAmount", "金豆夺宝 | 芝麻粒换豆量(0关/-1全换)", 0);
    @Getter
    private final static BooleanModelField huabeijin = new BooleanModelField("huabeijin", "花呗金", false);
    private final BooleanModelField travelDeals = new BooleanModelField("travelDeals", "出行特惠", false);
    private final BooleanModelField jobRight = new BooleanModelField("jobRight", "就业|积分", false);
    private final BooleanModelField huaCard = new BooleanModelField("hauCard", "花花卡", false);
    private final BooleanModelField luckCard = new BooleanModelField("luckCard", "好运卡", false);
    private final BooleanModelField yebSceneBff = new BooleanModelField("yebSceneBff", "余额宝养鱼", false);

    //------------------------------------------------------------------------

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(startTime);  // 开始执行时间
        modelFields.addField(executeInterval); // 执行间隔
        modelFields.addField(executePair); // 并发执行
        modelFields.addField(yebExpGold);  // 体验金
        modelFields.addField(neverland);  // 悦动健康
        modelFields.addField(neverLandJump);  // 悦动健康跳一跳
        modelFields.addField(neverLandJumpTIme);  // 悦动健康跳一跳 次数
        modelFields.addField(neverLandJumpLess);  // 悦动健康跳一跳 不设置完成状态
        modelFields.addField(goldenBeanPark);  // 金豆夺宝
        modelFields.addField(goldenBeanManureExchangeAmount);  // 金豆夺宝|肥料换豆量(0关/-1全换)
        modelFields.addField(goldenBeanSesameExchangeAmount);  // 金豆夺宝|芝麻粒换豆量(0关/-1全换)
        modelFields.addField(huabeijin);  // 花呗金
        modelFields.addField(travelDeals);  // 出行特惠
        modelFields.addField(jobRight);  // 工作中心积分
        modelFields.addField(huaCard);  // 花花卡
        modelFields.addField(luckCard);  // 好运卡
        modelFields.addField(yebSceneBff); // 余额宝养鱼
        return modelFields;
    }

    @Override
    public boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            Log.runtime("⏸ 当前为只收能量时间【" + BaseModel.getEnergyTime().getValue() + "】，停止执行" + getName() + "任务！");
            return false;
        } else if (TaskCommon.IS_MODULE_SLEEP_TIME) {
            Log.runtime("💤 模块休眠时间【" + BaseModel.getModelSleepTime().getValue() + "】停止执行" + getName() + "任务！");
            return false;
        } else {
            return true;
        }
    }

    @Override
    public void runJava() {
        executeIntervalInt = Math.max(executeInterval.getValue(), executeIntervalInt);
        allFutures.clear();

        if (executePair.getValue()) {
            // 并行模式：提交到内部线程池并在当前轮次线程同步等待收口
            ExecutorService exec = executor;
            if (exec == null || exec.isShutdown()) {
                ThreadPoolExecutor tpe = new ThreadPoolExecutor(
                        CORE_POOL_SIZE,
                        CORE_POOL_SIZE,
                        60L, TimeUnit.SECONDS,
                        new LinkedBlockingQueue<>(100),
                        new ThreadPoolExecutor.CallerRunsPolicy()
                );
                tpe.allowCoreThreadTimeOut(true);
                exec = tpe;
                executor = exec;
            }
            submitGroupSafely(exec, "任务组1", this::executeGroup1);
            ThreadUtil.sleep(RandomUtil.nextLong(5500, 9600));
            if (shouldStop()) {
                cancelFutures();
                return;
            }
            submitGroupSafely(exec, "任务组2", this::executeGroup2);
            ThreadUtil.sleep(RandomUtil.nextLong(9500, 15600));
            if (shouldStop()) {
                cancelFutures();
                return;
            }
            submitGroupSafely(exec, "任务组3", this::executeGroup3);
            awaitAllFutures();
        } else {
            // 顺序模式：直接在统一编排器分配的线程内顺序执行，避免脱管线程
            if (!shouldStop()) executeGroup1();
            if (!shouldStop()) executeGroup2();
            if (!shouldStop()) executeGroup3();
        }
    }

    private boolean shouldStop() {
        return TaskScheduler.isStopped() || Thread.currentThread().isInterrupted();
    }

    private void submitGroupSafely(ExecutorService exec, String label, Runnable action) {
        if (shouldStop() || exec.isShutdown()) {
            return;
        }
        try {
            allFutures.add(exec.submit(() -> {
                try {
                    action.run();
                } catch (Throwable t) {
                    Log.error(TAG + label + "--error:" + t.getMessage());
                    Log.printStackTrace(t);
                }
            }));
        } catch (java.util.concurrent.RejectedExecutionException ignored) {
            // 停止期间线程池已关闭，直接跳过
        }
    }

    private void awaitAllFutures() {
        for (Future<?> future : allFutures) {
            if (future == null) continue;
            if (shouldStop()) {
                cancelFutures();
                return;
            }
            try {
                future.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                cancelFutures();
                return;
            } catch (Exception e) {
                Log.printStackTrace(e);
            }
        }
        allFutures.clear();
    }

    private void cancelFutures() {
        for (Future<?> future : allFutures) {
            if (future != null && !future.isDone()) {
                future.cancel(true);
            }
        }
        allFutures.clear();
    }

    // 停止所有异步任务，中断执行线程 + 销毁线程池
    @Override
    public void stopTask() {
        // 1. 中断所有已提交的任务
        cancelFutures();

        // 2. 销毁线程池（shutdownNow 会中断工作线程）
        ExecutorService exec = executor;
        if (exec != null) {
            exec.shutdownNow();
            executor = null;
        }

        // 3. 调用父类清理协程
        super.stopTask();
    }

    // 组1：
    private void executeGroup1() {
        try {

            try {
                // 出行特惠
                if (travelDeals.getValue()) {
                    new TravelDeals().run(executeIntervalInt);
                }
            } catch (Exception e) {
                Log.error(TAG + "出行特惠--error:" + e);
            }
            try {
                // 工作积分红包
                if (jobRight.getValue()) {
                    new JobRight().handle();
                }
            } catch (Exception e) {
                Log.error(TAG + "就业|积分红包--error:" + e);
            }
            try {
                // 悦动健康
                if (neverland.getValue()) {
                    new NeverLand().run(executeIntervalInt, new java.util.LinkedHashMap<String, Object>() {{
                        put("neverLandJump", neverLandJump.getValue());
                    }});
                }
            } catch (Exception e) {
                Log.error(TAG + "悦动健康--error:" + e);
            }

        } catch (Throwable t) {
            Log.error(TAG + "任务组1--error:" + t.getMessage());
            Log.printStackTrace(t);
        }
    }

    // 组2：
    private void executeGroup2() {
        try {
        try {
            // 花呗金
            if (huabeijin.getValue()) {
                new HuaBeiJin().handle();
            }
        } catch (Exception e) {
            Log.error(TAG + "花呗金--error:" + e);
        }
        try {
            // 好运卡
            if (luckCard.getValue()) {
                new LuckCard().run(executeIntervalInt);
            }
        } catch (Exception e) {
            Log.error(TAG + "好运卡--error:" + e);
        }
        try {
            // 花花卡
            if (huaCard.getValue()) {
                if (!Status.hasFlagToday("HuaHuaKa_TaskCompleted")) {
                    new HuaHuaKa().run(executeIntervalInt);
                }
            }
        } catch (Exception e) {
            Log.error(TAG + "花花卡--error:" + e);
        }

        } catch (Throwable t) {
            Log.error(TAG + "任务组2--error:" + t.getMessage());
            Log.printStackTrace(t);
        }
    }

    // 组3：体验金、百次立减、红包雨、摇红包、实体红包、收益天天乐、黄金票、农场任务、花呗金
    private void executeGroup3() {
        try {
            try {
                // 余额宝养鱼先执行：末步金币兑换会把体验金卡包券写入卡包，供紧随其后的体验金任务消费
                if (yebSceneBff.getValue()) {
                    new YebSceneBffish().handle();
                }
            } catch (Exception e) {
                Log.error(TAG + "余额宝养鱼--error:" + e);
            }

            try {
                // 体验金
                if (yebExpGold.getValue()) {
                    new YebExpGold().handle(executeIntervalInt);
                }
            } catch (Exception e) {
                Log.error(TAG + "体验金--error:" + e);
            }

            try {
                // 金豆夺宝
                if (goldenBeanPark.getValue()) {
                    new GoldBeanPark(goldenBeanManureExchangeAmount.getValue(), goldenBeanSesameExchangeAmount.getValue()).run();
                }
            } catch (Exception e) {
                Log.error(TAG + "金豆夺宝--error:" + e);
            }


        } catch (Throwable t) {
            Log.error(TAG + "任务组3--error:" + t.getMessage());
            Log.printStackTrace(t);
        }
    }
}
