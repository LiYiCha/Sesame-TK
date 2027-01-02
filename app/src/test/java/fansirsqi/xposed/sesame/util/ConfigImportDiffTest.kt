package fansirsqi.xposed.sesame.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConfigImportDiffTest {

    @Test
    fun rejectsEmptyInvalidAndMissingModelFieldsMap() {
        assertFalse(ConfigImportDiff.compare(null, "").valid)
        assertFalse(ConfigImportDiff.compare(null, "{bad json").valid)
        assertFalse(ConfigImportDiff.compare(null, "[]").valid)
        assertFalse(ConfigImportDiff.compare(null, """{"other":1}""").valid)
    }

    @Test
    fun treatsAllIncomingAsAddedWhenCurrentMissing() {
        val incoming = """
            {
              "modelFieldsMap": {
                "AntForest": {
                  "enable": {"value": true},
                  "limit": {"value": 5}
                }
              }
            }
        """.trimIndent()

        val result = ConfigImportDiff.compare(null, incoming)
        assertTrue(result.valid)
        assertTrue(result.hasChanges)
        assertEquals(1, result.addedModuleCount)
        assertEquals(2, result.addedFieldCount)
        assertEquals(0, result.overwrittenFieldCount)
        assertEquals(0, result.unchangedFieldCount)
        assertEquals("开启", result.modules.single().fields.first { it.fieldCode == "enable" }.newSummary)
    }

    @Test
    fun distinguishesAddedOverwrittenAndUnchangedFields() {
        val current = """
            {
              "modelFieldsMap": {
                "AntForest": {
                  "enable": {"value": true},
                  "interval": {"value": 10},
                  "note": {"value": null}
                }
              }
            }
        """.trimIndent()
        val incoming = """
            {
              "modelFieldsMap": {
                "AntForest": {
                  "enable": {"value": false},
                  "interval": {"value": 10},
                  "note": {},
                  "extraList": {"value": ["a", "b", "c"]}
                },
                "AntFarm": {
                  "feed": {"value": true}
                }
              }
            }
        """.trimIndent()

        val result = ConfigImportDiff.compare(
            currentJson = current,
            incomingJson = incoming,
            modelNameResolver = { code -> if (code == "AntForest") "蚂蚁森林" else code },
            fieldNameResolver = { model, field -> if (model == "AntForest" && field == "enable") "总开关" else field }
        )

        assertTrue(result.valid)
        assertTrue(result.hasChanges)
        assertEquals(1, result.addedModuleCount)
        assertEquals(2, result.addedFieldCount) // AntFarm.feed + AntForest.extraList
        assertEquals(1, result.overwrittenFieldCount) // AntForest.enable
        assertEquals(2, result.unchangedFieldCount) // interval + note(null == missing value)

        // 新增模块排在前面
        assertEquals("AntFarm", result.modules[0].modelCode)
        assertTrue(result.modules[0].isNewModule)

        val forest = result.modules[1]
        assertEquals("蚂蚁森林", forest.modelName)
        assertFalse(forest.isNewModule)
        val enableDiff = forest.fields.first { it.fieldCode == "enable" }
        assertEquals("总开关", enableDiff.fieldName)
        assertEquals(ConfigFieldChangeType.OVERWRITTEN, enableDiff.changeType)
        assertEquals("开启", enableDiff.oldSummary)
        assertEquals("关闭", enableDiff.newSummary)

        val listDiff = forest.fields.first { it.fieldCode == "extraList" }
        assertEquals(ConfigFieldChangeType.ADDED, listDiff.changeType)
        assertEquals("3 项", listDiff.newSummary)
    }

    @Test
    fun reportsNoChangesForIdenticalConfig() {
        val json = """
            {
              "modelFieldsMap": {
                "AntForest": {
                  "enable": {"value": true}
                }
              }
            }
        """.trimIndent()

        val result = ConfigImportDiff.compare(json, json)
        assertTrue(result.valid)
        assertFalse(result.hasChanges)
        assertEquals(0, result.addedModuleCount)
        assertEquals(0, result.addedFieldCount)
        assertEquals(0, result.overwrittenFieldCount)
        assertEquals(1, result.unchangedFieldCount)
        assertTrue(result.modules.isEmpty())
    }
}
