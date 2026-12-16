package fansirsqi.xposed.sesame.ui;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.os.Build;
import android.text.Editable;
import android.text.Html;
import android.text.InputType;
import android.widget.Button;
import android.widget.EditText;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import fansirsqi.xposed.sesame.R;
import fansirsqi.xposed.sesame.model.ModelField;
import fansirsqi.xposed.sesame.util.Log;
/**
 * 字符串对话框工具类。
 * 提供了显示编辑对话框和读取对话框的静态方法。
 */
public class StringDialog {
    private static ModelField<?> modelField;
    /**
     * 显示编辑对话框。
     *
     * @param c          上下文对象。
     * @param title      对话框标题。
     * @param modelField 模型字段对象。
     */
    public static void showEditDialog(Context c, CharSequence title, ModelField<?> modelField) {
        showEditDialog(c, title, modelField, null);
    }
    /**
     * 显示编辑对话框。
     *
     * @param c          上下文对象。
     * @param title      对话框标题。
     * @param modelField 模型字段对象。
     * @param msg        额外的消息提示。
     */
    public static void showEditDialog(Context c, CharSequence title, ModelField<?> modelField, String msg) {
        StringDialog.modelField = modelField;
        if (modelField != null && "elemeCustomUa".equals(modelField.getCode())) {
            fansirsqi.xposed.sesame.task.otherTask2.eleme.ElemeMtopUtil.showActiveProfileDialog(c);
            return;
        }
        if (modelField != null && "aiModelList".equals(modelField.getCode())) {
            fansirsqi.xposed.sesame.task.AnswerAI.AnswerAiModelDialog.show(c, modelField);
            return;
        }
        AlertDialog editDialog = getEditDialog(c);
        if (msg != null) {
            editDialog.setMessage(msg);
        }
        editDialog.setTitle(title);
        editDialog.show();
    }
    /**
     * 获取编辑对话框。
     *
     * @param c 上下文对象。
     * @return 编辑对话框对象。
     */
    private static AlertDialog getEditDialog(Context c) {
        EditText edt = new EditText(c);
        edt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        edt.setSingleLine(false);
        edt.setHorizontallyScrolling(false);
        edt.setMinLines(5);
        edt.setMaxLines(15);
        edt.setVerticalScrollBarEnabled(true);
        edt.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        edt.setScrollContainer(true);
        edt.setPadding(40, 30, 40, 30);
        AlertDialog editDialog = new AlertDialog.Builder(c)
                .setTitle("title")
                .setView(edt)
                .setPositiveButton(
                        c.getString(R.string.ok),
                        new DialogInterface.OnClickListener() {
                            Context context;
                            public DialogInterface.OnClickListener setData(Context c) {
                                context = c;
                                return this;
                            }
                            public void onClick(DialogInterface p1, int p2) {
                                try {
                                    Editable text = edt.getText();
                                    if (text == null) {
                                        modelField.setConfigValue(null);
                                        return;
                                    }
                                    String textString = text.toString();
                                    if (textString.isEmpty()) {
                                        modelField.setConfigValue(null);
                                        return;
                                    }
                                    modelField.setConfigValue(textString);
                                } catch (Throwable e) {
                                    Log.printStackTrace(e);
                                }
                            }
                        }.setData(c))
                .setNegativeButton(c.getString(R.string.cancel), null)
                .create();
        editDialog.setOnShowListener(dialog -> {
            boolean isNight = (c.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            int positiveColor = isNight ? Color.parseColor("#81C784") : Color.parseColor("#2E7D32");
            int negativeColor = isNight ? Color.parseColor("#B0BEC5") : Color.parseColor("#546E7A");
            int textColor = isNight ? Color.parseColor("#E0E0E0") : Color.parseColor("#212121");

            edt.setTextColor(textColor);

            Button positiveButton = editDialog.getButton(DialogInterface.BUTTON_POSITIVE);
            if (positiveButton != null) {
                positiveButton.setTextColor(positiveColor);
            }
            Button negativeButton = editDialog.getButton(DialogInterface.BUTTON_NEGATIVE);
            if (negativeButton != null) {
                negativeButton.setTextColor(negativeColor);
            }
        });
        edt.setText(String.valueOf(modelField.getConfigValue()));
        return editDialog;
    }
    /**
     * 显示读取对话框。
     *
     * @param c          上下文对象。
     * @param title      对话框标题。
     * @param modelField 模型字段对象。
     */
    public static void showReadDialog(Context c, CharSequence title, ModelField<?> modelField) {
        showReadDialog(c, title, modelField, null);
    }
    /**
     * 显示读取对话框。
     *
     * @param c          上下文对象。
     * @param title      对话框标题。
     * @param modelField 模型字段对象。
     * @param msg        额外的消息提示。
     */
    public static void showReadDialog(Context c, CharSequence title, ModelField<?> modelField, String msg) {
        StringDialog.modelField = modelField;
        AlertDialog readDialog = getReadDialog(c);
        if (msg != null) {
            readDialog.setMessage(msg);
        }
        readDialog.setTitle(title);
        readDialog.show();
    }
    /**
     * 获取读取对话框。
     *
     * @param c 上下文对象。
     * @return 读取对话框对象。
     */
    private static AlertDialog getReadDialog(Context c) {
        EditText edt = new EditText(c);
        edt.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        edt.setKeyListener(null);
        edt.setTextIsSelectable(true);
        edt.setSingleLine(false);
        edt.setHorizontallyScrolling(false);
        edt.setTextColor(Color.GRAY);
        edt.setMinLines(5);
        edt.setMaxLines(15);
        edt.setVerticalScrollBarEnabled(true);
        edt.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        edt.setScrollContainer(true);
        edt.setPadding(40, 30, 40, 30);
        edt.setText(String.valueOf(modelField.getConfigValue()));
        return new AlertDialog.Builder(c)
                .setTitle("读取")
                .setView(edt)
                .create();
    }
    /**
     * 显示警告对话框，使用默认的“确定”按钮文本。
     *
     * @param c     上下文对象。
     * @param title 对话框标题。
     * @param msg   对话框消息。
     */
    public static void showAlertDialog(Context c, String title, String msg) {
        showAlertDialog(c, title, msg, "确定");
    }
    /**
     * 显示警告对话框，允许自定义按钮文本。
     *
     * @param c              上下文对象。
     * @param title          对话框标题。
     * @param msg            对话框消息，支持 HTML 格式。
     * @param positiveButton 自定义的确认按钮文本。
     */
    @SuppressLint("ObsoleteSdkInt")
    public static void showAlertDialog(Context c, String title, String msg, String positiveButton) {
        // 解析 HTML 格式消息
        CharSequence parsedMsg;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            parsedMsg = Html.fromHtml(msg, Html.FROM_HTML_MODE_LEGACY);
        } else {
            @SuppressWarnings("deprecation")
            CharSequence dep = Html.fromHtml(msg);
            parsedMsg = dep;
        }
        // 创建 AlertDialog
        AlertDialog alertDialog = new AlertDialog.Builder(c)
                .setTitle(title) // 设置标题
                .setMessage(parsedMsg) // 设置消息内容
                .setPositiveButton(positiveButton, (dialog, which) -> dialog.dismiss()) // 设置按钮
                .create();
        alertDialog.show();
        // 设置确认按钮颜色
        Button button = alertDialog.getButton(DialogInterface.BUTTON_POSITIVE);
        if (button != null) {
            if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                button.setTextColor(ContextCompat.getColor(c, R.color.button)); // 自定义按钮颜色
            } else {
                button.setTextColor(ContextCompat.getColor(c,R.color.button)); // 自定义按钮颜色
            }
        }
    }
    /**
     * 显示选择对话框，允许选择一个项目。
     *
     * @param c              上下文对象。
     * @param title          对话框标题。
     * @param items          选项数组。
     * @param onItemClick    选项点击事件。
     * @param positiveButton 自定义的确认按钮文本。
     * @param onDismiss      对话框消失事件。
     */
    public static AlertDialog showSelectionDialog(Context c, String title, CharSequence[] items,
                                                  DialogInterface.OnClickListener onItemClick,
                                                  String positiveButton, DialogInterface.OnDismissListener onDismiss) {
        AlertDialog alertDialog = new AlertDialog.Builder(c)
                .setTitle(title)
                .setItems(items, onItemClick)
                .setOnDismissListener(onDismiss)
                .setPositiveButton(positiveButton, (dialog, which) -> dialog.dismiss())
                .create();
        alertDialog.show();
        // 获取并设置确认按钮的颜色
        Button button = alertDialog.getButton(DialogInterface.BUTTON_POSITIVE);
        if (button != null) {
            button.setTextColor(ContextCompat.getColor(c,R.color.button));
        }
        return alertDialog;
    }
}