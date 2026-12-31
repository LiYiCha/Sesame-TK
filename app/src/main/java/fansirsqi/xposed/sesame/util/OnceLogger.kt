package fansirsqi.xposed.sesame.util

import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * 线程安全的单次日志去重工具。
 * 适合 Hook 挂载异常、初始化失败等可能高频触发但只需提示一次的场景。
 */
class OnceLogger(private val tag: String) {
    private val seen: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())

    /** 若 key 首次出现返回 true（供纯逻辑判断或测试使用）。 */
    fun shouldLog(key: String): Boolean = seen.add(key)

    fun runtimeOnce(key: String, message: String) {
        if (shouldLog(key)) {
            Log.runtime(tag, message)
        }
    }

    fun debugOnce(key: String, message: String) {
        if (shouldLog(key)) {
            Log.debug(tag, message)
        }
    }

    fun errorOnce(key: String, message: String) {
        if (shouldLog(key)) {
            Log.error(tag, message)
        }
    }

    fun reset() {
        seen.clear()
    }
}
