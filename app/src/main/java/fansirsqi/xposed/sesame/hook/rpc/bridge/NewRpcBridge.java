package fansirsqi.xposed.sesame.hook.rpc.bridge;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Map;
import de.robv.android.xposed.XposedHelpers;
import fansirsqi.xposed.sesame.entity.RpcEntity;
import fansirsqi.xposed.sesame.hook.ApplicationHook;
import fansirsqi.xposed.sesame.hook.Toast;
import fansirsqi.xposed.sesame.hook.rpc.intervallimit.RpcIntervalLimit;
import fansirsqi.xposed.sesame.model.BaseModel;
import fansirsqi.xposed.sesame.data.General;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.Notify;
import fansirsqi.xposed.sesame.util.RandomUtil;
/**
 * 新版rpc接口，支持最低支付宝版本v10.3.96.8100 记录rpc抓包，支持最低支付宝版本v10.3.96.8100
 */
public class NewRpcBridge implements RpcBridge {
    private static final String TAG = NewRpcBridge.class.getSimpleName();
    private ClassLoader loader;
    private Object newRpcInstance;
    private Method parseObjectMethod;
    private Class<?>[] bridgeCallbackClazzArray;
    private Method newRpcCallMethod;
    @Override
    public RpcVersion getVersion() {
        return RpcVersion.NEW;
    }
    @Override
    public synchronized void load() throws Exception {
        loader = ApplicationHook.getClassLoader();
        try {
            Object service = XposedHelpers.callStaticMethod(XposedHelpers.findClass("com.alipay.mobile.nebulacore.Nebula", loader), "getService");
            Object extensionManager = XposedHelpers.callMethod(service, "getExtensionManager");
            Method getExtensionByName = extensionManager.getClass().getDeclaredMethod("createExtensionInstance", Class.class);
            getExtensionByName.setAccessible(true);
            newRpcInstance = getExtensionByName.invoke(null, loader.loadClass("com.alibaba.ariver.commonability.network.rpc.RpcBridgeExtension"));
            if (newRpcInstance == null) {
                Object nodeExtensionMap = XposedHelpers.callMethod(extensionManager, "getNodeExtensionMap");
                if (nodeExtensionMap != null) {
                    @SuppressWarnings("unchecked")
                    Map<Object, Map<String, Object>> map = (Map<Object, Map<String, Object>>) nodeExtensionMap;
                    for (Map.Entry<Object, Map<String, Object>> entry : map.entrySet()) {
                        Map<String, Object> map1 = entry.getValue();
                        for (Map.Entry<String, Object> entry1 : map1.entrySet()) {
                            if ("com.alibaba.ariver.commonability.network.rpc.RpcBridgeExtension".equals(entry1.getKey())) {
                                newRpcInstance = entry1.getValue();
                                break;
                            }
                        }
                    }
                }
                if (newRpcInstance == null) {
                    Log.debug(TAG, "get newRpcInstance null");
                    throw new RuntimeException("get newRpcInstance is null");
                }
            }
            parseObjectMethod = loader.loadClass("com.alibaba.fastjson.JSON").getMethod("parseObject", String.class);
            Class<?> bridgeCallbackClazz = loader.loadClass("com.alibaba.ariver.engine.api.bridge.extension.BridgeCallback");
            bridgeCallbackClazzArray = new Class[]{bridgeCallbackClazz};
            newRpcCallMethod = newRpcInstance.getClass().getMethod("rpc"
                    , String.class
                    , boolean.class
                    , boolean.class
                    , String.class
                    , loader.loadClass(General.JSON_OBJECT_NAME)
                    , String.class
                    , loader.loadClass(General.JSON_OBJECT_NAME)
                    , boolean.class
                    , boolean.class
                    , int.class
                    , boolean.class
                    , String.class
                    , loader.loadClass("com.alibaba.ariver.app.api.App")
                    , loader.loadClass("com.alibaba.ariver.app.api.Page")
                    , loader.loadClass("com.alibaba.ariver.engine.api.bridge.model.ApiContext")
                    , bridgeCallbackClazz
            );
            Log.debug(TAG, "get newRpcCallMethod successfully");
        } catch (Exception e) {
            Log.debug(TAG, "get newRpcCallMethod err:");
            throw e;
        }
    }
    @Override
    public synchronized void unload() {
        newRpcCallMethod = null;
        bridgeCallbackClazzArray = null;
        parseObjectMethod = null;
        newRpcInstance = null;
        loader = null;
    }
    public String requestString(RpcEntity rpcEntity, int tryCount, int retryInterval) {
        RpcEntity resRpcEntity = requestObject(rpcEntity, tryCount, retryInterval);
        if (resRpcEntity != null) {
            return resRpcEntity.getResponseString();
        }
        return null;
    }
    private long lastLoadTime = 0;

