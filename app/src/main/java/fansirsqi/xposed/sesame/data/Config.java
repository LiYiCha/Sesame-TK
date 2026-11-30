package fansirsqi.xposed.sesame.data;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.databind.JsonNode;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import fansirsqi.xposed.sesame.entity.UserEntity;
import fansirsqi.xposed.sesame.model.ModelConfig;
import fansirsqi.xposed.sesame.model.ModelField;
import fansirsqi.xposed.sesame.model.ModelFields;
import fansirsqi.xposed.sesame.task.ModelTask;
import fansirsqi.xposed.sesame.task.TaskCommon;
import fansirsqi.xposed.sesame.util.Files;
import fansirsqi.xposed.sesame.util.JsonUtil;
import fansirsqi.xposed.sesame.util.Log;
import fansirsqi.xposed.sesame.util.maps.UserMap;
import fansirsqi.xposed.sesame.util.StringUtil;
import lombok.Data;

/**
 * 配置类，负责加载、保存、管理应用的配置数据。
 */
@Data
public class Config {
    private static final String TAG = Config.class.getSimpleName();
    // 单例实例
    public static final Config INSTANCE = new Config();
    // 是否初始化标志
    @JsonIgnore
    private volatile boolean init = false;
    // 存储模型字段的映射
    private final Map<String, ModelFields> modelFieldsMap = new ConcurrentHashMap<>();

    // 配置热更新版本号：由设置页保存时生成，保证单调递增
    private static final AtomicLong APPLY_VERSION = new AtomicLong(0L);

    /**
     * 生成下一次配置热更新版本号（时间戳基准，同毫秒内自增保证唯一且递增）
     */
    public static long nextApplyVersion() {
        long now = System.currentTimeMillis();
        while (true) {
            long last = APPLY_VERSION.get();
            long next = Math.max(now, last + 1);
            if (APPLY_VERSION.compareAndSet(last, next)) {
                return next;
            }
        }
    }

    /**
     * 获取本进程最近一次生成的配置热更新版本号（未生成过则为 0）
     */
    public static long peekApplyVersion() {
        return APPLY_VERSION.get();
    }

