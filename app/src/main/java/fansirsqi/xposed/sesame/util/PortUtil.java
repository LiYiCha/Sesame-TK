package fansirsqi.xposed.sesame.util;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;

import fansirsqi.xposed.sesame.data.Config;
import fansirsqi.xposed.sesame.model.ModelConfig;
import fansirsqi.xposed.sesame.model.ModelField;
import fansirsqi.xposed.sesame.task.ModelTask;
import fansirsqi.xposed.sesame.ui.ConfigMenuActions;
import fansirsqi.xposed.sesame.util.maps.CooperateMap;
import fansirsqi.xposed.sesame.util.maps.UserMap;

/**
 * 配置导入/导出工具类（导入前提供可视化差异预览与原子写入）。
 */
public class PortUtil {
    private static final int MAX_IMPORT_BYTES = 10 * 1024 * 1024; // 10 MB 上限

    public static void handleExport(Context context, Uri uri, String userId) {
        if (uri == null) {
            ToastUtil.makeText("未选择目标位置", Toast.LENGTH_SHORT).show();
            return;
        }
        File configV2File = StringUtil.isEmpty(userId) ?
                Files.getDefaultConfigV2File() :
                Files.getConfigV2File(userId);
        if (configV2File == null || !configV2File.exists()) {
            ToastUtil.makeText("导出失败：本地配置文件不存在", Toast.LENGTH_SHORT).show();
            return;
        }
        try (FileInputStream inputStream = new FileInputStream(configV2File);
             OutputStream targetStream = Objects.requireNonNull(context.getContentResolver().openOutputStream(uri))) {
            if (Files.streamTo(inputStream, targetStream)) {
                ToastUtil.makeText("导出成功！", Toast.LENGTH_SHORT).show();
            } else {
                ToastUtil.makeText("导出失败！", Toast.LENGTH_SHORT).show();
            }
        } catch (IOException e) {
            Log.printStackTrace(e);
            ToastUtil.makeText("导出失败：发生异常", Toast.LENGTH_SHORT).show();
        }
    }

    public static void handleImport(Context context, Uri uri, String userId) {
        if (uri == null) {
            ToastUtil.makeText("导入失败：未选择文件", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            String incomingJson;
            try (InputStream sourceStream = Objects.requireNonNull(context.getContentResolver().openInputStream(uri))) {
                incomingJson = readUtf8Bounded(sourceStream, MAX_IMPORT_BYTES);
            }
            if (incomingJson == null) {
                ToastUtil.makeText("导入失败：文件超过 10MB 上限", Toast.LENGTH_SHORT).show();
                return;
            }
            File configV2File = StringUtil.isEmpty(userId) ?
                    Files.getDefaultConfigV2File() :
                    Files.getConfigV2File(userId);
            String currentJson = (configV2File != null && configV2File.exists())
                    ? Files.readFromFileSafe(configV2File)
                    : null;

            Map<String, ModelConfig> modelMap = ModelTask.getModelConfigMap();
            ConfigImportDiffResult diff = ConfigImportDiff.compare(
                    currentJson,
                    incomingJson,
                    code -> {
                        ModelConfig cfg = modelMap == null ? null : modelMap.get(code);
                        return cfg != null && !StringUtil.isEmpty(cfg.getName()) ? cfg.getName() : code;
                    },
                    (modelCode, fieldCode) -> {
                        ModelConfig cfg = modelMap == null ? null : modelMap.get(modelCode);
                        if (cfg == null || cfg.getFields() == null) return fieldCode;
                        ModelField<?> field = cfg.getFields().get(fieldCode);
                        return field != null && !StringUtil.isEmpty(field.getName()) ? field.getName() : fieldCode;
                    }
            );
            if (!diff.getValid()) {
                ToastUtil.makeText("导入失败：" + diff.getErrorMessage(), Toast.LENGTH_LONG).show();
                return;
            }

            ConfigMenuActions.showImportDiffDialog(context, diff, () -> applyImport(context, userId, configV2File, incomingJson));
        } catch (IOException e) {
            Log.printStackTrace(e);
            ToastUtil.makeText("导入失败：读取文件异常", Toast.LENGTH_SHORT).show();
        }
    }

    private static void applyImport(Context context, String userId, File configV2File, String incomingJson) {
        if (Files.write2FileAtomic(incomingJson, configV2File)) {
            ToastUtil.makeText("导入成功！", Toast.LENGTH_SHORT).show();
            if (!StringUtil.isEmpty(userId)) {
                try {
                    Intent intent = new Intent("com.eg.android.AlipayGphone.sesame.restart");
                    intent.putExtra("userId", userId);
                    context.sendBroadcast(intent);
                } catch (Throwable th) {
                    Log.printStackTrace(th);
                }
            }
            if (context instanceof Activity) {
                Activity activity = (Activity) context;
                Intent intent = activity.getIntent();
                activity.finish();
                context.startActivity(intent);
            }
        } else {
            ToastUtil.makeText("导入失败：写入配置失败", Toast.LENGTH_SHORT).show();
        }
    }

    private static String readUtf8Bounded(InputStream input, int maxBytes) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int total = 0;
        int read;
        while ((read = input.read(chunk)) != -1) {
            total += read;
            if (total > maxBytes) {
                return null;
            }
            buffer.write(chunk, 0, read);
        }
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }

    public static void save(Context context, String userId) {
        try {
            if (Config.isModify(userId)) {
                if (Config.save(userId, false)) {
                    ToastUtil.showToastWithDelay(context, "保存成功！", 100);
                    if (!StringUtil.isEmpty(userId)) {
                        Intent intent = new Intent("com.eg.android.AlipayGphone.sesame.restart");
                        intent.putExtra("userId", userId);
                        context.sendBroadcast(intent);
                    }
                }
            }
            if (!StringUtil.isEmpty(userId)) {
                UserMap.save(userId);
                CooperateMap.getInstance(CooperateMap.class).save(userId);
            }
        } catch (Throwable th) {
            Log.printStackTrace(th);
        }
    }
}
