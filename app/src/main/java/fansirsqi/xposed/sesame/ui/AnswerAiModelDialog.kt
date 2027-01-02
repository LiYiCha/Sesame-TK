package fansirsqi.xposed.sesame.ui

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import fansirsqi.xposed.sesame.model.ModelField
import fansirsqi.xposed.sesame.task.AnswerAI.OpenAIService
import fansirsqi.xposed.sesame.util.Log
import fansirsqi.xposed.sesame.util.ToastUtil
import org.json.JSONArray
import org.json.JSONObject

/**
 * AI 模型列表配置弹窗：
 * - 展示已配置的模型条目（名称、接口地址、模型名）
 * - 支持新增、编辑、删除、并在编辑弹窗内点击「获取」拉取 /models 列表
 */
object AnswerAiModelDialog {

    @JvmStatic
    fun show(context: Context, modelField: ModelField<*>) {
        val raw = modelField.configValue?.toString().orEmpty()
        val items = parseToJsonList(raw).toMutableList()
        showListDialog(context, modelField, items)
    }

    private fun parseToJsonList(raw: String): List<JSONObject> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        return try {
            if (trimmed.startsWith("[")) {
                val arr = JSONArray(trimmed)
                (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            } else if (trimmed.startsWith("{")) {
                listOf(JSONObject(trimmed))
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            Log.printStackTrace("AnswerAiModelDialog", e)
            emptyList()
        }
    }

    private fun showListDialog(
        context: Context,
        modelField: ModelField<*>,
        items: MutableList<JSONObject>
    ) {
        val density = context.resources.displayMetrics.density
        val pad = (16 * density).toInt()
        val gap = (10 * density).toInt()

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, gap, pad, gap)
        }