    /**
     * 对比“磁盘上已保存的配置”与“当前内存中的配置”，得出发生变动的字段。
     * 必须在 Config.save 之前调用，否则磁盘内容已被当前内存覆盖，结果为空。
     * 比较的是序列化后的 value 节点，包含隐藏字段，保证与持久化格式完全一致。
     *
     * @param userId 用户 ID
     * @return modelCode -> 发生变动的字段 code 列表（无变动返回空 Map）
     */
    public static Map<String, List<String>> diffWithSavedConfig(String userId) {
        Map<String, List<String>> result = new LinkedHashMap<>();
        try {
            File configFile = StringUtil.isEmpty(userId)
                    ? Files.getDefaultConfigV2File()
                    : Files.getConfigV2File(userId);
            if (configFile == null || !configFile.exists() || configFile.length() == 0) {
                return result;
            }
            JsonNode newRoot = JsonUtil.toNode(JsonUtil.formatJson(INSTANCE));
            JsonNode oldRoot = JsonUtil.toNode(Files.readFromFile(configFile));
            JsonNode newModels = newRoot == null ? null : newRoot.get("modelFieldsMap");
            JsonNode oldModels = oldRoot == null ? null : oldRoot.get("modelFieldsMap");
            if (newModels == null) {
                return result;
            }
            Iterator<Map.Entry<String, JsonNode>> modelIterator = newModels.fields();
            while (modelIterator.hasNext()) {
                Map.Entry<String, JsonNode> modelEntry = modelIterator.next();
                JsonNode newModel = modelEntry.getValue();
                JsonNode oldModel = oldModels == null ? null : oldModels.get(modelEntry.getKey());
                if (newModel == null) {
                    continue;
                }
                List<String> changedFields = new ArrayList<>();
                Iterator<Map.Entry<String, JsonNode>> fieldIterator = newModel.fields();
                while (fieldIterator.hasNext()) {
                    Map.Entry<String, JsonNode> fieldEntry = fieldIterator.next();
                    JsonNode oldField = oldModel == null ? null : oldModel.get(fieldEntry.getKey());
                    JsonNode oldValue = oldField == null ? null : oldField.get("value");
                    JsonNode newValue = fieldEntry.getValue() == null ? null : fieldEntry.getValue().get("value");
                    if (!Objects.equals(normalizeValueNode(oldValue), normalizeValueNode(newValue))) {
                        changedFields.add(fieldEntry.getKey());
                    }
                }
                if (!changedFields.isEmpty()) {
                    result.put(modelEntry.getKey(), changedFields);
                }
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
        }
        return result;
    }

    private static JsonNode normalizeValueNode(JsonNode node) {
        return node == null || node.isNull() ? null : node;
    }

    /**
     * 设置新的模型字段配置
     *
     * @param newModels 新的模型字段映射
     */
    public void setModelFieldsMap(Map<String, ModelFields> newModels) {
        modelFieldsMap.clear();
        Map<String, ModelConfig> modelConfigMap = ModelTask.getModelConfigMap();
        // 如果传入的 newModels 为 null，初始化为空
        if (newModels == null) {
            newModels = new HashMap<>();
        }
        // 一次性兼容迁移（读回用户之前已存储的值，不重新生成）：
        // 管理类字段曾短暂拆分到独立的 ElemeManageTask 页面，用户保存的 UA/风控勾选被写在
        // "ElemeManageTask" 键下；拆分撤销后字段回到 ElemeTask 页，其存储键也应为 "ElemeTask"。
        // 若不搬回，用户之前保存的 UA 字符串与风控勾选将因键名不匹配而读不到（表现为"系统默认"）。
        // 只要旧键中的值非空就迁入；ElemeTask 键下可能残留一个空值字段，不能因它存在就跳过，
        // 否则之前保存的 UA 仍读不到。仅用非空旧值覆盖，不会用空值抹掉用户数据。
        if (newModels.containsKey("ElemeManageTask")) {
            ModelFields legacyManage = newModels.remove("ElemeManageTask");
            ModelFields elemeFields = newModels.computeIfAbsent("ElemeTask", k -> new ModelFields());
            for (String code : new String[]{
                    "elemeAccountStatus", "elemeRefreshMall", "elemeCustomUa", "elemeRiskTasks"}) {
                ModelField<?> f = legacyManage.get(code);
                if (f != null && f.getValue() != null) {
                    elemeFields.addField(f); // LinkedHashMap.put：同 code 以旧键的非空值覆盖
                }
            }
        }
        // 遍历所有模型配置，合并字段配置
        for (ModelConfig modelConfig : modelConfigMap.values()) {
            String modelCode = modelConfig.getCode();
            ModelFields newModelFields = new ModelFields();
            ModelFields configModelFields = modelConfig.getFields();
            ModelFields modelFields = newModels.get(modelCode);
            if (modelFields != null) {
                // 如果已有模型字段，则按值覆盖配置
                for (ModelField<?> configModelField : configModelFields.values()) {
                    ModelField<?> modelField = modelFields.get(configModelField.getCode());
                    try {
                        if (modelField != null) {
                            Object value = modelField.getValue();
                            if (value != null) {
                                configModelField.setObjectValue(value);
                            }
                        }
                    } catch (Exception e) {
                        Log.printStackTrace(e);
                    }
                    newModelFields.addField(configModelField);
                }
            } else {
                // 如果没有找到对应的模型字段，则直接添加配置字段
                for (ModelField<?> configModelField : configModelFields.values()) {
                    newModelFields.addField(configModelField);
                }
            }
            modelFieldsMap.put(modelCode, newModelFields);
        }
    }

    /**
     * 检查是否存在指定的模型字段
     *
     * @param modelCode 模型代码
     * @return 是否存在该模型字段
     */
    public Boolean hasModelFields(String modelCode) {
        return modelFieldsMap.containsKey(modelCode);
    }

    /**
     * 检查指定模型字段是否存在
     *
     * @param modelCode 模型代码
     * @param fieldCode 字段代码
     * @return 是否存在该字段
     */
    public Boolean hasModelField(String modelCode, String fieldCode) {
        ModelFields modelFields = modelFieldsMap.get(modelCode);
        if (modelFields == null) {
            return false;
        }
        return modelFields.containsKey(fieldCode);
    }

    /**
     * 判断配置文件是否已修改
     *
     * @param userId 用户 ID
     * @return 是否已修改
     */
    public static Boolean isModify(String userId) {
        String json = null;
        java.io.File configV2File;
        if (StringUtil.isEmpty(userId)) {
            configV2File = Files.getDefaultConfigV2File();
        } else {
            configV2File = Files.getConfigV2File(userId);
        }
        if (configV2File.exists()) {
            json = Files.readFromFile(configV2File);
        }
        if (json != null) {
            String formatted = JsonUtil.formatJson(INSTANCE);
            return formatted == null || !formatted.equals(json);
        }
        return true;
    }

    /**
     * 保存配置文件
     *
     * @param userId 用户 ID
     * @param force  是否强制保存
     * @return 保存是否成功
     */
    public static synchronized Boolean save(String userId, Boolean force) {
        if (!force && !isModify(userId)) {
            return true;
        }
        String json;
        try {
            json = JsonUtil.formatJson(INSTANCE);
            if (json == null) {
                throw new IllegalStateException("配置格式化失败，返回的 JSON 为空");
            }
        } catch (Exception e) {
            Log.printStackTrace(TAG, e);
            Log.runtime(TAG, "保存用户配置失败，格式化 JSON 时出错");
            return false;
        }
        boolean success;
        try {
            if (StringUtil.isEmpty(userId)) {
                userId = "默认";
                success = Files.setDefaultConfigV2File(json);
            } else {
                success = Files.setConfigV2File(userId, json);
            }
            if (!success) {
                throw new IOException("配置文件保存失败");
            }
            String userName;
            if (StringUtil.isEmpty(userId)) {
                userName = "默认用户";
            } else {
                UserEntity userEntity = UserMap.get(userId);
                userName = userEntity != null ? userEntity.getShowName() : "默认";
            }
            Log.runtime(TAG, "保存 [" + userName + "] 配置");
        } catch (Exception e) {
            Log.printStackTrace(TAG, e);
            Log.runtime(TAG, "保存用户配置失败");
            return false;
        }
        return true;
    }

    public static boolean isLoaded() {
        return INSTANCE.init;
    }

    /**
     * 加载配置文件
     *
     * @param userId 用户 ID
     * @return 配置是否成功加载
     */
    public static synchronized Config load(String userId) {
        Log.runtime(TAG, "开始加载配置");
        String userName = "";
        File configV2File = null;
        try {
            if (StringUtil.isEmpty(userId)) {
                configV2File = Files.getDefaultConfigV2File();
                userName = "默认";
                if (!configV2File.exists()) {
                    Log.runtime(TAG, "默认配置文件不存在，初始化新配置");
                    unload();
                    Files.write2FileAtomic(toSaveStr(), configV2File);
                }
            } else {
                configV2File = Files.getConfigV2File(userId);
                UserEntity userEntity = UserMap.get(userId);
                userName = (userEntity == null) ? userId : userEntity.getShowName();
            }

            Log.runtime(TAG, "加载配置: " + userName);
            boolean configV2FileExists = configV2File.exists();
            boolean defaultConfigV2FileExists = Files.getDefaultConfigV2File().exists();

            if (configV2FileExists) {
                String json = readConfigWithRetry(configV2File);
                if (json == null || json.trim().isEmpty()) {
                    // 读取失败或文件为空：绝不 unload/覆盖，保留原文件等待下次重试或手动恢复备份
                    Log.error(TAG, "配置文件读取失败或内容为空，已保留原文件不做重置: " + configV2File.getPath());
                } else {
                    Log.runtime(TAG, "读取配置文件成功: " + configV2File.getPath());
                    JsonUtil.copyMapper().readerForUpdating(INSTANCE).readValue(json);
                    Log.runtime(TAG, "格式化配置成功");
                    String formatted = toSaveStr();
                    if (formatted != null && !formatted.equals(json)) {
                        Log.runtime(TAG, "格式化配置: " + userName);
                        Files.write2FileAtomic(formatted, configV2File);
                    }
                }
            } else if (defaultConfigV2FileExists) {
                String json = readConfigWithRetry(Files.getDefaultConfigV2File());
                if (json == null || json.trim().isEmpty()) {
                    Log.error(TAG, "默认配置读取失败，保留现状不做重置");
                } else {
                    JsonUtil.copyMapper().readerForUpdating(INSTANCE).readValue(json);
                    Log.runtime(TAG, "复制新配置: " + userName);
                    Files.write2FileAtomic(json, configV2File);
                }
            } else {
                unload();
                Log.runtime(TAG, "初始新配置: " + userName);
                Files.write2FileAtomic(toSaveStr(), configV2File);
            }
        } catch (Throwable t) {
            Log.printStackTrace(TAG, t);
            // 关键：读取/解析失败时绝不重置并覆盖配置文件，避免瞬时 IO 错误清空用户配置
            Log.error(TAG, "配置加载失败，已保留原配置文件，不执行重置: "
                    + (configV2File == null ? "null" : configV2File.getPath()));
        }
        INSTANCE.setInit(true);
        TaskCommon.update();
        return INSTANCE;
    }

    /**
     * 读取配置文件：瞬时 IO 错误短暂重试，仍失败返回 null，由调用方保留原文件。
     */
    private static String readConfigWithRetry(File file) {
        if (file == null) {
            return null;
        }
        for (int i = 0; i < 3; i++) {
            String json = Files.readFromFileSafe(file);
            if (json != null && !json.trim().isEmpty()) {
                return json;
            }
            if (i < 2) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        return null;
    }

    /**
     * 卸载当前配置
     */
    public static synchronized void unload() {
        for (ModelFields modelFields : INSTANCE.modelFieldsMap.values()) {
            for (ModelField<?> modelField : modelFields.values()) {
                if (modelField != null) {
                    modelField.reset();
                }
            }
        }
    }

    public static String toSaveStr() {
        return JsonUtil.formatJson(INSTANCE);
    }

}
