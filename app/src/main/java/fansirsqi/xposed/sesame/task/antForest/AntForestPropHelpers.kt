package fansirsqi.xposed.sesame.task.antForest

/**
 * 蚂蚁森林纯无状态道具与浇水映射工具。
 */
internal object AntForestPropHelpers {

    fun getEnergyId(waterEnergy: Int): Int {
        if (waterEnergy <= 0) return 0
        if (waterEnergy >= 66) return 42
        if (waterEnergy >= 33) return 41
        if (waterEnergy >= 18) return 40
        return 39
    }

    fun isRenewableProp(propType: String): Boolean =
        propType.contains("SHIELD") ||
            propType.contains("BOMB_CARD") ||
            propType.contains("DOUBLE_CLICK")

    fun propEmoji(propName: String): String = when {
        propName.contains("保") -> "🛡️"
        propName.contains("双") -> "👥"
        propName.contains("加") -> "🌪"
        propName.contains("雨") -> "🌧️"
        propName.contains("炸") -> "💥"
        else -> "🥳"
    }
}