    private synchronized void checkInit() throws Exception {
        if (newRpcCallMethod == null || newRpcInstance == null || parseObjectMethod == null || loader == null) {
            long now = System.currentTimeMillis();
            if (now - lastLoadTime > 10000) {
                lastLoadTime = now;
                try {
                    load();
                } catch (Throwable t) {
                    Log.error(TAG, "Lazy load NewRpcBridge failed: " + t.getMessage());
                    throw t;
                }
            } else {
                throw new RuntimeException("NewRpcBridge not initialized (retry backoff)");
            }
        }
    }

    private void sleepInterruptibly(long millis) {
        if (millis <= 0) return;
        long deadline = System.currentTimeMillis() + millis;
        while (true) {
            if (fansirsqi.xposed.sesame.hook.scheduler.TaskScheduler.isStopped()
                    || Thread.currentThread().isInterrupted()) {
                return;
            }
            long remaining = deadline - System.currentTimeMillis();
            if (remaining <= 0) return;
            long slice = Math.min(remaining, 250L);
            try {
                fansirsqi.xposed.sesame.task.ModelTask.touchCurrentActivity();
                Thread.sleep(slice);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    @Override
    public RpcEntity requestObject(RpcEntity rpcEntity, int tryCount, int retryInterval) {
        if (ApplicationHook.isOffline()) {
            return null;
        }
        try {
            checkInit();
        } catch (Throwable t) {
            return null;
        }
        try {
            int count = 0;
            do {
                count++;
                try {
                    RpcIntervalLimit.INSTANCE.enterIntervalLimit(rpcEntity.getRequestMethod());
                    fansirsqi.xposed.sesame.task.ModelTask.touchCurrentActivity();
                    newRpcCallMethod.invoke(
                            newRpcInstance, rpcEntity.getRequestMethod(), false, false, "json", parseObjectMethod.invoke(null, rpcEntity.getRpcFullRequestData()), "", null, true, false, 0, false, "", null, null, null, Proxy.newProxyInstance(loader, bridgeCallbackClazzArray, (proxy, innerMethod, args) -> {
                                if ("equals".equals(innerMethod.getName())) {
                                    return proxy == args[0];
                                }
                                if ("hashCode".equals(innerMethod.getName())) {
                                    return System.identityHashCode(proxy);
                                }
                                if ("toString".equals(innerMethod.getName())) {
                                    return "Proxy for " + bridgeCallbackClazzArray[0].getName();
                                }
                                if (args != null && args.length == 1 && "sendJSONResponse".equals(innerMethod.getName())) {
                                    fansirsqi.xposed.sesame.task.ModelTask.touchCurrentActivity();
                                    try {
                                        Object obj = args[0];
                                        rpcEntity.setResponseObject(obj, (String) XposedHelpers.callMethod(obj, "toJSONString"));
                                        if (!(Boolean) XposedHelpers.callMethod(obj, "containsKey", "success")
                                                && !(Boolean) XposedHelpers.callMethod(obj, "containsKey", "isSuccess")
                                                ) {
                                            // 检查是否有errorMsg字段，如果有且为"ok"，则不算错误
                                            if ((Boolean) XposedHelpers.callMethod(obj, "containsKey", "errorMsg")) {
                                                String errorMsg = (String) XposedHelpers.callMethod(obj, "getString", "errorMsg");
                                                if ("ok".equals(errorMsg)) {
                                                    // errorMsg为"ok"时视为成功，不设置错误状态
                                                    return null;
                                                }
                                            }
                                            
                                            // 处理错误1009（滑块验证）
                                            if ((Boolean) XposedHelpers.callMethod(obj, "containsKey", "error")) {
                                                String errorCode = String.valueOf(XposedHelpers.callMethod(obj, "get", "error"));
                                                if ("1009".equals(errorCode)) {
                                                    Toast.show("紧急！！！请完成滑块验证", false);
                                                    sleepInterruptibly(30000L);
                                                    if (fansirsqi.xposed.sesame.hook.scheduler.TaskScheduler.isStopped()
                                                            || Thread.currentThread().isInterrupted()) {
                                                        rpcEntity.setError();
                                                        return null;
                                                    }
                                                }
                                            }
                                            
                                            rpcEntity.setError();
                                            Log.error("new rpc response | id: " + rpcEntity.hashCode() + " | method: " + rpcEntity.getRequestMethod() + "\n args: " + rpcEntity.getRequestData() + " |\n data: " + rpcEntity.getResponseString());
                                        }
                                    } catch (Exception e) {
                                        rpcEntity.setError();
                                        Log.error("new rpc response | id: " + rpcEntity.hashCode() + " | method: " + rpcEntity.getRequestMethod() + " err:");
                                        Log.printStackTrace(e);
                                    }
                                }
                                return null;
                            })
                    );
                    if (!rpcEntity.getHasResult()) {
                        return null;
                    }
                    if (!rpcEntity.getHasError()) {
                        return rpcEntity;
                    }
                    try {
                        String errorCode = (String) XposedHelpers.callMethod(rpcEntity.getResponseObject(), "getString", "error");
                        if ("2000".equals(errorCode)) {
                            if (!ApplicationHook.isOffline()) {
                                ApplicationHook.setOffline(true);
                                Notify.updateStatusText("登录超时");
                                if (BaseModel.getTimeoutRestart().getValue()) {
                                    Log.debug("尝试重新登录");
                                    ApplicationHook.reLoginByBroadcast();
                                }
                            }
                            return null;
                        }
                        return rpcEntity;
                    } catch (Exception e) {
                        Log.error("new rpc response | id: " + rpcEntity.hashCode() + " | method: " + rpcEntity.getRequestMethod() + " get err:");
                        Log.printStackTrace(e);
                    }
                    if (retryInterval < 0) {
                        sleepInterruptibly(600L + RandomUtil.delay());
                    } else if (retryInterval > 0) {
                        sleepInterruptibly(retryInterval);
                    }
                    if (fansirsqi.xposed.sesame.hook.scheduler.TaskScheduler.isStopped()
                            || Thread.currentThread().isInterrupted()) {
                        return null;
                    }
                }
                catch (Throwable t) {
                    Log.error("new rpc request | id: " + rpcEntity.hashCode() + " | method: " + rpcEntity.getRequestMethod() + " err:");
                    Log.printStackTrace(t);
                    if (retryInterval < 0) {
                        sleepInterruptibly(600L + RandomUtil.delay());
                    } else if (retryInterval > 0) {
                        sleepInterruptibly(retryInterval);
                    }
                    if (fansirsqi.xposed.sesame.hook.scheduler.TaskScheduler.isStopped()
                            || Thread.currentThread().isInterrupted()) {
                        return null;
                    }
                }
            } while (count < tryCount);
            return null;
        } finally {
            Log.system(TAG, "New RPC\n方法: " + rpcEntity.getRequestMethod() + "\n参数: " + rpcEntity.getRequestData() + "\n数据: " + rpcEntity.getResponseString() + "\n");
        }
    }
}
