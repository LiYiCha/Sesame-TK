package fansirsqi.xposed.sesame.hook.account;

import android.os.Bundle;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;

import de.robv.android.xposed.XposedHelpers;
import fansirsqi.xposed.sesame.hook.ApplicationHook;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.StringUtil;
import fansirsqi.xposed.sesame.util.maps.UserMap;

/**
 * 支付宝进程内账号读取与手动切换桥接。
 * 读取走 AccountService.getLoginedAlipayUser()（不受账号管理页 5 个上限影响）；
 * 切换走 LoginService 7 参 login(type=switchAccount)，带 25 秒超时与状态码解析。
 */
public final class AlipayAccountSwitchBridge {

    private static final String TAG = "AccountSwitchBridge";
    private static final String SERVICE_PREFIX = "com.alipay.mobile.framework.service.ext.security.";
    private static final int STATUS_SUCCESS = 1000;
    private static final int STATUS_NEED_RELOGIN = 1014;
    private static final long SWITCH_CALL_TIMEOUT_MILLIS = 25_000L;

    private static final ExecutorService SWITCH_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "SesameManualAccountSwitch");
        thread.setDaemon(true);
        return thread;
    });
    private static final AtomicBoolean switchInFlight = new AtomicBoolean(false);

    private AlipayAccountSwitchBridge() {
    }

    /** 保留宿主原始 AlipayUser 对象列表，供账号管理页适配器兜底替换。 */
    public static List<?> rawAccounts() {
        try {
            Object accountService = service("AccountService");
            Object raw = XposedHelpers.callMethod(accountService, "getLoginedAlipayUser");
            if (raw instanceof List && !((List<?>) raw).isEmpty()) {
                return new ArrayList<>((List<?>) raw);
            }
        } catch (Throwable t) {
            Log.debug(TAG, "读取原始账号列表失败: " + t.getMessage());
        }
        return Collections.emptyList();
    }

    /** 当前登录账号 uid，读取失败时回退 UserMap.currentUid。 */
    public static String currentUid() {
        try {
            Object userInfo = XposedHelpers.callMethod(service("AuthService"), "getUserInfo");
            if (userInfo != null) {
                String uid = readString(userInfo, "getUserId");
                if (!StringUtil.isEmpty(uid)) {
                    return uid;
                }
            }
        } catch (Throwable t) {
            Log.debug(TAG, "读取当前账号失败: " + t.getMessage());
        }
        return UserMap.currentUid;
    }

    /** 读取支付宝本地已保存的全部登录账号（按 uid 去重）。 */
    public static List<HostAccount> accounts() {
        LinkedHashMap<String, HostAccount> result = new LinkedHashMap<>();
        String current = currentUid();
        try {
            Object accountService = service("AccountService");
            Object raw = XposedHelpers.callMethod(accountService, "getLoginedAlipayUser");
            if (raw instanceof List) {
                for (Object item : (List<?>) raw) {
                    if (item == null) continue;
                    String uid = readString(item, "getUserId");
                    if (!isValidUid(uid)) continue;
                    String loginId = readString(item, "getLogonId");
                    String displayName = readString(item, "getDisplayName");
                    if (!result.containsKey(uid)) {
                        result.put(uid, new HostAccount(
                                uid,
                                loginId == null ? "" : loginId,
                                buildLabel(displayName, loginId),
                                maskUid(uid),
                                uid.equals(current)
                        ));
                    }
                }
            }
        } catch (Throwable t) {
            Log.error(TAG, "读取登录账号列表失败: " + t.getMessage());
        }
        if (isValidUid(current) && !result.containsKey(current)) {
            try {
                Object userInfo = XposedHelpers.callMethod(service("AuthService"), "getUserInfo");
                String loginId = readString(userInfo, "getLogonId");
                String displayName = readString(userInfo, "getUserName");
                result.put(current, new HostAccount(
                        current,
                        loginId == null ? "" : loginId,
                        buildLabel(displayName, loginId),
                        maskUid(current),
                        true
                ));
            } catch (Throwable ignored) {
            }
        }
        return new ArrayList<>(result.values());
    }

    /** 手动切换到指定账号（带并发保护与 25 秒超时）。 */
    public static SwitchResult switchTo(String uid, String loginId) {
        if (!isValidUid(uid) || StringUtil.isEmpty(loginId)) {
            return new SwitchResult(false, false, "缺少账号登录标识，无法切换", currentUid());
        }
        if (switchInFlight.get()) {
            return new SwitchResult(false, false, "上一次切号尚未结束，请稍后重试", currentUid());
        }
        String beforeUid = currentUid();
        if (uid.equals(beforeUid)) {
            return new SwitchResult(true, false, "当前已是该账号", beforeUid);
        }
        final Object loginService;
        final Method loginMethod;
        try {
            loginService = service("LoginService");
            loginMethod = findLoginMethod(loginService.getClass());
        } catch (Throwable t) {
            return new SwitchResult(false, false, "获取登录服务失败: " + t.getMessage(), currentUid());
        }
        if (loginMethod == null) {
            return new SwitchResult(false, false, "当前支付宝版本未找到切号接口", currentUid());
        }

        Bundle bundle = new Bundle();
        bundle.putString("targetUid", uid);
        Log.runtime(TAG, "发起手动切号 -> " + maskLoginId(loginId) + " (" + maskUid(uid) + ")");

        if (!switchInFlight.compareAndSet(false, true)) {
            return new SwitchResult(false, false, "切号请求正在执行中，请稍候", currentUid());
        }
        Object result;
        try {
            Future<Object> future = SWITCH_EXECUTOR.submit(() -> {
                try {
                    return loginMethod.invoke(loginService, loginId, null, "switchAccount", null, null, true, bundle);
                } finally {
                    switchInFlight.set(false);
                }
            });
            try {
                result = future.get(SWITCH_CALL_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
            } catch (TimeoutException te) {
                future.cancel(true);
                String afterUid = currentUid();
                if (uid.equals(afterUid)) {
                    return new SwitchResult(true, false, "已切换到目标账号", afterUid);
                }
                Log.runtime(TAG, "手动切号等待超时 (25s): " + maskUid(uid));
                return new SwitchResult(false, false, "切号响应超时（25s），请稍后刷新查看当前账号", afterUid);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                future.cancel(true);
                return new SwitchResult(false, false, "切号任务被中断", currentUid());
            }
        } catch (Throwable t) {
            switchInFlight.set(false);
            Log.error(TAG, "调用切号接口异常: " + t.getMessage());
            return new SwitchResult(false, false, "切号调用异常: " + t.getMessage(), currentUid());
        }

        boolean accepted = isSwitchAccepted(result);
        boolean needRelogin = Integer.valueOf(STATUS_NEED_RELOGIN).equals(readStatus(result));
        if (needRelogin) {
            return new SwitchResult(false, true, "目标账号登录凭证已失效（1014），请先在支付宝内手动登录一次", currentUid());
        }
        if (!accepted) {
            Integer code = readStatus(result);
            String hint = code != null ? "（状态码 " + code + "）" : "";
            return new SwitchResult(false, false, "支付宝未接受切号请求" + hint, currentUid());
        }

        // 轮询最多 6 秒确认宿主 currentUid 已切换
        String finalUid = currentUid();
        long deadline = System.currentTimeMillis() + 6_000L;
        while (!uid.equals(finalUid) && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(300L);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
            finalUid = currentUid();
        }
        if (uid.equals(finalUid)) {
            Log.runtime(TAG, "手动切号成功 -> " + maskUid(finalUid));
            return new SwitchResult(true, false, "切换成功", finalUid);
        }
        return new SwitchResult(false, false, "已发送切号请求，但当前账号尚未变更，请稍后刷新确认", finalUid);
    }

    private static boolean isSwitchAccepted(Object result) {
        if (result == null) return false;
        if (result instanceof Boolean) return (Boolean) result;
        Integer status = readStatus(result);
        if (status != null) {
            return status == STATUS_SUCCESS;
        }
        try {
            Object flag = XposedHelpers.callMethod(result, "getLoginFlag");
            if (flag != null) return Boolean.TRUE.equals(flag);
        } catch (Throwable ignored) {
        }
        try {
            Object flag = XposedHelpers.getObjectField(result, "loginFlag");
            if (flag != null) return Boolean.TRUE.equals(flag);
        } catch (Throwable ignored) {
        }
        return true;
    }

    private static Integer readStatus(Object result) {
        if (result == null) return null;
        try {
            Object status = XposedHelpers.callMethod(result, "getResultStatus");
            if (status instanceof Number) return ((Number) status).intValue();
        } catch (Throwable ignored) {
        }
        try {
            Object status = XposedHelpers.getObjectField(result, "resultStatus");
            if (status instanceof Number) return ((Number) status).intValue();
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Method findLoginMethod(Class<?> clazz) {
        Method fallback = null;
        for (Class<?> c = clazz; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Method method : c.getDeclaredMethods()) {
                Class<?>[] types = method.getParameterTypes();
                if ("login".equals(method.getName()) && types.length == 7
                        && types[0] == String.class && types[2] == String.class
                        && types[5] == Boolean.TYPE && types[6] == Bundle.class) {
                    try {
                        method.setAccessible(true);
                        return method;
                    } catch (Throwable ignored) {
                        fallback = method;
                    }
                }
            }
        }
        if (fallback == null) {
            for (Method method : clazz.getMethods()) {
                Class<?>[] types = method.getParameterTypes();
                if ("login".equals(method.getName()) && types.length == 7
                        && types[0] == String.class && types[2] == String.class
                        && types[5] == Boolean.TYPE && types[6] == Bundle.class) {
                    return method;
                }
            }
        }
        return fallback;
    }

    private static Object service(String name) {
        Object context = ApplicationHook.getMicroApplicationContext();
        if (context == null) {
            throw new IllegalStateException("MicroApplicationContext 未就绪");
        }
        Object svc = XposedHelpers.callMethod(context, "findServiceByInterface", SERVICE_PREFIX + name);
        if (svc == null) {
            throw new IllegalStateException("未找到服务: " + name);
        }
        return svc;
    }

    private static String readString(Object target, String methodName) {
        if (target == null) return null;
        try {
            Object value = XposedHelpers.callMethod(target, methodName);
            return value == null ? null : String.valueOf(value);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String buildLabel(String displayName, String loginId) {
        String masked = maskLoginId(loginId);
        if (!StringUtil.isEmpty(displayName)) {
            return StringUtil.isEmpty(masked) ? displayName : displayName + " (" + masked + ")";
        }
        return !StringUtil.isEmpty(masked) ? masked : "未知账号";
    }

    private static String maskUid(String uid) {
        if (StringUtil.isEmpty(uid)) return "null";
        if (uid.length() <= 4) return "****";
        return uid.substring(0, 2) + "****" + uid.substring(uid.length() - 2);
    }

    private static String maskLoginId(String loginId) {
        if (StringUtil.isEmpty(loginId)) return "";
        if (loginId.length() <= 4) return loginId;
        if (loginId.length() <= 8) {
            return loginId.substring(0, 2) + "****" + loginId.substring(loginId.length() - 2);
        }
        return loginId.substring(0, 3) + "****" + loginId.substring(loginId.length() - 4);
    }

    private static boolean isValidUid(String uid) {
        if (StringUtil.isEmpty(uid) || uid.length() > 128) return false;
        for (int i = 0; i < uid.length(); i++) {
            char c = uid.charAt(i);
            boolean ok = (c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || c == '_' || c == '@' || c == '.' || c == '+' || c == ':' || c == '-';
            if (!ok) return false;
        }
        return true;
    }

    public static final class HostAccount {
        public final String uid;
        public final String loginId;
        public final String label;
        public final String maskedUid;
        public final boolean isCurrent;

        public HostAccount(String uid, String loginId, String label, String maskedUid, boolean isCurrent) {
            this.uid = uid;
            this.loginId = loginId;
            this.label = label;
            this.maskedUid = maskedUid;
            this.isCurrent = isCurrent;
        }
    }

    public static final class SwitchResult {
        public final boolean success;
        public final boolean needRelogin;
        public final String message;
        public final String currentUid;

        public SwitchResult(boolean success, boolean needRelogin, String message, String currentUid) {
            this.success = success;
            this.needRelogin = needRelogin;
            this.message = message;
            this.currentUid = currentUid;
        }
    }
}
