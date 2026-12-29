package fansirsqi.xposed.sesame.util

import android.content.Context
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 支付宝账号核心数据备份与恢复工具（输出到 Download/sesame-TK/alipay_backup）。
 *
 * 备份范围：
 * - databases/alipayclient.db（及 -journal/-wal/-shm）
 * - shared_prefs 下登录/认证/TID/设备相关 xml
 * - app_SGLib/、files/SGMANAGER_DATA2、files/bio_metainfo_cache、files/.7934039a7252be16
 * - files/antkv/、files/antsp/、files/client_db/
 *
 * 仅限本机使用，切勿外传备份包。
 */
object AlipayAccountBackup {

    private const val TAG = "AlipayAccountBackup"
    private const val ALIPAY_PKG = "com.eg.android.AlipayGphone"
    private const val ALIPAY_DATA_DIR = "/data/user/0/$ALIPAY_PKG"
    private const val BACKUP_FOLDER_NAME = "alipay_backup"
    private const val META_ENTRY_NAME = "backup_meta.json"
    private const val STATUS_FILE_NAME = "backup_status.json"
    private const val CANCEL_FLAG_FILE_NAME = "backup_cancel.flag"
    private const val IO_BUFFER_SIZE = 64 * 1024

    private val cancelRequested = AtomicBoolean(false)
    private val activeRootProcess = AtomicReference<Process?>(null)

    private class BackupCancelledException : RuntimeException("操作已中断取消")

    private val CORE_RELATIVE_PATHS = listOf(
        "databases/alipayclient.db",
        "databases/alipayclient.db-journal",
        "databases/alipayclient.db-wal",
        "databases/alipayclient.db-shm",
        "shared_prefs/AliAuthCache.xml",
        "shared_prefs/AliAuthUccCache.xml",
        "shared_prefs/nebulax_login_store.xml",
        "shared_prefs/login_token_rpc.xml",
        "shared_prefs/isAutoLogin.xml",
        "shared_prefs/net_cookie_sp.xml",
        "shared_prefs/com.alipay.android.phone.wallet.accountauth.xml",
        "shared_prefs/loginOperateSharedDataStore.xml",
        "shared_prefs/alipay_tid_storage.xml",
        "shared_prefs/alipay_vkey_random.xml",
        "app_SGLib",
        "files/SGMANAGER_DATA2",
        "files/bio_metainfo_cache",
        "files/.7934039a7252be16",
        "files/antkv",
        "files/antsp",
        "files/client_db"
    )

    data class BackupInfo(
        val file: File,
        val backupTimeMs: Long,
        val backupTimeText: String,
        val alipayVersion: String,
        val fileCount: Int,
        val totalBytes: Long,
        val includedPaths: List<String>
    )

    data class OpResult(
        val success: Boolean,
        val message: String,
        val file: File? = null,
        val cancelled: Boolean = false
    )

    data class BackupStatus(
        val operation: String,
        val state: String,
        val mode: String,
        val currentCount: Int,
        val totalCount: Int,
        val message: String,
        val fileName: String,
        val updatedAtMs: Long
    ) {
        val progress: Float?
            get() = if (totalCount > 0) (currentCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f) else null
    }

