package fansirsqi.xposed.sesame.hook.core;

import android.os.Environment;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import fansirsqi.xposed.sesame.data.General;
import fansirsqi.xposed.sesame.util.Files;
import fansirsqi.xposed.sesame.util.Log;

/**
 * 跨进程 Hook 功能开关桥接。
 * 读取 config/hook_flags.json，所有磁盘 IO 均在后台守护线程执行，
 * 高频主线程回调（getCount/setAdapter/Dialog.show 等）只读 volatile 缓存，避免 FUSE 卡顿与 ANR。
 */
public final class FeatureFlagBridge {

    private static final String TAG = "FeatureFlagBridge";
    private static final String FLAGS_FILE_NAME = "hook_flags.json";
    private static final String KEY_AUTO_PUZZLE_CAPTCHA = "autoPuzzleCaptcha";
    private static final String KEY_UNLOCK_ACCOUNT_LIMIT = "unlockAccountLimit";
    private static final long CACHE_TTL_MS = 15_000L;

    private static volatile long lastCheckAtMs = 0L;
    private static volatile long lastModified = -1L;
    private static volatile boolean autoPuzzleCaptcha = false;
    private static volatile boolean unlockAccountLimit = false;
    private static final AtomicBoolean refreshInFlight = new AtomicBoolean(false);
    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "SesameHookFlagsIO");
        t.setDaemon(true);
        return t;
    });

    private FeatureFlagBridge() {
    }

    /** 直接拼路径，不触发 Files.<clinit> 的 mkdirs，确保子进程与早期启动也能安全读取。 */
    private static File resolveFlagsFileNoMkdirs() {
        File ext = Environment.getExternalStorageDirectory();
        return new File(
                new File(new File(new File(ext, "Android/media/" + General.PACKAGE_NAME),
                        Files.CONFIG_DIR_NAME), "config"),
                FLAGS_FILE_NAME
        );
    }

    /** 主动触发一次异步刷新，并在读取完成后回调（均在后台线程，避免阻塞启动/主线程）。 */
    public static void warmUp(Runnable onLoaded) {
        try {
            IO_EXECUTOR.execute(() -> {
                readFromDisk();
                if (onLoaded != null) {
                    try {
                        onLoaded.run();
                    } catch (Throwable t) {
                        Log.debug(TAG, "warmUp 回调异常: " + t.getMessage());
                    }
                }
            });
        } catch (Throwable t) {
            Log.debug(TAG, "warmUp 调度失败: " + t.getMessage());
        }
    }

    /** 主动触发一次异步刷新（可在 attach / 子进程启动时调用）。 */
    public static void warmUp() {
        scheduleRefreshIfStale(true);
    }

    private static void scheduleRefreshIfStale(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - lastCheckAtMs < CACHE_TTL_MS) {
            return;
        }
        if (!refreshInFlight.compareAndSet(false, true)) {
            return;
        }
        lastCheckAtMs = now;
        try {
            IO_EXECUTOR.execute(() -> {
                try {
                    readFromDisk();
                } finally {
                    refreshInFlight.set(false);
                }
            });
        } catch (Throwable t) {
            refreshInFlight.set(false);
        }
    }

    private static void readFromDisk() {
        try {
            File file = resolveFlagsFileNoMkdirs();
            if (!file.exists() || !file.canRead()) {
                lastModified = -1L;
                return;
            }
            long mod = file.lastModified();
            if (mod == lastModified) {
                return;
            }
            String content = readSmallUtf8File(file);
            if (content == null || content.trim().isEmpty()) {
                return;
            }
            JSONObject json = new JSONObject(content);
            autoPuzzleCaptcha = json.optBoolean(KEY_AUTO_PUZZLE_CAPTCHA, false);
            unlockAccountLimit = json.optBoolean(KEY_UNLOCK_ACCOUNT_LIMIT, false);
            lastModified = mod;
        } catch (Throwable t) {
            Log.debug(TAG, "读取 hook_flags.json 失败: " + t.getMessage());
        }
    }

    private static String readSmallUtf8File(File file) {
        try (FileInputStream fis = new FileInputStream(file);
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[1024];
            int len;
            while ((len = fis.read(buf)) != -1) {
                baos.write(buf, 0, len);
                if (baos.size() > 64 * 1024) {
                    return null;
                }
            }
            return baos.toString(StandardCharsets.UTF_8.name());
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void syncFromModel(boolean puzzleCaptchaEnabled, boolean unlockLimitEnabled) {
        autoPuzzleCaptcha = puzzleCaptchaEnabled;
        unlockAccountLimit = unlockLimitEnabled;
        lastCheckAtMs = System.currentTimeMillis();
        try {
            IO_EXECUTOR.execute(() -> {
                try {
                    File file = resolveFlagsFileNoMkdirs();
                    File parent = file.getParentFile();
                    if (parent != null && !parent.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        parent.mkdirs();
                    }
                    JSONObject json = new JSONObject();
                    json.put(KEY_AUTO_PUZZLE_CAPTCHA, puzzleCaptchaEnabled);
                    json.put(KEY_UNLOCK_ACCOUNT_LIMIT, unlockLimitEnabled);
                    if (Files.INSTANCE.write2FileAtomic(json.toString(), file)) {
                        lastModified = file.lastModified();
                    }
                } catch (Throwable t) {
                    Log.debug(TAG, "写入 hook_flags.json 失败: " + t.getMessage());
                }
            });
        } catch (Throwable t) {
            Log.debug(TAG, "提交写入 hook_flags.json 任务失败: " + t.getMessage());
        }
    }

    public static boolean isSlideCaptchaEnabled() {
        scheduleRefreshIfStale(false);
        return autoPuzzleCaptcha;
    }

    public static boolean isUnlockAccountLimitEnabled() {
        scheduleRefreshIfStale(false);
        return unlockAccountLimit;
    }

    public static boolean isAccountListProtected() {
        return isUnlockAccountLimitEnabled();
    }
}
