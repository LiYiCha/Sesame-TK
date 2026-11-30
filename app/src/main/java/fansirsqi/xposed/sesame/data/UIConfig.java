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

    public static Boolean save() {
        Log.runtime(TAG,"保存UI配置");
        return Files.write2File(JsonUtil.formatJson(INSTANCE), new File(Files.CONFIG_DIR, "app_config.json"));
    }

    public static synchronized UIConfig load() {
        File targetFile = Files.getTargetFileofDir(Files.CONFIG_DIR, "app_config.json");
        try {
            if (targetFile.exists()) {
                // 安全读取：IO 失败不能当成空配置而重置
                String json = Files.readFromFileSafe(targetFile);
                if (json == null) {
                    Log.error(TAG, "读取失败，已保留原 app_config.json 不做重置");
                } else if (!json.trim().isEmpty()) {
                    JsonUtil.copyMapper().readerForUpdating(INSTANCE).readValue(json);
                    String formatted = JsonUtil.formatJson(INSTANCE);
                    if (formatted != null && !formatted.equals(json)) {
                        Log.runtime(TAG, "格式化" + TAG + "配置");
                        Files.write2File(formatted, targetFile);
                    }
                } else {
                    Log.error(TAG, "app_config.json 内容为空，已保留原文件不做重置");
                }
            } else {
                resetToDefault();
                Files.write2File(JsonUtil.formatJson(INSTANCE), targetFile);
            }
        } catch (Exception e) {
            Log.printStackTrace(TAG, e);
            // 解析失败保留原文件，避免瞬时异常清空 UI 配置
            Log.error(TAG, "加载失败，已保留原 app_config.json 不做重置");
        }
        INSTANCE.setInit(true);
        return INSTANCE;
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
