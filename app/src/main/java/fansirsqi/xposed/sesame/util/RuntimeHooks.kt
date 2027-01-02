package fansirsqi.xposed.sesame.util

/**
 * 底层工具层的轻量级运行时回调注册表，避免 util 包反向依赖 hook / task / model。
 * 由 TaskScheduler 与 BaseModel 在初始化时注册真实实现；JVM 单测与极早期启动保持安全默认值。
 */
object RuntimeHooks {
    @Volatile
    private var stopChecker: () -> Boolean = { false }

    @Volatile
    private var activityToucher: () -> Unit = {}

    @Volatile
    private var recordLogProvider: () -> Boolean = { true }

    @Volatile
    private var testLogProvider: () -> Boolean = { false }

    @Volatile
    private var errNotifyProvider: () -> Boolean = { false }

    @JvmStatic
    fun registerTaskHooks(isStopped: () -> Boolean, touchActivity: () -> Unit) {
        stopChecker = isStopped
        activityToucher = touchActivity
    }

    @JvmStatic
    fun registerLogPolicy(
        recordLog: () -> Boolean,
        testLog: () -> Boolean,
        errNotify: () -> Boolean
    ) {
        recordLogProvider = recordLog
        testLogProvider = testLog
        errNotifyProvider = errNotify
    }

    @JvmStatic
    fun isTaskStopped(): Boolean = stopChecker.invoke()

    @JvmStatic
    fun touchTaskActivity() {
        activityToucher.invoke()
    }

    @JvmStatic
    fun isRecordLogEnabled(): Boolean = recordLogProvider.invoke()

    @JvmStatic
    fun isTestLogEnabled(): Boolean = testLogProvider.invoke()

    @JvmStatic
    fun isErrNotifyEnabled(): Boolean = errNotifyProvider.invoke()
}
