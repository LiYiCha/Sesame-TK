package fansirsqi.xposed.sesame.ui;

import static fansirsqi.xposed.sesame.data.UIConfig.UI_OPTION_WEB;

import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuItem;
import android.view.SubMenu;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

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
import fansirsqi.xposed.sesame.model.SelectModelFieldFunc;
import fansirsqi.xposed.sesame.task.ModelTask;
import fansirsqi.xposed.sesame.ui.widget.ContentPagerAdapter;
import fansirsqi.xposed.sesame.ui.widget.ListDialog;
import fansirsqi.xposed.sesame.ui.widget.TabAdapter;
import fansirsqi.xposed.sesame.util.Files;
import fansirsqi.xposed.sesame.util.JsonUtil;
import fansirsqi.xposed.sesame.util.LanguageUtil;
import fansirsqi.xposed.sesame.util.Log;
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
import fansirsqi.xposed.sesame.util.ToastUtil;

public class SettingActivity extends BaseActivity {
    private static final String TAG = SettingActivity.class.getSimpleName();
    private ActivityResultLauncher<Intent> exportLauncher;
    private ActivityResultLauncher<Intent> importLauncher;
    private String userId; // 用户 ID
    private String userName; // 用户名
    private BroadcastReceiver runAckReceiver;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 初始化用户信息
        this.userId = null;
        this.userName = null;
        Intent intent = getIntent();
        if (intent != null) {
            this.userId = intent.getStringExtra("userId");
            this.userName = intent.getStringExtra("userName");
        }
        registerRunAckReceiver();

