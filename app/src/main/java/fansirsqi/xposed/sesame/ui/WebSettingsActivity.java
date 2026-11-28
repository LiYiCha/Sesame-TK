package fansirsqi.xposed.sesame.ui;

import static fansirsqi.xposed.sesame.data.UIConfig.UI_OPTION_NEW;


import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuItem;
import android.view.SubMenu;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.content.ContextCompat;

import com.fasterxml.jackson.core.type.TypeReference;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import fansirsqi.xposed.sesame.BuildConfig;
import fansirsqi.xposed.sesame.R;
import fansirsqi.xposed.sesame.data.Config;
import fansirsqi.xposed.sesame.data.UIConfig;
import fansirsqi.xposed.sesame.data.ViewAppInfo;
import fansirsqi.xposed.sesame.entity.AlipayUser;
import fansirsqi.xposed.sesame.hook.config.ConfigApplyManager;
import fansirsqi.xposed.sesame.model.BaseModel;
import fansirsqi.xposed.sesame.model.CustomSettings;
import fansirsqi.xposed.sesame.model.Model;
import fansirsqi.xposed.sesame.model.ModelConfig;
import fansirsqi.xposed.sesame.model.ModelField;
import fansirsqi.xposed.sesame.model.ModelFields;
import fansirsqi.xposed.sesame.model.ModelGroup;
import fansirsqi.xposed.sesame.model.SelectModelFieldFunc;
import fansirsqi.xposed.sesame.task.ModelTask;
import fansirsqi.xposed.sesame.ui.dto.ModelDto;
import fansirsqi.xposed.sesame.ui.dto.ModelFieldInfoDto;
import fansirsqi.xposed.sesame.ui.dto.ModelFieldShowDto;
import fansirsqi.xposed.sesame.ui.dto.ModelGroupDto;
import fansirsqi.xposed.sesame.ui.widget.ListDialog;
import fansirsqi.xposed.sesame.util.Files;
import fansirsqi.xposed.sesame.util.JsonUtil;
import fansirsqi.xposed.sesame.util.LanguageUtil;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.ToastUtil;
import fansirsqi.xposed.sesame.util.maps.BeachMap;
import fansirsqi.xposed.sesame.util.maps.CooperateMap;
import fansirsqi.xposed.sesame.util.maps.IdMapManager;
import fansirsqi.xposed.sesame.util.maps.MemberBenefitsMap;
import fansirsqi.xposed.sesame.util.maps.ParadiseCoinBenefitIdMap;
import fansirsqi.xposed.sesame.util.maps.ReserveaMap;
import fansirsqi.xposed.sesame.util.maps.UserMap;
import fansirsqi.xposed.sesame.util.maps.VitalityRewardsMap;
import fansirsqi.xposed.sesame.util.PortUtil;
import fansirsqi.xposed.sesame.util.StringUtil;

public class WebSettingsActivity extends BaseActivity {
    private static final String TAG = "WebSettingsActivity";
    private ActivityResultLauncher<Intent> exportLauncher;
    private ActivityResultLauncher<Intent> importLauncher;
    private WebView webView;
    private Context context;
    private BroadcastReceiver runAckReceiver;
    private String userId = null;
    private String userName = null;
    private final List<ModelDto> tabList = new ArrayList<>();
    private final List<ModelGroupDto> groupList = new ArrayList<>();

    @Override
    public String getBaseSubtitle() {
        return getString(R.string.settings);
    }