        val listContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
        }

        fun renderList() {
            listContainer.removeAllViews()
            if (items.isEmpty()) {
                listContainer.addView(TextView(context).apply {
                    text = "暂无模型配置，请点击「新增」添加"
                    setPadding(0, gap, 0, gap)
                })
                return
            }
            items.forEachIndexed { index, obj ->
                val card = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(gap, gap, gap, gap)
                    setBackgroundColor(Color.argb(18, 128, 128, 128))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = gap }
                }

                val name = obj.optString("name").ifBlank { obj.optString("model", "未命名") }
                val model = obj.optString("model").ifBlank { "未选择模型" }
                val baseUrl = obj.optString("baseUrl").ifBlank { OpenAIService.DEFAULT_BASE_URL }
                val apiKey = obj.optString("apiKey")
                val keyState = if (apiKey.isBlank()) "未填写 Key" else "Key 已配置"

                card.addView(TextView(context).apply {
                    text = "${index + 1}. $name ($model)"
                    textSize = 15f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                })
                card.addView(TextView(context).apply {
                    text = "$baseUrl  |  $keyState"
                    textSize = 12f
                    setPadding(0, (4 * density).toInt(), 0, (6 * density).toInt())
                })

                val btnRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END
                }
                btnRow.addView(Button(context).apply {
                    text = "编辑"
                    setOnClickListener {
                        showItemEditDialog(context, obj) { updated ->
                            items[index] = updated
                            renderList()
                        }
                    }
                })
                btnRow.addView(Button(context).apply {
                    text = "获取"
                    setOnClickListener {
                        fetchAndPickModel(context, obj) { pickedModel ->
                            obj.put("model", pickedModel)
                            if (obj.optString("name").isBlank()) {
                                obj.put("name", pickedModel)
                            }
                            renderList()
                        }
                    }
                })
                btnRow.addView(Button(context).apply {
                    text = "删除"
                    setOnClickListener {
                        items.removeAt(index)
                        renderList()
                    }
                })
                card.addView(btnRow)
                listContainer.addView(card)
            }
        }

        renderList()

        val scrollView = ScrollView(context).apply {
            addView(listContainer)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (340 * density).toInt()
            )
        }
        root.addView(scrollView)

        AlertDialog.Builder(context)
            .setTitle("AI 模型列表")
            .setView(root)
            .setPositiveButton("保存") { _, _ ->
                val arr = JSONArray()
                items.forEach { arr.put(it) }
                modelField.setConfigValue(arr.toString())
                ToastUtil.showToast(context, "已保存 ${items.size} 个模型配置")
            }
            .setNeutralButton("新增") { _, _ ->
                val blank = JSONObject().apply {
                    put("name", "")
                    put("baseUrl", OpenAIService.DEFAULT_BASE_URL)
                    put("apiKey", "")
                    put("model", "")
                }
                showItemEditDialog(context, blank) { created ->
                    items.add(created)
                    showListDialog(context, modelField, items)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showItemEditDialog(
        context: Context,
        initial: JSONObject,
        onSave: (JSONObject) -> Unit
    ) {
        val density = context.resources.displayMetrics.density
        val pad = (16 * density).toInt()
        val gap = (8 * density).toInt()

        fun createInput(hintText: String, value: String, multiLine: Boolean = false): EditText {
            return EditText(context).apply {
                hint = hintText
                setText(value)
                setSingleLine(!multiLine)
                setHorizontallyScrolling(false)
                if (multiLine) {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    minLines = 2
                    maxLines = 4
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = gap }
            }
        }

        val nameEdt = createInput("配置名称（如 DeepSeek）", initial.optString("name"))
        val baseUrlEdt = createInput("BaseUrl（如 https://api.deepseek.com/v1）", initial.optString("baseUrl"), multiLine = true)
        val apiKeyEdt = createInput("API Key", initial.optString("apiKey"), multiLine = true)
        val modelEdt = createInput("模型名称（如 deepseek-chat）", initial.optString("model"))

        val modelRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        modelEdt.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        val fetchBtn = Button(context).apply {
            text = "获取"
            setOnClickListener {
                val temp = JSONObject().apply {
                    put("baseUrl", baseUrlEdt.text.toString().trim())
                    put("apiKey", apiKeyEdt.text.toString().trim())
                }
                fetchAndPickModel(context, temp) { picked ->
                    modelEdt.setText(picked)
                    if (nameEdt.text.isNullOrBlank()) {
                        nameEdt.setText(picked)
                    }
                }
            }
        }
        modelRow.addView(modelEdt)
        modelRow.addView(fetchBtn)

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, gap, pad, gap)
            addView(nameEdt)
            addView(baseUrlEdt)
            addView(apiKeyEdt)
            addView(modelRow)
        }

        AlertDialog.Builder(context)
            .setTitle("编辑模型配置")
            .setView(ScrollView(context).apply { addView(container) })
            .setPositiveButton("确定") { _, _ ->
                val result = JSONObject().apply {
                    put("name", nameEdt.text.toString().trim())
                    put("baseUrl", baseUrlEdt.text.toString().trim().ifEmpty { OpenAIService.DEFAULT_BASE_URL })
                    put("apiKey", apiKeyEdt.text.toString().trim())
                    put("model", modelEdt.text.toString().trim())
                }
                onSave(result)
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun fetchAndPickModel(
        context: Context,
        target: JSONObject,
        onPicked: (String) -> Unit
    ) {
        val baseUrl = target.optString("baseUrl", "").ifBlank { OpenAIService.DEFAULT_BASE_URL }
            .trim().trimEnd('/')
        val apiKey = target.optString("apiKey", "").trim()
        ToastUtil.showToast(context, "正在获取模型列表...")
        Thread {
            val result = OpenAIService.fetchModels(baseUrl, apiKey, 30)
            Handler(Looper.getMainLooper()).post {
                if (!result.isSuccess) {
                    ToastUtil.showToast(context, "获取模型失败：${result.error}")
                    return@post
                }
                val models = result.models
                if (models.isEmpty()) {
                    ToastUtil.showToast(context, "未获取到可用模型")
                    return@post
                }
                StringDialog.showSelectionDialog(
                    context,
                    "选择模型 | $baseUrl",
                    models.toTypedArray<CharSequence>(),
                    { _, which -> onPicked(models[which]) },
                    "取消",
                    null
                )
            }
        }.start()
    }
}