        // 初始化各种配置数据
        Model.initAllModel();
        UserMap.setCurrentUserId(this.userId);
        UserMap.load(this.userId);
        CooperateMap.getInstance(CooperateMap.class).load(this.userId);
        IdMapManager.getInstance(VitalityRewardsMap.class).load(this.userId);
        IdMapManager.getInstance(MemberBenefitsMap.class).load(this.userId);
        IdMapManager.getInstance(ParadiseCoinBenefitIdMap.class).load(this.userId);
        IdMapManager.getInstance(ReserveaMap.class).load();
        IdMapManager.getInstance(BeachMap.class).load();
        Config.load(this.userId);
        // 设置语言和布局
        LanguageUtil.setLocale(this);
        setContentView(R.layout.activity_settings);
        // 处理返回键
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                save();
                finish();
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
        // 设置副标题
        if (this.userName != null) {
            setBaseSubtitle(getString(R.string.settings) + ": " + this.userName);
        }
        initializeTabs();
        String tag = "用户: " + userName + "\n ID: " + userId;
        if ("默认".equals(userName) || userId == null) {
            tag = "用户: " + "未登录" + "\n ID: " + "*************";
        }
    }

    private void initializeTabs() {
        try {
            RecyclerView recyclerTabList = findViewById(R.id.recycler_tab_list);
            if (recyclerTabList == null) {
                Log.error(TAG, "未找到 recycler_tab_list 控件，原生设置界面不支持此环境");
                return;
            }
            recyclerTabList.setLayoutManager(new LinearLayoutManager(this));
            
            Map<String, ModelConfig> modelConfigMap = ModelTask.getModelConfigMap();
            List<String> tabTitles = new ArrayList<>();
            for (ModelConfig config : modelConfigMap.values()) {
                tabTitles.add(config.getName());
            }
            TabAdapter tabAdapter = new TabAdapter(this, tabTitles, position -> {
                ViewPager2 viewPager = findViewById(R.id.view_pager_content);
                if (viewPager != null) {
                    viewPager.setCurrentItem(position, true);
                }
            });
            recyclerTabList.setAdapter(tabAdapter);
            
            ViewPager2 viewPager = findViewById(R.id.view_pager_content);
            if (viewPager == null) {
                Log.error(TAG, "未找到 view_pager_content 控件，原生设置界面不支持此环境");
                return;
            }
            ContentPagerAdapter contentAdapter = new ContentPagerAdapter(getSupportFragmentManager(), getLifecycle(), modelConfigMap);
            viewPager.setAdapter(contentAdapter);
            viewPager.setUserInputEnabled(false);// 禁止用户手动滑动
            viewPager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
                @Override
                public void onPageSelected(int position) {
                    if (recyclerTabList != null) {
                        recyclerTabList.smoothScrollToPosition(position);
                    }
                    tabAdapter.setSelectedPosition(position);
                }
            });
        } catch (Throwable t) {
            Log.error(TAG, "初始化Tabs失败: " + t.getMessage());
            Log.printStackTrace(TAG, t);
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
        // 创建菜单选项
        menu.add(0, 1, 1, "导出配置");
        menu.add(0, 2, 2, "导入配置");
        menu.add(0, 3, 3, "删除配置");
        menu.add(0, 4, 4, "单向好友");
        menu.add(0, 5, 5, "切换WEBUI");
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
            List<Model> models = PendingRunStore.getPendingTaskModels(this, this.userId);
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
        // 处理菜单项点击事件
        switch (item.getItemId()) {
            case 1: // 导出配置
                Intent exportIntent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                exportIntent.addCategory(Intent.CATEGORY_OPENABLE);
                exportIntent.setType("*/*");
                exportIntent.putExtra(Intent.EXTRA_TITLE, "[" + this.userName + "]-config_v2.json");
                exportLauncher.launch(exportIntent);
                break;
            case 2: // 导入配置
                Intent importIntent = new Intent(Intent.ACTION_GET_CONTENT);
                importIntent.addCategory(Intent.CATEGORY_OPENABLE);
                importIntent.setType("*/*");
                importIntent.putExtra(Intent.EXTRA_TITLE, "config_v2.json");
                importLauncher.launch(importIntent);
                break;
            case 3: // 删除配置
                new AlertDialog.Builder(this)
                        .setTitle("警告")
                        .setMessage("确认删除该配置？")
                        .setPositiveButton(R.string.ok, (dialog, id) -> {
                            File userConfigDirectoryFile;
                            if (StringUtil.isEmpty(this.userId)) {
                                userConfigDirectoryFile = Files.getDefaultConfigV2File();
                            } else {
                                userConfigDirectoryFile = Files.getUserConfigDir(this.userId);
                            }
                            if (Files.delFile(userConfigDirectoryFile)) {
                                ToastUtil.makeText(this, "配置删除成功", Toast.LENGTH_SHORT).show();
                            } else {
                                ToastUtil.makeText(this, "配置删除失败", Toast.LENGTH_SHORT).show();
                            }
                            finish();
                        })
                        .setNegativeButton(R.string.cancel, (dialog, id) -> dialog.dismiss())
                        .create()
                        .show();
                break;
            case 4: // 查看单向好友列表
                ListDialog.show(this, "单向好友列表", AlipayUser.getList(user -> user.getFriendStatus() != 1), SelectModelFieldFunc.newMapInstance(), false, ListDialog.ListType.SHOW);
                break;
            case 5: // 切换到新 UI
                UIConfig.INSTANCE.setUiOption(UI_OPTION_WEB);
                if (UIConfig.save()) {
                    Intent intent = new Intent(this, UIConfig.INSTANCE.getTargetActivityClass());
                    intent.putExtra("userId", this.userId);
                    intent.putExtra("userName", this.userName);
                    finish();
                    startActivity(intent);
                } else {
                    ToastUtil.makeText(this, "切换失败", Toast.LENGTH_SHORT).show();
                }
                break;
            case 6:
                save();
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

    private void save() {
        try {
            if (Config.isModify(this.userId)) {
                boolean hotApply = Boolean.TRUE.equals(BaseModel.getSaveHotApplyOnly().getValue());
                // 差异必须在 Config.save 之前生成，否则磁盘内容已被当前内存覆盖
                Map<String, List<String>> changed = hotApply ? Config.diffWithSavedConfig(this.userId) : null;
                String changedJson = hotApply ? JsonUtil.formatJson(changed, false) : null;
                if (Config.save(this.userId, false)) {
                    ToastUtil.showToastWithDelay(this, "保存成功！", 100);
                    if (!StringUtil.isEmpty(this.userId)) {
                        if (hotApply) {
                            // 记录本次改动且启用的任务模块，供「运行模块」选择
                            PendingRunStore.recordChangedModels(this, this.userId, changed);
                        } else {
                            // 全量重启会重跑所有任务，之前的待运行集合不再有意义
                            PendingRunStore.clear(this, this.userId);
                        }
                        Intent intent;
                        if (hotApply) {
                            intent = new Intent("com.eg.android.AlipayGphone.sesame.configApply");
                            intent.putExtra("version", Config.nextApplyVersion());
                            intent.putExtra("changedJson", changedJson);
                        } else {
                            intent = new Intent("com.eg.android.AlipayGphone.sesame.restart");
                        }
                        intent.putExtra("userId", this.userId);
                        sendBroadcast(intent);
                        if (hotApply) {
                            ToastUtil.showToastWithDelay(this, "已保存（未运行）", 100);
                        }
                    }
                }
                // 保存后同步菜单（热更新开关可能刚刚切换）
                invalidateOptionsMenu();
            }
            if (!StringUtil.isEmpty(this.userId)) {
                UserMap.save(this.userId);
                CooperateMap.getInstance(CooperateMap.class).save(this.userId);
            }
        } catch (Throwable th) {
            Log.printStackTrace(th);
        }
    }

    /**
     * 切换「自动运行」：开启=保存后自动全量重跑；关闭=保存后仅更新配置，需手动运行模块
     */
    private void toggleAutoRun() {
        boolean hotOnly = !Boolean.TRUE.equals(BaseModel.getSaveHotApplyOnly().getValue());
        BaseModel.getSaveHotApplyOnly().setValue(hotOnly);
        invalidateOptionsMenu();
        ToastUtil.showToastWithDelay(this, hotOnly
                ? "已关闭：保存后仅保存配置"
                : "已开启：保存后自动运行", 100);
    }

    /**
     * 运行待运行模块：selected 为 null 时运行全部，否则只运行选中的模块
     */
    private void runPendingModules(List<Model> selected) {
        List<Model> targets = selected != null ? selected : pendingRunModels;
        if (StringUtil.isEmpty(this.userId) || targets.isEmpty()) {
            ToastUtil.showToastWithDelay(this, "无待运行模块", 100);
            return;
        }
        try {
            List<String> codes = new ArrayList<>();
            for (Model model : targets) {
                codes.add(model.getClass().getSimpleName());
            }
            Intent intent = new Intent("com.eg.android.AlipayGphone.sesame.runChangedModules");
            intent.putExtra("userId", this.userId);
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
                    PendingRunStore.remove(SettingActivity.this, userId, codes);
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
