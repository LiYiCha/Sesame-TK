package fansirsqi.xposed.sesame.hook.ipc

import android.content.Intent
import fansirsqi.xposed.sesame.data.General
import java.util.UUID

/**
 * 宿主进程与模块 UI 进程之间的广播契约与 nonce 校验工具。
 * 所有发往宿主或回传 UI 的广播统一限定目标包名并携带一次性 nonce，防止伪造状态广播。
 */
object HostIpcContract {
    const val ACTION_ACCOUNT_BACKUP = "com.eg.android.AlipayGphone.sesame.accountBackup"
    const val ACTION_ACCOUNT_BACKUP_RESULT = "fansirsqi.xposed.sesame.ACCOUNT_BACKUP_RESULT"

    const val ACTION_ACCOUNT_SWITCH = "com.eg.android.AlipayGphone.sesame.accountSwitch"
    const val ACTION_ACCOUNT_SWITCH_RESULT = "fansirsqi.xposed.sesame.ACCOUNT_SWITCH_RESULT"

    const val EXTRA_OPERATION = "operation"
    const val EXTRA_NONCE = "ipcNonce"

    @JvmStatic
    fun newNonce(): String = UUID.randomUUID().toString()

    @JvmStatic
    fun newHostIntent(action: String, operation: String, nonce: String? = null): Intent =
        Intent(action).apply {
            setPackage(General.PACKAGE_NAME)
            putExtra(EXTRA_OPERATION, operation)
            if (!nonce.isNullOrEmpty()) {
                putExtra(EXTRA_NONCE, nonce)
            }
        }

    @JvmStatic
    fun newReplyIntent(action: String, operation: String, requestIntent: Intent): Intent =
        Intent(action).apply {
            setPackage(General.MODULE_PACKAGE_NAME)
            putExtra(EXTRA_OPERATION, operation)
            val nonce = requestIntent.getStringExtra(EXTRA_NONCE)
            if (!nonce.isNullOrEmpty()) {
                putExtra(EXTRA_NONCE, nonce)
            }
        }

    @JvmStatic
    fun matchesNonce(expectedNonce: String?, replyIntent: Intent): Boolean {
        if (expectedNonce.isNullOrEmpty()) return false
        val actual = replyIntent.getStringExtra(EXTRA_NONCE)
        return expectedNonce == actual
    }
}
