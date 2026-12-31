package fansirsqi.xposed.sesame.task.antSports

import de.robv.android.xposed.XposedHelpers

/**
 * 蚂蚁运动步数同步反射辅助工具（兼容混淆前后方法名）。
 */
internal object AntSportsReflectHelper {

    fun tryCallStaticMethod(clazz: Class<*>, vararg methodNames: String): Any? {
        for (methodName in methodNames) {
            try {
                return XposedHelpers.callStaticMethod(clazz, methodName)
            } catch (ignored: Throwable) {
            }
        }
        return null
    }

    fun tryCallUploadStep(rpcManager: Any, step: Int): Boolean? {
        try {
            @Suppress("UNCHECKED_CAST")
            return XposedHelpers.callMethod(
                rpcManager,
                "uploadStep",
                step,
                java.lang.Boolean.FALSE,
                "system"
            ) as Boolean
        } catch (ignored: Throwable) {
        }
        try {
            @Suppress("UNCHECKED_CAST")
            return XposedHelpers.callMethod(
                rpcManager,
                "a",
                step,
                java.lang.Boolean.FALSE,
                "system"
            ) as Boolean
        } catch (ignored: Throwable) {
        }
        return null
    }
}
