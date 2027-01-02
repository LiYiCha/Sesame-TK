package fansirsqi.xposed.sesame.util

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper

/**
 * 配置导入差异类型
 */
enum class ConfigFieldChangeType {
    ADDED,
    OVERWRITTEN
}

/**
 * 单个字段的变更明细
 */
data class ConfigFieldDiff(
    val fieldCode: String,
    val fieldName: String,
    val changeType: ConfigFieldChangeType,
    val oldSummary: String,
    val newSummary: String
)

/**
 * 单个模块的变更汇总
 */
data class ConfigModuleDiff(
    val modelCode: String,
    val modelName: String,
    val isNewModule: Boolean,
    val fields: List<ConfigFieldDiff>
)

/**
 * 配置导入差异预览结果
 */
data class ConfigImportDiffResult(
    val valid: Boolean,
    val errorMessage: String? = null,
    val modules: List<ConfigModuleDiff> = emptyList(),
    val addedModuleCount: Int = 0,
    val addedFieldCount: Int = 0,
    val overwrittenFieldCount: Int = 0,
    val unchangedFieldCount: Int = 0
) {
    val hasChanges: Boolean
        get() = addedModuleCount > 0 || addedFieldCount > 0 || overwrittenFieldCount > 0
}

/**
 * 纯 JVM 配置导入差异对比器：在覆盖本地 config_v2.json 前解析新增与覆盖项。
 */
object ConfigImportDiff {
    private val mapper = ObjectMapper()
    private const val MAX_PREVIEW_LEN = 36

    @JvmStatic
    @JvmOverloads
    fun compare(
        currentJson: String?,
        incomingJson: String?,
        modelNameResolver: (String) -> String = { it },
        fieldNameResolver: (String, String) -> String = { _, f -> f }
    ): ConfigImportDiffResult {
        if (incomingJson.isNullOrBlank()) {
            return ConfigImportDiffResult(valid = false, errorMessage = "导入文件为空")
        }

        val incomingRoot = try {
            mapper.readTree(incomingJson)
        } catch (_: Exception) {
            return ConfigImportDiffResult(valid = false, errorMessage = "导入文件不是有效的 JSON 格式")
        }

        if (incomingRoot == null || !incomingRoot.isObject) {
            return ConfigImportDiffResult(valid = false, errorMessage = "导入文件根节点不是 JSON 对象")
        }

        val incomingModels = incomingRoot.get("modelFieldsMap")
        if (incomingModels == null || !incomingModels.isObject) {
            return ConfigImportDiffResult(valid = false, errorMessage = "导入文件缺少有效的 modelFieldsMap 配置段")
        }

        val currentModels: JsonNode? = if (!currentJson.isNullOrBlank()) {
            try {
                mapper.readTree(currentJson)?.get("modelFieldsMap")?.takeIf { it.isObject }
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }

        val moduleDiffs = mutableListOf<ConfigModuleDiff>()
        var addedModuleCount = 0
        var addedFieldCount = 0
        var overwrittenFieldCount = 0
        var unchangedFieldCount = 0

        val modelIter = incomingModels.fields()
        while (modelIter.hasNext()) {
            val (modelCode, incomingModel) = modelIter.next()
            if (incomingModel == null || !incomingModel.isObject) continue

            val currentModel = currentModels?.get(modelCode)?.takeIf { it.isObject }
            val isNewModule = currentModel == null
            val fieldDiffs = mutableListOf<ConfigFieldDiff>()

            val fieldIter = incomingModel.fields()
            while (fieldIter.hasNext()) {
                val (fieldCode, incomingField) = fieldIter.next()
                val newVal = normalizeValue(incomingField?.get("value"))
                val fieldLabel = fieldNameResolver(modelCode, fieldCode).ifBlank { fieldCode }

                if (isNewModule) {
                    fieldDiffs.add(
                        ConfigFieldDiff(
                            fieldCode = fieldCode,
                            fieldName = fieldLabel,
                            changeType = ConfigFieldChangeType.ADDED,
                            oldSummary = "",
                            newSummary = summarizeValue(newVal)
                        )
                    )
                    addedFieldCount++
                } else {
                    val currentField = currentModel?.get(fieldCode)
                    if (currentField == null) {
                        fieldDiffs.add(
                            ConfigFieldDiff(
                                fieldCode = fieldCode,
                                fieldName = fieldLabel,
                                changeType = ConfigFieldChangeType.ADDED,
                                oldSummary = "",
                                newSummary = summarizeValue(newVal)
                            )
                        )
                        addedFieldCount++
                    } else {
                        val oldVal = normalizeValue(currentField.get("value"))
                        if (oldVal == newVal) {
                            unchangedFieldCount++
                        } else {
                            fieldDiffs.add(
                                ConfigFieldDiff(
                                    fieldCode = fieldCode,
                                    fieldName = fieldLabel,
                                    changeType = ConfigFieldChangeType.OVERWRITTEN,
                                    oldSummary = summarizeValue(oldVal),
                                    newSummary = summarizeValue(newVal)
                                )
                            )
                            overwrittenFieldCount++
                        }
                    }
                }
            }

            if (isNewModule) {
                addedModuleCount++
            }
            if (isNewModule || fieldDiffs.isNotEmpty()) {
                moduleDiffs.add(
                    ConfigModuleDiff(
                        modelCode = modelCode,
                        modelName = modelNameResolver(modelCode).ifBlank { modelCode },
                        isNewModule = isNewModule,
                        fields = fieldDiffs
                    )
                )
            }
        }

        // 新增模块排在前面，其次按变更字段数降序
        moduleDiffs.sortWith(
            compareByDescending<ConfigModuleDiff> { it.isNewModule }
                .thenByDescending { it.fields.size }
                .thenBy { it.modelName }
        )

        return ConfigImportDiffResult(
            valid = true,
            modules = moduleDiffs,
            addedModuleCount = addedModuleCount,
            addedFieldCount = addedFieldCount,
            overwrittenFieldCount = overwrittenFieldCount,
            unchangedFieldCount = unchangedFieldCount
        )
    }

    private fun normalizeValue(node: JsonNode?): JsonNode? {
        return if (node == null || node.isNull) null else node
    }

    private fun summarizeValue(node: JsonNode?): String {
        if (node == null) return "空"
        val raw = when {
            node.isBoolean -> if (node.asBoolean()) "开启" else "关闭"
            node.isTextual -> node.asText().ifEmpty { "空文本" }
            node.isNumber -> node.asText()
            node.isArray -> "${node.size()} 项"
            node.isObject -> "${node.size()} 键"
            else -> node.toString()
        }.replace('\n', ' ').trim()
        return if (raw.length > MAX_PREVIEW_LEN) raw.take(MAX_PREVIEW_LEN) + "…" else raw
    }
}
