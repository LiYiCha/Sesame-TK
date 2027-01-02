package fansirsqi.xposed.sesame.task.otherTask2;

import fansirsqi.xposed.sesame.task.otherTask2.alchemy.SesameAlchemy;
import fansirsqi.xposed.sesame.task.otherTask2.gameCenter.GameCenterGold;

import fansirsqi.xposed.sesame.task.antMember.memberNew.MemberNew;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;

import fansirsqi.xposed.sesame.data.Status;
import fansirsqi.xposed.sesame.hook.scheduler.TaskScheduler;
import fansirsqi.xposed.sesame.model.modelFieldExt.EmptyModelField;
import fansirsqi.xposed.sesame.model.modelFieldExt.IntegerModelField;
import fansirsqi.xposed.sesame.model.modelFieldExt.SelectModelField;
import fansirsqi.xposed.sesame.task.otherTask.CompletedKeyEnum;
import fansirsqi.xposed.sesame.model.BaseModel;
import fansirsqi.xposed.sesame.model.ModelFields;
import fansirsqi.xposed.sesame.model.ModelGroup;
import fansirsqi.xposed.sesame.model.modelFieldExt.BooleanModelField;
import fansirsqi.xposed.sesame.model.modelFieldExt.StringModelField;
import fansirsqi.xposed.sesame.task.ModelTask;
import fansirsqi.xposed.sesame.task.TaskCommon;
import fansirsqi.xposed.sesame.task.otherTask2.logisticsinteraction.baoguo;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.Notify;
import lombok.Getter;

public class OtherTask2 extends ModelTask {
    private static final String TAG = "⚔️其他任务2";
    // 任务执行线程池（懒创建，stopTask 时销毁）
    private volatile ExecutorService taskExecutor;
    // 当前异步任务的 Future，用于 stopTask 时中断线程
    private volatile Future<?> currentFuture;
    // 所有并行子任务的 Future 列表，用于 stopTask 时统一中断
    private final List<Future<?>> allFutures = new java.util.concurrent.CopyOnWriteArrayList<>();
    
    // 线程安全控制
    private final ReentrantLock executionLock = new ReentrantLock();
    private final AtomicBoolean isRunning = new AtomicBoolean(false);


    @Override
    public String getName() {
        return "其他任务2";
    }
    protected Integer executeIntervalInt = 6000;  // 执行间隔
    private final StringModelField startTime = new StringModelField("startTime", "开始执行时间(关闭:-1)", "0700");
    private BooleanModelField memberTaskNew = new BooleanModelField("memberTaskNew", "会员任务", false);
    private BooleanModelField privilegeTask = new BooleanModelField("privilegeTask", "青春特权", true);
    public static final BooleanModelField privilegeYouth100 = new BooleanModelField("privilegeYouth100", "青春特权|青春100月权益", false);
    private static final BooleanModelField gameCenterGold = new BooleanModelField("gameCenterGold", "游戏中心金币任务", false);
    private BooleanModelField monthTRA = new BooleanModelField("monthTRA", "月月赚转账红包", false);
    // 需被 Scholarship.handle() 读取开关状态，故为 public（与 scholarshipExchange 一致）
    public static final BooleanModelField scholarship = new BooleanModelField("scholarship", "奖学金", false);
    public static final BooleanModelField scholarshipExchange = new BooleanModelField("scholarshipExchange", "奖学金|自动兑换红包", false);
    public static final StringModelField scholarshipExchangeKeyword = new StringModelField("scholarshipExchangeKeyword", "奖学金|兑换商品关键词", "红包");
    private BooleanModelField touchPay = new BooleanModelField("touchpay", "碰一碰街区", false);
    private BooleanModelField CampusPaiSign = new BooleanModelField("CampusPaiSign", "校园派|签到", false);
    private BooleanModelField CampusPaiTask = new BooleanModelField("CampusPaiTask", "校园派|任务", false);
    private BooleanModelField LifeMsgProd = new BooleanModelField("LifeMsgProd", "民生之家", false);
    private BooleanModelField baoGuo = new BooleanModelField("baoGuo", "包裹游历", false);
    private BooleanModelField SesameTree = new BooleanModelField("SesameTree", "芝麻树|任务", false);
    private BooleanModelField SesameTreeUpgrade = new BooleanModelField("SesameTreeUpgrade", "芝麻树|升级", false);
    private BooleanModelField rceduService = new BooleanModelField("rceduService", "多懂一点小程序|学分", false);
    private BooleanModelField sesameAlchemyMy = new BooleanModelField("sesameAlchemyMy","芝麻炼金",false);
    public static final IntegerModelField alchemyGoldenBeanExchange = new IntegerModelField("alchemyGoldenBeanExchange", "芝麻炼金 | 芝麻粒换金豆(0关/-1全换)", 0);
    private BooleanModelField playConsultFacade = new BooleanModelField("playConsultFacade","会员|转盘",false);
    private IntegerModelField playConsultFacadeNum = new IntegerModelField("playConsultFacadeNum","会员|转盘-次数",10);
    private BooleanModelField topUpGoldTask = new BooleanModelField("topUpGoldTask", "充值金任务", false);
    public static final BooleanModelField gameCenterGoldCashExchange = new BooleanModelField("gameCenterGoldCashExchange", "游戏金币|兑换现金", false);