    @SuppressLint({"MissingInflatedId", "SetJavaScriptEnabled"})
    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        context = this;
        registerRunAckReceiver();
        userId = null;
        userName = null;
        Intent intent = getIntent();
        if (intent != null) {
            userId = intent.getStringExtra("userId");
            userName = intent.getStringExtra("userName");
            intent.getBooleanExtra("debug", BuildConfig.DEBUG);
        }
        Model.initAllModel();
        UserMap.setCurrentUserId(userId);
        UserMap.load(userId);
        CooperateMap.getInstance(CooperateMap.class).load(userId);
        IdMapManager.getInstance(VitalityRewardsMap.class).load(this.userId);
        IdMapManager.getInstance(MemberBenefitsMap.class).load(this.userId);
        IdMapManager.getInstance(ParadiseCoinBenefitIdMap.class).load(this.userId);
        IdMapManager.getInstance(ReserveaMap.class).load();
        IdMapManager.getInstance(BeachMap.class).load();
        Config.load(userId);
        LanguageUtil.setLocale(this);
        setContentView(R.layout.activity_web_settings);
        //处理返回键
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (webView.canGoBack()) {
                    webView.goBack();
                } else {
                    save();
                    finish();
                }
            }
        });

        // 初始化导出逻辑
        exportLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                        PortUtil.handleExport(this, result.getData().getData(), userId);
                    }
                }
        );
        // 初始化导入逻辑
        importLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                        PortUtil.handleImport(this, result.getData().getData(), userId);
                    }
                }
        );
        if (userName != null) {
            setBaseSubtitle(getString(R.string.settings) + ": " + userName);
        }
        context = this;
        webView = findViewById(R.id.webView);
        WebSettings settings = webView.getSettings();
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setAllowFileAccess(true);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setLoadsImagesAutomatically(true);
        settings.setDefaultTextEncodingName(StandardCharsets.UTF_8.name());
        
        // 因 targetSdkVersion>=33(Android13)，setForceDark() 在此 App 中实为空操作(no-op)，
        // 深色主题实际由页面自身的 html.dark 类（applyDarkMode/isDark）承担，此段仅作保留参考。
        if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.FORCE_DARK)) {
            boolean isDark = fansirsqi.xposed.sesame.ui.theme.app.HolidayTheme.INSTANCE.shouldUseDarkTheme();
            int forceDarkMode = isDark ?
                androidx.webkit.WebSettingsCompat.FORCE_DARK_ON :
                androidx.webkit.WebSettingsCompat.FORCE_DARK_OFF;
            androidx.webkit.WebSettingsCompat.setForceDark(settings, forceDarkMode);
        }
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                // 页面加载完成后，向页面下发一次 APP 深色状态
                applyDarkModeToWebView();
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                // 强制在当前 WebView 中加载 url
                Uri requestUrl = request.getUrl();
                String scheme = requestUrl.getScheme();
                assert scheme != null;
                if (
                        scheme.equalsIgnoreCase("http")
                                || scheme.equalsIgnoreCase("https")
                                || scheme.equalsIgnoreCase("ws")
                                || scheme.equalsIgnoreCase("wss")
                ) {
                    view.loadUrl(requestUrl.toString());
                    return true;
                }
                view.stopLoading();
                Toast.makeText(context, "Forbidden Scheme:\"" + scheme + "\"", Toast.LENGTH_SHORT).show();
                return false;
            }
        });
        webView.setWebChromeClient(new android.webkit.WebChromeClient() {
            @Override
            public boolean onConsoleMessage(android.webkit.ConsoleMessage consoleMessage) {
                Log.runtime(TAG, "JS Console: " + consoleMessage.message() + " (line "
                             + consoleMessage.lineNumber() + ") of " + consoleMessage.sourceId());
                return true;
            }
        });
        webView.addJavascriptInterface(new WebViewCallback(), "HOOK");
        webView.addJavascriptInterface(new WebAppInterface(), "Android");
        if (BuildConfig.DEBUG) {
            WebView.setWebContentsDebuggingEnabled(true);
//            webView.loadUrl("http://192.168.31.69:5500/app/src/main/assets/web/index.html");
            webView.loadUrl("file:///android_asset/web/index.html");
        } else {
            webView.loadUrl("file:///android_asset/web/index.html");
        }

        webView.requestFocus();
        Map<String, ModelConfig> modelConfigMap = ModelTask.getModelConfigMap();
        for (Map.Entry<String, ModelConfig> configEntry : modelConfigMap.entrySet()) {
            ModelConfig modelConfig = configEntry.getValue();
            tabList.add(new ModelDto(configEntry.getKey(), modelConfig.getName(), modelConfig.getIcon(), modelConfig.getGroup().getCode(), null));
        }
        for (ModelGroup modelGroup : ModelGroup.values()) {
            groupList.add(new ModelGroupDto(modelGroup.getCode(), modelGroup.getName(), modelGroup.getIcon()));
        }
        String tag = "用户: " + userName + "\n ID: " + userId;
        if ("默认".equals(userName) || userId == null) {
            tag = "用户: " + "未登录" + "\n ID: " + "*************";
        }
    }

    public class WebAppInterface {
        @JavascriptInterface
        public void onBackPressed() {
            runOnUiThread(() -> {
                if (webView.canGoBack()) {
                    webView.goBack();
                } else {
                    Log.runtime(TAG, "WebAppInterface onBackPressed: save");
                    save();
                    WebSettingsActivity.this.finish();
                }
            });
        }

        @JavascriptInterface
        public void onExit() {
            runOnUiThread(WebSettingsActivity.this::finish);
        }
    }

    public class WebViewCallback {
        @JavascriptInterface
        public String getTabs() {
            String result = JsonUtil.formatJson(tabList, false);
            return result;
        }

        @JavascriptInterface
        public String getBuildInfo() {
            return BuildConfig.APPLICATION_ID + ":" + BuildConfig.VERSION_NAME;
        }

        @JavascriptInterface
        public String getGroup() {
            String result = JsonUtil.formatJson(groupList, false);
            return result;
        }

        @JavascriptInterface
        public String getModelByGroup(String groupCode) {
            Collection<ModelConfig> modelConfigCollection = ModelTask.getGroupModelConfig(ModelGroup.getByCode(groupCode)).values();
            List<ModelDto> modelDtoList = new ArrayList<>();
            for (ModelConfig modelConfig : modelConfigCollection) {
                List<ModelFieldShowDto> modelFields = new ArrayList<>();
                for (ModelField<?> modelField : modelConfig.getFields().values()) {
                    // 隐藏字段不下发给 Web 设置页，但仍参与配置持久化
                    if (modelField.isHidden()) {
                        continue;
                    }
                    modelFields.add(ModelFieldShowDto.toShowDto(modelField));
                }
                modelDtoList.add(new ModelDto(modelConfig.getCode(), modelConfig.getName(), modelConfig.getIcon(), groupCode, modelFields));
            }
            String result = JsonUtil.formatJson(modelDtoList, false);
            return result;
        }

        @JavascriptInterface
        public String setModelByGroup(String groupCode, String modelsValue) {
            List<ModelDto> modelDtoList = JsonUtil.parseObject(modelsValue, new TypeReference<List<ModelDto>>() {
            });
            Map<String, ModelConfig> modelConfigSet = ModelTask.getGroupModelConfig(ModelGroup.getByCode(groupCode));
            for (ModelDto modelDto : modelDtoList) {
                ModelConfig modelConfig = modelConfigSet.get(modelDto.getModelCode());
                if (modelConfig != null) {
                    List<ModelFieldShowDto> modelFields = modelDto.getModelFields();
                    if (modelFields != null) {
                        for (ModelFieldShowDto newModelField : modelFields) {
                            if (newModelField != null) {
                                ModelField<?> modelField = modelConfig.getModelField(newModelField.getCode());
                                if (modelField != null) {
                                    modelField.setConfigValue(newModelField.getConfigValue());
                                }
                            }
                        }
                    }
                }
            }
            return "SUCCESS";
        }

        @JavascriptInterface
        public String getModel(String modelCode) {
            ModelConfig modelConfig = ModelTask.getModelConfigMap().get(modelCode);
            if (modelConfig != null) {
                ModelFields modelFields = modelConfig.getFields();
                List<ModelFieldShowDto> list = new ArrayList<>();
                for (ModelField<?> modelField : modelFields.values()) {
                    // 隐藏字段不下发给 Web 设置页，但仍参与配置持久化
                    if (modelField.isHidden()) {
                        continue;
                    }
                    list.add(ModelFieldShowDto.toShowDto(modelField));
                }
                String result = JsonUtil.formatJson(list, false);
                return result;
            }
            return null;
        }

        @JavascriptInterface
        public String setModel(String modelCode, String fieldsValue) {
            ModelConfig modelConfig = ModelTask.getModelConfigMap().get(modelCode);
            if (modelConfig != null) {
                try {
                    ModelFields modelFields = modelConfig.getFields();
                    Map<String, ModelFieldShowDto> map = JsonUtil.parseObject(fieldsValue,
                            new TypeReference<Map<String, ModelFieldShowDto>>() {
                            });
                    if (map != null) {
                        for (Map.Entry<String, ModelFieldShowDto> entry : map.entrySet()) {
                            ModelFieldShowDto newModelField = entry.getValue();
                            if (newModelField != null) {
                                ModelField<?> modelField = modelFields.get(entry.getKey());
                                if (modelField != null) {
                                    String configValue = newModelField.getConfigValue();
                                    if (configValue == null || configValue.trim().isEmpty()) {
                                        continue;
                                    }
                                    modelField.setConfigValue(configValue);
                                }
                            }
                        }
                        return "SUCCESS";
                    }
                } catch (Exception e) {
                    Log.printStackTrace("WebSettingsActivity", e);
                }
            }
            return "FAILED";
        }

        @JavascriptInterface
        public String getField(String modelCode, String fieldCode) throws JSONException {
            ModelConfig modelConfig = ModelTask.getModelConfigMap().get(modelCode);
            if (modelConfig != null) {
                ModelField<?> modelField = modelConfig.getModelField(fieldCode);
                if (modelField != null) {
                    String result = JsonUtil.formatJson(ModelFieldInfoDto.toInfoDto(modelField), false);
                    if (BuildConfig.DEBUG) {
                        Log.runtime(TAG, "WebSettingsActivity.getField: " + result);
                    }
                    return result;
                }
            }
            return null;
        }

        /**
         * 从磁盘配置文件实时读取指定字段的当前值（与 getField 返回的内存快照不同）。
         * 用途：风控名单等字段会被支付宝进程（hook 进程）在任务执行期间动态写入配置文件，
         * 设置页内存中的值是打开页面时的快照；选择弹窗打开时应读取磁盘最新值，
         * 否则运行期自动加入风控名单的任务在弹窗中将显示为未勾选。
         * @return 字段值的 JSON 字符串（如 ["47780001","48596001"]），读取失败返回 null
         */
        @JavascriptInterface
        public String getFieldValue(String modelCode, String fieldCode) {
            try {
                File configFile = StringUtil.isEmpty(userId)
                        ? Files.getDefaultConfigV2File()
                        : Files.getConfigV2File(userId);
                if (configFile == null || !configFile.exists() || configFile.length() == 0) {
                    return null;
                }
                JSONObject root = new JSONObject(Files.readFromFile(configFile));
                JSONObject modelFieldsMap = root.optJSONObject("modelFieldsMap");
                JSONObject modelFields = modelFieldsMap == null ? null : modelFieldsMap.optJSONObject(modelCode);
                JSONObject fieldObj = modelFields == null ? null : modelFields.optJSONObject(fieldCode);
                if (fieldObj == null) {
                    return null;
                }
                Object value = fieldObj.opt("value");
                return value == null ? null : String.valueOf(value);
            } catch (Throwable t) {
                Log.printStackTrace(TAG, t);
                return null;
            }
        }

        /**
         * 设置页商品列表弹窗「刷新」：
         * 向支付宝进程广播拉取最新兑换商品，收到回执后通过 window.onExchangeListRefreshed 回传给 Web 页。
         * @param fieldCode  字段 code（packageExchangeList 等）
         * @param callbackId 本次刷新请求标识，前端据此匹配回调
         */
        @JavascriptInterface
        public void refreshExchangeList(String fieldCode, String callbackId) {
            runOnUiThread(() -> {
                final BroadcastReceiver[] holder = new BroadcastReceiver[1];
                final boolean[] finished = new boolean[1];
                BroadcastReceiver receiver = new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context ctx, Intent intent) {
                        if (finished[0]) return;
                        finished[0] = true;
                        try {
                            if (holder[0] != null) unregisterReceiver(holder[0]);
                        } catch (Throwable ignored) {
                        }
                        holder[0] = null;
                        boolean failed = "fansirsqi.xposed.sesame.fetchExchangeList.failed".equals(intent.getAction());
                        if (failed) {
                            String err = intent.getStringExtra("error");
                            notifyExchangeListRefreshed(callbackId, false, "[]",
                                    err == null || err.isEmpty() ? "拉取失败" : err);
                        } else {
                            String itemsJson = intent.getStringExtra("itemsJson");
                            int count = intent.getIntExtra("count", 0);
                            notifyExchangeListRefreshed(callbackId, true,
                                    itemsJson == null ? "[]" : itemsJson, "已更新 " + count + " 项");
                        }
                    }
                };
                holder[0] = receiver;
                IntentFilter filter = new IntentFilter("fansirsqi.xposed.sesame.fetchExchangeList.success");
                filter.addAction("fansirsqi.xposed.sesame.fetchExchangeList.failed");
                try {
                    ContextCompat.registerReceiver(WebSettingsActivity.this, receiver, filter,
                            ContextCompat.RECEIVER_EXPORTED);
                } catch (Throwable t) {
                    registerReceiver(receiver, filter);
                }
                Intent req = new Intent("com.eg.android.AlipayGphone.sesame.memberOperation");
                req.putExtra("operation", "FETCH_EXCHANGE_LIST");
                req.putExtra("fieldCode", fieldCode);
                sendBroadcast(req);
                // 超时兜底：12 秒内未收到回执则提示失败，避免按钮一直卡在“拉取中”
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    if (finished[0]) return;
                    finished[0] = true;
                    try {
                        if (holder[0] != null) unregisterReceiver(holder[0]);
                    } catch (Throwable ignored) {
                    }
                    holder[0] = null;
                    notifyExchangeListRefreshed(callbackId, false, "[]",
                            "拉取超时，请确认支付宝已在后台运行且模块已激活");
                }, 12000);
            });
        }

        /** 将刷新结果回传给 Web 页的 window.onExchangeListRefreshed(payloadJson)。 */
        private void notifyExchangeListRefreshed(String callbackId, boolean success, String itemsJson, String message) {
            try {
                JSONObject payload = new JSONObject();
                payload.put("callbackId", callbackId);
                payload.put("success", success);
                payload.put("items", new org.json.JSONArray(itemsJson == null ? "[]" : itemsJson));
                payload.put("message", message);
                String js = "if(typeof window.onExchangeListRefreshed==='function'){window.onExchangeListRefreshed("
                        + JSONObject.quote(payload.toString()) + ");}";
                webView.evaluateJavascript(js, null);
            } catch (Throwable t) {
                Log.printStackTrace(TAG, t);
            }
        }

        @JavascriptInterface
        public String setField(String modelCode, String fieldCode, String fieldValue) {
            ModelConfig modelConfig = ModelTask.getModelConfigMap().get(modelCode);
            if (modelConfig != null) {
                try {
                    ModelField<?> modelField = modelConfig.getModelField(fieldCode);
                    if (modelField != null) {
                        modelField.setConfigValue(fieldValue);
                        if ("elemeCustomUa".equals(fieldCode)) {
                            // UA 字段立即持久化到配置文件，不依赖退出设置页时的统一保存，避免进程被杀导致丢失
                            fansirsqi.xposed.sesame.task.otherTask2.eleme.ElemeMtopUtil.recordUaHistory(fieldValue);
                            fansirsqi.xposed.sesame.task.otherTask2.eleme.ElemeMtopUtil.recordUaChanged();
                            try {
                                fansirsqi.xposed.sesame.data.Config.save(userId, true);
                            } catch (Exception e) {
                                Log.printStackTrace(e);
                            }
                        }
                        return "SUCCESS";
                    }
                } catch (Exception e) {
                    Log.printStackTrace(e);
                }
            }
            return "FAILED";
        }

        /**
         * 获取机型库全部可选机型名称（JSON 数组字符串，供 UA 编辑弹窗下拉框使用）
         */
        @JavascriptInterface
        public String getDeviceModelList() {
            try {
                return fansirsqi.xposed.sesame.task.otherTask2.eleme.ElemeMtopUtil.getDeviceModelList();
            } catch (Throwable t) {
                Log.printStackTrace(TAG, t);
                return "[]";
            }
        }

        /**
         * 按指定机型生成真实 UA（仅返回字符串，是否保存由用户在弹窗点击保存决定）
         * @param marketingName 机型名称；传空则从全部机型中随机选取
         */
        @JavascriptInterface
        public String generateUaByModel(String marketingName) {
            try {
                return fansirsqi.xposed.sesame.task.otherTask2.eleme.ElemeMtopUtil.generateUaByModel(marketingName);
            } catch (Throwable t) {
                Log.printStackTrace(TAG, t);
                return "";
            }
        }

        /**
         * 获取 UA 变更历史（JSON 数组字符串，最新在前；元素含 ua/time/model 字段，供 UA 编辑弹窗展示与回填）
         */
        @JavascriptInterface
        public String getUaHistory() {
            try {
                return fansirsqi.xposed.sesame.task.otherTask2.eleme.ElemeMtopUtil.getUaHistory();
            } catch (Throwable t) {
                Log.printStackTrace(TAG, t);
                return "[]";
            }
        }

        /**
         * 清空 UA 变更历史
         */
        @JavascriptInterface
        public void clearUaHistory() {
            try {
                fansirsqi.xposed.sesame.task.otherTask2.eleme.ElemeMtopUtil.clearUaHistory();
            } catch (Throwable t) {
                Log.printStackTrace(TAG, t);
            }
        }

        @JavascriptInterface
        public String getDeviceProfileJson(String rawUa) {
            try {
                return fansirsqi.xposed.sesame.task.otherTask2.eleme.ElemeMtopUtil.getProfileJson(rawUa);
            } catch (Throwable t) {
                Log.printStackTrace(TAG, t);
                return "{\"model\":\"系统原版默认\",\"brandModel\":\"vivo/V2238A\",\"system\":\"Android 14\",\"kernel\":\"Chrome / UC\",\"screen\":\"412|0|915\",\"alipayVer\":\"12.12.30.8000\",\"ua\":\"\",\"isCustom\":false}";
            }
        }

        @JavascriptInterface
        public void runField(String modelCode, String fieldCode) {
            runOnUiThread(() -> {
                try {
                    ModelConfig modelConfig = ModelTask.getModelConfigMap().get(modelCode);
                    if (modelConfig != null) {
                        ModelField<?> modelField = modelConfig.getModelField(fieldCode);
                        if (modelField instanceof fansirsqi.xposed.sesame.model.modelFieldExt.EmptyModelField) {
                            ((fansirsqi.xposed.sesame.model.modelFieldExt.EmptyModelField) modelField).getView(WebSettingsActivity.this).performClick();
                        }
                    }
                } catch (Throwable t) {
                    Log.printStackTrace(TAG, t);
                }
            });
        }

        @JavascriptInterface
        public void Log(String log) {
            Log.runtime(TAG, "设置：" + log);
        }

        @JavascriptInterface
        public boolean isDark() {
            return fansirsqi.xposed.sesame.ui.theme.app.HolidayTheme.INSTANCE.shouldUseDarkTheme();
        }

        @JavascriptInterface
        public void updateNativeToolbarColor(String bgColorHex, String textColorHex) {
            try {
                runOnUiThread(() -> {
                    try {
                        int bgColor = android.graphics.Color.parseColor(bgColorHex);
                        int textColor = android.graphics.Color.parseColor(textColorHex);
                        
                        com.google.android.material.appbar.MaterialToolbar tb = getToolbar();
                        if (tb != null) {
                            int startColor = bgColor;
                            int endColor = android.graphics.Color.rgb(
                                (int) (android.graphics.Color.red(startColor) * 0.2f + 255 * 0.8f),
                                (int) (android.graphics.Color.green(startColor) * 0.2f + 255 * 0.8f),
                                (int) (android.graphics.Color.blue(startColor) * 0.2f + 255 * 0.8f)
                            );
                            
                            com.google.android.material.appbar.AppBarLayout appBar = 
                                (com.google.android.material.appbar.AppBarLayout) tb.getParent();
                            if (appBar != null) {
                                android.graphics.drawable.GradientDrawable gradientDrawable = 
                                    new android.graphics.drawable.GradientDrawable(
                                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                                        new int[]{startColor, endColor}
                                    );
                                appBar.setBackground(gradientDrawable);
                                tb.setBackgroundColor(android.graphics.Color.TRANSPARENT);
                            } else {
                                tb.setBackgroundColor(startColor);
                            }
                            
                            tb.setTitleTextColor(textColor);
                            tb.setSubtitleTextColor(textColor);
                        }
                        
                        float r = android.graphics.Color.red(bgColor) / 255f;
                        float g = android.graphics.Color.green(bgColor) / 255f;
                        float b = android.graphics.Color.blue(bgColor) / 255f;
                        float luminance = 0.2126f * r + 0.7152f * g + 0.0722f * b;
                        boolean light = luminance > 0.6f;
                        
                        new androidx.core.view.WindowInsetsControllerCompat(getWindow(), getWindow().getDecorView())
                            .setAppearanceLightStatusBars(light);
                    } catch (Exception e) {
                        Log.printStackTrace(e);
                    }
                });
            } catch (Exception e) {
                Log.printStackTrace(e);
            }
        }
    }

    /** 菜单：自动运行开关 */
    private static final int MENU_AUTO_RUN = 9;
    /** 菜单：运行模块-全部运行 */
    private static final int MENU_RUN_ALL = 100;
    /** 菜单：运行模块-单项起始 id */
    private static final int MENU_RUN_ITEM_BASE = 101;
    /** 菜单：每日单次运行设置 */
    private static final int MENU_SINGLE_RUN = 10;
    /** 菜单：选择一个模块立即运行一次 */
    private static final int MENU_RUN_ONCE = 11;

    /** 当前菜单中「运行模块」子项对应的模型，下标与子项 id 对应 */
    private final List<Model> pendingRunModels = new ArrayList<>();

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(0, 1, 1, "导出配置");
        menu.add(0, 2, 2, "导入配置");
        menu.add(0, 3, 3, "删除配置");
        menu.add(0, 4, 4, "单向好友");
        menu.add(0, 5, 5, "切换UI");
        menu.add(0, 6, 6, "保存");
        menu.add(0, 7, 7, "复制ID");
        // 自动运行：勾选=保存后自动全量重跑（原逻辑）
        boolean autoRun = !Boolean.TRUE.equals(BaseModel.getSaveHotApplyOnly().getValue());
        MenuItem autoRunItem = menu.add(0, MENU_AUTO_RUN, 8, "自动运行");
        autoRunItem.setCheckable(true);
        autoRunItem.setChecked(autoRun);
        menu.add(0, MENU_SINGLE_RUN, 10, "每日单次运行");
        menu.add(0, MENU_RUN_ONCE, 11, "单次运行");
        pendingRunModels.clear();
        if (!autoRun) {
            // 运行模块：直接点选要运行的改动模块
            List<Model> models = PendingRunStore.getPendingTaskModels(this, userId);
            if (!models.isEmpty()) {
                pendingRunModels.addAll(models);
                SubMenu runMenu = menu.addSubMenu(0, 8, 9, "运行模块");
                runMenu.add(0, MENU_RUN_ALL, 0, "全部运行");
                for (int i = 0; i < models.size(); i++) {
                    runMenu.add(0, MENU_RUN_ITEM_BASE + i, i + 1, models.get(i).getName());
                }
            }
        }
        return super.onCreateOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case 1:
                Intent exportIntent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                exportIntent.addCategory(Intent.CATEGORY_OPENABLE);
                exportIntent.setType("*/*");
                exportIntent.putExtra(Intent.EXTRA_TITLE, "[" + userName + "]-config_v2.json");
                exportLauncher.launch(exportIntent);
                break;
            case 2:
                Intent importIntent = new Intent(Intent.ACTION_GET_CONTENT);
                importIntent.addCategory(Intent.CATEGORY_OPENABLE);
                importIntent.setType("*/*");
                importIntent.putExtra(Intent.EXTRA_TITLE, "config_v2.json");
                importLauncher.launch(importIntent);
                break;
            case 3:
                new AlertDialog.Builder(context)
                        .setTitle("警告")
                        .setMessage("确认删除该配置？")
                        .setPositiveButton(R.string.ok, (dialog, id) -> {
                            File userConfigDirectoryFile;
                            if (StringUtil.isEmpty(userId)) {
                                userConfigDirectoryFile = Files.getDefaultConfigV2File();
                            } else {
                                userConfigDirectoryFile = Files.getUserConfigDir(userId);
                            }
                            if (Files.delFile(userConfigDirectoryFile)) {
                                Toast.makeText(this, "配置删除成功", Toast.LENGTH_SHORT).show();
                            } else {
                                Toast.makeText(this, "配置删除失败", Toast.LENGTH_SHORT).show();
                            }
                            finish();
                        })
                        .setNegativeButton(R.string.cancel, (dialog, id) -> dialog.dismiss())
                        .create()
                        .show();
                break;
            case 4:
                ListDialog.show(this, "单向好友列表", AlipayUser.getList(user -> user.getFriendStatus() != 1), SelectModelFieldFunc.newMapInstance(), false,
                        ListDialog.ListType.SHOW);
                break;
            case 5:
                UIConfig.INSTANCE.setUiOption(UI_OPTION_NEW);
                if (UIConfig.save()) {
                    Intent intent = new Intent(this, UIConfig.INSTANCE.getTargetActivityClass());
                    intent.putExtra("userId", userId);
                    intent.putExtra("userName", userName);
                    finish();
                    startActivity(intent);
                } else {
                    Toast.makeText(this, "切换失败", Toast.LENGTH_SHORT).show();
                }
                break;
            case 6:
                // 在调用 save() 之前，先调用 JS 函数同步 WebView 中的数据到 Java 端
                Log.runtime(TAG, "WebSettingsActivity.onOptionsItemSelected: Calling handleData() in WebView");
                webView.evaluateJavascript("if(typeof handleData === 'function'){ handleData(); } else { console.error('handleData function not found'); }", null);
                // 使用 Handler 延迟执行 save()，给 JS 一点时间完成异步操作
                // 200 毫秒是一个经验值，如果仍然有问题可以适当增加
                new Handler(Looper.getMainLooper()).postDelayed(this::save, 200); // 延迟 200 毫秒
                break;
            case 7:
                //复制userId到剪切板
                android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                ClipData clipData = ClipData.newPlainText("userId", this.userId);
                cm.setPrimaryClip(clipData);
                ToastUtil.showToastWithDelay(this, "复制成功！", 100);
                break;
            case 8:
                // 子菜单容器，无直接点击行为
                break;
            case MENU_AUTO_RUN:
                toggleAutoRun();
                break;
            case MENU_SINGLE_RUN:
                CustomSettings.showSingleRunMenu(this, this::invalidateOptionsMenu);
                break;
            case MENU_RUN_ONCE:
                RunModuleMenu.show(this, userId, this::save);
                break;
            default:
                if (item.getItemId() == MENU_RUN_ALL) {
                    runPendingModules(null);
                } else if (item.getItemId() >= MENU_RUN_ITEM_BASE
                        && item.getItemId() < MENU_RUN_ITEM_BASE + pendingRunModels.size()) {
                    runPendingModules(Collections.singletonList(
                            pendingRunModels.get(item.getItemId() - MENU_RUN_ITEM_BASE)));
                }
                break;
        }
        return super.onOptionsItemSelected(item);
    }

    private void applyDarkModeToWebView() {
        if (webView == null) {
            return;
        }
        boolean isDark = fansirsqi.xposed.sesame.ui.theme.app.HolidayTheme.INSTANCE.shouldUseDarkTheme();
        try {
            webView.evaluateJavascript("if (typeof applyDarkMode === 'function') { applyDarkMode(" + isDark + "); }", null);
        } catch (Throwable th) {
            // evaluateJavascript 需 API>=19；极端情况失败忽略，不阻塞其余逻辑
            Log.printStackTrace(th);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // 从别处切换深色后回到本页时，重新同步一次深色状态
        if (hasFocus) {
            applyDarkModeToWebView();
        }
    }

    private void save() {
        if (Config.isModify(userId)) {
            boolean hotApply = Boolean.TRUE.equals(BaseModel.getSaveHotApplyOnly().getValue());
            // 差异必须在 Config.save 之前生成，否则磁盘内容已被当前内存覆盖
            Map<String, List<String>> changed = hotApply ? Config.diffWithSavedConfig(userId) : null;
            String changedJson = hotApply ? JsonUtil.formatJson(changed, false) : null;
            if (Config.save(userId, false)) {
                Toast.makeText(context, "保存成功！", Toast.LENGTH_SHORT).show();
                if (!StringUtil.isEmpty(userId)) {
                    if (hotApply) {
                        // 记录本次改动且启用的任务模块，供「运行模块」选择
                        PendingRunStore.recordChangedModels(this, userId, changed);
                    } else {
                        // 全量重启会重跑所有任务，之前的待运行集合不再有意义
                        PendingRunStore.clear(this, userId);
                    }
                    try {
                        Intent intent;
                        if (hotApply) {
                            intent = new Intent("com.eg.android.AlipayGphone.sesame.configApply");
                            intent.putExtra("version", Config.nextApplyVersion());
                            intent.putExtra("changedJson", changedJson);
                        } else {
                            intent = new Intent("com.eg.android.AlipayGphone.sesame.restart");
                        }
                        intent.putExtra("userId", userId);
                        sendBroadcast(intent);
                        if (hotApply) {
                            Toast.makeText(context, "已保存（未运行）", Toast.LENGTH_SHORT).show();
                        }
                    } catch (Throwable th) {
                        Log.printStackTrace(th);
                    }
                }
            } else {
                Toast.makeText(context, "保存失败！", Toast.LENGTH_SHORT).show();
            }
            // 保存后同步菜单（热更新开关可能刚刚切换）
            invalidateOptionsMenu();
        } else {
            Toast.makeText(context, "配置未修改，无需保存！", Toast.LENGTH_SHORT).show();
        }
        if (!StringUtil.isEmpty(userId)) {
            UserMap.save(userId);
            CooperateMap.getInstance(CooperateMap.class).save(userId);
        }
    }

    /**
     * 切换「自动运行」：开启=保存后自动全量重跑；关闭=保存后仅更新配置，需手动运行模块
     */
    private void toggleAutoRun() {
        boolean hotOnly = !Boolean.TRUE.equals(BaseModel.getSaveHotApplyOnly().getValue());
        BaseModel.getSaveHotApplyOnly().setValue(hotOnly);
        invalidateOptionsMenu();
        Toast.makeText(context, hotOnly
                ? "已关闭：保存后仅保存配置"
                : "已开启：保存后自动运行", Toast.LENGTH_SHORT).show();
    }

    /**
     * 运行待运行模块：selected 为 null 时运行全部，否则只运行选中的模块
     */
    private void runPendingModules(List<Model> selected) {
        List<Model> targets = selected != null ? selected : pendingRunModels;
        if (StringUtil.isEmpty(userId) || targets.isEmpty()) {
            Toast.makeText(context, "无待运行模块", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            List<String> codes = new ArrayList<>();
            for (Model model : targets) {
                codes.add(model.getClass().getSimpleName());
            }
            Intent intent = new Intent("com.eg.android.AlipayGphone.sesame.runChangedModules");
            intent.putExtra("userId", userId);
            intent.putExtra("version", Config.peekApplyVersion());
            intent.putExtra("models", TextUtils.join(",", codes));
            sendBroadcast(intent);
        } catch (Throwable th) {
            Log.printStackTrace(th);
        }
    }

    /**
     * 监听 hook 进程的启动确认，确认后才从待运行列表移除
     */
    private void registerRunAckReceiver() {
        runAckReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (!ConfigApplyManager.ACTION_RUN_CHANGED_ACK.equals(intent.getAction())) {
                    return;
                }
                String ackUser = intent.getStringExtra("userId");
                if (!StringUtil.isEmpty(userId) && !userId.equals(ackUser)) {
                    return;
                }
                List<String> codes = new ArrayList<>();
                String raw = intent.getStringExtra("models");
                if (!StringUtil.isEmpty(raw)) {
                    for (String item : raw.split(",")) {
                        String code = item.trim();
                        if (!code.isEmpty()) {
                            codes.add(code);
                        }
                    }
                }
                if (!codes.isEmpty()) {
                    PendingRunStore.remove(WebSettingsActivity.this, userId, codes);
                    invalidateOptionsMenu();
                }
            }
        };
        IntentFilter filter = new IntentFilter(ConfigApplyManager.ACTION_RUN_CHANGED_ACK);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(runAckReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(runAckReceiver, filter);
        }
    }

    @Override
    protected void onDestroy() {
        if (runAckReceiver != null) {
            try {
                unregisterReceiver(runAckReceiver);
            } catch (Throwable ignored) {
            }
            runAckReceiver = null;
        }
        super.onDestroy();
    }
}
