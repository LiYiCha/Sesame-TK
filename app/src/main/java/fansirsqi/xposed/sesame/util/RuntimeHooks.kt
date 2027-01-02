package fansirsqi.xposed.sesame.util

import android.content.Context
import kotlinx.coroutines.delay

/**
 * 底层工具层的轻量级运行时回调注册表，避免 util 包反向依赖 hook / task / model。
 * 由 AppContext、TaskScheduler 与 BaseModel 在初始化时注册真实实现；JVM 单测与极早期启动保持安全默认值。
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

    @Volatile
    private var appContextProvider: () -> Context? = { null }

    @Volatile
    private var toastShower: (String) -> Unit = { msg -> ToastUtil.showToast(msg) }

    @Volatile
    private var simplifiedChineseProvider: () -> Boolean = { true }

    @Volatile
    private var toastOffsetYProvider: () -> Int = { 99 }

    @Volatile
    private var ongoingNotifyProvider: () -> Boolean = { false }

    @Volatile
    private var pauseChecker: () -> Boolean = { false }

    private val pauseLock = Object()

    @JvmStatic
    fun registerPauseChecker(isPaused: () -> Boolean) {
        pauseChecker = isPaused
    }

    @JvmStatic
    fun isTaskPaused(): Boolean = pauseChecker.invoke()

    @JvmStatic
    fun notifyPauseStateChanged() {
        synchronized(pauseLock) {
            pauseLock.notifyAll()
        }
    }

    /**
     * 阻塞线程软暂停门闸：暂停态原地等待恢复，不抛中断/取消异常；
     * 若进入停止态或线程被真正中断则立即退出。
     */
    @JvmStatic
    fun awaitIfPausedBlocking() {
        while (isTaskPaused() && !isTaskStopped()) {
            touchTaskActivity()
            synchronized(pauseLock) {
                if (!isTaskPaused() || isTaskStopped()) return
                try {
                    pauseLock.wait(250L)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return
                }
            }
        }
    }

    /**
     * 协程软暂停门闸：暂停态原地挂起并保活空闲心跳，恢复或停止时立即继续。
     */
    suspend fun awaitIfPausedSuspend() {
        while (isTaskPaused() && !isTaskStopped()) {
            touchTaskActivity()
            delay(250L)
        }
    }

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
    fun registerAppContextProvider(provider: () -> Context?) {
        appContextProvider = provider
    }

    @JvmStatic
    fun registerToastShower(shower: (String) -> Unit) {
        toastShower = shower
    }

    @JvmStatic
    fun registerUiPolicy(
        simplifiedChinese: () -> Boolean,
        toastOffsetY: () -> Int,
        ongoingNotify: () -> Boolean
    ) {
        simplifiedChineseProvider = simplifiedChinese
        toastOffsetYProvider = toastOffsetY
        ongoingNotifyProvider = ongoingNotify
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

    @JvmStatic
    fun getAppContext(): Context? = appContextProvider.invoke()

    @JvmStatic
    fun showToast(message: String) {
        toastShower.invoke(message)
    }

    @JvmStatic
    fun isSimplifiedChinese(): Boolean = simplifiedChineseProvider.invoke()

    @JvmStatic
    fun getToastOffsetY(): Int = toastOffsetYProvider.invoke()

    @JvmStatic
    fun isOngoingNotifyEnabled(): Boolean = ongoingNotifyProvider.invoke()
}