    @JvmStatic
    fun writeStatus(
        operation: String,
        state: String,
        mode: String,
        currentCount: Int = 0,
        totalCount: Int = 0,
        message: String = "",
        fileName: String = ""
    ) {
        runCatching {
            val file = File(getBackupDir(), STATUS_FILE_NAME)
            val tmp = File(getBackupDir(), "$STATUS_FILE_NAME.tmp")
            val json = JSONObject()
                .put("operation", operation)
                .put("state", state)
                .put("mode", mode)
                .put("currentCount", currentCount)
                .put("totalCount", totalCount)
                .put("message", message)
                .put("fileName", fileName)
                .put("updatedAtMs", System.currentTimeMillis())
            tmp.writeText(json.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(json.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    @JvmStatic
    fun readStatus(): BackupStatus? = runCatching {
        val file = File(getBackupDir(), STATUS_FILE_NAME)
        if (!file.isFile) return@runCatching null
        val obj = JSONObject(file.readText(Charsets.UTF_8))
        BackupStatus(
            operation = obj.optString("operation"),
            state = obj.optString("state"),
            mode = obj.optString("mode"),
            currentCount = obj.optInt("currentCount", 0),
            totalCount = obj.optInt("totalCount", 0),
            message = obj.optString("message"),
            fileName = obj.optString("fileName"),
            updatedAtMs = obj.optLong("updatedAtMs", 0L)
        )
    }.getOrNull()

    @JvmStatic
    fun clearStatus() {
        runCatching { File(getBackupDir(), STATUS_FILE_NAME).delete() }
    }

    @JvmStatic
    fun requestCancel() {
        cancelRequested.set(true)
        runCatching { activeRootProcess.getAndSet(null)?.destroyForcibly() }
        runCatching { File(getBackupDir(), CANCEL_FLAG_FILE_NAME).writeText("1", Charsets.UTF_8) }
    }

    @JvmStatic
    fun resetCancelState() {
        cancelRequested.set(false)
        runCatching { File(getBackupDir(), CANCEL_FLAG_FILE_NAME).delete() }
    }

    private fun isCancelRequested(lastDiskCheckMs: LongArray? = null, checkDisk: Boolean = true): Boolean {
        if (cancelRequested.get()) return true
        if (!checkDisk) return false
        val now = System.currentTimeMillis()
        if (lastDiskCheckMs != null && now - lastDiskCheckMs[0] < 80L) {
            return false
        }
        if (lastDiskCheckMs != null) {
            lastDiskCheckMs[0] = now
        }
        val flagged = runCatching { File(getBackupDir(), CANCEL_FLAG_FILE_NAME).exists() }.getOrDefault(false)
        if (flagged) {
            cancelRequested.set(true)
        }
        return flagged
    }

    private fun throwIfCancelled(lastDiskCheckMs: LongArray? = null, checkDisk: Boolean = true) {
        if (isCancelRequested(lastDiskCheckMs, checkDisk)) {
            throw BackupCancelledException()
        }
    }

    @JvmStatic
    fun getBackupDir(): File {
        val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        return File(File(downloads, Files.CONFIG_DIR_NAME), BACKUP_FOLDER_NAME).apply { mkdirs() }
    }

    @JvmStatic
    fun deleteBackup(backupZip: File): Boolean {
        val ok = runCatching { backupZip.delete() }.getOrDefault(false)
        Log.runtime(TAG, "删除备份 ${backupZip.name}: ${if (ok) "成功" else "失败"}")
        return ok
    }

    @JvmStatic
    fun listBackups(): List<BackupInfo> {
        val dir = getBackupDir()
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".zip") } ?: return emptyList()
        return files.mapNotNull { file ->
            readBackupMeta(file) ?: BackupInfo(
                file = file,
                backupTimeMs = file.lastModified(),
                backupTimeText = formatTime(file.lastModified()),
                alipayVersion = "未知",
                fileCount = 0,
                totalBytes = file.length(),
                includedPaths = emptyList()
            )
        }.sortedByDescending { it.backupTimeMs }
    }

    /**
     * 免 Root 版本：在目标应用（支付宝）进程内使用其自身 Context 直接备份到 Download/sesame-TK/alipay_backup。
     */
    @JvmStatic
    fun backupFromHostContext(hostContext: Context): OpResult {
        cancelRequested.set(false)
        val startedAt = System.currentTimeMillis()
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date(startedAt))
        val outZip = File(getBackupDir(), "alipay_acct_$timeStamp.zip")
        val tmpZip = File(getBackupDir(), "alipay_acct_$timeStamp.zip.tmp")
        val dataDir = hostContext.applicationInfo.dataDir.let { File(it) }
        val diskCheckStamp = longArrayOf(0L)

        return try {
            throwIfCancelled(diskCheckStamp)
            writeStatus("BACKUP", "RUNNING", "HOST", 0, 0, "正在扫描支付宝核心账号数据...")
            val filesToPack = mutableListOf<Pair<File, String>>()
            val basePath = dataDir.absolutePath.trimEnd('/') + "/"
            for (rel in CORE_RELATIVE_PATHS) {
                throwIfCancelled(diskCheckStamp)
                val target = File(dataDir, rel)
                if (!target.exists()) continue
                if (target.isFile) {
                    filesToPack.add(target to target.absolutePath.removePrefix(basePath))
                } else {
                    target.walkTopDown().filter { it.isFile }.forEach { f ->
                        throwIfCancelled(diskCheckStamp)
                        filesToPack.add(f to f.absolutePath.removePrefix(basePath))
                    }
                }
            }
            File(dataDir, "shared_prefs").listFiles { f ->
                f.isFile && f.name.startsWith("AntUsers_v1.0_") && f.name.endsWith(".xml")
            }?.forEach { f ->
                throwIfCancelled(diskCheckStamp)
                filesToPack.add(f to f.absolutePath.removePrefix(basePath))
            }

            if (filesToPack.isEmpty()) {
                val msg = "未找到可备份的支付宝账号数据"
                writeStatus("BACKUP", "FAILED", "HOST", 0, 0, msg)
                return OpResult(false, msg)
            }

            val totalBytes = filesToPack.sumOf { it.first.length() }
            val topEntries = filesToPack.map { it.second.substringBefore('/') }.distinct().sorted()
            val alipayVer = readAlipayVersion(hostContext)
            val metaJson = JSONObject()
                .put("backupTimeMs", startedAt)
                .put("backupTimeText", formatTime(startedAt))
                .put("alipayVersion", alipayVer)
                .put("fileCount", filesToPack.size)
                .put("totalBytes", totalBytes)
                .put("includedPaths", JSONArray(topEntries))

            val totalFiles = filesToPack.size
            writeStatus("BACKUP", "RUNNING", "HOST", 0, totalFiles, "正在打包核心数据 (0/$totalFiles · ${formatBytes(totalBytes)})...")

            ZipOutputStream(BufferedOutputStream(FileOutputStream(tmpZip), IO_BUFFER_SIZE)).use { zos ->
                zos.setLevel(Deflater.BEST_SPEED)
                zos.putNextEntry(ZipEntry(META_ENTRY_NAME))
                zos.write(metaJson.toString(2).toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                val buf = ByteArray(IO_BUFFER_SIZE)
                var lastReportAt = 0L
                for ((idx, pair) in filesToPack.withIndex()) {
                    throwIfCancelled(diskCheckStamp)
                    val (file, relName) = pair
                    zos.putNextEntry(ZipEntry(relName))
                    FileInputStream(file).use { fis ->
                        while (true) {
                            throwIfCancelled(diskCheckStamp)
                            val n = fis.read(buf)
                            if (n <= 0) break
                            zos.write(buf, 0, n)
                        }
                    }
                    zos.closeEntry()
                    val now = System.currentTimeMillis()
                    if (idx + 1 == totalFiles || now - lastReportAt >= 250L) {
                        lastReportAt = now
                        writeStatus(
                            "BACKUP", "RUNNING", "HOST", idx + 1, totalFiles,
                            "正在打包核心数据 (${idx + 1}/$totalFiles · ${formatBytes(totalBytes)})..."
                        )
                    }
                }
            }
            throwIfCancelled(diskCheckStamp)
            if (!tmpZip.renameTo(outZip)) {
                tmpZip.copyTo(outZip, overwrite = true)
                tmpZip.delete()
            }
            val elapsedMs = System.currentTimeMillis() - startedAt
            val msg = "备份成功（免Root）\n文件：${outZip.name}\n版本：$alipayVer\n文件数：${filesToPack.size}（${formatBytes(totalBytes)}）\n耗时：${elapsedMs}ms"
            writeStatus("BACKUP", "SUCCESS", "HOST", totalFiles, totalFiles, msg, outZip.name)
            Log.runtime(TAG, msg.replace('\n', ' '))
            OpResult(true, msg, outZip)
        } catch (_: BackupCancelledException) {
            val msg = "已中断取消免Root备份"
            Log.runtime(TAG, msg)
            runCatching { tmpZip.delete() }
            runCatching { outZip.delete() }
            writeStatus("BACKUP", "CANCELLED", "HOST", 0, 0, msg)
            OpResult(false, msg, cancelled = true)
        } catch (t: Throwable) {
            val msg = "免Root备份失败: ${t.message}"
            Log.runtime(TAG, msg)
            runCatching { tmpZip.delete() }
            runCatching { outZip.delete() }
            writeStatus("BACKUP", "FAILED", "HOST", 0, 0, msg)
            OpResult(false, msg)
        } finally {
            resetCancelState()
        }
    }

    /**
     * 免 Root 版本：在目标应用（支付宝）进程内使用其自身 Context 直接恢复备份。
     */
    @JvmStatic
    fun restoreFromHostContext(hostContext: Context, backupZip: File): OpResult {
        cancelRequested.set(false)
        if (!backupZip.isFile) {
            val msg = "备份文件不存在: ${backupZip.name}"
            writeStatus("RESTORE", "FAILED", "HOST", 0, 0, msg, backupZip.name)
            return OpResult(false, msg)
        }
        val startedAt = System.currentTimeMillis()
        val dataDir = File(hostContext.applicationInfo.dataDir)
        val totalFiles = readBackupMeta(backupZip)?.fileCount ?: 0
        val diskCheckStamp = longArrayOf(0L)
        var restoredCount = 0
        return try {
            throwIfCancelled(diskCheckStamp)
            writeStatus("RESTORE", "RUNNING", "HOST", 0, totalFiles, "正在解压恢复 ${backupZip.name}...", backupZip.name)
            val buf = ByteArray(IO_BUFFER_SIZE)
            var lastReportAt = 0L
            for (sideRel in STALE_SQLITE_SIDE_FILES) {
                runCatching { File(dataDir, sideRel).delete() }
            }
            ZipInputStream(FileInputStream(backupZip)).use { zis ->
                while (true) {
                    throwIfCancelled(diskCheckStamp)
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory || entry.name == META_ENTRY_NAME) {
                        zis.closeEntry()
                        continue
                    }
                    val outFile = File(dataDir, entry.name)
                    if (!outFile.canonicalPath.startsWith(dataDir.canonicalPath + File.separator)) {
                        zis.closeEntry()
                        continue
                    }
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        while (true) {
                            throwIfCancelled(diskCheckStamp)
                            val n = zis.read(buf)
                            if (n <= 0) break
                            fos.write(buf, 0, n)
                        }
                    }
                    restoredCount++
                    zis.closeEntry()
                    val now = System.currentTimeMillis()
                    if (now - lastReportAt >= 250L) {
                        lastReportAt = now
                        val progressText = if (totalFiles > 0) "($restoredCount/$totalFiles)" else "(已恢复 $restoredCount 个)"
                        writeStatus("RESTORE", "RUNNING", "HOST", restoredCount, totalFiles, "正在恢复账号数据 $progressText...", backupZip.name)
                    }
                }
            }
            val elapsedMs = System.currentTimeMillis() - startedAt
            val msg = "恢复成功（免Root）\n恢复文件：$restoredCount 个\n耗时：${elapsedMs}ms\n请强行停止并重新打开支付宝"
            writeStatus("RESTORE", "SUCCESS", "HOST", restoredCount, totalFiles.coerceAtLeast(restoredCount), msg, backupZip.name)
            Log.runtime(TAG, msg.replace('\n', ' '))
            OpResult(true, msg, backupZip)
        } catch (_: BackupCancelledException) {
            val msg = "已中断取消免Root恢复（已写入 $restoredCount 个文件）"
            Log.runtime(TAG, msg)
            writeStatus("RESTORE", "CANCELLED", "HOST", restoredCount, totalFiles, msg, backupZip.name)
            OpResult(false, msg, cancelled = true)
        } catch (t: Throwable) {
            val msg = "免Root恢复失败: ${t.message}"
            Log.runtime(TAG, msg)
            writeStatus("RESTORE", "FAILED", "HOST", 0, totalFiles, msg, backupZip.name)
            OpResult(false, msg)
        } finally {
            resetCancelState()
        }
    }

