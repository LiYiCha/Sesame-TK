package fansirsqi.xposed.sesame.data;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.io.File;

import fansirsqi.xposed.sesame.ui.SettingActivity;
import fansirsqi.xposed.sesame.ui.WebSettingsActivity;
import fansirsqi.xposed.sesame.util.Files;
import fansirsqi.xposed.sesame.util.JsonUtil;
import fansirsqi.xposed.sesame.util.Log;
import lombok.Data;
import lombok.Setter;

@Data
public class UIConfig {
    private static final String TAG = UIConfig.class.getSimpleName();
    public static final UIConfig INSTANCE = new UIConfig();

    @JsonIgnore // 排除掉不需要序列化的字段
    private boolean init;


    public static final String UI_OPTION_WEB = "web"; //webUI
    public static final String UI_OPTION_NEW = "new";

    @Setter
    @JsonProperty("uiOption") // 直接序列化 uiOption 字段
    private String uiOption = UI_OPTION_WEB; // 默认值为 "new"

    private UIConfig() {
    }

    public static synchronized Boolean save() {
        Log.runtime(TAG, "保存UI配置");
        String json = JsonUtil.formatJson(INSTANCE);
        if (json == null || json.trim().isEmpty()) {
            return false;
        }
        return Files.write2FileAtomic(json, new File(Files.CONFIG_DIR, "app_config.json"));
    }

    public static synchronized UIConfig load() {
        File targetFile = new File(Files.CONFIG_DIR, "app_config.json");
        File bakFile = new File(Files.CONFIG_DIR, "app_config.json.bak");
        try {
            if (targetFile.exists()) {
                String json = Files.readFromFileSafe(targetFile);
                if (json == null) {
                    Log.error(TAG, "读取失败，已保留原 app_config.json 不做重置");
                } else if (!json.trim().isEmpty()) {
                    JsonUtil.copyMapper().readerForUpdating(INSTANCE).readValue(json);
                    String formatted = JsonUtil.formatJson(INSTANCE);
                    if (formatted != null && !formatted.equals(json)) {
                        Log.runtime(TAG, "格式化" + TAG + "配置");
                        Files.write2FileAtomic(formatted, targetFile);
                    }
                } else if (!restoreFromBackup(bakFile, targetFile)) {
                    resetToDefault();
                    writeDefaultAtomically(targetFile);
                    Log.runtime(TAG, "检测到空白 app_config.json，已初始化默认配置");
                }
            } else if (!restoreFromBackup(bakFile, targetFile)) {
                resetToDefault();
                writeDefaultAtomically(targetFile);
            }
        } catch (Exception e) {
            Log.printStackTrace(TAG, e);
            Log.error(TAG, "加载失败，已保留原 app_config.json 不做重置");
        }
        INSTANCE.setInit(true);
        return INSTANCE;
    }

    private static boolean restoreFromBackup(File bakFile, File targetFile) {
        try {
            if (!bakFile.exists()) return false;
            String bakJson = Files.readFromFileSafe(bakFile);
            if (bakJson == null || bakJson.trim().isEmpty()) return false;
            JsonUtil.copyMapper().readerForUpdating(INSTANCE).readValue(bakJson);
            String formatted = JsonUtil.formatJson(INSTANCE);
            String toWrite = (formatted != null && !formatted.trim().isEmpty()) ? formatted : bakJson;
            return Files.write2FileAtomic(toWrite, targetFile);
        } catch (Exception e) {
            Log.printStackTrace(TAG, "从备份恢复 app_config.json 失败", e);
            return false;
        }
    }

    private static void writeDefaultAtomically(File targetFile) {
        String defaultJson = JsonUtil.formatJson(INSTANCE);
        if (defaultJson != null && !defaultJson.trim().isEmpty()) {
            Files.write2FileAtomic(defaultJson, targetFile);
        }
    }

    private static synchronized void resetToDefault() {
        INSTANCE.setUiOption(UI_OPTION_WEB); // 默认设置为 "web"
        INSTANCE.setInit(false);
    }

    @JsonIgnore
    public Class<?> getTargetActivityClass() {
        return switch (uiOption) {
            case UI_OPTION_WEB -> WebSettingsActivity.class;
            case UI_OPTION_NEW -> SettingActivity.class;
            default -> {
                Log.runtime(TAG, "未知的 UI 选项: " + uiOption);
                yield WebSettingsActivity.class;
            }
        };
    }
}