    public static BooleanModelField getGameCenterGold() {
        return gameCenterGold;
    }

    public static BooleanModelField getGameCenterGoldCashExchange() {
        return gameCenterGoldCashExchange;
    }

    public static void disableGameCenterGoldCashExchange(String reason) {
        Log.runtime(TAG, "游戏金币兑换现金不可用(" + reason + ")，自动关闭【游戏金币|兑换现金】开关");
        try {
            gameCenterGoldCashExchange.setValue(false);
            fansirsqi.xposed.sesame.data.Config.save(fansirsqi.xposed.sesame.util.maps.UserMap.getCurrentUid(), true);
        } catch (Throwable t) {
            Log.error(TAG, "关闭游戏金币兑换现金开关异常: " + t.getMessage());
        }
    }

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(startTime);
        modelFields.addField(memberTaskNew);
        modelFields.addField(privilegeTask );
        modelFields.addField(privilegeYouth100);
        modelFields.addField(gameCenterGold);
        modelFields.addField(gameCenterGoldCashExchange);
        modelFields.addField(monthTRA);//月月赚
        modelFields.addField(scholarship);//奖学金
        modelFields.addField(scholarshipExchange);
        modelFields.addField(scholarshipExchangeKeyword);
        modelFields.addField(touchPay);
        modelFields.addField(CampusPaiSign);
        modelFields.addField(CampusPaiTask);
        modelFields.addField(LifeMsgProd);
        modelFields.addField(baoGuo);
        modelFields.addField(SesameTree);
        modelFields.addField(SesameTreeUpgrade);
        modelFields.addField(rceduService);
        modelFields.addField(sesameAlchemyMy);
//        modelFields.addField(playConsultFacade);
//        modelFields.addField(playConsultFacadeNum);
        modelFields.addField(topUpGoldTask);
        return modelFields;
    }


    @Override
    public ModelGroup getGroup() {
        return ModelGroup.OTHER2;
    }

    @Override
    public String getIcon() {
        return "AntSports.png";
    }
    @Override
    public void runJava() {
        // 线程安全检查 - 防止并发执行
        if (!isRunning.compareAndSet(false, true)) {
            return;
        }

        executionLock.lock();
        try {
            allFutures.clear();

            // 定义任务组
            List<TaskGroup> taskGroups = new ArrayList<>();

                // 第一组：核心任务（会员任务设为并行执行，受 stopTask 统一控制）
                taskGroups.add(new TaskGroup("核心任务", Arrays.asList(
                        new TaskWrapper("会员任务", () -> {
                            if (memberTaskNew.getValue()) {
                                if (!Status.hasTemporaryStatusValid("memberNewSignList")){
                                    new MemberNew().handle();
                                }
                            }
                        }, true),
                        new TaskWrapper("芝麻炼金", () -> {
                            if (sesameAlchemyMy.getValue()) {
                                new SesameAlchemy().run();
                            }
                        }),

                    new TaskWrapper("青春特权任务", () -> {
                        //青春特权任务
                        if (privilegeTask.getValue()) {
                            PrivilegeTask.Companion.executeProcessStudentTasks();
                            if (!Status.hasFlagToday(CompletedKeyEnum.taskPointPrize.name())) {
                                PrivilegeTask.Companion.taskPointPrize();
                            }
                        } else if (privilegeYouth100.getValue()) {
                            PrivilegeTask.Companion.executeYouth100Only();
                        }
                    }),
                        new TaskWrapper("包裹游历",()->{
                            if (baoGuo.getValue()) {
                                baoguo.INSTANCE.handle();
                            }
                        }),

                        new TaskWrapper("月月赚任务", () -> {
                            if (monthTRA.getValue()) {
                                if (!Status.hasFlagToday(CompletedKeyEnum.MonthTask.name())) {
                                    new MonthTra().handle();
                                }
                            }
                        })

                )));

                // 第二组：常规任务
                taskGroups.add(new TaskGroup("常规任务", Arrays.asList(
                        new TaskWrapper("奖学金任务", () -> {
                            if (scholarship.getValue() || scholarshipExchange.getValue()) {
                                new Scholarship().handle();
                            }
                        }),
                        new TaskWrapper("芝麻树", () -> {
                            if (SesameTree.getValue()) {
                                new SesameTree().handle();
                                if (SesameTreeUpgrade.getValue()){
                                    new SesameTree().handleUpgradeTree();
                                }
                            }
                        }),
                        new TaskWrapper("碰一碰街区", () -> {
                            if (touchPay.getValue()) {
                                new TouchPay().handle();
                            }
                        }),
                        new TaskWrapper("游戏中心金币任务", () -> {
                            if (gameCenterGold.getValue() || gameCenterGoldCashExchange.getValue()) {
                                new GameCenterGold().handle();
                            }
                        })
                )));

                // 第三组：扩展任务
                taskGroups.add(new TaskGroup("扩展任务", Arrays.asList(
                        new TaskWrapper("校园派任务", () -> {
                            if (CampusPaiTask.getValue()) {
                                new CampusPai().campusPaiTask();
                            }
                        }),
                        new TaskWrapper("校园派签到", () -> {
                            if (CampusPaiSign.getValue()) {
                                new CampusPai().handle();
                            }
                        })
                )));

                // 第四组：其他任务
                taskGroups.add(new TaskGroup("其他任务", Arrays.asList(

                        new TaskWrapper("民生之家", () -> {
                            if (LifeMsgProd.getValue()) {
                                new LifeMsgProd().handle();
                            }
                        }),

                        new TaskWrapper("多懂一点", () -> {
                            if (rceduService.getValue()) {
                                if (!Status.hasFlagToday("rceduService_handle")) {
                                    new RceduService().handle();
                                }
                            }
                        }),

                        new TaskWrapper("充值金任务", () -> {
                            if (topUpGoldTask.getValue()) {
                                new TopUpGold().handle();
                            }
                        })
                )));

                // 执行所有任务组并等待内部并行子任务收口
                executeTaskGroups(taskGroups);
                awaitAllFutures();

                Log.runtime(TAG, "其他任务2执行完成");

        } catch (Throwable t) {
            if (t instanceof java.util.concurrent.CancellationException || t instanceof InterruptedException || (t.getCause() instanceof InterruptedException)) {
                Log.runtime(TAG, "其他任务2已停止运行");
            } else {
                Log.error(TAG + "运行出错：" + t);
                Log.printStackTrace(t);
            }
        } finally {
            allFutures.clear();
            isRunning.set(false);
            executionLock.unlock();
        }
    }

    private void awaitAllFutures() {
        for (Future<?> f : allFutures) {
            if (f == null) continue;
            if (TaskScheduler.isStopped() || Thread.currentThread().isInterrupted()) {
                cancelAllFutures();
                return;
            }
            try {
                f.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                cancelAllFutures();
                return;
            } catch (Throwable t) {
                if (!(t instanceof java.util.concurrent.CancellationException)) {
                    Log.printStackTrace(t);
                }
            }
        }
    }

    private void cancelAllFutures() {
        for (Future<?> f : allFutures) {
            if (f != null && !f.isDone()) {
                f.cancel(true);
            }
        }
        allFutures.clear();
    }

    // 停止当前异步任务，中断执行线程 + 销毁线程池
    @Override
    public void stopTask() {
        // 1. 中断所有正在运行的并行任务
        cancelAllFutures();

        // 2. 中断当前运行的主任务
        Future<?> future = currentFuture;
        if (future != null && !future.isDone()) {
            future.cancel(true);
            currentFuture = null;
        }

        // 3. 销毁线程池（shutdownNow 会中断所有工作线程）
        ExecutorService exec = taskExecutor;
        if (exec != null) {
            exec.shutdownNow();
            taskExecutor = null;
        }

        // 4. 停止游戏中心后台协程（isRunning 由 runJava 的 finally 随锁一起复位，避免竞态）
        GameCenterGold.Companion.stopPlayJob();

        // 5. 调用父类清理协程
        super.stopTask();
    }

    // 任务组执行方法
    private void executeTaskGroups(List<TaskGroup> taskGroups) {
        int totalGroups = taskGroups.size();
        int completedGroups = 0;
        
        for (int i = 0; i < totalGroups; i++) {
            if (TaskScheduler.isStopped() || Thread.currentThread().isInterrupted()) {
                break;
            }
            TaskGroup group = taskGroups.get(i);
            try {
                // 更新通知显示当前执行的组
                Notify.setStatusTextExec(group.getGroupName());
                //Log.runtime(TAG, "开始执行[" + group.getGroupName() + "]，共" + group.getTasks().size() + "个任务");

                int completedTasks = 0;
                // 执行组内所有任务
                for (TaskWrapper task : group.getTasks()) {
                    if (TaskScheduler.isStopped() || Thread.currentThread().isInterrupted()) {
                        break;
                    }
                    try {
                        if (task.isAsync()) {
                            // 懒创建支持并发的线程池（仅存在并行子任务时创建）
                            ExecutorService exec = taskExecutor;
                            if (exec == null || exec.isShutdown()) {
                                exec = Executors.newCachedThreadPool();
                                taskExecutor = exec;
                            }
                            if (TaskScheduler.isStopped() || Thread.currentThread().isInterrupted() || exec.isShutdown()) {
                                break;
                            }
                            // 并行异步执行（本轮末尾 awaitAllFutures 收口）
                            Log.runtime(TAG, "启动并行任务: " + task.taskName());
                            try {
                                Future<?> asyncFuture = exec.submit(() -> {
                                    try {
                                        task.task().run();
                                    } catch (Throwable t) {
                                        if (t instanceof java.util.concurrent.CancellationException || t instanceof InterruptedException || (t.getCause() instanceof InterruptedException)) {
                                            Log.runtime(TAG, "并行任务[" + task.taskName() + "]已停止");
                                        } else {
                                            Log.error(TAG, "并行任务[" + task.taskName() + "]异常: " + t.getMessage());
                                            Log.printStackTrace(t);
                                        }
                                    }
                                });
                                allFutures.add(asyncFuture);
                            } catch (java.util.concurrent.RejectedExecutionException ignored) {
                                break;
                            }
                        } else {
                            // 顺序同步执行
                            task.execute();
                        }
                        completedTasks++;
                    } catch (Exception e) {
                        if (e instanceof java.util.concurrent.CancellationException || e instanceof InterruptedException) {
                            break;
                        }
                        Log.error(TAG, "执行任务[" + task.taskName() + "]异常: " + e.getMessage());
                        // 继续执行其他任务，不因单个任务失败而中断
                    }
                }

                completedGroups++;
                //Log.runtime(TAG, "[" + group.getGroupName() + "]执行完成(" + completedTasks + "/" + group.getTasks().size() + "任务) [" + completedGroups + "/" + totalGroups + "组]");
                
                // 组间休息（最后一组无需再等待）
                if (i + 1 < totalGroups) {
                    fansirsqi.xposed.sesame.util.ThreadUtil.sleep(5000L);
                    if (TaskScheduler.isStopped() || Thread.currentThread().isInterrupted()) {
                        Log.runtime(TAG, "任务已终止 (任务组间休息被中断)");
                        break;
                    }
                }
                
            } catch (Exception e) {
                if (e instanceof java.util.concurrent.CancellationException || e instanceof InterruptedException) {
                    break;
                }
                Log.error(TAG, "执行任务组[" + group.getGroupName() + "]异常: " + e.getMessage());
                // 继续执行下一个任务组
            }
        }
    }

    // 任务组类
    @Getter
    private static class TaskGroup {
        private final String groupName;
        private final List<TaskWrapper> tasks;

        public TaskGroup(String groupName, List<TaskWrapper> tasks) {
            this.groupName = groupName;
            this.tasks = tasks;
        }

    }

    // 任务包装类（支持标记是否并行执行）
    private record TaskWrapper(@Getter String taskName, Runnable task, boolean isAsync) {
        public TaskWrapper(String taskName, Runnable task) {
            this(taskName, task, false);
        }

        public void execute() {
            try {
                if (task != null) {
                    task.run();
                }
            } catch (Exception e) {
                Log.error(TAG, "任务[" + taskName + "]执行异常: " + e.getMessage());
                throw e; // 重新抛出异常以便上层处理
            }
        }
    }

}