    private val STALE_SQLITE_SIDE_FILES = listOf(
        "databases/alipayclient.db-wal",
        "databases/alipayclient.db-shm",
        "databases/alipayclient.db-journal"
    )

    /**
     * 通过 Root (su) 执行备份，输出到 Download/sesame-TK/alipay_backup。
     */
    @JvmStatic
    fun backupWithRoot(context: Context): OpResult {
        resetCancelState()
        if (!hasRootAccess()) {
            return OpResult(false, "未检测到 Root (su) 权限：请在 KernelSU/Magisk 中授予本应用 Root 权限后再备份")
        }
        val startedAt = System.currentTimeMillis()
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date(startedAt))
        val backupDir = getBackupDir()
        val stageDir = File(context.cacheDir, "alipay_backup_stage_$timeStamp")
        val outZip = File(backupDir, "alipay_acct_$timeStamp.zip")
        val tmpZip = File(backupDir, "alipay_acct_$timeStamp.zip.tmp")
        val alipayDataDir = resolveAlipayDataDir(context)

        return try {
            throwIfCancelled(checkDisk = false)
            stageDir.deleteRecursively()
            stageDir.mkdirs()

            val alipayVer = readAlipayVersion(context)
            val included = mutableListOf<String>()

            // 复制固定核心文件/目录 + 匹配 AntUsers_v1.0_*.xml
            val copyScript = buildString {
                append("mkdir -p '${stageDir.absolutePath}'; ")
                for (rel in CORE_RELATIVE_PATHS) {
                    val src = "$alipayDataDir/$rel"
                    val dst = "${stageDir.absolutePath}/$rel"
                    val dstParent = dst.substringBeforeLast('/')
                    append("if [ -e '$src' ]; then mkdir -p '$dstParent' && cp -rf '$src' '$dst'; fi; ")
                }
                append("for f in '$alipayDataDir'/shared_prefs/AntUsers_v1.0_*.xml; do ")
                append("if [ -f \"\$f\" ]; then mkdir -p '${stageDir.absolutePath}/shared_prefs' && cp -f \"\$f\" '${stageDir.absolutePath}/shared_prefs/'; fi; ")
                append("done; ")
                append("chmod -R a+rX '${stageDir.absolutePath}'")
            }
            val copyRes = execSu(copyScript, timeoutSec = 180L, cancellable = true)
            throwIfCancelled(checkDisk = false)
            if (copyRes.first != 0) {
                return OpResult(false, "复制支付宝数据失败: ${copyRes.second.ifBlank { "exit=${copyRes.first}" }}")
            }

            // 统计并写入元数据
            val collectedFiles = stageDir.walkTopDown().filter { it.isFile }.toList()
            if (collectedFiles.isEmpty()) {
                return OpResult(false, "未找到可备份的支付宝账号数据")
            }
            val totalBytes = collectedFiles.sumOf { it.length() }
            val topEntries = stageDir.listFiles()?.map { it.name }?.sorted().orEmpty()
            included.addAll(topEntries)

            val metaJson = JSONObject()
                .put("backupTimeMs", startedAt)
                .put("backupTimeText", formatTime(startedAt))
                .put("alipayVersion", alipayVer)
                .put("fileCount", collectedFiles.size)
                .put("totalBytes", totalBytes)
                .put("includedPaths", JSONArray(included))

            // 打包 zip（临时文件原子替换 + 64KB 缓冲 + 快速压缩）
            ZipOutputStream(BufferedOutputStream(FileOutputStream(tmpZip), IO_BUFFER_SIZE)).use { zos ->
                zos.setLevel(Deflater.BEST_SPEED)
                val metaBytes = metaJson.toString(2).toByteArray(Charsets.UTF_8)
                zos.putNextEntry(ZipEntry(META_ENTRY_NAME))
                zos.write(metaBytes)
                zos.closeEntry()

                val buf = ByteArray(IO_BUFFER_SIZE)
                val basePath = stageDir.absolutePath.trimEnd('/') + "/"
                for (f in collectedFiles) {
                    throwIfCancelled(checkDisk = false)
                    val relName = f.absolutePath.removePrefix(basePath)
                    zos.putNextEntry(ZipEntry(relName))
                    FileInputStream(f).use { fis ->
                        while (true) {
                            throwIfCancelled(checkDisk = false)
                            val n = fis.read(buf)
                            if (n <= 0) break
                            zos.write(buf, 0, n)
                        }
                    }
                    zos.closeEntry()
                }
            }
            throwIfCancelled(checkDisk = false)
            if (!tmpZip.renameTo(outZip)) {
                tmpZip.copyTo(outZip, overwrite = true)
                tmpZip.delete()
            }

            val elapsedMs = System.currentTimeMillis() - startedAt
            val msg = "备份成功\n文件：${outZip.name}\n版本：$alipayVer\n文件数：${collectedFiles.size}（${formatBytes(totalBytes)}）\n耗时：${elapsedMs}ms"
            Log.runtime(TAG, msg.replace('\n', ' '))
            OpResult(true, msg, outZip)
        } catch (_: BackupCancelledException) {
            val msg = "已中断取消备份"
            Log.runtime(TAG, msg)
            runCatching { tmpZip.delete() }
            runCatching { outZip.delete() }
            OpResult(false, msg, cancelled = true)
        } catch (t: Throwable) {
            Log.runtime(TAG, "备份异常: ${t.message}")
            runCatching { tmpZip.delete() }
            runCatching { outZip.delete() }
            OpResult(false, "备份失败: ${t.message}")
        } finally {
            resetCancelState()
            runCatching { execSu("rm -rf '${stageDir.absolutePath}'") }
            runCatching { stageDir.deleteRecursively() }
        }
    }

    /**
     * 通过 Root (su) 恢复指定备份包到当前已安装的支付宝。
     */
    @JvmStatic
    fun restoreWithRoot(context: Context, backupZip: File): OpResult {
        resetCancelState()
        if (!hasRootAccess()) {
            return OpResult(false, "未检测到 Root (su) 权限：请在 KernelSU/Magisk 中授予本应用 Root 权限后再恢复")
        }
        if (!backupZip.isFile) {
            return OpResult(false, "备份文件不存在: ${backupZip.name}")
        }
        val uid = resolveAlipayUid(context)
            ?: return OpResult(false, "未检测到已安装的支付宝，请先安装目标版本支付宝后再恢复")
        val alipayDataDir = resolveAlipayDataDir(context)

        val startedAt = System.currentTimeMillis()
        val stageDir = File(context.cacheDir, "alipay_restore_stage_$startedAt")
        return try {
            throwIfCancelled(checkDisk = false)
            stageDir.deleteRecursively()
            stageDir.mkdirs()

            var restoredCount = 0
            val buf = ByteArray(IO_BUFFER_SIZE)
            ZipInputStream(FileInputStream(backupZip)).use { zis ->
                while (true) {
                    throwIfCancelled(checkDisk = false)
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory || entry.name == META_ENTRY_NAME) {
                        zis.closeEntry()
                        continue
                    }
                    // 防 Zip Slip
                    val outFile = File(stageDir, entry.name)
                    if (!outFile.canonicalPath.startsWith(stageDir.canonicalPath + File.separator)) {
                        zis.closeEntry()
                        continue
                    }
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        while (true) {
                            throwIfCancelled(checkDisk = false)
                            val n = zis.read(buf)
                            if (n <= 0) break
                            fos.write(buf, 0, n)
                        }
                    }
                    restoredCount++
                    zis.closeEntry()
                }
            }

            if (restoredCount == 0) {
                return OpResult(false, "备份包为空，未恢复任何文件")
            }

            val restoreScript = buildString {
                append("am force-stop $ALIPAY_PKG; ")
                for (sideRel in STALE_SQLITE_SIDE_FILES) {
                    append("rm -f '$alipayDataDir/$sideRel'; ")
                }
                append("cp -rf '${stageDir.absolutePath}/.' '$alipayDataDir/'; ")
                append("chown -R $uid:$uid '$alipayDataDir/databases' '$alipayDataDir/shared_prefs' '$alipayDataDir/app_SGLib' '$alipayDataDir/files' 2>/dev/null || true; ")
                append("restorecon -R '$alipayDataDir' 2>/dev/null || true")
            }
            val execRes = execSu(restoreScript, timeoutSec = 180L, cancellable = true)
            throwIfCancelled(checkDisk = false)
            if (execRes.first != 0) {
                return OpResult(false, "恢复写入失败: ${execRes.second.ifBlank { "exit=${execRes.first}" }}")
            }

            val elapsedMs = System.currentTimeMillis() - startedAt
            val msg = "恢复成功（${backupZip.name}）\n恢复文件：$restoredCount 个\n目标 UID：$uid\n耗时：${elapsedMs}ms\n现在可以打开支付宝验证登录状态"
            Log.runtime(TAG, msg.replace('\n', ' '))
            OpResult(true, msg, backupZip)
        } catch (_: BackupCancelledException) {
            val msg = "已中断取消恢复"
            Log.runtime(TAG, msg)
            OpResult(false, msg, cancelled = true)
        } catch (t: Throwable) {
            Log.runtime(TAG, "恢复异常: ${t.message}")
            OpResult(false, "恢复失败: ${t.message}")
        } finally {
            resetCancelState()
            runCatching { stageDir.deleteRecursively() }
        }
    }

    private fun readBackupMeta(zipFile: File): BackupInfo? = runCatching {
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (entry.name == META_ENTRY_NAME) {
                    val text = zis.bufferedReader(Charsets.UTF_8).readText()
                    val obj = JSONObject(text)
                    val paths = mutableListOf<String>()
                    val arr = obj.optJSONArray("includedPaths")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val p = arr.optString(i)
                            if (p.isNotEmpty()) paths.add(p)
                        }
                    }
                    return@runCatching BackupInfo(
                        file = zipFile,
                        backupTimeMs = obj.optLong("backupTimeMs", zipFile.lastModified()),
                        backupTimeText = obj.optString("backupTimeText").ifEmpty { formatTime(zipFile.lastModified()) },
                        alipayVersion = obj.optString("alipayVersion").ifEmpty { "未知" },
                        fileCount = obj.optInt("fileCount", 0),
                        totalBytes = obj.optLong("totalBytes", zipFile.length()),
                        includedPaths = paths
                    )
                }
                zis.closeEntry()
            }
        }
        null
    }.getOrNull()

    private fun readAlipayVersion(context: Context): String = runCatching {
        val info = context.packageManager.getPackageInfo(ALIPAY_PKG, 0)
        "${info.versionName} (${info.longVersionCode})"
    }.getOrDefault("未知")

    private fun resolveAlipayUid(context: Context): Int? = runCatching {
        context.packageManager.getApplicationInfo(ALIPAY_PKG, 0).uid
    }.getOrNull()

    private fun resolveAlipayDataDir(context: Context): String = runCatching {
        context.packageManager.getApplicationInfo(ALIPAY_PKG, 0).dataDir
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: ALIPAY_DATA_DIR

    private fun hasRootAccess(): Boolean = runCatching {
        execSu("id").let { it.first == 0 && it.second.contains("uid=0") }
    }.getOrDefault(false)

    private fun execSu(command: String, timeoutSec: Long = 30L, cancellable: Boolean = false): Pair<Int, String> {
        val process = ProcessBuilder("su", "-c", command)
            .redirectErrorStream(true)
            .start()
        if (cancellable) {
            activeRootProcess.set(process)
        }
        val outputBuf = StringBuilder()
        val readerThread = Thread {
            runCatching {
                outputBuf.append(process.inputStream.bufferedReader(Charsets.UTF_8).readText())
            }
        }.apply { isDaemon = true; start() }
        try {
            val deadline = System.currentTimeMillis() + timeoutSec * 1000L
            while (true) {
                if (cancellable && cancelRequested.get()) {
                    process.destroyForcibly()
                    throw BackupCancelledException()
                }
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0L) {
                    process.destroyForcibly()
                    return -1 to "su 命令超时（${timeoutSec}s）"
                }
                val slice = if (cancellable) minOf(remaining, 150L) else remaining
                if (process.waitFor(slice, TimeUnit.MILLISECONDS)) {
                    break
                }
            }
            runCatching { readerThread.join(1000L) }
            return process.exitValue() to outputBuf.toString().trim()
        } finally {
            if (cancellable) {
                activeRootProcess.compareAndSet(process, null)
            }
        }
    }

    private fun formatTime(ms: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(ms))

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "${bytes}B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.getDefault(), "%.1fKB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.getDefault(), "%.2fMB", mb)
    }
}
